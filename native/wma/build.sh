#!/usr/bin/env bash
# SPDX-License-Identifier: LGPL-3.0-or-later
set -euo pipefail

here=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd -P)
work_root=${ANHE_WMA_BUILD_ROOT:-"$here/.build"}
version=8.1.4
sha256=8155bdaf6640bfcec206d543a152832d1737a225eb64edf7d9e4f912f0f04bac
archive_name=ffmpeg-$version.tar.xz

fail() { printf 'WMA: %s\n' "$*" >&2; exit 1; }
sha() {
    if command -v sha256sum >/dev/null 2>&1; then
        sha256sum "$@" | cut -d ' ' -f 1
    else
        shasum -a 256 "$@" | cut -d ' ' -f 1
    fi
}

target=${1:-}
case "$target" in
    source|windows-x64|windows-gnu-x64|linux-x64|macos-arm64|macos-x64|android-arm64-v8a|android-armeabi-v7a|ios-arm64|ios-simulator-arm64|ios-simulator-x64) ;;
    *) fail '用法：bash native/wma/build.sh <windows-x64|linux-x64|macos-arm64|android-arm64-v8a|android-armeabi-v7a|ios-arm64|ios-simulator-arm64|source> [输出路径]' ;;
esac
mkdir -p -- "$work_root/downloads"
work_root=$(cd -- "$work_root" && pwd -P)
archive="$work_root/downloads/$archive_name"
if [[ ! -f "$archive" ]]; then
    part=$(mktemp "$work_root/downloads/$archive_name.XXXXXX")
    trap 'rm -f -- "$part"' EXIT
    if [[ -n ${ANHE_WMA_FFMPEG_ARCHIVE:-} ]]; then
        cp -- "$ANHE_WMA_FFMPEG_ARCHIVE" "$part"
    else
        curl --fail --location --silent --show-error --retry 3 --connect-timeout 15 --max-time 180 \
            --proto '=https' --proto-redir '=https' "https://ffmpeg.org/releases/$archive_name" -o "$part"
    fi
    [[ $(sha "$part") == "$sha256" ]] || fail 'FFmpeg 源码 SHA-256 不匹配'
    mv -f -- "$part" "$archive"
    trap - EXIT
fi
[[ $(sha "$archive") == "$sha256" ]] || fail '缓存的 FFmpeg 源码 SHA-256 不匹配'

if [[ $target == source ]]; then
    destination=${2:-"$work_root/anhe-wma-source-ffmpeg-$version.tar.xz"}
    mkdir -p -- "$(dirname -- "$destination")"
    tar -cJf "$destination" -C "$here" build.sh smoke.sh NOTICE.md LICENSE.LGPL-3.0 LICENSE.GPL-3.0 include src tests \
        -C "$work_root/downloads" "$archive_name"
    printf '%s\n' "$destination"
    exit 0
fi

prefix=${2:-"$work_root/$target"}
mkdir -p -- "$prefix/lib"
prefix=$(cd -- "$prefix" && pwd -P)
jobs=${ANHE_WMA_JOBS:-$(getconf _NPROCESSORS_ONLN 2>/dev/null || echo 4)}
[[ $jobs =~ ^[1-9][0-9]*$ ]] || fail '无效的并行构建数量'
if (( jobs > 8 )); then jobs=8; fi
cc=cc
ar=ar
ranlib=ranlib
extra=()
flags=()
ldflags=()
# Android 的播放缓存只输出 WAV，其他平台继续支持 FLAC 转码。
muxers=flac,wav
encoders=flac,pcm_s16le,pcm_s24le
msvc=0
apple=0
filename=libanhe_wma.a

