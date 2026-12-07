#!/usr/bin/env python3
"""Exercise an already-installed sade app on a disposable Android emulator.

No installation, data clearing, clock changes, or real-device access is performed.
Requires a clean app data directory initially; leaves one event for screenshots.
Usage: python3 scripts/smoke_android.py --serial emulator-5554
"""

from __future__ import annotations

import argparse
from datetime import date, timedelta
from pathlib import Path
import re
import subprocess
import sys
import time
import unicodedata
import xml.etree.ElementTree as ET


PACKAGE = "dev.sade.app"
ACTIVITY = f"{PACKAGE}/.MainActivity"
DEFAULT_ADB = "/private/tmp/sade-tools/android-sdk/platform-tools/adb"
TITLE = "Basket antrenmani"
ROOT = Path(__file__).resolve().parents[1]
DOCS = ROOT / "docs"
MONTHS = (
    "ocak", "şubat", "mart", "nisan", "mayıs", "haziran",
    "temmuz", "ağustos", "eylül", "ekim", "kasım", "aralık",
)


def normalized(value: str) -> str:
    value = unicodedata.normalize("NFKD", value.casefold().replace("ı", "i"))
    return " ".join("".join(c for c in value if not unicodedata.combining(c)).split())


class SmokeFailure(RuntimeError):
    pass


