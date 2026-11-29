# Keep WebView JS interface members if any are added later.
-keepclassmembers class com.zhchmmx.idutmaterial.web.** {
    @android.webkit.JavascriptInterface <methods>;
}
