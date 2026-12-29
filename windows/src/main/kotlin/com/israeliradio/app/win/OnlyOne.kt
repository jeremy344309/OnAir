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
    private val file = File(dir, "running"); private val port = File(dir, "running.port"); private var lock: FileLock? = null
    /** false: another one runs already, and was asked to show itself. */
    fun first(args: List<String>, onOther: (List<String>) -> Unit): Boolean {
        lock = runCatching { RandomAccessFile(file, "rw").channel.tryLock() }.getOrNull()
        if (lock == null) {  runCatching { val (p, word) = port.readText().split(' '); Socket(InetAddress.getLoopbackAddress(), p.toInt()).use { s -> s.getOutputStream().write((word + "\n" + args.joinToString("\n") + "\n\n").toByteArray()); s.getOutputStream().flush() } }; return false }
        val word = java.util.UUID.randomUUID().toString()
        runCatching { val s = ServerSocket(0, 4, InetAddress.getLoopbackAddress()); port.writeText("${s.localPort} $word")
            thread(isDaemon = true, name = "one") { while (true) { runCatching { s.accept().use { x -> x.soTimeout = 3_000; val r = x.getInputStream().bufferedReader(); if (r.readLine() == word) { val l = ArrayList<String>(); while (l.size < 200) { val t = r.readLine(); if (t.isNullOrEmpty()) break; l += t }; onOther(l) } } } } } }.onFailure { Diag.log("app", "one at a time: ${it.javaClass.simpleName}") }
        return true
    }
}
