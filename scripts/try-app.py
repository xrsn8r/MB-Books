#!/usr/bin/env python3
"""Installs the minified app on a running emulator, opens its pages and sheets, and stops with the log if it dies."""
import os, re, subprocess, sys, time, xml.etree.ElementTree as E

APP = "app.materialbox.books"
os.makedirs("shots", exist_ok=True)

def adb(*a, check=False):
    r = subprocess.run(["adb", *a], capture_output=True, timeout=120)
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

def find(label, tries=8):
    for _ in range(tries):
        if start and pid() != start: died(f"looking for {label}")
        for n in nodes():
            if label in (n.get("text"), n.get("content-desc")):
                l, t, r, b = map(int, re.findall(r"\d+", n.get("bounds")))
                return (l + r) // 2, (t + b) // 2
        time.sleep(1)
    print([n.get("text") or n.get("content-desc") for n in nodes()]); sys.exit(f"::error::{label} isn't on the screen")

def shot(name):
    with open(f"shots/{name}.png", "wb") as f: f.write(adb("exec-out", "screencap", "-p"))

def tap(label, then=None, name=None):
    x, y = find(label); adb("shell", "input", "tap", str(x), str(y)); time.sleep(2)
    if pid() != start: died(f"after a tap on {label}")
    if then: find(then)
    shot(name or re.sub(r"\W+", "-", label.lower())); print("opened", label, flush=True)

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
for row, inside in (("Speed for new audiobooks", "1.5×"), ("Pages", "Line spacing"), ("TorBox", None), ("Google Books key", "Paste your key")):
    tap(row, inside); back()
    if not any(n.get("text") == "Where copies of books come from" for n in nodes()): back()
    find("Where copies of books come from")
tap("Addons", "Book details come from"); back()
tap("Library"); tap("Search", "Browse")
print("Every page opened")

# After a crash, the next start says what happened.
adb("shell", "am", "crash", APP); time.sleep(3); start = ""
adb("shell", "am", "start", "-n", f"{APP}/.MainActivity"); time.sleep(4)
find("MB Books closed unexpectedly"); shot("crash"); print("The crash page works")
