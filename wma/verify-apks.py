#!/usr/bin/env python3
"""校验两个 ARM APK 的 WMA 库、许可及正式包的原生符号剥离。"""

import argparse
from pathlib import Path
import struct
from zipfile import ZipFile


def unstripped_sections(binary: bytes) -> list[str]:
    """只检查离线符号，保留 JNI 加载需要的 .dynsym / .dynstr。"""
    if len(binary) < 16 or binary[:4] != b"\x7fELF" or binary[5] != 1:
        raise ValueError("不是有效的小端 ELF")
    formats = {
        1: ("<16sHHIIIIIHHHHHH", "<IIIIIIIIII"),
        2: ("<16sHHIQQQIHHHHHH", "<IIQQQQIIQQ"),
    }
    if binary[4] not in formats:
        raise ValueError("ELF 位数无效")
    header_format, section_format = formats[binary[4]]
    if len(binary) < struct.calcsize(header_format):
        raise ValueError("ELF 头被截断")
    header = struct.unpack_from(header_format, binary)
    offset, entry_size, count, names_index = header[6], header[11], header[12], header[13]
    if not offset and not count:
        return []
    if (not count or entry_size < struct.calcsize(section_format)
            or names_index >= count or offset + entry_size * count > len(binary)):
        raise ValueError("ELF 节表无效")
    sections = [struct.unpack_from(section_format, binary, offset + i * entry_size)
                for i in range(count)]
    names_section = sections[names_index]
    names_start, names_size = names_section[4], names_section[5]
    if names_start + names_size > len(binary):
        raise ValueError("ELF 节名表被截断")
    names = binary[names_start:names_start + names_size]
    remaining = []
    for section in sections:
        name_offset = section[0]
        name_end = names.find(b"\x00", name_offset)
        if name_offset >= len(names) or name_end < 0:
            raise ValueError("ELF 节名无效")
        name = names[name_offset:name_end].decode("ascii")
        if name.startswith((".debug", ".zdebug")) or name in {".symtab", ".strtab"}:
            remaining.append(name)
    return remaining


parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("directory", type=Path)
parser.add_argument("--require-stripped", action="store_true", help="正式包必须剥离全部原生库的调试符号")
arguments = parser.parse_args()
directory = arguments.directory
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
        if arguments.require_stripped:
            for member in apk.namelist():
                if not member.startswith("lib/") or not member.endswith(".so"):
                    continue
                try:
                    remaining = unstripped_sections(apk.read(member))
                except (ValueError, UnicodeError) as error:
                    raise SystemExit(f"{package.name}: {member} 无法校验符号剥离：{error}") from error
                if remaining:
                    raise SystemExit(f"{package.name}: {member} 残留调试符号：{', '.join(remaining)}")
        for member, original in expected_licenses.items():
            if apk.read(f"assets/licenses/{member}") != (source / original).read_bytes():
                raise SystemExit(f"{package.name}: WMA 许可声明不匹配")
        seen.add(abi)
        print(f"{package.name}: WMA JNI 库和许可声明通过校验")
        if arguments.require_stripped:
            print(f"{package.name}: 全部原生库符号剥离通过校验")

if seen != targets.keys():
    raise SystemExit("未找到两个完整的 core ARM APK")
