#!/usr/bin/env python3
"""
Converts a black-and-white coloring page PNG into:
  1) A clean, pure-white-background line-art PNG (for multiply blending)
  2) A coloring-book drawing JSON with closed tap-to-fill SVG polygon regions
  3) An optional rainbow debug preview PNG showing every traced fillable region

Uses only Pillow + NumPy (no OpenCV required).
"""

from __future__ import annotations

import argparse
import json
import math
from collections import deque
from pathlib import Path
from typing import Any

import numpy as np
from PIL import Image, ImageDraw, ImageFilter


def clean_line_art(img: Image.Image, target_long_edge: int = 1600) -> Image.Image:
    """Resize to target_long_edge and normalize paper to pure #FFFFFF with crisp dark ink."""
    gray = img.convert("L")
    w, h = gray.size
    long_edge = max(w, h)
    if long_edge != target_long_edge:
        scale = target_long_edge / long_edge
        gray = gray.resize(
            (max(1, round(w * scale)), max(1, round(h * scale))),
            Image.Resampling.LANCZOS,
        )

    arr = np.asarray(gray, dtype=np.float32)
    # Stretch levels: anything >= 225 becomes pure 255 (white), <= 95 becomes pure 0 (black)
    # Preserves crisp anti-aliased edges between 95 and 225!
    normalized = np.clip((arr - 95.0) * (255.0 / (225.0 - 95.0)), 0.0, 255.0).astype(np.uint8)
    rgb = np.stack([normalized, normalized, normalized], axis=-1)
    return Image.fromarray(rgb)


def dilate_mask(mask: np.ndarray, radius: int) -> np.ndarray:
    """Binary dilation using Pillow MaxFilter (fast C implementation)."""
    if radius <= 0:
        return mask
    im = Image.fromarray((mask.astype(np.uint8) * 255))
    for _ in range(radius):
        im = im.filter(ImageFilter.MaxFilter(3))
    return np.asarray(im) > 127


def label_components_4(binary_mask: np.ndarray) -> tuple[np.ndarray, int]:
    """Fast 4-connected component labeling using numpy + BFS."""
    h, w = binary_mask.shape
    labels = np.zeros((h, w), dtype=np.int32)
    current_label = 0
    # Use Python list for fast scalar indexing in inner loop
    grid = binary_mask.tolist()
    out = labels.tolist()

    for y in range(h):
        row = grid[y]
        out_row = out[y]
        for x in range(w):
            if row[x] and out_row[x] == 0:
                current_label += 1
                lbl = current_label
                out_row[x] = lbl
                stack = [(x, y)]
                while stack:
                    cx, cy = stack.pop()
                    if cx > 0 and grid[cy][cx - 1] and out[cy][cx - 1] == 0:
                        out[cy][cx - 1] = lbl
                        stack.append((cx - 1, cy))
                    if cx + 1 < w and grid[cy][cx + 1] and out[cy][cx + 1] == 0:
                        out[cy][cx + 1] = lbl
                        stack.append((cx + 1, cy))
                    if cy > 0 and grid[cy - 1][cx] and out[cy - 1][cx] == 0:
                        out[cy - 1][cx] = lbl
                        stack.append((cx, cy - 1))
                    if cy + 1 < h and grid[cy + 1][cx] and out[cy + 1][cx] == 0:
                        out[cy + 1][cx] = lbl
                        stack.append((cx, cy + 1))

    return np.asarray(out, dtype=np.int32), current_label


