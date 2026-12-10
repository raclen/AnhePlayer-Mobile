/* SPDX-License-Identifier: LGPL-3.0-or-later */
#include "anhe_wma.h"
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

static void expect(int condition, const char *action)
{
    if (!condition) {
        fprintf(stderr, "WMA 验证失败：%s\n", action);
        exit(1);
    }
}

static void expect_result(int actual, int expected, const char *action)
{
    if (actual != expected) {
        fprintf(stderr, "WMA 验证失败：%s，预期 %d，实际 %d\n", action, expected, actual);
        exit(1);
    }
}

static void expect_magic(const char *path, const char *magic)
{
    char buffer[4];
    FILE *file = fopen(path, "rb");
    expect(file != NULL, "打开已提交的测试音频");
    expect(fread(buffer, 1, sizeof(buffer), file) == sizeof(buffer), "读取音频签名");
    fclose(file);
    expect(memcmp(buffer, magic, sizeof(buffer)) == 0, "音频签名正确");
}

static uint32_t little_endian_32(const unsigned char *bytes)
{
    return (uint32_t)bytes[0] | (uint32_t)bytes[1] << 8 |
           (uint32_t)bytes[2] << 16 | (uint32_t)bytes[3] << 24;
}

static void check_output_audio(const char *path, int kind, const AnheWmaInfo *source, int check_lossless)
{
    FILE *file = fopen(path, "rb");
    expect(file != NULL, "打开转换输出检查声道和位深");
    int expected_channels = source->channels > 2 ? 2 : source->channels;
    unsigned char bytes[42];
    if (kind == ANHE_WMA_FLAC) {
        expect(fread(bytes, 1, sizeof(bytes), file) == sizeof(bytes), "读取 FLAC STREAMINFO");
        expect((bytes[4] & 0x7f) == 0 &&
               ((bytes[18] << 12) | (bytes[19] << 4) | (bytes[20] >> 4)) == source->sample_rate &&
               1 + ((bytes[20] >> 1) & 7) == expected_channels, "FLAC 采样率及声道数");
        if (check_lossless)
            expect(1 + (((bytes[20] & 1) << 4) | (bytes[21] >> 4)) == 24,
                   "FLAC 保留 24 位精度");
    } else {
        expect(fseek(file, 12, SEEK_SET) == 0, "读取 WAV 子区块");
        int has_format = 0, has_audio = 0;
        while (fread(bytes, 1, 8, file) == 8) {
            uint32_t length = little_endian_32(bytes + 4);
            expect(length < 64 * 1024 * 1024, "WAV 长度已经写回正确值");
            if (!memcmp(bytes, "fmt ", 4)) {
                expect(length >= 16 && length <= sizeof(bytes), "WAV fmt 长度有效");
                expect(fread(bytes, 1, length, file) == length, "读取 WAV fmt");
                expect(bytes[2] + (bytes[3] << 8) == expected_channels &&
                       little_endian_32(bytes + 4) == (uint32_t)source->sample_rate, "WAV 采样率及声道数");
                if (check_lossless)
                    expect(bytes[14] == 24 && bytes[15] == 0, "PCM 保留 24 位精度");
                has_format = 1;
                length &= 1;
            } else if (!memcmp(bytes, "data", 4)) {
                expect(length > 0, "WAV 不为空");
                if (check_lossless) {
                    /* 与 72000 帧原始 24 位双声道 PCM 逐字节核验。 */
                    expect(length == 432000, "保留所有无损样本");
                    uint64_t hash = UINT64_C(14695981039346656037);
                    for (uint32_t i = 0; i < length; ++i) {
                        int byte = fgetc(file);
                        expect(byte != EOF, "WAV 不截断");
                        hash = (hash ^ (uint8_t)byte) * UINT64_C(1099511628211);
                    }
                    expect(hash == UINT64_C(0xf89eb1d5087181d1), "PCM 位模式和原音一致");
                }
                has_audio = 1;
                break;
            } else {
                length += length & 1;
            }
            expect(fseek(file, (long)length, SEEK_CUR) == 0, "跳过下一 WAV 区块");
        }
        expect(has_format && has_audio, "WAV 格式和样本区块齐全");
    }
    fclose(file);
}

static int32_t cancel_after_output_open(void *opaque)
{
    FILE *file = fopen((const char *)opaque, "rb");
    if (!file)
        return 0;
    fclose(file);
    return 1;
}

static void expect_absent(const char *output)
{
    FILE *file = fopen(output, "rb");
    int absent = file == NULL;
    if (file)
        fclose(file);
    expect(absent, "未留下半成品");
}

static void path_join(char out[2048], const char *parent, const char *name)
{
    int count = snprintf(out, 2048, "%s/%s", parent, name);
    expect(count > 0 && count < 2048, "测试文件路径有效");
}

