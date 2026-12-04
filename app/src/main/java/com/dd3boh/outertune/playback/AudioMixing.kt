package com.dd3boh.outertune.playback

import android.content.Context
import androidx.media3.exoplayer.ExoPlayer
import com.dd3boh.outertune.constants.AllowAudioMixingKey
import com.dd3boh.outertune.utils.dataStore
import com.dd3boh.outertune.utils.get
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

internal fun Context.handlesAudioFocus(): Boolean = !dataStore.get(AllowAudioMixingKey, false)

internal fun Context.observeAudioFocus(player: ExoPlayer, initial: Boolean): Job =
    CoroutineScope(Dispatchers.Main).launch {
        var applied = initial
        dataStore.data.map { it[AllowAudioMixingKey] != true }.distinctUntilChanged().collect { handleFocus ->
            if (handleFocus != applied) {
                player.setAudioAttributes(player.audioAttributes, handleFocus)
                applied = handleFocus
            }
        }
    }
