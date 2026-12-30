package com.israeliradio.app.check

import org.bytedeco.javacpp.Loader
import java.io.File

/** Sound made here: chords and a beat, nobody's music. */
object Media {
    private fun ffmpeg(vararg a: String) { val p = ProcessBuilder(listOf(Loader.load(org.bytedeco.ffmpeg.ffmpeg::class.java), "-nostdin", "-hide_banner", "-loglevel", "error", "-y") + a).inheritIO().start(); check(p.waitFor() == 0) { "ffmpeg: ${a.joinToString(" ")}" } }
    // Four chords with overtones, a bass and a brush: a plain tone isn't music to the model, and rightly so.
    private val SONG = run {
        val bars = listOf(listOf(261.6, 329.6, 392.0), listOf(220.0, 261.6, 329.6), listOf(174.6, 220.0, 261.6), listOf(196.0, 247.0, 293.6))
        val voices = (0..2).joinToString("+") { v -> val f = bars.indices.joinToString("+", "(", ")") { b -> "${bars[b][v]}*between(mod(t,8),${b * 2},${b * 2}+1.99999)" }; (1..4).joinToString("+") { h -> "${0.05 / h}*sin(2*PI*mod(t,2)*$h*$f)" } }
        "($voices)*exp(-3*mod(t,0.5))+0.3*sin(2*PI*55*t)*exp(-9*mod(t,0.5))+0.08*(random(0)*2-1)*exp(-40*mod(t+0.25,0.5))"
    }
    fun radio(): ByteArray { val f = File.createTempFile("radio", ".mp3"); ffmpeg("-f", "lavfi", "-i", "aevalsrc='$SONG|$SONG':s=44100:d=60", "-c:a", "libmp3lame", "-b:a", "128k", f.path); return f.readBytes() }
    /** Ten seconds of a moving test picture with a tone, as live players get it (H.264 and AAC in pieces). */
    fun film(): ByteArray { val f = File.createTempFile("film", ".mp4"); fun make(codec: String) = ffmpeg("-f", "lavfi", "-i", "testsrc2=s=640x360:r=25:d=10", "-f", "lavfi", "-i", "sine=f=440:r=44100:d=10", "-pix_fmt", "yuv420p", "-c:v", codec, "-b:v", "900k", "-g", "25", "-c:a", "aac", "-b:a", "96k", "-ac", "2", "-movflags", "frag_keyframe+empty_moov+default_base_moof", f.path)
        runCatching { make("libopenh264") }.onFailure { make("h264_mf") }; return f.readBytes() }
    fun song(f: File, title: String, artist: String) { ffmpeg("-f", "lavfi", "-i", "aevalsrc='$SONG':s=44100:d=20", "-metadata", "title=$title", "-metadata", "artist=$artist", "-metadata", "album=Made for a test", "-metadata", "date=2020", "-c:a", if (f.extension == "flac") "flac" else "libmp3lame", f.path) }
}

