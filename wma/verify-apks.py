#!/usr/bin/env python3
"""Verify that the Android split APKs ship the WMA decoder and its notices."""

from pathlib import Path
import sys
from zipfile import ZipFile


directory = Path(sys.argv[1])
targets = {"arm64-v8a": (2, 183), "armeabi-v7a": (1, 40)}
expected_licenses = {
    "anhe-wma-NOTICE.md": "NOTICE.md",
    "anhe-wma-LGPL-3.0.txt": "LICENSE.LGPL-3.0",
    "anhe-wma-GPL-3.0.txt": "LICENSE.GPL-3.0",
}
source = Path(__file__).resolve().parent.parent / "native" / "wma"
seen = set()
for package in sorted(directory.glob("*.apk")):
    with ZipFile(package) as apk:
        libraries = [name for name in apk.namelist() if name.endswith("/libanhe_wma_jni.so")]
        if len(libraries) != 1:
            raise SystemExit(f"{package.name}: 缺少唯一的 WMA JNI 库")
        library = libraries[0]
        abi = library.split("/")[1]
        if abi not in targets or abi in seen:
            raise SystemExit(f"{package.name}: WMA 库架构缺失、重复或不受支持")
        with apk.open(library) as binary:
            header = binary.read(20)
        elf_class, elf_machine = targets[abi]
        if not (len(header) == 20 and header[:4] == b"\x7fELF" and header[4] == elf_class
                and header[5] == 1 and header[16:18] == b"\x03\x00"
                and int.from_bytes(header[18:20], "little") == elf_machine):
            raise SystemExit(f"{package.name}: WMA 库 ELF 与 APK 架构不一致")
        for member, original in expected_licenses.items():
            if apk.read(f"assets/licenses/{member}") != (source / original).read_bytes():
                raise SystemExit(f"{package.name}: WMA 许可声明不匹配")
        seen.add(abi)
        print(f"{package.name}: WMA JNI 库和许可声明通过校验")

if seen != targets.keys():
    raise SystemExit("未找到两个完整的 core ARM APK")
