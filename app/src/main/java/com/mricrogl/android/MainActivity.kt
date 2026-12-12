package com.mricrogl.android

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.lifecycleScope
import com.mricrogl.android.ui.ViewerScreen
import com.mricrogl.android.ui.ViewerState
import com.mricrogl.android.ui.VolBrainConsentDialog
import com.mricrogl.android.ui.VolBrainPrepareSheet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File

data class DicomSeriesInfo(
    val crc: Double,
    val label: String,
    val files: Int,
    val modality: String,
    val isScout: Boolean = false,
)

class MainActivity : ComponentActivity() {
    private lateinit var state: ViewerState

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.Transparent.toArgb()),
            navigationBarStyle = SystemBarStyle.dark(Color.Transparent.toArgb())
        )
        state = ViewerState()
        val incomingNifti = handleIncomingIntent(intent)
        setContent {
            val ctx = LocalContext.current
            val scope = rememberCoroutineScope()
            var showVolBrainPrep by remember { mutableStateOf(false) }
            var consentFiles by remember { mutableStateOf<List<File>?>(null) }

            val openFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
                if (uri != null) importFolder(uri, state)
            }
            val openZip = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
                if (uri != null) importZip(uri, state)
            }
            val openNifti = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
                if (uri != null) importNifti(uri, state)
            }
            val openNiftiFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
                if (uri != null) importNiftiFolder(uri, state)
            }

            LaunchedEffect(incomingNifti) {
                incomingNifti?.let { uri ->
                    openIncomingIntent(uri)
                }
            }

            ViewerScreen(
                state = state,
                onOpenFolder = { openFolder.launch(null) },
                onOpenZip = { openZip.launch("application/zip") },
                onOpenNifti = { openNifti.launch(arrayOf("application/gzip", "application/octet-stream", "*/*")) },
                onOpenNiftiFolder = { openNiftiFolder.launch(null) },
                onExport = { exportActive(state) },
                onSendToVolBrain = { showVolBrainPrep = true },
                onSeriesSelected = { file -> loadSeries(file, state) },
                onLog = { msg -> scope.launch { state.appendLog(msg) } }
            )

            if (showVolBrainPrep) {
                VolBrainPrepareSheet(
                    files = state.series.value,
                    active = state.activeSeries.value,
                    onDismiss = { showVolBrainPrep = false },
                    onPrepare = { selected ->
                        showVolBrainPrep = false
                        if (hasVolBrainConsent()) {
                            prepareAndOpenVolBrain(selected, state)
                        } else {
                            consentFiles = selected
                        }
                    }
                )
            }

            consentFiles?.let { selected ->
                VolBrainConsentDialog(
                    onAccept = {
                        setVolBrainConsent()
                        consentFiles = null
                        prepareAndOpenVolBrain(selected, state)
                    },
                    onDecline = { consentFiles = null }
                )
            }
        }
    }

    private fun importFolder(uri: Uri, state: ViewerState) {
        lifecycleScope.launch {
            state.busy.value = true
            state.appendLog("Importing DICOM folder...")
            try {
                val inDir = withContext(Dispatchers.IO) { StorageManager.stageDocumentTree(this@MainActivity, uri) }
                promptAndConvert(inDir, state)
            } catch (e: Exception) {
                state.appendLog("Folder import failed: ${e.message}")
                toast("Import failed: ${e.message}")
            } finally { state.busy.value = false }
        }
    }

    private fun importZip(uri: Uri, state: ViewerState) {
        lifecycleScope.launch {
            state.busy.value = true
            state.appendLog("Importing ZIP...")
            try {
                val inDir = withContext(Dispatchers.IO) { StorageManager.stageZip(this@MainActivity, uri) }
                promptAndConvert(inDir, state)
            } catch (e: Exception) {
                state.appendLog("ZIP import failed: ${e.message}")
                toast("Import failed: ${e.message}")
            } finally { state.busy.value = false }
        }
    }

    private fun importNifti(uri: Uri, state: ViewerState) {
        lifecycleScope.launch {
            state.busy.value = true
            state.appendLog("Importing NIfTI...")
            try {
                withContext(Dispatchers.IO) {
                    StorageManager.cleanWorkDirs(this@MainActivity)
                    StorageManager.stageNifti(this@MainActivity, uri)
                }
                refreshSeries(state, autoLoad = true)
                state.appendLog("NIfTI ready.")
            } catch (e: Exception) {
                state.appendLog("NIfTI import failed: ${e.message}")
                toast("Import failed: ${e.message}")
            } finally { state.busy.value = false }
        }
    }

    private fun importNiftiFolder(uri: Uri, state: ViewerState) {
        lifecycleScope.launch {
            state.busy.value = true
            state.appendLog("Importing NIfTI folder...")
            try {
                val count = withContext(Dispatchers.IO) {
                    StorageManager.stageNiftiFolder(this@MainActivity, uri)
                }
                if (count == 0) {
                    state.appendLog("No NIfTI files found in that folder.")
                    toast("No NIfTI files found")
                    return@launch
                }
                refreshSeries(state, autoLoad = true)
                state.appendLog("NIfTI folder ready: $count volume(s).")
            } catch (e: Exception) {
                state.appendLog("NIfTI folder import failed: ${e.message}")
                toast("Import failed: ${e.message}")
            } finally { state.busy.value = false }
        }
    }

    private suspend fun promptAndConvert(inDir: File, state: ViewerState) {
        val outDir = withContext(Dispatchers.IO) { StorageManager.niiOutDir(this@MainActivity) }
        state.appendLog("Scanning DICOM series...")
        val series = withContext(Dispatchers.IO) {
            outDir.mkdirs()
            val json = Dcm2NiixBridge.listSeries(inDir.absolutePath, outDir.absolutePath) { line ->
                lifecycleScope.launch(Dispatchers.Main) { state.appendLog(line) }
            }
            parseSeriesList(json)
        }
        if (series.isEmpty()) {
            state.appendLog("No DICOM series found, converting all...")
            convertAndRefresh(inDir, state, null)
            return
        }
        val convertible = series.filterNot { it.isScout }
        if (convertible.isEmpty()) {
            state.appendLog("Only scout/localizer series found; nothing imported.")
            toast("Only scout/localizer series found")
            return
        }
        val labels = convertible.map { s -> "${s.modality} ${s.label} (${s.files} files)" }.toTypedArray()
        val checked = BooleanArray(convertible.size) { i -> i == 0 }
        val selected = kotlinx.coroutines.suspendCancellableCoroutine<List<DicomSeriesInfo>?> { cont ->
            runOnUiThread {
                val builder = android.app.AlertDialog.Builder(this)
                    .setTitle("Select series to convert")
                    .setMultiChoiceItems(labels, checked) { _, which, isChecked -> checked[which] = isChecked }
                    .setPositiveButton("Convert") { _, _ ->
                        val picked = convertible.filterIndexed { i, _ -> checked[i] }
                        cont.resumeWith(Result.success(picked.ifEmpty { null }))
                    }
                    .setNeutralButton("All") { _, _ -> cont.resumeWith(Result.success(convertible)) }
                    .setNegativeButton("Cancel") { _, _ -> cont.resumeWith(Result.success(null)) }
                    .setOnCancelListener { cont.resumeWith(Result.success(null)) }

                val dialog = builder.create()
                dialog.setOnShowListener {
                    val quarterScreen = (resources.displayMetrics.heightPixels / 4).coerceAtLeast(1)
                    dialog.listView?.apply {
                        layoutParams = (layoutParams ?: android.view.ViewGroup.LayoutParams(
                            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                            quarterScreen
                        )).apply { height = quarterScreen }
                        isVerticalScrollBarEnabled = true
                        isVerticalFadingEdgeEnabled = true
                        isFastScrollEnabled = true
                        isFastScrollAlwaysVisible = true
                        isScrollbarFadingEnabled = false
                        overScrollMode = android.view.View.OVER_SCROLL_IF_CONTENT_SCROLLS
                        requestLayout()
                    }
                }
                dialog.show()
            }
        }
        if (selected == null) {
            state.appendLog("Conversion canceled.")
            return
        }
        convertAndRefresh(inDir, state, selected.map { it.crc }.toDoubleArray())
    }

    private fun parseSeriesList(json: String): List<DicomSeriesInfo> {
        return try {
            val arr = JSONArray(json)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val crc = o.optString("CRC").toDoubleOrNull() ?: o.optDouble("CRC").takeIf { !it.isNaN() } ?: return@mapNotNull null
                val desc = o.optString("SeriesDescription").ifBlank { o.optString("ProtocolName") }
                val num = o.optInt("SeriesNumber", 0)
                val label = if (desc.isNotBlank()) "#$num $desc" else "#$num"
                val files = o.optInt("Files", 0)
                val mod = o.optString("Modality").ifBlank { "?" }
                DicomSeriesInfo(crc, label, files, mod, isScoutSeries(desc))
            }
        } catch (_: Exception) { emptyList() }
    }

    private fun isScoutSeries(description: String): Boolean {
        val d = description.lowercase()
        if (d.isBlank()) return false
        if (d.contains("scout") || d.contains("localizer") || d.contains("localiser") ||
            d.contains("locator") || d.contains("survey")
        ) return true
        return Regex("(^|[^a-z])loc([^a-z]|$)").containsMatchIn(d)
    }

    private suspend fun convertAndRefresh(inDir: File, state: ViewerState, series: DoubleArray? = null) {
        withContext(Dispatchers.IO) {
            StorageManager.niiOutDir(this@MainActivity).deleteRecursively()
            StorageManager.niiOutDir(this@MainActivity).mkdirs()
        }
        val outDir = StorageManager.niiOutDir(this@MainActivity)
        state.appendLog("Running dcm2niix...")
        val status = withContext(Dispatchers.IO) {
            if (series == null) {
                Dcm2NiixBridge.convertDirectory(inDir.absolutePath, outDir.absolutePath) { line ->
                    lifecycleScope.launch(Dispatchers.Main) { state.appendLog(line) }
                }
            } else {
                Dcm2NiixBridge.convertSeries(inDir.absolutePath, outDir.absolutePath, series) { line ->
                    lifecycleScope.launch(Dispatchers.Main) { state.appendLog(line) }
                }
            }
        }
        state.appendLog("dcm2niix status: $status")
        refreshSeries(state, autoLoad = true)
    }

    private suspend fun refreshSeries(state: ViewerState, autoLoad: Boolean) {
        val files = withContext(Dispatchers.IO) { StorageManager.listNiftiFiles(this@MainActivity) }
        state.series.value = files
        if (files.isEmpty()) {
            state.appendLog("No NIfTI volumes found.")
            return
        }
        state.appendLog("Found ${files.size} volume(s).")
        if (autoLoad) loadSeries(files.first(), state)
    }

    private fun loadSeries(file: File, state: ViewerState) {
        state.activeSeries.value = file
        state.volumeFrames.intValue = 1
        state.currentFrame.intValue = 0
        state.sliceType.value = "mpr"
        state.sliceFraction.floatValue = 0.5f
        state.roiStats.value = null
        state.showingSample.value = false
        state.bValues.value = parseBvals(file)
        state.pendingVolume.value = file.name
        if (state.viewerReady.value) {
            state.webViewRef.value?.loadVolume(file.name, state.colormap.value)
            state.pendingVolume.value = null
        }
        state.appendLog("Loading ${file.name}")
    }

    private fun parseBvals(niiFile: File): List<Int>? {
        val base = StorageManager.niiBaseName(niiFile.name)
        val bval = File(niiFile.parentFile, "$base.bval")
        if (!bval.exists()) return null
        return try {
            bval.readText().trim().split(Regex("\\s+")).filter { it.isNotBlank() }.mapNotNull {
                it.toDoubleOrNull()?.toInt()
            }.takeIf { it.isNotEmpty() }
        } catch (_: Exception) { null }
    }

    private fun exportActive(state: ViewerState) {
        val file = state.activeSeries.value ?: run { toast("No active volume"); return }
        lifecycleScope.launch {
            state.busy.value = true
            try {
                val names = withContext(Dispatchers.IO) { StorageManager.exportToDownloads(this@MainActivity, file) }
                state.appendLog("Exported: ${names.joinToString()}")
                toast("Exported to Downloads/MRIcroGL")
            } catch (e: Exception) {
                state.appendLog("Export failed: ${e.message}")
                toast("Export failed: ${e.message}")
            } finally { state.busy.value = false }
        }
    }

    private fun hasVolBrainConsent(): Boolean =
        getSharedPreferences("volbrain", MODE_PRIVATE).getBoolean("consent", false)

    private fun setVolBrainConsent() {
        getSharedPreferences("volbrain", MODE_PRIVATE).edit().putBoolean("consent", true).apply()
    }

    private fun prepareAndOpenVolBrain(files: List<File>, state: ViewerState) {
        if (files.isEmpty()) {
            toast("No volumes selected")
            return
        }
        lifecycleScope.launch {
            state.busy.value = true
            try {
                val session = withContext(Dispatchers.IO) {
                    VolBrainSessionStore.cleanup(this@MainActivity)
                    VolBrainSessionStore.create(this@MainActivity, files) { line ->
                        lifecycleScope.launch(Dispatchers.Main) { state.appendLog(line) }
                    }
                }
                state.appendLog("Prepared ${session.volumes.size} volume(s) for volBrain.")
                startActivity(
                    Intent(this@MainActivity, VolBrainActivity::class.java)
                        .putExtra(VolBrainActivity.EXTRA_SESSION_DIR, session.dir.absolutePath)
                )
            } catch (e: Exception) {
                state.appendLog("volBrain preparation failed: ${e.message}")
                toast("Could not prepare: ${e.message}")
            } finally {
                state.busy.value = false
            }
        }
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    private fun openIncomingIntent(uri: Uri) {
        val name = uri.lastPathSegment ?: queryDisplayName(uri) ?: ""
        if (name.endsWith(".zip", ignoreCase = true)) {
            importZip(uri, state)
            return
        }
        state.busy.value = true
        state.appendLog("Opening $name...")
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    StorageManager.cleanWorkDirs(this@MainActivity)
                    StorageManager.stageNifti(this@MainActivity, uri)
                }
                refreshSeries(state, autoLoad = true)
                state.appendLog("NIfTI opened.")
            } catch (e: Exception) {
                state.appendLog("Open failed: ${e.message}")
                toast("Open failed: ${e.message}")
            } finally {
                state.busy.value = false
            }
        }
    }

    private fun handleIncomingIntent(intent: Intent): Uri? {
        val action = intent.action
        val data = intent.data
        if ((action == Intent.ACTION_VIEW || action == Intent.ACTION_SEND) && data != null) {
            val name = data.lastPathSegment ?: queryDisplayName(data) ?: ""
            if (name.endsWith(".nii", ignoreCase = true) ||
                name.endsWith(".nii.gz", ignoreCase = true) ||
                name.endsWith(".zip", ignoreCase = true)
            ) {
                return data
            }
            val type = intent.type
            if (type != null && (type == "application/octet-stream" ||
                type == "application/gzip" ||
                type == "application/x-nifti" ||
                type == "application/zip"
            )) {
                return data
            }
        }
        return null
    }

    private fun queryDisplayName(uri: Uri): String? {
        return try {
            contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) c.getString(idx) else null
                } else null
            }
        } catch (_: Exception) {
            null
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val uri = handleIncomingIntent(intent)
        if (uri != null) {
            openIncomingIntent(uri)
        }
    }
}
