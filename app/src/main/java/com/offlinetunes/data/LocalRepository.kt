package com.offlinetunes.data

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.util.Log
import com.offlinetunes.data.db.LocalDao
import com.offlinetunes.data.db.LocalSourceEntity
import com.offlinetunes.data.db.LocalTrackEntity
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "Dhakmusic"

/**
 * Songs from the phone's own storage. Uses the system file picker (no storage permission needed):
 * the app keeps a persistable read grant for every file/folder the user picks.
 */
@Singleton
class LocalRepository @Inject constructor(
    @ApplicationContext private val ctx: Context,
    private val dao: LocalDao,
    private val messenger: Messenger
) {
    // Own scope: scanning keeps going if the user leaves the screen.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private val _busy = MutableStateFlow<String?>(null)
    val busy: StateFlow<String?> = _busy.asStateFlow()

    private val audioExt = setOf("mp3", "m4a", "aac", "flac", "ogg", "opus", "oga", "wav", "wma", "amr", "mka", "webm", "3gp", "mp4")
    private val notAudioExt = setOf("m3u", "m3u8", "pls", "jpg", "jpeg", "png", "txt", "lrc", "nfo", "cue")

    // ---------- Public actions (fire and forget; results come as toasts) ----------

    fun addFiles(uris: List<Uri>) {
        scope.launch {
            lock.withLock {
                try {
                    val out = ArrayList<LocalTrackEntity>()
                    uris.forEachIndexed { i, u ->
                        _busy.value = "Reading songs ${i + 1}/${uris.size}…"
                        persist(u)
                        out += readTrack(u, "files", null)
                    }
                    dao.upsertTracks(out)
                    messenger.show("Added ${out.size} songs")
                } catch (e: Exception) {
                    Log.w(TAG, "addFiles failed", e)
                    messenger.show("Could not add those files")
                } finally { _busy.value = null }
            }
        }
    }

    fun addFolder(tree: Uri) {
        scope.launch {
            lock.withLock {
                try {
                    persist(tree)
                    dao.upsertSource(LocalSourceEntity(tree.toString(), folderName(tree)))
                    val n = scan(tree.toString())
                    messenger.show(if (n > 0) "Added $n songs" else "No new songs found in that folder")
                } catch (e: Exception) {
                    Log.w(TAG, "addFolder failed", e)
                    messenger.show("Could not read that folder")
                } finally { _busy.value = null }
            }
        }
    }

    fun rescan(treeUri: String) { rescanAll(listOf(treeUri)) }

    fun rescanAll(only: List<String>? = null) {
        scope.launch {
            lock.withLock {
                try {
                    val targets = only ?: dao.getSources().map { it.treeUri }
                    var added = 0
                    targets.forEach { added += scan(it) }
                    messenger.show(if (added > 0) "Found $added new songs" else "Library is up to date")
                } catch (e: Exception) {
                    Log.w(TAG, "rescan failed", e)
                    messenger.show("Scan failed: ${e.message?.take(80)}")
                } finally { _busy.value = null }
            }
        }
    }

    fun removeFolder(treeUri: String) {
        scope.launch {
            dao.deleteBySource(treeUri)
            dao.deleteSource(treeUri)
            runCatching {
                ctx.contentResolver.releasePersistableUriPermission(Uri.parse(treeUri), Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
    }

    fun removeTrack(uri: String) { scope.launch { dao.deleteTracks(listOf(uri)) } }

    // ---------- Scanning ----------

    /** Returns how many NEW songs were added. */
    private suspend fun scan(treeUri: String): Int {
        val tree = Uri.parse(treeUri)
        _busy.value = "Scanning folder…"
        val found = ArrayList<Pair<Uri, String>>()
        walk(tree, DocumentsContract.getTreeDocumentId(tree), found)

        val known = dao.urisOf(treeUri).toSet()
        val foundSet = found.map { it.first.toString() }.toSet()
        // If the folder suddenly lists as empty (permission lost, SD card out) keep what we have.
        if (found.isNotEmpty()) {
            val gone = (known - foundSet).toList()
            gone.chunked(400).forEach { dao.deleteTracks(it) }
        }
        val fresh = found.filter { it.first.toString() !in known }
        val out = ArrayList<LocalTrackEntity>()
        fresh.forEachIndexed { i, (u, name) ->
            _busy.value = "Reading songs ${i + 1}/${fresh.size}…"
            out += readTrack(u, treeUri, name)
            if (out.size >= 50) { dao.upsertTracks(out.toList()); out.clear() }   // songs appear while scanning
        }
        if (out.isNotEmpty()) dao.upsertTracks(out)
        return fresh.size
    }

    private fun walk(tree: Uri, docId: String, out: MutableList<Pair<Uri, String>>) {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
        val cols = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )
        val subdirs = ArrayList<String>()
        ctx.contentResolver.query(children, cols, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0) ?: continue
                val name = c.getString(1).orEmpty()
                val mime = c.getString(2).orEmpty()
                val ext = name.substringAfterLast('.', "").lowercase()
                when {
                    mime == DocumentsContract.Document.MIME_TYPE_DIR -> subdirs += id
                    ext in notAudioExt -> {}
                    mime.startsWith("audio/") || mime == "application/ogg" || ext in audioExt ->
                        out += DocumentsContract.buildDocumentUriUsingTree(tree, id) to name
                }
            }
        }
        subdirs.forEach { walk(tree, it, out) }
    }

    private fun folderName(tree: Uri): String {
        val docUri = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val name = runCatching {
            ctx.contentResolver.query(docUri, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull()
        return name?.takeIf { it.isNotBlank() }
            ?: DocumentsContract.getTreeDocumentId(tree).substringAfterLast(':').ifBlank { "Folder" }
    }

    // ---------- Reading tags ----------

    private fun readTrack(uri: Uri, source: String, knownName: String?): LocalTrackEntity {
        var title: String? = null
        var artist: String? = null
        var duration = 0L
        var art: String? = null
        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(ctx, uri)
            title = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.trim()?.takeIf { it.isNotEmpty() }
            artist = (mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?: mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST))
                ?.trim()?.takeIf { it.isNotEmpty() }
            duration = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            art = saveArt(mmr.embeddedPicture, uri)
        } catch (e: Exception) {
            Log.w(TAG, "tags unreadable for $uri: ${e.message}")
        } finally {
            runCatching { mmr.release() }
        }
        val fileName = knownName ?: queryName(uri) ?: "Unknown song"
        return LocalTrackEntity(
            uri = uri.toString(),
            title = title ?: fileName.substringBeforeLast('.').ifBlank { fileName },
            artist = artist, durationMs = duration, artUri = art, sourceUri = source
        )
    }

    private fun queryName(uri: Uri): String? = runCatching {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull()

    /** Saves embedded cover art as a small JPEG and returns its file:// URI. */
    private fun saveArt(bytes: ByteArray?, uri: Uri): String? {
        if (bytes == null || bytes.isEmpty()) return null
        return try {
            val dir = File(ctx.filesDir, "art").apply { mkdirs() }
            val name = MessageDigest.getInstance("MD5").digest(uri.toString().toByteArray())
                .joinToString("") { "%02x".format(it) }
            val f = File(dir, "$name.jpg")
            if (!f.exists()) {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                var sample = 1
                while (bounds.outWidth / (sample * 2) >= 600 && bounds.outHeight / (sample * 2) >= 600) sample *= 2
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
                    ?: return null
                f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
                bmp.recycle()
            }
            Uri.fromFile(f).toString()
        } catch (e: Exception) { null }
    }

    private fun persist(uri: Uri) {
        runCatching {
            ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}
