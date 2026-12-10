/* SPDX-License-Identifier: LGPL-3.0-or-later */
#include <jni.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>

#include "anhe_wma.h"

enum { INFO_STRING_SLOT = 512, INFO_STRING_COUNT = 3 };

typedef struct {
    JNIEnv *env;
    jobject callback;
    jmethodID method;
} CancelBridge;

/* 解码在调用线程同步执行（共用 C 内部单线程），因此这里的 JNIEnv 在回调期间有效。 */
static int32_t bridge_cancel(void *opaque)
{
    CancelBridge *bridge = (CancelBridge *)opaque;
    if (!bridge || !bridge->callback || !bridge->method)
        return 0;
    jboolean value = (*bridge->env)->CallBooleanMethod(bridge->env, bridge->callback, bridge->method);
    if ((*bridge->env)->ExceptionCheck(bridge->env)) {
        /* 回调自身抛错时停止解码，避免无界继续；异常已清掉，随后按取消处理。 */
        (*bridge->env)->ExceptionClear(bridge->env);
        return 1;
    }
    return value == JNI_TRUE ? 1 : 0;
}

/* Kotlin 传纯 UTF-8 字节（不含结尾 0），这里补 NUL。 */
static char *copy_path(JNIEnv *env, jbyteArray array)
{
    if (!array)
        return NULL;
    jsize length = (*env)->GetArrayLength(env, array);
    if (length <= 0)
        return NULL;
    char *path = (char *)malloc((size_t)length + 1);
    if (!path)
        return NULL;
    (*env)->GetByteArrayRegion(env, array, 0, length, (jbyte *)path);
    if ((*env)->ExceptionCheck(env)) {
        free(path);
        return NULL;
    }
    path[length] = '\0';
    return path;
}

static void write_info(JNIEnv *env, const AnheWmaInfo *info, jlongArray numbers, jbyteArray strings)
{
    if (numbers && (*env)->GetArrayLength(env, numbers) >= 5) {
        jlong values[5];
        values[0] = (jlong)info->duration_ms;
        values[1] = (jlong)info->sample_rate;
        values[2] = (jlong)info->channels;
        values[3] = (jlong)info->bits_per_sample;
        values[4] = (jlong)info->codec;
        (*env)->SetLongArrayRegion(env, numbers, 0, 5, values);
    }
    if (strings && (*env)->GetArrayLength(env, strings) >= INFO_STRING_SLOT * INFO_STRING_COUNT) {
        jbyte buffer[INFO_STRING_SLOT * INFO_STRING_COUNT];
        memset(buffer, 0, sizeof(buffer));
        memcpy(buffer, info->title, INFO_STRING_SLOT);
        memcpy(buffer + INFO_STRING_SLOT, info->artist, INFO_STRING_SLOT);
        memcpy(buffer + INFO_STRING_SLOT * 2, info->album, INFO_STRING_SLOT);
        (*env)->SetByteArrayRegion(env, strings, 0, (jsize)sizeof(buffer), buffer);
    }
}

JNIEXPORT jint JNICALL
Java_com_dd3boh_wma_WmaNative_nativeProbe(JNIEnv *env, jobject self, jbyteArray path_array,
                                          jlongArray numbers, jbyteArray strings)
{
    (void)self;
    char *path = copy_path(env, path_array);
    if (!path)
        return ANHE_WMA_INVALID;
    AnheWmaInfo info;
    memset(&info, 0, sizeof(info));
    int32_t result = anhe_wma_probe(path, &info);
    free(path);
    if (result == ANHE_WMA_OK)
        write_info(env, &info, numbers, strings);
    return (jint)result;
}

JNIEXPORT jint JNICALL
Java_com_dd3boh_wma_WmaNative_nativePrepare(JNIEnv *env, jobject self, jbyteArray input_array,
                                            jbyteArray output_array, jint kind, jlong max_bytes,
                                            jobject cancel_callback, jlongArray numbers,
                                            jbyteArray strings)
{
    (void)self;
    char *input = copy_path(env, input_array);
    char *output = copy_path(env, output_array);
    int32_t result = ANHE_WMA_INVALID;
    CancelBridge bridge;
    memset(&bridge, 0, sizeof(bridge));

    if (!input || !output)
        goto done;

    if (cancel_callback) {
        jclass callback_class = (*env)->GetObjectClass(env, cancel_callback);
        if (!callback_class)
            goto done;
        bridge.env = env;
        bridge.callback = cancel_callback;
        bridge.method = (*env)->GetMethodID(env, callback_class, "shouldCancel", "()Z");
        (*env)->DeleteLocalRef(env, callback_class);
        if (!bridge.method) {
            if ((*env)->ExceptionCheck(env))
                (*env)->ExceptionClear(env);
            goto done;
        }
    }

    AnheWmaInfo info;
    memset(&info, 0, sizeof(info));
    result = anhe_wma_prepare(input, output, (int32_t)kind, (int64_t)max_bytes,
                              cancel_callback ? bridge_cancel : NULL,
                              cancel_callback ? &bridge : NULL, &info);
    if (result == ANHE_WMA_OK)
        write_info(env, &info, numbers, strings);

done:
    free(input);
    free(output);
    return (jint)result;
}
