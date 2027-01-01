#!/usr/bin/env python3
"""Measure cold first draw on a test device. Each sample stops the selected app and its services."""
import argparse
import json
import math
import os
import re
import statistics
import time
import subprocess

ACTIVITIES = {
    "drive": "apincer.android.dashboard/.MainActivity",
    "cabin": "io.github.thawee.goodmiles.cabin/io.github.seijikohara.femto.MainActivity",
    "phone": "io.github.thawee.goodmiles.companion.stable/io.github.thawee.goodmiles.companion.MainActivity",
}


def cold_time(output, activity):
    fields = {}
    for line in output.splitlines():
        key, _, value = line.partition(":")
        fields[key.strip()] = value.strip()
    if fields.get("Status") != "ok" or fields.get("Activity") != activity:
        raise ValueError("Launch failed or another activity opened")
    if fields.get("LaunchState") != "COLD":
        raise ValueError("Android did not confirm a cold start")
    duration = fields.get("TotalTime", "")
    if not duration.isdecimal() or int(duration) <= 0:
        raise ValueError("Missing or invalid launch duration")
    return int(duration)


def total_pss_kib(output):
    values = re.findall(r"^\s*TOTAL PSS:\s*(\d+)\b", output, re.MULTILINE)
    if len(values) != 1 or int(values[0]) <= 0:
        raise ValueError("Missing or ambiguous process PSS")
    return int(values[0])


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("app", choices=ACTIVITIES)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--allow-force-stop", action="store_true", required=True,
                        help="Use a test profile without unsaved edits, active playback or monitoring")
    parser.add_argument("--runs", type=int, default=5)
    parser.add_argument("--max-p95-ms", type=int, default=3000)
    parser.add_argument("--memory", action="store_true", help="Sample process PSS 3 seconds after each first draw")
    args = parser.parse_args()
    if not 1 <= args.runs <= 50 or args.max_p95_ms <= 0:
        parser.error("Choose 1 to 50 runs and a positive time limit")
    activity = ACTIVITIES[args.app]
    command = [os.environ.get("ADB", "adb"), "-s", args.serial, "shell", "am", "start", "-W", "-S", "-n", activity]
    samples = []
    memory = []
    for run in range(args.runs):
        try:
            result = subprocess.check_output(command, text=True, timeout=40)
            samples.append(cold_time(result, activity))
            if args.memory:
                time.sleep(3)
                query = command[:4] + ["dumpsys", "meminfo", activity.split("/")[0]]
                memory.append(total_pss_kib(subprocess.check_output(query, text=True, timeout=20)))
        except (OSError, subprocess.SubprocessError, ValueError) as error:
            parser.error(f"Run {run + 1} failed. {error}")
    p95 = sorted(samples)[math.ceil(0.95 * len(samples)) - 1]
    print(json.dumps(dict(app=args.app, cold_ms=samples, median_ms=statistics.median(samples),
                          p95_ms=p95, limit_ms=args.max_p95_ms, pss_kib=memory,
                          median_pss_kib=statistics.median(memory) if memory else None)))
    return int(p95 > args.max_p95_ms)


if __name__ == "__main__":
    raise SystemExit(main())
