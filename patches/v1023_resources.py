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
assert 'ytultra_glass_ui' in (d/"res/xml/ytultra_prefs.xml").read_text(encoding="utf-8")
print(f"v10.23 resources: Design settings, AMOLED colours ({n} set)")
