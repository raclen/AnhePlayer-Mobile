package com.dd3boh.outertune.ui.menu

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.dd3boh.outertune.LocalMenuState
import com.dd3boh.outertune.R
import com.dd3boh.outertune.models.MediaMetadata

@Composable
internal fun MusicTagEditorMenu(
    mediaMetadata: MediaMetadata,
    localPath: String?,
    onCoverMatch: () -> Unit,
    onTagEdit: () -> Unit,
    onLyricsMatch: () -> Unit,
) {
    val menuState = LocalMenuState.current
    val isWideLandscape = androidx.compose.ui.platform.LocalConfiguration.current.let {
        it.screenWidthDp >= 600 && it.screenWidthDp > it.screenHeightDp
    }
    val actions = SongMenuActions().apply {
        action(Icons.Rounded.Image, R.string.music_tag_match_cover, onClick = onCoverMatch)
        action(
            icon = Icons.Rounded.Edit,
            title = R.string.music_tag_edit_tags,
            enabled = !localPath.isNullOrBlank(),
            onClick = onTagEdit,
        )
        action(Icons.Rounded.Lyrics, R.string.music_tag_match_lyrics, onClick = onLyricsMatch)
    }

    ActionMenuLayout(
        title = stringResource(R.string.music_tag_editor),
        isWideLandscape = isWideLandscape,
        actionEntries = actions.playerEntries(isWideLandscape),
        onDismiss = menuState::dismiss,
        infoContent = {
            item { PlayerMenuSongCard(mediaMetadata, compact = isWideLandscape) }
            if (localPath.isNullOrBlank()) {
                item {
                    Text(
                        text = stringResource(R.string.music_tag_local_only_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
    )
}
