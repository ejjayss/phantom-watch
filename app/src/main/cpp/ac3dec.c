// minimal AC3/EAC3 decoder bridge: one instance per decode, frames in, s16 stereo out
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <jni.h>

#include "libavutil/samplefmt.h"
#include "libavutil/frame.h"
#include "libavutil/channel_layout.h"
#include "libavutil/mem.h"
#include "libavcodec/avcodec.h"
#include "libavcodec/ac3_parser.h"
#include "libswresample/swresample.h"

#define OUT_RATE 48000

typedef struct Dec {
    AVCodecContext *ctx;
    AVFrame *frame;
    SwrContext *swr;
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

JNIEXPORT jlong JNICALL
Java_dev_phantomwatch_player_Ac3AudioDecoder_nativeOpen(JNIEnv *env, jclass cls, jint codecId) {
    (void)env;
    (void)cls;
    const AVCodec *codec = avcodec_find_decoder(codecId == 1 ? AV_CODEC_ID_EAC3 : AV_CODEC_ID_AC3);
    if (!codec) codec = avcodec_find_decoder(AV_CODEC_ID_AC3);
    if (!codec || !avcodec_find_decoder(AV_CODEC_ID_EAC3)) return 0;
    Dec *d = calloc(1, sizeof(Dec));
    if (!d) return 0;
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
    d->out_rate = OUT_RATE;
    return (jlong)(intptr_t)d;
}

JNIEXPORT jint JNICALL
Java_dev_phantomwatch_player_Ac3AudioDecoder_nativeFeed(JNIEnv *env, jclass cls, jlong handle,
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
    AVPacket *pkt = av_packet_alloc();
    if (!pkt) {
        free(buf);
        return -10;
    }
    pkt->data = buf;
    pkt->size = length;
    int rc = avcodec_send_packet(d->ctx, pkt);
    if (rc == AVERROR(EAGAIN)) {
        // drain stale frame and retry once
        av_frame_unref(d->frame);
        avcodec_receive_frame(d->ctx, d->frame);
        rc = avcodec_send_packet(d->ctx, pkt);
    }
    av_packet_free(&pkt);
    if (rc < 0 && rc != AVERROR_EOF) {
        free(buf);
        return rc == AVERROR_INVALIDDATA ? 0 : -11;
    }
    while (1) {
        av_frame_unref(d->frame);
        rc = avcodec_receive_frame(d->ctx, d->frame);
        if (rc == AVERROR(EAGAIN) || rc == AVERROR_EOF) break;
        if (rc < 0) {
            free(buf);
            return -12;
        }
        int n = emit(d, d->frame);
        if (n < 0) {
            free(buf);
            return n;
        }
        int bytes = n * 2 * (int)sizeof(int16_t);
        if (n > 0 && outCap - total >= bytes) {
            uint8_t *o = (*env)->GetPrimitiveArrayCritical(env, out, NULL);
            if (!o) {
                free(buf);
                return -10;
            }
            memcpy(o + total, d->out, bytes);
            (*env)->ReleasePrimitiveArrayCritical(env, out, o, 0);
            total += bytes;
        }
    }
    free(buf);
    return total;
}

JNIEXPORT void JNICALL
Java_dev_phantomwatch_player_Ac3AudioDecoder_nativeReset(JNIEnv *env, jclass cls, jlong handle) {
    (void)env;
    (void)cls;
    Dec *d = (Dec *)(intptr_t)handle;
    if (!d) return;
    avcodec_flush_buffers(d->ctx);
    if (d->swr) swr_close(d->swr);
    if (d->swr) swr_init(d->swr);
}

JNIEXPORT void JNICALL
Java_dev_phantomwatch_player_Ac3AudioDecoder_nativeClose(JNIEnv *env, jclass cls, jlong handle) {
    (void)env;
    (void)cls;
    dec_free((Dec *)(intptr_t)handle);
}

// frame size in bytes or 0 when buf holds no complete frame
JNIEXPORT jint JNICALL
Java_dev_phantomwatch_player_Ac3AudioDecoder_nativeFrameSize(JNIEnv *env, jclass cls, jbyteArray data,
                                                        jint offset, jint length) {
    (void)cls;
    if (length < 8) return 0;
    uint8_t tmp[8 + AV_INPUT_BUFFER_PADDING_SIZE];
    (*env)->GetByteArrayRegion(env, data, offset, 8, (jbyte *)tmp);
    memset(tmp + 8, 0, AV_INPUT_BUFFER_PADDING_SIZE);
    uint8_t id = 0;
    uint16_t size = 0;
    if (av_ac3_parse_header(tmp, 8, &id, &size) < 0) return 0;
    return size;
}
