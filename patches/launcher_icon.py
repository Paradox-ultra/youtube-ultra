#!/usr/bin/env python3
"""App icon (v10.26, back to the v10.23 icon): the Paradox play-button artwork (patches/res/launcher/icon.jpg, white
   grungy play button on black) as an adaptive icon on black, drawn with Pillow at build time, plus plain PNGs for older
   launchers, and pointed at by every launcher entry in the manifest.  Usage: launcher_icon.py <decoded app dir>"""
import pathlib, re, sys
from PIL import Image

HERE = pathlib.Path(__file__).resolve().parent


def apply(d):
    d = pathlib.Path(d)
    # The artwork is white on black: its brightness becomes the alpha of a white layer, cropped to the artwork.
    src = Image.open(HERE / "res/launcher/icon.jpg").convert("L")
    logo = src.crop(src.point(lambda v: 255 if v > 60 else 0).getbbox()); lw0, lh0 = logo.size

    def art(canvas, frac):
        s = canvas * frac / max(lw0, lh0); w, h = round(lw0 * s), round(lh0 * s)
        a = Image.new("RGBA", (w, h), (255, 255, 255, 0)); a.putalpha(logo.resize((w, h), Image.LANCZOS))
        c = Image.new("RGBA", (canvas, canvas), (0, 0, 0, 0)); c.paste(a, ((canvas - w) // 2, (canvas - h) // 2), a)
        return c

    for dn, px in (("mdpi", 48), ("hdpi", 72), ("xhdpi", 96), ("xxhdpi", 144), ("xxxhdpi", 192)):
        md = d / "res" / f"mipmap-{dn}"; md.mkdir(exist_ok=True)
        art(px * 108 // 48, 0.56).save(md / "ytultra_launcher_fg.png")          # 108 dp layer, artwork inside the 66 dp safe zone
        legacy = Image.new("RGBA", (px, px), (0, 0, 0, 255)); legacy.alpha_composite(art(px, 0.72))
        legacy.convert("RGB").save(md / "ytultra_launcher.png")                 # launchers without adaptive icons
    ad = d / "res/mipmap-anydpi-v26"; ad.mkdir(exist_ok=True)
    (ad / "ytultra_launcher.xml").write_text(
        '<?xml version="1.0" encoding="utf-8"?>\n<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">\n'
        '    <background android:drawable="@android:color/black" />\n    <foreground android:drawable="@mipmap/ytultra_launcher_fg" />\n'
        '    <monochrome android:drawable="@mipmap/ytultra_launcher_fg" />\n</adaptive-icon>\n', encoding="utf-8")
    mf = d / "AndroidManifest.xml"; m = mf.read_text(encoding="utf-8")
    m, ni = re.subn(r'android:(icon|roundIcon)="@mipmap/(?!ytultra_launcher")[^"]+"', r'android:\1="@mipmap/ytultra_launcher"', m)
    if ni == 0 and '@mipmap/ytultra_launcher"' not in m: raise SystemExit("no launcher icon found in the manifest")
    mf.write_text(m, encoding="utf-8")
    return ni


if __name__ == "__main__":
    print(f"app icon on {apply(sys.argv[1])} manifest entries")
