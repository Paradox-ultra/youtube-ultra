#!/usr/bin/env python3
"""v10.23 resources on an `apktool d -s` tree (a fresh build or an already-built YouTube Ultra APK). Idempotent.
   - Pitch black: the dark theme's grey backgrounds and surfaces (feed, top/bottom bars, menus, sheets, dialogs,
     settings) become pure black #000000. Only near-black neutral greys whose name says black/dark are touched, and
     each keeps its own alpha, so text, icons, dividers and the light theme are unchanged.
   - App icon: the Paradox play-button artwork (patches/res/launcher/icon.jpg) as an adaptive icon on black, with a plain
     PNG fallback, used by the app and by every launcher alias in the manifest."""
import pathlib, re, sys
d = pathlib.Path(sys.argv[1]); here = pathlib.Path(__file__).resolve().parent

# ---------------------------------------------------------------- pitch black
# The theme patch's own dark colours, named explicitly so a renamed base fails loudly instead of staying grey.
NAMED = ["morphe_runtime_dark_theme_black0", "morphe_runtime_dark_theme_black0_opacity60", "morphe_runtime_dark_theme_black1",
         "morphe_runtime_dark_theme_black1_opacity95", "morphe_runtime_dark_theme_black1_opacity98", "morphe_runtime_dark_theme_black2",
         "morphe_runtime_dark_theme_black3", "morphe_runtime_dark_theme_black4", "morphe_runtime_dark_theme_status_bar_background_dark",
         "morphe_runtime_dark_theme_material_grey_900"]
def near_black(rgb):
    r, g, b = (int(rgb[i:i+2], 16) for i in (0, 2, 4))
    return max(r, g, b) <= 0x33 and max(r, g, b) - min(r, g, b) <= 0x0c
def blacken(m):
    name, val = m.group(2), m.group(3)
    h = val[1:]; a, rgb = (h[:2], h[2:]) if len(h) == 8 else ("ff", h)
    if name in NAMED or (re.search(r"black|dark", name) and near_black(rgb) and rgb != "000000"):
        return f"{m.group(1)}#{a}000000{m.group(4)}"
    return m.group(0)
col = re.compile(r'(<color name="([^"]+)">)(#[0-9a-fA-F]{6}(?:[0-9a-fA-F]{2})?)(</color>)')
total = 0; named = 0
for cf in sorted((d/"res").glob("values*/colors.xml")):
    s = cf.read_text(encoding="utf-8"); n = col.sub(blacken, s)
    named += sum(1 for k in NAMED if re.search(r'<color name="%s">#(?:ff)?000000<' % k, n, re.I))
    if n != s: total += sum(1 for a, b in zip(col.finditer(s), col.finditer(n)) if a.group(0) != b.group(0)); cf.write_text(n, encoding="utf-8")
if named == 0: raise SystemExit("dark theme colours (morphe_runtime_dark_theme_*) not found in res/values*/colors.xml")

# ---------------------------------------------------------------- app icon
# Drawn here from patches/res/launcher/icon.jpg (white artwork on black) with Pillow: the artwork becomes white on a
# transparent layer (its brightness is the alpha), sized into the adaptive icon's safe zone.
from PIL import Image
src = Image.open(here/"res/launcher/icon.jpg").convert("L")
logo = src.crop(src.point(lambda v: 255 if v > 60 else 0).getbbox()); lw0, lh0 = logo.size
def art(canvas, frac):
    s = canvas*frac/max(lw0, lh0); w, h = round(lw0*s), round(lh0*s)
    a = Image.new("RGBA", (w, h), (255, 255, 255, 0)); a.putalpha(logo.resize((w, h), Image.LANCZOS))
    c = Image.new("RGBA", (canvas, canvas), (0, 0, 0, 0)); c.paste(a, ((canvas-w)//2, (canvas-h)//2), a); return c
for dn, px in (("mdpi", 48), ("hdpi", 72), ("xhdpi", 96), ("xxhdpi", 144), ("xxxhdpi", 192)):
    md = d/"res"/f"mipmap-{dn}"; md.mkdir(exist_ok=True)
    art(px*108//48, 0.56).save(md/"ytultra_launcher_fg.png", optimize=True)        # 108 dp layer, artwork inside the 66 dp safe zone
    legacy = Image.new("RGBA", (px, px), (0, 0, 0, 255)); legacy.alpha_composite(art(px, 0.72))
    legacy.convert("RGB").save(md/"ytultra_launcher.png", optimize=True)            # launchers without adaptive icons
ad = d/"res/mipmap-anydpi-v26"; ad.mkdir(exist_ok=True)
(ad/"ytultra_launcher.xml").write_text('<?xml version="1.0" encoding="utf-8"?>\n<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">\n'
    '    <background android:drawable="@android:color/black" />\n    <foreground android:drawable="@mipmap/ytultra_launcher_fg" />\n'
    '    <monochrome android:drawable="@mipmap/ytultra_launcher_fg" />\n</adaptive-icon>\n', encoding="utf-8")
mf = d/"AndroidManifest.xml"; m = mf.read_text(encoding="utf-8")
m, ni = re.subn(r'android:(icon|roundIcon)="@mipmap/(?!ytultra_launcher")[^"]+"', r'android:\1="@mipmap/ytultra_launcher"', m)
if ni == 0 and '@mipmap/ytultra_launcher"' not in m: raise SystemExit("no launcher icon found in the manifest")
mf.write_text(m, encoding="utf-8")
print(f"v10.23 resources: pitch black ({total} colours, {named} theme colours), app icon on {ni} manifest entries")
