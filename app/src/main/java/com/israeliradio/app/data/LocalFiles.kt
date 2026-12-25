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
    /** The folder you picked that it was found in. */
    val tree: String get() = uri.substringBefore("/document/")
    /** One folder on the device: "Music" in two of the picked places is two folders. */
    val folderKey: String get() = Integer.toHexString(tree.hashCode()) + "/" + folder
    /** "Song name" from "01 - Song name.mp3". */
    val title: String get() = name.substringBeforeLast('.').replace(Regex("^\\d{1,3}[ ._-]+"), "").replace('_', ' ').trim().ifEmpty { name }
    val isVideo: Boolean get() = mime?.startsWith("video/") == true || name.substringAfterLast('.').lowercase() in LocalFiles.VIDEO_EXT

    fun toStation(): Station = Station(
        id = id, name = title, streams = listOf(uri), kind = LocalFiles.KIND, show = folder.ifEmpty { null },
    )
}

@Serializable
private data class LocalState(val trees: List<String> = emptyList(), val files: List<LocalFile> = emptyList(), val scannedAt: Long = 0, val lost: Set<String> = emptySet())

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
        const val MAX_FILES = 8000
        private const val MAX_DEPTH = 8
        /** Files that are queued at once. */
        const val QUEUE = 200

        /** The part of a long list to queue: [most] places around the one that was tapped. */
        fun window(size: Int, at: Int, most: Int = QUEUE): IntRange {
            if (size <= most) return 0 until size
            val from = (at - most / 4).coerceIn(0, size - most)
            return from until from + most
        }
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
    private val _lost = MutableStateFlow<Set<String>>(emptySet())
    /** Files in the list that can't be opened any more (access to their folder was lost, or they were moved). */
    val lost: StateFlow<Set<String>> = _lost.asStateFlow()
    private var loaded = false

    suspend fun load() = lock.withLock {
        if (loaded) return@withLock
        withContext(Dispatchers.IO) {
            runCatching { json.decodeFromString(LocalState.serializer(), file.readText()) }.getOrNull()?.let {
                _folders.value = it.trees; _files.value = it.files; _lost.value = it.lost
            }
        }
        loaded = true
    }

    fun byId(id: String): LocalFile? = _files.value.firstOrNull { it.id == id }

    /** The files in the same folder as [f], in name order (for next/previous). */
    fun sameFolder(f: LocalFile): List<LocalFile> = _files.value.filter { it.folderKey == f.folderKey }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })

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

    /** Remembers files that couldn't be opened, so they are shown as such and not tried over and over. */
    suspend fun markLost(ids: Set<String>) {
        load()
        if (ids.isEmpty() || _lost.value.containsAll(ids)) return
        lock.withLock { _lost.value = _lost.value + ids; store() }
        Diag.log("local", "${ids.size} files can't be opened")
    }

    /** Takes the files that can't be opened out of the list, and any folder that can't be read. */
    suspend fun removeLost() {
        load()
        lock.withLock {
            _folders.value = _folders.value.filter { t -> _files.value.any { it.uri.startsWith("$t/") && it.id !in _lost.value } || canRead(t) }
            _files.value = _files.value.filter { it.id !in _lost.value }
            _lost.value = emptySet()
            store()
        }
    }

    /** Android still lets the app read this folder. */
    fun canRead(tree: String): Boolean = runCatching { context.contentResolver.persistedUriPermissions.any { it.isReadPermission && it.uri.toString() == tree } }.getOrDefault(true)

    /** Writes the list to the phone (called with the lock held). */
    private suspend fun store() = withContext(Dispatchers.IO) {
        runCatching {
            file.saveText(json.encodeToString(LocalState.serializer(), LocalState(_folders.value, _files.value, System.currentTimeMillis(), _lost.value)))
        }.onFailure { SaveTrouble.say(context, "the list of your files", it) }
    }

    private val one = Mutex()
    private val _limited = MutableStateFlow(false)
    /** There were more files than the list takes. */
    val limited: StateFlow<Boolean> = _limited.asStateFlow()

    /** The folders' files by [LocalFile.folderKey], each with the name to show, in name order. */
    fun byFolder(files: List<LocalFile> = _files.value): List<Triple<String, String, List<LocalFile>>> =
        files.groupBy { it.folderKey }.map { (k, l) -> Triple(k, l[0].folder.substringAfterLast('/').ifEmpty { folderName(l[0].tree).substringAfterLast(" › ") }, l) }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.second })

    /** Looks through the chosen folders again; a second call waits for the first and then looks once more. */
    suspend fun rescan() = one.withLock {
        load()
        _scanning.value = true
        try {
            val gone = HashSet<String>()
            val found = withContext(Dispatchers.IO) {
                val out = ArrayList<LocalFile>()
                for (t in _folders.value) {
                    if (out.size >= MAX_FILES) break
                    val before = out.size
                    runCatching { scanTree(Uri.parse(t), out) }.onFailure {
                        Diag.log("local", "folder unreadable (access removed?): ${it.javaClass.simpleName}")
                        // Its files stay in the list, marked: they may only need the folder to be chosen again.
                        while (out.size > before) out.removeAt(out.lastIndex)
                        _files.value.filter { f -> f.uri.startsWith("$t/") }.forEach { f -> out += f; gone += f.id }
                    }
                }
                out
            }
            _limited.value = found.size >= MAX_FILES
            lock.withLock {
                _files.value = found
                _lost.value = gone
                store()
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