class Emulator:
    def __init__(self, adb: str, serial: str) -> None:
        if not re.fullmatch(r"emulator-[0-9]+", serial):
            raise SmokeFailure("--serial must identify an emulator, e.g. emulator-5554")
        self.adb = adb
        self.serial = serial
        self.last_xml = ""
        self.step = "connect"
        self.verified_emulator = False

    def run(self, *args: str, timeout: float = 15, binary: bool = False):
        completed = subprocess.run(
            [self.adb, "-s", self.serial, *args],
            capture_output=True, text=not binary, timeout=max(0.1, timeout), check=False,
        )
        if completed.returncode:
            error = completed.stderr if not binary else completed.stderr.decode(errors="replace")
            raise SmokeFailure(f"adb {args[0]} failed: {error.strip()[:240]}")
        return completed.stdout

    def connect(self) -> None:
        if self.run("get-state").strip() != "device":
            raise SmokeFailure("Emulator is not ready.")
        if self.run("shell", "getprop", "ro.kernel.qemu").strip() != "1":
            raise SmokeFailure("Target is not an Android emulator; refusing to continue.")
        self.verified_emulator = True
        packages = self.run("shell", "pm", "list", "packages", PACKAGE)
        if f"package:{PACKAGE}" not in packages.splitlines():
            raise SmokeFailure("sade must already be installed on this emulator.")

    def snapshot(self, timeout: float = 15) -> ET.Element:
        began = time.monotonic()
        remote = "/sdcard/sade-smoke-window.xml"
        self.run("shell", "uiautomator", "dump", remote, timeout=timeout)
        raw = self.run("exec-out", "cat", remote, timeout=max(0.1, timeout - (time.monotonic() - began)))
        start = raw.find("<?xml")
        if start < 0:
            start = raw.find("<hierarchy")
        if start < 0:
            raise SmokeFailure("UIAutomator did not return an XML hierarchy.")
        self.last_xml = raw[start:].strip()
        return ET.fromstring(self.last_xml)

    def wait(self, description: str, predicate, timeout: float = 15):
        deadline = time.monotonic() + timeout
        latest_error = ""
        while time.monotonic() < deadline:
            try:
                tree = self.snapshot(timeout=max(0.1, deadline - time.monotonic()))
                result = predicate(tree)
                if result is not None and result is not False:
                    return result
            except (SmokeFailure, ET.ParseError, subprocess.TimeoutExpired) as error:
                latest_error = str(error)
            remaining = deadline - time.monotonic()
            if remaining > 0:
                time.sleep(min(0.25, remaining))
        suffix = f" ({latest_error[:180]})" if latest_error else ""
        raise SmokeFailure(f"Timed out waiting for {description}{suffix}")

    @staticmethod
    def match(tree: ET.Element, value: str, *, attribute: str = "text", exact: bool = True):
        query = normalized(value)
        for node in tree.iter("node"):
            current = normalized(node.get(attribute, ""))
            if (current == query if exact else query in current) and node.get("enabled", "true") == "true":
                return node
        return None

    def find(self, value: str, *, attribute: str = "text", exact: bool = True):
        return self.wait(value, lambda tree: self.match(tree, value, attribute=attribute, exact=exact))

    def tap(self, node: ET.Element) -> None:
        match = re.fullmatch(r"\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]", node.get("bounds", ""))
        if not match:
            raise SmokeFailure(f"Node has no usable bounds: {node.attrib}")
        left, top, right, bottom = map(int, match.groups())
        if right <= left or bottom <= top:
            raise SmokeFailure("Node is outside the visible viewport.")
        self.run("shell", "input", "tap", str((left + right) // 2), str((top + bottom) // 2))

    def click(self, value: str, *, desc: bool = False, exact: bool = True) -> None:
        self.tap(self.find(value, attribute="content-desc" if desc else "text", exact=exact))

    def input_field(self, label: str | None = None):
        def choose(tree):
            fields = [n for n in tree.iter("node") if n.get("class") == "android.widget.EditText"]
            if label:
                for field in fields:
                    if any(normalized(label) in normalized(n.get("text", "") + " " + n.get("content-desc", "")) for n in field.iter("node")):
                        return field
            return fields[0] if fields else None
        return self.wait(label or "text field", choose)

    def type_ascii(self, text: str) -> None:
        # adb shell joins its arguments on-device, so restrict input before invoking it.
        if not re.fullmatch(r"[A-Za-z0-9 .:-]+", text):
            raise SmokeFailure("Harness input must contain safe ASCII letters, digits, spaces or .:- only.")
        self.run("shell", "input", "text", text.replace(" ", "%s"))

    def hide_keyboard(self) -> None:
        state = self.run("shell", "dumpsys", "input_method")
        if re.search(r"(?:mInputShown|mIsInputViewShown|inputShown)=true", state):
            self.run("shell", "input", "keyevent", "KEYCODE_BACK")

    def back(self) -> None:
        self.run("shell", "input", "keyevent", "KEYCODE_BACK")

    def start(self, *, voice: bool = False, restart: bool = False) -> None:
        if restart:
            self.run("shell", "am", "force-stop", PACKAGE)
        args = ["shell", "am", "start", "-W", "-n", ACTIVITY]
        if voice:
            args += ["-a", "dev.sade.app.VOICE"]
        output = self.run(*args)
        if "Error:" in output or "Exception" in output:
            raise SmokeFailure(f"Activity launch failed: {output.strip()[:240]}")

    @staticmethod
    def event_node(tree: ET.Element):
        for node in tree.iter("node"):
            text = normalized(node.get("text", ""))
            if normalized(TITLE) in text and not any(word in text for word in ("eklendi", "guncellendi", "takvime ekle")) and node.get("class") != "android.widget.EditText":
                return node
        return None

    def event_visible(self):
        return self.wait("saved event", self.event_node)

    def assert_no_editor(self) -> None:
        self.wait("editor to close", lambda tree: True if not any(n.get("class") == "android.widget.EditText" for n in tree.iter("node")) else None)

    def screenshot(self, filename: str) -> Path:
        DOCS.mkdir(parents=True, exist_ok=True)
        time.sleep(0.3)
        content = self.run("exec-out", "screencap", "-p", binary=True)
        if not content.startswith(b"\x89PNG\r\n\x1a\n"):
            raise SmokeFailure("Emulator screenshot was not a PNG.")
        path = DOCS / filename
        path.write_bytes(content)
        return path

    def theme_switch(self, expected: bool | None = None):
        def choose(tree):
            nodes = [n for n in tree.iter("node") if n.get("class") == "android.widget.Switch"]
            if not nodes:
                nodes = [n for n in tree.iter("node") if n.get("checkable") == "true"]
            for node in nodes:
                if expected is None or node.get("checked") == str(expected).lower():
                    return node
            return None
        return self.wait("theme switch" if expected is None else f"theme switch={expected}", choose)

    def pass_step(self, message: str) -> None:
        print(f"PASS {message}", flush=True)

    def exercise(self) -> None:
        self.connect()
        self.step = "initial empty state"
        self.start(restart=True)
        self.find("sade.")
        self.click("Yaklaşan")
        self.find("0 etkinlik")
        self.find("Güzel şeylere yer var.")
        self.click("Takvim")
        # Ensure the baseline capture is light without clearing any app data.
        self.click("Ayarlar", desc=True)
        switch = self.theme_switch()
        if switch.get("checked") == "true":
            self.tap(switch)
            self.theme_switch(False)
        self.back()
        self.find("sade.")
        self.screenshot("phone-light.png")
        self.pass_step("initial empty state")

        self.step = "manual create"
        self.click("Elle etkinlik ekle", desc=True)
        self.tap(self.input_field("Ne yapacaksın?"))
        self.type_ascii(TITLE)
        self.hide_keyboard()
        self.click("Takvime ekle")
        self.assert_no_editor()
        self.event_visible()
        self.pass_step("manual event saved")

        self.step = "persistence after restart"
        self.start(restart=True)
        self.click("Yaklaşan")
        self.event_visible()
        self.pass_step("event persists after restart")

        self.step = "delete"
        self.tap(self.event_visible())
        self.click("Etkinliği sil", desc=True)
        self.assert_no_editor()
        self.find("0 etkinlik")
        self.pass_step("event deleted")

        self.step = "typed Turkish command"
        self.run("shell", "pm", "grant", PACKAGE, "android.permission.RECORD_AUDIO")
        device_today = date.fromisoformat(self.run("shell", "date", "+%Y-%m-%d").strip())
        event_date = device_today + timedelta(days=2)
        command = f"{event_date:%d.%m.%Y} 13.00 basket antrenmani takvime ekle"
        self.start(voice=True)
        field = self.input_field("İstersen yaz")
        # This is a typed-command test; stop any recognizer before entering text.
        tree = self.snapshot()
        stop = self.match(tree, "Dinlemeyi durdur", attribute="content-desc")
        if stop is not None:
            self.tap(stop)
        self.tap(field)
        self.type_ascii(command)
        self.hide_keyboard()
        self.click("Takvime ekle")
        self.assert_no_editor()
        self.event_visible()
        self.click("Yaklaşan")
        self.event_visible()
        self.find(f"{event_date.day} {MONTHS[event_date.month - 1]}", exact=False)
        self.find("13.00", exact=False)
        self.screenshot("phone-agenda.png")
        self.pass_step(f"typed command resolved to {event_date.isoformat()} 13:00")

        self.step = "dark theme persistence"
        self.click("Ayarlar", desc=True)
        switch = self.theme_switch(False)
        self.tap(switch)
        self.theme_switch(True)
        self.find("Koyu mürekkep")
        self.back()
        self.start(restart=True)
        self.click("Ayarlar", desc=True)
        self.theme_switch(True)
        self.find("Koyu mürekkep")
        self.back()
        self.click("Yaklaşan")
        self.event_visible()
        self.screenshot("phone-dark.png")
        self.pass_step("dark theme persists after restart")
        print("Screenshots: docs/phone-light.png, docs/phone-agenda.png, docs/phone-dark.png", flush=True)

    def capture_failure(self) -> None:
        if not self.verified_emulator:
            return
        try:
            screenshot = self.screenshot("phone-smoke-failure.png")
            print(f"Failure screenshot: {screenshot}", file=sys.stderr)
        except Exception as error:
            print(f"Failure screenshot unavailable: {error}", file=sys.stderr)
        try:
            self.snapshot(timeout=5)
        except Exception:
            pass
        if self.last_xml:
            DOCS.mkdir(parents=True, exist_ok=True)
            path = DOCS / "phone-smoke-failure.xml"
            path.write_text(self.last_xml, encoding="utf-8")
            print(f"Failure hierarchy: {path}", file=sys.stderr)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", required=True, help="Emulator serial; real devices are refused.")
    parser.add_argument("--adb", default=DEFAULT_ADB, help=f"adb executable (default: {DEFAULT_ADB})")
    args = parser.parse_args()
    if not re.fullmatch(r"emulator-[0-9]+", args.serial):
        parser.error("--serial must match emulator-NNNN; real devices are refused")
    emulator = Emulator(args.adb, args.serial)
    try:
        emulator.exercise()
    except (SmokeFailure, subprocess.TimeoutExpired, OSError, ValueError) as error:
        print(f"FAIL {emulator.step}: {error}", file=sys.stderr, flush=True)
        emulator.capture_failure()
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