static void check_formats(const char *input, const char *dir, int codec, int check_lossless)
{
    char output[2048];
    AnheWmaInfo info;
    expect_result(anhe_wma_probe(input, &info), ANHE_WMA_OK, input);
    expect(info.codec == codec && info.duration_ms > 0 && info.sample_rate > 0 && info.channels > 0,
           "输出原编码、时长、采样率和声道数");
    if (codec <= ANHE_WMAV2)
        expect(strcmp(info.title, "WMA 试音") == 0 && strcmp(info.artist, "AnhePlayer") == 0 &&
               strcmp(info.album, "Fixtures") == 0, "保留 ASF UTF-8 标签");
    for (int kind = ANHE_WMA_FLAC; kind <= ANHE_WMA_WAV; ++kind) {
        path_join(output, dir, kind == ANHE_WMA_FLAC ? "output.flac" : "output.wav");
        expect_result(anhe_wma_prepare(input, output, kind, 64 * 1024 * 1024, NULL, NULL, &info),
                      ANHE_WMA_OK, output);
        expect(info.duration_ms > 0, "输出实际解码时长");
        expect_magic(output, kind == ANHE_WMA_FLAC ? "fLaC" : "RIFF");
        check_output_audio(output, kind, &info, check_lossless);
        expect_result(anhe_wma_prepare(input, output, kind, 64 * 1024 * 1024, NULL, NULL, NULL),
                      ANHE_WMA_IO, "不覆盖现有文件");
        expect_magic(output, kind == ANHE_WMA_FLAC ? "fLaC" : "RIFF");
        expect(remove(output) == 0, "清理本次测试输出");
    }
}

static void check_failures(const char *input, const char *dir)
{
    AnheWmaInfo info;
    char output[2048], bad[2048];
    path_join(output, dir, "temporary.part");
    path_join(bad, dir, "bad.wma");
    expect_result(anhe_wma_prepare(input, output, ANHE_WMA_WAV, 1024, NULL, NULL, NULL),
                  ANHE_WMA_TOO_LARGE, "输出超过磁盘限额");
    expect_absent(output);
    expect_result(anhe_wma_prepare(input, output, ANHE_WMA_FLAC, 1024 * 1024,
                                   cancel_after_output_open, output, NULL),
                  ANHE_WMA_CANCELLED, "输出已打开后取消");
    expect_absent(output);

    FILE *file = fopen(bad, "wb");
    expect(file != NULL, "建立拒绝样本");
    static const char playlist[] = "#EXTM3U\nhttps://fixture.invalid/file.wma\n";
    expect(fwrite(playlist, 1, sizeof(playlist), file) == sizeof(playlist), "写入伪装扩展名");
    fclose(file);
    expect_result(anhe_wma_probe(bad, &info), ANHE_WMA_INVALID, "扩展名正确但内容不是 ASF");
    expect_result(anhe_wma_prepare(bad, output, ANHE_WMA_FLAC, 1024 * 1024, NULL, NULL, NULL),
                  ANHE_WMA_INVALID, "不尝试打开播放列表引用");
    expect_absent(output);

    FILE *original = fopen(input, "rb");
    expect(original != NULL && fseek(original, 0, SEEK_END) == 0, "读取合成测试输入大小");
    long length = ftell(original);
    expect(length > 1024 && length < 1024 * 1024, "合成测试输入为小文件");
    rewind(original);
    unsigned char *bytes = malloc((size_t)length);
    expect(bytes != NULL && fread(bytes, 1, (size_t)length, original) == (size_t)length,
           "读取合成测试输入");
    fclose(original);
    file = fopen(bad, "wb");
    expect(file != NULL && fwrite(bytes, 1, (size_t)length - 100, file) == (size_t)length - 100,
           "生成截断 ASF");
    fclose(file);
    expect_result(anhe_wma_prepare(bad, output, ANHE_WMA_WAV, 1024 * 1024, NULL, NULL, NULL),
                  ANHE_WMA_INVALID, "拒绝截断 ASF");
    expect_absent(output);

    /* 只标记一个 ASF 对象为已加密，不包含真实密钥或受保护内容。 */
    static const unsigned char encryption[16] = {0xfb,0xb3,0x11,0x22,0x23,0xbd,0xd2,0x11,
                                                 0xb4,0xb7,0x00,0xa0,0xc9,0x55,0xfc,0x6e};
    memcpy(bytes + 30, encryption, sizeof(encryption));
    file = fopen(bad, "wb");
    expect(file != NULL && fwrite(bytes, 1, (size_t)length, file) == (size_t)length, "写 DRM 头部样本");
    fclose(file);
    free(bytes);
    expect_result(anhe_wma_probe(bad, &info), ANHE_WMA_PROTECTED, "探测阶段拒绝 DRM");
    expect_result(anhe_wma_prepare(bad, output, ANHE_WMA_FLAC, 1024 * 1024, NULL, NULL, NULL),
                  ANHE_WMA_PROTECTED, "转换阶段拒绝 DRM");
    expect_absent(output);
    expect(remove(bad) == 0, "清理本次异常样本");
}

int main(int argc, char **argv)
{
    if (argc == 5 && !strcmp(argv[1], "--file")) {
        check_formats(argv[2], argv[4], atoi(argv[3]), 0);
    } else if (argc == 3) {
        char input[2048];
        path_join(input, argv[1], "standard-v1.wma");
        check_formats(input, argv[2], ANHE_WMAV1, 0);
        path_join(input, argv[1], "standard-v2.wma");
        check_formats(input, argv[2], ANHE_WMAV2, 0);
        check_failures(input, argv[2]);
        path_join(input, argv[1], "pro-5.1.wma");
        check_formats(input, argv[2], ANHE_WMAPRO, 0);
        path_join(input, argv[1], "lossless-24.wma");
        check_formats(input, argv[2], ANHE_WMALOSSLESS, 1);
    } else {
        fputs("smoke <fixtures> <新输出目录>，或 smoke --file <path> <codec> <新输出目录>\n", stderr);
        return 2;
    }
    puts("WMA 本地转换回归通过");
    return 0;
}
