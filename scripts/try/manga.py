# A manga of twelve plain pages.
import struct, zlib
def png(w, h, c):
    part = lambda k, d: struct.pack(">I", len(d)) + k + d + struct.pack(">I", zlib.crc32(k + d))
    return b"\x89PNG\r\n\x1a\n" + part(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0)) + part(b"IDAT", zlib.compress((b"\0" + bytes(c) * w) * h)) + part(b"IEND", b"")
with zipfile.ZipFile("testcomic.cbz", "w") as z:
    for i in range(12): z.writestr(f"{i + 1}.png", png(1400, 2000, (40 + i * 15, 90, 200 - i * 12)))
give("testcomic.cbz", "application/vnd.comicbook+zip"); find("Read volume 1", 25); shot("manga"); tap("Read volume 1"); time.sleep(2)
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
asked_with_page = 0 # Lists of chapters given to whoever passed the check on the page.
let_in = False # Whether the check on the page goes well.
guard = None # Who the site lets in: anybody, whoever passed its check on the page, or only the solver's browser.
class Site(BaseHTTPRequestHandler):
    def log_message(self, *a): pass
    def do_GET(self):
        if self.path == "/let-in": self.send_response(200 if let_in else 425); self.send_header("Content-Length", "0"); self.end_headers(); return
        global asked_with_page
        cookie = self.headers.get("Cookie", ""); agent = self.headers.get("User-Agent", "")
        if guard == "page" and "cf_clearance=page" not in cookie or guard == "solver" and ("cf_clearance=solved" not in cookie or agent != "Solver/1"):
            body = b"<h1>Just a moment</h1><script>setInterval(function () { fetch('/let-in').then(function (r) { if (r.ok) { document.cookie = 'cf_clearance=page; path=/'; location.reload() } }) }, 1000)</script>"
            self.send_response(403); self.send_header("cf-mitigated", "challenge"); self.send_header("Content-Type", "text/html"); self.send_header("Content-Length", str(len(body))); self.end_headers(); self.wfile.write(body); return
        if guard == "page" and self.path.endswith("/chapters") and "Referer" in self.headers and "Upgrade-Insecure-Requests" not in self.headers: asked_with_page += 1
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
