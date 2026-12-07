#!/usr/bin/env python3
"""Compare focus-calendar frame timing on an already-installed disposable emulator.

No installation, app-data clearing or device/clock configuration changes. Run the
same command after installing each build. UIAutomator is used before measurement
only; alternating taps then use fixed coordinates. Capture every open/close pair
so gfxinfo's short ring buffer cannot silently discard most of the animations.

Example: python3 scripts/benchmark_focus.py --serial emulator-5554 \
    --label v0.5.1 --output /private/tmp/sade-tools/focus-before.json

Frame timing definition (AOSP CTS): FrameCompleted - IntendedVsync.
https://android.googlesource.com/platform/cts/+/master/hostsidetests/dumpsys/src/android/dumpsys/cts/GfxInfoDumpsysTest.java
Emulator/SwiftShader numbers are comparative diagnostics, not S23 FPS claims.
"""
from __future__ import annotations

import argparse
import json
from pathlib import Path
import re
import statistics
import time

from smoke_android import DEFAULT_ADB, Emulator, PACKAGE, SmokeFailure


def profile_rows(raw: str) -> list[dict[str, int]]:
    rows: list[dict[str, int]] = []
    header: list[str] | None = None
    for line in raw.splitlines():
        if line.startswith("Flags,"):
            header = line.rstrip(",").split(",")
        elif header and re.match(r"^\d+,", line):
            values = line.rstrip(",").split(",")
            if len(values) != len(header):
                continue
            try:
                rows.append(dict(zip(header, map(int, values))))
            except ValueError:
                continue
        elif line.startswith("---PROFILEDATA---"):
            header = None
    return rows


def point(node) -> tuple[int, int]:
    values = tuple(map(int, re.findall(r"-?\d+", node.get("bounds", ""))))
    if len(values) != 4 or values[2] <= values[0] or values[3] <= values[1]:
        raise SmokeFailure("Calendar target has invalid bounds")
    return (values[0] + values[2]) // 2, (values[1] + values[3]) // 2


def percentile(values: list[float], p: float) -> float:
    ordered = sorted(values)
    index = (len(ordered) - 1) * p
    left = int(index)
    right = min(left + 1, len(ordered) - 1)
    return round(ordered[left] + (ordered[right] - ordered[left]) * (index - left), 3)


