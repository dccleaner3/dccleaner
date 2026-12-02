#!/usr/bin/env python3
"""Build every app-icon asset in the repo from the two masters next to this file.
full.png: 1024 opaque icon (bg + key). foreground.png: 1024 same key on transparent bg, same position."""
import io, os, struct, subprocess, sys, shutil
from PIL import Image, ImageDraw

# Run from anywhere: python3 design/app-icon/build.py  (needs Pillow; macOS iconutil for .icns)
S = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.abspath(os.path.join(S, "..", ".."))  # repo root
FULL = Image.open(os.path.join(S, "full.png")).convert("RGB")
FG = Image.open(os.path.join(S, "foreground.png")).convert("RGBA")

# Clean the generated alpha: key body is ~253 (should be opaque), faint haze < 8 should be gone.
FG.putalpha(FG.split()[3].point(lambda v: 0 if v < 8 else (255 if v > 240 else v)))

def save(img, rel, **kw):
    p = os.path.join(OUT, rel)
    os.makedirs(os.path.dirname(p), exist_ok=True)
    img.save(p, **kw)

def rounded(img, radius_ratio):
    n = img.size[0]
    m = Image.new("L", (n * 4, n * 4), 0)
    ImageDraw.Draw(m).rounded_rectangle((0, 0, n * 4 - 1, n * 4 - 1), radius=int(n * 4 * radius_ratio), fill=255)
    out = img.convert("RGBA")
    out.putalpha(m.resize((n, n), Image.LANCZOS))
    return out

def circle(img):
    n = img.size[0]
    m = Image.new("L", (n * 4, n * 4), 0)
    ImageDraw.Draw(m).ellipse((0, 0, n * 4 - 1, n * 4 - 1), fill=255)
    out = img.convert("RGBA")
    out.putalpha(m.resize((n, n), Image.LANCZOS))
    return out

def sz(img, n, zoom=True):
    if zoom and n <= 24:  # tiny sizes: zoom in so the key (and its X) fills more of the square
        img = img.crop((150, 150, 874, 874))
    return img.resize((n, n), Image.LANCZOS)

# --- Android (minSdk 26: adaptive icon is what launchers use; legacy files kept in sync) ---
DENS = {"mdpi": 1, "hdpi": 1.5, "xhdpi": 2, "xxhdpi": 3, "xxxhdpi": 4}
for d, k in DENS.items():
    leg = int(48 * k)
    save(sz(FULL, leg), f"app/src/main/res/mipmap-{d}/ic_launcher.webp", lossless=True)
    save(circle(sz(FULL, leg)), f"app/src/main/res/mipmap-{d}/ic_launcher_round.webp", lossless=True)
    canvas = int(108 * k)
    inner = int(round(72 * k))  # the 1024 master maps to the visible 72dp of the 108dp layer
    layer = Image.new("RGBA", (canvas, canvas), (0, 0, 0, 0))
    off = (canvas - inner) // 2
    layer.alpha_composite(sz(FG, inner), (off, off))
    save(layer, f"app/src/main/res/mipmap-{d}/ic_launcher_foreground.webp", lossless=True)
save(sz(FULL, 512).convert("RGBA"), "app/src/main/ic_launcher-playstore.png")

# Background layer colours sampled along the master's diagonal (visible area = 18..90dp).
samp = [FULL.getpixel((int(1023 * t), int(1023 * t))) for t in (0.02, 0.5, 0.98)]
hexc = ["#FF%02X%02X%02X" % c for c in samp]
xml = f'''<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:aapt="http://schemas.android.com/aapt"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
    <path android:pathData="M0,0h108v108h-108z">
        <aapt:attr name="android:fillColor">
            <gradient
                android:type="linear"
                android:startX="18"
                android:startY="18"
                android:endX="90"
                android:endY="90"
                android:startColor="{hexc[0]}"
                android:centerColor="{hexc[1]}"
                android:endColor="{hexc[2]}"/>
        </aapt:attr>
    </path>
</vector>
'''
p = os.path.join(OUT, "app/src/main/res/drawable/ic_launcher_background.xml")
os.makedirs(os.path.dirname(p), exist_ok=True)
open(p, "w").write(xml)

# --- Desktop: window icon + Windows ICO (rounded square, same as before) ---
R = 0.225
save(rounded(sz(FULL, 192), R), "composeApp/src/desktopMain/resources/icons/app.png")
ico_imgs = [rounded(sz(FULL, n), R) for n in (16, 24, 32, 48, 64, 128, 256)]
# Write ICO with PNG-encoded entries (supported since Vista).
blobs = []
for im in ico_imgs:
    b = io.BytesIO(); im.save(b, "PNG"); blobs.append(b.getvalue())
hdr = struct.pack("<HHH", 0, 1, len(blobs))
offset = 6 + 16 * len(blobs)
ents = b""
for im, b in zip(ico_imgs, blobs):
    n = im.size[0]
    ents += struct.pack("<BBBBHHII", n % 256, n % 256, 0, 0, 1, 32, len(b), offset)
    offset += len(b)
p = os.path.join(OUT, "composeApp/src/desktopMain/resources/icons/app.ico")
open(p, "wb").write(hdr + ents + b"".join(blobs))

# --- Help site (docs/): browser tab icon + iOS home-screen icon (iOS rounds it itself, so opaque square) ---
save(rounded(sz(FULL, 32, zoom=False), R), "docs/assets/favicon-32.png")
save(sz(FULL, 180), "docs/assets/apple-touch-icon.png")

# --- macOS: 824px plate on a 1024 canvas (Apple template), corner radius ~185 ---
plate = rounded(sz(FULL, 824), 185 / 824)
mac = Image.new("RGBA", (1024, 1024), (0, 0, 0, 0))
mac.alpha_composite(plate, (100, 100))
import tempfile
iconset = os.path.join(tempfile.mkdtemp(), "app.iconset")
os.makedirs(iconset)
for base in (16, 32, 128, 256, 512):
    sz(mac, base, zoom=False).save(os.path.join(iconset, f"icon_{base}x{base}.png"))
    sz(mac, base * 2, zoom=False).save(os.path.join(iconset, f"icon_{base}x{base}@2x.png"))
icns = os.path.join(OUT, "composeApp/src/desktopMain/resources/icons/app.icns")
subprocess.run(["iconutil", "-c", "icns", iconset, "-o", icns], check=True)

print("built into", OUT, "bg colours", hexc)
