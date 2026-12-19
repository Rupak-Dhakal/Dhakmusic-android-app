package com.offlinetunes.data.ytdlp

import android.content.Context
import android.net.Uri
import android.os.Environment
import com.offlinetunes.data.QualityPreset
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLException
import com.yausername.youtubedl_android.YoutubeDLRequest
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.concurrent.thread
import kotlin.coroutines.resume

data class RemoteItem(
    val id: String, val title: String, val uploader: String?,
    val durationMs: Long, val thumbnail: String?, val available: Boolean
)
data class RemotePlaylist(val id: String, val title: String, val thumbnail: String?, val items: List<RemoteItem>)

enum class Kind { NETWORK, RATE_LIMIT, UNAVAILABLE, OTHER }
class EngineException(val kind: Kind, message: String) : Exception(message)

sealed class DownloadResult {
    data class Success(val file: File) : DownloadResult()
    data class Unavailable(val message: String) : DownloadResult()   // deleted / private / blocked
    data class Retry(val kind: Kind, val message: String) : DownloadResult() // network drop / rate limit
    data class Failed(val message: String) : DownloadResult()
}

@Singleton
class YtDlpEngine @Inject constructor(@ApplicationContext private val app: Context) {

    private val mutex = Mutex()
    @Volatile private var ready = false
    val initError = MutableStateFlow<String?>(null)

    /** Safe to call many times. Returns true when yt-dlp + FFmpeg are ready. */
    suspend fun ensureInit(): Boolean = mutex.withLock {
        if (ready) return true
        withContext(Dispatchers.IO) {
            try {
                YoutubeDL.getInstance().init(app)
                FFmpeg.getInstance().init(app)
                ready = true
                initError.value = null
            } catch (e: Exception) {
                initError.value = e.message ?: "init failed"
            }
        }
        ready
    }

    /** For the Settings screen "Update yt-dlp" button. Returns a message to show. */
    suspend fun updateYtDlp(): String = withContext(Dispatchers.IO) {
        if (!ensureInit()) return@withContext "yt-dlp not ready: ${initError.value}"
        try {
            val status = YoutubeDL.getInstance().updateYoutubeDL(app)
            "Update result: ${status?.name ?: "unknown"} (version ${version()})"
        } catch (e: Exception) {
            "Update failed: ${e.message}"
        }
    }

    fun version(): String = try { YoutubeDL.getInstance().version(app) ?: "?" } catch (e: Exception) { "?" }

    // ---------- Playlist parsing ----------

    suspend fun fetchPlaylist(url: String): RemotePlaylist = withContext(Dispatchers.IO) {
        if (!ensureInit()) throw EngineException(Kind.OTHER, "yt-dlp not ready: ${initError.value}")
        val req = YoutubeDLRequest(url).apply {
            addOption("--flat-playlist")
            addOption("-J")
            addOption("--ignore-errors")
            addOption("--no-warnings")
            addOption("--socket-timeout", "30")
            addOption("--retries", "3")
        }
        val out = try {
            YoutubeDL.getInstance().execute(req).out
        } catch (e: YoutubeDLException) {
            throw EngineException(classify(e.message), e.message.orEmpty().take(300))
        }
        try { parse(out) } catch (e: Exception) {
            throw EngineException(Kind.OTHER, "Could not read playlist: ${e.message}")
        }
    }

    private fun JSONObject.str(key: String): String? =
        if (isNull(key)) null else optString(key).takeIf { it.isNotBlank() }

    private fun parse(json: String): RemotePlaylist {
        val root = JSONObject(json)
        val entries = root.optJSONArray("entries") ?: throw IllegalStateException("not a playlist URL")
        val bad = setOf("private", "needs_auth", "subscriber_only", "premium_only")
        val items = ArrayList<RemoteItem>()
        for (i in 0 until entries.length()) {
            val e = entries.optJSONObject(i) ?: continue            // null = hidden/removed entry
            val id = e.str("id") ?: continue
            val title = e.str("title") ?: "Video $id"
            val gone = title == "[Deleted video]" || title == "[Private video]" ||
                (e.str("availability") in bad)
            val thumbs = e.optJSONArray("thumbnails")
            val thumb = thumbs?.optJSONObject(thumbs.length() - 1)?.str("url")
                ?: "https://i.ytimg.com/vi/$id/hqdefault.jpg"
            items += RemoteItem(
                id = id, title = title,
                uploader = e.str("uploader") ?: e.str("channel"),
                durationMs = if (e.isNull("duration")) 0 else (e.optDouble("duration", 0.0) * 1000).toLong(),
                thumbnail = thumb, available = !gone
            )
        }
        return RemotePlaylist(
            id = root.str("id") ?: throw IllegalStateException("no playlist id"),
            title = root.str("title") ?: "Playlist",
            thumbnail = items.firstOrNull { it.available }?.thumbnail,
            items = items
        )
    }

