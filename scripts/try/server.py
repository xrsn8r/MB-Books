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
        elif self.path.startswith("/api/books/sync"): self.say(200, {"seq": 0, "changes": [], "more": False})
        elif self.path == "/api/books/solve":
            solves.append(asked["url"])
            if solver: self.say(200, {"userAgent": "Solver/1", "cookies": [{"name": "cf_clearance", "value": "solved", "domain": "127.0.0.1", "path": "/", "expires": time.time() + 9999}]})
            else: self.say(503, {"error": "FlareSolverr isn't running on this server"})
        else: self.say(404, {})
    def do_GET(self):
        if self.path == "/api/profiles": return self.say(200, [{"id": "me", "name": "Me", "color": 1, "createdAt": 1}])
        if self.path == "/api/health": return self.say(200, {"ok": True, "version": "1.22.0"})
        if self.path.startswith("/api/books/sync"): return self.say(200, {"seq": 0, "changes": [], "more": False})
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
def write(label, text):
    """Types into a field, and puts the keyboard away: it covers the rest of a small screen."""
    x, y = find(label); adb("shell", "input", "tap", str(x), str(y)); time.sleep(1); adb("shell", "input", "text", text); time.sleep(1)
    if b"mInputShown=true" in adb("shell", "dumpsys", "input_method"): back()
tap("Settings"); row("Sync"); tap("Sync", "Your server's address"); write("Your server's address", "http://127.0.0.1:8098"); write("Code", "WXYZ-2345"); shot("signing-in"); tap("Sign in", name="signed-in"); find("Me on 127.0.0.1:8098", 15); back()
if not any("Library" in (n.get("text"), n.get("content-desc")) for n in nodes()): back()
row("Addons"); tap("Addons"); row("Manga extensions"); tap("Manga extensions", "Through your server")
def switch():
    n = next(n for n in nodes() if n.get("content-desc") == "Through your server"); l, t, r, b = map(int, re.findall(r"\d+", n.get("bounds"))); adb("shell", "input", "tap", str((l + r) // 2), str((t + b) // 2))
switch(); find("Your internet provider sees your server instead of the sites. Without it, nothing loads.", 15); shot("through-server"); tap("Check that it works", name="server-check")
# The made-up site can't do secure connections, so that part has to be found broken, and the server itself working.
find("Something's wrong", 40); time.sleep(1); shot("server-check"); find("Works"); find("Doesn't work"); find("Not there") if any(n.get("text") == "Human checks" for n in nodes()) else None
adb("shell", "input", "swipe", "160", "560", "160", "200", "400"); time.sleep(1); find("Check again"); shot("server-check-end"); back()
if not any(n.get("text") == "Manga extensions" for n in nodes()): back()
if "www.cloudflare.com:443" not in reached or len(solves) != 1: sys.exit(f"::error::Checking the server tried something else: {reached} {solves}")
reached.clear(); solves.clear(); adb("reverse", "--remove", "tcp:8099", check=True)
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
asked_with_page = 0; before = len(reached); guard = "page"; tap("More"); x, y = find("Look for new chapters"); adb("shell", "input", "tap", str(x), str(y))
try: find("This closes by itself once the site lets you in", 20)
except SystemExit: shot("no-check"); print("\n".join(l for l in adb("logcat", "-d").decode(errors="replace").splitlines() if re.search(r"chromium|cr_|WebView|materialbox", l))[-6000:]); raise
time.sleep(1); shot("check"); let_in = True
for _ in range(20):
    if any(n.get("text") == "Chapters" for n in nodes()): break
    time.sleep(1)
else: shot("check-stays"); print("\n".join(l for l in adb("logcat", "-d").decode(errors="replace").splitlines() if re.search(r"chromium|cr_|WebView", l))[-6000:]); sys.exit(f"::error::The check doesn't close: {reached[before:]}")
time.sleep(3); shot("checked")
if asked_with_page == 0: sys.exit("::error::Nobody asked the site again after its check")
if pid() != start: died("after the check")
print("The site's own check opens and closes by itself"); guard = None; adb("reverse", "tcp:8099", "tcp:8099")
