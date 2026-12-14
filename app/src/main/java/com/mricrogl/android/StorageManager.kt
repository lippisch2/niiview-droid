package com.mricrogl.android

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.zip.ZipInputStream

object StorageManager {
    fun dcmInDir(context: Context): File = File(context.cacheDir, "dcm_in")
    fun niiOutDir(context: Context): File = File(context.cacheDir, "nii_out")

    fun cleanWorkDirs(context: Context) {
        dcmInDir(context).deleteRecursively()
        niiOutDir(context).deleteRecursively()
        niiOutDir(context).mkdirs()
    }

    fun cacheSize(context: Context): Long {
        var total = 0L
        for (dir in listOf(dcmInDir(context), niiOutDir(context))) {
            if (dir.isDirectory) {
                dir.listFiles()?.forEach { f -> total += f.length() }
            }
        }
        // volBrain upload folder (lives in filesDir, not cacheDir)
        val vbDir = VolBrainSessionStore.root(context)
        if (vbDir.isDirectory) {
            vbDir.listFiles()?.forEach { sessionDir ->
                if (sessionDir.isDirectory) {
                    sessionDir.listFiles()?.forEach { f -> total += f.length() }
                }
            }
        }
        return total
    }

    fun clearCache(context: Context) {
        dcmInDir(context).deleteRecursively()
        niiOutDir(context).deleteRecursively()
        niiOutDir(context).mkdirs()
        VolBrainSessionStore.cleanup(context, 0) // delete all prepared uploads immediately
    }

    fun stageDocumentTree(context: Context, treeUri: Uri): File {
        val inDir = dcmInDir(context)
        inDir.deleteRecursively()
        inDir.mkdirs()
        val root = DocumentFile.fromTreeUri(context, treeUri) ?: error("Cannot open folder")
        copyDocumentTree(context, root, inDir)
        return inDir
    }

    private fun copyDocumentTree(context: Context, doc: DocumentFile, targetDir: File) {
        if (doc.isDirectory) {
            val name = sanitizeName(doc.name ?: "dir")
            val dir = if (doc.uri == doc.uri) targetDir else File(targetDir, name)
            dir.mkdirs()
            for (child in doc.listFiles()) {
                copyDocumentTree(context, child, dir)
            }
        } else if (doc.isFile) {
            val name = sanitizeName(doc.name ?: "file")
            val out = File(targetDir, name)
            context.contentResolver.openInputStream(doc.uri)?.use { input ->
                FileOutputStream(out).use { output -> input.copyTo(output) }
            }
        }
    }

