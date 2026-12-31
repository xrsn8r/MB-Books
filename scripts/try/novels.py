# A plugin made for LNReader, in the minified app: does its engine start, with the libraries it expects?
import json, threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
plugin = """const cheerio = require("cheerio"), dayjs = require("dayjs"), { Parser } = require("htmlparser2"), { fetchApi } = require("@libs/fetch"), { storage } = require("@libs/storage");
class Tide { constructor() { this.id = "tide"; this.name = "Tidewater"; this.site = "https://a.example/"; this.version = "1.0.0"; this.pluginSettings = { loud: { value: false, label: "Works " + cheerio.load("<b>with cheerio</b>")("b").text() + " " + dayjs(0).year(), type: "Switch" } } }
  async searchNovels() { return [] } async parseNovel(path) { return { path, name: "", chapters: [] } } async parseChapter() { return "" } }
exports.default = new Tide();"""
class Lists(BaseHTTPRequestHandler):
    def log_message(self, *a): pass
    def do_GET(self):
        body = json.dumps([{"id": "tide", "name": "Tidewater", "site": "https://a.example/", "lang": "English", "version": "1.0.0", "url": "http://127.0.0.1:8097/tide.js", "iconUrl": ""}]).encode() if self.path == "/plugins.min.json" else plugin.encode()
        self.send_response(200); self.send_header("Content-Length", str(len(body))); self.end_headers(); self.wfile.write(body)
threading.Thread(target=ThreadingHTTPServer(("127.0.0.1", 8097), Lists).serve_forever, daemon=True).start()
adb("reverse", "tcp:8097", "tcp:8097", check=True)
tap("Settings"); row("Addons"); tap("Addons", "Light novel plugins"); tap("Light novel plugins"); x, y = find("Paste the link of a plugin list", 15)
adb("shell", "input", "tap", str(x), str(y)); time.sleep(1); adb("shell", "input", "text", "http://127.0.0.1:8097/plugins.min.json"); time.sleep(1)
tap("Add", "Tidewater", "plugins-list"); tap("Add", "Added", "plugin-added"); back()
if b"mInputShown=true" in adb("shell", "dumpsys", "input_method"): back()
row("Tidewater"); tap("Settings of Tidewater", "Works with cheerio 1970", "plugin-settings"); back(); back(); back()
if pid() != start: died("adding a plugin")
print("Started a plugin for light novels")