def trace_boundary_loops(mask: np.ndarray, offset_x: int, offset_y: int) -> list[list[tuple[int, int]]]:
    """
    Traces exact pixel-grid boundary loops (both outer contour and holes) of a boolean mask.
    Outer boundaries wind clockwise; hole boundaries wind counter-clockwise so canvas nonzero
    and evenodd fills both respect holes cleanly.
    """
    h, w = mask.shape
    padded = np.pad(mask, 1, mode="constant", constant_values=False)

    # Directed boundary edges on vertex grid (x in 0..w, y in 0..h)
    # For a filled cell at (x, y) (0-indexed in mask, so padded[y+1, x+1]):
    # Top edge (above empty):    (x, y) -> (x+1, y)
    # Right edge (right empty):  (x+1, y) -> (x+1, y+1)
    # Bottom edge (below empty): (x+1, y+1) -> (x, y+1)
    # Left edge (left empty):    (x, y+1) -> (x, y)
    edges_from: dict[tuple[int, int], list[tuple[int, int]]] = {}

    ys, xs = np.nonzero(mask)
    for y_i, x_i in zip(ys.tolist(), xs.tolist()):
        py, px = y_i + 1, x_i + 1
        if not padded[py - 1, px]:
            edges_from.setdefault((x_i, y_i), []).append((x_i + 1, y_i))
        if not padded[py, px + 1]:
            edges_from.setdefault((x_i + 1, y_i), []).append((x_i + 1, y_i + 1))
        if not padded[py + 1, px]:
            edges_from.setdefault((x_i + 1, y_i + 1), []).append((x_i, y_i + 1))
        if not padded[py, px - 1]:
            edges_from.setdefault((x_i, y_i + 1), []).append((x_i, y_i))

    loops: list[list[tuple[int, int]]] = []
    while edges_from:
        start = next(iter(edges_from))
        loop = [start]
        curr = start
        prev_dir = None
        while True:
            nexts = edges_from.get(curr)
            if not nexts:
                break
            if len(nexts) == 1 or prev_dir is None:
                nxt = nexts.pop()
            else:
                # Prefer turning right at figure-8 vertices so loops stay simple
                dx, dy = prev_dir
                # Right turn in screen coords (y-down): (-dy, dx)
                right_dir = (-dy, dx)
                chosen_idx = 0
                for idx, cand in enumerate(nexts):
                    if (cand[0] - curr[0], cand[1] - curr[1]) == right_dir:
                        chosen_idx = idx
                        break
                nxt = nexts.pop(chosen_idx)
            if not nexts:
                del edges_from[curr]
            prev_dir = (nxt[0] - curr[0], nxt[1] - curr[1])
            curr = nxt
            if curr == start:
                break
            loop.append(curr)

        if len(loop) >= 3:
            # Remove collinear axis-aligned points first
            corners: list[tuple[int, int]] = []
            n = len(loop)
            for i in range(n):
                p_prev = loop[(i - 1) % n]
                p_curr = loop[i]
                p_next = loop[(i + 1) % n]
                dx1, dy1 = p_curr[0] - p_prev[0], p_curr[1] - p_prev[1]
                dx2, dy2 = p_next[0] - p_curr[0], p_next[1] - p_curr[1]
                if dx1 * dy2 != dy1 * dx2:
                    corners.append((p_curr[0] + offset_x, p_curr[1] + offset_y))
            if len(corners) >= 3:
                loops.append(corners)

    return loops


def rdp_simplify_closed(points: list[tuple[int, int]], epsilon: float) -> list[tuple[int, int]]:
    """Ramer-Douglas-Peucker simplification for a closed polygon."""
    if len(points) <= 4:
        return points

    def rdp(pts: list[tuple[int, int]], eps: float) -> list[tuple[int, int]]:
        if len(pts) <= 2:
            return pts
        x1, y1 = pts[0]
        x2, y2 = pts[-1]
        dx, dy = x2 - x1, y2 - y1
        len_sq = dx * dx + dy * dy
        max_dist = -1.0
        max_idx = 0
        for i in range(1, len(pts) - 1):
            px, py = pts[i]
            if len_sq == 0:
                dist = math.hypot(px - x1, py - y1)
            else:
                t = max(0.0, min(1.0, ((px - x1) * dx + (py - y1) * dy) / len_sq))
                proj_x = x1 + t * dx
                proj_y = y1 + t * dy
                dist = math.hypot(px - proj_x, py - proj_y)
            if dist > max_dist:
                max_dist = dist
                max_idx = i
        if max_dist > eps:
            left = rdp(pts[: max_idx + 1], eps)
            right = rdp(pts[max_idx:], eps)
            return left[:-1] + right
        return [pts[0], pts[-1]]

    # Split at the farthest point from points[0] to keep simplification symmetric
    p0 = points[0]
    far_idx = max(range(1, len(points)), key=lambda i: (points[i][0] - p0[0]) ** 2 + (points[i][1] - p0[1]) ** 2)
    part1 = rdp(points[: far_idx + 1], epsilon)
    part2 = rdp(points[far_idx:] + [p0], epsilon)
    combined = part1[:-1] + part2[:-1]
    return combined if len(combined) >= 3 else points


