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
give("tide.epub", "application/epub+zip"); shot("adding")
try: find("Read", 20)
except SystemExit: print("\n".join(l for l in adb("logcat", "-d").decode(errors="replace").splitlines() if re.search(r"UriGrants|Permission|MediaProvider|materialbox|FATAL", l))[-9000:]); shot("not-added"); raise
shot("book"); tap("Read"); time.sleep(3)
for i in range(25): adb("shell", "input", "tap", str(w - 40), str(h // 2)); time.sleep(0.3)
if pid() != start: died("turning pages")
shot("reading")
turning = subprocess.Popen(["adb", "shell", "input", "swipe", str(int(w * 0.92)), str(int(h * 0.8)), str(int(w * 0.3)), str(int(h * 0.75)), "4000"])
time.sleep(2.2); shot("flipping"); turning.wait(); time.sleep(2)
if pid() != start: died("flipping a page")
print("Read a book")
