#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <jni.h>

#include "libavutil/samplefmt.h"
#include "libavutil/frame.h"
#include "libavutil/channel_layout.h"
#include "libavutil/mem.h"
#include "libavcodec/avcodec.h"
#include "libswresample/swresample.h"

#define OUT_RATE 48000

typedef struct Dec {
    AVCodecContext *ctx;
    AVCodecParserContext *parser;
    AVFrame *frame;
    SwrContext *swr;
    int codec_id;
    int swr_rate;
    int swr_channels;
    int swr_fmt;
    int out_rate;
    uint8_t *out;
    int out_cap;
} Dec;

static void dec_free(Dec *d) {
    if (!d) return;
    if (d->swr) swr_free(&d->swr);
    if (d->parser) av_parser_close(d->parser);
    if (d->frame) av_frame_free(&d->frame);
    if (d->ctx) avcodec_free_context(&d->ctx);
    free(d->out);
    free(d);
}

static int swr_ready(Dec *d, const AVFrame *f) {
    if (d->swr && d->swr_rate == f->sample_rate && d->swr_channels == f->ch_layout.nb_channels &&
        d->swr_fmt == f->format) {
        return 0;
    }
    if (d->swr) swr_free(&d->swr);
    AVChannelLayout out = AV_CHANNEL_LAYOUT_STEREO;
    int rc = swr_alloc_set_opts2(&d->swr, &out, AV_SAMPLE_FMT_S16, OUT_RATE, &f->ch_layout,
                                 (enum AVSampleFormat)f->format, f->sample_rate, 0, NULL);
    if (rc < 0 || !d->swr) return -1;
    rc = swr_init(d->swr);
    if (rc < 0) {
        swr_free(&d->swr);
        return -1;
    }
    d->swr_rate = f->sample_rate;
    d->swr_channels = f->ch_layout.nb_channels;
    d->swr_fmt = f->format;
    return 0;
}

// returns samples written to *out, 0 when frame yields no audio, negative on error
static int emit(Dec *d, AVFrame *f) {
    if (swr_ready(d, f) < 0) return -2;
    int n = swr_get_out_samples(d->swr, f->nb_samples);
    if (n <= 0) return 0;
    int need = n * 2 * (int)sizeof(int16_t);
    if (need > d->out_cap) {
        uint8_t *p = realloc(d->out, need);
        if (!p) return -3;
        d->out = p;
        d->out_cap = need;
    }
    uint8_t *dst = d->out;
    int got = swr_convert(d->swr, &dst, n, (const uint8_t **)f->extended_data, f->nb_samples);
    if (got < 0) return -2;
    return got;
}

static int decode_packet(JNIEnv *env, Dec *d, const uint8_t *data, int size, jbyteArray out,
                         int outCap, int total) {
    AVPacket *pkt = av_packet_alloc();
    if (!pkt) return -10;
    if (av_new_packet(pkt, size) < 0) {
        av_packet_free(&pkt);
        return -10;
    }
    memcpy(pkt->data, data, size);
    pkt->pts = AV_NOPTS_VALUE;
    pkt->dts = AV_NOPTS_VALUE;
    int rc = avcodec_send_packet(d->ctx, pkt);
    if (rc == AVERROR(EAGAIN)) {
        av_frame_unref(d->frame);
        avcodec_receive_frame(d->ctx, d->frame);
        rc = avcodec_send_packet(d->ctx, pkt);
    }
    av_packet_free(&pkt);
    if (rc < 0 && rc != AVERROR_EOF) return rc == AVERROR_INVALIDDATA ? total : -11;
    while (1) {
        av_frame_unref(d->frame);
        rc = avcodec_receive_frame(d->ctx, d->frame);
        if (rc == AVERROR(EAGAIN) || rc == AVERROR_EOF) break;
        if (rc < 0) return -12;
        int n = emit(d, d->frame);
        if (n < 0) return n;
        int bytes = n * 2 * (int)sizeof(int16_t);
        if (n > 0 && outCap - total >= bytes) {
            uint8_t *o = (*env)->GetPrimitiveArrayCritical(env, out, NULL);
            if (!o) return -10;
            memcpy(o + total, d->out, bytes);
            (*env)->ReleasePrimitiveArrayCritical(env, out, o, 0);
            total += bytes;
        }
    }
    return total;
}

