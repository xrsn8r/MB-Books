# The Liquid glass style, with its own bar, page tops and player.
tap("Settings"); row("Liquid glass"); tap("Liquid glass", name="glass-style"); time.sleep(1)
if any(n.get("text") == "Pure black" for n in nodes()): sys.exit("::error::The style didn't change")
# The bar folded together on the way down. Its names are in Settings too, as pages to open the app on, so it takes those in front.
def tabs():
    if any(n.get("content-desc") == "Show tabs" for n in nodes()): tap("Show tabs")
tabs()
for name, inside in (("Manga", "Light novels"), ("Library", "Books"), ("Home", None)): tap(name, inside, f"glass-{name.lower()}", front=True)
tap("Search", "Browse", "glass-search"); tap("Home")
with wave.open("harbour.wav", "wb") as f: f.setnchannels(1); f.setsampwidth(2); f.setframerate(8000); f.writeframes(bytes(8000 * 2 * 600))
give("harbour.wav", "audio/x-wav"); find("Listen", 20); shot("glass-book"); tap("Listen", name="glass-player"); time.sleep(4)
if any("allow" in (n.get("resource-id") or "") for n in nodes()): adb("shell", "input", "keyevent", "BACK"); time.sleep(2)
find("Next chapter"); shot("glass-player")
for name, inside in (("1×", "Reading speed"), ("Sleep timer", "Off"), ("Chapters", None), ("More for this audiobook", "About this book")): tap(name, inside, "glass-" + re.sub(r"\W+", "-", name.lower()), front=True); back(); find("Forward 30 seconds")
tap("Pause", front=True); find("Play", front=True); shot("glass-paused"); tap("Close"); time.sleep(1); shot("glass-mini"); print("The Liquid glass style works")
