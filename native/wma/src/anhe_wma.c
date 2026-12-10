/* SPDX-License-Identifier: LGPL-3.0-or-later */
#define _POSIX_C_SOURCE 200809L
#define _FILE_OFFSET_BITS 64

#include "anhe_wma.h"

#include <errno.h>
#include <fcntl.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>

#if defined(_WIN32)
#define WIN32_LEAN_AND_MEAN
#include <windows.h>
#include <io.h>
#else
#include <unistd.h>
#endif

#include <libavcodec/avcodec.h>
#include <libavformat/avformat.h>
#include <libavutil/audio_fifo.h>
#include <libavutil/channel_layout.h>
#include <libavutil/intreadwrite.h>
#include <libswresample/swresample.h>

enum { IO_BUFFER = 32768, MAX_ASF_HEADER = 16 * 1024 * 1024, MAX_FRAME_SAMPLES = 65536 };

typedef struct {
    FILE *stream;
    int64_t length;
    int64_t position;
    int64_t limit;
    int too_large;
    int io_error;
    AnheWmaCancel cancelled;
    void *opaque;
} LocalIO;

typedef struct {
    LocalIO file;
    AVIOContext *io;
    AVFormatContext *format;
    int audio_stream;
    AnheWmaInfo info;
} Input;

typedef struct {
    LocalIO file;
    AVIOContext *io;
    AVFormatContext *format;
    AVCodecContext *codec;
    SwrContext *resampler;
    AVChannelLayout input_layout;
    enum AVSampleFormat input_sample_format;
    AVAudioFifo *fifo;
    AVFrame *frame;
    AVFrame *converted;
    AVPacket *packet;
    int format_kind;
    int chunk;
    int64_t samples;
} Output;

#ifdef _WIN32
static wchar_t *utf16_path(const char *utf8)
{
    int size = MultiByteToWideChar(CP_UTF8, MB_ERR_INVALID_CHARS, utf8, -1, NULL, 0);
    if (size <= 0)
        return NULL;
    wchar_t *path = malloc((size_t)size * sizeof(*path));
    if (path && !MultiByteToWideChar(CP_UTF8, MB_ERR_INVALID_CHARS, utf8, -1, path, size)) {
        free(path);
        return NULL;
    }
    return path;
}
#endif

static void remove_output(const char *path)
{
#ifdef _WIN32
    wchar_t *wide = utf16_path(path);
    if (wide)
        _wremove(wide);
    free(wide);
#else
    unlink(path);
#endif
}

static int local_open(LocalIO *io, const char *path, int writing)
{
#ifdef _WIN32
    wchar_t *wide = utf16_path(path);
    if (!wide)
        return ANHE_WMA_IO;
    int fd = _wopen(wide, _O_BINARY | _O_NOINHERIT |
                          (writing ? _O_WRONLY | _O_CREAT | _O_EXCL : _O_RDONLY),
                    _S_IREAD | _S_IWRITE);
    free(wide);
    if (fd < 0)
        return ANHE_WMA_IO;
    struct _stat64 info;
    if (_fstat64(fd, &info) || (info.st_mode & _S_IFMT) != _S_IFREG) {
        _close(fd);
        if (writing)
            remove_output(path);
        return ANHE_WMA_IO;
    }
    io->stream = _fdopen(fd, writing ? "wb" : "rb");
    if (!io->stream)
        _close(fd);
#else
    int fd = open(path, O_CLOEXEC | (writing ? O_WRONLY | O_CREAT | O_EXCL : O_RDONLY | O_NONBLOCK), 0600);
    if (fd < 0)
        return ANHE_WMA_IO;
    struct stat info;
    if (fstat(fd, &info) || !S_ISREG(info.st_mode)) {
        close(fd);
        if (writing)
            remove_output(path);
        return ANHE_WMA_IO;
    }
    io->stream = fdopen(fd, writing ? "wb" : "rb");
    if (!io->stream)
        close(fd);
#endif
    if (!io->stream) {
        if (writing)
            remove_output(path);
        return ANHE_WMA_IO;
    }
    io->length = info.st_size;
    return ANHE_WMA_OK;
}

