package com.mricrogl.android

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewAssetLoader
import java.io.File

class ViewerWebView(context: Context) : WebView(context) {
    interface Host {
        fun onVoxelInfo(json: String)
        fun onViewerReady()
        fun onLoadError(message: String)
        fun onVolumeInfo(json: String)
        fun onFrameChange(json: String)
        fun onSliceTypeChange(mode: String)
        fun onCrosshair(json: String)
        fun onRoiStats(json: String)
        fun onSampleVolume()
    }

    var host: Host? = null

    private val volumesDir = File(context.cacheDir, "nii_out").also { it.mkdirs() }
    private val assetLoader = WebViewAssetLoader.Builder()
        .setDomain("appassets.androidplatform.net")
        .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context))
        .addPathHandler("/volumes/", WebViewAssetLoader.InternalStoragePathHandler(context, volumesDir))
        .build()

    init {
        @SuppressLint("SetJavaScriptEnabled")
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.mediaPlaybackRequiresUserGesture = false
        settings.allowFileAccessFromFileURLs = false
        settings.allowUniversalAccessFromFileURLs = false
        setBackgroundColor(0xFF000000.toInt())
        addJavascriptInterface(AndroidBridge(), "AndroidHost")

        webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val resp = assetLoader.shouldInterceptRequest(request.url)
                if (resp != null) return withNiiMime(request.url.toString(), resp)
                return super.shouldInterceptRequest(view, request)
            }

            @Deprecated("Deprecated in Java")
            override fun shouldInterceptRequest(view: WebView, url: String): WebResourceResponse? {
                val resp = assetLoader.shouldInterceptRequest(android.net.Uri.parse(url))
                if (resp != null) return withNiiMime(url, resp)
                return super.shouldInterceptRequest(view, url)
            }
        }
    }

    private fun withNiiMime(url: String, resp: WebResourceResponse): WebResourceResponse {
        val lower = url.lowercase()
        val mime = when {
            lower.endsWith(".nii.gz") -> "application/gzip"
            lower.endsWith(".nii") -> "application/octet-stream"
            lower.endsWith(".js") -> "application/javascript"
            lower.endsWith(".json") -> "application/json"
            lower.endsWith(".html") -> "text/html"
            else -> resp.mimeType ?: "application/octet-stream"
        }
        resp.mimeType = mime
        return resp
    }

    fun loadViewer() {
        loadUrl("https://appassets.androidplatform.net/assets/viewer/index.html")
    }

    fun eval(js: String) {
        post { evaluateJavascript(js, null) }
    }

    fun loadVolume(fileName: String, colormap: String = "gray") {
        val url = "https://appassets.androidplatform.net/volumes/$fileName"
        eval("window.MRIcroGLBridge && window.MRIcroGLBridge.loadVolume(${json(url)}, ${json(colormap)});")
    }

    fun setSliceType(mode: String) = eval("window.MRIcroGLBridge && window.MRIcroGLBridge.setSliceType(${json(mode)});")

    fun setColormap(name: String) = eval("window.MRIcroGLBridge && window.MRIcroGLBridge.setColormap(${json(name)});")
    fun setWindowLevel(min: Double, max: Double) = eval("window.MRIcroGLBridge && window.MRIcroGLBridge.setWindowLevel($min,$max);")
    fun setClipPlane(azimuth: Double, elevation: Double, depth: Double) = eval("window.MRIcroGLBridge && window.MRIcroGLBridge.setClipPlane($azimuth,$elevation,$depth);")
    fun setSliceFraction(frac: Double) = eval("window.MRIcroGLBridge && window.MRIcroGLBridge.setSliceFraction($frac);")
    fun setFrame4D(frame: Int) = eval("window.MRIcroGLBridge && window.MRIcroGLBridge.setFrame4D($frame);")
    fun resetView() = eval("window.MRIcroGLBridge && window.MRIcroGLBridge.resetView();")
    fun setCrosshairVisible(visible: Boolean) = eval("window.MRIcroGLBridge && window.MRIcroGLBridge.setCrosshairVisible($visible);")
    fun setRoiMode(enabled: Boolean) = eval("window.MRIcroGLBridge && window.MRIcroGLBridge.setRoiMode($enabled);")
    fun clearRoiStats() = eval("window.MRIcroGLBridge && window.MRIcroGLBridge.clearRoiStats();")
    fun setRoiShape(shape: String) = eval("window.MRIcroGLBridge && window.MRIcroGLBridge.setRoiShape(${json(shape)});")
    fun setRoiHistogram(enabled: Boolean) = eval("window.MRIcroGLBridge && window.MRIcroGLBridge.setRoiHistogram($enabled);")

    private fun json(s: String): String = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\""

    private inner class AndroidBridge {
        @JavascriptInterface
        fun onVoxelInfo(json: String) { host?.onVoxelInfo(json) }

        @JavascriptInterface
        fun onViewerReady() { host?.onViewerReady() }

        @JavascriptInterface
        fun onLoadError(message: String) { host?.onLoadError(message) }

        @JavascriptInterface
        fun onVolumeInfo(json: String) { host?.onVolumeInfo(json) }

        @JavascriptInterface
        fun onFrameChange(json: String) { host?.onFrameChange(json) }

        @JavascriptInterface
        fun onSliceTypeChange(mode: String) { host?.onSliceTypeChange(mode) }

        @JavascriptInterface
        fun onCrosshair(json: String) { host?.onCrosshair(json) }

        @JavascriptInterface
        fun onRoiStats(json: String) { host?.onRoiStats(json) }

        @JavascriptInterface
        fun onSampleVolume() { host?.onSampleVolume() }
    }
}
