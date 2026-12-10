/* SPDX-License-Identifier: LGPL-3.0-or-later */
#ifndef ANHE_WMA_H
#define ANHE_WMA_H

#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

enum {
    ANHE_WMA_OK = 0,
    ANHE_WMA_INVALID = 1,
    ANHE_WMA_UNSUPPORTED = 2,
    ANHE_WMA_PROTECTED = 3,
    ANHE_WMA_IO = 4,
    ANHE_WMA_TOO_LARGE = 5,
    ANHE_WMA_CANCELLED = 6,
};

enum { ANHE_WMA_FLAC = 1, ANHE_WMA_WAV = 2 };
enum { ANHE_WMAV1 = 1, ANHE_WMAV2 = 2, ANHE_WMAPRO = 3, ANHE_WMALOSSLESS = 4 };

typedef struct {
    int64_t duration_ms;
    int32_t sample_rate;
    int32_t channels;
    int32_t bits_per_sample;
    int32_t codec;
    char title[512];
    char artist[512];
    char album[512];
} AnheWmaInfo;

typedef int32_t (*AnheWmaCancel)(void *);

/* 路径是 UTF-8 本地文件名；未提供的数值字段为 0。 */
int32_t anhe_wma_probe(const char *input, AnheWmaInfo *out);

/* output 必须是调用方专用且尚不存在的暂存文件；失败时不留下输出。 */
int32_t anhe_wma_prepare(const char *input, const char *output, int32_t kind,
                         int64_t max_output_bytes, AnheWmaCancel should_cancel,
                         void *opaque, AnheWmaInfo *out);

#ifdef __cplusplus
}
#endif
#endif
