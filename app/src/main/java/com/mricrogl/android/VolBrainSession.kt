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
import java.security.SecureRandom
import java.util.zip.GZIPOutputStream

data class VolBrainVolume(
    val sourceName: String,
    val upload: File,
    val tag: String,
) {
    val size: Long get() = upload.length()
    val displayName: String get() = upload.name
}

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
                volumes += VolBrainVolume(source.name, upload, tag)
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
        writeManifest(session.dir, session.volumes + volume)
        return volume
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
        if (isGzip(source)) {
            source.copyTo(dest, overwrite = true)
        } else {
            GZIPOutputStream(FileOutputStream(dest), 64 * 1024).use { gz ->
                FileInputStream(source).use { input -> input.copyTo(gz, 64 * 1024) }
            }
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
    private val pd = Regex("(^|[^a-z0-9])pd(w|weighted)?([^a-z0-9]|$)")
    private val pet = Regex("(^|[^a-z0-9])(pet|amyloid|tau|fdg|florbetapir|flutemetamol|flortaucipir)([^a-z0-9]|$)")
    private val dwi = Regex("(^|[^a-z0-9])(dwi|dti|dti_|diffusion|adc|trace)([^a-z0-9]|$)")
    private val bold = Regex("(^|[^a-z0-9])(bold|fmri|resting|rest)([^a-z0-9]|$)")
    private val mra = Regex("(^|[^a-z0-9])(tof|mra|angio)([^a-z0-9]|$)")

    fun detect(nii: File): String {
        val meta = sidecar(nii)
        val modality = meta?.optString("Modality").orEmpty()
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
        return classify(text, modality)
    }

    fun detectByName(name: String): String = classify(name.lowercase(), "")

    private fun classify(text: String, modality: String): String {
        val m = modality.uppercase()
        return when {
            text.contains("flair") -> "FLAIR"
            dwi.containsMatchIn(text) -> "DWI"
            bold.containsMatchIn(text) -> "fMRI"
            mra.containsMatchIn(text) -> "MRA"
            pet.containsMatchIn(text) || m == "PT" -> "PET"
            m == "CT" || Regex("(^|[^a-z0-9])ct([^a-z0-9]|$)").containsMatchIn(text) -> "CT"
            t1.containsMatchIn(text) -> "T1w"
            t2.containsMatchIn(text) -> "T2w"
            pd.containsMatchIn(text) -> "PDw"
            m == "MR" -> "MR"
            else -> "Vol"
        }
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
