#!/usr/bin/env python3
"""v10.23 smali edit (on a baksmali'd classes12 of the anddea-patched app, or of a built YouTube Ultra):
   the theme patch's runtime "Dark theme" setting (morphe_dark_theme) defaults to "amoled_black" (#000000) instead of
   "stock" (YouTube's grey #0F0F0F), so the whole app is pitch black without touching settings. Choosing another dark
   theme in Settings still works. Idempotent."""
import pathlib, re, sys
f = pathlib.Path(sys.argv[1]) / "app/morphe/extension/youtube/settings/Settings.smali"
s = f.read_text(encoding="utf-8")
pat = re.compile(r'(const-string (v\d+), "morphe_dark_theme"\n(?:[^\n]*\n){0,3}?\s*const-string v\d+, )"(stock|amoled_black)"')
m = pat.search(s)
if not m: raise SystemExit("morphe_dark_theme default not found in " + str(f))
if m.group(3) == "amoled_black": print("v10.23 smali: already applied"); sys.exit(0)
s = s[:m.start()] + m.group(1) + '"amoled_black"' + s[m.end():]
f.write_text(s, encoding="utf-8"); print("v10.23 smali: dark theme defaults to AMOLED black")