def loops_to_svg_path(loops: list[list[tuple[int, int]]], epsilon: float) -> str:
    subpaths = []
    for loop in loops:
        simp = rdp_simplify_closed(loop, epsilon)
        if len(simp) < 3:
            continue
        cmds = [f"M {simp[0][0]} {simp[0][1]}"]
        cmds.extend(f"L {x} {y}" for x, y in simp[1:])
        cmds.append("Z")
        subpaths.append(" ".join(cmds))
    return " ".join(subpaths)


def import_raster_page(
    source_png: Path,
    *,
    drawing_id: str,
    title: str,
    out_line_art_png: Path,
    out_json: Path,
    line_art_asset_rel: str,
    debug_png: Path | None = None,
    target_long_edge: int = 1600,
    line_threshold: int = 200,
    close_dilation: int = 1,
    fill_expand: int = 2,
    min_area_ratio: float = 0.00012,
    max_regions: int = 180,
    simplify_epsilon: float = 1.4,
) -> dict[str, Any]:
    raw = Image.open(source_png)
    cleaned = clean_line_art(raw, target_long_edge=target_long_edge)
    out_line_art_png.parent.mkdir(parents=True, exist_ok=True)
    cleaned.save(out_line_art_png, format="PNG", optimize=True)

    gray = np.asarray(cleaned.convert("L"))
    h, w = gray.shape
    line_mask = gray < line_threshold
    closed_lines = dilate_mask(line_mask, close_dilation)
    fillable = ~closed_lines

    labels, num_labels = label_components_4(fillable)
    min_area = max(120, int(w * h * min_area_ratio))

    # Identify outer background labels touching image borders
    border_labels = set()
    border_labels.update(labels[0, :].tolist())
    border_labels.update(labels[h - 1, :].tolist())
    border_labels.update(labels[:, 0].tolist())
    border_labels.update(labels[:, w - 1].tolist())
    border_labels.discard(0)

    # Compute pixel counts per label
    counts = np.bincount(labels.ravel())
    candidates = []
    for lbl in range(1, num_labels + 1):
        area = int(counts[lbl])
        if area < min_area:
            continue
        # Only skip the huge outer surround background that wraps multiple borders (>35% of canvas)
        # so border-touching foreground regions (waves, hills, tree canopies) remain individually fillable!
        if lbl in border_labels:
            touches_top = bool(np.any(labels[0, :] == lbl))
            touches_bottom = bool(np.any(labels[h - 1, :] == lbl))
            touches_left = bool(np.any(labels[:, 0] == lbl))
            touches_right = bool(np.any(labels[:, w - 1] == lbl))
            border_sides = int(touches_top) + int(touches_bottom) + int(touches_left) + int(touches_right)
            if border_sides >= 3 and area > w * h * 0.25:
                continue
        candidates.append((lbl, area))

    # Sort largest first up to max_regions, then sort top-to-bottom for clean IDs
    candidates.sort(key=lambda pair: pair[1], reverse=True)
    candidates = candidates[:max_regions]

    regions_out = []
    debug_img = Image.new("RGB", (w, h), (255, 255, 255)) if debug_png else None
    debug_draw = ImageDraw.Draw(debug_img) if debug_img else None
    debug_palette = [
        (255, 130, 140), (255, 185, 110), (255, 230, 120), (170, 225, 130),
        (120, 215, 185), (130, 185, 255), (185, 150, 245), (255, 165, 210),
    ]

    extracted = []
    for lbl, area in candidates:
        ys, xs = np.nonzero(labels == lbl)
        y0, y1 = int(ys.min()), int(ys.max())
        x0, x1 = int(xs.min()), int(xs.max())
        pad = fill_expand + 2
        by0, by1 = max(0, y0 - pad), min(h, y1 + pad + 1)
        bx0, bx1 = max(0, x0 - pad), min(w, x1 + pad + 1)

        sub = labels[by0:by1, bx0:bx1] == lbl
        # Expand slightly under the thick black line art so fills never leave white halos
        if fill_expand > 0:
            sub = dilate_mask(sub, fill_expand)

        loops = trace_boundary_loops(sub, bx0, by0)
        if not loops:
            continue
        svg_path = loops_to_svg_path(loops, simplify_epsilon)
        if not svg_path:
            continue
        extracted.append((int(ys.mean()), int(xs.mean()), area, svg_path, loops))

    # Sort largest area first so smaller nested shapes (clouds inside sky, flower centers,
    # buckles, eyes, toes) always sit above enclosing regions in z-order and hit-testing.
    extracted.sort(key=lambda item: item[2], reverse=True)

    for idx, (_cy, _cx, area, svg_path, loops) in enumerate(extracted, start=1):
        regions_out.append(
            {
                "id": f"surface_{idx:03d}",
                "path": svg_path,
                "defaultColor": "#FFFFFF",
                "sourceAreaPx": area,
            }
        )
        if debug_draw is not None:
            color = debug_palette[(idx - 1) % len(debug_palette)]
            # Draw outer loop (largest area) in debug preview
            if loops and len(loops[0]) >= 3:
                debug_draw.polygon(loops[0], fill=color)

    drawing_doc = {
        "schemaVersion": 1,
        "contentVersion": 1,
        "id": drawing_id,
        "title": title,
        "viewBox": {"width": w, "height": h},
        "lineArt": {
            "asset": line_art_asset_rel,
            "width": w,
            "height": h,
            "blendMode": "multiply",
        },
        "regions": regions_out,
        "outlines": [],
    }

    out_json.parent.mkdir(parents=True, exist_ok=True)
    out_json.write_text(json.dumps(drawing_doc, indent=2) + "\n", encoding="utf-8")

    if debug_img is not None and debug_png is not None:
        # Composite line art on top with multiply so we see exact final coloring-book result
        d_arr = np.asarray(debug_img, dtype=np.float32)
        l_arr = np.asarray(cleaned, dtype=np.float32)
        blended = (d_arr * l_arr / 255.0).astype(np.uint8)
        debug_png.parent.mkdir(parents=True, exist_ok=True)
        Image.fromarray(blended).save(debug_png, format="PNG")

    return {"id": drawing_id, "width": w, "height": h, "regionCount": len(regions_out)}


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("source", type=Path)
    parser.add_argument("--id", required=True)
    parser.add_argument("--title", required=True)
    parser.add_argument("--out-line-art", type=Path, required=True)
    parser.add_argument("--out-json", type=Path, required=True)
    parser.add_argument("--line-art-rel", required=True)
    parser.add_argument("--debug-png", type=Path, default=None)
    args = parser.parse_args()

    result = import_raster_page(
        args.source,
        drawing_id=args.id,
        title=args.title,
        out_line_art_png=args.out_line_art,
        out_json=args.out_json,
        line_art_asset_rel=args.line_art_rel,
        debug_png=args.debug_png,
    )
    print(json.dumps(result))


if __name__ == "__main__":
    main()
