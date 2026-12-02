#!/usr/bin/env python3
"""Drive the test phone over wireless ADB for hardware checks: install, screenshots, taps, rotation, navigation mode.

ADB runs inside the `esphome-android-build` image (built by ./docker/build.sh) in a long-lived container, so the
phone is connected once per session. Every wireless `adb connect` shows a "Wireless debugging connected" heads-up
notification over the top of the screen, and a tap on it opens Developer options; `connect` therefore waits for it to
disappear, and every UI step first checks that the app is in front.

The phone's address is private: it is given on the command line or in $PHONE_IP and remembered in the gitignored
.work/phone/state.json, never in committed files. Screenshots go to .work/phone/shots/.

Usage (from the repository root):
  tools/phone/phone.py connect [IP]     start the ADB container, find the wireless debugging port (nmap), connect, wait
  tools/phone/phone.py install          install the signed release APK (keeps app data) and open the app
  tools/phone/phone.py state            rotation, navigation mode, app in front
  tools/phone/phone.py run STEP...      UI steps, stopping as soon as the app is not in front:
        shot:NAME        screenshot to .work/phone/shots/NAME.png
        tap:TEXT         tap the element whose text or content description is TEXT (scrolls down to find it)
        long:TEXT        long-press it
        type:TEXT        type TEXT into the focused field (no secrets)
        back             system back
        up[:N] down[:N]  scroll the page content up (towards the end) or down, N times
        sleep:S          wait S seconds
        xy:X,Y           tap pixel coordinates (avoid; prefer tap:TEXT)
        swipe:X1,Y1,X2,Y2  a slow swipe, e.g. to scroll a horizontal row
        launch           bring the app to the front
  tools/phone/phone.py rotate 0|1|3     portrait, landscape top-left (system buttons right), landscape top-right
  tools/phone/phone.py nav buttons|gestures   switch system navigation via Settings › Display › Navigation bar
  tools/phone/phone.py restore          back to the rotation and navigation mode found at the first change, open the app
  tools/phone/phone.py stop             remove the ADB container

Rules: do not tap through the UI while the user is using the phone; never trigger device commands (toggles, power
buttons, sliders) without the user's authorization; prefer long-pressing read-only entities to open sheets; never
save forms (leave with Cancel/✕); always `restore` after changing rotation or navigation mode.
"""
import html
import json
import os
import re
import subprocess
import sys
import time

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))
STATE_DIR = os.path.join(ROOT, ".work", "phone")
STATE = os.path.join(STATE_DIR, "state.json")
SHOTS = os.path.join(STATE_DIR, "shots")
CONTAINER = "esphome-adb"
IMAGE = "esphome-android-build"
ADB = "/opt/android-sdk-linux/platform-tools/adb"
APP = "com.example.esphomecontroller"
NOTIFICATION_WAIT = 6  # seconds for the "Wireless debugging connected" notification to go away


def die(msg):
    print(msg, file=sys.stderr)
    sys.exit(1)


def load():
    try:
        with open(STATE) as f:
            return json.load(f)
    except FileNotFoundError:
        return {}


def save(state):
    os.makedirs(STATE_DIR, exist_ok=True)
    with open(STATE, "w") as f:
        json.dump(state, f, indent=2)


def run(cmd, binary=False, check=False):
    r = subprocess.run(cmd, capture_output=True, text=not binary)
    if check and r.returncode != 0:
        die(f"failed: {' '.join(cmd)}\n{r.stderr}")
    return r.stdout


def container_running():
    return run(["docker", "ps", "-q", "-f", f"name=^{CONTAINER}$"]).strip() != ""


def serial():
    s = load()
    if "ip" not in s or "port" not in s:
        die("not connected: run tools/phone/phone.py connect [IP] first")
    return f"{s['ip']}:{s['port']}"


