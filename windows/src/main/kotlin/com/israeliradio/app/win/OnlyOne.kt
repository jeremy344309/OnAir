package com.israeliradio.app.win

import com.israeliradio.app.Diag
import java.io.File
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.channels.FileLock
import kotlin.concurrent.thread

/** One OnAir at a time: a second start brings the first one's window forward, and hands over the files it was opened with. */
class OnlyOne(dir: File) {
    private val file = File(dir, "running"); private val port = File(dir, "running.port")
    companion object { /** Kept for as long as the app lives: a lock nobody holds on to opens by itself. */ private val held = ArrayList<Any>() }
    /** false: another one runs already, and showed itself. One that is just closing is waited for. */
    fun first(args: List<String>, onOther: (List<String>) -> Unit): Boolean {
        val end = System.nanoTime() + 12_000_000_000L
        while (true) {
            val lock: FileLock? = try { val f = RandomAccessFile(file, "rw"); val l = f.channel.tryLock(); if (l != null) synchronized(held) { held += f; held += l } else f.close(); l } catch (e: java.nio.channels.OverlappingFileLockException) { null }
            // (A folder that can't be locked is no reason not to start.)
            catch (e: Exception) { Diag.log("app", "one at a time: ${e.javaClass.simpleName}"); return true }
            if (lock != null) break
            if (runCatching { ask(args) }.getOrDefault(false)) return false
            if (System.nanoTime() > end) return false; Thread.sleep(250)
        }
        val word = java.util.UUID.randomUUID().toString()
        runCatching { val s = ServerSocket(0, 4, InetAddress.getLoopbackAddress()); port.writeText("${s.localPort} $word"); synchronized(held) { held += s }
            thread(isDaemon = true, name = "one") { while (true) { runCatching { s.accept().use { x -> x.soTimeout = 3_000; val r = x.getInputStream().bufferedReader(); if (r.readLine() == word) { val l = ArrayList<String>(); while (l.size < 200) { val t = r.readLine(); if (t.isNullOrEmpty()) break; l += t }; if (!closing) { onOther(l); x.getOutputStream().write("ok\n".toByteArray()); x.getOutputStream().flush() } } } } } } }.onFailure { Diag.log("app", "one at a time: ${it.javaClass.simpleName}") }
        return true
    }
    private fun ask(args: List<String>): Boolean { val (p, word) = port.readText().split(' '); return Socket(InetAddress.getLoopbackAddress(), p.toInt()).use { s -> s.soTimeout = 2_500; s.getOutputStream().write((word + "\n" + args.joinToString("\n") + "\n\n").toByteArray()); s.getOutputStream().flush(); s.getInputStream().bufferedReader().readLine() == "ok" } }
}
/** This one is on its way out: whoever starts OnAir now gets a new one. */
@Volatile internal var closing = false
