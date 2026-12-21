package com.israeliradio.app.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import com.israeliradio.app.Diag
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** A music or video file in a folder you chose (only its sound is played). */
@Serializable
data class LocalFile(
    val uri: String,
    val name: String,
    /** The folder it is in, relative to the chosen folder ("" = the chosen folder itself). */
    val folder: String,
    val mime: String? = null,
    val size: Long = 0,
    val modified: Long = 0,
) {
    val id: String get() = LocalFiles.PREFIX + uri
    /** "Song name" from "01 - Song name.mp3". */
    val title: String get() = name.substringBeforeLast('.').replace(Regex("^\\d{1,3}[ ._-]+"), "").replace('_', ' ').trim().ifEmpty { name }
    val isVideo: Boolean get() = mime?.startsWith("video/") == true || name.substringAfterLast('.').lowercase() in LocalFiles.VIDEO_EXT

    fun toStation(): Station = Station(
        id = id, name = title, streams = listOf(uri), kind = LocalFiles.KIND, show = folder.ifEmpty { null },
    )
}

@Serializable
private data class LocalState(val trees: List<String> = emptyList(), val files: List<LocalFile> = emptyList(), val scannedAt: Long = 0)

/**
 * Your own music: folders you pick on the phone (or a memory card), searched for audio files and
 * the sound of video files. Android keeps the permission to read the folder until you remove it.
 */
class LocalFiles(private val context: Context) {
    companion object {
        const val PREFIX = "local:"
        const val KIND = "local"
        val AUDIO_EXT = setOf("mp3", "m4a", "aac", "flac", "ogg", "oga", "opus", "wav", "wma", "amr", "mka", "alac", "aiff", "aif", "3gp")
        val VIDEO_EXT = setOf("mp4", "mkv", "webm", "mov", "m4v", "avi", "ts", "3g2")
        private const val MAX_FILES = 8000
        private const val MAX_DEPTH = 8
    }

    private val file = File(context.filesDir, "local_files.json")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val lock = Mutex()
    private val _files = MutableStateFlow<List<LocalFile>>(emptyList())
    val files: StateFlow<List<LocalFile>> = _files.asStateFlow()
    private val _folders = MutableStateFlow<List<String>>(emptyList())
    /** The folders you chose (their document-tree links). */
    val folders: StateFlow<List<String>> = _folders.asStateFlow()
    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning.asStateFlow()
    private var loaded = false

    suspend fun load() = lock.withLock {
        if (loaded) return@withLock
        withContext(Dispatchers.IO) {
            runCatching { json.decodeFromString(LocalState.serializer(), file.readText()) }.getOrNull()?.let {
                _folders.value = it.trees; _files.value = it.files
            }
        }
        loaded = true
    }

    fun byId(id: String): LocalFile? = _files.value.firstOrNull { it.id == id }

    /** The files in the same folder as [f], in name order (for next/previous). */
    fun sameFolder(f: LocalFile): List<LocalFile> = _files.value.filter { it.folder == f.folder }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })

    /** A folder chosen with the system picker: keep access to it and look for music in it. */
    suspend fun addFolder(tree: Uri) {
        load()
        runCatching {
            context.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }.onFailure { Diag.log("local", "couldn't keep access to the folder: ${it.javaClass.simpleName}") }
        lock.withLock { if (tree.toString() !in _folders.value) _folders.value = _folders.value + tree.toString() }
        rescan()
    }

    suspend fun removeFolder(tree: String) {
        load()
        runCatching { context.contentResolver.releasePersistableUriPermission(Uri.parse(tree), Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        lock.withLock { _folders.value = _folders.value - tree }
        rescan()
    }

    /** Looks through the chosen folders again. */
    suspend fun rescan() {
        load()
        _scanning.value = true
        try {
            val found = withContext(Dispatchers.IO) {
                val out = ArrayList<LocalFile>()
                for (t in _folders.value) {
                    if (out.size >= MAX_FILES) break
                    runCatching { scanTree(Uri.parse(t), out) }.onFailure { Diag.log("local", "folder unreadable (access removed?): ${it.javaClass.simpleName}") }
                }
                out
            }
            lock.withLock {
                _files.value = found
                withContext(Dispatchers.IO) {
                    runCatching {
                        val tmp = File(file.path + ".tmp")
                        tmp.writeText(json.encodeToString(LocalState.serializer(), LocalState(_folders.value, found, System.currentTimeMillis())))
                        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
                    }
                }
            }
            Diag.log("local", "found ${found.size} files in ${_folders.value.size} folder(s)")
        } finally {
            _scanning.value = false
        }
    }

    private fun scanTree(tree: Uri, out: MutableList<LocalFile>) {
        val rootId = DocumentsContract.getTreeDocumentId(tree)
        fun walk(docId: String, path: String, depth: Int) {
            if (depth > MAX_DEPTH || out.size >= MAX_FILES) return
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
            val cols = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_SIZE, DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            )
            val dirs = ArrayList<Pair<String, String>>()
            context.contentResolver.query(children, cols, null, null, null)?.use { c ->
                while (c.moveToNext() && out.size < MAX_FILES) {
                    val id = c.getString(0) ?: continue
                    val name = c.getString(1) ?: continue
                    val mime = c.getString(2)
                    if (name.startsWith(".")) continue
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) { dirs += id to (if (path.isEmpty()) name else "$path/$name"); continue }
                    val ext = name.substringAfterLast('.', "").lowercase()
                    val playable = mime?.startsWith("audio/") == true || mime?.startsWith("video/") == true || ext in AUDIO_EXT || ext in VIDEO_EXT
                    if (!playable || ext in setOf("m3u", "m3u8", "pls", "cue", "lrc", "srt")) continue
                    out += LocalFile(
                        uri = DocumentsContract.buildDocumentUriUsingTree(tree, id).toString(), name = name, folder = path, mime = mime,
                        size = runCatching { c.getLong(3) }.getOrDefault(0), modified = runCatching { c.getLong(4) }.getOrDefault(0),
                    )
                }
            }
            for ((id, p) in dirs) walk(id, p, depth + 1)
        }
        walk(rootId, "", 0)
    }

    /** A readable name for a chosen folder ("Music", "SD card › Songs"). */
    fun folderName(tree: String): String = runCatching {
        val id = DocumentsContract.getTreeDocumentId(Uri.parse(tree))
        val (vol, path) = id.split(':', limit = 2).let { it[0] to it.getOrElse(1) { "" } }
        val place = if (vol.equals("primary", true)) "" else "$vol › "
        place + path.ifEmpty { "/" }.replace("/", " › ")
    }.getOrDefault(tree)
}
