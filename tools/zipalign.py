#!/usr/bin/env python3
"""极简 zipalign：把未压缩条目（STORED）对齐到 4 字节边界。

系统自带的 aapt1 生成 APK 后，classes.dex 等条目可能未对齐；
apksigner 的 v2 签名要求先对齐再签，所以这里重写一遍 zip。
"""
import struct
import sys
import zipfile

ALIGN = 4
PAD_ID = 0xD935


def chunk_for_pad(pad):
    """额外字段：id 0xD935，长度 pad-4（pad 至少 4）。"""
    if pad == 0:
        return b""
    body = b"\x00" * (pad - 4)
    return struct.pack("<HH", PAD_ID, len(body)) + body


def main(src, dst):
    with zipfile.ZipFile(src) as zin, zipfile.ZipFile(dst, "w") as zout:
        for info in zin.infolist():
            data = zin.read(info.filename)
            zi = zipfile.ZipInfo(info.filename, date_time=info.date_time)
            zi.compress_type = info.compress_type
            zi.external_attr = info.external_attr
            zi.internal_attr = info.internal_attr
            zi.create_system = info.create_system

            extra = b""
            if info.compress_type == zipfile.ZIP_STORED:
                base = zout.fp.tell() + 30 + len(info.filename.encode("utf-8"))
                pad = (-(base + ALIGN)) % ALIGN
                extra = chunk_for_pad(pad + ALIGN if pad else 0)
            zi.extra = extra
            zout.writestr(zi, data)
    print("aligned ->", dst)


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
