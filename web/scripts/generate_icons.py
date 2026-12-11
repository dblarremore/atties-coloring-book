#!/usr/bin/env python3
"""Generates crisp anti-aliased PNG PWA icons for Attie's Coloring Book."""

from __future__ import annotations

import math
from pathlib import Path
from PIL import Image, ImageDraw

ICONS_DIR = Path(__file__).resolve().parent.parent / "icons"
ICONS_DIR.mkdir(parents=True, exist_ok=True)


def draw_star(draw: ImageDraw.ImageDraw, cx: float, cy: float, outer_r: float, inner_r: float, fill: str, outline: str, width: int) -> None:
    pts = []
    for i in range(8):
        angle = -math.pi / 2 + i * (math.pi / 4)
        r = outer_r if i % 2 == 0 else inner_r
        pts.append((cx + math.cos(angle) * r, cy + math.sin(angle) * r))
    draw.polygon(pts, fill=fill, outline=outline, width=width)


def render_master_icon(size: int = 1024) -> Image.Image:
    img = Image.new("RGBA", (size, size), (103, 80, 164, 255))
    draw = ImageDraw.Draw(img)

    # Subtle diagonal purple gradient
    for y in range(size):
        t = y / (size - 1)
        r = int(123 + (83 - 123) * t)
        g = int(97 + (59 - 97) * t)
        b = int(196 + (146 - 196) * t)
        draw.line([(0, y), (size, y)], fill=(r, g, b, 255))

    s = size / 512.0

    # Storybook cream page
    draw.rounded_rectangle(
        [76 * s, 88 * s, 436 * s, 424 * s],
        radius=44 * s,
        fill="#FFFDF8",
        outline="#2D2A32",
        width=int(14 * s),
    )

    # Rainbow arcs
    rainbow = [
        (120, "#FF4D5A", 26),
        (92, "#FFD447", 24),
        (64, "#44C767", 22),
        (36, "#3C8DFF", 20),
    ]
    cx, cy = 256 * s, 286 * s
    for radius, color, width in rainbow:
        r = radius * s
        draw.arc(
            [cx - r, cy - r, cx + r, cy + r],
            start=180,
            end=360,
            fill=color,
            width=int(width * s),
        )

    # Fluffy clouds
    clouds = [
        (144, 298, 30),
        (176, 296, 24),
        (368, 298, 30),
        (336, 296, 24),
    ]
    for x, y, r in clouds:
        draw.ellipse(
            [(x - r) * s, (y - r) * s, (x + r) * s, (y + r) * s],
            fill="#FFFFFF",
            outline="#2D2A32",
            width=int(10 * s),
        )

    # Playful orange crayon across lower right
    angle = math.radians(-32)
    ca, sa = math.cos(angle), math.sin(angle)
    tx, ty = 275 * s, 342 * s

    def rot(x: float, y: float) -> tuple[float, float]:
        return (tx + (x * ca - y * sa) * s, ty + (x * sa + y * ca) * s)

    body_pts = [rot(-110, -22), rot(70, -22), rot(70, 22), rot(-110, 22)]
    stripe_pts = [rot(-78, -22), rot(-54, -22), rot(-54, 22), rot(-78, 22)]
    tip_pts = [rot(70, -22), rot(118, 0), rot(70, 22)]
    lead_pts = [rot(102, -7), rot(118, 0), rot(102, 7)]

    draw.polygon(body_pts, fill="#FF8A3D", outline="#2D2A32", width=int(10 * s))
    draw.polygon(stripe_pts, fill="#FFD447", outline="#2D2A32", width=int(8 * s))
    draw.polygon(tip_pts, fill="#FFE0B2", outline="#2D2A32", width=int(10 * s))
    draw.polygon(lead_pts, fill="#3C8DFF")

    # Sparkle stars
    draw_star(draw, 148 * s, 158 * s, 26 * s, 10 * s, "#FFD447", "#2D2A32", int(5 * s))
    draw_star(draw, 376 * s, 154 * s, 19 * s, 7.5 * s, "#FFD447", "#2D2A32", int(4 * s))

    return img


def main() -> None:
    master = render_master_icon(1024)
    specs = [
        ("apple-touch-icon.png", 180),
        ("icon-192.png", 192),
        ("icon-512.png", 512),
    ]
    for filename, target_size in specs:
        out_path = ICONS_DIR / filename
        resized = master.resize((target_size, target_size), Image.Resampling.LANCZOS)
        resized.save(out_path, format="PNG", optimize=True)
        print(f"Generated web/icons/{filename} ({target_size}x{target_size}, {out_path.stat().st_size} bytes)")


if __name__ == "__main__":
    main()
