#!/usr/bin/env python3
"""v10.23 "Glass" design resources on an `apktool d -s` tree (a fresh build or an already-built YouTube Ultra APK). Idempotent.
   - Settings -> YouTube Ultra gets a "Design" section (Glass design, Glass cards in feeds): copies patches/res/xml/ytultra_prefs.xml.
   - AMOLED black: the dark theme's base colours (used before the theme setting is read, and by the "stock" dark theme)
     become pure black, with raised surfaces (menus, sheets, chips) a soft near-black so they still read as layers."""
import pathlib, re, shutil, sys
d = pathlib.Path(sys.argv[1]); here = pathlib.Path(__file__).resolve().parent
shutil.copy(here/"res/xml/ytultra_prefs.xml", d/"res/xml/ytultra_prefs.xml")
AMOLED = {
    "morphe_runtime_dark_theme_black0": "#ff161618",               # raised: menus, chips, sheets
    "morphe_runtime_dark_theme_black0_opacity60": "#99161618",
    "morphe_runtime_dark_theme_black1": "#ff000000",
    "morphe_runtime_dark_theme_black1_opacity95": "#f2000000",
    "morphe_runtime_dark_theme_black1_opacity98": "#fa000000",
    "morphe_runtime_dark_theme_black2": "#ff0b0b0c",
    "morphe_runtime_dark_theme_black3": "#ff000000",
    "morphe_runtime_dark_theme_black4": "#ff000000",
    "morphe_runtime_dark_theme_status_bar_background_dark": "#ff000000",
    "morphe_runtime_dark_theme_material_grey_900": "#ff0b0b0c",
}
f = d/"res/values/colors.xml"; s = f.read_text(encoding="utf-8"); n = 0
for k, v in AMOLED.items():
    s, c = re.subn(r'(<color name="%s">)[^<]*(</color>)' % re.escape(k), r"\g<1>%s\g<2>" % v, s); n += c
if n == 0: raise SystemExit("no dark theme colours found in " + str(f))
f.write_text(s, encoding="utf-8")
# No blue anywhere in the interface: every blue colour value becomes a neutral grey of the same lightness
# (links, call-to-action text, progress, selection). Logos and illustrations (drawables) keep their own colours.
import colorsys
def neutral(m):
    h = m.group(1); a = h[:-6] if len(h) == 8 else ""; rgb = h[-6:]
    r, g, b = [int(rgb[i:i+2], 16)/255 for i in (0, 2, 4)]
    hh, l, sat = colorsys.rgb_to_hls(r, g, b)
    if not (0.5 <= hh <= 0.72 and sat > 0.3): return m.group(0)
    y = 0.2126*r + 0.7152*g + 0.0722*b; y = min(1.0, y*1.25) if y > 0.45 else y   # light accents read as soft white on black
    v = "%02x" % round(y*255); return "#" + a + v*3
blue = 0
for cf in list((d/"res").glob("values*/colors.xml")) + list((d/"res").glob("color*/*.xml")):
    t = cf.read_text(encoding="utf-8"); t2 = re.sub(r"#([0-9a-fA-F]{8}|[0-9a-fA-F]{6})\b", neutral, t)
    if t2 != t: blue += sum(1 for _ in re.finditer(r"#([0-9a-fA-F]{8}|[0-9a-fA-F]{6})\b", t)) - 0; cf.write_text(t2, encoding="utf-8")
# Softer, rounder surfaces (sheets, dialogs, menus, miniplayer), as in the concept.
DIMENS = {"bottom_sheet_rounded_corners": "24.0dp", "contextual_sheet_corner_radius": "24.0dp", "reel_bottomsheet_corner_radius": "24.0dp",
          "reels_bottom_sheet_rounded_corner_radius": "24.0dp", "modern_dialog_background_radius": "28.0dp", "google_dialog_corner_radius": "24.0dp",
          "gm3_dialog_corner_size": "24.0dp", "abc_dialog_corner_radius_material": "24.0dp", "miniplayer_corner_radius": "16.0dp",
          "google_card_corner_radius": "18.0dp", "cardview_default_radius": "16.0dp", "button_corner_radius": "22.0dp"}
f = d/"res/values/dimens.xml"; t = f.read_text(encoding="utf-8"); nd = 0
for k, v in DIMENS.items(): t, c = re.subn(r'(<dimen name="%s">)[^<]*(</dimen>)' % re.escape(k), r"\g<1>%s\g<2>" % v, t); nd += c
f.write_text(t, encoding="utf-8")
# The Glass channel screen.
mf = d/"AndroidManifest.xml"; m = mf.read_text(encoding="utf-8")
if "paradox.ui.ChannelActivity" not in m:
    m = m.replace("</application>", '        <activity android:exported="false" android:label="Channel" android:name="paradox.ui.ChannelActivity" android:theme="@android:style/Theme.Material.NoActionBar" android:configChanges="orientation|screenSize|screenLayout|smallestScreenSize|keyboardHidden"/>\n    </application>', 1)
    mf.write_text(m, encoding="utf-8")
# App icon (v10.23): the Paradox play-button artwork as an adaptive icon (black background, artwork inside the safe zone),
# used by the app and by every launcher alias (Morphe's icon choices), so the same icon shows whichever alias is active.
L = here/"res/launcher"
for dn in ("mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi"):
    md = d/"res"/f"mipmap-{dn}"; md.mkdir(exist_ok=True)
    shutil.copy(L/f"fg_{dn}.png", md/"ytultra_launcher_fg.png"); shutil.copy(L/f"legacy_{dn}.png", md/"ytultra_launcher_legacy.png")
(d/"res/mipmap-anydpi").mkdir(exist_ok=True)
(d/"res/mipmap-anydpi/ytultra_launcher.xml").write_text('<?xml version="1.0" encoding="utf-8"?>\n<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">\n'
    '    <background android:drawable="@color/yt_black_pure" />\n    <foreground android:drawable="@mipmap/ytultra_launcher_fg" />\n'
    '    <monochrome android:drawable="@mipmap/ytultra_launcher_fg" />\n</adaptive-icon>\n', encoding="utf-8")
m = mf.read_text(encoding="utf-8")
m = re.sub(r'android:(icon|roundIcon)="@mipmap/(ic_launcher[a-z_]*|morphe_launcher[a-z_0-9]*)"', r'android:\1="@mipmap/ytultra_launcher"', m)
mf.write_text(m, encoding="utf-8")
assert 'ytultra_glass_ui' in (d/"res/xml/ytultra_prefs.xml").read_text(encoding="utf-8")
print(f"v10.23 resources: Design settings, AMOLED colours ({n}), no-blue palette, {nd} rounder surfaces, channel screen")
