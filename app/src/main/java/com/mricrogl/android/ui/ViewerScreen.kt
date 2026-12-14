package com.mricrogl.android.ui

import android.annotation.SuppressLint
import android.view.ViewGroup
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.mricrogl.android.ViewerWebView
import java.io.File
import kotlin.math.roundToInt

class ViewerState {
    val series = mutableStateOf<List<File>>(emptyList())
    val activeSeries = mutableStateOf<File?>(null)
    val busy = mutableStateOf(false)
    val logLines = mutableStateListOf<String>()
    val voxelInfo = mutableStateOf("X: -  Y: -  Z: - mm | Value: -")
    val colormap = mutableStateOf("gray")
    val sliceType = mutableStateOf("mpr")
    val sliceFraction = mutableFloatStateOf(0.5f)
    val crosshairVisible = mutableStateOf(true)
    val roiMode = mutableStateOf(false)
    val roiHistogram = mutableStateOf(false)
    val roiStats = mutableStateOf<RoiStats?>(null)
    val showingSample = mutableStateOf(false)

    // Persistent window/level and 3D clip state
    val wlMin = mutableFloatStateOf(0f)
    val wlMax = mutableFloatStateOf(255f)
    val clipDepth = mutableFloatStateOf(0f)
    val clipAz = mutableFloatStateOf(180f)
    val clipEl = mutableFloatStateOf(40f)

    val webViewRef = mutableStateOf<ViewerWebView?>(null)
    val pendingVolume = mutableStateOf<String?>(null)
    val viewerReady = mutableStateOf(false)
    val drawerOpen = mutableStateOf(true)
    val volumeFrames = mutableIntStateOf(1)
    val currentFrame = mutableIntStateOf(0)
    val bValues = mutableStateOf<List<Int>?>(null)

    fun appendLog(line: String) {
        val clean = line.trim()
        if (clean.isEmpty()) return
        logLines.add(clean)
        while (logLines.size > 300) logLines.removeAt(0)
    }

    fun loadPreferences(context: android.content.Context) {
        val prefs = context.getSharedPreferences("viewer_state", android.content.Context.MODE_PRIVATE)
        colormap.value = prefs.getString("colormap", "gray") ?: "gray"
        sliceType.value = prefs.getString("sliceType", "mpr") ?: "mpr"
        crosshairVisible.value = prefs.getBoolean("crosshairVisible", true)
        sliceFraction.value = prefs.getFloat("sliceFraction", 0.5f)
        wlMin.value = prefs.getFloat("wlMin", 0f)
        wlMax.value = prefs.getFloat("wlMax", 255f)
        clipDepth.value = prefs.getFloat("clipDepth", 0f)
        clipAz.value = prefs.getFloat("clipAz", 180f)
        clipEl.value = prefs.getFloat("clipEl", 40f)
    }

    fun savePreferences(context: android.content.Context) {
        val prefs = context.getSharedPreferences("viewer_state", android.content.Context.MODE_PRIVATE)
        prefs.edit()
            .putString("colormap", colormap.value)
            .putString("sliceType", sliceType.value)
            .putBoolean("crosshairVisible", crosshairVisible.value)
            .putFloat("sliceFraction", sliceFraction.value)
            .putFloat("wlMin", wlMin.value)
            .putFloat("wlMax", wlMax.value)
            .putFloat("clipDepth", clipDepth.value)
            .putFloat("clipAz", clipAz.value)
            .putFloat("clipEl", clipEl.value)
            .apply()
    }
}

