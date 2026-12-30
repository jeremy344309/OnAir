"""The script of the web channels, tried in Chrome with invented pages. Nothing goes online: every answer is made here.
Run: CHROME=/usr/bin/google-chrome python3 tools/web-check/pages.py"""
import json, os
from pathlib import Path
from playwright.sync_api import sync_playwright

A = Path(__file__).resolve().parents[2] / "app/src/main/assets/web"
JS = (A / "player.js").read_text(); FILM = (A / "sample.webm").read_bytes()
APP, VIEW, FAR = "https://app.example.org", "https://view.example.org", "https://far.example.net"
HEAD = '<meta name=viewport content="width=device-width"><style>body{margin:0;background:#b14}iframe{border:0;width:100vw;height:60vh}aside{position:fixed;inset:20%;background:#888;z-index:99}</style>'
MAIN = '<video id=main muted loop playsinline autoplay style="width:90vw;height:50vh" src="/film.webm"></video>'
EXTRA = '<video id=extra muted loop playsinline autoplay style="position:fixed;bottom:0;left:0;width:25vw;height:18vh" src="/film.webm"></video>'
SAY = "window.__oaWeb()"

def run(b, name, pages, sites, test, frame="", size=(412, 915), any=False):
    ctx = b.new_context(viewport=dict(width=size[0], height=size[1]), service_workers="block")
    ctx.add_init_script(JS.replace("__OA_CONFIG__", json.dumps(dict(sites=sites, frame=frame, any=any))))
    asked = []
    def answer(r):
        u = r.request.url; asked.append(u)
        if u.endswith(".webm"): r.fulfill(body=FILM, content_type="video/webm")
        elif u in pages: r.fulfill(body=pages[u], content_type="text/html")
        else: r.fulfill(body="empty", content_type="text/html")
    ctx.route("**/*", answer); p = ctx.new_page(); p.goto(APP + "/show"); test(p, ctx); ctx.close(); print("ok:", name, flush=True)

def until(p, js, ms=9000): p.wait_for_function(js, timeout=ms)
def full(f, sel, w, h): r = f.locator(sel).bounding_box(); assert [round(r[k]) for k in ("x", "y", "width", "height")] == [0, 0, w, h], r

