#!/usr/bin/env python3
"""Validate an Android uiautomator dump XML for Griha Hub responsive layout rules.

Checks:
- With --expect-landscape, hard-fails when width <= height.
- No interactive node extends outside the screen or under top/bottom system bars.
- No two distinct clickable sibling nodes overlap significantly.
- Every clickable app node is at least 48 dp tall/wide (2 px rounding tolerance).
"""
import argparse
import re
import sys
import xml.etree.ElementTree as ET

BOUNDS_RE = re.compile(r"\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]")


def parse_bounds(s: str):
    m = BOUNDS_RE.fullmatch(s or "")
    if not m:
        return None
    x1, y1, x2, y2 = map(int, m.groups())
    if x2 <= x1 or y2 <= y1:
        return None
    return (x1, y1, x2, y2)


def overlap_area(a, b):
    ix = min(a[2], b[2]) - max(a[0], b[0])
    iy = min(a[3], b[3]) - max(a[1], b[1])
    if ix <= 0 or iy <= 0:
        return 0
    return ix * iy


def clip_rect(a, b):
    x1, y1 = max(a[0], b[0]), max(a[1], b[1])
    x2, y2 = min(a[2], b[2]), min(a[3], b[3])
    if x2 <= x1 or y2 <= y1:
        return None
    return (x1, y1, x2, y2)


def check_dump(path, sw, sh, dpi, top_inset=0, bottom_inset=0, expect_landscape=False, pkg_prefix="com.ks.streamflix"):
    errors = []
    if expect_landscape:
        if sw <= sh:
            errors.append(f"NOT_LANDSCAPE: expected width > height, got {sw}x{sh}")
            return errors, 0
        tree_check = ET.parse(path)
        rot = tree_check.getroot().attrib.get("rotation")
        if rot in ("0", "2"):
            errors.append(f"NOT_LANDSCAPE: hierarchy rotation={rot!r} (upright)")
            return errors, 0

    min_px = max(1, int(round(48.0 * dpi / 160.0)) - 2)
    tree = ET.parse(path)
    root = tree.getroot()
    clickables = []

    def walk(node, clip):
        bounds = parse_bounds(node.attrib.get("bounds", ""))
        pkg = node.attrib.get("package", "")
        in_app = (not pkg) or pkg.startswith(pkg_prefix)
        is_scrollable = node.attrib.get("scrollable") == "true"
        next_clip = clip
        if is_scrollable and bounds:
            next_clip = clip_rect(clip, bounds) if clip else bounds

        if in_app and node.attrib.get("clickable") == "true" and node.attrib.get("enabled") != "false" and bounds:
            eff = clip_rect(bounds, clip) if clip else bounds
            if eff is not None:
                label = (
                    node.attrib.get("content-desc")
                    or node.attrib.get("text")
                    or node.attrib.get("resource-id")
                    or node.attrib.get("class", "node")
                )
                x1, y1, x2, y2 = eff
                w, h = x2 - x1, y2 - y1
                raw_w, raw_h = bounds[2] - bounds[0], bounds[3] - bounds[1]

                if x1 < -2 or y1 < -2 or x2 > sw + 2 or y2 > sh + 2:
                    errors.append(f"CLIPPED: {label!r} {eff} outside {sw}x{sh}")
                if top_inset > 0 and y1 < top_inset - 2 and y2 <= top_inset + 4:
                    errors.append(f"UNDER_TOP_BAR: {label!r} {eff} top_inset={top_inset}")
                if bottom_inset > 0 and y2 > sh - bottom_inset + 2 and y1 >= sh - bottom_inset - 4:
                    errors.append(f"UNDER_BOTTOM_BAR: {label!r} {eff} bottom_inset={bottom_inset}")
                if raw_w < min_px or raw_h < min_px:
                    errors.append(f"SMALL_TARGET: {label!r} {raw_w}x{raw_h}px < {min_px}px (48dp @ {dpi}dpi)")

                clickables.append((label, eff, w * h))

        for child in node:
            walk(child, next_clip)

    walk(root, None)

    for i in range(len(clickables)):
        la, a, area_a = clickables[i]
        for j in range(i + 1, len(clickables)):
            lb, b, area_b = clickables[j]
            ov = overlap_area(a, b)
            if ov <= 0:
                continue
            smallest = min(area_a, area_b)
            if ov >= 0.85 * smallest:
                continue
            if ov >= 0.15 * smallest:
                errors.append(f"OVERLAP: {la!r} {a} overlaps {lb!r} {b} ({ov}px^2)")

    return errors, len(clickables)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("dump_xml")
    ap.add_argument("screen_w", type=int)
    ap.add_argument("screen_h", type=int)
    ap.add_argument("density_dpi", type=int)
    ap.add_argument("top_inset_px", type=int, nargs="?", default=0)
    ap.add_argument("bottom_inset_px", type=int, nargs="?", default=0)
    ap.add_argument("--expect-landscape", action="store_true")
    ap.add_argument("--package-prefix", default="com.ks.streamflix")
    args = ap.parse_args()

    errors, count = check_dump(
        args.dump_xml,
        args.screen_w,
        args.screen_h,
        args.density_dpi,
        args.top_inset_px,
        args.bottom_inset_px,
        args.expect_landscape,
        args.package_prefix,
    )
    if errors:
        for e in errors:
            print(f"FAIL  {e}")
        return 1
    print(f"PASS  {count} interactive nodes checked ({args.screen_w}x{args.screen_h} @ {args.density_dpi}dpi)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
