#!/usr/bin/env python3
"""Installs the minified app on a running emulator, opens its pages and sheets, and stops with the log if it dies.

Use: try-app.py APP EXTENSION PART…, where each part is a file in scripts/try, run in that order with everything defined here."""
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

def give(name, kind):
    """Opens a file with the app, as the phone's own Files app does."""
    adb("push", name, f"/sdcard/Download/{name}", check=True)
    adb("shell", "content", "call", "--uri", "content://media", "--method", "scan_volume", "--arg", "external_primary"); time.sleep(3)
    row_id = re.search(r"_id=(\d+)", adb("shell", "content", "query", "--uri", "content://media/external/file", "--projection", "_id:_display_name", "--where", f"\"_display_name='{name}'\"").decode())
    if not row_id: sys.exit(f"::error::Android's media library doesn't list {name}")
    print(adb("shell", "am", "start", "-n", f"{APP}/.MainActivity", "-a", "android.intent.action.VIEW", "-t", kind, "-d", f"content://media/external/file/{row_id[1]}", "--grant-read-uri-permission").decode()); time.sleep(4)
start = ""
adb("install", "-r", sys.argv[1], check=True); adb("logcat", "-c")
adb("shell", "am", "start", "-W", "-n", f"{APP}/.MainActivity", check=True); time.sleep(6)
start = pid()
if not start: died("while starting")
find("What are you reading?"); shot("home")
w, h = map(int, re.findall(r"(\d+)x(\d+)", adb("shell", "wm", "size").decode())[-1])
for part in sys.argv[3:]:
    print(f"== {part}", flush=True); file = os.path.join(os.path.dirname(os.path.abspath(__file__)), "try", part + ".py")
    exec(compile(open(file).read(), file, "exec"), globals())
