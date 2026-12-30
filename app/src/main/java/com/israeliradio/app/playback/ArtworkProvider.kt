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
 *  content://<pkg>.artwork/img/<sig>?u=…  a remote image this app asked for (album art, directory logos)
 *
 * The provider has to be open to other apps (the car's media host reads it), so an image link is
 * only served when its signature was made with this install's private key: other apps can't make
 * the app fetch addresses of their choosing. Addresses on the phone or the home network are never
 * fetched, and only real pictures (checked by decoding) up to 4 MB are served.
 */
class ArtworkProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val ctx = context ?: throw FileNotFoundException()
        if (mode != "r") throw FileNotFoundException("read only")
        val segments = uri.pathSegments
        val file = if (segments.firstOrNull() == "station" && segments.size >= 2) {
            stationFile(ctx, segments[1])
        } else if (segments.firstOrNull() == "tag" && segments.size >= 3) {
            // A cover picture taken from one of your files' tags (only links this app made).
            val name = segments[2].takeIf { Regex("tag_[0-9a-f]{40}\\.img").matches(it) } ?: throw FileNotFoundException()
            if (segments[1] != sign(ctx, name)) throw FileNotFoundException()
            File(File(ctx.cacheDir, "filecovers"), name).takeIf { it.exists() } ?: throw FileNotFoundException()
        } else if (segments.firstOrNull() == "comp" && segments.size >= 2) {
            val name = segments[1].takeIf { Regex("comp_[0-9a-f]{40}\\.png").matches(it) } ?: throw FileNotFoundException()
            File(File(ctx.cacheDir, "artwork"), name).takeIf { it.exists() } ?: throw FileNotFoundException()
        } else {
            val url = uri.getQueryParameter("u") ?: throw FileNotFoundException("no url")
            // Only links this app made (signed with this install's key), and only web images.
            if (segments.firstOrNull() != "img" || !(url.startsWith("https://") || url.startsWith("http://")) ||
                segments.getOrNull(1) != sign(ctx, url)) throw FileNotFoundException()
            remoteFile(ctx, url, uri.getQueryParameter("q") != null)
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

    private fun remoteFile(ctx: Context, url: String, unsaid: Boolean = false): File {
        val dir = File(ctx.cacheDir, "artwork").apply { mkdirs() }
        val file = File(dir, sha1(url))
        if (file.exists() && file.length() > 0L) return file
        val client = ctx.container.http.newBuilder().callTimeout(8, TimeUnit.SECONDS).dns(PublicOnlyDns)
            // A link with a numeric address (no name to look up) is checked once connected
            // (only for direct connections: through a proxy the address seen is the proxy's).
            .addNetworkInterceptor { chain ->
                val route = chain.connection()?.route()
                if (route != null && route.proxy.type() == java.net.Proxy.Type.DIRECT) {
                    val addr = route.socketAddress.address
                    if (addr != null && !isPublic(addr)) throw java.io.IOException("not a public address")
                }
                chain.proceed(chain.request())
            }
            .build()
        try {
            client.newCall(Request.Builder().url(url).apply { if (unsaid) tag(com.israeliradio.app.Unsaid::class.java, com.israeliradio.app.Unsaid) }.build()).execute().use { r ->
                val type = r.header("Content-Type") ?: ""
                if (!r.isSuccessful || type.contains("svg") || type.contains("html")) throw FileNotFoundException("bad image")
                val body = r.body ?: throw FileNotFoundException("empty")
                if (body.contentLength() > MAX_BYTES) throw FileNotFoundException("too big")
                // Read at most 4 MB (a link that sends more is not a picture we want).
                val buf = okio.Buffer()
                val src = body.source()
                while (buf.size <= MAX_BYTES && src.read(buf, 64 * 1024) != -1L) { /* keep reading */ }
                if (buf.size > MAX_BYTES) throw FileNotFoundException("too big")
                val bytes = buf.readByteArray()
                val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw FileNotFoundException("not a picture")
                // Too many pixels to open safely, however small the file.
                if (bounds.outWidth.toLong() * bounds.outHeight > MAX_PIXELS || maxOf(bounds.outWidth, bounds.outHeight) > 12_000) throw FileNotFoundException("picture too large")
                val tmp = File(dir, file.name + "." + Thread.currentThread().id + ".tmp")
                tmp.writeBytes(bytes)
                if (!tmp.renameTo(file) && !(file.exists() && file.length() > 0)) { tmp.delete(); throw FileNotFoundException("couldn't save") }
                tmp.delete()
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

    /** Looks up web addresses, refusing ones on this phone or the local network (also after redirects). */
    private object PublicOnlyDns : okhttp3.Dns {
        override fun lookup(hostname: String): List<java.net.InetAddress> {
            val all = okhttp3.Dns.SYSTEM.lookup(hostname)
            val ok = all.filter { isPublic(it) }
            if (ok.isEmpty()) throw java.net.UnknownHostException("not a public address: $hostname")
            return ok
        }
    }

    companion object {
        private const val MAX_BYTES = 4_000_000L
        const val MAX_PIXELS = 30_000_000L
        @Volatile private var key: javax.crypto.spec.SecretKeySpec? = null

        /** True for addresses on the internet; false for this phone, the home network and the like. */
        fun isPublic(a: java.net.InetAddress): Boolean {
            if (a.isLoopbackAddress || a.isSiteLocalAddress || a.isLinkLocalAddress || a.isAnyLocalAddress || a.isMulticastAddress) return false
            val b = a.address
            if (a is java.net.Inet6Address && (b[0].toInt() and 0xfe) == 0xfc) return false // unique local (fc00::/7)
            if (a is java.net.Inet4Address && (b[0].toInt() and 0xff) == 100 && (b[1].toInt() and 0xc0) == 64) return false // carrier NAT
            return true
        }

        /** This install's private key for signing image links (made once, kept in the app's private storage). */
        private fun key(context: Context): javax.crypto.spec.SecretKeySpec = key ?: synchronized(this) {
            key ?: run {
                val prefs = context.applicationContext.getSharedPreferences("artwork", Context.MODE_PRIVATE)
                val saved = prefs.getString("k", null)?.let { runCatching { android.util.Base64.decode(it, android.util.Base64.NO_WRAP) }.getOrNull() }
                val bytes = saved?.takeIf { it.size == 32 } ?: ByteArray(32).also {
                    java.security.SecureRandom().nextBytes(it)
                    prefs.edit().putString("k", android.util.Base64.encodeToString(it, android.util.Base64.NO_WRAP)).commit()
                }
                javax.crypto.spec.SecretKeySpec(bytes, "HmacSHA256").also { key = it }
            }
        }

        /** Signature of [url] with this install's key (HMAC-SHA256, hex). */
        fun sign(context: Context, url: String): String {
            val mac = javax.crypto.Mac.getInstance("HmacSHA256")
            mac.init(key(context))
            return mac.doFinal(url.toByteArray()).joinToString("") { "%02x".format(it) }
        }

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
        /** A cover from a file's tags ("file://…/artwork/tag_….img"), else null. */
        fun tagUri(context: Context, url: String): Uri? {
            if (!url.startsWith("file:")) return null
            val name = url.substringAfterLast('/').takeIf { Regex("tag_[0-9a-f]{40}\\.img").matches(it) } ?: return null
            return Uri.Builder().scheme("content").authority(authority(context)).appendPath("tag").appendPath(sign(context, name)).appendPath(name).build()
        }

        /** The logo of a TV channel: its website stays out of the report. */
        fun channelUri(context: Context, url: String): Uri = remoteUri(context, url).buildUpon().appendQueryParameter("q", "1").build()
        fun remoteUri(context: Context, url: String): Uri =
            Uri.Builder().scheme("content").authority(authority(context))
                .appendPath("img").appendPath(sign(context, url)).appendQueryParameter("u", url).build()
    }
}