def adb(*args, binary=False):
    if not container_running():
        die("ADB container is not running: run tools/phone/phone.py connect")
    return run(["docker", "exec", CONTAINER, ADB, "-s", serial(), *args], binary=binary)


def shell(*args):
    return adb("shell", *args)


# ---------- connection ----------

def find_port(ip):
    out = run(["nmap", "-p", "30000-50000", "--open", ip])
    ports = re.findall(r"^(\d+)/tcp\s+open", out, re.M)
    if not ports:
        die(f"no open port 30000-50000 on the phone; is Wireless debugging on?\n{out}")
    return ports[0]


def cmd_connect(args):
    s = load()
    ip = (args[0] if args else None) or os.environ.get("PHONE_IP") or s.get("ip")
    if not ip:
        die("give the phone's IP: tools/phone/phone.py connect <ip> (or set PHONE_IP)")
    if not container_running():
        run(["docker", "rm", "-f", CONTAINER])
        run(["docker", "run", "-d", "--name", CONTAINER, "--network", "host", "-v", "/tmp/esphome-adb:/root/.android",
             "--entrypoint", "sleep", IMAGE, "infinity"], check=True)
    port = s.get("port") if s.get("ip") == ip else None
    for attempt in range(2):
        if not port:
            port = find_port(ip)
        out = run(["docker", "exec", CONTAINER, ADB, "connect", f"{ip}:{port}"])
        if "connected" in out and "failed" not in out and "cannot" not in out:
            break
        port = None  # the wireless debugging port changes; scan again
    else:
        die(f"adb connect failed: {out}")
    s.update(ip=ip, port=port)
    save(s)
    print(f"connected; waiting {NOTIFICATION_WAIT}s for the connection notification to disappear")
    time.sleep(NOTIFICATION_WAIT)
    cmd_state([])
    if not app_in_front():
        die("the app is not in front; the user may be using the phone. Ask before continuing.")


def cmd_stop(_):
    run(["docker", "rm", "-f", CONTAINER])
    print("ADB container removed")


# ---------- state ----------

def focus():
    for line in shell("dumpsys", "window").splitlines():
        if "mCurrentFocus" in line:
            return line.strip()
    return ""


def app_in_front():
    f = focus()
    if APP in f:
        return True
    # The app's own menus and dialogs are focused windows without a package name ("Pop-Up Window"); they count only
    # while the app's activity is the resumed one underneath (not during a call or in another app).
    if "Pop-Up Window" in f or "PopupWindow" in f:
        resumed = [l for l in shell("dumpsys", "activity", "activities").splitlines() if "ResumedActivity" in l]
        return any(APP in l for l in resumed)
    return False


def phone_busy():
    """The user is in a call (or another app): never bring the app to the front over it."""
    f = focus().lower()
    return "incall" in f or "call" in f.split("/")[0] or "dialer" in f


def screen():
    m = re.search(r"cur=(\d+)x(\d+)", shell("dumpsys", "window", "displays"))
    return int(m[1]), int(m[2])


def nav_mode():
    m = re.search(r"type=navigationBars frame=\[(\d+),(\d+)\]\[(\d+),(\d+)\]", shell("dumpsys", "window"))
    if not m:
        return "none"
    l, t, r, b = map(int, m.groups())
    return "gestures" if min(r - l, b - t) < 80 else "buttons"


def rotation():
    return shell("settings", "get", "system", "user_rotation").strip()


def cmd_state(_):
    w, h = screen()
    print(f"screen {w}x{h}, rotation {rotation()}, auto-rotate {shell('settings', 'get', 'system', 'accelerometer_rotation').strip()}, "
          f"navigation {nav_mode()}, app in front: {app_in_front()}")


def remember_original():
    s = load()
    if "original" not in s:
        s["original"] = {"rotation": rotation(), "auto": shell("settings", "get", "system", "accelerometer_rotation").strip(), "nav": nav_mode()}
        save(s)


# ---------- UI ----------

