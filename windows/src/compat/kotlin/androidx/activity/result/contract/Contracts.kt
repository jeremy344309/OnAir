package androidx.activity.result.contract

import android.net.Uri

/** What the system is asked to let the user choose. The window sets [FileDialogs.show]. */
abstract class ActivityResultContract<I, O> { abstract fun ask(input: I, done: (O) -> Unit) }
object FileDialogs {
    enum class Kind { OPEN, SAVE, FOLDER }
    /** Shows Windows' own dialog; null when it was closed. */
    @Volatile var show: (Kind, String?, (java.io.File?) -> Unit) -> Unit = { _, _, d -> d(null) }
}
object ActivityResultContracts {
    class OpenDocument : ActivityResultContract<Array<String>, Uri?>() { override fun ask(input: Array<String>, done: (Uri?) -> Unit) = FileDialogs.show(FileDialogs.Kind.OPEN, null) { done(it?.let(Uri::fromFile)) } }
    class CreateDocument(private val mime: String) : ActivityResultContract<String, Uri?>() { override fun ask(input: String, done: (Uri?) -> Unit) = FileDialogs.show(FileDialogs.Kind.SAVE, input) { done(it?.let(Uri::fromFile)) } }
    class OpenDocumentTree : ActivityResultContract<Uri?, Uri?>() { override fun ask(input: Uri?, done: (Uri?) -> Unit) = FileDialogs.show(FileDialogs.Kind.FOLDER, null) { done(it?.let(android.provider.DocumentsContract::treeOf)) } }
    class RequestPermission : ActivityResultContract<String, Boolean>() { override fun ask(input: String, done: (Boolean) -> Unit) = done(true) }
}
