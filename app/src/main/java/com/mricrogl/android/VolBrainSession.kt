package com.mricrogl.android

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.security.SecureRandom
import java.util.zip.GZIPOutputStream

data class VolBrainVolume(
    val sourceName: String,
    val upload: File,
    val tag: String,
    val header: VolBrainHeader? = null,
) {
    val size: Long get() = upload.length()
    val displayName: String get() = upload.name
    val dims: String get() = header?.let { "${it.dimX}x${it.dimY}x${it.dimZ}" } ?: "?"
    val voxSize: String get() = header?.let { "${it.voxX}x${it.voxY}x${it.voxZ} mm" } ?: "?"
}

data class VolBrainHeader(
    val dimX: Int,
    val dimY: Int,
    val dimZ: Int,
    val voxX: Float,
    val voxY: Float,
    val voxZ: Float,
    val hasDescrip: Boolean,
    val hasDbName: Boolean,
    val hasAuxFile: Boolean,
    val hasIntentName: Boolean,
    val is3d: Boolean,
)

data class VolBrainSession(
    val dir: File,
    val volumes: List<VolBrainVolume>,
)

object VolBrainSessionStore {
    private const val ROOT = "volbrain_upload"
    private const val MANIFEST = "manifest.json"
    private const val MAX_AGE_MS = 24L * 60L * 60L * 1000L
    private val rng = SecureRandom()
    private val gzipMagic = byteArrayOf(0x1f, 0x8b.toByte())

    fun root(context: Context): File = File(context.filesDir, ROOT).also { it.mkdirs() }

    fun create(context: Context, sources: List<File>, onProgress: (String) -> Unit = {}): VolBrainSession {
        require(sources.isNotEmpty()) { "No volumes selected" }
        val unique = sources.distinctBy { it.absolutePath }
        val totalBytes = unique.sumOf { it.length() }
        val dir = File(root(context), "session_${System.currentTimeMillis()}_${hex(4)}")
        if (!dir.mkdirs()) throw IOException("Could not create upload folder")

        val usable = dir.usableSpace
        val needed = (totalBytes * 1.15).toLong() + 32L * 1024L * 1024L
        if (usable in 1 until needed) {
            throw IOException("Not enough free space (need ${formatBytes(needed)}, have ${formatBytes(usable)})")
        }

        val volumes = mutableListOf<VolBrainVolume>()
        try {
            for (source in unique) {
                if (!source.isFile || source.length() == 0L) continue
                onProgress("Preparing ${source.name}")
                val tag = VolumeTag.detect(source)
                val upload = File(dir, "vbl_${tag}_${hex(4)}.nii.gz")
                copyAsNiiGz(source, upload)
                val header = readHeader(upload)
                volumes += VolBrainVolume(source.name, upload, tag, header)
            }
            if (volumes.isEmpty()) throw IOException("No valid NIfTI files selected")
            writeManifest(dir, volumes)
            return VolBrainSession(dir, volumes)
        } catch (e: Exception) {
            dir.deleteRecursively()
            throw e
        }
    }