static int local_seek(FILE *stream, int64_t offset)
{
#ifdef _WIN32
    return _fseeki64(stream, offset, SEEK_SET);
#else
    return fseeko(stream, (off_t)offset, SEEK_SET);
#endif
}

static int is_cancelled(void *opaque)
{
    LocalIO *io = opaque;
    return io->cancelled && io->cancelled(io->opaque) != 0;
}

static int io_read(void *opaque, uint8_t *buffer, int size)
{
    LocalIO *io = opaque;
    if (is_cancelled(io))
        return AVERROR_EXIT;
    int64_t left = io->length - io->position;
    if (left <= 0)
        return AVERROR_EOF;
    if (size > left)
        size = (int)left;
    size_t read_count = fread(buffer, 1, (size_t)size, io->stream);
    io->position += (int64_t)read_count;
    if (read_count)
        return (int)read_count;
    io->io_error = ferror(io->stream) != 0;
    return io->io_error ? AVERROR(EIO) : AVERROR_EOF;
}

static int io_write(void *opaque, const uint8_t *buffer, int size)
{
    LocalIO *io = opaque;
    if (is_cancelled(io))
        return AVERROR_EXIT;
    if (size > io->limit - io->position) {
        io->too_large = 1;
        return AVERROR(ENOSPC);
    }
    if (fwrite(buffer, 1, (size_t)size, io->stream) != (size_t)size) {
        io->io_error = 1;
        return AVERROR(EIO);
    }
    io->position += size;
    if (io->position > io->length)
        io->length = io->position;
    return size;
}

static int64_t io_seek(void *opaque, int64_t offset, int whence)
{
    LocalIO *io = opaque;
    if (is_cancelled(io))
        return AVERROR_EXIT;
    whence &= ~AVSEEK_FORCE;
    if (whence == AVSEEK_SIZE)
        return io->length;
    int64_t base;
    switch (whence) {
    case SEEK_SET: base = 0; break;
    case SEEK_CUR: base = io->position; break;
    case SEEK_END: base = io->length; break;
    default: return AVERROR(EINVAL);
    }
    if (offset < -base || offset > io->length - base)
        return AVERROR(EINVAL);
    int64_t position = base + offset;
    if (local_seek(io->stream, position)) {
        io->io_error = 1;
        return AVERROR(EIO);
    }
    io->position = position;
    return position;
}

static AVIOContext *make_io(LocalIO *file, int writing)
{
    uint8_t *buffer = av_malloc(IO_BUFFER);
    if (!buffer)
        return NULL;
    AVIOContext *io = avio_alloc_context(buffer, IO_BUFFER, writing, file,
                                         writing ? NULL : io_read,
                                         writing ? io_write : NULL, io_seek);
    if (!io)
        av_free(buffer);
    return io;
}

static void free_io(AVIOContext **io)
{
    if (*io)
        av_freep(&(*io)->buffer);
    avio_context_free(io);
}

static const uint8_t asf_header[16] = {0x30,0x26,0xb2,0x75,0x8e,0x66,0xcf,0x11,0xa6,0xd9,0x00,0xaa,0x00,0x62,0xce,0x6c};
static const uint8_t asf_data[16] = {0x36,0x26,0xb2,0x75,0x8e,0x66,0xcf,0x11,0xa6,0xd9,0x00,0xaa,0x00,0x62,0xce,0x6c};
static const uint8_t asf_extension[16] = {0xb5,0x03,0xbf,0x5f,0x2e,0xa9,0xcf,0x11,0x8e,0xe3,0x00,0xc0,0x0c,0x20,0x53,0x65};
static const uint8_t asf_stream[16] = {0x91,0x07,0xdc,0xb7,0xb7,0xa9,0xcf,0x11,0x8e,0xe6,0x00,0xc0,0x0c,0x20,0x53,0x65};
static const uint8_t asf_encryption[][16] = {
    {0xfb,0xb3,0x11,0x22,0x23,0xbd,0xd2,0x11,0xb4,0xb7,0x00,0xa0,0xc9,0x55,0xfc,0x6e},
    {0x14,0xe6,0x8a,0x29,0x22,0x26,0x17,0x4c,0xb9,0x35,0xda,0xe0,0x7e,0xe9,0x28,0x9c},
    {0x33,0x85,0x05,0x43,0x81,0x69,0xe6,0x49,0x9b,0x74,0xad,0x12,0xcb,0x86,0xd5,0x8c},
};

