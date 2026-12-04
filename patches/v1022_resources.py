#!/usr/bin/env python3
"""v10.22 resource fixes on an `apktool d -s` tree (works on a fresh build and on an already-built YouTube Ultra APK):
   - Settings -> "YouTube Ultra" row uses YouTube's own row layout (preference_with_icon) and reserved icon space in the
     current (cairo) settings screen, so it lines up with every other row instead of sitting further right.
   - New 24 dp outline icon for that row (patches/res/drawable/ytultra_settings_key_icon.xml)."""
import pathlib, re, shutil, sys
d = pathlib.Path(sys.argv[1]); here = pathlib.Path(__file__).resolve().parent
shutil.copy(here/"res/drawable/ytultra_settings_key_icon.xml", d/"res/drawable/ytultra_settings_key_icon.xml")
f = d/"res/xml/settings_fragment_cairo.xml"; s = f.read_text(encoding="utf-8")
m = re.search(r'<Preference\b[^>]*android:key="ytultra_settings_key"[^>]*>', s)
if not m: raise SystemExit("YouTube Ultra settings entry not found in " + str(f))
tag = m.group(0)
if 'android:layout=' not in tag:
    new = tag.replace('<Preference ', '<Preference android:layout="@layout/preference_with_icon" app:iconSpaceReserved="true" ', 1)
    s = s[:m.start()] + new + s[m.end():]
    if 'xmlns:app=' not in s: raise SystemExit("no app namespace in " + str(f))
    f.write_text(s, encoding="utf-8")
print("v10.22 resources: settings row aligned, new icon")
