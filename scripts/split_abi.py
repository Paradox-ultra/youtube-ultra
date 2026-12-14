"""Split a universal APK into one APK per CPU type (v10.24).

    python3 split_abi.py in.apk out-dir name-prefix

writes <prefix>_arm64-v8a.apk (64-bit phones) and <prefix>_armeabi-v7a.apk (32-bit phones), each
holding only its own lib/<abi>/ folder. Every other entry is copied as it is, with the same
compression, so the output only needs zipalign and signing.
"""
import copy
import os
import sys
import zipfile

ABIS = ("arm64-v8a", "armeabi-v7a")


def split(src: str, out_dir: str, prefix: str) -> list:
    made = []
    with zipfile.ZipFile(src) as zin:
        for keep in ABIS:
            dst = os.path.join(out_dir, f"{prefix}_{keep}.apk")
            with zipfile.ZipFile(dst, "w") as zout:
                for info in zin.infolist():
                    parts = info.filename.split("/")
                    if parts[0] == "lib" and len(parts) > 2 and parts[1] != keep:
                        continue
                    if info.filename.startswith("META-INF/") and info.filename.upper().endswith((".SF", ".RSA", ".EC", ".MF")):
                        continue  # never carry an old signature over
                    data = zin.read(info)  # read first: writestr() rewrites the ZipInfo it is given
                    zout.writestr(copy.copy(info), data, compress_type=info.compress_type)
            made.append(dst)
            print("wrote", dst)
    return made


if __name__ == "__main__":
    split(sys.argv[1], sys.argv[2], sys.argv[3])