static int read_at(LocalIO *io, int64_t offset, uint8_t *buffer, size_t size)
{
    if (is_cancelled(io))
        return ANHE_WMA_CANCELLED;
    if (offset < 0 || size > (uint64_t)io->length || offset > io->length - (int64_t)size)
        return ANHE_WMA_INVALID;
    if (local_seek(io->stream, offset))
        return ANHE_WMA_IO;
    if (fread(buffer, 1, size, io->stream) != size)
        return ferror(io->stream) ? ANHE_WMA_IO : ANHE_WMA_INVALID;
    return ANHE_WMA_OK;
}

/* 在 demux 之前检查真实 ASF 对象，不按标签文本或字节子串猜测 DRM。 */
static int check_objects(LocalIO *io, int64_t start, int64_t end, int count, int nested)
{
    uint8_t buffer[24];
    for (int index = 0; start < end; ++index) {
        if (index >= count || end - start < 24)
            return ANHE_WMA_INVALID;
        int ret = read_at(io, start, buffer, sizeof(buffer));
        if (ret)
            return ret;
        uint64_t size = AV_RL64(buffer + 16);
        if (size < 24 || size > (uint64_t)(end - start))
            return ANHE_WMA_INVALID;
        for (size_t i = 0; i < sizeof(asf_encryption) / sizeof(asf_encryption[0]); ++i)
            if (!memcmp(buffer, asf_encryption[i], 16))
                return ANHE_WMA_PROTECTED;
        if (!memcmp(buffer, asf_stream, 16)) {
            if (size < 78)
                return ANHE_WMA_INVALID;
            ret = read_at(io, start + 72, buffer, 2);
            if (ret)
                return ret;
            if (AV_RL16(buffer) & 0x8000)
                return ANHE_WMA_PROTECTED;
        } else if (!memcmp(buffer, asf_extension, 16)) {
            if (nested || size < 46)
                return ANHE_WMA_INVALID;
            ret = read_at(io, start + 42, buffer, 4);
            if (ret)
                return ret;
            uint32_t length = AV_RL32(buffer);
            if (length > size - 46)
                return ANHE_WMA_INVALID;
            ret = check_objects(io, start + 46, start + 46 + length, 65536, 1);
            if (ret)
                return ret;
        }
        start += (int64_t)size;
        if (!nested && start == end && index + 1 != count)
            return ANHE_WMA_INVALID;
    }
    return ANHE_WMA_OK;
}

static int validate_asf(LocalIO *io)
{
    uint8_t header[30];
    int ret = read_at(io, 0, header, sizeof(header));
    if (ret)
        return ret;
    if (memcmp(header, asf_header, 16))
        return ANHE_WMA_INVALID;
    uint64_t size = AV_RL64(header + 16);
    uint32_t count = AV_RL32(header + 24);
    if (size < sizeof(header) || size > MAX_ASF_HEADER || count == 0 || count > 65536)
        return ANHE_WMA_INVALID;
    if (size > (uint64_t)io->length)
        return ANHE_WMA_INVALID;
    ret = check_objects(io, sizeof(header), (int64_t)size, (int)count, 0);
    if (ret)
        return ret;
    ret = read_at(io, (int64_t)size, header, 24);
    if (ret)
        return ret;
    uint64_t data_size = AV_RL64(header + 16);
    if (memcmp(header, asf_data, 16) || data_size < 50 || data_size > (uint64_t)io->length - size)
        return ANHE_WMA_INVALID;
    return local_seek(io->stream, 0) ? ANHE_WMA_IO : ANHE_WMA_OK;
}

static int codec_kind(enum AVCodecID id)
{
    switch (id) {
    case AV_CODEC_ID_WMAV1: return ANHE_WMAV1;
    case AV_CODEC_ID_WMAV2: return ANHE_WMAV2;
    case AV_CODEC_ID_WMAPRO: return ANHE_WMAPRO;
    case AV_CODEC_ID_WMALOSSLESS: return ANHE_WMALOSSLESS;
    default: return 0;
    }
}