JNIEXPORT jlong JNICALL
Java_dev_phantomwatch_player_FfmpegAudioDecoder_nativeOpen(JNIEnv *env, jclass cls, jint codecId) {
    (void)env;
    (void)cls;
    enum AVCodecID cid;
    switch (codecId) {
        case 0: cid = AV_CODEC_ID_AC3; break;
        case 1: cid = AV_CODEC_ID_EAC3; break;
        case 2: cid = AV_CODEC_ID_DTS; break;
        case 3: cid = AV_CODEC_ID_TRUEHD; break;
        default: return 0;
    }
    const AVCodec *codec = avcodec_find_decoder(cid);
    if (!codec && cid == AV_CODEC_ID_TRUEHD) {
        cid = AV_CODEC_ID_MLP;
        codec = avcodec_find_decoder(cid);
    }
    if (!codec) return 0;
    Dec *d = calloc(1, sizeof(Dec));
    if (!d) return 0;
    d->codec_id = cid;
    d->ctx = avcodec_alloc_context3(codec);
    d->frame = av_frame_alloc();
    if (!d->ctx || !d->frame) {
        dec_free(d);
        return 0;
    }
    d->ctx->thread_count = 1;
    if (avcodec_open2(d->ctx, codec, NULL) < 0) {
        dec_free(d);
        return 0;
    }
    d->parser = av_parser_init(cid);
    d->out_rate = OUT_RATE;
    return (jlong)(intptr_t)d;
}

JNIEXPORT jint JNICALL
Java_dev_phantomwatch_player_FfmpegAudioDecoder_nativeFeed(JNIEnv *env, jclass cls, jlong handle,
                                                           jbyteArray data, jint offset, jint length,
                                                           jbyteArray out, jint outCap) {
    (void)cls;
    Dec *d = (Dec *)(intptr_t)handle;
    if (!d || length <= 0) return 0;
    uint8_t *in = (*env)->GetPrimitiveArrayCritical(env, data, NULL);
    if (!in) return -10;
    uint8_t *buf = malloc(length + AV_INPUT_BUFFER_PADDING_SIZE);
    if (!buf) {
        (*env)->ReleasePrimitiveArrayCritical(env, data, in, JNI_ABORT);
        return -10;
    }
    memcpy(buf, in + offset, length);
    memset(buf + length, 0, AV_INPUT_BUFFER_PADDING_SIZE);
    (*env)->ReleasePrimitiveArrayCritical(env, data, in, JNI_ABORT);

    int total = 0;
    if (d->parser) {
        int pos = 0;
        while (pos < length) {
            uint8_t *frame = NULL;
            int frameSize = 0;
            int used = av_parser_parse2(d->parser, d->ctx, &frame, &frameSize, buf + pos, length - pos,
                                        AV_NOPTS_VALUE, AV_NOPTS_VALUE, 0);
            if (used < 0) {
                free(buf);
                return -11;
            }
            pos += used;
            if (frameSize > 0 && frame) {
                total = decode_packet(env, d, frame, frameSize, out, outCap, total);
                if (total < 0) {
                    free(buf);
                    return total;
                }
            }
            if (used == 0) break;
        }
    } else {
        total = decode_packet(env, d, buf, length, out, outCap, total);
    }
    free(buf);
    return total;
}

JNIEXPORT void JNICALL
Java_dev_phantomwatch_player_FfmpegAudioDecoder_nativeReset(JNIEnv *env, jclass cls, jlong handle) {
    (void)env;
    (void)cls;
    Dec *d = (Dec *)(intptr_t)handle;
    if (!d) return;
    avcodec_flush_buffers(d->ctx);
    if (d->parser) {
        av_parser_close(d->parser);
        d->parser = av_parser_init(d->codec_id);
    }
    if (d->swr) {
        swr_close(d->swr);
        swr_init(d->swr);
    }
}

JNIEXPORT void JNICALL
Java_dev_phantomwatch_player_FfmpegAudioDecoder_nativeClose(JNIEnv *env, jclass cls, jlong handle) {
    (void)env;
    (void)cls;
    Dec *d = (Dec *)(intptr_t)handle;
    if (d) dec_free(d);
}