def distribution(values: list[float]) -> dict:
    if not values:
        return {"count": 0}
    return {
        "count": len(values), "mean_ms": round(statistics.fmean(values), 3),
        "p50_ms": percentile(values, .5), "p90_ms": percentile(values, .9),
        "p95_ms": percentile(values, .95), "max_ms": round(max(values), 3),
    }


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--adb", default=DEFAULT_ADB)
    parser.add_argument("--label", required=True)
    parser.add_argument("--output", required=True, type=Path)
    parser.add_argument("--cycles", type=int, default=8, help="8 cycles = 16 measured taps")
    parser.add_argument("--pause", type=float, default=.5, help="settle time after each tap")
    parser.add_argument("--budget-ms", type=float, default=1000 / 60)
    parser.add_argument("--day", type=int, default=5)
    args = parser.parse_args()
    if not 1 <= args.cycles <= 30 or not .35 <= args.pause <= 2 or args.budget_ms <= 0:
        parser.error("Require cycles 1..30, pause .35..2, positive frame budget")
    em = Emulator(args.adb, args.serial)
    em.connect()  # checks emulator-* serial AND ro.kernel.qemu == 1
    em.start(restart=True)
    em.click("Aylık plan")
    tree = em.snapshot()
    cells = [n for n in tree.iter("node") if re.search(r", \d+ etkinlik", n.get("content-desc", ""))]
    target = next((n for n in cells if n.get("content-desc", "").startswith(f"{args.day} ")), None)
    if target is None or len(cells) < 28:
        raise SmokeFailure("Normal month board with the requested day must be visible")
    focus_point = point(target)
    dismiss_point = point(cells[len(cells) // 2])

    def tap(coordinates: tuple[int, int]) -> None:
        em.run("shell", "input", "tap", *(str(v) for v in coordinates))
        time.sleep(args.pause)

    # Warm up layout/JIT before reset. Always leave the board collapsed.
    for _ in range(2):
        tap(focus_point)
        tap(dismiss_point)
    before = em.run("shell", "dumpsys", "gfxinfo", PACKAGE, "framestats")
    cutoff = max((r.get("IntendedVsync", 0) for r in profile_rows(before)), default=0)
    em.run("shell", "dumpsys", "gfxinfo", PACKAGE, "reset")
    args.output.parent.mkdir(parents=True, exist_ok=True)
    raw_dir = args.output.parent / (args.output.stem + "-raw")
    raw_dir.mkdir(exist_ok=True)
    (raw_dir / "warmup.txt").write_text(before)
    frames: dict[tuple[int, int], dict[str, int]] = {}
    started = time.monotonic()
    for cycle in range(args.cycles):
        tap(focus_point)
        tap(dismiss_point)
        raw = em.run("shell", "dumpsys", "gfxinfo", PACKAGE, "framestats")
        (raw_dir / f"cycle-{cycle + 1:02d}.txt").write_text(raw)
        for row in profile_rows(raw):
            intended, completed = row.get("IntendedVsync", 0), row.get("FrameCompleted", 0)
            if intended > cutoff and completed >= intended and completed < 2**63 - 1:
                frames[(intended, completed)] = row
    elapsed = time.monotonic() - started
    final_raw = em.run("shell", "dumpsys", "gfxinfo", PACKAGE, "framestats")
    (raw_dir / "final.txt").write_text(final_raw)
    valid = [r for r in frames.values() if r.get("Flags") == 0]
    duration = [(r["FrameCompleted"] - r["IntendedVsync"]) / 1e6 for r in valid]
    traversal = [(r["SyncQueued"] - r["PerformTraversalsStart"]) / 1e6 for r in valid
                 if r.get("SyncQueued", 0) >= r.get("PerformTraversalsStart", 0) > 0]
    # Composition/animation callbacks can run before PerformTraversalsStart. Keep
    # their window as well as traversal/draw so deferred-state-read optimizations
    # are not hidden by a traversal-only metric. These are wall-clock durations,
    # not CPU utilization or exclusive recomposition time.
    animation_ui = [(r["SyncQueued"] - r["AnimationStart"]) / 1e6 for r in valid
                    if r.get("SyncQueued", 0) >= r.get("AnimationStart", 0) > 0]
    pre_traversal = [(r["PerformTraversalsStart"] - r["AnimationStart"]) / 1e6 for r in valid
                     if r.get("PerformTraversalsStart", 0) >= r.get("AnimationStart", 0) > 0]
    if not duration:
        raise SmokeFailure("No measured Flags=0 frames; keep raw logs and inspect gfxinfo support")
    android_lines = [line.strip() for line in final_raw.splitlines() if re.match(
        r"(?:Total frames rendered|Janky frames|50th percentile|90th percentile|95th percentile|99th percentile|Number Missed Vsync|Number Slow UI thread)", line.strip())]
    result = {
        "label": args.label, "serial": args.serial, "cycles": args.cycles,
        "measured_taps": args.cycles * 2, "pause_after_tap_s": args.pause,
        "elapsed_s": round(elapsed, 3), "focus_point": focus_point, "dismiss_point": dismiss_point,
        "calendar_cells": len(cells), "unique_frames": len(frames),
        "excluded_flagged_frames": len(frames) - len(valid),
        "frame_total": distribution(duration), "ui_traversal_and_draw": distribution(traversal),
        "animation_and_ui": distribution(animation_ui), "pre_traversal": distribution(pre_traversal),
        "fixed_budget_ms": args.budget_ms,
        "frames_over_fixed_budget": sum(value > args.budget_ms for value in duration),
        "over_fixed_budget_percent": round(100 * sum(value > args.budget_ms for value in duration) / len(duration), 2),
        "android_summary_since_reset": android_lines,
        "raw_directory": str(raw_dir),
        "caveat": "Emulator comparison only. Fixed-budget counts differ from Android's jank classification; idle time does not count as missing frames. No UIAutomator during the measured taps.",
    }
    args.output.write_text(json.dumps(result, indent=2, ensure_ascii=False) + "\n")
    print(json.dumps(result, indent=2, ensure_ascii=False), flush=True)


if __name__ == "__main__":
    main()
