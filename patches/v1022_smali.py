#!/usr/bin/env python3
"""v10.22 smali edit (on a baksmali'd classes12 of the anddea-patched app, or of a built YouTube Ultra):
   ShortsRepeatStatePatch.changeShortsRepeatBehavior first asks paradox.dl.Ultra.holdShort(); while the Shorts comments
   (or any engagement panel) are open it answers REPEAT, so Auto scroll no longer moves to the next Short and closes the
   comments when a Short ends. Idempotent."""
import pathlib, sys
d = pathlib.Path(sys.argv[1])
f = d / "app/morphe/extension/youtube/patches/shorts/ShortsRepeatStatePatch.smali"
s = f.read_text(encoding="utf-8")
if "Lparadox/dl/Ultra;->holdShort()Z" in s: print("v10.22 smali: already applied"); sys.exit(0)
head = ".method public static changeShortsRepeatBehavior(Ljava/lang/Enum;)Ljava/lang/Enum;"
i = s.index(head); j = s.index(".end annotation", i) + len(".end annotation")
LB = "Lapp/morphe/extension/youtube/patches/shorts/ShortsRepeatStatePatch$ShortsLoopBehavior;"
hook = f"""

    invoke-static {{}}, Lparadox/dl/Ultra;->holdShort()Z
    move-result v0
    if-eqz v0, :ytultra_go
    sget-object v0, {LB}->REPEAT:{LB}
    invoke-static {{v0}}, {LB}->-$$Nest$fgetytEnumValue({LB})Ljava/lang/Enum;
    move-result-object v0
    if-eqz v0, :ytultra_go
    return-object v0
    :ytultra_go
"""
import re
m = re.search(r"\.(locals|registers) (\d+)", s[i:j]); assert m, "unexpected method header"
assert int(m.group(2)) - (1 if m.group(1) == "registers" else 0) >= 1, "no free register"
assert f"{LB}->-$$Nest$fgetytEnumValue({LB})Ljava/lang/Enum;" in s, "enum accessor not found"
s = s[:j] + hook + s[j:]
f.write_text(s, encoding="utf-8"); print("v10.22 smali: Shorts hold while comments are open")
