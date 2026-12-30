# After a crash, the next start says what happened.
adb("shell", "am", "crash", APP); time.sleep(3); start = ""; clear()
adb("shell", "am", "start", "-n", f"{APP}/.MainActivity"); time.sleep(4)
find("MB Books closed unexpectedly"); shot("crash"); print("The crash page works")
