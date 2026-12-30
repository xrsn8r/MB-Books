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
