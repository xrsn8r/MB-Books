# Thousands of taps and swipes in no order at all. The app may not stop or hang.
for seed in ("11", "23"):
    out = adb("shell", "monkey", "-p", APP, "-s", seed, "--throttle", "45", "--pct-syskeys", "0", "--pct-appswitch", "3", "1500").decode(errors="replace")
    if "CRASH" in out or "NOT RESPONDING" in out: start = "-"; died("during random taps: " + out[-3000:])
print("Survived random taps")
# They may have opened something of Android's as well.
def clear(): adb("shell", "cmd", "statusbar", "collapse"); adb("shell", "am", "force-stop", "com.android.settings"); adb("shell", "input", "keyevent", "HOME"); time.sleep(1)
clear(); adb("shell", "am", "force-stop", APP); adb("shell", "am", "start", "-n", f"{APP}/.MainActivity"); time.sleep(4)
# The taps can leave Android's own panels open over the app.
adb("shell", "cmd", "statusbar", "collapse")
