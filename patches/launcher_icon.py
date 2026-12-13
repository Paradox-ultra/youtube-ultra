#!/usr/bin/env python3
"""App icon (v10.24): a black rounded play-button badge with a white play triangle, on white.
   Drawn with Pillow (no source picture), as an adaptive icon (white background, black badge foreground,
   badge-with-triangle-cut-out monochrome layer for themed icons) plus plain PNGs for older launchers, and
   pointed at by every launcher entry in the manifest.  Usage: launcher_icon.py <decoded app dir>"""
import pathlib, re, sys
from PIL import Image, ImageDraw

SS = 4                     # supersampling for smooth edges
RATIO = 1.42               # badge width / height
RADIUS = 0.22              # corner radius, as a fraction of the badge height
TRI = (0.37, 0.25, 0.69, 0.49, 0.37, 0.73)   # play triangle (x, y fractions of the badge): top-left, tip, bottom-left


def badge(w, triangle_fill):
    """RGBA badge of width w: black rounded rectangle; the triangle is drawn in triangle_fill (RGBA)."""
    W, H = w * SS, round(w / RATIO) * SS
    im = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    g = ImageDraw.Draw(im)
    g.rounded_rectangle((0, 0, W - 1, H - 1), radius=round(H * RADIUS), fill=(0, 0, 0, 255))
    g.polygon([(TRI[i] * W, TRI[i + 1] * H) for i in (0, 2, 4)], fill=triangle_fill)
    return im.resize((w, H // SS), Image.LANCZOS)


def layer(canvas, frac, triangle_fill, monochrome=False):
    """Square transparent canvas with the badge centred, frac of the canvas wide."""
    b = badge(round(canvas * frac), triangle_fill)
    if monochrome:   # themed icons only use the alpha: white badge, triangle cut out
        a = b.getchannel("A"); b = Image.new("RGBA", b.size, (255, 255, 255, 0)); b.putalpha(a)
    c = Image.new("RGBA", (canvas, canvas), (0, 0, 0, 0))
    c.alpha_composite(b, ((canvas - b.width) // 2, (canvas - b.height) // 2))
    return c


def apply(d):
    d = pathlib.Path(d)
    for dn, px in (("mdpi", 48), ("hdpi", 72), ("xhdpi", 96), ("xxhdpi", 144), ("xxxhdpi", 192)):
        md = d / "res" / f"mipmap-{dn}"; md.mkdir(exist_ok=True)
        fg = px * 108 // 48                                                       # 108 dp adaptive layer
        layer(fg, 0.56, (255, 255, 255, 255)).save(md / "ytultra_launcher_fg.png", optimize=True)   # inside the 66 dp safe zone
        layer(fg, 0.56, (0, 0, 0, 0), monochrome=True).save(md / "ytultra_launcher_mono.png", optimize=True)
        legacy = Image.new("RGBA", (px, px), (255, 255, 255, 255))
        legacy.alpha_composite(layer(px, 0.62, (255, 255, 255, 255)))
        legacy.convert("RGB").save(md / "ytultra_launcher.png", optimize=True)      # launchers without adaptive icons
    ad = d / "res/mipmap-anydpi-v26"; ad.mkdir(exist_ok=True)
    (ad / "ytultra_launcher.xml").write_text(
        '<?xml version="1.0" encoding="utf-8"?>\n<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">\n'
        '    <background android:drawable="@android:color/white" />\n    <foreground android:drawable="@mipmap/ytultra_launcher_fg" />\n'
        '    <monochrome android:drawable="@mipmap/ytultra_launcher_mono" />\n</adaptive-icon>\n', encoding="utf-8")
    mf = d / "AndroidManifest.xml"; m = mf.read_text(encoding="utf-8")
    m, ni = re.subn(r'android:(icon|roundIcon)="@mipmap/(?!ytultra_launcher")[^"]+"', r'android:\1="@mipmap/ytultra_launcher"', m)
    if ni == 0 and '@mipmap/ytultra_launcher"' not in m: raise SystemExit("no launcher icon found in the manifest")
    mf.write_text(m, encoding="utf-8")
    return ni


if __name__ == "__main__":
    print(f"app icon on {apply(sys.argv[1])} manifest entries")
