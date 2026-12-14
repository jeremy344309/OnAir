package com.israeliradio.app.playback

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.israeliradio.app.container
import com.israeliradio.app.data.Station
import kotlinx.coroutines.runBlocking
import okhttp3.Request
import java.io.File
import java.io.FileNotFoundException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Serves station logos and album art to Android Auto and the media notification.
 * Android Auto only loads artwork from content:// or android.resource:// URIs,
 * so remote images are downloaded and cached here.
 *
 *  content://<pkg>.artwork/station/<id>   official logo square (bundled tile as fallback)
 *  content://<pkg>.artwork/img/<hash>?u=… any remote image (album art, directory logos)
 */
class ArtworkProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val ctx = context ?: throw FileNotFoundException()
        val segments = uri.pathSegments
        val file = if (segments.firstOrNull() == "station" && segments.size >= 2) {
            stationFile(ctx, segments[1])
        } else if (segments.firstOrNull() == "comp" && segments.size >= 2) {
            val name = segments[1].takeIf { Regex("comp_[0-9a-f]{40}\\.png").matches(it) } ?: throw FileNotFoundException()
            File(File(ctx.cacheDir, "artwork"), name).takeIf { it.exists() } ?: throw FileNotFoundException()
        } else {
            val url = uri.getQueryParameter("u") ?: throw FileNotFoundException("no url")
            // Only links this app made (the path holds the link's hash), and only web images.
            if (!(url.startsWith("https://") || url.startsWith("http://")) || segments.getOrNull(1) != sha1(url)) throw FileNotFoundException()
            remoteFile(ctx, url)
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    private fun stationFile(ctx: Context, id: String): File {
        val c = ctx.container
        val st = c.registry[id] ?: c.catalog.byId(id) ?: throw FileNotFoundException("unknown station")
        c.logos.cachedFile(st)?.let { return it }
        runBlocking { c.logos.ensure(st, timeoutMs = 6_000) }?.let { return it }
        // Fall back to the bundled tile.
        val res = st.logoRes?.let { ctx.resources.getIdentifier(it, "drawable", ctx.packageName) } ?: 0
        if (res == 0) throw FileNotFoundException("no logo")
        val dir = File(ctx.cacheDir, "artwork").apply { mkdirs() }
        // "_v2": the bundled tiles became the official logos; don't reuse older cached copies.
        val f = File(dir, "tile_${st.logoRes}_v2.png")
        if (!f.exists()) ctx.resources.openRawResource(res).use { input -> f.outputStream().use { input.copyTo(it) } }
        return f
    }

    private fun remoteFile(ctx: Context, url: String): File {
        val dir = File(ctx.cacheDir, "artwork").apply { mkdirs() }
        val file = File(dir, sha1(url))
        if (file.exists() && file.length() > 0L) return file
        val client = ctx.container.http.newBuilder().callTimeout(8, TimeUnit.SECONDS).build()
        try {
            client.newCall(Request.Builder().url(url).build()).execute().use { r ->
                val type = r.header("Content-Type") ?: ""
                if (!r.isSuccessful || type.contains("svg") || type.contains("html")) throw FileNotFoundException("bad image")
                val bytes = r.body?.bytes() ?: throw FileNotFoundException("empty")
                if (bytes.size > 4_000_000) throw FileNotFoundException("too big")
                val tmp = File(dir, file.name + ".tmp")
                tmp.writeBytes(bytes)
                tmp.renameTo(file)
            }
        } catch (e: FileNotFoundException) {
            throw e
        } catch (e: Exception) {
            throw FileNotFoundException(e.message)
        }
        // Keep the cache from growing forever.
        dir.listFiles()?.takeIf { it.size > 300 }?.sortedBy { it.lastModified() }?.take(100)?.forEach { it.delete() }
        return file
    }

    override fun getType(uri: Uri): String = "image/*"
    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?): Int = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?): Int = 0

    companion object {
        fun sha1(s: String): String =
            MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

        private fun authority(context: Context) = "${context.packageName}.artwork"

        /** Best artwork URI for a station, usable by Android Auto. */
        fun artworkUri(context: Context, station: Station): Uri? {
            // Served through this app's content provider: the car's screen reads these reliably.
            if (context.container.logos.hasOfficialLogo(station) || (station.builtIn && station.logoRes != null)) {
                return Uri.Builder().scheme("content").authority(authority(context))
                    .appendPath("station").appendPath(station.id)
                    .appendQueryParameter("v", (station.logo ?: "").hashCode().toString(16) + "b")
                    .build()
            }
            station.logoRes?.let { name ->
                val id = context.resources.getIdentifier(name, "drawable", context.packageName)
                if (id != 0) return Uri.parse("android.resource://${context.packageName}/drawable/$name")
            }
            val logo = station.logo ?: return null
            if (logo.substringBefore('?').endsWith(".svg", ignoreCase = true)) return null
            return remoteUri(context, logo)
        }

        /** Content URI for a picture made by [CarArt]. */
        fun compositeUri(context: Context, name: String): Uri =
            Uri.Builder().scheme("content").authority(authority(context)).appendPath("comp").appendPath(name).build()

        /** Content URI for any remote image (e.g. album art). */
        fun remoteUri(context: Context, url: String): Uri =
            Uri.Builder().scheme("content").authority(authority(context))
                .appendPath("img").appendPath(sha1(url)).appendQueryParameter("u", url).build()
    }
}
