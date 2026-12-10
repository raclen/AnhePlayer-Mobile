#!/usr/bin/env bash
# SPDX-License-Identifier: LGPL-3.0-or-later
set -euo pipefail
here=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd -P)
root=${ANHE_WMA_BUILD_ROOT:-"$here/.build"}
target=${1:?需要提供已经构建的 WMA 目标}
lib="$root/$target/lib"
temp=$(mktemp -d "$root/smoke-$target.XXXXXX")
case "$target" in
    windows-x64)
        win() { cygpath -m "$1"; }
        export PATH="$(dirname -- "$(command -v cl.exe)"):$PATH"
        exe="$temp/wma-smoke.exe"
        MSYS2_ARG_CONV_EXCL='*' cl.exe /nologo /std:c11 /utf-8 /MD \
            "/I$(win "$here/include")" "/Fo$(win "$temp/smoke.obj")" "/Fe$(win "$exe")" \
            "$(win "$here/tests/smoke.c")" "$(win "$lib/anhe_wma.lib")" bcrypt.lib advapi32.lib
        "$exe" "$(win "$here/tests/fixtures")" "$(win "$temp")"
        ;;
    windows-gnu-x64|linux-x64|macos-arm64|macos-x64)
        cc=cc
        extra=(-lm)
        exe="$temp/wma-smoke"
        case "$target" in
            windows-gnu-x64) cc=gcc; exe+=.exe; extra+=(-lbcrypt -ladvapi32) ;;
            macos-arm64) extra+=(-arch arm64) ;;
            macos-x64) extra+=(-arch x86_64) ;;
        esac
        "$cc" -std=c11 -Wall -Wextra -Werror -I"$here/include" "$here/tests/smoke.c" \
            "$lib/libanhe_wma.a" "${extra[@]}" -o "$exe"
        if [[ $target == macos-arm64 && $(uname -m) != arm64 ]]; then
            printf '%s\n' '已链接 macOS arm64 验证程序，Intel 构建机不执行该程序。'
        else
            "$exe" "$here/tests/fixtures" "$temp"
        fi
        ;;
    *) printf '无法在宿主运行目标 %s\n' "$target" >&2; exit 2 ;;
esac
