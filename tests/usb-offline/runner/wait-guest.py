"""Wait for the specific freshly launched emulator without blocking on adb."""
import subprocess
import sys
import time

adb, serial, expected_name, boot_log = sys.argv[1:]
deadline = time.monotonic() + 120


def adb_output(*args):
    try:
        return subprocess.check_output([adb, "-s", serial, *args],
                                       stderr=subprocess.DEVNULL, timeout=3).decode().strip()
    except (subprocess.CalledProcessError, subprocess.TimeoutExpired):
        return ""


while time.monotonic() < deadline:
    name = adb_output("emu", "avd", "name").splitlines()
    if name and name[0] != expected_name:
        raise SystemExit(f"Unexpected emulator on {serial}: {name[0]}")
    if name and adb_output("shell", "getprop", "sys.boot_completed") == "1":
        break
    time.sleep(2)
else:
    raise SystemExit(f"Android did not boot on {serial}. See {boot_log} and boot.err.")
