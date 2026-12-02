package com.zhchmmx.idutmaterial.web

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Size
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * 扫码取景页：CameraX 取景 + ML Kit 离线条码识别。
 *
 * 旧实现走的是 ZXing 的 Camera1 + 全帧暴力解码，扫屏幕上偏小、带反光的码
 * 命中率很差（画面很清晰也经常一分钟解不出来）。ML Kit 对低对比度、
 * 屏幕摩尔纹、轻微模糊的容错明显更好，所以这里整体换掉，旧的
 * PortraitCaptureActivity 保留作兜底。
 *
 * 识别结果通过 [EXTRA_RESULT] 回传，[EXTRA_FORMAT] 是码制名。
 */
class ScanActivity : ComponentActivity() {

    private lateinit var previewView: PreviewView
    private lateinit var statusView: TextView
    private lateinit var torchButton: TextView
    private lateinit var overlay: FinderOverlay

    private var cameraProvider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private lateinit var analysisExecutor: ExecutorService
    private lateinit var scanner: BarcodeScanner
    private var torchOn = false
    private var finished = false

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) {
                startCamera()
            } else {
                toast("没有相机权限，扫不了码")
                finish()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        super.onCreate(savedInstanceState)
        buildUi()

        analysisExecutor = Executors.newSingleThreadExecutor()
        scanner = BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder()
                .setBarcodeFormats(
                    Barcode.FORMAT_QR_CODE,
                    Barcode.FORMAT_CODE_128,
                    Barcode.FORMAT_EAN_13
                )
                .build()
        )

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
            == PackageManager.PERMISSION_GRANTED
        ) {
            startCamera()
        } else {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun buildUi() {
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }

        previewView = PreviewView(this).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
        root.addView(
            previewView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        overlay = FinderOverlay(this)
        root.addView(
            overlay,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        val title = TextView(this).apply {
            text = "扫一扫"
            setTextColor(Color.WHITE)
            textSize = 18f
            gravity = Gravity.CENTER
        }
        root.addView(
            title,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.TOP
                topMargin = dp(28)
            }
        )

        statusView = TextView(this).apply {
            text = "把二维码放进框内，自动识别"
            setTextColor(Color.WHITE)
            textSize = 14f
            gravity = Gravity.CENTER
        }
        root.addView(
            statusView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.TOP
                topMargin = dp(62)
            }
        )

        torchButton = TextView(this).apply {
            text = "手电筒"
            setTextColor(Color.WHITE)
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(dp(18), dp(10), dp(18), dp(10))
            background = GradientDrawable().apply {
                cornerRadius = dp(22).toFloat()
                setColor(Color.parseColor("#73000000"))
                setStroke(dp(1), Color.parseColor("#66FFFFFF"))
            }
            visibility = View.INVISIBLE
            setOnClickListener { toggleTorch() }
        }
        root.addView(
            torchButton,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(72)
            }
        )

        setContentView(root)
    }

    private fun startCamera() {
        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener({
            val provider = try {
                providerFuture.get()
            } catch (e: Exception) {
                toast("相机初始化失败：${e.message}")
                finish()
                return@addListener
            }
            cameraProvider = provider
            val preview = Preview.Builder().build().also {
                it.surfaceProvider = previewView.surfaceProvider
            }
            // 分析帧给高分辨率：屏幕上的码常常只占画面一小块，
            // 帧太小的时候每个码点不到 2 个像素，再好的解码器也认不出。
            val analysis = ImageAnalysis.Builder()
                .setResolutionSelector(
                    ResolutionSelector.Builder()
                        .setResolutionStrategy(
                            ResolutionStrategy(
                                Size(1920, 1080),
                                ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                            )
                        )
                        .build()
                )
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
            analysis.setAnalyzer(analysisExecutor, ::analyze)

            try {
                provider.unbindAll()
                camera = provider.bindToLifecycle(
                    this,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    analysis
                )
            } catch (e: Exception) {
                toast("打不开相机：${e.message}")
                finish()
                return@addListener
            }

            setupTapToFocus()
            if (camera?.cameraInfo?.hasFlashUnit() == true) {
                torchButton.visibility = View.VISIBLE
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun setupTapToFocus() {
        previewView.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_UP) {
                val cam = camera
                if (cam != null) {
                    try {
                        val point = previewView.meteringPointFactory
                            .createPoint(event.x, event.y)
                        cam.cameraControl.startFocusAndMetering(
                            FocusMeteringAction.Builder(
                                point,
                                FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE
                            ).setAutoCancelDuration(3, TimeUnit.SECONDS).build()
                        )
                        statusView.text = "正在对焦…"
                    } catch (_: Exception) {
                        // 少数设备不支持手动测光，忽略即可。
                    }
                }
            }
            true
        }
    }

    private fun analyze(proxy: ImageProxy) {
        val media = proxy.image
        if (media == null || finished) {
            proxy.close()
            return
        }
        val image = InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees)
        scanner.process(image)
            .addOnSuccessListener { codes -> pickBest(codes) }
            .addOnCompleteListener { proxy.close() }
    }

    private fun pickBest(codes: List<Barcode>) {
        if (finished) return
        val best = codes
            .filter { !it.rawValue.isNullOrBlank() }
            .maxByOrNull { code ->
                val box: Rect? = code.boundingBox
                if (box == null) 0L else box.width().toLong() * box.height().toLong()
            } ?: return
        val value = best.rawValue ?: return
        finished = true
        feedback()
        val data = Intent()
            .putExtra(EXTRA_RESULT, value)
            .putExtra(EXTRA_FORMAT, formatName(best.format))
            .putExtra("SCAN_RESULT", value)
            .putExtra("SCAN_RESULT_FORMAT", formatName(best.format))
        setResult(RESULT_OK, data)
        finish()
    }

    private fun toggleTorch() {
        val cam = camera ?: return
        torchOn = !torchOn
        cam.cameraControl.enableTorch(torchOn)
        torchButton.text = if (torchOn) "关闭手电" else "手电筒"
    }

    private fun feedback() {
        try {
            ToneGenerator(AudioManager.STREAM_MUSIC, 100)
                .startTone(ToneGenerator.TONE_PROP_BEEP, 120)
        } catch (_: Exception) {
            // 静音模式下可能失败，不影响返回结果。
        }
        try {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (getSystemService(Context.VIBRATOR_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            vibrator?.vibrate(VibrationEffect.createOneShot(60, VibrationEffect.DEFAULT_AMPLITUDE))
        } catch (_: Exception) {
            // 忽略震动失败。
        }
    }

    private fun formatName(format: Int): String = when (format) {
        Barcode.FORMAT_QR_CODE -> "QR_CODE"
        Barcode.FORMAT_CODE_128 -> "CODE_128"
        Barcode.FORMAT_EAN_13 -> "EAN_13"
        else -> "UNKNOWN"
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density + 0.5f).toInt()

    override fun onDestroy() {
        try {
            cameraProvider?.unbindAll()
        } catch (_: Exception) {
            // 忽略解绑失败。
        }
        try {
            scanner.close()
        } catch (_: Exception) {
            // 忽略关闭失败。
        }
        analysisExecutor.shutdown()
        super.onDestroy()
    }

    /** 取景框：四周压暗，中间留一个方形观察区。 */
    private class FinderOverlay(context: Context) : View(context) {

        private val dimPaint = Paint().apply { color = Color.parseColor("#A6000000") }
        private val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = 3f * resources.displayMetrics.density
            strokeCap = Paint.Cap.ROUND
        }
        private val rect = RectF()

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val side = (width * 0.72f).coerceAtMost(height * 0.5f)
            val left = (width - side) / 2f
            val top = (height - side) / 2f
            rect.set(left, top, left + side, top + side)

            canvas.drawRect(0f, 0f, width.toFloat(), rect.top, dimPaint)
            canvas.drawRect(0f, rect.bottom, width.toFloat(), height.toFloat(), dimPaint)
            canvas.drawRect(0f, rect.top, rect.left, rect.bottom, dimPaint)
            canvas.drawRect(rect.right, rect.top, width.toFloat(), rect.bottom, dimPaint)

            val corner = side * 0.14f
            // 左上
            canvas.drawLine(rect.left, rect.top, rect.left + corner, rect.top, framePaint)
            canvas.drawLine(rect.left, rect.top, rect.left, rect.top + corner, framePaint)
            // 右上
            canvas.drawLine(rect.right, rect.top, rect.right - corner, rect.top, framePaint)
            canvas.drawLine(rect.right, rect.top, rect.right, rect.top + corner, framePaint)
            // 左下
            canvas.drawLine(rect.left, rect.bottom, rect.left + corner, rect.bottom, framePaint)
            canvas.drawLine(rect.left, rect.bottom, rect.left, rect.bottom - corner, framePaint)
            // 右下
            canvas.drawLine(rect.right, rect.bottom, rect.right - corner, rect.bottom, framePaint)
            canvas.drawLine(rect.right, rect.bottom, rect.right, rect.bottom - corner, framePaint)
        }
    }

    companion object {
        const val EXTRA_RESULT = "scan_result"
        const val EXTRA_FORMAT = "scan_format"
    }
}