with sync_playwright() as pw:
    b = pw.chromium.launch(executable_path=os.environ.get("CHROME"), args=["--autoplay-policy=no-user-gesture-required", "--disable-dev-shm-usage"])

    def direct(p, _):
        until(p, SAY + ".phase==='playing'"); s = p.evaluate(SAY); assert s["muted"] and s["depth"] == 0 and s["w"] == 640, s
        full(p, "#main", 412, 915); assert p.evaluate("getComputedStyle(document.querySelector('aside')).visibility") == "hidden"
        p.evaluate("window.__oaWeb('sound')"); until(p, "!main.muted && !" + SAY + ".muted"); assert p.evaluate("extra.muted")
        p.evaluate("window.__oaWeb('pause')"); until(p, SAY + ".phase==='paused'"); p.wait_for_timeout(5600); assert p.evaluate("main.paused"), "a pause holds"
        p.evaluate("window.__oaWeb('play')"); until(p, SAY + ".phase==='playing'")
        p.evaluate("window.__oaWeb('bare')"); assert p.locator("#main").bounding_box()["width"] < 400; assert p.evaluate("getComputedStyle(document.querySelector('aside')).visibility") == "visible"
        p.wait_for_timeout(1500); assert p.evaluate(SAY)["phase"] == "playing", "the page as it is goes on"
        p.evaluate("window.__oaWeb('clean')"); full(p, "#main", 412, 915)
        p.set_viewport_size(dict(width=900, height=420)); p.wait_for_timeout(600); full(p, "#main", 900, 420)
        p.evaluate("main.replaceWith(Object.assign(main.cloneNode(true),{id:'main'}))"); p.wait_for_timeout(2500); until(p, SAY + ".phase==='playing' && !main.muted"); full(p, "#main", 900, 420)
    run(b, "a page with its own video: alone, sound, pause, as it is, turned, replaced", {APP + "/show": HEAD + EXTRA + MAIN + "<aside>note</aside>"}, [APP], direct)

    inner = f'{HEAD}<iframe src="{VIEW}/room/" allowfullscreen></iframe><iframe title=chat allowfullscreen src="https://chat.example.net/x"></iframe><aside>note</aside>'
    def nested(p, _):
        until(p, SAY + ".open"); assert p.evaluate("window.__oaWeb('open')"); until(p, SAY + ".phase==='playing'"); s = p.evaluate(SAY); assert s["depth"] == 1 and s["muted"], s
        p.evaluate("window.__oaWeb('sound')"); f = p.frame(url=VIEW + "/room/"); f.wait_for_function("!main.muted"); assert f.evaluate("extra.muted"); until(p, "!" + SAY + ".muted")
        full(p, "iframe >> nth=0", 412, 915); full(f, "#main", 412, 915)
        p.evaluate("window.__oaWeb('mute')"); f.wait_for_function("main.muted")
        p.evaluate("window.__oaWeb('bare')"); f.wait_for_function("!main.hasAttribute('data-oa-top')"); p.wait_for_timeout(900); assert p.evaluate(SAY)["phase"] == "playing"
        p.evaluate("window.__oaWeb('clean')"); f.wait_for_function("main.hasAttribute('data-oa-top')")
    run(b, "a player in a frame of an allowed website, named by its path", {APP + "/show": inner, VIEW + "/room/": HEAD + EXTRA + MAIN}, [APP, VIEW], nested, frame="/room")

    # A player on a website nobody allowed: named, not touched. Once it is allowed it plays, with sound.
    deep = {APP + "/show": inner, VIEW + "/room/": f'{HEAD}<iframe src="{FAR}/p" allow="autoplay"></iframe>', FAR + "/p": HEAD + "<script>setTimeout(()=>document.body.insertAdjacentHTML('beforeend','" + MAIN + "'),1500)</script>"}
    def asks(p, _):
        until(p, SAY + ".open"); p.evaluate("window.__oaWeb('open')"); until(p, SAY + f".needs==='{FAR}'"); p.evaluate("window.__oaWeb('sound')"); p.wait_for_timeout(2600)
        f = p.frame(url=FAR + "/p"); assert f.evaluate("typeof window.__oaWeb") == "undefined" and f.evaluate("main.muted"), "left alone"
        full(p.frame(url=VIEW + "/room/"), "iframe", 412, 915)
    run(b, "a player on another website is only named", deep, [APP, VIEW], asks)
    def three(p, _):
        until(p, SAY + ".open"); p.evaluate("window.__oaWeb('open')"); p.evaluate("window.__oaWeb('sound')"); until(p, SAY + ".phase==='playing' && !" + SAY + ".muted"); assert p.evaluate(SAY)["depth"] == 2
        f = p.frame(url=FAR + "/p"); assert not f.evaluate("main.muted"); full(f, "#main", 412, 915); assert p.evaluate(SAY)["needs"] == ""
    run(b, "… and plays, late video and all, when it is allowed", deep, [APP, VIEW, FAR], three)

    def outside(p, _): until(p, SAY + f".needs==='{VIEW}'"); assert not p.evaluate(SAY)["open"] and p.evaluate("window.__oaWeb('open')") is False
    run(b, "a page whose player is on another website names it", {APP + "/show": inner, VIEW + "/room/": HEAD + MAIN}, [APP], outside)

    def two(p, _): p.wait_for_timeout(1500); s = p.evaluate(SAY); assert s["needs"] == "" and not s["open"] and s["phase"] == "waiting", s
    run(b, "two possible players: none is picked", {APP + "/show": HEAD + f'<iframe allowfullscreen src="{VIEW}/a"></iframe><iframe allowfullscreen src="{VIEW}/b"></iframe>'}, [APP, VIEW], two)

    # A frame that lies about itself, and a website that sends orders without being allowed to.
    liar = "<script>setInterval(()=>parent.postMessage({oaTick:1,phase:'playing',w:9e9,h:'x',seq:-4,needs:'javascript:alert(1)'},'*'),200);parent.postMessage({oaDo:'sound'},'*')</script>"
    def lies(p, _): until(p, SAY + ".open"); p.wait_for_timeout(900); s = p.evaluate(SAY); assert s["w"] <= 1e5 and s["needs"] == "" and s["seq"] >= 0, s
    run(b, "what a frame says is checked", {APP + "/show": inner, VIEW + "/room/": liar}, [APP, VIEW], lies, frame="/room")
    def stranger(p, _): until(p, SAY + ".phase==='playing'"); p.wait_for_timeout(900); assert p.evaluate("main.muted")
    run(b, "a website that isn't allowed gives no orders", {APP + "/show": HEAD + MAIN + f'<iframe src="{FAR}/x"></iframe>', FAR + "/x": liar}, [APP], stranger)

    # As the app does it: the channels are the owner's own choice, so their players may come from anywhere.
    run(b, "any website: a player two frames deep plays, late video and all", deep, [APP], three, any=True)
    def second(p, _):
        until(p, SAY + ".open"); p.evaluate("window.__oaWeb('open')"); until(p, SAY + ".phase==='playing'"); f = p.frame(url=VIEW + "/b"); full(p, "iframe >> nth=1", 412, 915); full(f, "#main", 412, 915)
        p.evaluate("window.__oaWeb('sound')"); f.wait_for_function("!main.muted"); assert p.frame(url=VIEW + "/a").evaluate("document.querySelector('video')===null")
        p.evaluate("window.__oaWeb('volume:0.25')"); f.wait_for_function("main.volume===0.25"); p.evaluate("window.__oaWeb('mute')"); f.wait_for_function("main.muted"); p.evaluate("window.__oaWeb('sound')"); f.wait_for_function("!main.muted && main.volume===0.25")
        p.wait_for_timeout(5200); assert p.evaluate(SAY)["phase"] == "playing"; full(p, "iframe >> nth=1", 412, 915)
    run(b, "any website: of two frames the one with a video is taken; its volume", {APP + "/show": HEAD + f'<iframe allowfullscreen src="{VIEW}/a"></iframe><iframe allowfullscreen src="{VIEW}/b"></iframe>', VIEW + "/b": HEAD + MAIN}, [APP], second, any=True)
    def advert(p, _): until(p, SAY + ".phase==='playing'"); s = p.evaluate(SAY); assert s["depth"] == 0, s; full(p, "#main", 412, 915); p.wait_for_timeout(2500); assert p.evaluate(SAY)["depth"] == 0
    run(b, "any website: an advertisement with a video isn't the channel", {APP + "/show": HEAD + MAIN + f'<iframe id=ad-1 allowfullscreen src="{FAR}/banner"></iframe>', FAR + "/banner": HEAD + MAIN}, [APP], advert, any=True)
    written = HEAD + "<iframe id=own allowfullscreen></iframe><script>own.srcdoc=" + json.dumps(HEAD + MAIN).replace("</", "<\\/") + "</script>"
    def inside(p, _): until(p, SAY + ".open"); p.evaluate("window.__oaWeb('open')"); until(p, SAY + ".phase==='playing'"); p.evaluate("window.__oaWeb('sound')"); until(p, "!" + SAY + ".muted"); full(p, "#own", 412, 915)
    run(b, "any website: a player the page writes itself", {APP + "/show": written}, [APP], inside, any=True)
    b.close()
print("all ok")