static void tag_value(char out[512], const Input *input, const char *key)
{
    AVDictionaryEntry *entry = av_dict_get(input->format->metadata, key, NULL, 0);
    if (!entry || !entry->value[0])
        entry = av_dict_get(input->format->streams[input->audio_stream]->metadata, key, NULL, 0);
    if (!entry)
        return;
    size_t length = strlen(entry->value);
    if (length >= 512) {
        length = 511;
        while (length > 0 && ((unsigned char)entry->value[length] & 0xc0) == 0x80)
            --length;
    }
    memcpy(out, entry->value, length);
    out[length] = '\0';
}

static int open_input(Input *input, const char *path)
{
    int ret = local_open(&input->file, path, 0);
    if (ret)
        return ret;
    ret = validate_asf(&input->file);
    if (ret)
        return ret;
    input->io = make_io(&input->file, 0);
    input->format = avformat_alloc_context();
    const AVInputFormat *asf = av_find_input_format("asf");
    if (!input->io || !input->format || !asf)
        return ANHE_WMA_IO;
    input->format->pb = input->io;
    input->format->flags |= AVFMT_FLAG_CUSTOM_IO;
    input->format->max_streams = 32;
    input->format->interrupt_callback = (AVIOInterruptCB){ is_cancelled, &input->file };
    if (avformat_open_input(&input->format, NULL, asf, NULL) < 0)
        return input->file.io_error ? ANHE_WMA_IO : ANHE_WMA_INVALID;

    input->audio_stream = -1;
    for (unsigned int i = 0; i < input->format->nb_streams; ++i) {
        AVStream *stream = input->format->streams[i];
        if (stream->codecpar->codec_type == AVMEDIA_TYPE_VIDEO &&
            !(stream->disposition & AV_DISPOSITION_ATTACHED_PIC))
            return ANHE_WMA_UNSUPPORTED;
        if (stream->codecpar->codec_type == AVMEDIA_TYPE_AUDIO &&
            codec_kind(stream->codecpar->codec_id) &&
            (input->audio_stream < 0 ||
             ((stream->disposition & AV_DISPOSITION_DEFAULT) &&
              !(input->format->streams[input->audio_stream]->disposition & AV_DISPOSITION_DEFAULT))))
            input->audio_stream = (int)i;
    }
    if (input->audio_stream < 0)
        return ANHE_WMA_UNSUPPORTED;
    AVStream *stream = input->format->streams[input->audio_stream];
    AVCodecParameters *parameters = stream->codecpar;
    if (parameters->ch_layout.nb_channels < 1 || parameters->ch_layout.nb_channels > 8 ||
        parameters->sample_rate < 1 || parameters->sample_rate > 192000)
        return ANHE_WMA_UNSUPPORTED;
    input->info.codec = codec_kind(parameters->codec_id);
    input->info.channels = parameters->ch_layout.nb_channels;
    input->info.sample_rate = parameters->sample_rate;
    input->info.bits_per_sample = parameters->bits_per_raw_sample > 0
                               ? parameters->bits_per_raw_sample : parameters->bits_per_coded_sample;
    input->info.duration_ms = stream->duration > 0 && stream->time_base.den > 0
                             ? av_rescale_q(stream->duration, stream->time_base, (AVRational){1, 1000})
                             : FFMAX(0, input->format->duration) / (AV_TIME_BASE / 1000);
    tag_value(input->info.title, input, "title");
    tag_value(input->info.artist, input, "artist");
    tag_value(input->info.album, input, "album");
    return ANHE_WMA_OK;
}

static void close_input(Input *input)
{
    avformat_close_input(&input->format);
    free_io(&input->io);
    if (input->file.stream)
        fclose(input->file.stream);
}

