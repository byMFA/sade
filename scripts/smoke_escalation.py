#!/usr/bin/env python3
"""Root-only disposable-emulator smoke test; never installs an APK.

Requires the app/widget already installed, notification + exact-alarm permission,
and an emulator launched with -no-audio. Temporarily changes ONLY this emulator's
clock and calendar fixture. Restores relevant preference bytes, elapsed clock,
and automatic-time settings in finally, including on a failed assertion.
"""
from __future__ import annotations
import argparse
import json
from pathlib import Path
import subprocess
import time
import xml.etree.ElementTree as ET
from smoke_android import DEFAULT_ADB, Emulator, PACKAGE

STATE = "sade_reminder_state_v2"
PREF_NAMES = ("sade_events", STATE, "sade_reminder_delivery", "sade_routines", "sade_settings")

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--adb", default=DEFAULT_ADB)
    parser.add_argument("--output", type=Path, default=Path("/private/tmp/sade-tools/escalation-v060"))
    args = parser.parse_args()
    em = Emulator(args.adb, args.serial)
    em.connect()  # validates emulator-* serial AND ro.kernel.qemu == 1
    def root(*parts): return em.run("shell", "su", "0", *map(str, parts))
    assert "uid=0" in root("id"), "Own emulator must support su 0"
    directory = f"/data/user/0/{PACKAGE}/shared_prefs"
    uid = root("stat", "-c", "%u", f"/data/user/0/{PACKAGE}").strip()
    assert uid.isdigit() and int(uid) >= 10000
    args.output.mkdir(parents=True, exist_ok=True)
    def log(value):
        print(value, flush=True)
        with (args.output / "steps.log").open("a") as stream: stream.write(value + "\n")
    def maybe_read(path):
        try: return root("cat", path)
        except Exception: return None
    def write(path, text):
        if text is None:
            root("rm", "-f", path)
            return
        subprocess.run([args.adb, "-s", args.serial, "shell", "su", "0", "tee", path],
                       input=text, text=True, capture_output=True, check=True, timeout=15)
        root("chown", f"{uid}:{uid}", path)
        root("chmod", "600", path)
        root("restorecon", path)
    def preferences(name):
        raw = maybe_read(f"{directory}/{name}.xml")
        if not raw: return {}
        result = {}
        try: children = ET.fromstring(raw)
        except ET.ParseError:
            time.sleep(.05)
            children = ET.fromstring(root("cat", f"{directory}/{name}.xml"))
        for child in children:
            result[child.get("name")] = {n.text for n in child} if child.tag == "set" else child.text
        return result
    def wait(label, predicate, seconds=20):
        deadline = time.monotonic() + seconds
        while time.monotonic() < deadline:
            try: result = predicate()
            except AssertionError: result = False
            if result: return result
            time.sleep(.3)
        raise AssertionError("Timed out: " + label)
    def foreground():
        text = em.run("shell", "dumpsys", "activity", "services", f"{PACKAGE}.reminders.EventAlarmService")
        return "isForeground=true" in text and "foregroundId=8121" in text
    def state_key(): return preferences(STATE).get("last_nearest", "")
    def receipt(key, stage): return key + "|" + stage in preferences(STATE).get("delivered", set())
    def tick():
        root("am", "broadcast", "-n", f"{PACKAGE}/.reminders.BootReceiver", "-a", "android.intent.action.TIME_SET")
    def clock(epoch):
        root("date", "-s", "@" + str(int(epoch)))
        tick()
    def seed(records):
        em.run("shell", "am", "force-stop", PACKAGE)
        tree = ET.Element("map")
        ET.SubElement(tree, "string", name="events").text = json.dumps(records)
        write(f"{directory}/sade_events.xml", ET.tostring(tree, encoding="unicode"))
        root("rm", "-f", f"{directory}/sade_events.xml.bak")
        em.start(); tick()
    def event(identifier, title, start):
        return dict(id=identifier, title=title, startEpochMillis=int(start * 1000),
                    durationMinutes=60, note="", repeatWeekly=False, repeatZoneId="")
    def widget(urgent_title=None):
        em.run("shell", "input", "keyevent", "KEYCODE_HOME")
        em.run("shell", "input", "keyevent", "KEYCODE_HOME")
        for _ in range(4):
            tree = em.snapshot()
            roots = [n for n in tree.iter("node") if n.get("resource-id") == PACKAGE + ":id/widget_root"]
            urgent = [n for n in tree.iter("node") if n.get("resource-id") == PACKAGE + ":id/widget_urgent_title"]
            if urgent_title is not None and urgent:
                assert all(n.get("text") == urgent_title for n in urgent)
                assert not any("widget_mic" in n.get("resource-id", "") for n in tree.iter("node"))
                return urgent[0]
            if urgent_title is None and roots:
                assert not urgent, "Red widget did not clear"
                return roots[0]
            em.run("shell", "input", "swipe", "950", "1050", "120", "1050", "300")
        raise AssertionError("Expected widget state not found")
    def acknowledge():
        em.run("shell", "am", "start", "-W", "-n", PACKAGE + "/.MainActivity", "--ez", "show_reminder", "true")
        em.click("Farkındayım")
    em.run("shell", "am", "force-stop", PACKAGE)
    originals = {f"{directory}/{name}.xml{suffix}": maybe_read(f"{directory}/{name}.xml{suffix}")
                 for name in PREF_NAMES for suffix in ("", ".bak")}
    for path, value in originals.items():
        if value is not None: (args.output / (Path(path).name + ".original")).write_text(value)
    automatic = {name: em.run("shell", "settings", "get", "global", name).strip()
                 for name in ("auto_time", "auto_time_zone")}
    original_epoch, began = int(root("date", "+%s").strip()), time.monotonic()
    (args.output / "clock-original.json").write_text(json.dumps(dict(epoch=original_epoch, automatic=automatic)))
    try:
        em.run("shell", "settings", "put", "global", "auto_time", "0")
        em.run("shell", "settings", "put", "global", "auto_time_zone", "0")
        start = int(root("date", "+%s").strip()) + 3 * 3600 + 8
        previous_key = state_key()
        seed([event("smoke-A", "Yaklasan A", start), event("smoke-B", "Diger B", start + 1800)])
        key = wait("nearest A key", lambda: state_key() if state_key() != previous_key else None)
        wait("three-hour receipt and posted notification", lambda: receipt(key, "THREE_HOURS") and key in preferences(STATE).get("posted", set()))
        notification = em.run("shell", "dumpsys", "notification", "--noredact")
        (args.output / "three-hour-notification.txt").write_text(notification)
        assert key in notification and "3 saat öncesi" in notification
        log("PASS 3-hour receipt and notification")
        clock(start - 59 * 60)
        wait("one-hour receipt", lambda: receipt(key, "ONE_HOUR"))
        assert not foreground()
        red = widget("Yaklasan A")
        em.tap(red); em.find("Farkındayım")
        log("PASS 1-hour reminder, red title-only widget and app acknowledgement route")
        em.run("shell", "input", "keyevent", "KEYCODE_HOME")
        em.run("shell", "input", "keyevent", "KEYCODE_SLEEP")
        clock(start - 29 * 60)
        wait("foreground alarm 8121", foreground)
        (args.output / "alarm-active.txt").write_text(em.run("shell", "dumpsys", "activity", "services", PACKAGE))
        (args.output / "alarm-audio.txt").write_text(em.run("shell", "dumpsys", "audio"))
        em.run("shell", "input", "keyevent", "KEYCODE_WAKEUP")
        em.run("shell", "wm", "dismiss-keyguard")
        acknowledge()
        wait("durable acknowledgement", lambda: key in preferences(STATE).get("acknowledged", set()))
        wait("alarm stops", lambda: not foreground())
        wait("red widget clears", lambda: widget() is not None)
        assert state_key() == key, "Acknowledged A must not promote B"
        em.start(restart=True); time.sleep(1)
        assert key in preferences(STATE).get("acknowledged", set()) and not foreground()
        log("PASS acknowledgement persists, stops alarm, clears red, and does not promote B")
        now = int(root("date", "+%s").strip()); second_start = now + 179 * 60
        seed([event("smoke-A2", "Erken onay", second_start)])
        second_key = wait("second key", lambda: state_key() if state_key() != key else None)
        wait("second 3-hour receipt", lambda: receipt(second_key, "THREE_HOURS"))
        acknowledge()
        wait("early acknowledgement", lambda: second_key in preferences(STATE).get("acknowledged", set()))
        clock(second_start - 59 * 60)
        wait("1-hour reminder even after early acknowledgement", lambda: receipt(second_key, "ONE_HOUR"))
        assert not foreground(); widget()
        log("PASS early acknowledgement suppresses escalation while preserving 1-hour reminder")
        now = int(root("date", "+%s").strip())
        seed([event("smoke-C", "Yeni en yakin C", now + 20 * 60)])
        third_key = wait("third key", lambda: state_key() if state_key() != second_key else None)
        wait("third foreground alarm", foreground)
        root("am", "broadcast", "-n", PACKAGE + "/.reminders.AcknowledgeReceiver",
             "-a", "dev.sade.app.ACKNOWLEDGE", "--es", "occurrence_key", second_key)
        time.sleep(1)
        assert third_key not in preferences(STATE).get("acknowledged", set()) and foreground()
        acknowledge(); wait("final alarm stops", lambda: not foreground())
        log("PASS stale acknowledgement cannot acknowledge or silence a different event")
    finally:
        em.run("shell", "am", "force-stop", PACKAGE)
        em.run("shell", "input", "keyevent", "KEYCODE_WAKEUP")
        for path, text in originals.items(): write(path, text)
        root("date", "-s", "@" + str(original_epoch + int(time.monotonic() - began)))
        for name, value in automatic.items():
            em.run("shell", "settings", "delete" if value == "null" else "put", "global", name,
                   *([] if value == "null" else [value]))
        for name in ("sade_events", "sade_routines", "sade_settings"):
            assert maybe_read(f"{directory}/{name}.xml") == originals[f"{directory}/{name}.xml"], name + " restore failed"
        em.start(); tick()
        log("RESTORED original preferences, elapsed clock and automatic-time settings")

if __name__ == "__main__": main()