    // ---------- Downloading ----------

    fun outputDir(q: QualityPreset): File =
        (app.getExternalFilesDir(if (q.isVideo) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_MUSIC)
            ?: File(app.filesDir, "media")).apply { mkdirs() }

    /** Finished file is exactly "<id>.<ext>". Partial/intermediate files never match. */
    private fun findFile(dir: File, id: String): File? {
        val re = Regex("^${Regex.escape(id)}\\.[A-Za-z0-9]+$")
        return dir.listFiles()?.firstOrNull { re.matches(it.name) && it.length() > 0 }
    }

    fun deleteFile(uri: String) {
        runCatching { Uri.parse(uri).path?.let { File(it).delete() } }
    }

    suspend fun download(id: String, q: QualityPreset, onProgress: (Int) -> Unit): DownloadResult {
        if (!ensureInit()) return DownloadResult.Failed("yt-dlp not ready: ${initError.value}")
        val dir = outputDir(q)
        findFile(dir, id)?.let { return DownloadResult.Success(it) }   // already have it: skip

        return suspendCancellableCoroutine { cont ->
            // Cancel button / worker stop -> kill the yt-dlp process.
            cont.invokeOnCancellation { runCatching { YoutubeDL.getInstance().destroyProcessById(id) } }
            thread(name = "ytdlp-$id") {
                val result = try {
                    runDownload(id, q, dir, onProgress)
                } catch (e: Throwable) {
                    DownloadResult.Failed(e.message ?: "unknown error")
                }
                if (cont.isActive) cont.resume(result)
            }
        }
    }

    private fun runDownload(id: String, q: QualityPreset, dir: File, onProgress: (Int) -> Unit): DownloadResult {
        val req = YoutubeDLRequest("https://www.youtube.com/watch?v=$id").apply {
            addOption("-f", q.format)
            if (q.isVideo) addOption("--merge-output-format", "mp4")
            addOption("-o", "${dir.absolutePath}/%(id)s.%(ext)s")   // video-ID filenames
            addOption("--no-playlist")
            addOption("--continue")
            addOption("--no-overwrites")
            addOption("--no-mtime")
            addOption("--no-warnings")
            addOption("--retries", "5")
            addOption("--fragment-retries", "5")
            addOption("--socket-timeout", "30")
        }
        return try {
            YoutubeDL.getInstance().execute(req, id, { p, _, _ -> onProgress(p.toInt().coerceIn(0, 100)) })
            findFile(dir, id)?.let { DownloadResult.Success(it) }
                ?: DownloadResult.Failed("Finished but file not found")
        } catch (e: YoutubeDLException) {
            val msg = e.message.orEmpty().take(300)
            when (val k = classify(e.message)) {
                Kind.UNAVAILABLE -> DownloadResult.Unavailable(msg)
                Kind.NETWORK, Kind.RATE_LIMIT -> DownloadResult.Retry(k, msg)
                Kind.OTHER -> DownloadResult.Failed(msg)
            }
        } catch (e: InterruptedException) {
            DownloadResult.Failed("Cancelled")
        }
    }

    private fun classify(raw: String?): Kind {
        val m = raw.orEmpty().lowercase()
        return when {
            "429" in m || "too many requests" in m || "rate limit" in m || "rate-limit" in m ||
                "not a bot" in m || "confirm you" in m -> Kind.RATE_LIMIT
            "private video" in m || "video unavailable" in m || "has been removed" in m ||
                "not available" in m || "members-only" in m || "members only" in m ||
                "confirm your age" in m || "copyright" in m || "account associated" in m -> Kind.UNAVAILABLE
            "unable to download" in m || "timed out" in m || "timeout" in m || "connection" in m ||
                "network is unreachable" in m || "temporary failure" in m || "name resolution" in m ||
                "unable to resolve" in m || "ssl" in m || "eof" in m -> Kind.NETWORK
            else -> Kind.OTHER
        }
    }
}