    fun addExternal(context: Context, session: VolBrainSession, uri: Uri): VolBrainVolume {
        val sourceName = queryName(context, uri) ?: "volume.nii.gz"
        val tag = VolumeTag.detectByName(sourceName)
        val upload = File(session.dir, "vbl_${tag}_${hex(4)}.nii.gz")
        val temp = File(session.dir, "incoming_${hex(4)}.tmp")
        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(temp).use { output -> input.copyTo(output, 64 * 1024) }
            } ?: throw IOException("Cannot open selected file")
            if (temp.length() == 0L) throw IOException("Selected file is empty")
            if (isGzip(temp)) {
                temp.copyTo(upload, overwrite = true)
            } else {
                GZIPOutputStream(FileOutputStream(upload), 64 * 1024).use { gz ->
                    FileInputStream(temp).use { input -> input.copyTo(gz, 64 * 1024) }
                }
            }
        } catch (e: Exception) {
            upload.delete()
            throw e
        } finally {
            temp.delete()
        }
        val volume = VolBrainVolume(sourceName, upload, tag)
        val header = readHeader(upload)
        writeManifest(session.dir, session.volumes + volume.copy(header = header))
        return volume.copy(header = header)
    }

    fun load(context: Context, dir: File): VolBrainSession? {
        if (!dir.isDirectory) return null
        val volumes = mutableListOf<VolBrainVolume>()
        val manifest = File(dir, MANIFEST)
        if (manifest.isFile) {
            try {
                val obj = JSONObject(manifest.readText())
                val arr = obj.optJSONArray("volumes") ?: JSONArray()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val upload = File(dir, o.optString("upload"))
                    if (!upload.isFile || upload.length() == 0L) continue
                    volumes += VolBrainVolume(
                        sourceName = o.optString("source").ifBlank { upload.name },
                        upload = upload,
                        tag = o.optString("tag").ifBlank { VolumeTag.detectByName(upload.name) },
                    )
                }
            } catch (_: Exception) {
            }
        }
        if (volumes.isEmpty()) {
            dir.listFiles()
                ?.filter { it.isFile && (it.name.endsWith(".nii.gz", true) || it.name.endsWith(".nii", true)) }
                ?.sortedBy { it.name.lowercase() }
                ?.forEach { f ->
                    volumes += VolBrainVolume(f.name, f, VolumeTag.detectByName(f.name))
                }
        }
        return VolBrainSession(dir, volumes)
    }

    fun cleanup(context: Context, maxAgeMs: Long = MAX_AGE_MS) {
        val cutoff = System.currentTimeMillis() - maxAgeMs
        root(context).listFiles()?.forEach { dir ->
            if (dir.isDirectory && dir.lastModified() < cutoff) {
                dir.deleteRecursively()
            }
        }
    }

    fun delete(session: VolBrainSession) {
        session.dir.deleteRecursively()
    }

    fun uri(context: Context, file: File): Uri =
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)

    private fun writeManifest(dir: File, volumes: List<VolBrainVolume>) {
        val arr = JSONArray()
        for (v in volumes) {
            arr.put(JSONObject().apply {
                put("source", v.sourceName)
                put("upload", v.upload.name)
                put("tag", v.tag)
                put("bytes", v.upload.length())
            })
        }
        JSONObject()
            .put("created", System.currentTimeMillis())
            .put("volumes", arr)
            .toString()
            .let { File(dir, MANIFEST).writeText(it) }
        dir.setLastModified(System.currentTimeMillis())
    }

    private fun copyAsNiiGz(source: File, dest: File) {
        val scratch = File(dest.parentFile, "scratch_${hex(4)}.nii.gz")
        try {
            if (isGzip(source)) {
                source.copyTo(scratch, overwrite = true)
            } else {
                GZIPOutputStream(FileOutputStream(scratch), 64 * 1024).use { gz ->
                    FileInputStream(source).use { input -> input.copyTo(gz, 64 * 1024) }
                }
            }
            val header = readHeader(scratch)
            scrubHeader(scratch, header)
            scratch.copyTo(dest, overwrite = true)
        } finally {
            scratch.delete()
        }
    }

    fun readHeader(file: File): VolBrainHeader? {
        if (!file.isFile || file.length() < 348) return null
        return try {
            FileInputStream(file).use { input ->
                input.skip(14L) // db_name at offset 14
                val dbName = input.readNBytes(18)
                input.skip(26L) // extents through dim_info
                val dims = input.readNBytes(16) // dim[0..7] at offset 40
                val dimX = littleEndianShort(dims, 2).toInt()
                val dimY = littleEndianShort(dims, 4).toInt()
                val dimZ = littleEndianShort(dims, 6).toInt()
                input.skip(36L) // intent_p1 through slice_start
                val pix = input.readNBytes(32) // pixdim[0..7]
                val voxX = littleEndianFloat(pix, 4)
                val voxY = littleEndianFloat(pix, 8)
                val voxZ = littleEndianFloat(pix, 12)
                input.skip(32L) // vox_offset through glmin
                val descrip = input.readNBytes(80)
                val auxFile = input.readNBytes(24)
                input.skip(4L) // qform_code and sform_code
                input.skip(40L) // quatern through qoffset_z
                input.skip(48L) // srow_x/y/z
                val intentName = input.readNBytes(16)
                input.skip(4L) // magic

                VolBrainHeader(
                    dimX = dimX,
                    dimY = dimY,
                    dimZ = dimZ,
                    voxX = voxX,
                    voxY = voxY,
                    voxZ = voxZ,
                    hasDescrip = descrip.any { it.toInt() != 0 },
                    hasDbName = dbName.any { it.toInt() != 0 },
                    hasAuxFile = auxFile.any { it.toInt() != 0 },
                    hasIntentName = intentName.any { it.toInt() != 0 },
                    is3d = dimZ > 1,
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun littleEndianShort(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8)

    private fun littleEndianFloat(b: ByteArray, off: Int): Float {
        val intBits = (b[off].toInt() and 0xFF) or
            ((b[off + 1].toInt() and 0xFF) shl 8) or
            ((b[off + 2].toInt() and 0xFF) shl 16) or
            (b[off + 3].toInt() shl 24)
        return java.lang.Float.intBitsToFloat(intBits)
    }

    private fun scrubHeader(file: File, header: VolBrainHeader?) {
        if (header == null) return
        val raf = RandomAccessFile(file, "rw")
        try {
            raf.seek(14L)
            raf.write(ByteArray(18)) // db_name
            raf.seek(148L)
            raf.write(ByteArray(80)) // descrip
            raf.seek(228L)
            raf.write(ByteArray(24)) // aux_file
            raf.seek(328L)
            raf.write(ByteArray(16)) // intent_name
        } finally {
            raf.close()
        }
    }

    private fun isGzip(file: File): Boolean {
        if (!file.isFile || file.length() < 2) return false
        return try {
            FileInputStream(file).use { input ->
                val head = ByteArray(2)
                input.read(head) == 2 && head[0] == gzipMagic[0] && head[1] == gzipMagic[1]
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun queryName(context: Context, uri: Uri): String? = try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (c.moveToFirst() && idx >= 0) c.getString(idx) else null
        }
    } catch (_: Exception) {
        null
    }

    private fun hex(bytes: Int): String {
        val out = StringBuilder(bytes * 2)
        repeat(bytes) { out.append("%02x".format(rng.nextInt(256))) }
        return out.toString()
    }
}

object VolumeTag {
    private val t1 = Regex("(^|[^a-z0-9])t1(w|weighted)?([^a-z0-9]|$)")
    private val t2 = Regex("(^|[^a-z0-9])t2(w|weighted)?([^a-z0-9]|$)")

    fun detect(nii: File): String {
        val meta = sidecar(nii)
        val text = buildString {
            append(nii.name).append(' ')
            if (meta != null) {
                append(meta.optString("SeriesDescription")).append(' ')
                append(meta.optString("ProtocolName")).append(' ')
                append(meta.optString("SequenceName")).append(' ')
                append(meta.optString("MRAcquisitionType")).append(' ')
                val imageType = meta.optJSONArray("ImageType")
                if (imageType != null) {
                    for (i in 0 until imageType.length()) {
                        append(imageType.optString(i)).append(' ')
                    }
                }
            }
        }.lowercase()
        return classify(text)
    }

    fun detectByName(name: String): String = classify(name.lowercase())

    private fun classify(text: String): String = when {
        text.contains("flair") -> "FLAIR"
        t1.containsMatchIn(text) -> "T1w"
        t2.containsMatchIn(text) -> "T2w"
        else -> "Vol"
    }

    private fun sidecar(nii: File): JSONObject? {
        val base = StorageManager.niiBaseName(nii.name)
        val candidates = listOf(
            File(nii.parentFile, "$base.json"),
            File(nii.parentFile, nii.name.removeSuffix(".gz").removeSuffix(".nii") + ".json"),
        )
        for (f in candidates.distinctBy { it.absolutePath }) {
            if (!f.isFile) continue
            try {
                return JSONObject(f.readText())
            } catch (_: Exception) {
            }
        }
        return null
    }
}

fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val units = arrayOf("KB", "MB", "GB", "TB")
    var value = bytes.toDouble() / 1024.0
    var idx = 0
    while (value >= 1024.0 && idx < units.lastIndex) {
        value /= 1024.0
        idx++
    }
    return if (value >= 100.0) {
        "%.0f %s".format(value, units[idx])
    } else {
        "%.1f %s".format(value, units[idx])
    }
}