data class RoiStats(
    val n: Int,
    val mean: Double,
    val min: Double,
    val max: Double,
    val stdev: Double,
    val skew: Double,
    val kurt: Double,
    val p10: Double,
    val p75: Double,
    val p90: Double,
    val histogramBins: List<Int>? = null,
    val histogramBinMin: Double? = null,
    val histogramBinMax: Double? = null,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ViewerScreen(
    state: ViewerState,
    onOpenFolder: () -> Unit,
    onOpenZip: () -> Unit,
    onOpenNifti: () -> Unit,
    onOpenNiftiFolder: () -> Unit,
    onExport: () -> Unit,
    onSendToVolBrain: () -> Unit,
    onSeriesSelected: (File) -> Unit,
    onLog: (String) -> Unit,
) {
    val darkColors = darkColorScheme(
        background = Color.Black, surface = Color(0xFF121212), primary = Color(0xFF90CAF9),
        onSurface = Color(0xFFE0E0E0), onBackground = Color(0xFFE0E0E0)
    )
    MaterialTheme(colorScheme = darkColors) {
        val ctx = LocalContext.current
        LaunchedEffect(
            state.colormap.value, state.sliceType.value, state.crosshairVisible.value,
            state.sliceFraction.value, state.wlMin.value, state.wlMax.value,
            state.clipDepth.value, state.clipAz.value, state.clipEl.value
        ) {
            state.savePreferences(ctx)
        }

        Scaffold(
            containerColor = Color.Black,
            contentWindowInsets = WindowInsets.systemBars
        ) { innerPadding ->
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .background(Color.Black)
            ) {
                ViewerWebViewHost(state = state, onLog = onLog)

                Column(Modifier.fillMaxWidth().align(Alignment.TopCenter)) {
                    TopBar(state, onOpenFolder, onOpenZip, onOpenNifti, onOpenNiftiFolder, onExport, onSendToVolBrain, onSeriesSelected)
                    VoxelStrip(state.voxelInfo.value)
                    ViewerToggles(state)
                    if (state.showingSample.value) {
                        TutorialHint(state)
                    }
                    if (state.busy.value) {
                        LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
                    }
                }

                RoiStatsPanel(
                    state = state,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 10.dp, end = 10.dp)
                )

                BValueOverlay(
                    state = state,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(start = 8.dp, top = 96.dp)
                )

                SliceScrollOverlay(
                    state = state,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(top = 96.dp, bottom = 96.dp, end = 4.dp)
                )

                if (state.drawerOpen.value) {
                    Box(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .imePadding()
                    ) {
                        ControlDrawer(state)
                    }
                }

                SmallFloatingActionButton(
                    onClick = { state.drawerOpen.value = !state.drawerOpen.value },
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(16.dp),
                    containerColor = Color(0xCC222222),
                    contentColor = Color.White
                ) { Icon(Icons.Default.Menu, contentDescription = "Toggle controls") }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ViewerWebViewHost(state: ViewerState, onLog: (String) -> Unit) {
    AndroidView(
        factory = { ctx ->
            ViewerWebView(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                host = object : ViewerWebView.Host {
                    override fun onVoxelInfo(json: String) {
                        post { state.voxelInfo.value = formatVoxel(json) }
                    }
                    override fun onViewerReady() {
                        post {
                            onLog("Viewer ready.")
                            state.viewerReady.value = true
                            state.pendingVolume.value?.let { name ->
                                state.webViewRef.value?.loadVolume(name, state.colormap.value)
                                state.pendingVolume.value = null
                            }
                        }
                    }
                    override fun onLoadError(message: String) { post { onLog("Viewer error: $message") } }
                    override fun onVolumeInfo(json: String) {
                        post {
                            try {
                                val obj = org.json.JSONObject(json)
                                state.volumeFrames.intValue = obj.optInt("nFrame4D", 1).coerceAtLeast(1)
                                state.currentFrame.intValue = obj.optInt("frame4D", 0).coerceAtLeast(0)
                            } catch (_: Exception) {}
                        }
                    }
                    override fun onFrameChange(json: String) {
                        post {
                            try {
                                val obj = org.json.JSONObject(json)
                                state.currentFrame.intValue = obj.optInt("frame4D", 0).coerceAtLeast(0)
                                state.volumeFrames.intValue = obj.optInt("nFrame4D", state.volumeFrames.intValue).coerceAtLeast(1)
                            } catch (_: Exception) {}
                        }
                    }
                    override fun onSliceTypeChange(mode: String) {
                        post { state.sliceType.value = mode }
                    }
                    override fun onCrosshair(json: String) {
                        post {
                            try {
                                val obj = org.json.JSONObject(json)
                                val axis = obj.optInt("axis", -1)
                                val frac = obj.optJSONArray("frac")
                                if (axis in 0..2 && frac != null) {
                                    val value = frac.optDouble(axis, Double.NaN)
                                    if (value.isFinite()) {
                                        state.sliceFraction.floatValue = value.toFloat().coerceIn(0f, 1f)
                                    }
                                }
                            } catch (_: Exception) {}
                        }
                    }
                    override fun onRoiStats(json: String) {
                        post {
                            if (json.isBlank()) {
                                state.roiStats.value = null
                                return@post
                            }
                            try {
                                val obj = org.json.JSONObject(json)
                                var bins: List<Int>? = null
                                var binMin: Double? = null
                                var binMax: Double? = null
                                if (!obj.isNull("histogramBins")) {
                                    val arr = obj.getJSONArray("histogramBins")
                                    bins = (0 until arr.length()).mapNotNull { i -> arr.optInt(i, -1) }.takeIf { it.all { it >= 0 } }
                                    val bMin = obj.optDouble("histogramBinMin", Double.NaN)
                                    val bMax = obj.optDouble("histogramBinMax", Double.NaN)
                                    binMin = if (java.lang.Double.isFinite(bMin) && !bMin.isNaN()) bMin else null
                                    binMax = if (java.lang.Double.isFinite(bMax) && !bMax.isNaN()) bMax else null
                                }
                                state.roiStats.value = RoiStats(
                                    n = obj.optInt("n", 0),
                                    mean = obj.optDouble("mean", Double.NaN),
                                    min = obj.optDouble("min", Double.NaN),
                                    max = obj.optDouble("max", Double.NaN),
                                    stdev = obj.optDouble("stdev", Double.NaN),
                                    skew = obj.optDouble("skew", Double.NaN),
                                    kurt = obj.optDouble("kurt", Double.NaN),
                                    p10 = obj.optDouble("p10", Double.NaN),
                                    p75 = obj.optDouble("p75", Double.NaN),
                                    p90 = obj.optDouble("p90", Double.NaN),
                                    histogramBins = bins,
                                    histogramBinMin = binMin,
                                    histogramBinMax = binMax,
                                )
                            } catch (_: Exception) {
                                state.roiStats.value = null
                            }
                        }
                    }
                    override fun onSampleVolume() {
                        post { state.showingSample.value = true }
                    }
                }
                state.webViewRef.value = this
                loadViewer()
            }
        },
        modifier = Modifier.fillMaxSize()
    )
}

private fun formatVoxel(json: String): String {
    return try {
        val obj = org.json.JSONObject(json)
        val mm = obj.optJSONArray("mm")
        val valNum = if (obj.isNull("val")) null else obj.optDouble("val")
        val x = mm?.optDouble(0)?.let { fmt(it) } ?: "-"
        val y = mm?.optDouble(1)?.let { fmt(it) } ?: "-"
        val z = mm?.optDouble(2)?.let { fmt(it) } ?: "-"
        val v = valNum?.let { fmt(it) } ?: "-"
        "X: $x  Y: $y  Z: $z mm | Value: $v"
    } catch (_: Exception) { "X: -  Y: -  Z: - mm | Value: -" }
}

private fun fmt(v: Double): String = if (v.isFinite()) String.format("%.1f", v) else "-"

@Composable
private fun BValueOverlay(state: ViewerState, modifier: Modifier = Modifier) {
    val bvals = state.bValues.value ?: return
    if (state.volumeFrames.intValue <= 1 || bvals.isEmpty()) return
    val unique = bvals.distinct().sorted()
    val currentB = bvals.getOrNull(state.currentFrame.intValue)
    Surface(
        modifier = modifier.alpha(0.78f),
        color = Color(0x88222222),
        shape = RoundedCornerShape(10.dp)
    ) {
        Column(Modifier.padding(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("b=${currentB ?: "-"}", color = Color.White, fontSize = 11.sp)
            unique.take(8).forEach { b ->
                val selected = currentB == b
                SmallFloatingActionButton(
                    onClick = {
                        val idx = bvals.indexOf(b)
                        if (idx >= 0) state.webViewRef.value?.setFrame4D(idx)
                    },
                    containerColor = if (selected) Color(0xCC90CAF9) else Color(0xAA333333),
                    contentColor = if (selected) Color.Black else Color.White,
                    modifier = Modifier.size(34.dp)
                ) {
                    Text("$b", fontSize = 9.sp)
                }
            }
        }
    }
}

@Composable
private fun SliceScrollOverlay(state: ViewerState, modifier: Modifier = Modifier) {
    if ((state.activeSeries.value == null && !state.showingSample.value) || state.sliceType.value == "3d") return
    var dragging by remember { mutableStateOf(false) }
    val thumbHeight = 52.dp
    val thumbPx = with(LocalDensity.current) { thumbHeight.toPx() }

    BoxWithConstraints(
        modifier = modifier
            .width(24.dp)
            .fillMaxHeight()
            .alpha(if (dragging) 1f else 0.65f)
            .pointerInput(state.activeSeries.value, thumbPx) {
                detectVerticalDragGestures(
                    onDragStart = { dragging = true },
                    onDragEnd = { dragging = false },
                    onDragCancel = { dragging = false }
                ) { _, dragAmount ->
                    val travel = (size.height.toFloat() - thumbPx).coerceAtLeast(1f)
                    val next = (state.sliceFraction.floatValue + dragAmount / travel).coerceIn(0f, 1f)
                    state.sliceFraction.floatValue = next
                    state.webViewRef.value?.setSliceFraction(next.toDouble())
                }
            },
        contentAlignment = Alignment.Center
    ) {
        val travel = (constraints.maxHeight.toFloat() - thumbPx).coerceAtLeast(0f)
        Box(
            Modifier
                .width(4.dp)
                .fillMaxHeight()
                .background(Color(0x33FFFFFF), RoundedCornerShape(2.dp))
        )
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .offset { IntOffset(0, (travel * state.sliceFraction.floatValue).roundToInt()) }
                .width(12.dp)
                .height(thumbHeight)
                .background(
                    if (dragging) Color(0xFF90CAF9) else Color(0xCCB0BEC5),
                    RoundedCornerShape(6.dp)
                )
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TopBar(
    state: ViewerState,
    onOpenFolder: () -> Unit,
    onOpenZip: () -> Unit,
    onOpenNifti: () -> Unit,
    onOpenNiftiFolder: () -> Unit,
    onExport: () -> Unit,
    onSendToVolBrain: () -> Unit,
    onSeriesSelected: (File) -> Unit,
) {
    var importMenu by remember { mutableStateOf(false) }
    var seriesMenu by remember { mutableStateOf(false) }
    var exportMenu by remember { mutableStateOf(false) }
    val seriesMenuMaxHeight = (LocalConfiguration.current.screenHeightDp / 4).dp
    val seriesScrollState = rememberScrollState()
    val menuSurface = MaterialTheme.colorScheme.surface
    Surface(color = Color(0xCC111111), tonalElevation = 2.dp) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box {
                TextButton(onClick = { importMenu = true }) { Text("Import") }
                DropdownMenu(expanded = importMenu, onDismissRequest = { importMenu = false }) {
                    DropdownMenuItem(text = { Text("Open DICOM Folder") }, onClick = { importMenu = false; onOpenFolder() })
                    DropdownMenuItem(text = { Text("Open ZIP Study") }, onClick = { importMenu = false; onOpenZip() })
                    DropdownMenuItem(text = { Text("Open NIfTI (.nii.gz)") }, onClick = { importMenu = false; onOpenNifti() })
                    DropdownMenuItem(text = { Text("Open NIfTI Folder") }, onClick = { importMenu = false; onOpenNiftiFolder() })
                }
            }

            Box(Modifier.weight(1f)) {
                val label = when {
                    state.showingSample.value -> "Sample volume"
                    state.activeSeries.value != null -> state.activeSeries.value?.name ?: "No volume"
                    else -> "No volume"
                }
                OutlinedButton(onClick = { seriesMenu = true }, modifier = Modifier.fillMaxWidth()) {
                    Text(label, maxLines = 1, fontSize = 12.sp)
                }
                DropdownMenu(
                    expanded = seriesMenu,
                    onDismissRequest = { seriesMenu = false },
                    modifier = Modifier
                        .heightIn(max = seriesMenuMaxHeight)
                        .drawWithContent {
                            drawContent()
                            drawSeriesMenuScrollIndicators(seriesScrollState, menuSurface)
                        },
                    scrollState = seriesScrollState
                ) {
                    state.series.value.forEach { f ->
                        DropdownMenuItem(text = { Text(f.name, fontSize = 12.sp) }, onClick = {
                            seriesMenu = false
                            onSeriesSelected(f)
                        })
                    }
                    if (state.series.value.isEmpty()) {
                        DropdownMenuItem(text = { Text("No series loaded") }, onClick = { seriesMenu = false })
                    }
                }
            }

            Spacer(Modifier.width(8.dp))
            Box {
                FilledTonalButton(
                    onClick = { exportMenu = true },
                    enabled = state.activeSeries.value != null
                ) { Text("Export") }
                DropdownMenu(expanded = exportMenu, onDismissRequest = { exportMenu = false }) {
                    DropdownMenuItem(
                        text = { Text("Save to Downloads") },
                        onClick = { exportMenu = false; onExport() }
                    )
                    DropdownMenuItem(
                        text = { Text("Send to volBrain…") },
                        onClick = { exportMenu = false; onSendToVolBrain() }
                    )
                }
            }
        }
    }
}

private fun DrawScope.drawSeriesMenuScrollIndicators(scrollState: ScrollState, surface: Color) {
    if (scrollState.maxValue <= 0) return
    val fadeHeight = 30.dp.toPx()
    val chevronColor = Color(0xFFB0BEC5)
    val chevronWidth = 12.dp.toPx()
    val chevronHeight = 7.dp.toPx()
    val chevronStroke = 2.dp.toPx()
    val centerX = size.width / 2f

    if (scrollState.value > 0) {
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(surface.copy(alpha = 0.96f), Color.Transparent),
                startY = 0f,
                endY = fadeHeight
            ),
            size = Size(size.width, fadeHeight)
        )
        val y = 10.dp.toPx()
        drawLine(
            chevronColor,
            Offset(centerX - chevronWidth / 2f, y + chevronHeight / 2f),
            Offset(centerX, y - chevronHeight / 2f),
            chevronStroke,
            cap = StrokeCap.Round
        )
        drawLine(
            chevronColor,
            Offset(centerX, y - chevronHeight / 2f),
            Offset(centerX + chevronWidth / 2f, y + chevronHeight / 2f),
            chevronStroke,
            cap = StrokeCap.Round
        )
    }

    if (scrollState.value < scrollState.maxValue) {
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(Color.Transparent, surface.copy(alpha = 0.96f)),
                startY = size.height - fadeHeight,
                endY = size.height
            ),
            size = Size(size.width, size.height)
        )
        val y = size.height - 10.dp.toPx()
        drawLine(
            chevronColor,
            Offset(centerX - chevronWidth / 2f, y - chevronHeight / 2f),
            Offset(centerX, y + chevronHeight / 2f),
            chevronStroke,
            cap = StrokeCap.Round
        )
        drawLine(
            chevronColor,
            Offset(centerX, y + chevronHeight / 2f),
            Offset(centerX + chevronWidth / 2f, y - chevronHeight / 2f),
            chevronStroke,
            cap = StrokeCap.Round
        )
    }

    val trackWidth = 3.dp.toPx()
    val trackX = size.width - trackWidth - 3.dp.toPx()
    val viewport = size.height
    val content = viewport + scrollState.maxValue
    if (content > 0f) {
        val minThumb = 24.dp.toPx().coerceAtMost(viewport)
        val thumbHeight = (viewport * viewport / content).coerceIn(minThumb, viewport)
        val thumbTop = (scrollState.value.toFloat() / scrollState.maxValue) * (viewport - thumbHeight)
        drawRoundRect(
            color = chevronColor.copy(alpha = 0.45f),
            topLeft = Offset(trackX, thumbTop),
            size = Size(trackWidth, thumbHeight),
            cornerRadius = CornerRadius(trackWidth / 2f, trackWidth / 2f)
        )
    }
}

