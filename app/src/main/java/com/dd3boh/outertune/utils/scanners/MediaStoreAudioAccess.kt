package com.dd3boh.outertune.utils.scanners

import android.content.ContentResolver
import android.content.ContentUris
import android.provider.MediaStore
import java.io.FileNotFoundException
import java.io.IOException

/** 仅在真实路径不可见时复核索引，避免将 scoped storage 的路径限制当作文件删除。 */
internal fun ContentResolver.isIndexedAudioReadable(id: Long): Boolean {
    val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
    return try {
        val descriptor = openFileDescriptor(uri, "r") ?: throw IOException("无法读取系统音乐索引")
        descriptor.use { true }
    } catch (_: FileNotFoundException) {
        false
    }
}
