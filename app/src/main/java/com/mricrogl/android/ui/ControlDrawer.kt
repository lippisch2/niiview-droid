package com.mricrogl.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import com.mricrogl.android.R
import com.mricrogl.android.StorageManager
import com.mricrogl.android.formatBytes
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ControlDrawer(state: ViewerState) {
    val wv = state.webViewRef.value
    var aboutOpen by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    var cacheSize by remember { mutableStateOf(0L) }

    LaunchedEffect(state.series.value) {
        cacheSize = StorageManager.cacheSize(ctx)
    }

    Surface(
        color = Color(0xE6111111),
        tonalElevation = 4.dp,
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
    ) {
        Column(
            Modifier.fillMaxWidth().heightIn(max = 240.dp).verticalScroll(rememberScrollState()).padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text("View", color = Color(0xFF90CAF9), fontSize = 12.sp)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf("native" to "Native", "mpr" to "MPR", "axial" to "AX", "coronal" to "COR", "sagittal" to "SAG", "3d" to "3D").forEach { (k, label) ->
                    FilterChip(selected = state.sliceType.value == k, onClick = {
                        state.sliceType.value = k
                        wv?.setSliceType(k)
                    }, label = { Text(label, fontSize = 11.sp) })
                }
                AssistChip(onClick = { wv?.resetView(); state.wlMin.value = 0f; state.wlMax.value = 255f; state.clipDepth.value = 0f; state.clipAz.value = 180f; state.clipEl.value = 40f; state.sliceType.value = "mpr" }, label = { Text("Reset", fontSize = 11.sp) })
            }

            Text("Window / Level", color = Color(0xFF90CAF9), fontSize = 12.sp)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                WLPreset("Auto", null, null, state.wlMin.value, state.wlMax.value) { a, b -> if (a!=null&&b!=null){ state.wlMin.value = a; state.wlMax.value = b; wv?.setWindowLevel(a.toDouble(), b.toDouble()) } else { wv?.resetView() } }
                WLPreset("CT Brain", 0f, 80f, state.wlMin.value, state.wlMax.value) { a,b -> state.wlMin.value = a!!; state.wlMax.value = b!!; wv?.setWindowLevel(a.toDouble(), b.toDouble()) }
                WLPreset("CT Lung", -1350f, 150f, state.wlMin.value, state.wlMax.value) { a,b -> state.wlMin.value = a!!; state.wlMax.value = b!!; wv?.setWindowLevel(a.toDouble(), b.toDouble()) }
                WLPreset("CT Bone", -600f, 1400f, state.wlMin.value, state.wlMax.value) { a,b -> state.wlMin.value = a!!; state.wlMax.value = b!!; wv?.setWindowLevel(a.toDouble(), b.toDouble()) }
                WLPreset("CT Soft", -160f, 240f, state.wlMin.value, state.wlMax.value) { a,b -> state.wlMin.value = a!!; state.wlMax.value = b!!; wv?.setWindowLevel(a.toDouble(), b.toDouble()) }
            }
            Text("Min: ${state.wlMin.value.roundToInt()}  Max: ${state.wlMax.value.roundToInt()}", color = Color(0xFFB0BEC5), fontSize = 12.sp)
            RangeSlider(
                value = state.wlMin.value..state.wlMax.value,
                onValueChange = { state.wlMin.value = it.start; state.wlMax.value = it.endInclusive },
                valueRange = -2000f..4000f,
                onValueChangeFinished = { wv?.setWindowLevel(state.wlMin.value.toDouble(), state.wlMax.value.toDouble()) }
            )

            Text("Colormap", color = Color(0xFF90CAF9), fontSize = 12.sp)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf("gray","bone","hot","viridis","plasma","warm","nih","actc").forEach { cm ->
                    FilterChip(selected = state.colormap.value == cm, onClick = {
                        state.colormap.value = cm
                        wv?.setColormap(cm)
                    }, label = { Text(cm, fontSize = 11.sp) })
                }
            }

            val clipEnabled = state.sliceType.value == "3d"
            Text("3D Clip Plane", color = if (clipEnabled) Color(0xFF90CAF9) else Color(0xFF607D8B), fontSize = 13.sp)
            ClipSlider("Depth", state.clipDepth.value, 0f, 1f, clipEnabled) { state.clipDepth.value = it; wv?.setClipPlane(state.clipAz.value.toDouble(), state.clipEl.value.toDouble(), state.clipDepth.value.toDouble()) }
            ClipSlider("Azimuth", state.clipAz.value, 0f, 360f, clipEnabled) { state.clipAz.value = it; wv?.setClipPlane(state.clipAz.value.toDouble(), state.clipEl.value.toDouble(), state.clipDepth.value.toDouble()) }
            ClipSlider("Elevation", state.clipEl.value, 0f, 180f, clipEnabled) { state.clipEl.value = it; wv?.setClipPlane(state.clipAz.value.toDouble(), state.clipEl.value.toDouble(), state.clipDepth.value.toDouble()) }

            if (state.logLines.isNotEmpty()) {
                Text("Log", color = Color(0xFF90CAF9), fontSize = 13.sp)
                Text(
                    state.logLines.takeLast(8).joinToString("\n"),
                    color = Color(0xFF90A4AE), fontSize = 11.sp, modifier = Modifier.fillMaxWidth().background(Color(0xFF0A0A0A), RoundedCornerShape(6.dp)).padding(8.dp)
                )
            }

            Divider()

            Text("Cache", color = Color(0xFF90CAF9), fontSize = 12.sp)
            Text("Imported/converted: ${formatBytes(cacheSize)}", color = Color(0xFFB0BEC5), fontSize = 11.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                FilledTonalButton(onClick = {
                    StorageManager.clearCache(ctx)
                    cacheSize = StorageManager.cacheSize(ctx)
                }) { Text("Clear cache", fontSize = 11.sp) }
            }

            AssistChip(onClick = { aboutOpen = true }, label = { Text("About", fontSize = 11.sp) })
        }
    }

    if (aboutOpen) {
        AlertDialog(
            onDismissRequest = { aboutOpen = false },
            title = { Text(stringResource(R.string.about_title)) },
            text = {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp)
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Image(
                        painter = painterResource(R.drawable.niiview_logo),
                        contentDescription = "NiiView Droid logo",
                        modifier = Modifier
                            .size(96.dp)
                            .align(Alignment.CenterHorizontally)
                    )
                    Text(stringResource(R.string.about_text), fontSize = 12.sp, color = Color(0xFFE0E0E0))
                }
            },
            confirmButton = {
                TextButton(onClick = { aboutOpen = false }) { Text(stringResource(R.string.about_ok)) }
            }
        )
    }
}

@Composable
private fun WLPreset(label: String, a: Float?, b: Float?, curA: Float, curB: Float, onClick: (Float?, Float?) -> Unit) {
    val selected = a != null && b != null && kotlin.math.abs(curA - a) < 1f && kotlin.math.abs(curB - b) < 1f
    FilterChip(selected = selected, onClick = { onClick(a, b) }, label = { Text(label, fontSize = 11.sp) })
}

@Composable
private fun ClipSlider(label: String, value: Float, min: Float, max: Float, enabled: Boolean, onChange: (Float) -> Unit) {
    Column {
        Text("$label: ${String.format("%.2f", value)}", color = if (enabled) Color(0xFFB0BEC5) else Color(0xFF546E7A), fontSize = 11.sp)
        Slider(value = value, onValueChange = onChange, valueRange = min..max, enabled = enabled)
    }
}
