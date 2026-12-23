package com.dd3boh.outertune.ui.screens.subsonic

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import coil3.compose.AsyncImage
import com.dd3boh.outertune.LocalDownloadUtil
import com.dd3boh.outertune.LocalPlayerConnection
import com.dd3boh.outertune.extensions.togglePlayPause
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.playback.queues.ListQueue
import com.dd3boh.outertune.source.SourceCapabilities
import com.dd3boh.outertune.source.subsonic.SubsonicAlbum
import com.dd3boh.outertune.source.subsonic.SubsonicArtist
import com.dd3boh.outertune.source.subsonic.SubsonicArtwork
import com.dd3boh.outertune.source.subsonic.SubsonicClient
import com.dd3boh.outertune.source.subsonic.SubsonicPlaylist
import com.dd3boh.outertune.source.subsonic.SubsonicServerStore
import com.dd3boh.outertune.ui.component.ColumnWithContentPadding
import com.dd3boh.outertune.ui.component.items.MediaMetadataListItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class SubsonicSection(val title: String) {
    SONGS("歌曲"),
    ALBUMS("专辑"),
    ARTISTS("艺人"),
    PLAYLISTS("歌单"),
    FAVORITES("收藏"),
}

private data class SubsonicDetailRequest(
    val kind: String,
    val id: String,
    val title: String,
)

private data class SubsonicLibraryData(
    val songs: List<MediaMetadata> = emptyList(),
    val albums: List<SubsonicAlbum> = emptyList(),
    val artists: List<SubsonicArtist> = emptyList(),
    val playlists: List<SubsonicPlaylist> = emptyList(),
)