case "$target" in
    windows-x64)
        msvc=1
        filename=anhe_wma.lib
        # MSYS2 自带的 link.exe 是文件工具，不是 MSVC linker。
        vcdir=$(dirname -- "$(command -v cl.exe || fail '需要 MSVC x64 开发环境')")
        export PATH="$vcdir:$PATH"
        [[ -x "$vcdir/link.exe" && -x "$vcdir/lib.exe" ]] || fail '找不到 MSVC link.exe/lib.exe'
        extra+=(--toolchain=msvc --arch=x86_64 --target-os=win32 --disable-pthreads --enable-w32threads)
        ;;
    windows-gnu-x64)
        # 仅用于验证共用 C 组件，不是桌面安装包的 ABI。
        cc=gcc
        extra+=(--target-os=mingw32 --arch=x86_64 --cc=gcc --ar=ar --nm=nm --ranlib=ranlib
            --disable-pthreads --enable-w32threads)
        ;;
    linux-x64)
        [[ $(uname -m) == x86_64 ]] || fail 'Linux 需要 x86_64 构建机'
        extra+=(--arch=x86_64 --enable-pic)
        flags+=(-fPIC)
        ;;
    macos-*|ios-*)
        apple=1
        case "$target" in
            macos-arm64) sdk=macosx; cpu=arm64; triple=arm64-apple-macos13.0 ;;
            macos-x64) sdk=macosx; cpu=x86_64; triple=x86_64-apple-macos13.0 ;;
            ios-arm64) sdk=iphoneos; cpu=arm64; triple=arm64-apple-ios16.0 ;;
            ios-simulator-arm64) sdk=iphonesimulator; cpu=arm64; triple=arm64-apple-ios16.0-simulator ;;
            ios-simulator-x64) sdk=iphonesimulator; cpu=x86_64; triple=x86_64-apple-ios16.0-simulator ;;
        esac
        cc=$(xcrun --sdk "$sdk" --find clang)
        sdk_path=$(xcrun --sdk "$sdk" --show-sdk-path)
        extra+=(--enable-cross-compile --target-os=darwin --arch="$cpu" --cc="$cc" --sysroot="$sdk_path" --enable-pic)
        flags+=(-target "$triple" -isysroot "$sdk_path" -fPIC)
        ldflags+=(-target "$triple" -isysroot "$sdk_path")
        ;;
    android-*)
        muxers=wav
        encoders=pcm_s16le,pcm_s24le
        ndk=${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-}}
        if [[ -z "$ndk" && -n ${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}} ]]; then
            ndk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}/ndk/29.0.13113456"
        fi
        [[ -d "$ndk" ]] || fail '需要 Android NDK 29.0.13113456（ANDROID_NDK_HOME）'
        case "$(uname -s)" in
            Linux) host=linux-x86_64 ;;
            Darwin) host=darwin-x86_64 ;;
            *) fail 'Android 原生组件由 Linux/macOS CI 构建' ;;
        esac
        tools="$ndk/toolchains/llvm/prebuilt/$host/bin"
        cc="$tools/clang"
        ar="$tools/llvm-ar"
        ranlib="$tools/llvm-ranlib"
        [[ -x "$cc" ]] || fail '找不到 NDK clang'
        case "$target" in
            android-arm64-v8a) cpu=aarch64; triple=aarch64-linux-android24 ;;
            android-armeabi-v7a) cpu=arm; triple=armv7a-linux-androideabi24 ;;
        esac
        extra+=(--enable-cross-compile --target-os=android --arch="$cpu" --cc="$cc"
            --ar="$ar" --nm="$tools/llvm-nm" --ranlib="$ranlib" --strip="$tools/llvm-strip" --enable-pic)
        flags+=("--target=$triple" -fPIC)
        ldflags+=("--target=$triple")
        ;;
esac

# 每次用独立的 work 目录配置，避免不同目标或并行任务共享 configure 状态。
build=$(mktemp -d "$work_root/work-$target.XXXXXX")
mkdir -p -- "$build/ffmpeg"
tar -xf "$archive" -C "$build/ffmpeg" --strip-components=1
(
    cd -- "$build/ffmpeg"
    ./configure --enable-version3 --disable-gpl --disable-nonfree \
        --disable-programs --disable-doc --disable-autodetect --disable-everything \
        --disable-network --disable-asm --disable-debug --enable-small --enable-static --disable-shared \
        --disable-avdevice --disable-avfilter --disable-swscale \
        --enable-avcodec --enable-avformat --enable-swresample --enable-avutil \
        --enable-demuxer=asf --enable-decoder=wmav1,wmav2,wmapro,wmalossless \
        --enable-muxer="$muxers" --enable-encoder="$encoders" \
        --extra-cflags="${flags[*]}" --extra-ldflags="${ldflags[*]}" "${extra[@]}"
    make -j "$jobs" libavformat/libavformat.a libavcodec/libavcodec.a \
        libswresample/libswresample.a libavutil/libavutil.a
)

libs=()
for module in avformat avcodec swresample avutil; do
    libs+=("$build/ffmpeg/lib$module/lib$module.a")
done
record="$build/$filename"
if (( msvc )); then
    win() { cygpath -m "$1"; }
    MSYS2_ARG_CONV_EXCL='*' cl.exe /nologo /c /std:c11 /O2 /MD /utf-8 \
        "/I$(win "$here/include")" "/I$(win "$build/ffmpeg")" \
        "/Fo$(win "$build/anhe_wma.obj")" "$(win "$here/src/anhe_wma.c")"
    link_libs=()
    for library in "${libs[@]}"; do link_libs+=("$(win "$library")"); done
    MSYS2_ARG_CONV_EXCL='*' lib.exe /NOLOGO "/OUT:$(win "$record")" \
        "$(win "$build/anhe_wma.obj")" "${link_libs[@]}"
else
    "$cc" -std=c11 -Wall -Wextra -Werror -Os "${flags[@]}" -I"$here/include" \
        -I"$build/ffmpeg" -c "$here/src/anhe_wma.c" -o "$build/anhe_wma.o"
    if (( apple )); then
        xcrun libtool -static -o "$record" "$build/anhe_wma.o" "${libs[@]}"
    else
        (
            cd -- "$build"
            # MRI 的 ADDLIB 保留归档成员，不解包到共享目录覆盖同名 .o。
            printf '%s\n' "CREATE $filename" 'ADDMOD anhe_wma.o' \
                'ADDLIB ffmpeg/libavformat/libavformat.a' 'ADDLIB ffmpeg/libavcodec/libavcodec.a' \
                'ADDLIB ffmpeg/libswresample/libswresample.a' 'ADDLIB ffmpeg/libavutil/libavutil.a' 'SAVE' 'END' |
                "$ar" -M
            "$ranlib" "$filename"
        )
    fi
fi

[[ -s "$record" ]] || fail '未生成 WMA 静态库'
mv -f -- "$record" "$prefix/lib/$filename"
printf 'WMA %s (%s): %s\n' "$version" "$target" "$prefix/lib/$filename"
