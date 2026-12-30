#!/usr/bin/env python3
"""Installs the minified app on a running emulator, opens its pages and sheets, and stops with the log if it dies."""
import os, re, subprocess, sys, time, wave, zipfile, xml.etree.ElementTree as E

APP = "app.materialbox.books"
os.makedirs("shots", exist_ok=True)

def adb(*a, check=False):
    r = subprocess.run(["adb", *a], capture_output=True, timeout=300)
    if check and r.returncode: sys.exit(f"adb {' '.join(a)}: {r.stderr.decode()}")
    return r.stdout

def pid(): return adb("shell", "pidof", APP).decode().strip()

def died(what):
    print(f"::error::The app died: {what}")
    print(adb("logcat", "-d", "-b", "crash").decode(errors="replace")[:12000])
    sys.exit(1)

def nodes():
    for _ in range(5):
        adb("shell", "uiautomator", "dump", "/sdcard/ui.xml"); x = adb("shell", "cat", "/sdcard/ui.xml").decode(errors="replace")
        try: return list(E.fromstring(x).iter("node"))
        except E.ParseError: time.sleep(1)
    return []

def find(label, tries=8, front=False):
    for _ in range(tries):
        if start and pid() != start: died(f"looking for {label}")
        # The page behind the player is listed first.
        for n in reversed(nodes()) if front else nodes():
            if label in (n.get("text"), n.get("content-desc")):
                l, t, r, b = map(int, re.findall(r"\d+", n.get("bounds")))
                return (l + r) // 2, (t + b) // 2
        time.sleep(1)
    print([n.get("text") or n.get("content-desc") for n in nodes()]); sys.exit(f"::error::{label} isn't on the screen")

def shot(name):
    with open(f"shots/{name}.png", "wb") as f: f.write(adb("exec-out", "screencap", "-p"))

def tap(label, then=None, name=None, front=False):
    x, y = find(label, front=front); adb("shell", "input", "tap", str(x), str(y)); time.sleep(2)
    if pid() != start: died(f"after a tap on {label}")
    if then: find(then)
    shot(name or re.sub(r"\W+", "-", label.lower())); print("opened", label, flush=True)