@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun SubsonicLibraryScreen(
    navController: NavController,
    scrollBehavior: androidx.compose.material3.TopAppBarScrollBehavior,
    serverId: String,
    serverStore: SubsonicServerStore,
) {
    val servers by serverStore.servers.collectAsState()
    val server = servers.firstOrNull { it.id == serverId }
    val client = remember(server) { server?.let(::SubsonicClient) }
    val player = LocalPlayerConnection.current
    val currentMedia = player?.mediaMetadata?.collectAsState(initial = null)?.value
    val isPlaying = player?.isPlaying?.collectAsState(initial = false)?.value == true
    val downloads = LocalDownloadUtil.current
    val scope = rememberCoroutineScope()

    var section by remember(serverId) { mutableStateOf(SubsonicSection.ALBUMS) }
    var query by remember(serverId) { mutableStateOf("") }
    var submittedQuery by remember(serverId) { mutableStateOf("") }
    var detailRequest by remember(serverId) { mutableStateOf<SubsonicDetailRequest?>(null) }
    var songs by remember(serverId) { mutableStateOf(emptyList<MediaMetadata>()) }
    var albums by remember(serverId) { mutableStateOf(emptyList<SubsonicAlbum>()) }
    var artists by remember(serverId) { mutableStateOf(emptyList<SubsonicArtist>()) }
    var playlists by remember(serverId) { mutableStateOf(emptyList<SubsonicPlaylist>()) }
    var loading by remember(serverId) { mutableStateOf(false) }
    var loadingMore by remember(serverId) { mutableStateOf(false) }
    var albumsEnd by remember(serverId) { mutableStateOf(true) }
    var albumsOffset by remember(serverId) { mutableIntStateOf(0) }
    var loadMoreError by remember(serverId) { mutableStateOf("") }
    var requestGeneration by remember(serverId) { mutableIntStateOf(0) }
    var message by remember(serverId) { mutableStateOf("") }
    val listState = rememberLazyListState()

    fun loadMoreAlbums() {
        val currentClient = client ?: return
        if (detailRequest != null || submittedQuery.isNotBlank() || section != SubsonicSection.ALBUMS) return
        if (loading || loadingMore || albumsEnd) return
        val generation = requestGeneration
        val nextOffset = albumsOffset
        loadingMore = true
        loadMoreError = ""
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    currentClient.albumsPage(size = SubsonicClient.DEFAULT_ALBUM_PAGE_SIZE, offset = nextOffset)
                }
            }
            if (generation != requestGeneration) return@launch
            loadingMore = false
            result.onSuccess { page ->
                albumsOffset = nextOffset + page.size
                albumsEnd = page.size < SubsonicClient.DEFAULT_ALBUM_PAGE_SIZE
                albums = (albums + page).distinctBy { it.id }
            }.onFailure {
                loadMoreError = "加载更多专辑失败，点击重试。"
            }
        }
    }

    LaunchedEffect(listState, section, detailRequest, submittedQuery, albums.size, albumsEnd, loading, loadingMore, loadMoreError) {
        if (section != SubsonicSection.ALBUMS || detailRequest != null || submittedQuery.isNotBlank() ||
            albumsEnd || loading || loadingMore || loadMoreError.isNotBlank() || albums.isEmpty()
        ) return@LaunchedEffect
        snapshotFlow {
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            lastVisible >= (albums.lastIndex - 5).coerceAtLeast(0)
        }.distinctUntilChanged().collect { nearEnd ->
            if (nearEnd) loadMoreAlbums()
        }
    }

    LaunchedEffect(client, section, submittedQuery, detailRequest) {
        val generation = ++requestGeneration
        songs = emptyList()
        albums = emptyList()
        artists = emptyList()
        playlists = emptyList()
        albumsOffset = 0
        albumsEnd = true
        loadingMore = false
        loadMoreError = ""
        message = ""
        if (client == null) {
            message = "此服务器已从设置中移除，请返回音乐服务器设置重新添加。"
            return@LaunchedEffect
        }

        loading = true
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val term = submittedQuery.trim()
                val detail = detailRequest
                val data = SubsonicLibraryData()
                when {
                    detail != null -> data.copy(songs = when (detail.kind) {
                        "album" -> client.albumSongs(detail.id)
                        "artist" -> client.artistSongs(detail.id)
                        else -> client.playlistSongs(detail.id)
                    })
                    term.isNotEmpty() -> {
                        when (section) {
                            // 按当前维度精准查询，避免每次搜索同时拉取歌曲、专辑和艺人三份数据。
                            SubsonicSection.SONGS -> data.copy(songs = client.searchSongs(term))
                            SubsonicSection.ALBUMS -> data.copy(albums = client.searchAlbums(term))
                            SubsonicSection.ARTISTS -> data.copy(artists = client.searchArtists(term))
                            SubsonicSection.PLAYLISTS -> data.copy(playlists = client.searchPlaylists(term, playlistCount = 100, playlistOffset = 0))
                            SubsonicSection.FAVORITES -> data.copy(songs = client.searchFavorites(term, songCount = 100, songOffset = 0))
                        }
                    }
                    else -> when (section) {
                        SubsonicSection.SONGS -> data
                        SubsonicSection.ALBUMS -> data.copy(albums = client.albumsPage(size = SubsonicClient.DEFAULT_ALBUM_PAGE_SIZE, offset = 0))
                        SubsonicSection.ARTISTS -> data.copy(artists = client.artists())
                        SubsonicSection.PLAYLISTS -> data.copy(playlists = client.playlists())
                        SubsonicSection.FAVORITES -> data.copy(songs = client.starred())
                    }
                }
            }
        }
        if (generation != requestGeneration) return@LaunchedEffect
        loading = false
        result.onSuccess { data ->
            songs = data.songs
            albums = data.albums
            artists = data.artists
            playlists = data.playlists
            if (detailRequest == null && submittedQuery.isBlank() && section == SubsonicSection.ALBUMS) {
                albumsOffset = data.albums.size
                albumsEnd = data.albums.size < SubsonicClient.DEFAULT_ALBUM_PAGE_SIZE
            }
        }.onFailure {
            message = "暂时无法读取服务器曲库。请检查服务器连接和账号权限后重试。"
        }
        if (result.isSuccess) {
            if (detailRequest != null && songs.isEmpty()) message = "这个列表暂时没有可播放的歌曲。"
            else if (submittedQuery.isNotBlank() && songs.isEmpty() && albums.isEmpty() && artists.isEmpty() && playlists.isEmpty()) {
                message = "没有找到匹配的内容。"
            } else if (section == SubsonicSection.SONGS && submittedQuery.isBlank() && detailRequest == null) {
                message = "搜索服务器中的歌曲，或浏览专辑、艺人和歌单。"
            }
        }
    }

    fun play(items: List<MediaMetadata>, index: Int, title: String) {
        if (index !in items.indices) return
        player?.playQueue(ListQueue(title = title, items = items, startIndex = index), replace = true)
    }

    ColumnWithContentPadding(Modifier.fillMaxSize()) {
        if (server != null) {
            Text(
                text = listOf(server.serverType.ifBlank { "Subsonic" }, server.name).joinToString(" · "),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp),
            )
        }

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            placeholder = { Text("搜索此服务器的曲库") },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            trailingIcon = {
                IconButton(onClick = { detailRequest = null; submittedQuery = query.trim() }) {
                    Icon(Icons.Rounded.Search, contentDescription = "搜索服务器")
                }
            },
            singleLine = true,
        )

        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SubsonicSection.entries.forEach { item ->
                FilterChip(
                    selected = section == item && detailRequest == null,
                    onClick = { detailRequest = null; section = item },
                    label = { Text(item.title) },
                )
            }
        }

        if (detailRequest != null) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = detailRequest?.title.orEmpty(),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                )
                IconButton(onClick = { play(songs, 0, detailRequest?.title.orEmpty()) }) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = "播放全部")
                }
                androidx.compose.material3.TextButton(onClick = { detailRequest = null }) { Text("返回") }
            }
        }

        if (loading) {
            CircularProgressIndicator(modifier = Modifier.align(Alignment.CenterHorizontally).padding(20.dp))
        }
        if (message.isNotBlank()) {
            Text(
                text = message,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }

        LazyColumn(state = listState, modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (songs.isNotEmpty()) {
                item(key = "play_all") {
                    androidx.compose.material3.TextButton(
                        onClick = { play(songs, 0, detailRequest?.title ?: "${server?.name.orEmpty()} · ${section.title}") },
                        modifier = Modifier.padding(horizontal = 8.dp),
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                        Text("播放全部 · ${songs.size} 首")
                    }
                }
                itemsIndexed(songs) { index, song ->
                    val downloaded by downloads.getDownload(song.id).collectAsState(initial = null)
                    val isFavorite = song.liked
                    val isSearchSongResult = detailRequest == null && submittedQuery.isNotBlank()
                    MediaMetadataListItem(
                        mediaMetadata = song,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (isSearchSongResult) {
                                    if (player != null && currentMedia?.id == song.id) {
                                        player.player.togglePlayPause()
                                    } else {
                                        player?.playSingleInCurrentQueue(song)
                                    }
                                } else {
                                    play(songs, index, detailRequest?.title ?: "${server?.name.orEmpty()} · ${section.title}")
                                }
                            },
                        isActive = currentMedia?.id == song.id,
                        isPlaying = isPlaying,
                        showLikedIcon = false,
                        preferredSize = 56,
                        trailingContent = {
                            IconButton(
                                onClick = {
                                    val clientForAction = client ?: return@IconButton
                                    val remoteId = song.sourceId ?: return@IconButton
                                    scope.launch {
                                        withContext(Dispatchers.IO) { clientForAction.star(remoteId, !isFavorite) }
                                        songs = songs.map { if (it.id == song.id) it.copy(liked = !isFavorite) else it }
                                    }
                                },
                            ) {
                                Icon(
                                    if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                    contentDescription = if (isFavorite) "取消收藏" else "收藏",
                                )
                            }
                            if (SourceCapabilities.canDownload(song)) {
                                IconButton(onClick = { if (downloaded != null) downloads.delete(song) else downloads.download(song) }) {
                                    Icon(
                                        if (downloaded != null) Icons.Rounded.CheckCircleOutline else Icons.Rounded.Download,
                                        contentDescription = if (downloaded != null) "删除离线歌曲" else "下载歌曲",
                                    )
                                }
                            }
                        },
                    )
                }
            }

            if (albums.isNotEmpty()) {
                itemsIndexed(albums, key = { _, album -> "album:${album.id}" }) { _, album ->
                    SubsonicBrowseRow(
                        title = album.title,
                        subtitle = listOfNotNull(album.artist, album.year?.toString(), album.songCount.takeIf { it > 0 }?.let { "$it 首" })
                            .joinToString(" · "),
                        artwork = SubsonicArtwork.reference(serverId, album.coverArt),
                        onClick = { detailRequest = SubsonicDetailRequest("album", album.id, album.title) },
                    )
                }
                if (detailRequest == null && submittedQuery.isBlank() && section == SubsonicSection.ALBUMS) {
                    if (loadingMore) {
                        item(key = "albums_loading_more") {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(16.dp),
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(24.dp))
                            }
                        }
                    } else if (loadMoreError.isNotBlank()) {
                        item(key = "albums_load_more_error") {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(8.dp),
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                androidx.compose.material3.TextButton(onClick = { loadMoreAlbums() }) {
                                    Text(loadMoreError)
                                }
                            }
                        }
                    }
                }
            }
            if (artists.isNotEmpty()) {
                itemsIndexed(artists, key = { _, artist -> "artist:${artist.id}" }) { _, artist ->
                    SubsonicBrowseRow(
                        title = artist.name,
                        subtitle = artist.albumCount.takeIf { it > 0 }?.let { "$it 张专辑" }.orEmpty(),
                        artwork = SubsonicArtwork.reference(serverId, artist.coverArt),
                        onClick = { detailRequest = SubsonicDetailRequest("artist", artist.id, artist.name) },
                    )
                }
            }
            if (playlists.isNotEmpty()) {
                itemsIndexed(playlists, key = { _, playlist -> "playlist:${playlist.id}" }) { _, playlist ->
                    SubsonicBrowseRow(
                        title = playlist.name,
                        subtitle = playlist.songCount.takeIf { it > 0 }?.let { "$it 首" }.orEmpty(),
                        artwork = SubsonicArtwork.reference(serverId, playlist.coverArt),
                        onClick = { detailRequest = SubsonicDetailRequest("playlist", playlist.id, playlist.name) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SubsonicBrowseRow(
    title: String,
    subtitle: String,
    artwork: String?,
    onClick: () -> Unit,
) {
    androidx.compose.material3.ListItem(
        headlineContent = { Text(title, maxLines = 1) },
        supportingContent = { if (subtitle.isNotBlank()) Text(subtitle, maxLines = 1) },
        leadingContent = {
            AsyncImage(
                model = artwork,
                contentDescription = null,
                modifier = Modifier.size(52.dp).padding(2.dp),
            )
        },
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    )
}
