#!/usr/bin/env python3
"""Trace closed fill surfaces from a raster coloring page into drawing JSON."""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path
from typing import Any

try:
    import cv2
    import numpy as np
except ImportError as exception:
    raise SystemExit(
        "Raster import requires opencv-python-headless and numpy."
    ) from exception


def contour_path(contour: Any, simplify_ratio: float) -> str:
    perimeter = cv2.arcLength(contour, closed=True)
    simplified = cv2.approxPolyDP(
        contour,
        epsilon=max(0.75, perimeter * simplify_ratio),
        closed=True,
    )
    points = simplified.reshape(-1, 2)
    commands = [f"M {int(points[0][0])} {int(points[0][1])}"]
    commands.extend(
        f"L {int(point[0])} {int(point[1])}" for point in points[1:]
    )
    commands.append("Z")
    return " ".join(commands)


def trace_regions(
    source: Path,
    *,
    line_threshold: int,
    line_dilation: int,
    minimum_area_ratio: float,
    maximum_regions: int,
    simplify_ratio: float,
) -> tuple[int, int, list[dict[str, Any]], list[Any]]:
    grayscale = cv2.imread(str(source), cv2.IMREAD_GRAYSCALE)
    if grayscale is None:
        raise ValueError(f"Cannot decode {source}")
    height, width = grayscale.shape
    line_mask = (grayscale < line_threshold).astype(np.uint8)
    if line_dilation > 0:
        line_mask = cv2.dilate(
            line_mask,
            np.ones((3, 3), dtype=np.uint8),
            iterations=line_dilation,
        )
    fillable = ((1 - line_mask) * 255).astype(np.uint8)
    label_count, labels, stats, centers = cv2.connectedComponentsWithStats(
        fillable,
        connectivity=4,
    )

    perimeter_labels = np.concatenate(
        (
            labels[0, :],
            labels[-1, :],
            labels[:, 0],
            labels[:, -1],
        )
    )
    perimeter_labels = perimeter_labels[perimeter_labels > 0]
    background_label = (
        int(np.bincount(perimeter_labels).argmax())
        if perimeter_labels.size
        else 0
    )

    minimum_area = width * height * minimum_area_ratio
    candidates: list[tuple[Any, float, float, float]] = []
    for label in range(1, label_count):
        if label == background_label:
            continue
        area = float(stats[label, cv2.CC_STAT_AREA])
        if area < minimum_area:
            continue
        component = np.where(labels == label, 255, 0).astype(np.uint8)
        contours, _ = cv2.findContours(
            component,
            cv2.RETR_EXTERNAL,
            cv2.CHAIN_APPROX_SIMPLE,
        )
        if not contours:
            continue
        contour = max(contours, key=cv2.contourArea)
        center_x, center_y = centers[label]
        candidates.append((contour, area, float(center_x), float(center_y)))

    if len(candidates) > maximum_regions:
        candidates = sorted(
            candidates,
            key=lambda candidate: candidate[1],
            reverse=True,
        )[:maximum_regions]
    candidates.sort(key=lambda candidate: (candidate[3], candidate[2]))

    regions = []
    for index, (contour, area, center_x, center_y) in enumerate(candidates, 1):
        regions.append(
            {
                "id": f"surface_{index:03d}",
                "path": contour_path(contour, simplify_ratio),
                "defaultColor": "#FFFFFF",
                "sourceAreaPx": round(area),
                "sourceCenter": [round(center_x, 1), round(center_y, 1)],
            }
        )
    return width, height, regions, [candidate[0] for candidate in candidates]


def write_debug_overlay(
    source: Path,
    output: Path,
    contours: list[Any],
) -> None:
    source_bitmap = cv2.imread(str(source), cv2.IMREAD_COLOR)
    if source_bitmap is None:
        raise ValueError(f"Cannot decode {source}")
    colors = np.full_like(source_bitmap, 255)
    for index, contour in enumerate(contours):
        hue = int(index * 179 / max(1, len(contours)))
        hsv_color = np.uint8([[[hue, 115, 255]]])
        color = cv2.cvtColor(hsv_color, cv2.COLOR_HSV2BGR)[0, 0]
        cv2.fillPoly(colors, [contour], color=tuple(int(value) for value in color))
    combined = (
        colors.astype(np.uint16) * source_bitmap.astype(np.uint16) // 255
    ).astype(np.uint8)
    output.parent.mkdir(parents=True, exist_ok=True)
    if not cv2.imwrite(str(output), combined):
        raise ValueError(f"Cannot write debug overlay {output}")


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("source", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--id", required=True)
    parser.add_argument("--title", required=True)
    parser.add_argument("--line-art-asset", required=True)
    parser.add_argument("--content-version", type=int, default=1)
    parser.add_argument("--line-threshold", type=int, default=210)
    parser.add_argument("--line-dilation", type=int, default=1)
    parser.add_argument("--minimum-area-ratio", type=float, default=0.0002)
    parser.add_argument("--maximum-regions", type=int, default=180)
    parser.add_argument("--simplify-ratio", type=float, default=0.0015)
    parser.add_argument("--debug-output", type=Path)
    args = parser.parse_args()

    width, height, regions, contours = trace_regions(
        args.source,
        line_threshold=args.line_threshold,
        line_dilation=args.line_dilation,
        minimum_area_ratio=args.minimum_area_ratio,
        maximum_regions=args.maximum_regions,
        simplify_ratio=args.simplify_ratio,
    )
    if len(regions) < 3:
        raise SystemExit(f"Only {len(regions)} fill regions were found")

    drawing = {
        "schemaVersion": 1,
        "contentVersion": args.content_version,
        "id": args.id,
        "title": args.title,
        "viewBox": {"width": width, "height": height},
        "lineArt": {
            "asset": args.line_art_asset,
            "width": width,
            "height": height,
            "blendMode": "multiply",
        },
        "regions": regions,
        "outlines": [],
    }
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(
        json.dumps(drawing, indent=2) + "\n",
        encoding="utf-8",
    )
    if args.debug_output is not None:
        write_debug_overlay(args.source, args.debug_output, contours)
    print(
        f"Traced {len(regions)} regions from {args.source} "
        f"({width} x {height}) -> {args.output}",
        file=sys.stderr,
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
