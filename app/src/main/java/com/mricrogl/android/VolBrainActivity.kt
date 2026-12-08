package com.mricrogl.android

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class VolBrainActivity : ComponentActivity() {
    companion object {
        const val EXTRA_SESSION_DIR = "com.mricrogl.android.volbrain.SESSION_DIR"
        private const val START_URL = "https://volbrain.net/user/submit"
        private const val RESULTS_URL = "https://volbrain.net/user/results"
        private const val HOST = "volbrain.net"
    }

    private var session: VolBrainSession? = null
    private var uploads: List<VolBrainVolume> = emptyList()
    private var webView: WebView? = null
    private var pendingFileCallback: ValueCallback<Array<Uri>>? = null

    private var chooser by mutableStateOf<FileChooserRequest?>(null)
    private var pageProgress by mutableIntStateOf(0)
    private var pageTitle by mutableStateOf("volBrain")
    private var attached by mutableStateOf<Set<String>>(emptySet())
    private var preparingExternal by mutableStateOf(false)
    private var canGoBack by mutableStateOf(false)
    private var canGoForward by mutableStateOf(false)

    private val externalPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val callback = pendingFileCallback
        val current = session
        if (uri == null || current == null) {
            callback?.onReceiveValue(null)
            pendingFileCallback = null
            chooser = null
            return@registerForActivityResult
        }
        preparingExternal = true
        lifecycleScope.launch {
            try {
                val volume = withContext(Dispatchers.IO) {
                    VolBrainSessionStore.addExternal(this@VolBrainActivity, current, uri)
                }
                val updated = current.copy(volumes = current.volumes + volume)
                session = updated
                uploads = updated.volumes
                attach(listOf(volume))
            } catch (e: Exception) {
                toast("Could not add file: ${e.message}")
                pendingFileCallback?.onReceiveValue(null)
                pendingFileCallback = null
                chooser = null
            } finally {
                preparingExternal = false
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.Transparent.toArgb()),
            navigationBarStyle = SystemBarStyle.dark(Color.Transparent.toArgb())
        )

        val sessionDir = intent.getStringExtra(EXTRA_SESSION_DIR)?.let { File(it) }
        session = sessionDir?.let { VolBrainSessionStore.load(this, it) }
        uploads = session?.volumes.orEmpty()

        buildWebView()

        onBackPressedDispatcher.addCallback(this) {
            val wv = webView
            if (wv != null && wv.canGoBack()) wv.goBack() else finish()
        }

        setContent { VolBrainContent() }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun buildWebView() {
        val wv = WebView(this)
        wv.layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        wv.setBackgroundColor(0xFF000000.toInt())

        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            loadsImagesAutomatically = true
            mediaPlaybackRequiresUserGesture = false
            userAgentString = userAgentString.replace("; wv", "")
        }

        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(wv, true)
        }

        wv.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url
                val scheme = uri.scheme?.lowercase()
                if (scheme != "http" && scheme != "https") return false
                val host = uri.host?.lowercase() ?: return false
                if (host == HOST || host.endsWith(".$HOST")) return false
                return try {
                    startActivity(Intent(Intent.ACTION_VIEW, uri))
                    true
                } catch (_: Exception) {
                    true
                }
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                super.onPageStarted(view, url, favicon)
                updateNavigation(view)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                pageTitle = view?.title?.take(80)?.takeIf { it.isNotBlank() } ?: "volBrain"
                updateNavigation(view)
                CookieManager.getInstance().flush()
            }

            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                super.doUpdateVisitedHistory(view, url, isReload)
                updateNavigation(view)
            }
        }

        wv.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                pageProgress = newProgress
            }

            override fun onReceivedTitle(view: WebView?, title: String?) {
                if (!title.isNullOrBlank()) pageTitle = title.take(80)
            }

            override fun onShowFileChooser(
                view: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                if (filePathCallback == null) return false
                pendingFileCallback?.onReceiveValue(null)
                pendingFileCallback = filePathCallback
                val allowMultiple = fileChooserParams?.mode == FileChooserParams.MODE_OPEN_MULTIPLE
                val title = try {
                    fileChooserParams?.title?.toString()
                } catch (_: Exception) {
                    null
                }
                chooser = FileChooserRequest(allowMultiple, title, nextUnattached())
                return true
            }
        }

        wv.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            download(url, userAgent, contentDisposition, mimeType)
        }

        wv.loadUrl(START_URL)
        webView = wv
    }

    private fun updateNavigation(view: WebView?) {
        canGoBack = view?.canGoBack() == true
        canGoForward = view?.canGoForward() == true
    }

    private fun nextUnattached(): VolBrainVolume? =
        uploads.firstOrNull { it.upload.name !in attached } ?: uploads.firstOrNull()

    private fun attach(selected: List<VolBrainVolume>) {
        val callback = pendingFileCallback
        pendingFileCallback = null
        chooser = null
        if (selected.isEmpty()) {
            callback?.onReceiveValue(null)
            return
        }
        val uris = try {
            selected.map { VolBrainSessionStore.uri(this, it.upload) }.toTypedArray()
        } catch (e: Exception) {
            toast("Could not share file: ${e.message}")
            callback?.onReceiveValue(null)
            return
        }
        callback?.onReceiveValue(uris)
        attached = attached + selected.map { it.upload.name }
        toast(
            if (selected.size == 1) "Attached ${selected.first().upload.name}"
            else "Attached ${selected.size} files"
        )
    }

    private fun cancelChooser() {
        pendingFileCallback?.onReceiveValue(null)
        pendingFileCallback = null
        chooser = null
    }

    private fun chooseOther() {
        chooser = null
        try {
            externalPicker.launch(arrayOf("application/gzip", "application/octet-stream", "*/*"))
        } catch (e: Exception) {
            toast("Cannot open file picker: ${e.message}")
            cancelChooser()
        }
    }

    private fun download(url: String, userAgent: String?, contentDisposition: String?, mimeType: String?) {
        try {
            val request = DownloadManager.Request(Uri.parse(url))
            request.setMimeType(mimeType ?: "application/octet-stream")
            request.addRequestHeader(
                "User-Agent",
                userAgent ?: webView?.settings?.userAgentString ?: "Mozilla/5.0"
            )
            CookieManager.getInstance().getCookie(url)?.let { request.addRequestHeader("Cookie", it) }
            request.addRequestHeader("Referer", RESULTS_URL)
            val name = URLUtil.guessFileName(url, contentDisposition, mimeType)
            request.setTitle(name)
            request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                request.setDestinationInExternalPublicDir(
                    Environment.DIRECTORY_DOWNLOADS,
                    "NiiView/volBrain/$name"
                )
                toast("Downloading to Downloads/NiiView/volBrain")
            } else {
                request.setDestinationInExternalFilesDir(
                    this,
                    Environment.DIRECTORY_DOWNLOADS,
                    "volBrain/$name"
                )
                toast("Downloading $name (app storage)")
            }
            val manager = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            manager.enqueue(request)
        } catch (e: Exception) {
            toast("Download failed: ${e.message}")
        }
    }

    override fun onPause() {
        super.onPause()
        CookieManager.getInstance().flush()
    }

    override fun onDestroy() {
        webView?.let { wv ->
            try {
                wv.stopLoading()
                wv.loadUrl("about:blank")
                wv.destroy()
            } catch (_: Exception) {
            }
        }
        webView = null
        super.onDestroy()
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun VolBrainContent() {
        MaterialTheme(
            colorScheme = darkColorScheme(
                background = Color.Black,
                surface = Color(0xFF121212),
                primary = Color(0xFF90CAF9),
                onSurface = Color(0xFFE0E0E0),
                onBackground = Color(0xFFE0E0E0)
            )
        ) {
            Scaffold(
                containerColor = Color.Black,
                topBar = {
                    TopAppBar(
                        title = {
                            Column {
                                Text("volBrain", fontSize = 14.sp)
                                Text(
                                    pageTitle,
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = Color(0xFFB0BEC5)
                                )
                            }
                        },
                        navigationIcon = {
                            IconButton(onClick = { finish() }) {
                                Icon(Icons.Default.Close, contentDescription = "Close")
                            }
                        },
                        actions = {
                            IconButton(onClick = { webView?.goBack() }, enabled = canGoBack) {
                                Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                            }
                            IconButton(onClick = { webView?.goForward() }, enabled = canGoForward) {
                                Icon(Icons.Default.ArrowForward, contentDescription = "Forward")
                            }
                            IconButton(onClick = { webView?.reload() }) {
                                Icon(Icons.Default.Refresh, contentDescription = "Reload")
                            }
                            IconButton(onClick = { webView?.loadUrl(RESULTS_URL) }) {
                                Icon(Icons.Default.Assessment, contentDescription = "Results")
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = Color(0xFF121212),
                            titleContentColor = Color.White,
                            actionIconContentColor = Color(0xFFE0E0E0),
                            navigationIconContentColor = Color(0xFFE0E0E0)
                        )
                    )
                },
                bottomBar = {
                    Surface(color = Color(0xCC111111)) {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 5.dp)) {
                            Text(
                                "${uploads.size} prepared · ${attached.size} attached",
                                fontSize = 10.sp,
                                color = Color(0xFF90CAF9),
                                fontFamily = FontFamily.Monospace
                            )
                            if (uploads.isNotEmpty()) {
                                Text(
                                    uploads.joinToString("  ·  ") { it.upload.name },
                                    fontSize = 9.sp,
                                    color = Color(0xFFB0BEC5),
                                    fontFamily = FontFamily.Monospace,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            ) { padding ->
                Column(
                    Modifier
                        .padding(padding)
                        .fillMaxSize()
                        .background(Color.Black)
                ) {
                    if (pageProgress < 100) {
                        LinearProgressIndicator(
                            progress = { pageProgress / 100f },
                            modifier = Modifier.fillMaxWidth().height(2.dp)
                        )
                    }
                    AndroidView(
                        factory = { webView ?: WebView(this@VolBrainActivity) },
                        modifier = Modifier.weight(1f).fillMaxWidth()
                    )
                }
            }

            chooser?.let { request ->
                VolBrainFileChooserDialog(
                    request = request,
                    volumes = uploads,
                    onAttach = { attach(it) },
                    onChooseOther = { chooseOther() },
                    onCancel = { cancelChooser() }
                )
            }

            if (preparingExternal) {
                AlertDialog(
                    onDismissRequest = {},
                    title = { Text("Adding file…") },
                    text = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(12.dp))
                            Text("Copying the selected volume", fontSize = 13.sp)
                        }
                    },
                    confirmButton = {}
                )
            }
        }
    }

}

private data class FileChooserRequest(
    val allowMultiple: Boolean,
    val title: String?,
    val suggested: VolBrainVolume?,
)

@Composable
private fun VolBrainFileChooserDialog(
    request: FileChooserRequest,
    volumes: List<VolBrainVolume>,
    onAttach: (List<VolBrainVolume>) -> Unit,
    onChooseOther: () -> Unit,
    onCancel: () -> Unit,
) {
    val initial = remember(request) {
        request.suggested?.let { setOf(it.upload.name) } ?: emptySet()
    }
    var selected by remember(request) { mutableStateOf(initial) }

    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(request.title?.takeIf { it.isNotBlank() } ?: "Attach a volume") },
        text = {
            Column {
                Text(
                    "Choose the file volBrain should use for this slot. Files were copied and renamed anonymously.",
                    fontSize = 11.sp,
                    color = Color(0xFFB0BEC5)
                )
                Spacer(Modifier.height(8.dp))
                if (volumes.isEmpty()) {
                    Text("No prepared volumes. Choose another file from storage.", fontSize = 12.sp)
                }
                Column(
                    Modifier
                        .heightIn(max = 320.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    volumes.forEach { volume ->
                        val isSelected = volume.upload.name in selected
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selected = if (request.allowMultiple) {
                                        if (isSelected) selected - volume.upload.name
                                        else selected + volume.upload.name
                                    } else {
                                        setOf(volume.upload.name)
                                    }
                                }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (request.allowMultiple) {
                                Checkbox(
                                    checked = isSelected,
                                    onCheckedChange = { on ->
                                        selected = if (on) selected + volume.upload.name
                                        else selected - volume.upload.name
                                    }
                                )
                            } else {
                                RadioButton(
                                    selected = isSelected,
                                    onClick = { selected = setOf(volume.upload.name) }
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "${volume.tag} · ${volume.sourceName}",
                                    fontSize = 12.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    volume.upload.name,
                                    fontSize = 10.sp,
                                    color = Color(0xFF90CAF9),
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onAttach(volumes.filter { it.upload.name in selected }) },
                enabled = selected.isNotEmpty()
            ) {
                Text(if (request.allowMultiple) "Attach selected" else "Attach")
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onChooseOther) { Text("Other file…") }
                TextButton(onClick = onCancel) { Text("Cancel") }
            }
        }
    )
}