static int start_output(Output *out, const Input *in, const AVCodecContext *decoder, const AVFrame *first)
{
    int channels = first->ch_layout.nb_channels;
    if (channels != in->info.channels || first->sample_rate != in->info.sample_rate)
        return AVERROR_INVALIDDATA;
    int ret = av_channel_layout_copy(&out->input_layout, &first->ch_layout);
    if (ret < 0)
        return ret;
    if (out->input_layout.order == AV_CHANNEL_ORDER_UNSPEC) {
        av_channel_layout_uninit(&out->input_layout);
        av_channel_layout_default(&out->input_layout, channels);
    }
    out->input_sample_format = first->format;
    int bits = decoder->codec_id == AV_CODEC_ID_WMALOSSLESS &&
               av_get_bytes_per_sample(first->format) <= 2 ? 16 : 24;
    int flac = out->format_kind == ANHE_WMA_FLAC;
    enum AVCodecID codec_id = flac ? AV_CODEC_ID_FLAC : (bits == 16 ? AV_CODEC_ID_PCM_S16LE : AV_CODEC_ID_PCM_S24LE);
    const AVCodec *encoder = avcodec_find_encoder(codec_id);
    if (!encoder)
        return AVERROR_ENCODER_NOT_FOUND;
    out->codec = avcodec_alloc_context3(encoder);
    if (!out->codec)
        return AVERROR(ENOMEM);
    out->codec->sample_rate = first->sample_rate;
    out->codec->sample_fmt = bits == 16 ? AV_SAMPLE_FMT_S16 : AV_SAMPLE_FMT_S32;
    out->codec->bits_per_raw_sample = bits;
    out->codec->time_base = (AVRational){1, first->sample_rate};
    out->codec->compression_level = 3;
    out->codec->thread_count = 1;
    av_channel_layout_default(&out->codec->ch_layout, FFMIN(channels, 2));
    if ((ret = avformat_alloc_output_context2(&out->format, NULL, flac ? "flac" : "wav", NULL)) < 0)
        return ret;
    if (out->format->oformat->flags & AVFMT_GLOBALHEADER)
        out->codec->flags |= AV_CODEC_FLAG_GLOBAL_HEADER;
    if ((ret = avcodec_open2(out->codec, encoder, NULL)) < 0)
        return ret;
    AVStream *stream = avformat_new_stream(out->format, NULL);
    if (!stream)
        return AVERROR(ENOMEM);
    stream->time_base = out->codec->time_base;
    if ((ret = avcodec_parameters_from_context(stream->codecpar, out->codec)) < 0)
        return ret;
    if ((ret = swr_alloc_set_opts2(&out->resampler, &out->codec->ch_layout,
                                   out->codec->sample_fmt, out->codec->sample_rate,
                                   &out->input_layout, first->format, first->sample_rate, 0, NULL)) < 0 ||
        (ret = swr_init(out->resampler)) < 0)
        return ret;
    out->chunk = out->codec->frame_size > 0 ? out->codec->frame_size : 8192;
    out->fifo = av_audio_fifo_alloc(out->codec->sample_fmt, out->codec->ch_layout.nb_channels, out->chunk);
    out->frame = av_frame_alloc();
    out->converted = av_frame_alloc();
    out->packet = av_packet_alloc();
    out->io = make_io(&out->file, 1);
    if (!out->fifo || !out->frame || !out->converted || !out->packet || !out->io)
        return AVERROR(ENOMEM);
    out->format->pb = out->io;
    out->format->flags |= AVFMT_FLAG_CUSTOM_IO;
    out->format->interrupt_callback = (AVIOInterruptCB){ is_cancelled, &out->file };
    av_dict_set(&out->format->metadata, "title", in->info.title[0] ? in->info.title : NULL, 0);
    av_dict_set(&out->format->metadata, "artist", in->info.artist[0] ? in->info.artist : NULL, 0);
    av_dict_set(&out->format->metadata, "album", in->info.album[0] ? in->info.album : NULL, 0);
    return avformat_write_header(out->format, NULL);
}

static int output_frame(Output *out, AVFrame *frame)
{
    if (is_cancelled(&out->file))
        return AVERROR_EXIT;
    int ret = avcodec_send_frame(out->codec, frame);
    if (ret < 0)
        return ret;
    while ((ret = avcodec_receive_packet(out->codec, out->packet)) >= 0) {
        av_packet_rescale_ts(out->packet, out->codec->time_base, out->format->streams[0]->time_base);
        out->packet->stream_index = 0;
        ret = av_write_frame(out->format, out->packet);
        av_packet_unref(out->packet);
        if (ret < 0)
            return ret;
    }
    return ret == AVERROR(EAGAIN) || ret == AVERROR_EOF ? 0 : ret;
}

