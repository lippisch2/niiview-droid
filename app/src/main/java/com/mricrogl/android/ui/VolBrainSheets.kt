package com.mricrogl.android.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import com.mricrogl.android.VolumeTag
import com.mricrogl.android.VolBrainSessionStore
import com.mricrogl.android.formatBytes
import java.io.File

@Composable
fun VolBrainConsentDialog(onAccept: () -> Unit, onDecline: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDecline,
        title = { Text("Send data to volBrain?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "volBrain is an external research service. NiiView Droid is not affiliated with it, and its reports are not medical diagnoses.",
                    fontSize = 13.sp
                )
                Text(
                    "• Upload only fully anonymized data. Files are copied and renamed (vbl_TAG_xxxx.nii.gz) before upload, but check the image and any NIfTI header fields first.\n" +
                        "• volBrain is for non-commercial, non-medical research use.\n" +
                        "• Each account is limited to 10 cases per day; volBrain deletes uploads and results after 30 days.\n" +
                        "• Only the image volumes leave this device. Your volBrain password stays in the website login and is not stored by this app.",
                    fontSize = 12.sp,
                    color = Color(0xFFB0BEC5)
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onAccept) { Text("I understand") }
        },
        dismissButton = {
            TextButton(onClick = onDecline) { Text("Cancel") }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VolBrainPrepareSheet(
    files: List<File>,
    active: File?,
    onDismiss: () -> Unit,
    onPrepare: (List<File>) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val entries = remember(files) { files.map { it to VolumeTag.detect(it) } }
    val checked = remember(files, active) {
        mutableStateMapOf<File, Boolean>().apply {
            files.forEach { put(it, it == active) }
            if (none { it.value } && files.isNotEmpty()) put(files.first(), true)
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, bottom = 24.dp)
        ) {
            Text("Send to volBrain", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                "Select the volumes to make available. Use 3D T1w, FLAIR, or T2w volumes — some pipelines need two, for example T1w + FLAIR or T1w + T2w. DWI and other series are not needed. The website decides which slot is which.\n" +
                    "Orange text flags a volume that is not 3D or has identifying data in its NIfTI header. Headers are scrubbed before upload.",
                fontSize = 12.sp,
                color = Color(0xFFB0BEC5)
            )
            Spacer(Modifier.height(10.dp))

            Surface(
                color = Color(0x33222222),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    Modifier
                        .heightIn(max = 280.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(8.dp)
                ) {
                    if (entries.isEmpty()) {
                        Text("No NIfTI volumes are loaded.", fontSize = 12.sp, color = Color(0xFFB0BEC5))
                    }
                    entries.forEach { (file, tag) ->
                        val selected = checked[file] == true
                        val header = remember(file) { VolBrainSessionStore.readHeader(file) }
                        val isNot3d = header != null && !header.is3d
                        val hasPhi = header != null &&
                            (header.hasDescrip || header.hasDbName || header.hasAuxFile || header.hasIntentName)
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { checked[file] = !selected }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(checked = selected, onCheckedChange = { checked[file] = it })
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    file.name,
                                    fontSize = 12.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val summary = buildString {
                                    append(tag)
                                    if (header != null) {
                                        append(" · ${header.dimX}x${header.dimY}x${header.dimZ}")
                                        append(" · ${"%.2f".format(header.voxX)}x${"%.2f".format(header.voxY)}x${"%.2f".format(header.voxZ)} mm")
                                    } else {
                                        append(" · ?")
                                    }
                                    if (isNot3d) append(" · not 3D")
                                    if (hasPhi) append(" · PHI in header")
                                }
                                Text(
                                    summary,
                                    fontSize = 10.sp,
                                    color = if (isNot3d || hasPhi) Color(0xFFFF8A65) else Color(0xFF90CAF9),
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                            if (isNot3d || hasPhi) {
                                IconButton(onClick = {}) {
                                    Icon(
                                        Icons.Default.Info,
                                        contentDescription = null,
                                        tint = Color(0xFFFF8A65)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            Text(
                "Selected volumes are copied to app storage and uploaded as vbl_TAG_xxxx.nii.gz. Only the image volume is sent.",
                fontSize = 10.sp,
                color = Color(0xFFB0BEC5)
            )
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("Cancel") }
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = { onPrepare(files.filter { checked[it] == true }) },
                    enabled = checked.values.any { it }
                ) { Text("Prepare & open") }
            }
        }
    }
}