    fun stageZip(context: Context, zipUri: Uri): File {
        val inDir = dcmInDir(context)
        inDir.deleteRecursively()
        inDir.mkdirs()
        context.contentResolver.openInputStream(zipUri)?.use { input ->
            ZipInputStream(input).use { zis ->
                var entry = zis.nextEntry
                val buf = ByteArray(64 * 1024)
                while (entry != null) {
                    if (!entry.isDirectory) {
                        val outFile = safeResolve(inDir, entry.name)
                        outFile.parentFile?.mkdirs()
                        FileOutputStream(outFile).use { out ->
                            while (true) {
                                val n = zis.read(buf)
                                if (n <= 0) break
                                out.write(buf, 0, n)
                            }
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        } ?: error("Cannot open ZIP")
        return inDir
    }

    fun stageNifti(context: Context, uri: Uri): File {
        val outDir = niiOutDir(context)
        outDir.deleteRecursively()
        outDir.mkdirs()
        val name = sanitizeName(queryName(context, uri) ?: "volume.nii.gz")
        val safe = normalizeNiftiName(name)
        val dest = File(outDir, safe)
        val input = try {
            when (uri.scheme) {
                "content" -> context.contentResolver.openInputStream(uri)
                    ?: error("Cannot open NIfTI file from content URI")
                "file" -> {
                    val f = File(uri.path)
                    if (!f.exists() || !f.canRead()) {
                        error("Cannot read file: ${f.absolutePath}. Use a file manager that shares content:// URIs, or move the file to internal app storage.")
                    }
                    f.inputStream()
                }
                else -> error("Unsupported URI scheme: ${uri.scheme}")
            }
        } catch (e: Exception) {
            throw IOException("Failed to open NIfTI file: ${e.message}", e)
        }
        input.use { input ->
            FileOutputStream(dest).use { output -> input.copyTo(output) }
        }
        return dest
    }

    fun stageNiftiFolder(context: Context, treeUri: Uri): Int {
        val root = DocumentFile.fromTreeUri(context, treeUri) ?: error("Cannot open folder")
        val niftiDocs = mutableListOf<DocumentFile>()
        collectNiftiDocs(root, niftiDocs)
        if (niftiDocs.isEmpty()) return 0

        val outDir = niiOutDir(context)
        outDir.deleteRecursively()
        outDir.mkdirs()
        for (doc in niftiDocs) {
            val original = doc.name ?: "volume.nii.gz"
            val targetName = uniqueFileName(outDir, normalizeNiftiName(sanitizeName(original)))
            val dest = File(outDir, targetName)
            context.contentResolver.openInputStream(doc.uri)?.use { input ->
                FileOutputStream(dest).use { output -> input.copyTo(output) }
            } ?: error("Cannot open ${doc.name}")

            val sourceBase = niiBaseName(original)
            val targetBase = niiBaseName(targetName)
            val parent = doc.parentFile ?: continue
            for (ext in listOf("json", "bval", "bvec")) {
                val sidecar = parent.findFile("$sourceBase.$ext") ?: continue
                if (!sidecar.isFile) continue
                context.contentResolver.openInputStream(sidecar.uri)?.use { input ->
                    FileOutputStream(File(outDir, "$targetBase.$ext")).use { output -> input.copyTo(output) }
                }
            }
        }
        return niftiDocs.size
    }

    private fun collectNiftiDocs(doc: DocumentFile, out: MutableList<DocumentFile>) {
        if (doc.isDirectory) {
            for (child in doc.listFiles()) collectNiftiDocs(child, out)
        } else if (doc.isFile) {
            val name = doc.name?.lowercase() ?: return
            if (name.endsWith(".nii") || name.endsWith(".nii.gz")) out.add(doc)
        }
    }

    private fun normalizeNiftiName(name: String): String {
        val lower = name.lowercase()
        return when {
            lower.endsWith(".nii.gz") -> name.dropLast(7) + ".nii.gz"
            lower.endsWith(".nii") -> name.dropLast(4) + ".nii"
            else -> "$name.nii.gz"
        }
    }

    private fun uniqueFileName(dir: File, name: String): String {
        if (!File(dir, name).exists()) return name
        val lower = name.lowercase()
        val (base, ext) = when {
            lower.endsWith(".nii.gz") -> name.dropLast(7) to ".nii.gz"
            lower.endsWith(".nii") -> name.dropLast(4) to ".nii"
            else -> name.substringBeforeLast('.', name) to ""
        }
        var index = 2
        while (true) {
            val candidate = "${base}_$index$ext"
            if (!File(dir, candidate).exists()) return candidate
            index++
        }
    }

    fun listNiftiFiles(context: Context): List<File> {
        val dir = niiOutDir(context)
        if (!dir.exists()) return emptyList()
        return dir.listFiles()?.filter { it.isFile && (it.name.endsWith(".nii.gz") || it.name.endsWith(".nii")) }
            ?.filterNot { isScoutFile(it.name) }
            ?.sortedBy { it.name.lowercase() } ?: emptyList()
    }

    private fun isScoutFile(name: String): Boolean {
        val n = name.lowercase()
        return Regex("(^|[_-])scout([_-]|\\.)").containsMatchIn(n) || n.contains("_scout_") || n.startsWith("scout")
    }

    fun exportToDownloads(context: Context, niiFile: File): List<String> {
        val out = mutableListOf<String>()
        out += saveFileToDownloads(context, niiFile)
        val base = niiBaseName(niiFile.name)
        val json = File(niiFile.parentFile, "$base.json")
        if (json.exists()) out += saveFileToDownloads(context, json)
        return out
    }

    private fun saveFileToDownloads(context: Context, file: File): String {
        val mime = when {
            file.name.endsWith(".json") -> "application/json"
            file.name.endsWith(".gz") -> "application/gzip"
            else -> "application/octet-stream"
        }
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, file.name)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/MRIcroGL")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: error("MediaStore insert failed for ${file.name}")
        resolver.openOutputStream(uri)?.use { os ->
            file.inputStream().use { it.copyTo(os) }
        } ?: error("Cannot write ${file.name}")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        }
        return file.name
    }

    fun niiBaseName(name: String): String = when {
        name.endsWith(".nii.gz") -> name.removeSuffix(".nii.gz")
        name.endsWith(".nii") -> name.removeSuffix(".nii")
        else -> name.substringBeforeLast('.')
    }

    private fun safeResolve(baseDir: File, entryName: String): File {
        val normalized = entryName.replace('\\', '/')
        val out = File(baseDir, normalized)
        val basePath = baseDir.canonicalFile.toPath()
        val outPath = out.canonicalFile.toPath()
        require(outPath.startsWith(basePath)) { "Zip Slip: $entryName" }
        return out
    }

    private fun sanitizeName(name: String): String = name.replace(Regex("[^A-Za-z0-9._-]"), "_").take(120).ifBlank { "file" }

    private fun queryName(context: Context, uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (c.moveToFirst() && idx >= 0) c.getString(idx) else null
            }
        } catch (_: Exception) { null }
    }
}