@Composable
private fun VoxelStrip(text: String) {    Surface(color = Color(0xAA000000)) {
        Text(
            text = text,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            color = Color(0xFFB0BEC5),
            fontSize = 12.sp,
            fontFamily = FontFamily.Monospace
        )
    }
}

@Composable
private fun ViewerToggles(state: ViewerState) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(Color(0xAA000000))
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        MiniToggle(
            label = "Crosshair",
            selected = state.crosshairVisible.value,
            onClick = { on ->
                state.crosshairVisible.value = on
                state.webViewRef.value?.setCrosshairVisible(on)
            }
        )
        MiniToggle(
            label = "ROI stats",
            selected = state.roiMode.value,
            onClick = { on ->
                state.roiMode.value = on
                if (!on) {
                    state.roiStats.value = null
                    state.webViewRef.value?.clearRoiStats()
                }
                state.webViewRef.value?.setRoiMode(on)
            }
        )
        if (state.roiMode.value) {
            MiniToggle(
                label = "Histogram",
                selected = state.roiHistogram.value,
                onClick = {
                    state.roiHistogram.value = !state.roiHistogram.value
                    state.webViewRef.value?.setRoiHistogram(state.roiHistogram.value)
                }
            )
            Text(
                "drag on a slice",
                color = Color(0xFF90CAF9),
                fontSize = 10.sp
            )
        }
    }
}

