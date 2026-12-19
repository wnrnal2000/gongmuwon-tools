#!/usr/bin/env python3
"""Generate the app icon assets for 공무원 실무 도구함.

Outputs:
  assets/icon.png             512x512  Toss-blue gradient rounded square + white briefcase/toolbox symbol
  assets/icon_foreground.png  512x512  white symbol on transparent (adaptive icon foreground, safe-zone scaled)
"""
from __future__ import annotations

from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw

S = 512          # final icon size (px)
SS = 4           # supersampling factor for anti-aliased shapes
W = S * SS

ROOT = Path(__file__).resolve().parent.parent
ASSETS = ROOT / "assets"
ASSETS.mkdir(parents=True, exist_ok=True)

# Toss blue palette (#2563EB -> #1D4ED8)
C1 = (0x25, 0x63, 0xEB)
C2 = (0x1D, 0x4E, 0xD8)
WHITE = (255, 255, 255, 255)


def gradient(size: int) -> Image.Image:
    """Diagonal blue gradient with a subtle highlight in the upper-left."""
    y, x = np.mgrid[0:size, 0:size].astype(np.float32)
    t = (x + y) / (2.0 * (size - 1))
    arr = np.zeros((size, size, 3), dtype=np.float32)
    for i in range(3):
        arr[..., i] = C1[i] + (C2[i] - C1[i]) * t
    # soft glow near top-left for depth
    cx, cy = size * 0.28, size * 0.20
    d = np.sqrt((x - cx) ** 2 + (y - cy) ** 2) / (size * 0.72)
    glow = np.clip(1.0 - d, 0.0, 1.0) ** 2 * 0.12
    arr = arr + (255.0 - arr) * glow[..., None]
    return Image.fromarray(np.clip(arr, 0, 255).astype(np.uint8), "RGB")


def draw_symbol(scale: float = 1.0, cx: float = 256.0, cy: float = 249.0) -> Image.Image:
    """White briefcase / toolbox symbol on a transparent 512x512 canvas.

    Geometry is authored in 512-space and mapped through (scale, cx, cy).
    """
    layer = Image.new("RGBA", (W, W), (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)

    def tx(v: float) -> float:
        return (cx + (v - 256.0) * scale) * SS

    def ty(v: float) -> float:
        return (cy + (v - 249.0) * scale) * SS

    def box(x0, y0, x1, y1):
        return (tx(x0), ty(y0), tx(x1), ty(y1))

    def rad(r: float) -> int:
        return max(1, int(round(r * scale * SS)))

    def width(w: float) -> int:
        return max(1, int(round(w * scale * SS)))

    # --- handle (upside-down U behind the body) ---
    d.rounded_rectangle(box(200, 124, 312, 236), radius=rad(56),
                        outline=WHITE, width=width(24))

    # --- briefcase body ---
    d.rounded_rectangle(box(112, 186, 400, 372), radius=rad(34), fill=WHITE)

    # --- lid seam: punch a transparent band right through the body ---
    d.rectangle(box(100, 246, 412, 262), fill=(0, 0, 0, 0))

    # --- clasp (bridges the seam) ---
    d.rounded_rectangle(box(228, 220, 284, 288), radius=rad(14), fill=WHITE)
    # clasp slot (punched out so the blue background shows through)
    d.rounded_rectangle(box(245, 241, 267, 267), radius=rad(5), fill=(0, 0, 0, 0))

    return layer.resize((S, S), Image.LANCZOS)


def rounded_mask(radius: int) -> Image.Image:
    mask = Image.new("L", (W, W), 0)
    ImageDraw.Draw(mask).rounded_rectangle((0, 0, W - 1, W - 1), radius=radius * SS, fill=255)
    return mask.resize((S, S), Image.LANCZOS)


def main() -> None:
    # 1) full launcher icon: gradient rounded square + symbol
    bg = gradient(S).convert("RGBA")
    bg.putalpha(rounded_mask(116))
    icon = Image.alpha_composite(bg, draw_symbol(1.0, 256.0, 249.0))
    icon.save(ASSETS / "icon.png")

    # 2) adaptive-icon foreground: symbol only, shrunk into the 66/108 safe zone (transparent bg)
    fg = draw_symbol(0.70, 256.0, 256.0)
    fg.save(ASSETS / "icon_foreground.png")

    print("wrote", ASSETS / "icon.png", icon.size)
    print("wrote", ASSETS / "icon_foreground.png", fg.size)


if __name__ == "__main__":
    main()
