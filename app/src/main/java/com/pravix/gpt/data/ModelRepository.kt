package com.pravix.gpt.data

import android.content.Context
import android.net.Uri
import android.webkit.MimeTypeMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.coroutineContext

/**
 * Manages GGUF model files under filesDir/models.
 * Downloads happen once from Hugging Face; after that everything runs offline.
 */
class ModelRepository(private val context: Context) {

    val modelsDir: File = File(context.filesDir, "models").also { it.mkdirs() }

    fun fileFor(spec: ModelSpec): File = File(modelsDir, fileNameFor(spec))

    fun isDownloaded(spec: ModelSpec): Boolean {
        val f = fileFor(spec)
        return f.exists() && f.length() == spec.sizeBytes
    }

    fun downloadedSize(spec: ModelSpec): Long = fileFor(spec).takeIf { it.exists() }?.length() ?: 0L

    fun listDownloaded(): List<ModelSpec> = ModelCatalog.all.filter { isDownloaded(it) }

    fun delete(spec: ModelSpec) {
        fileFor(spec).delete()
        File(modelsDir, fileNameFor(spec) + PART_SUFFIX).delete()
    }

    fun deleteAll() {
        modelsDir.listFiles()?.forEach { it.delete() }
    }

    /** Copies a user-picked .gguf (SAF) into app storage. Returns the stored file. */
    suspend fun importFrom(uri: Uri): File = withContext(Dispatchers.IO) {
        val name = queryDisplayName(uri) ?: "imported-model.gguf"
        require(name.endsWith(".gguf", ignoreCase = true)) { "Only .gguf files are supported" }
        val target = File(modelsDir, "import__" + name.replace(Regex("[^A-Za-z0-9._-]"), "_"))
        val tmp = File(target.absolutePath + PART_SUFFIX)
        context.contentResolver.openInputStream(uri)?.use { input ->
            tmp.outputStream().use { output -> input.copyTo(output) }
        } ?: throw IOException("Cannot open the selected file")
        if (!tmp.renameTo(target)) {
            target.delete()
            if (!tmp.renameTo(target)) throw IOException("Could not store the imported model")
        }
        target
    }

    /**
     * Downloads [spec] with progress callbacks. Resumes a partial download when
     * possible, follows Hugging Face redirects manually and verifies the size.
     */
    suspend fun download(
        spec: ModelSpec,
        onProgress: (downloaded: Long, total: Long) -> Unit
    ): File = withContext(Dispatchers.IO) {
        val target = fileFor(spec)
        if (target.exists() && target.length() == spec.sizeBytes) {
            onProgress(spec.sizeBytes, spec.sizeBytes)
            return@withContext target
        }
        target.delete()

        val part = File(target.absolutePath + PART_SUFFIX)
        var offset = if (part.exists()) part.length() else 0L
        if (offset > 0 && offset >= spec.sizeBytes) {
            part.delete()
            offset = 0L
        }

        var conn: HttpURLConnection? = null
        try {
            var currentUrl = spec.downloadUrl
            var redirects = 0
            while (true) {
                conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 30_000
                    readTimeout = 60_000
                    setRequestProperty("User-Agent", "PRAVIX-GPT/1.0 (Android)")
                    if (offset > 0) setRequestProperty("Range", "bytes=$offset-")
                }
                when (val code = conn.responseCode) {
                    200 -> {
                        // server ignored the range: restart from zero
                        if (offset > 0) {
                            part.delete()
                            offset = 0L
                        }
                    }
                    206 -> { /* resumed */ }
                    in 300..399 -> {
                        val loc = conn.getHeaderField("Location")
                            ?: throw IOException("Redirect without location (HTTP $code)")
                        conn.disconnect()
                        conn = null
                        currentUrl = if (loc.startsWith("http")) loc else URL(URL(currentUrl), loc).toString()
                        if (++redirects > 10) throw IOException("Too many redirects")
                        continue
                    }
                    else -> throw IOException("Download failed: HTTP $code")
                }
                break
            }

            val total = conn.getHeaderField("Content-Length")?.toLongOrNull()?.let { it + offset }
                ?: spec.sizeBytes
            if (total > spec.sizeBytes * 1.01f + 1024) {
                throw IOException("Server sent an unexpectedly large file")
            }

            part.parentFile?.mkdirs()
            val append = offset > 0
            conn.inputStream.use { input ->
                java.io.FileOutputStream(part, append).use { output ->
                    val buf = ByteArray(256 * 1024)
                    var downloaded = offset
                    var lastEmit = 0L
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        downloaded += n
                        val now = System.currentTimeMillis()
                        if (now - lastEmit >= 100 || downloaded == total) {
                            lastEmit = now
                            onProgress(downloaded, total)
                        }
                    }
                    output.flush()
                }
            }
            conn.disconnect()
            conn = null

            if (part.length() != spec.sizeBytes) {
                val got = part.length()
                part.delete()
                throw IOException(
                    "Download incomplete ($got of ${spec.sizeBytes} bytes). Check your connection and retry."
                )
            }
            if (!part.renameTo(target)) {
                target.delete()
                if (!part.renameTo(target)) throw IOException("Could not finalize the model file")
            }
            onProgress(spec.sizeBytes, spec.sizeBytes)
            target
        } finally {
            conn?.disconnect()
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) return c.getString(idx)
                }
            }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    companion object {
        private const val PART_SUFFIX = ".part"

        fun fileNameFor(spec: ModelSpec): String =
            spec.repo.replace('/', '_') + "__" + spec.file
    }
}
