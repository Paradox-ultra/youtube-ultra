#!/usr/bin/env python3
"""v10.23 smali edit (on a baksmali'd classes2 of the anddea-patched app, or of a built YouTube Ultra), Glass design:
   DefaultTabsBar.drawChild (the tab strips of channel pages, You, Subscriptions...) first asks
   paradox.ui.Glass.tabDot(canvas, rect, paint); when the Glass design is on it draws a small dot under the current tab
   instead of YouTube's full-width underline. Idempotent."""
import pathlib, sys
d = pathlib.Path(sys.argv[1])
f = d / "com/google/android/libraries/youtube/rendering/ui/tabs/DefaultTabsBar.smali"
s = f.read_text(encoding="utf-8")
if "Lparadox/ui/Glass;->tabDot" in s: print("v10.23 smali: already applied"); sys.exit(0)
C = "Lcom/google/android/libraries/youtube/rendering/ui/tabs/DefaultTabsBar;"
i = s.index(".method protected final drawChild(Landroid/graphics/Canvas;Landroid/view/View;J)Z")
e = s.index(".end method", i)
anchor = "invoke-direct {p4, p1, v0, p2, v2}, Landroid/graphics/RectF;-><init>(FFFF)V"
k = s.index(anchor, i); assert k < e, "RectF of the underline not found in drawChild"
assert f"iget-object p2, p0, {C}->m:Landroid/graphics/Paint;" in s[k:e], "underline paint field m not found"
hook = f"""

    iget-object p1, p0, {C}->m:Landroid/graphics/Paint;
    invoke-static {{v1, p4, p1}}, Lparadox/ui/Glass;->tabDot(Landroid/graphics/Canvas;Landroid/graphics/RectF;Landroid/graphics/Paint;)Z
    move-result p1
    if-eqz p1, :ytultra_tabs_default
    return p3
    :ytultra_tabs_default
"""
k += len(anchor)
s = s[:k] + hook + s[k:]
f.write_text(s, encoding="utf-8"); print("v10.23 smali: tab strips draw a dot instead of the underline")
