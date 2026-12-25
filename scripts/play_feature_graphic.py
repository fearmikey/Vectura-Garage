#!/usr/bin/env python3
"""Draw the Google Play feature graphic (1024x500) from the app icon and brand colors.

    python3 scripts/play_feature_graphic.py

Writes docs/play/feature-graphic.png (upload this one) and docs/play/feature-graphic.svg (an
editable copy with the icon embedded). Inputs are only files in this repository: the 512 px
store icon (fastlane/metadata/android/en-US/images/icon.png). Needs Pillow; text uses DejaVu
Sans Bold if installed (Linux default), else Pillow's built-in font.
"""
import base64
import io
import os
import sys

from PIL import Image, ImageDraw, ImageFilter, ImageFont

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ICON = os.path.join(ROOT, "fastlane/metadata/android/en-US/images/icon.png")
OUT_DIR = os.path.join(ROOT, "docs/play")
W, H = 1024, 500

# Brand colors, sampled from the launcher icon: navy tile, cyan-to-violet gauge.
NAVY_LEFT = (15, 22, 40)
NAVY_RIGHT = (28, 22, 62)
CYAN = (34, 211, 238)
VIOLET = (124, 92, 255)
WHITE = (255, 255, 255)
MUTED = (176, 186, 206)

TITLE = "Vectura Garage"
TAGLINE = "Your car's logbook"
FEATURES = "Maintenance · Fuel & EV charging · Costs · Trips"
FOOTER = "Free · Open source · No ads · Works offline"

FONT_CANDIDATES = [
    "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf",
    "/usr/share/fonts/TTF/DejaVuSans-Bold.ttf",
    "/usr/share/fonts/dejavu/DejaVuSans-Bold.ttf",
]
FONT_REGULAR = [p.replace("-Bold", "") for p in FONT_CANDIDATES]


def font(size, bold=True):
    for path in (FONT_CANDIDATES if bold else FONT_REGULAR):
        if os.path.exists(path):
            return ImageFont.truetype(path, size)
    return ImageFont.load_default(size)


def lerp(a, b, t):
    return tuple(round(x + (y - x) * t) for x, y in zip(a, b))


def background():
    img = Image.new("RGB", (W, H))
    px = img.load()
    for x in range(W):
        c = lerp(NAVY_LEFT, NAVY_RIGHT, x / (W - 1))
        for y in range(H):
            px[x, y] = c
    # Soft glows behind the icon, in the gauge's two end colors.
    glow = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(glow)
    d.ellipse((90, 70, 450, 430), fill=CYAN + (70,))
    d.ellipse((230, 40, 560, 370), fill=VIOLET + (60,))
    glow = glow.filter(ImageFilter.GaussianBlur(90))
    img.paste(glow, (0, 0), glow)
    return img


def text_gradient(draw_target, xy, text, fnt, c1, c2):
    """Text filled with a left-to-right gradient (cyan to violet), like the icon's gauge."""
    mask = Image.new("L", draw_target.size, 0)
    ImageDraw.Draw(mask).text(xy, text, font=fnt, fill=255)
    bbox = mask.getbbox()
    grad = Image.new("RGB", draw_target.size)
    gp = grad.load()
    x0, x1 = bbox[0], bbox[2]
    for x in range(bbox[0], bbox[2]):
        c = lerp(c1, c2, (x - x0) / max(1, x1 - x0))
        for y in range(bbox[1], bbox[3]):
            gp[x, y] = c
    draw_target.paste(grad, (0, 0), mask)


def main():
    icon = Image.open(ICON).convert("RGBA")
    img = background()
    size = 300
    ic = icon.resize((size, size), Image.Resampling.LANCZOS)
    # Rounded tile with a faint border so it reads on the dark background.
    m = Image.new("L", (size, size), 0)
    ImageDraw.Draw(m).rounded_rectangle((0, 0, size - 1, size - 1), radius=66, fill=255)
    ix, iy = 96, (H - size) // 2
    shadow = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    ImageDraw.Draw(shadow).rounded_rectangle((ix + 6, iy + 14, ix + size + 6, iy + size + 14), radius=66, fill=(0, 0, 0, 120))
    shadow = shadow.filter(ImageFilter.GaussianBlur(14))
    img.paste(shadow, (0, 0), shadow)
    img.paste(ic, (ix, iy), m)
    d = ImageDraw.Draw(img)
    d.rounded_rectangle((ix, iy, ix + size - 1, iy + size - 1), radius=66, outline=(70, 80, 110), width=2)

    tx = ix + size + 56
    d.text((tx, 138), TITLE, font=font(58), fill=WHITE)
    text_gradient(img, (tx, 214), TAGLINE, font(34), CYAN, VIOLET)
    d = ImageDraw.Draw(img)
    d.text((tx, 280), FEATURES, font=font(20, bold=False), fill=MUTED)
    d.text((tx, 318), FOOTER, font=font(20, bold=False), fill=MUTED)

    os.makedirs(OUT_DIR, exist_ok=True)
    png = os.path.join(OUT_DIR, "feature-graphic.png")
    img.save(png, optimize=True)

    buf = io.BytesIO()
    icon.save(buf, format="PNG")
    icon_b64 = base64.b64encode(buf.getvalue()).decode()
    svg = f"""<svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" width="{W}" height="{H}" viewBox="0 0 {W} {H}">
  <defs>
    <linearGradient id="bg" x1="0" x2="1" y1="0" y2="0">
      <stop offset="0" stop-color="rgb{NAVY_LEFT}"/><stop offset="1" stop-color="rgb{NAVY_RIGHT}"/>
    </linearGradient>
    <linearGradient id="tag" x1="0" x2="1" y1="0" y2="0">
      <stop offset="0" stop-color="rgb{CYAN}"/><stop offset="1" stop-color="rgb{VIOLET}"/>
    </linearGradient>
    <filter id="blur"><feGaussianBlur stdDeviation="60"/></filter>
    <clipPath id="tile"><rect x="{ix}" y="{iy}" width="{size}" height="{size}" rx="66"/></clipPath>
  </defs>
  <rect width="{W}" height="{H}" fill="url(#bg)"/>
  <circle cx="270" cy="250" r="180" fill="rgb{CYAN}" opacity="0.27" filter="url(#blur)"/>
  <circle cx="395" cy="205" r="165" fill="rgb{VIOLET}" opacity="0.23" filter="url(#blur)"/>
  <image x="{ix}" y="{iy}" width="{size}" height="{size}" clip-path="url(#tile)" xlink:href="data:image/png;base64,{icon_b64}"/>
  <rect x="{ix}" y="{iy}" width="{size}" height="{size}" rx="66" fill="none" stroke="#ffffff" stroke-opacity="0.16" stroke-width="2"/>
  <g font-family="DejaVu Sans, Roboto, Arial, sans-serif">
    <text x="{tx}" y="196" font-size="58" font-weight="bold" fill="#ffffff">{TITLE}</text>
    <text x="{tx}" y="252" font-size="34" font-weight="bold" fill="url(#tag)">{TAGLINE.replace("'", "&#8217;")}</text>
    <text x="{tx}" y="302" font-size="20" fill="rgb{MUTED}">{FEATURES.replace("&", "&amp;")}</text>
    <text x="{tx}" y="340" font-size="20" fill="rgb{MUTED}">{FOOTER}</text>
  </g>
</svg>
"""
    with open(os.path.join(OUT_DIR, "feature-graphic.svg"), "w") as f:
        f.write(svg)
    print("wrote", png, "and feature-graphic.svg")


if __name__ == "__main__":
    sys.exit(main())