/** Invented websites for the web channels. Every request is answered here; nothing goes online. */
object WebPages {
    val LIST = """#EXTM3U
#EXTINF:-1 tvg-id="only.test" group-title="Israel - News",Broadcast Only
http://127.0.0.1:9/only.m3u8
#EXTINF:-1 group-title="Israel - News",Plain Page
#ONAIR-WEB
https://watch.example.org/plain
#EXTINF:-1 onair="web" group-title="Israel - General",Framed Page
https://watch.example.org/framed/
#ONAIR-WEB
#EXTINF:-1 group-title="Israel - General",Moving Page
https://watch.example.org/moving
#EXTINF:-1 onair="web" group-title="Israel - General",Second Page
https://watch.example.org/second#live
#EXTINF:-1 onair="web",Gone Page
https://watch.example.org/gone
#EXTINF:-1 onair="web",Quiet Page
https://watch.example.org/quiet
#EXTINF:-1 group-title="Israel - Kids",Mended HD
http://127.0.0.1:9/mended.m3u8
#EXTINF:-1 onair="web" group-title="Israel - Kids",Mended
https://watch.example.org/second
"""
    private const val HEAD = "<!doctype html><meta name=viewport content='width=device-width,initial-scale=1'><style>body{margin:0;background:#8a2040;color:#fff;font:16px sans-serif}iframe{border:0;width:90vw;height:55vw}aside{position:fixed;inset:20%;background:#888;z-index:99}</style>"
    private const val FILM = "<video id=main muted loop autoplay playsinline controls style='width:80vw' src='/film.mp4'></video>"
    private const val NOISE = "<aside>An advertisement</aside><script>setInterval(()=>{const a=document.createElement('aside');a.textContent='again';document.body.append(a);setTimeout(()=>a.remove(),900)},1500);setTimeout(()=>{try{window.open('https://elsewhere.example.com/pop')}catch(e){};alert('look here')},2000)</script>"
    // A live player as websites have them: pieces are handed to the browser one after another, for ever.
    private const val LIVE = "<video id=v autoplay playsinline style='width:70vw'></video><script>(async()=>{const b=new Uint8Array(await(await fetch('/film.mp4')).arrayBuffer()),d=new DataView(b.buffer),box=[];for(let p=0;p<b.length;){const n=d.getUint32(p);box.push([String.fromCharCode(...b.slice(p+4,p+8)),b.slice(p,p+n)]);p+=n}const init=box.filter(x=>x[0]=='ftyp'||x[0]=='moov'),rest=box.filter(x=>x[0]=='moof'||x[0]=='mdat'),m=new MediaSource();v.src=URL.createObjectURL(m);await new Promise(r=>m.onsourceopen=r);const s=m.addSourceBuffer('video/mp4; codecs=\"avc1.42E01E, mp4a.40.2\"'),add=x=>new Promise(r=>{s.onupdateend=r;s.appendBuffer(x)});for(const x of init)await add(x[1]);let round=0;for(;;){s.timestampOffset=round*10;for(const x of rest){await add(x[1]);while(s.buffered.length&&s.buffered.end(s.buffered.length-1)-v.currentTime>6)await new Promise(r=>setTimeout(r,300))}round++}})()</script>"
    fun answer(u: String, film: ByteArray): com.israeliradio.app.web.WebPlayer.Companion.Answer? {
        fun page(t: String) = com.israeliradio.app.web.WebPlayer.Companion.Answer(t.toByteArray(), "text/html; charset=utf-8")
        return when (u.substringBefore('#')) {
            "https://watch.example.org/plain" -> page(HEAD + "<h1>Plain</h1><p>text above the picture</p>" + FILM + NOISE + "<footer>More text</footer>")
            "https://watch.example.org/second" -> page(HEAD + "<h1>Second</h1>" + FILM)
            "https://watch.example.org/framed/" -> page(HEAD + "<h1>Framed</h1><iframe title=chat allowfullscreen src='https://chat.example.net/x'></iframe><iframe allow='autoplay;fullscreen' src='https://player.example.net/room'></iframe>" + NOISE)
            "https://player.example.net/room" -> page(HEAD + "<iframe allowfullscreen allow='autoplay' style='width:100vw;height:100vh' src='https://deep.example.com/p'></iframe>")
            "https://deep.example.com/p" -> page(HEAD + "<script>setTimeout(()=>document.body.insertAdjacentHTML('beforeend',\"" + FILM.replace("/film.mp4", "data:video/mp4;base64," + java.util.Base64.getEncoder().encodeToString(film)) + "\"),1200)</script>")
            "https://watch.example.org/moving" -> page("<script>location.replace('https://live.example.com/now')</script>")
            "https://live.example.com/now" -> page(HEAD + "<h1>Live</h1>" + LIVE)
            "https://watch.example.org/quiet" -> page(HEAD + "<h1>Nothing to see</h1><button>Play</button><script>setTimeout(()=>location.href='https://elsewhere.example.com/away',2500)</script>")
            "https://watch.example.org/gone" -> com.israeliradio.app.web.WebPlayer.Companion.Answer("not here".toByteArray(), "text/html", 404)
            else -> if (u.endsWith("/film.mp4")) com.israeliradio.app.web.WebPlayer.Companion.Answer(film, "video/mp4") else null
        }
    }
}
