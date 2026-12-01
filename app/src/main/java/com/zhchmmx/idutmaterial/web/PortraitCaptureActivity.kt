package com.zhchmmx.idutmaterial.web

import android.content.pm.ActivityInfo
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import com.google.zxing.BarcodeFormat
import com.google.zxing.DecodeHintType
import com.journeyapps.barcodescanner.CaptureActivity
import com.journeyapps.barcodescanner.DefaultDecoderFactory
import com.journeyapps.barcodescanner.DecoratedBarcodeView
import com.journeyapps.barcodescanner.camera.CameraSettings

/**
 * 扫码取景页：强制竖屏，并针对玉兰卡机具上的二维码做几处优化。
 *
 * 官方 i大工 的 QRDecodeActivity 会自己配置相机（768 预览、连续对焦、
 * TRY_HARDER 解码）。ZXing 默认的 CaptureActivity 是给商品条码用的，
 * 直接拿来扫屏幕上偏小、带反光的收款码，识别会明显偏慢，所以这里：
 *   1. 连续对焦 + 测光，近距离也能合焦；
 *   2. 解码器只保留二维码，并打开 TRY_HARDER，用两个线程解码；
 *   3. 加一个手电筒开关，机具屏幕反光或食堂光线暗时可以补光。
 */
class PortraitCaptureActivity : CaptureActivity() {

    private var torchOn = false

    override fun onCreate(savedInstanceState: Bundle?) {
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        super.onCreate(savedInstanceState)
        val view = findViewById<View>(R_ID_BARCODE_SCANNER) as? DecoratedBarcodeView ?: return
        tuneDecoder(view)
        tuneCamera(view)
        addTorchButton(view)
    }

    /**
     * 库默认的解码器会尝试十几种码制、不开任何 hint，每一帧都在全格式上暴力试。
     * 玉兰卡机具上只有二维码，这里只留 QR，并打开 TRY_HARDER（更耐心地找定位图案），
     * 用两个线程并行解码。
     */
    private fun tuneDecoder(view: DecoratedBarcodeView) {
        view.decoderFactory = DefaultDecoderFactory(
            setOf(BarcodeFormat.QR_CODE),
            mapOf(
                DecodeHintType.TRY_HARDER to true,
                DecodeHintType.CHARACTER_SET to "UTF-8"
            ),
            null,
            2
        )
    }

    private fun tuneCamera(view: DecoratedBarcodeView) {
        val settings = view.cameraSettings ?: CameraSettings()
        settings.focusMode = CameraSettings.FocusMode.CONTINUOUS
        settings.isContinuousFocusEnabled = true
        settings.isAutoFocusEnabled = true
        settings.isMeteringEnabled = true
        settings.isBarcodeSceneModeEnabled = true
        view.cameraSettings = settings
    }

    private fun addTorchButton(view: DecoratedBarcodeView) {
        val button = TextView(this).apply {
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
            setOnClickListener {
                torchOn = !torchOn
                if (torchOn) view.setTorchOn() else view.setTorchOff()
                text = if (torchOn) "关闭手电" else "手电筒"
            }
        }
        val params = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            bottomMargin = dp(104)
        }
        view.addView(button, params)
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density + 0.5f).toInt()

    private companion object {
        // ZXing 库里的取景控件 id；本工程开了 nonTransitiveRClass，直接引用库的 R。
        val R_ID_BARCODE_SCANNER: Int = com.google.zxing.client.android.R.id.zxing_barcode_scanner
    }
}