static int alloc_audio_frame(Output *out, AVFrame *frame, int samples)
{
    av_frame_unref(frame);
    frame->nb_samples = samples;
    frame->format = out->codec->sample_fmt;
    frame->sample_rate = out->codec->sample_rate;
    int ret = av_channel_layout_copy(&frame->ch_layout, &out->codec->ch_layout);
    return ret < 0 ? ret : av_frame_get_buffer(frame, 0);
}

static int drain_fifo(Output *out, int final)
{
    int available;
    while ((available = av_audio_fifo_size(out->fifo)) > 0 && (final || available >= out->chunk)) {
        int count = FFMIN(out->chunk, available);
        int ret = alloc_audio_frame(out, out->frame, count);
        if (ret < 0)
            return ret;
        if (av_audio_fifo_read(out->fifo, (void **)out->frame->extended_data, count) != count)
            return AVERROR_INVALIDDATA;
        out->frame->pts = out->samples;
        out->samples += count;
        if ((ret = output_frame(out, out->frame)) < 0)
            return ret;
    }
    return 0;
}

static int convert_frame(Output *out, const AVFrame *frame)
{
    int samples = frame ? frame->nb_samples : 0;
    if (frame && (samples < 1 || samples > MAX_FRAME_SAMPLES ||
                  frame->format != out->input_sample_format || frame->sample_rate != out->codec->sample_rate ||
                  frame->ch_layout.nb_channels != out->input_layout.nb_channels ||
                  (frame->ch_layout.order != AV_CHANNEL_ORDER_UNSPEC &&
                   av_channel_layout_compare(&frame->ch_layout, &out->input_layout))))
        return AVERROR_INVALIDDATA;
    int capacity = swr_get_out_samples(out->resampler, samples);
    if (capacity < 0 || capacity > MAX_FRAME_SAMPLES + 1024)
        return AVERROR_INVALIDDATA;
    if (capacity == 0)
        return 0;
    int ret = alloc_audio_frame(out, out->converted, capacity);
    if (ret < 0)
        return ret;
    ret = swr_convert(out->resampler, out->converted->extended_data, capacity,
                      frame ? (const uint8_t **)frame->extended_data : NULL, samples);
    if (ret <= 0)
        return ret;
    if (av_audio_fifo_write(out->fifo, (void **)out->converted->extended_data, ret) != ret)
        return AVERROR(ENOMEM);
    return drain_fifo(out, 0);
}

static int decode_packet(Input *in, Output *out, AVCodecContext *decoder, AVFrame *frame, const AVPacket *packet)
{
    int ret = avcodec_send_packet(decoder, packet);
    if (ret < 0)
        return ret;
    while ((ret = avcodec_receive_frame(decoder, frame)) >= 0) {
        if (is_cancelled(&out->file))
            return AVERROR_EXIT;
        if (!out->codec && (ret = start_output(out, in, decoder, frame)) < 0)
            return ret;
        ret = convert_frame(out, frame);
        av_frame_unref(frame);
        if (ret < 0)
            return ret;
    }
    return ret == AVERROR(EAGAIN) || ret == AVERROR_EOF ? 0 : ret;
}

