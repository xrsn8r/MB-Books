# Thousands of taps and swipes in no order at all. The app may not stop or hang.
for seed in ("11", "23"):
    out = adb("shell", "monkey", "-p", APP, "-s", seed, "--throttle", "45", "--pct-syskeys", "0", "--pct-appswitch", "3", "1500").decode(errors="replace")
    if "CRASH" in out or "NOT RESPONDING" in out: start = "-"; died("during random taps: " + out[-3000:])
print("Survived random taps")
# They may have opened something of Android's as well.
def clear():
    # Now and then the quick settings stay open when they're asked to close.
    for _ in range(6):
        adb("shell", "cmd", "statusbar", "collapse"); time.sleep(1)
        if not any(n.get("content-desc") == "Power menu" for n in nodes()): break
        adb("shell", "input", "keyevent", "BACK"); time.sleep(1)
    adb("shell", "am", "force-stop", "com.android.settings"); adb("shell", "input", "keyevent", "HOME"); time.sleep(1)
clear(); adb("shell", "am", "force-stop", APP); adb("shell", "am", "start", "-n", f"{APP}/.MainActivity"); time.sleep(4)