def find(text):
    shell("uiautomator", "dump", "/sdcard/ui.xml")
    xml = shell("cat", "/sdcard/ui.xml")
    for node in re.findall(r"<node [^>]*>", xml):
        values = [html.unescape(v) for v in re.findall(r'(?:text|content-desc)="([^"]*)"', node)]  # "&" is "&amp;" in the dump
        if text in values:
            b = list(map(int, re.findall(r"\d+", re.search(r'bounds="([^"]+)"', node)[1])))
            return b
    return None


def swipe(direction, times=1):
    w, h = screen()
    x = w // 2
    a, b = int(h * 0.75), int(h * 0.3)
    for _ in range(times):
        if direction == "up":
            shell("input", "swipe", str(x), str(a), str(x), str(b), "200")
        else:
            shell("input", "swipe", str(x), str(b), str(x), str(a), "200")
    time.sleep(1)


def drag(dy):
    """Scroll content by about dy pixels (positive: content moves up) with a slow drag, so the list does not fling.
    Never drags less than 15 % of the screen: a slow drag that barely moves is a long-press on whatever is under it."""
    w, h = screen()
    dy = max(-int(h * 0.6), min(int(h * 0.6), dy))
    if abs(dy) < h * 0.15:
        dy = int(h * 0.15) if dy >= 0 else -int(h * 0.15)
    y0 = h // 2 + dy // 2
    shell("input", "swipe", str(w // 2), str(y0), str(w // 2), str(y0 - dy), "900")
    time.sleep(1)


def locate(text, scrolls=8):
    """Bounds of TEXT in the middle of the screen. Never tap near the top or bottom edge, where headers, floating
    search bars, the gesture handle or notifications may cover it: scroll towards the end until TEXT appears, then
    drag it slowly to the middle."""
    w, h = screen()
    last = None
    for _ in range(scrolls + 1):
        b = find(text)
        cy = (b[1] + b[3]) // 2 if b else 0
        if b and h * 0.12 < cy < h * 0.8:
            return b  # judged by its centre (where the tap goes): tall elements may extend past the safe band
        if b and b == last and b[1] >= 0 and b[3] <= h:
            return b  # did not move when dragged: fixed in place (navigation rail, header), so tap it where it is
        last = b
        if b:
            drag(cy - h // 2)
        else:
            drag(int(h * 0.45))
    die(f"not found on screen: {text}")


def center(b):
    return (b[0] + b[2]) // 2, (b[1] + b[3]) // 2


def cmd_run(steps):
    os.makedirs(SHOTS, exist_ok=True)
    for step in steps:
        kind, _, value = step.partition(":")
        if kind == "launch":
            if phone_busy():
                die(f"not launching: the phone is in a call ({focus()})")
            shell("am", "start", "-n", f"{APP}/.MainActivity")
            time.sleep(2)
        elif not app_in_front():
            die(f"stopped before '{step}': the app is not in front ({focus()}); the user may be using the phone")
        if kind == "shot":
            path = os.path.join(SHOTS, f"{value}.png")
            with open(path, "wb") as f:
                f.write(adb("exec-out", "screencap", "-p", binary=True))
            print(f"shot {path}")
        elif kind == "tap":
            x, y = center(locate(value))
            shell("input", "tap", str(x), str(y))
            time.sleep(1.5)
        elif kind == "long":
            x, y = center(locate(value))
            shell("input", "swipe", str(x), str(y), str(x), str(y), "900")
            time.sleep(1.5)
        elif kind == "type":
            # Types into the focused field. `input text` needs spaces as %s; never use it for secrets (it shows up in shell history).
            shell("input", "text", value.replace(" ", "%s"))
            time.sleep(0.8)
        elif kind == "back":
            shell("input", "keyevent", "BACK")
            time.sleep(1.2)
        elif kind in ("up", "down"):
            swipe(kind, int(value or 1))
        elif kind == "sleep":
            time.sleep(float(value))
        elif kind == "swipe":
            x1, y1, x2, y2 = value.split(",")
            shell("input", "swipe", x1, y1, x2, y2, "400")
            time.sleep(1)
        elif kind == "xy":
            x, y = value.split(",")
            shell("input", "tap", x, y)
            time.sleep(1.2)
        elif kind != "launch":
            die(f"unknown step: {step}")
        if kind != "shot":
            print(f"ok {step}")


def cmd_install(_):
    apk = os.path.join(ROOT, "app", "build", "outputs", "apk", "release", "app-release.apk")
    if not os.path.exists(apk):
        die("no release APK: run ./docker/release.sh first")
    # Only reopen the app afterwards if it was in front: the user may be in a call or another app.
    was_in_front = app_in_front()
    run(["docker", "cp", apk, f"{CONTAINER}:/tmp/app-release.apk"], check=True)
    for attempt in range(3):
        out = adb("install", "-r", "--no-streaming", "/tmp/app-release.apk")
        if "Success" in out:
            break
        print(f"install attempt {attempt + 1} failed: {out.strip()}")
        time.sleep(3)
    else:
        die("install failed")
    updated = re.search(r"lastUpdateTime=(.*)", shell("dumpsys", "package", APP))
    print(f"installed, lastUpdateTime={updated[1].strip() if updated else '?'}")
    if was_in_front:
        cmd_run(["launch"])
    else:
        die(f"installed but not opened: the app was not in front ({focus()}); the user may be using the phone")


def cmd_rotate(args):
    if not args or args[0] not in ("0", "1", "2", "3"):
        die("rotate 0|1|3 (0 portrait, 1 landscape top-left, 3 landscape top-right)")
    remember_original()
    shell("settings", "put", "system", "accelerometer_rotation", "0")
    shell("settings", "put", "system", "user_rotation", args[0])
    time.sleep(2.5)
    cmd_state([])


def cmd_nav(args):
    """Switch Samsung system navigation through Settings (ADB settings/overlay commands do not switch it)."""
    want = {"buttons": "Buttons", "gestures": "Swipe gestures"}.get(args[0] if args else "")
    if not want:
        die("nav buttons|gestures")
    remember_original()
    if nav_mode() == args[0]:
        print(f"already {args[0]}")
        return
    # Open Display settings directly (a standard intent), so nothing on the Settings home page (like its floating
    # search bar) is tapped; -S starts Settings fresh instead of on the last page it showed.
    shell("am", "start", "-S", "-a", "android.settings.DISPLAY_SETTINGS")
    time.sleep(3)
    if "com.android.settings" not in focus():
        die(f"Display settings did not open: {focus()}")
    for label in ("Navigation bar", want):
        x, y = center(locate(label, scrolls=8))
        shell("input", "tap", str(x), str(y))
        time.sleep(2)
    print(f"navigation now {nav_mode()}")
    cmd_run(["launch"])


def cmd_restore(_):
    s = load()
    o = s.get("original")
    if not o:
        print("nothing to restore")
    else:
        shell("settings", "put", "system", "user_rotation", o["rotation"])
        shell("settings", "put", "system", "accelerometer_rotation", o["auto"])
        time.sleep(2)
        if o["nav"] in ("buttons", "gestures") and nav_mode() != o["nav"]:
            cmd_nav([o["nav"]])
        s.pop("original")
        save(s)
    cmd_run(["launch"])
    cmd_state([])


COMMANDS = {"connect": cmd_connect, "stop": cmd_stop, "state": cmd_state, "run": cmd_run, "install": cmd_install,
            "rotate": cmd_rotate, "nav": cmd_nav, "restore": cmd_restore}

if __name__ == "__main__":
    if len(sys.argv) < 2 or sys.argv[1] not in COMMANDS:
        print(__doc__)
        sys.exit(1)
    COMMANDS[sys.argv[1]](sys.argv[2:])
