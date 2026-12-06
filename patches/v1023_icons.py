#!/usr/bin/env python3
"""v10.23 Glass design, core icons: YouTube's own 24 dp icon set (yt_outline_* / yt_fill_* PNGs in every density, incl. the
"cairo" set) is replaced by Lucide line icons (patches/res/lucide, ISC) as vector drawables under the same resource names,
so every screen that uses them (nav bar, top bar, menus, player, settings) gets the same thin premium icon style.
Fill variants are replaced only for the navigation icons (their "active" look is now white + a dot); state icons like a
filled Like keep YouTube's filled drawable. Also adds ytultra_nav_* icons for the floating bar. Idempotent."""
import pathlib, re, sys, xml.etree.ElementTree as ET
d = pathlib.Path(sys.argv[1]); here = pathlib.Path(__file__).resolve().parent; L = here/"res/lucide"
res = d/"res"
mp = {}
for line in (here/"lucide_map.txt").read_text().splitlines():
    if line.strip() and not line.startswith("#"): k, v = line.split("="); mp[k.strip()] = v.strip()
NAV_FILL = {"home", "subscriptions", "youtube_shorts", "library", "add", "compass", "bell", "person", "chromecast"}
STROKE = 1.75

def f(x): return float(x)
def num(v): return ("%.3f" % v).rstrip("0").rstrip(".")
def svg_paths(name):
    root = ET.parse(L/(name+".svg")).getroot(); out = []
    for el in root.iter():
        t = el.tag.split("}")[-1]; a = el.attrib
        if t == "path": out.append(a["d"])
        elif t == "circle":
            cx, cy, r = f(a["cx"]), f(a["cy"]), f(a["r"])
            out.append(f"M{num(cx-r)},{num(cy)}a{num(r)},{num(r)} 0 1,0 {num(2*r)},0a{num(r)},{num(r)} 0 1,0 {num(-2*r)},0")
        elif t == "ellipse":
            cx, cy, rx, ry = f(a["cx"]), f(a["cy"]), f(a["rx"]), f(a["ry"])
            out.append(f"M{num(cx-rx)},{num(cy)}a{num(rx)},{num(ry)} 0 1,0 {num(2*rx)},0a{num(rx)},{num(ry)} 0 1,0 {num(-2*rx)},0")
        elif t == "line": out.append(f"M{a['x1']},{a['y1']}L{a['x2']},{a['y2']}")
        elif t in ("polyline", "polygon"):
            pts = re.findall(r"-?[\d.]+", a["points"]); pr = [f"{pts[i]},{pts[i+1]}" for i in range(0, len(pts), 2)]
            out.append("M" + "L".join(pr) + ("Z" if t == "polygon" else ""))
        elif t == "rect":
            x, y, w, h = f(a.get("x", 0)), f(a.get("y", 0)), f(a["width"]), f(a["height"]); rx = f(a.get("rx", a.get("ry", 0)))
            if rx <= 0: out.append(f"M{num(x)},{num(y)}h{num(w)}v{num(h)}h{num(-w)}Z")
            else:
                rx = min(rx, w/2, h/2)
                out.append(f"M{num(x+rx)},{num(y)}h{num(w-2*rx)}a{num(rx)},{num(rx)} 0 0 1 {num(rx)},{num(rx)}v{num(h-2*rx)}"
                           f"a{num(rx)},{num(rx)} 0 0 1 {num(-rx)},{num(rx)}h{num(-(w-2*rx))}a{num(rx)},{num(rx)} 0 0 1 {num(-rx)},{num(-rx)}"
                           f"v{num(-(h-2*rx))}a{num(rx)},{num(rx)} 0 0 1 {num(rx)},{num(-rx)}Z")
    return out

def vector(name, color, size=24, stroke=STROKE):
    ps = "".join(f'\n    <path android:pathData="{p}" android:fillColor="#00000000" android:strokeColor="{color}" android:strokeWidth="{stroke}" android:strokeLineCap="round" android:strokeLineJoin="round" />' for p in svg_paths(name))
    return (f'<?xml version="1.0" encoding="utf-8"?>\n<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="{size}dp" android:height="{size}dp" '
            f'android:viewportWidth="24" android:viewportHeight="24">{ps}\n</vector>\n')

pat = re.compile(r"^yt_(outline|fill)_(.+?)(_cairo)?_(black|white|grey600)_(\d+)$")
files = {}
for p in res.glob("drawable*/*"):
    m = pat.match(p.stem)
    if m and p.suffix in (".png", ".webp", ".xml"): files.setdefault(p.stem, []).append(p)
done = 0
for stem, paths in sorted(files.items()):
    kind, base, cairo, col, size = pat.match(stem).groups()
    if base not in mp or (kind == "fill" and base not in NAV_FILL): continue
    color = {"black": "#FF000000", "white": "#FFFFFFFF", "grey600": "#FF757575"}[col]
    for p in paths: p.unlink()
    (res/"drawable"/(stem+".xml")).write_text(vector(mp[base], color, int(size)), encoding="utf-8"); done += 1
for nav, luc in {"home": "house", "shorts": "zap", "create": "plus", "subscriptions": "monitor-play", "you": "user", "notifications": "bell"}.items():
    (res/"drawable"/f"ytultra_nav_{nav}.xml").write_text(vector(luc, "#FFFFFFFF", 24, 1.6), encoding="utf-8")
for nm, luc in {"back": "arrow-left", "bell": "bell", "search": "search", "share": "forward", "radio": "radio", "chevron_right": "chevron-right",
                "chevron_down": "chevron-down", "eye": "eye", "clock": "clock", "headphones": "headphones", "list": "list-video", "verified": "badge-check"}.items():
    (res/"drawable"/f"ytultra_ic_{nm}.xml").write_text(vector(luc, "#FFFFFFFF", 24, 1.75), encoding="utf-8")
# public.xml keeps the ids; a resource that changed from png to xml keeps its name, so nothing else to update.
print(f"v10.23 icons: {done} YouTube icons replaced by Lucide vectors, nav icons added")