static int transcode(Input *in, Output *out)
{
    AVCodecParameters *parameters = in->format->streams[in->audio_stream]->codecpar;
    const AVCodec *codec = avcodec_find_decoder(parameters->codec_id);
    if (!codec)
        return AVERROR_DECODER_NOT_FOUND;
    AVCodecContext *decoder = avcodec_alloc_context3(codec);
    AVPacket *packet = av_packet_alloc();
    AVFrame *frame = av_frame_alloc();
    int ret = AVERROR(ENOMEM);
    if (!decoder || !packet || !frame)
        goto done;
    if ((ret = avcodec_parameters_to_context(decoder, parameters)) < 0)
        goto done;
    decoder->err_recognition = AV_EF_CAREFUL | AV_EF_EXPLODE;
    decoder->thread_count = 1;
    if ((ret = avcodec_open2(decoder, codec, NULL)) < 0)
        goto done;
    while (!is_cancelled(&out->file) && (ret = av_read_frame(in->format, packet)) >= 0) {
        if (packet->stream_index == in->audio_stream) {
            if ((packet->flags & AV_PKT_FLAG_CORRUPT) ||
                av_packet_get_side_data(packet, AV_PKT_DATA_ENCRYPTION_INFO, NULL) ||
                av_packet_get_side_data(packet, AV_PKT_DATA_ENCRYPTION_INIT_INFO, NULL)) {
                ret = AVERROR_INVALIDDATA;
                goto done;
            }
            ret = decode_packet(in, out, decoder, frame, packet);
        }
        av_packet_unref(packet);
        if (ret < 0)
            goto done;
    }
    if (is_cancelled(&out->file)) {
        ret = AVERROR_EXIT;
        goto done;
    }
    if (ret != AVERROR_EOF)
        goto done;
    if ((ret = decode_packet(in, out, decoder, frame, NULL)) < 0)
        goto done;
    if (!out->format) {
        ret = AVERROR_INVALIDDATA;
        goto done;
    }
    if ((ret = convert_frame(out, NULL)) < 0 || (ret = drain_fifo(out, 1)) < 0)
        goto done;
    if (out->samples <= 0) {
        ret = AVERROR_INVALIDDATA;
        goto done;
    }
    if ((ret = output_frame(out, NULL)) < 0 || (ret = av_write_trailer(out->format)) < 0)
        goto done;
    avio_flush(out->io);
    ret = out->io->error;

done:
    av_frame_free(&frame);
    av_packet_free(&packet);
    avcodec_free_context(&decoder);
    return ret;
}

static void free_output(Output *out)
{
    avformat_free_context(out->format);
    free_io(&out->io);
    avcodec_free_context(&out->codec);
    av_channel_layout_uninit(&out->input_layout);
    swr_free(&out->resampler);
    av_audio_fifo_free(out->fifo);
    av_frame_free(&out->frame);
    av_frame_free(&out->converted);
    av_packet_free(&out->packet);
}

int32_t anhe_wma_probe(const char *path, AnheWmaInfo *info)
{
    if (!path || !info)
        return ANHE_WMA_INVALID;
    Input in = {0};
    int ret = open_input(&in, path);
    *info = in.info;
    close_input(&in);
    return ret;
}

int32_t anhe_wma_prepare(const char *input, const char *output, int32_t kind,
                         int64_t max_output_bytes, AnheWmaCancel cancelled, void *opaque,
                         AnheWmaInfo *info)
{
    if (info)
        memset(info, 0, sizeof(*info));
    if (!input || !output || (kind != ANHE_WMA_FLAC && kind != ANHE_WMA_WAV) ||
        max_output_bytes < 1 || (kind == ANHE_WMA_WAV && max_output_bytes >= UINT32_MAX))
        return ANHE_WMA_INVALID;
    Input in = {0};
    Output out = {0};
    in.file.cancelled = out.file.cancelled = cancelled;
    in.file.opaque = out.file.opaque = opaque;
    out.file.limit = max_output_bytes;
    out.format_kind = kind;
    int result = open_input(&in, input);
    if (result == ANHE_WMA_OK)
        result = local_open(&out.file, output, 1);
    if (result == ANHE_WMA_OK) {
        int ret = transcode(&in, &out);
        if (out.file.too_large)
            result = ANHE_WMA_TOO_LARGE;
        else if (in.file.io_error || out.file.io_error || ret == AVERROR(ENOMEM))
            result = ANHE_WMA_IO;
        else if (ret < 0 || !out.file.length)
            result = ANHE_WMA_INVALID;
        else if (info) {
            *info = in.info;
            info->duration_ms = av_rescale(out.samples, 1000, out.codec->sample_rate);
        }
    }
    if (is_cancelled(&out.file))
        result = ANHE_WMA_CANCELLED;
    free_output(&out);
    if (out.file.stream) {
        if (fclose(out.file.stream) && result == ANHE_WMA_OK)
            result = ANHE_WMA_IO;
        if (result != ANHE_WMA_OK)
            remove_output(output);
    }
    close_input(&in);
    return result;
}
