package androidx.core.content

import android.content.Context
import android.net.Uri

object ContextCompat { fun checkSelfPermission(c: Context, p: String): Int = 0; fun getMainExecutor(c: Context): java.util.concurrent.Executor = java.util.concurrent.Executor { javax.swing.SwingUtilities.invokeLater(it) } }
object FileProvider { fun getUriForFile(c: Context, authority: String, f: java.io.File): Uri = Uri.fromFile(f) }
