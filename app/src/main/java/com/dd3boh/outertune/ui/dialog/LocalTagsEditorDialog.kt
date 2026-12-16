package com.dd3boh.outertune.ui.dialog

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dd3boh.outertune.R
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.source.lx.LxTrackMatcher
import com.dd3boh.outertune.source.lx.TrackMetadataMatch
import com.dd3boh.outertune.ui.utils.LocalMediaSaveRequest
import com.dd3boh.outertune.ui.utils.rememberLocalMediaSaver
import com.dd3boh.outertune.utils.LocalMediaFileWriter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun LocalTagsEditorDialog(
    mediaMetadata: MediaMetadata,
    localPath: String,
    onDismiss: () -> Unit,
    onTagsSaved: () -> Unit,
) {
    val context = LocalContext.current
    val saver = rememberLocalMediaSaver()
    val coroutineScope = rememberCoroutineScope()
    var title by rememberSaveable(mediaMetadata.id) { mutableStateOf(mediaMetadata.title) }
    var artist by rememberSaveable(mediaMetadata.id) {
        mutableStateOf(mediaMetadata.artists.joinToString(" / ") { it.name })
    }
    var album by rememberSaveable(mediaMetadata.id) { mutableStateOf(mediaMetadata.album?.title.orEmpty()) }
    var year by rememberSaveable(mediaMetadata.id) { mutableStateOf(mediaMetadata.year?.toString().orEmpty()) }
    var matches by remember { mutableStateOf(emptyList<TrackMetadataMatch>()) }
    var isSearching by remember { mutableStateOf(false) }
    var showMatches by remember { mutableStateOf(false) }

    DefaultDialog(
        onDismiss = onDismiss,
        icon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
        title = { Text(stringResource(R.string.music_tag_edit_tags)) },
        buttons = {
            TextButton(onClick = onDismiss, enabled = !saver.isBusy) {
                Text(stringResource(android.R.string.cancel))
            }
            Spacer(Modifier.width(8.dp))
            TextButton(
                enabled = !saver.isBusy && title.isNotBlank(),
                onClick = {
                    saver.save(
                        LocalMediaSaveRequest(
                            write = {
                                LocalMediaFileWriter.writeTagsIntoAudio(
                                    context = context,
                                    audioPath = localPath,
                                    title = title,
                                    artist = artist,
                                    album = album,
                                    year = year,
                                )
                            },
                            keepInApp = { false },
                            onSaved = {
                                Toast.makeText(context, "音乐标签已写入音频文件", Toast.LENGTH_SHORT).show()
                                onTagsSaved()
                                onDismiss()
                            },
                        ),
                    )
                },
            ) {
                Text(stringResource(R.string.save))
            }
        },
    ) {
        OutlinedButton(
            onClick = {
                isSearching = true
                coroutineScope.launch {
                    try {
                        matches = withContext(Dispatchers.IO) {
                            LxTrackMatcher.searchAllMetadata(title, artist, mediaMetadata.duration)
                        }
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        matches = emptyList()
                    } finally {
                        isSearching = false
                        showMatches = true
                    }
                }
            },
            enabled = !isSearching,
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (isSearching) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            } else {
                Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.music_tag_search_matches))
        }
        Spacer(Modifier.height(14.dp))
        if (saver.isBusy) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text(stringResource(R.string.music_tag_saving))
            }
        }
        OutlinedTextField(
            value = title,
            onValueChange = { title = it },
            label = { Text(stringResource(R.string.song_title)) },
            singleLine = true,
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = artist,
            onValueChange = { artist = it },
            label = { Text(stringResource(R.string.song_artists)) },
            singleLine = true,
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = album,
            onValueChange = { album = it },
            label = { Text(stringResource(R.string.music_tag_album)) },
            singleLine = true,
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = year,
            onValueChange = { input -> year = input.filter(Char::isDigit).take(4) },
            label = { Text(stringResource(R.string.music_tag_year)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        )
    }

    if (showMatches) {
        DefaultDialog(
            onDismiss = { showMatches = false },
            title = { Text(stringResource(R.string.music_tag_search_results)) },
            buttons = {
                TextButton(onClick = { showMatches = false }) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
        ) {
            if (matches.isEmpty()) {
                Text(stringResource(R.string.music_tag_no_matches))
            } else {
                matches.forEach { match ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                title = match.title
                                artist = match.artist
                                album = match.album
                                showMatches = false
                            }
                            .padding(vertical = 10.dp),
                    ) {
                        Text(
                            text = match.title,
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val subtitle = listOf(match.artist, match.album, match.sourceName)
                            .filter(String::isNotBlank)
                            .joinToString(" · ")
                        if (subtitle.isNotBlank()) {
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}
