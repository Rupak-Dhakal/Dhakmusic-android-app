package com.offlinetunes.data.ytdlp

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.SystemClock
import android.util.Log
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
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.concurrent.thread

private const val TAG = "OfflineTunes"

data class RemoteItem(
    val id: String, val title: String, val uploader: String?,
    val durationMs: Long, val thumbnail: String?, val available: Boolean
)
data class RemotePlaylist(val id: String, val title: String, val thumbnail: String?, val items: List<RemoteItem>)

enum class Kind { NETWORK, RATE_LIMIT, UNAVAILABLE, FORMAT, OTHER }
class EngineException(val kind: Kind, message: String) : Exception(message)

sealed class DownloadResult {
    data class Success(val file: File) : DownloadResult()
    data class Unavailable(val message: String) : DownloadResult()           // truly gone / private / blocked
    data class Retry(val kind: Kind, val message: String) : DownloadResult() // network drop / rate limit / stall
    data class Failed(val message: String) : DownloadResult()                // other yt-dlp error
}

private data class Attempt(
    val format: String, val extractAudio: Boolean,
    val host: String = "www.youtube.com", val clients: String? = null
)

@Singleton
class YtDlpEngine @Inject constructor(@ApplicationContext private val app: Context) {

    private val mutex = Mutex()
    @Volatile private var ready = false
    val initError = MutableStateFlow<String?>(null)
    private val prefs = app.getSharedPreferences("ytdlp", Context.MODE_PRIVATE)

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
                Log.w(TAG, "yt-dlp init failed", e)
            }
        }
        ready
    }

    // ---------- Cookies (sign-in for age-restricted / sign-in-only songs) ----------

    private val cookiesFile get() = File(app.filesDir, "cookies.txt")
    /** When the cookies were imported (epoch ms), or null if none. */
    val cookiesImportedAt = MutableStateFlow<Long?>(
        prefs.getLong("cookiesAt", 0).takeIf { it > 0 && File(app.filesDir, "cookies.txt").exists() }
    )

    /** Validates and saves a Netscape-format cookies.txt. Returns an error message, or null on success. */
    fun importCookies(raw: String): String? {
        if (raw.length > 3_000_000) return "That file is too big to be a cookies file."
        val lines = raw.replace("\r\n", "\n").replace('\r', '\n').lines()
        val cookieLines = lines.filter { l ->
            val parts = l.removePrefix("#HttpOnly_").split('\t')
            parts.size >= 7 && !l.startsWith("#") || (l.startsWith("#HttpOnly_") && parts.size >= 7)
        }
        if (cookieLines.isEmpty()) return "This isn't a cookies.txt file (expected the Netscape format)."
        if (cookieLines.none { it.contains("youtube.com") }) return "No YouTube cookies in this file. Sign in to YouTube, then export again."
        val body = (listOf("# Netscape HTTP Cookie File") + lines.filter { !it.startsWith("# Netscape") && !it.startsWith("# HTTP Cookie File") })
            .joinToString("\n")
        return try {
            cookiesFile.writeText(body)
            val now = System.currentTimeMillis()
            prefs.edit().putLong("cookiesAt", now).apply()
            cookiesImportedAt.value = now
            null
        } catch (e: Exception) { "Could not save cookies: ${e.message}" }
    }

    fun removeCookies() {
        runCatching { cookiesFile.delete() }
        prefs.edit().remove("cookiesAt").apply()
        cookiesImportedAt.value = null
    }

    private fun YoutubeDLRequest.withCookies() {
        val f = cookiesFile
        if (f.exists() && f.length() > 0) addOption("--cookies", f.absolutePath)
    }

    // ---------- Updating ----------

    /** Settings "Update yt-dlp" button. */
    suspend fun updateYtDlp(): String {
        if (!ensureInit()) return "yt-dlp not ready: ${initError.value}"
        val pid = "update-${System.nanoTime()}"
        val msg = runProcess<String>(pid, 150_000, 150_000, { "Update timed out (check your internet)" }) {
            try {
                val st = YoutubeDL.getInstance().updateYoutubeDL(app)
                "Update result: ${st?.name ?: "unknown"}"
            } catch (e: Exception) {
                "Update failed: ${e.message?.take(200)}"
            }
        }
        return "$msg (version ${withContext(Dispatchers.IO) { version() }})"
    }

    /** Called at the start of every sync: YouTube changes break old extractors, so stay fresh (max once per 6h). */
    suspend fun autoUpdateIfStale() {
        val now = System.currentTimeMillis()
        if (now - prefs.getLong("lastUpdate", 0) < 6 * 3600_000L) return
        prefs.edit().putLong("lastUpdate", now).apply()
        Log.i(TAG, "auto-update: " + updateYtDlp())
    }

    fun version(): String = try { YoutubeDL.getInstance().version(app) ?: "?" } catch (e: Exception) { "?" }

    // ---------- Process helper: never hangs, always killable ----------

    private fun kill(pid: String) { runCatching { YoutubeDL.getInstance().destroyProcessById(pid) } }

    /**
     * Runs blocking yt-dlp work on its own thread. A watchdog kills the process and resumes the caller
     * if nothing happens for [stallMs] (see touch()) or the whole thing exceeds [maxMs].
     * Coroutine cancellation (Cancel button / worker stopped) also kills the process.
     */
    private suspend fun <T> runProcess(
        pid: String, stallMs: Long, maxMs: Long,
        onTimeout: () -> T, block: (touch: () -> Unit) -> T
    ): T = suspendCancellableCoroutine { cont ->
        val done = AtomicBoolean(false)
        val start = SystemClock.elapsedRealtime()
        val last = AtomicLong(start)
        cont.invokeOnCancellation { done.set(true); kill(pid) }

        thread(name = "ytdlp-$pid") {
            val r = runCatching { block { last.set(SystemClock.elapsedRealtime()) } }
            if (done.compareAndSet(false, true)) cont.resumeWith(r)
        }
        thread(name = "ytdlp-wd-$pid", isDaemon = true) {
            while (!done.get()) {
                try { Thread.sleep(5_000) } catch (e: InterruptedException) { return@thread }
                val now = SystemClock.elapsedRealtime()
                if (now - last.get() > stallMs || now - start > maxMs) {
                    if (done.compareAndSet(false, true)) {
                        Log.w(TAG, "watchdog killing $pid (stalled or too slow)")
                        kill(pid)
                        cont.resumeWith(Result.success(onTimeout()))
                    }
                    return@thread
                }
            }
        }
    }

    // ---------- Playlist parsing ----------

    suspend fun fetchPlaylist(url: String): RemotePlaylist {
        if (!ensureInit()) throw EngineException(Kind.OTHER, "yt-dlp not ready: ${initError.value}")
        val pid = "fetch-${System.nanoTime()}"
        val out: String? = runProcess<String?>(pid, 240_000, 240_000, { null }) {
            val req = YoutubeDLRequest(url).apply {
                addOption("--flat-playlist")
                addOption("-J")
                addOption("--ignore-errors")
                addOption("--no-warnings")
                addOption("--socket-timeout", "30")
                addOption("--retries", "3")
                withCookies()
            }
            try {
                YoutubeDL.getInstance().execute(req, pid, null).out
            } catch (e: YoutubeDLException) {
                Log.w(TAG, "playlist fetch failed: ${e.message?.take(2000)}")
                throw EngineException(classify(e.message), shortError(e.message))
            }
        }
        if (out == null) throw EngineException(Kind.NETWORK, "Timed out reading the playlist")
        return try { parse(out) } catch (e: Exception) {
            throw EngineException(Kind.OTHER, "Could not read playlist: ${e.message}")
        }
    }

    private fun JSONObject.str(key: String): String? =
        if (isNull(key)) null else optString(key).takeIf { it.isNotBlank() }

    private fun parse(json: String): RemotePlaylist {
        val root = JSONObject(json)
        val entries = root.optJSONArray("entries") ?: throw IllegalStateException("not a playlist URL")
        // Only skip what is certainly gone. "needs_auth"/"premium_only" in a LISTING often still downloads
        // (it works in the YouTube Music app because you're signed in), so those get a real attempt.
        val bad = setOf("private")
        val items = ArrayList<RemoteItem>()
        for (i in 0 until entries.length()) {
            val e = entries.optJSONObject(i) ?: continue
            val id = e.str("id") ?: continue
            val title = e.str("title") ?: "Video $id"
            val gone = title == "[Deleted video]" || title == "[Private video]" || (e.str("availability") in bad)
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

    private val audioExt = setOf("m4a", "opus", "ogg", "mp3", "aac", "flac", "webm")

    /** A finished audio file is exactly "<id>.<audio ext>". Partial/intermediate files never match. */
    private fun findFile(dir: File, id: String): File? {
        val re = Regex("^${Regex.escape(id)}\\.([A-Za-z0-9]+)$")
        return dir.listFiles()?.firstOrNull {
            val m = re.matchEntire(it.name)
            m != null && m.groupValues[1].lowercase() in audioExt && it.length() > 0
        }
    }

    fun deleteFile(uri: String) {
        runCatching { Uri.parse(uri).path?.let { File(it).delete() } }
    }

    suspend fun download(id: String, q: QualityPreset, onProgress: (Int) -> Unit): DownloadResult {
        if (!ensureInit()) return DownloadResult.Failed("yt-dlp not ready: ${initError.value}")
        val dir = outputDir(q)
        findFile(dir, id)?.let { return DownloadResult.Success(it) }

        // 1) your preferred format; 2) fallback: whatever YouTube offers, converted to m4a by FFmpeg.
        //    (Without a JS runtime YouTube often hides audio-only formats -> "Requested format is not available".)
        //    3) the YouTube Music address (some songs only resolve there); 4) other YouTube player clients.
        val attempts = listOf(
            Attempt(q.format, false),
            Attempt("bestaudio/best", true),
            Attempt("bestaudio/best", true, host = "music.youtube.com"),
            Attempt("bestaudio/best", true, clients = "default,tv,web_safari,android_vr")
        )
        var last: DownloadResult = DownloadResult.Failed("no attempt made")
        for (a in attempts) {
            val pid = "dl-$id-${System.nanoTime()}"        // unique, so a stuck earlier process can't block us
            val r = runProcess<DownloadResult>(
                pid, stallMs = 180_000, maxMs = 20 * 60_000L,
                onTimeout = { DownloadResult.Retry(Kind.NETWORK, "Stalled: no progress for 3 minutes") }
            ) { touch -> runDownload(pid, id, a, dir, onProgress, touch) }
            when (r) {
                is DownloadResult.Failed, is DownloadResult.Unavailable -> last = r   // try the next fallback
                else -> return r                                                      // Success / Retry
            }
        }
        return last
    }

    private fun runDownload(
        pid: String, id: String, a: Attempt, dir: File, onProgress: (Int) -> Unit, touch: () -> Unit
    ): DownloadResult {
        val req = YoutubeDLRequest("https://${a.host}/watch?v=$id").apply {
            addOption("-f", a.format)
            a.clients?.let { addOption("--extractor-args", "youtube:player_client=$it") }
            if (a.extractAudio) {
                addOption("-x")
                addOption("--audio-format", "m4a")
                addOption("--audio-quality", "0")
            }
            addOption("-o", "${dir.absolutePath}/%(id)s.%(ext)s")   // video-ID filenames
            addOption("--no-playlist")
            addOption("--continue")
            addOption("--no-overwrites")
            addOption("--no-mtime")
            addOption("--no-warnings")
            addOption("--retries", "5")
            addOption("--fragment-retries", "5")
            addOption("--socket-timeout", "30")
            withCookies()
        }
        return try {
            YoutubeDL.getInstance().execute(req, pid, { p, _, _ ->
                touch()
                onProgress(p.toInt().coerceIn(0, 100))
            })
            findFile(dir, id)?.let { DownloadResult.Success(it) }
                ?: DownloadResult.Failed("Finished but no audio file found")
        } catch (e: YoutubeDLException) {
            Log.w(TAG, "yt-dlp failed for $id (format ${a.format}): ${e.message?.take(2000)}")
            val msg = shortError(e.message)
            when (val k = classify(e.message)) {
                Kind.UNAVAILABLE -> DownloadResult.Unavailable(msg)
                Kind.NETWORK, Kind.RATE_LIMIT -> DownloadResult.Retry(k, msg)
                Kind.FORMAT, Kind.OTHER -> DownloadResult.Failed(msg)
            }
        } catch (e: InterruptedException) {
            DownloadResult.Failed("Cancelled")
        }
    }

    /** Last "ERROR" line of yt-dlp's output: short and useful to show in the app. */
    private fun shortError(raw: String?): String {
        val lines = raw.orEmpty().lines().map { it.trim() }.filter { it.isNotEmpty() }
        return (lines.lastOrNull { it.contains("ERROR", ignoreCase = true) } ?: lines.lastOrNull() ?: "unknown error").take(220)
    }

    private fun classify(raw: String?): Kind {
        val m = raw.orEmpty().lowercase()
        return when {
            // Not "unavailable": the video exists, our format choice failed -> fallback attempt handles it.
            "requested format" in m || "format is not available" in m -> Kind.FORMAT
            "429" in m || "too many requests" in m || "rate limit" in m || "rate-limit" in m ||
                "not a bot" in m || "confirm you" in m -> Kind.RATE_LIMIT
            "private video" in m || "video is private" in m || "video unavailable" in m ||
                "video is unavailable" in m || "has been removed" in m || "is no longer available" in m ||
                "video is not available" in m || "members-only" in m || "members only" in m ||
                "join this channel" in m || "confirm your age" in m || "in your country" in m ||
                "account associated with this video has been terminated" in m -> Kind.UNAVAILABLE
            "unable to download" in m || "timed out" in m || "timeout" in m || "connection" in m ||
                "network is unreachable" in m || "temporary failure" in m || "name resolution" in m ||
                "unable to resolve" in m || "ssl" in m || "eof" in m || "unexpected end" in m -> Kind.NETWORK
            else -> Kind.OTHER
        }
    }
}