def row(label):
    """Scrolls a row of Settings clear of the bar at the bottom."""
    w, h = map(int, re.findall(r"(\d+)x(\d+)", adb("shell", "wm", "size").decode())[-1])
    def swipe(a, b): adb("shell", "input", "swipe", str(w // 2), str(int(h * a)), str(w // 2), str(int(h * b)), "400"); time.sleep(1)
    swipe(0.3, 0.7); swipe(0.3, 0.7)
    for _ in range(8):
        n = next((n for n in nodes() if n.get("text") == label), None)
        if n is not None and int(re.findall(r"\d+", n.get("bounds"))[3]) < h * 0.72: return
        swipe(0.6, 0.4)

def back():
    adb("shell", "input", "keyevent", "BACK"); time.sleep(1.5)
    if pid() != start: died("going back")

start = ""
adb("install", "-r", sys.argv[1], check=True); adb("logcat", "-c")
adb("shell", "am", "start", "-W", "-n", f"{APP}/.MainActivity", check=True); time.sleep(6)
start = pid()
if not start: died("while starting")
find("What are you reading?"); shot("home")
tap("Settings", "Where copies of books come from")
for name, inside in (("Languages", "Only these, for audiobooks"), ("Speed for new audiobooks", "1.5×"), ("Pages", "Text size"), ("TorBox", None), ("Google Books key", "Paste your key"), ("OpenRouter", "Get a key")):
    row(name); tap(name, inside); back()
    # A sheet hides the bar from this script, so seeing the bar means it closed.
    if not any("Library" in (n.get("text"), n.get("content-desc")) for n in nodes()): back()
    find("Library")
row("Addons"); tap("Addons"); back()
tap("Library"); tap("Search"); tap("Manga and light novels", "Light novels"); tap("Light novels")
print("Every page opened")

# Signing in to AniList opens the browser, once the phone's key store has shown that it works. What comes back is made up, so AniList says no.
def front(): return adb("shell", "dumpsys", "activity", "activities").decode(errors="replace").split("topResumedActivity=", 1)[-1].split("\n", 1)[0]
tap("Settings"); row("AniList"); tap("AniList", "Sign in"); tap("Sign in"); time.sleep(4); shot("anilist-browser")
if APP in front(): sys.exit(f"::error::Signing in to AniList opens nothing: {front()}")
adb("shell", "am start -W -a android.intent.action.VIEW -c android.intent.category.BROWSABLE -d 'mbbooks://anilist#access_token=" + "made.up-" * 5 + "&expires_in=100'"); time.sleep(3); shot("anilist-back")
if APP not in front(): sys.exit(f"::error::The way back from AniList doesn't lead to the app: {front()}")
if pid() != start: died("back from AniList")
print("AniList opens and comes back")

# A book of its own, with a chapter in one enormous paragraph, so there's something to read.
def book(path):
    words = " ".join(f"word{i}" for i in range(30000)); short = "".join(f"<p>Paragraph {i}. The tide went out and the boats lay on the sand.</p>" for i in range(150))
    page = lambda t, b: f"<html><body><h1>{t}</h1>{b}</body></html>"
    item = lambda i: f'<item id="{i}" href="{i}.xhtml" media-type="application/xhtml+xml"/>'
    with zipfile.ZipFile(path, "w") as z:
        z.writestr("META-INF/container.xml", '<container><rootfiles><rootfile full-path="b.opf"/></rootfiles></container>')
        z.writestr("b.opf", f'<package xmlns:dc="x"><metadata><dc:title>Test Tide</dc:title><dc:creator>Nobody</dc:creator></metadata><manifest>{item("a")}{item("b")}</manifest><spine><itemref idref="a"/><itemref idref="b"/></spine></package>')
        z.writestr("a.xhtml", page("The sand", short)); z.writestr("b.xhtml", page("The word", f"<p>{words}</p>"))
book("tide.epub")
def give(name, kind):
    """Opens a file with the app, as the phone's own Files app does."""
    adb("push", name, f"/sdcard/Download/{name}", check=True)
    adb("shell", "content", "call", "--uri", "content://media", "--method", "scan_volume", "--arg", "external_primary"); time.sleep(3)
    row_id = re.search(r"_id=(\d+)", adb("shell", "content", "query", "--uri", "content://media/external/file", "--projection", "_id:_display_name", "--where", f"\"_display_name='{name}'\"").decode())
    if not row_id: sys.exit(f"::error::Android's media library doesn't list {name}")
    print(adb("shell", "am", "start", "-n", f"{APP}/.MainActivity", "-a", "android.intent.action.VIEW", "-t", kind, "-d", f"content://media/external/file/{row_id[1]}", "--grant-read-uri-permission").decode()); time.sleep(4)
give("tide.epub", "application/epub+zip"); shot("adding")
try: find("Read", 20)
except SystemExit: print("\n".join(l for l in adb("logcat", "-d").decode(errors="replace").splitlines() if re.search(r"UriGrants|Permission|MediaProvider|materialbox|FATAL", l))[-9000:]); shot("not-added"); raise
shot("book"); tap("Read"); time.sleep(3)
w, h = map(int, re.findall(r"(\d+)x(\d+)", adb("shell", "wm", "size").decode())[-1])
for i in range(25): adb("shell", "input", "tap", str(w - 40), str(h // 2)); time.sleep(0.3)
if pid() != start: died("turning pages")
shot("reading"); print("Read a book")

# A manga of twelve plain pages.
import struct, zlib
def png(w, h, c):
    part = lambda k, d: struct.pack(">I", len(d)) + k + d + struct.pack(">I", zlib.crc32(k + d))
    return b"\x89PNG\r\n\x1a\n" + part(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0)) + part(b"IDAT", zlib.compress((b"\0" + bytes(c) * w) * h)) + part(b"IEND", b"")
with zipfile.ZipFile("testcomic.cbz", "w") as z:
    for i in range(12): z.writestr(f"{i + 1}.png", png(1400, 2000, (40 + i * 15, 90, 200 - i * 12)))
back(); back(); give("testcomic.cbz", "application/vnd.comicbook+zip"); find("Read volume 1", 25); shot("manga"); tap("Read volume 1"); time.sleep(2)
for i in range(6): adb("shell", "input", "tap", "40", str(h // 2)); time.sleep(0.5)
adb("shell", "input", "tap", str(w // 2), str(h // 2)); time.sleep(2); find("Page 7 of 12"); shot("manga-reading"); tap("How pages turn", "One long strip"); tap("One long strip"); time.sleep(2)
adb("shell", "input", "swipe", str(w // 2), str(h * 3 // 4), str(w // 2), str(h // 4), "300"); time.sleep(1); shot("manga-strip")
if pid() != start: died("reading manga")
print("Read a manga")

# Chapters of the same manga, through a Mihon extension (testext) that reads a made-up site on this computer.
import glob, html, json, threading, urllib.parse
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
extension = open(sys.argv[2], "rb").read()
signer = sorted(glob.glob(os.environ["ANDROID_HOME"] + "/build-tools/*/apksigner"))[-1]
key = re.search(r"SHA-256 digest: (\w+)", subprocess.run([signer, "verify", "--print-certs", sys.argv[2]], capture_output=True, text=True, check=True).stdout)[1]
guard = None # Who the site lets in: anybody, whoever passed its check on the page, or only the solver's browser.
class Site(BaseHTTPRequestHandler):
    def log_message(self, *a): pass
    def do_GET(self):
        cookie = self.headers.get("Cookie", ""); agent = self.headers.get("User-Agent", "")
        if guard == "page" and "cf_clearance=page" not in cookie or guard == "solver" and ("cf_clearance=solved" not in cookie or agent != "Solver/1"):
            body = b"<h1>Just a moment</h1><script>setTimeout(function () { document.cookie = 'cf_clearance=page; path=/'; location.reload() }, 4000)</script>"
            self.send_response(403); self.send_header("cf-mitigated", "challenge"); self.send_header("Content-Type", "text/html"); self.send_header("Content-Length", str(len(body))); self.end_headers(); self.wfile.write(body); return
        at = urllib.parse.urlparse(self.path); q = urllib.parse.parse_qs(at.query).get("q", [""])[0]; at = at.path; body = None
        if at == "/repo.json": body = json.dumps({"meta": {"name": "Harbour extensions", "shortName": "H", "website": "https://a.example", "signingKeyFingerprint": key}})
        elif at == "/index.min.json": body = json.dumps([{"name": "Tachiyomi: Lighthouse", "pkg": "app.materialbox.testext", "apk": "light.apk", "lang": "en", "code": 3, "version": "1.6.3", "nsfw": 0, "sources": []}])
        elif at == "/apk/light.apk": body = extension
        elif at == "/find": body = f'<a class="series" href="/s/1">{html.escape(q)}</a>'
        elif at == "/s/1/chapters": body = json.dumps([{"number": n, "title": f"Chapter {n}", "group": "Harbour Scans"} for n in (3, 2, 1)])
        elif re.fullmatch(r"/chapter/[\d.]+", at): body = "<script>[1, 2, 3].map(function (x) { return x * 2 }).length + 1</script>"
        elif at.endswith(".png"): body = png(700, 1000, (90, 40 + 40 * int(at[-5]), 160)) if "Referer" in self.headers else None
        elif at.startswith("/chapter/"): body = f"<img src='{at}.png'>"
        if isinstance(body, str): body = body.encode()
        self.send_response(200 if body else 404); self.send_header("Content-Length", str(len(body or b""))); self.end_headers(); self.wfile.write(body or b"")
threading.Thread(target=ThreadingHTTPServer(("127.0.0.1", 8099), Site).serve_forever, daemon=True).start()
adb("reverse", "tcp:8099", "tcp:8099", check=True)
# Android explains full screen the first time, on top of everything.
adb("shell", "settings", "put", "secure", "immersive_mode_confirmations", "confirmed")
back(); find("Chapters"); tap("Chapters", "Add extensions"); tap("Add extensions", "Manga extensions")
x, y = find("Paste a repository link"); adb("shell", "input", "tap", str(x), str(y)); time.sleep(1); adb("shell", "input", "text", "http://127.0.0.1:8099/index.min.json"); time.sleep(1)
tap("Add", "Harbour extensions", "extensions-list"); tap("Add", "Trust and add", "extensions-trust"); tap("Trust and add", name="extension-added")
try: find("Added", 15)
except SystemExit: shot("extension-not-added"); print("\n".join(l for l in adb("logcat", "-d").decode(errors="replace").splitlines() if re.search(r"materialbox|ClassNotFound|NoSuchMethod|NoClassDef|Injekt", l))[-9000:]); raise
back()
if b"mInputShown=true" in adb("shell", "dumpsys", "input_method"): back()
row("Lighthouse"); tap("Settings of Lighthouse", "Smaller pictures", "extension-settings"); back(); back(); find("Where do you want to read it?", 15); shot("chapters-found"); row("Lighthouse · English"); tap("Lighthouse · English", "Lighthouse", "chapters"); row("Chapter 1"); tap("Chapter 1"); time.sleep(3); shot("chapter")
# This series was left as one long strip, which a chapter keeps too. Then a tap only shows the controls.
adb("shell", "input", "tap", str(w // 2), str(h // 2)); tap("How pages turn", "Right to left", "chapter-ways"); tap("Right to left", name="chapter-by-page")
adb("shell", "input", "tap", str(w // 2), str(h // 2)); time.sleep(1)
for page in (2, 3, 4):
    adb("shell", "input", "tap", "40", str(h // 2)); until = time.time() + 12; shown = []
    while f"Page {page}" not in shown and time.time() < until:
        time.sleep(1); all = nodes(); shown = [n.get("content-desc") for n in all]
        if any(n.get("text") == "Got it" for n in all): tap("Got it", name="full-screen-notice")
if "Page 4" not in shown: shot("chapter-stuck"); sys.exit(f"::error::The last page of the chapter isn't there: {shown}")
if any(n.get("text") == "This page can't be shown" for n in nodes()): sys.exit("::error::A page of the chapter can't be shown")
adb("shell", "input", "tap", "40", str(h // 2)); find("You finished chapter 1"); tap("Read chapter 2"); time.sleep(2); shot("chapter-2"); back(); find("Read chapter 2"); shot("chapters-read")
if pid() != start: died("reading chapters")
print("Read chapters through an extension")

# The same by way of a stand-in for the sync server. The phone itself can't reach the site any more, so whatever still loads went that way.
import base64, hashlib, socket, struct
reached = []; solves = []; solver = False
class Server(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    def log_message(self, *a): pass
    def say(self, code, body):
        b = json.dumps(body).encode(); self.send_response(code); self.send_header("Content-Length", str(len(b))); self.end_headers(); self.wfile.write(b)
    def do_POST(self):
        asked = json.loads(self.rfile.read(int(self.headers.get("Content-Length") or 0)) or b"{}")
        if self.path == "/api/pair/claim": self.say(200, {"code": "WXYZ-2345", "secret": "s", "expiresInSeconds": 600, "intervalSeconds": 1})
        elif self.path == "/api/pair/poll": self.say(200, {"token": "t", "deviceId": "d", "profiles": [{"id": "me", "name": "Me", "color": 1, "createdAt": 1}]})
        elif self.headers.get("Authorization") != "Bearer t": self.say(401, {})
        elif self.path == "/api/books/solve":
            solves.append(asked["url"])
            if solver: self.say(200, {"userAgent": "Solver/1", "cookies": [{"name": "cf_clearance", "value": "solved", "domain": "127.0.0.1", "path": "/", "expires": time.time() + 9999}]})
            else: self.say(503, {"error": "FlareSolverr isn't running on this server"})
        else: self.say(404, {})
    def do_GET(self):
        if self.path == "/api/profiles": return self.say(200, [{"id": "me", "name": "Me", "color": 1, "createdAt": 1}])
        if self.path != "/api/books/tunnel" or self.headers.get("Authorization") != "Bearer t": return self.say(404, {})
        self.send_response(101); self.send_header("Upgrade", "websocket"); self.send_header("Connection", "Upgrade")
        self.send_header("Sec-WebSocket-Accept", base64.b64encode(hashlib.sha1((self.headers["Sec-WebSocket-Key"] + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").encode()).digest()).decode()); self.end_headers(); self.wfile.flush(); self.close_connection = True
        turn = threading.Lock()
        def send(kind, data):
            n = len(data); head = bytes([0x80 | kind]) + (bytes([n]) if n < 126 else b"\x7e" + struct.pack(">H", n))
            with turn: self.connection.sendall(head + data)
        def frame():
            a, b = self.rfile.read(2); n = b & 127
            if n == 126: n = struct.unpack(">H", self.rfile.read(2))[0]
            elif n == 127: n = struct.unpack(">Q", self.rfile.read(8))[0]
            mask = self.rfile.read(4); data = self.rfile.read(n); return a & 15, bytes(c ^ mask[i % 4] for i, c in enumerate(data))
        to = None
        try:
            while True:
                kind, data = frame()
                if kind == 1:
                    w = json.loads(data); reached.append(f"{w['host']}:{w['port']}"); to = socket.create_connection(("127.0.0.1", 8099)); send(1, b"{}")
                    def back_again():
                        try:
                            while True:
                                got = to.recv(8000)
                                if not got: break
                                send(2, got)
                            send(8, struct.pack(">H", 1000))
                        except OSError: pass
                    threading.Thread(target=back_again, daemon=True).start()
                elif kind == 2: to.sendall(data)
                elif kind == 9: send(10, data)
                elif kind == 8: break
        except (OSError, ValueError): pass
        finally:
            if to: to.close()
threading.Thread(target=ThreadingHTTPServer(("127.0.0.1", 8098), Server).serve_forever, daemon=True).start()
adb("reverse", "tcp:8098", "tcp:8098", check=True)
def write(label, text): x, y = find(label); adb("shell", "input", "tap", str(x), str(y)); time.sleep(1); adb("shell", "input", "text", text); time.sleep(1)
tap("Settings"); row("Sync"); tap("Sync", "Your server's address"); write("Your server's address", "http://127.0.0.1:8098"); write("Code", "WXYZ-2345"); shot("signing-in"); tap("Sign in", name="signed-in"); find("Who's reading?", 15); back()
if not any("Library" in (n.get("text"), n.get("content-desc")) for n in nodes()): back()
row("Addons"); tap("Addons"); row("Manga extensions"); tap("Manga extensions", "Through your server")
def switch():
    n = next(n for n in nodes() if n.get("content-desc") == "Through your server"); l, t, r, b = map(int, re.findall(r"\d+", n.get("bounds"))); adb("shell", "input", "tap", str((l + r) // 2), str((t + b) // 2))
switch(); find("Your internet provider sees your server instead of the sites. Without it, nothing loads.", 15); shot("through-server"); tap("Check that it works", "Check again", "server-check"); back(); adb("reverse", "--remove", "tcp:8099", check=True)
def chapters():
    for _ in range(4):
        all = nodes()
        if any(n.get("text") == "Chapters" for n in all): return
        name = next((x for n in all for x in (n.get("text"), n.get("content-desc")) if x and x.startswith("testcomic")), None)
        if name: tap(name); continue
        back()
    shot("no-chapters"); sys.exit("::error::The way back to the chapters is lost")
tap("Back"); tap("Back"); tap("Home"); chapters()
def look(): tap("More"); tap("Look for new chapters", name="looking"); time.sleep(3)
# The server passes the check, and nobody notices.
guard = "solver"; solver = True; look(); shot("solved")
if len(solves) != 1 or "/chapters" not in solves[0]: sys.exit(f"::error::The server wasn't asked to pass the check: {solves}")
row("Chapter 3"); tap("Chapter 3"); time.sleep(4); shot("chapter-through-server")
if any(n.get("text") in ("This page can't be shown", "This chapter can't be opened") for n in nodes()): sys.exit(f"::error::Nothing loads through the server: {[n.get('text') for n in nodes()]}")
if not reached or set(reached) != {"127.0.0.1:8099"}: sys.exit(f"::error::That went another way: {reached}")
back(); print("Loads through the server, which passes the site's check")
# The site doesn't want that pass, so its own page opens, by way of the server too, and closes once it lets the phone in.
before = len(reached); guard = "page"; tap("More"); x, y = find("Look for new chapters"); adb("shell", "input", "tap", str(x), str(y))
find("This closes by itself once the site lets you in", 20); time.sleep(1); shot("check")
for _ in range(20):
    if any(n.get("text") == "Chapters" for n in nodes()): break
    time.sleep(1)
else: shot("check-stays"); print("\n".join(l for l in adb("logcat", "-d").decode(errors="replace").splitlines() if re.search(r"chromium|cr_|WebView", l))[-6000:]); sys.exit(f"::error::The check doesn't close: {reached[before:]}")
time.sleep(3); shot("checked")
if pid() != start: died("after the check")
print("The site's own check opens and closes by itself"); guard = None; adb("reverse", "tcp:8099", "tcp:8099")

# Ten quiet minutes to listen to, then every button of the player: first while it's loaded, then after starting the app again.
with wave.open("dune.wav", "wb") as f: f.setnchannels(1); f.setsampwidth(2); f.setframerate(8000); f.writeframes(bytes(8000 * 2 * 600))
back(); back(); give("dune.wav", "audio/x-wav"); find("Listen", 20); tap("Listen"); time.sleep(4)
if any("allow" in (n.get("resource-id") or "") for n in nodes()): adb("shell", "input", "keyevent", "BACK"); time.sleep(2)
def buttons(when):
    for name, inside in (("1×", "Reading speed"), ("Sleep timer", "Off"), ("Chapters", None), ("More for this audiobook", "About this book")): tap(name, inside, f"player-{when}-" + re.sub(r"\W+", "-", name.lower()), front=True); back(); find("Forward 30 seconds")
# What a car would show beside play: the older kind of session has to carry the app's own buttons.
session = adb("shell", "dumpsys", "media_session").decode(errors="replace").split(APP, 1)[-1]
missing = [b for b in ("Back 30 seconds", "Forward 30 seconds") if b not in session]
if missing: print(session[:3000]); sys.exit(f"::error::A car wouldn't show {missing}")
print("The car's buttons are there")
buttons("playing"); tap("Pause"); adb("shell", "input", "keyevent", "HOME"); time.sleep(1); adb("shell", "am", "force-stop", APP); start = ""
adb("shell", "am", "start", "-W", "-n", f"{APP}/.MainActivity"); time.sleep(5); start = pid()
shot("started-again")
# The book in the bar, by its last line: its title is whatever was found for the file's name.
bar = next((n.get("text") for n in nodes() if re.search(r"\bleft$", n.get("text") or "")), None)
if not bar: sys.exit("::error::The last audiobook isn't in the bar")
tap(bar, "Forward 30 seconds", "player-again"); buttons("not-playing")
def left(): return next(n.get("text") for n in nodes() if (n.get("text") or "").endswith("left in book"))
before = left()
for _ in range(4): tap("Forward 30 seconds")
if left() == before: sys.exit(f"::error::Skipping before playing does nothing: {before}")
tap("More for this audiobook", "About this book"); tap("About this book", "Listen", front=True); print("Every button of the player works")

# Thousands of taps and swipes in no order at all. The app may not stop or hang.
for seed in ("11", "23"):
    out = adb("shell", "monkey", "-p", APP, "-s", seed, "--throttle", "45", "--pct-syskeys", "0", "--pct-appswitch", "3", "1500").decode(errors="replace")
    if "CRASH" in out or "NOT RESPONDING" in out: start = "-"; died("during random taps: " + out[-3000:])
print("Survived random taps")
# They may have opened something of Android's as well.
def clear(): adb("shell", "cmd", "statusbar", "collapse"); adb("shell", "am", "force-stop", "com.android.settings"); adb("shell", "input", "keyevent", "HOME"); time.sleep(1)
clear(); adb("shell", "am", "force-stop", APP); adb("shell", "am", "start", "-n", f"{APP}/.MainActivity"); time.sleep(4)

# After a crash, the next start says what happened.
adb("shell", "am", "crash", APP); time.sleep(3); start = ""; clear()
adb("shell", "am", "start", "-n", f"{APP}/.MainActivity"); time.sleep(4)
find("MB Books closed unexpectedly"); shot("crash"); print("The crash page works")