@Composable
private fun MiniToggle(label: String, selected: Boolean, onClick: (Boolean) -> Unit) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = if (selected) Color(0xCC1E4E6B) else Color(0x99222222),
        border = BorderStroke(1.dp, if (selected) Color(0xFF90CAF9) else Color(0x44FFFFFF))
    ) {
        Text(
            text = label,
            modifier = Modifier.clickable { onClick(!selected) }.padding(horizontal = 8.dp, vertical = 3.dp),
            color = if (selected) Color.White else Color(0xFFB0BEC5),
            fontSize = 11.sp
        )
    }
}

@Composable
private fun RoiStatsPanel(state: ViewerState, modifier: Modifier = Modifier) {
    val stats = state.roiStats.value ?: return
    Surface(
        modifier = modifier.then(Modifier.padding(horizontal = 6.dp, vertical = 3.dp)),
        color = Color(0xE6121212),
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(1.dp, Color(0x5590CAF9))
    ) {
        Column(
            Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(verticalAlignment = Alignment.Top) {
                Text(
                    text = buildString {
                        appendLine("ROI  n=${stats.n}  mean=${fmtStat(stats.mean)}  sd=${fmtStat(stats.stdev)}")
                        appendLine("min=${fmtStat(stats.min)}  max=${fmtStat(stats.max)}  skew=${fmtStat(stats.skew)}  kurt=${fmtStat(stats.kurt)}")
                        append("p10=${fmtStat(stats.p10)}  p75=${fmtStat(stats.p75)}  p90=${fmtStat(stats.p90)}")
                    },
                    modifier = Modifier.weight(1f),
                    color = Color(0xFFE0E0E0),
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace
                )
                Text(
                    "x",
                    modifier = Modifier
                        .clickable {
                            state.roiStats.value = null
                            state.webViewRef.value?.clearRoiStats()
                        }
                        .padding(start = 6.dp),
                    color = Color(0xFF90CAF9),
                    fontSize = 12.sp
                )
            }
            if (state.roiHistogram.value && stats.histogramBins != null && stats.histogramBinMin != null && stats.histogramBinMax != null) {
                val bins = stats.histogramBins!!
                val binMin = stats.histogramBinMin!!
                val binMax = stats.histogramBinMax!!
                val maxBin = bins.maxOrNull() ?: 0
                Text(
                    text = "Histogram (25 bins):",
                    color = Color(0xFF90CAF9),
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom
                ) {
                    bins.forEachIndexed { idx, count ->
                        val barLen = if (maxBin > 0) (count * 24 / maxBin).coerceAtLeast(1) else 0
                        Box(
                            Modifier
                                .width(4.dp)
                                .height((barLen * 3).dp)
                                .background(if (count > 0) Color(0xFF90CAF9) else Color(0x33FFFFFF))
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TutorialHint(state: ViewerState) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp),
        color = Color(0xCC1E4E6B),
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, Color(0xFF90CAF9))
    ) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "Sample volume — double-tap a plane to fill view • drag an ellipse for ROI stats • pinch to zoom / two-finger to pan",
                color = Color.White,
                fontSize = 11.sp,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = { state.showingSample.value = false }) {
                Icon(Icons.Default.Close, contentDescription = "Dismiss", tint = Color.White)
            }
        }
    }
}

private fun fmtStat(v: Double): String = if (v.isFinite()) String.format("%.2f", v) else "-"
