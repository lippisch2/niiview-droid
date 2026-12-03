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
import com.mricrogl.android.R
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ControlDrawer(state: ViewerState) {
    val wv = state.webViewRef.value
    var wlMin by remember { mutableFloatStateOf(0f) }
    var wlMax by remember { mutableFloatStateOf(255f) }
    var clipDepth by remember { mutableFloatStateOf(0.0f) }
    var clipAz by remember { mutableFloatStateOf(180f) }
    var clipEl by remember { mutableFloatStateOf(40f) }
    var aboutOpen by remember { mutableStateOf(false) }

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
                AssistChip(onClick = { wv?.resetView(); wlMin = 0f; wlMax = 255f; clipDepth = 0f; clipAz = 180f; clipEl = 40f; state.sliceType.value = "mpr" }, label = { Text("Reset", fontSize = 11.sp) })
            }

            Text("Window / Level", color = Color(0xFF90CAF9), fontSize = 12.sp)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                WLPreset("Auto", null, null, wlMin, wlMax) { a, b -> if (a!=null&&b!=null){ wlMin=a; wlMax=b; wv?.setWindowLevel(a.toDouble(), b.toDouble()) } else { wv?.resetView() } }
                WLPreset("CT Brain", 0f, 80f, wlMin, wlMax) { a,b -> wlMin=a!!; wlMax=b!!; wv?.setWindowLevel(a.toDouble(), b.toDouble()) }
                WLPreset("CT Lung", -1350f, 150f, wlMin, wlMax) { a,b -> wlMin=a!!; wlMax=b!!; wv?.setWindowLevel(a.toDouble(), b.toDouble()) }
                WLPreset("CT Bone", -600f, 1400f, wlMin, wlMax) { a,b -> wlMin=a!!; wlMax=b!!; wv?.setWindowLevel(a.toDouble(), b.toDouble()) }
                WLPreset("CT Soft", -160f, 240f, wlMin, wlMax) { a,b -> wlMin=a!!; wlMax=b!!; wv?.setWindowLevel(a.toDouble(), b.toDouble()) }
            }
            Text("Min: ${wlMin.roundToInt()}  Max: ${wlMax.roundToInt()}", color = Color(0xFFB0BEC5), fontSize = 12.sp)
            RangeSlider(
                value = wlMin..wlMax,
                onValueChange = { wlMin = it.start; wlMax = it.endInclusive },
                valueRange = -2000f..4000f,
                onValueChangeFinished = { wv?.setWindowLevel(wlMin.toDouble(), wlMax.toDouble()) }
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
            ClipSlider("Depth", clipDepth, 0f, 1f, clipEnabled) { clipDepth = it; wv?.setClipPlane(clipAz.toDouble(), clipEl.toDouble(), clipDepth.toDouble()) }
            ClipSlider("Azimuth", clipAz, 0f, 360f, clipEnabled) { clipAz = it; wv?.setClipPlane(clipAz.toDouble(), clipEl.toDouble(), clipDepth.toDouble()) }
            ClipSlider("Elevation", clipEl, 0f, 180f, clipEnabled) { clipEl = it; wv?.setClipPlane(clipAz.toDouble(), clipEl.toDouble(), clipDepth.toDouble()) }

            if (state.logLines.isNotEmpty()) {
                Text("Log", color = Color(0xFF90CAF9), fontSize = 13.sp)
                Text(
                    state.logLines.takeLast(8).joinToString("\n"),
                    color = Color(0xFF90A4AE), fontSize = 11.sp, modifier = Modifier.fillMaxWidth().background(Color(0xFF0A0A0A), RoundedCornerShape(6.dp)).padding(8.dp)
                )
            }

            Divider()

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
