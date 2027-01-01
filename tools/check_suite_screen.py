#!/usr/bin/env python3
"""Check a foreground Goodmiles screen on one explicit adb device. Requires Pillow."""
import argparse
import io
import os
from pathlib import Path
import subprocess
import xml.etree.ElementTree as ET

from PIL import Image, ImageChops

PACKAGES = {
    "drive": "apincer.android.dashboard",
    "cabin": "io.github.thawee.goodmiles.cabin",
    "phone": "io.github.thawee.goodmiles.companion.stable",
}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("app", choices=PACKAGES)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--output", type=Path, required=True, help="New PNG file, max 1000 pixels on the long side")
    parser.add_argument("--expect", action="append", default=[], help="Required accessible label or text, repeatable")
    parser.add_argument("--reject", action="append", default=[], help="Forbidden accessible label or text, repeatable")
    parser.add_argument("--baseline", type=Path, help="Previously approved PNG from this tool")
    parser.add_argument("--max-change", type=float, default=0.5, help="Percent of pixels allowed to change")
    args = parser.parse_args()
    if not 0 <= args.max_change <= 100:
        parser.error("--max-change must be between 0 and 100")
    if args.output.exists():
        parser.error("Choose a new output file so existing evidence is preserved")

    def adb(*command):
        return subprocess.check_output([os.environ.get("ADB", "adb"), "-s", args.serial, "exec-out", *command], timeout=25)

    raw = adb("uiautomator", "dump", "/dev/tty")
    xml, end, _ = raw.partition(b"</hierarchy>")
    if not end:
        parser.error("No UI hierarchy. Unlock the screen and retry.")
    tree = ET.fromstring(xml + end)
    nodes = [node for node in tree.iter("node") if node.get("package") == PACKAGES[args.app]]
    if not nodes:
        parser.error("Selected app is not visible. Check the device and dismiss any system prompt.")
    labels = {node.get(key, "").strip() for node in nodes for key in ("text", "content-desc")}
    errors = [f"Missing {label!r}" for label in args.expect if label not in labels]
    errors += [f"Unexpected {label!r}" for label in args.reject if label in labels]

    screen = Image.open(io.BytesIO(adb("screencap", "-p"))).convert("RGB")
    screen.thumbnail((1000, 1000), Image.Resampling.LANCZOS)
    with args.output.open("xb") as destination:
        screen.save(destination, "PNG")
    if args.baseline:
        with Image.open(args.baseline) as reference:
            if reference.size != screen.size:
                errors.append("Baseline and capture have different dimensions")
            else:
                diff = ImageChops.difference(reference.convert("RGB"), screen)
                red, green, blue = diff.split()
                delta = ImageChops.lighter(red, ImageChops.lighter(green, blue))
                changed = 100 * sum(delta.histogram()[25:]) / (screen.width * screen.height)
                print(f"{changed:.3f}% of pixels changed")
                if changed > args.max_change:
                    errors.append("Visual change exceeds threshold")
    print(f"{args.app} · {len(nodes)} nodes · {args.output}")
    if errors:
        raise SystemExit("\n".join(errors))


if __name__ == "__main__":
    main()
