package com.zhchmmx.idutmaterial.web

import android.content.pm.ActivityInfo
import android.os.Bundle
import com.journeyapps.barcodescanner.CaptureActivity

/**
 * ZXing 自带的 CaptureActivity 在库清单里声明了 sensorLandscape，
 * 直接用会横屏扫码。这里强制竖屏，并配合 ScanOptions 指定使用。
 */
class PortraitCaptureActivity : CaptureActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        super.onCreate(savedInstanceState)
    }
}
