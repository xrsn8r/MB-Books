# Ten quiet minutes to listen to, then every button of the player: first while it's loaded, then after starting the app again.
with wave.open("dune.wav", "wb") as f: f.setnchannels(1); f.setsampwidth(2); f.setframerate(8000); f.writeframes(bytes(8000 * 2 * 600))
give("dune.wav", "audio/x-wav"); find("Listen", 20); tap("Listen"); time.sleep(4)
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
