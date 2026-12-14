#!/usr/bin/env python3
"""v10.24: Transcript and Summary in every per-video ⋮ menu (feed, search, related, Shorts).

Usage: v1024_menu.py <smali root>   (the folder holding classes9/ and classes10/)

Edits, all safe to run twice:
  classes10/ajuq.smali  (the bottom-sheet menu builder)
    - bc(): after anddea's CustomActionsPatch.addFlyoutMenu(sheet, items), call
      paradox.dl.MenuHook.onMenu(sheet, items), which adds the two rows.
    - adds buildParadoxItem(avje, Object): a copy of anddea's buildFlyoutMenu that takes the
      label, icon and click action from MenuHook instead of a CustomAction enum value.
    - aQ(usa) (row click in list menus): MenuHook.onItemClick(row) first; when it is one of our
      rows, skip the row's YouTube command and only close the sheet.
  classes2/uve.smali  (crash fix)
    - a(): before throwing "Unable to find a default SSL provider", try
      paradox.dl.SslFix.fallback() (the platform's own TLS) and return it when there is one.
  classes9/ajwv.smali
    - next to anddea's onFlyoutMenuCreate(RecyclerView): MenuHook.onMenuView(view), which binds
      clicks for our rows in RecyclerView menus (the Shorts player menu).
"""
import re
import sys
from pathlib import Path

CA = "Lapp/morphe/extension/youtube/patches/shorts/CustomActionsPatch$CustomAction;"
HOOK = "Lparadox/dl/MenuHook;"


def patch_ajuq(p: Path) -> None:
    s = p.read_text(encoding="utf-8")

    # 1. onMenu right after anddea's addFlyoutMenu(Object, Object)
    if HOOK + "->onMenu(" not in s:
        m = re.search(r"\n(\s*)invoke-static \{(\w+), (\w+)\}, Lapp/morphe/extension/youtube/patches/shorts/"
                      r"CustomActionsPatch;->addFlyoutMenu\(Ljava/lang/Object;Ljava/lang/Object;\)V\n", s)
        assert m, "ajuq: addFlyoutMenu call not found"
        ind, a, b = m.group(1), m.group(2), m.group(3)
        s = s[:m.end()] + f"\n{ind}invoke-static {{{a}, {b}}}, {HOOK}->onMenu(Ljava/lang/Object;Ljava/lang/Object;)V\n" + s[m.end():]

    # 2. buildParadoxItem: copy of buildFlyoutMenu with the three CustomAction calls swapped
    if "buildParadoxItem(" not in s:
        start = s.index(f".method public final buildFlyoutMenu(Lavje;{CA})Lamty;")
        end = s.index(".end method", start) + len(".end method")
        m = s[start:end]
        m = m.replace(f"buildFlyoutMenu(Lavje;{CA})Lamty;", "buildParadoxItem(Lavje;Ljava/lang/Object;)Lamty;")
        swaps = {
            "getLabel()Ljava/lang/String;": "label(Ljava/lang/Object;)Ljava/lang/String;",
            "getDrawable()Landroid/graphics/drawable/Drawable;": "drawable(Ljava/lang/Object;)Landroid/graphics/drawable/Drawable;",
            "getOnClickActionWithFlyoutMenuDismiss()Ljava/lang/Runnable;": "action(Ljava/lang/Object;)Ljava/lang/Runnable;",
        }
        for old, new in swaps.items():
            before = f"invoke-virtual {{p2}}, {CA}->{old}"
            assert before in m, f"ajuq: {old} not found in buildFlyoutMenu"
            m = m.replace(before, f"invoke-static {{p2}}, {HOOK}->{new}")
        assert "CustomAction" not in m, "ajuq: buildFlyoutMenu uses CustomAction in a new way"
        s = s[:end] + "\n\n" + m + s[end:]

    # 3. aQ: our rows skip the YouTube command and just close the sheet
    if HOOK + "->onItemClick(" not in s:
        start = s.index(".method public final aQ(Lusa;)V")
        end = s.index(".end method", start)
        body = s[start:end]
        reg = re.search(r"\.registers (\d+)\n", body)
        assert reg and int(reg.group(1)) >= 3, "ajuq: aQ registers"
        # The label right before the sheet is closed (invoke-virtual {p0}, ...->bl()V).
        close = re.search(r"\n\s*(:\w+)\n(?:\s*:\w+\n)*\s*invoke-virtual \{p0\}, L\w+;->bl\(\)V", body)
        assert close, "ajuq: aQ close label not found"
        hook = (f"\n    invoke-static {{p1}}, {HOOK}->onItemClick(Ljava/lang/Object;)Z\n\n"
                f"    move-result v0\n\n    if-nez v0, {close.group(1)}\n")
        at = start + reg.end()
        s = s[:at] + hook + s[at:]

    p.write_text(s, encoding="utf-8")


def patch_ajwv(p: Path) -> None:
    s = p.read_text(encoding="utf-8")
    if HOOK + "->onMenuView(" in s:
        return
    m = re.search(r"\n(\s*)invoke-static(/range)? \{([^}]+)\}, Lapp/morphe/extension/youtube/patches/shorts/"
                  r"CustomActionsPatch;->onFlyoutMenuCreate\(Landroid/support/v7/widget/RecyclerView;\)V\n", s)
    assert m, "ajwv: onFlyoutMenuCreate call not found"
    ind, rng, regs = m.group(1), m.group(2) or "", m.group(3)
    s = s[:m.end()] + f"\n{ind}invoke-static{rng} {{{regs}}}, {HOOK}->onMenuView(Landroid/view/View;)V\n" + s[m.end():]
    p.write_text(s, encoding="utf-8")


def patch_uve(p: Path) -> None:
    s = p.read_text(encoding="utf-8")
    if "Lparadox/dl/SslFix;" in s:
        return
    start = s.index(".method private final a()Ljavax/net/ssl/SSLSocketFactory;")
    end = s.index(".end method", start)
    anchor = "    invoke-static {}, Ljava/security/Security;->getProviders()[Ljava/security/Provider;\n"
    at = s.index(anchor, start)
    assert at < end, "uve.a: getProviders not found"
    hook = ("    invoke-static {}, Lparadox/dl/SslFix;->fallback()Ljavax/net/ssl/SSLSocketFactory;\n\n"
            "    move-result-object v1\n\n    if-eqz v1, :paradox_no_ssl\n\n    return-object v1\n\n"
            "    :paradox_no_ssl\n")
    s = s[:at] + hook + s[at:]
    p.write_text(s, encoding="utf-8")


if __name__ == "__main__":
    root = Path(sys.argv[1])
    patch_ajuq(root / "classes10" / "ajuq.smali")
    patch_ajwv(root / "classes9" / "ajwv.smali")
    patch_uve(root / "classes2" / "uve.smali")
    print("v10.24: menu rows (ajuq, ajwv) and SSL crash fix (uve) patched")
