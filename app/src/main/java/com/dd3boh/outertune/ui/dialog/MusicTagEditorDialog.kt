package com.dd3boh.outertune.ui.dialog

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.dd3boh.outertune.LocalDatabase
import com.dd3boh.outertune.LocalPlayerConnection
import com.dd3boh.outertune.R
import com.dd3boh.outertune.db.entities.LyricsEntity
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.models.artistDisplayText
import com.dd3boh.outertune.source.lx.ChineseScriptNormalizer
import com.dd3boh.outertune.source.tag.PublicTagSearchClient
import com.dd3boh.outertune.source.tag.ResolvedTagDetail
import com.dd3boh.outertune.source.tag.TagSearchCandidate
import com.dd3boh.outertune.source.tag.TagSearchSource
import com.dd3boh.outertune.ui.theme.AppShapes
import com.dd3boh.outertune.ui.theme.AppStyle
import com.dd3boh.outertune.ui.theme.SaltGroupedCard
import com.dd3boh.outertune.ui.theme.SaltIconActionButton
import com.dd3boh.outertune.ui.theme.SaltPrimaryActionButton
import com.dd3boh.outertune.ui.theme.SaltSecondaryActionButton
import com.dd3boh.outertune.ui.theme.SaltSectionTitle
import com.dd3boh.outertune.ui.utils.LocalMediaSaveRequest
import com.dd3boh.outertune.ui.utils.rememberLocalMediaSaver
import com.dd3boh.outertune.utils.CoverUpdate
import com.dd3boh.outertune.utils.EditableAudioTags
import com.dd3boh.outertune.utils.LocalArtworkPath
import com.dd3boh.outertune.utils.LocalArtworkVersions
import com.dd3boh.outertune.utils.LocalMediaFileWriter
import com.dd3boh.outertune.utils.LocalSaveOutcome
import com.dd3boh.outertune.utils.OfflineMediaAssetStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private sealed interface EditorCoverState {
    data class Original(
        val embeddedBytes: ByteArray? = null,
        val fallbackModel: Any? = null,
        val width: Int? = null,
        val height: Int? = null,
    ) : EditorCoverState

    data class Online(
        val url: String,
        val fetchedBytes: ByteArray? = null,
        val mimeType: String? = null,
        val width: Int? = null,
        val height: Int? = null,
    ) : EditorCoverState

    data class LocalPicked(
        val bytes: ByteArray,
        val mimeType: String,
        val width: Int? = null,
        val height: Int? = null,
    ) : EditorCoverState

    data object Removed : EditorCoverState
}

private data class TagEditorSnapshot(
    val title: String,
    val artist: String,
    val album: String,
    val year: String,
    val trackNumber: String,
    val discNumber: String,
    val genre: String,
    val albumArtist: String,
    val composer: String,
    val lyrics: String,
    val lyricsModified: Boolean,
    val coverState: EditorCoverState,
)

private enum class TagFieldKey {
    TITLE, ARTIST, ALBUM, YEAR, TRACK, DISC, GENRE, ALBUM_ARTIST, COMPOSER
}

@Composable
fun MusicTagEditorHost(
    mediaMetadata: MediaMetadata,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val database = LocalDatabase.current
    val playerConnection = LocalPlayerConnection.current
    val saver = rememberLocalMediaSaver()
    val coroutineScope = rememberCoroutineScope()
    val localPath = mediaMetadata.localPath?.takeIf(String::isNotBlank)

    var showSearchPage by remember(mediaMetadata.id) { mutableStateOf(false) }
    var isLoadingInitial by remember(mediaMetadata.id) { mutableStateOf(true) }
    var isSavingExternal by remember(mediaMetadata.id) { mutableStateOf(false) }

    var title by remember(mediaMetadata.id) { mutableStateOf(mediaMetadata.title) }
    var artist by remember(mediaMetadata.id) {
        mutableStateOf(mediaMetadata.artistDisplayText(" / "))
    }
    var album by remember(mediaMetadata.id) { mutableStateOf(mediaMetadata.album?.title.orEmpty()) }
    var year by remember(mediaMetadata.id) { mutableStateOf(mediaMetadata.year?.toString().orEmpty()) }
    var trackNumber by remember(mediaMetadata.id) { mutableStateOf("") }
    var discNumber by remember(mediaMetadata.id) { mutableStateOf("") }
    var genre by remember(mediaMetadata.id) {
        mutableStateOf(mediaMetadata.genre?.joinToString(" / ") { it.title }.orEmpty())
    }
    var albumArtist by remember(mediaMetadata.id) { mutableStateOf("") }
    var composer by remember(mediaMetadata.id) { mutableStateOf("") }
    var lyrics by remember(mediaMetadata.id) { mutableStateOf("") }
    var lyricsModified by remember(mediaMetadata.id) { mutableStateOf(false) }

    val initialCoverFallback: Any? = remember(mediaMetadata.id, localPath) {
        when {
            !mediaMetadata.thumbnailUrl.isNullOrBlank() && mediaMetadata.thumbnailUrl.startsWith("/") ->
                LocalArtworkPath(mediaMetadata.thumbnailUrl, 480, 480, LocalArtworkVersions.versionOf(mediaMetadata.thumbnailUrl))
            !mediaMetadata.thumbnailUrl.isNullOrBlank() -> mediaMetadata.thumbnailUrl
            localPath != null -> LocalArtworkPath(localPath, 480, 480, LocalArtworkVersions.versionOf(localPath))
            else -> null
        }
    }
    var coverState by remember(mediaMetadata.id) {
        mutableStateOf<EditorCoverState>(EditorCoverState.Original(fallbackModel = initialCoverFallback))
    }

    var updatedFields by remember(mediaMetadata.id) { mutableStateOf<Set<TagFieldKey>>(emptySet()) }
    var echoSourceLabel by remember(mediaMetadata.id) { mutableStateOf<String?>(null) }
    var snapshotBeforeEcho by remember(mediaMetadata.id) { mutableStateOf<TagEditorSnapshot?>(null) }
    var initialSnapshot by remember(mediaMetadata.id) { mutableStateOf<TagEditorSnapshot?>(null) }

    fun captureSnapshot() = TagEditorSnapshot(
        title = title,
        artist = artist,
        album = album,
        year = year,
        trackNumber = trackNumber,
        discNumber = discNumber,
        genre = genre,
        albumArtist = albumArtist,
        composer = composer,
        lyrics = lyrics,
        lyricsModified = lyricsModified,
        coverState = coverState,
    )

    fun restoreSnapshot(snap: TagEditorSnapshot) {
        title = snap.title
        artist = snap.artist
        album = snap.album
        year = snap.year
        trackNumber = snap.trackNumber
        discNumber = snap.discNumber
        genre = snap.genre
        albumArtist = snap.albumArtist
        composer = snap.composer
        lyrics = snap.lyrics
        lyricsModified = snap.lyricsModified
        coverState = snap.coverState
        updatedFields = emptySet()
        echoSourceLabel = null
    }

    suspend fun loadInitialFromFile() {
        isLoadingInitial = true
        try {
            val fileTags = if (localPath != null) {
                LocalMediaFileWriter.readEditableTagsFromAudio(localPath)
            } else {
                EditableAudioTags()
            }
            val offlineLyrics = withContext(Dispatchers.IO) {
                OfflineMediaAssetStore.readLyrics(context, mediaMetadata.id, localPath)
            }
            val offlineCover = withContext(Dispatchers.IO) {
                OfflineMediaAssetStore.findCoverFile(context, mediaMetadata.id, localPath)
            }

            title = fileTags.title.ifBlank { mediaMetadata.title }
            artist = fileTags.artist.ifBlank { mediaMetadata.artistDisplayText(" / ") }
            album = fileTags.album.ifBlank { mediaMetadata.album?.title.orEmpty() }
            year = fileTags.year.ifBlank { mediaMetadata.year?.toString().orEmpty() }
            trackNumber = fileTags.trackNumber
            discNumber = fileTags.discNumber
            genre = fileTags.genre.ifBlank { mediaMetadata.genre?.joinToString(" / ") { it.title }.orEmpty() }
            albumArtist = fileTags.albumArtist
            composer = fileTags.composer
            lyrics = fileTags.lyrics.ifBlank { offlineLyrics.orEmpty() }
            lyricsModified = false

            val managedCoverFile = withContext(Dispatchers.IO) {
                mediaMetadata.thumbnailUrl
                    ?.takeIf { OfflineMediaAssetStore.isManagedCoverPath(context, it) }
                    ?.let { java.io.File(it) }
                    ?.takeIf { it.isFile && it.canRead() }
            }
            val preferOfflineCover = managedCoverFile != null
            val offlineBytes = withContext(Dispatchers.IO) {
                val targetFile = managedCoverFile ?: if (fileTags.embeddedCoverBytes == null) offlineCover else null
                targetFile?.let { runCatching { it.readBytes() }.getOrNull()?.takeIf { b -> b.isNotEmpty() } }
            }
            val offlineDims = offlineBytes?.let(LocalMediaFileWriter::decodeImageDimensions)

            coverState = if (preferOfflineCover && offlineBytes != null) {
                EditorCoverState.Original(
                    embeddedBytes = offlineBytes,
                    fallbackModel = initialCoverFallback,
                    width = offlineDims?.first,
                    height = offlineDims?.second,
                )
            } else {
                EditorCoverState.Original(
                    embeddedBytes = fileTags.embeddedCoverBytes ?: offlineBytes,
                    fallbackModel = initialCoverFallback,
                    width = fileTags.embeddedCoverWidth ?: offlineDims?.first,
                    height = fileTags.embeddedCoverHeight ?: offlineDims?.second,
                )
            }
            updatedFields = emptySet()
            echoSourceLabel = null
            snapshotBeforeEcho = null
            initialSnapshot = captureSnapshot()
        } finally {
            isLoadingInitial = false
        }
    }

    LaunchedEffect(mediaMetadata.id, localPath) {
        loadInitialFromFile()
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        coroutineScope.launch {
            val picked = LocalMediaFileWriter.readImageBytesFromUri(context, uri)
            if (picked == null) {
                Toast.makeText(context, "无法读取所选图片，请换一张 JPG/PNG/WebP 图片", Toast.LENGTH_SHORT).show()
                return@launch
            }
            val (bytes, mime) = picked
            val dims = withContext(Dispatchers.Default) { LocalMediaFileWriter.decodeImageDimensions(bytes) }
            coverState = EditorCoverState.LocalPicked(
                bytes = bytes,
                mimeType = mime,
                width = dims?.first,
                height = dims?.second,
            )
        }
    }

    fun applyEchoDetail(detail: ResolvedTagDetail) {
        snapshotBeforeEcho = captureSnapshot()
        val changed = HashSet<TagFieldKey>()
        fun applyField(key: TagFieldKey, current: String, incoming: String, assign: (String) -> Unit) {
            val clean = incoming.trim()
            if (clean.isNotBlank() && clean != current.trim()) {
                assign(clean)
                changed.add(key)
            }
        }
        applyField(TagFieldKey.TITLE, title, detail.title) { title = it }
        applyField(TagFieldKey.ARTIST, artist, detail.artist) { artist = it }
        applyField(TagFieldKey.ALBUM, album, detail.album) { album = it }
        applyField(TagFieldKey.YEAR, year, detail.year) { year = it }
        applyField(TagFieldKey.TRACK, trackNumber, detail.trackNumber) { trackNumber = it }
        applyField(TagFieldKey.DISC, discNumber, detail.discNumber) { discNumber = it }
        applyField(TagFieldKey.GENRE, genre, detail.genre) { genre = it }
        applyField(TagFieldKey.ALBUM_ARTIST, albumArtist, detail.albumArtist) { albumArtist = it }
        applyField(TagFieldKey.COMPOSER, composer, detail.composer) { composer = it }

        if (!detail.lyrics.isNullOrBlank()) {
            lyrics = detail.lyrics
            lyricsModified = true
        }
        val coverUrl = detail.coverUrl?.takeIf(String::isNotBlank)
        if (coverUrl != null) {
            coverState = EditorCoverState.Online(url = coverUrl)
            // 后台拉取选中封面的真实字节与尺寸，既可在图1准确显示分辨率，保存时也无需重复下载。
            coroutineScope.launch {
                val fetched = withContext(Dispatchers.IO) { OfflineMediaAssetStore.fetchCoverBytes(coverUrl) }
                if (fetched != null) {
                    val dims = withContext(Dispatchers.Default) {
                        LocalMediaFileWriter.decodeImageDimensions(fetched.first)
                    }
                    val currentCover = coverState
                    if (currentCover is EditorCoverState.Online && currentCover.url == coverUrl) {
                        coverState = currentCover.copy(
                            fetchedBytes = fetched.first,
                            mimeType = fetched.second,
                            width = dims?.first,
                            height = dims?.second,
                        )
                    }
                }
            }
        }
        updatedFields = changed
        echoSourceLabel = detail.sourceBadge
        showSearchPage = false
    }

    fun triggerSave() {
        if (title.isBlank()) {
            Toast.makeText(context, "歌名不能为空", Toast.LENGTH_SHORT).show()
            return
        }
        if (saver.isBusy || isSavingExternal) return

        val tagsSnapshot = EditableAudioTags(
            title = title.trim(),
            artist = artist.trim(),
            album = album.trim(),
            year = year.trim(),
            trackNumber = trackNumber.trim(),
            discNumber = discNumber.trim(),
            genre = genre.trim(),
            albumArtist = albumArtist.trim(),
            composer = composer.trim(),
            lyrics = lyrics,
        )
        val currentCover = coverState
        val currentLyrics = lyrics
        val lyricsWasModified = lyricsModified

        if (localPath == null) {
            // 在线歌曲：保存封面与歌词到应用离线存储与数据库。
            isSavingExternal = true
            coroutineScope.launch {
                try {
                    var newThumb: String? = null
                    when (currentCover) {
                        is EditorCoverState.LocalPicked -> {
                            val saved = withContext(Dispatchers.IO) {
                                OfflineMediaAssetStore.saveCoverBytes(
                                    context,
                                    mediaMetadata.id,
                                    null,
                                    currentCover.bytes,
                                    currentCover.mimeType,
                                )
                            }
                            newThumb = saved?.absolutePath
                        }
                        is EditorCoverState.Online -> {
                            val bytesPair = currentCover.fetchedBytes?.let { it to (currentCover.mimeType ?: "image/jpeg") }
                                ?: withContext(Dispatchers.IO) { OfflineMediaAssetStore.fetchCoverBytes(currentCover.url) }
                            val saved = if (bytesPair != null) {
                                withContext(Dispatchers.IO) {
                                    OfflineMediaAssetStore.saveCoverBytes(
                                        context,
                                        mediaMetadata.id,
                                        null,
                                        bytesPair.first,
                                        bytesPair.second,
                                    )
                                }
                            } else null
                            newThumb = saved?.absolutePath ?: currentCover.url
                        }
                        EditorCoverState.Removed -> {
                            withContext(Dispatchers.IO) {
                                OfflineMediaAssetStore.deleteCover(context, mediaMetadata.id, null)
                            }
                        }
                        is EditorCoverState.Original -> Unit
                    }

                    if (newThumb != null) {
                        LocalArtworkVersions.bump(context, mediaMetadata.thumbnailUrl, newThumb)
                        withContext(Dispatchers.IO) {
                            database.updateThumbnailUrl(mediaMetadata.id, newThumb)
                        }
                        playerConnection?.updateLocalCover(mediaMetadata.id, newThumb)
                    } else if (currentCover is EditorCoverState.Removed) {
                        LocalArtworkVersions.bump(context, mediaMetadata.thumbnailUrl)
                    }
                    if (lyricsWasModified && currentLyrics.isNotBlank()) {
                        withContext(Dispatchers.IO) {
                            OfflineMediaAssetStore.saveLyrics(context, mediaMetadata.id, null, currentLyrics)
                        }
                        withContext(Dispatchers.IO) {
                            database.upsert(LyricsEntity(mediaMetadata.id, currentLyrics))
                        }
                    }
                    Toast.makeText(context, "已应用封面与歌词到当前歌曲", Toast.LENGTH_SHORT).show()
                    onDismiss()
                } finally {
                    isSavingExternal = false
                }
            }
            return
        }

        // 本地音频：下载在线封面（如有）后，通过 TagLib 安全暂存副本一次性原子写入全部标签、封面与歌词。
        var resolvedCoverBytes: Pair<ByteArray, String>? = null
        saver.save(
            LocalMediaSaveRequest(
                write = write@{
                    val coverUpdate = when (currentCover) {
                        is EditorCoverState.Original -> CoverUpdate.Keep
                        EditorCoverState.Removed -> CoverUpdate.Remove
                        is EditorCoverState.LocalPicked -> {
                            resolvedCoverBytes = currentCover.bytes to currentCover.mimeType
                            CoverUpdate.Replace(currentCover.bytes, currentCover.mimeType)
                        }
                        is EditorCoverState.Online -> {
                            val fetched = currentCover.fetchedBytes?.let {
                                it to (currentCover.mimeType ?: "image/jpeg")
                            } ?: OfflineMediaAssetStore.fetchCoverBytes(currentCover.url)
                            ?: return@write LocalSaveOutcome.Failure("新封面下载失败，请检查网络或重新选择封面")
                            resolvedCoverBytes = fetched
                            CoverUpdate.Replace(fetched.first, fetched.second)
                        }
                    }
                    LocalMediaFileWriter.writeAllTagsIntoAudio(
                        context = context,
                        audioPath = localPath,
                        tags = tagsSnapshot,
                        lyricsModified = lyricsWasModified,
                        coverUpdate = coverUpdate,
                    )
                },
                keepInApp = {
                    var kept = false
                    resolvedCoverBytes?.let { (bytes, mime) ->
                        val saved = withContext(Dispatchers.IO) {
                            OfflineMediaAssetStore.saveCoverBytes(context, mediaMetadata.id, localPath, bytes, mime)
                        }
                        if (saved != null) {
                            kept = true
                            val savedPath = saved.absolutePath
                            LocalArtworkVersions.bump(context, localPath, savedPath, mediaMetadata.thumbnailUrl)
                            withContext(Dispatchers.IO) {
                                database.updateThumbnailUrl(mediaMetadata.id, savedPath)
                            }
                            playerConnection?.updateLocalCover(mediaMetadata.id, savedPath)
                        }
                    }
                    if (lyricsWasModified && currentLyrics.isNotBlank()) {
                        kept = withContext(Dispatchers.IO) {
                            OfflineMediaAssetStore.saveLyrics(context, mediaMetadata.id, localPath, currentLyrics) != null
                        } || kept
                    }
                    kept
                },
                onSaved = {
                    coroutineScope.launch {
                        if (currentCover is EditorCoverState.Removed) {
                            val previousOfflinePath = withContext(Dispatchers.IO) {
                                OfflineMediaAssetStore.findCoverFile(context, mediaMetadata.id, localPath)?.absolutePath
                                    .also { OfflineMediaAssetStore.deleteCover(context, mediaMetadata.id, localPath) }
                            }
                            LocalArtworkVersions.bump(context, localPath, previousOfflinePath, mediaMetadata.thumbnailUrl)
                            withContext(Dispatchers.IO) {
                                database.updateThumbnailUrl(mediaMetadata.id, localPath)
                            }
                            playerConnection?.updateLocalCover(mediaMetadata.id, localPath)
                        } else {
                            resolvedCoverBytes?.let { (bytes, mime) ->
                                val savedCover = withContext(Dispatchers.IO) {
                                    OfflineMediaAssetStore.saveCoverBytes(context, mediaMetadata.id, localPath, bytes, mime)
                                }
                                // 精确递增受影响路径的封面版本号，触发列表页与播放页同步重新加载。
                                LocalArtworkVersions.bump(
                                    context,
                                    localPath,
                                    savedCover?.absolutePath,
                                    mediaMetadata.thumbnailUrl,
                                )
                                withContext(Dispatchers.IO) {
                                    database.updateThumbnailUrl(mediaMetadata.id, localPath)
                                }
                                playerConnection?.updateLocalCover(mediaMetadata.id, localPath)
                            }
                        }

                        if (lyricsWasModified) {
                            withContext(Dispatchers.IO) {
                                if (currentLyrics.isBlank()) {
                                    OfflineMediaAssetStore.deleteLyrics(context, mediaMetadata.id, localPath)
                                } else {
                                    OfflineMediaAssetStore.saveLyrics(context, mediaMetadata.id, localPath, currentLyrics)
                                }
                            }
                            withContext(Dispatchers.IO) {
                                if (currentLyrics.isBlank()) {
                                    database.delete(LyricsEntity(mediaMetadata.id, ""))
                                } else {
                                    database.upsert(LyricsEntity(mediaMetadata.id, currentLyrics))
                                }
                            }
                        }

                        playerConnection?.refreshLocalMetadata(mediaMetadata.id)
                        Toast.makeText(context, "音乐标签已写入歌曲文件", Toast.LENGTH_SHORT).show()
                        onDismiss()
                    }
                },
            )
        )
    }

    Dialog(
        onDismissRequest = {
            if (showSearchPage) showSearchPage = false else onDismiss()
        },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
        ) {
            BackHandler {
                if (showSearchPage) {
                    showSearchPage = false
                } else {
                    onDismiss()
                }
            }

            AnimatedContent(
                targetState = showSearchPage,
                transitionSpec = {
                    if (targetState) {
                        slideInHorizontally { it } togetherWith slideOutHorizontally { -it / 3 }
                    } else {
                        slideInHorizontally { -it / 3 } togetherWith slideOutHorizontally { it }
                    }
                },
                label = "tag_editor_pages",
            ) { inSearch ->
                if (inSearch) {
                    TagSearchPage(
                        initialQuery = buildString {
                            append(title.trim())
                            val cleanArtist = artist.trim()
                            if (cleanArtist.isNotBlank()) {
                                append(' ')
                                append(cleanArtist)
                            }
                        }.trim(),
                        referenceTitle = title,
                        referenceArtist = artist,
                        onBack = { showSearchPage = false },
                        onCandidateSelected = ::applyEchoDetail,
                    )
                } else {
                    TagEditorMainPage(
                        isLocalSong = localPath != null,
                        isLoading = isLoadingInitial,
                        isSaving = saver.isBusy || isSavingExternal,
                        title = title,
                        artist = artist,
                        album = album,
                        year = year,
                        trackNumber = trackNumber,
                        discNumber = discNumber,
                        genre = genre,
                        albumArtist = albumArtist,
                        composer = composer,
                        lyrics = lyrics,
                        lyricsModified = lyricsModified,
                        coverState = coverState,
                        updatedFields = updatedFields,
                        echoSourceLabel = echoSourceLabel,
                        onTitleChange = { title = it },
                        onArtistChange = { artist = it },
                        onAlbumChange = { album = it },
                        onYearChange = { year = it.filter(Char::isDigit).take(4) },
                        onTrackChange = { trackNumber = it.filter(Char::isDigit).take(4) },
                        onDiscChange = { discNumber = it.filter(Char::isDigit).take(3) },
                        onGenreChange = { genre = it },
                        onAlbumArtistChange = { albumArtist = it },
                        onComposerChange = { composer = it },
                        onLyricsChange = {
                            lyrics = it
                            lyricsModified = true
                        },
                        onClearLyrics = {
                            lyrics = ""
                            lyricsModified = true
                        },
                        onPickLocalCover = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        onRemoveCover = { coverState = EditorCoverState.Removed },
                        onUndoEcho = { snapshotBeforeEcho?.let(::restoreSnapshot) },
                        onResetAll = { initialSnapshot?.let(::restoreSnapshot) },
                        onReloadFromFile = {
                            coroutineScope.launch { loadInitialFromFile() }
                        },
                        onOpenSearch = { showSearchPage = true },
                        onSave = ::triggerSave,
                        onBack = onDismiss,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TagEditorMainPage(
    isLocalSong: Boolean,
    isLoading: Boolean,
    isSaving: Boolean,
    title: String,
    artist: String,
    album: String,
    year: String,
    trackNumber: String,
    discNumber: String,
    genre: String,
    albumArtist: String,
    composer: String,
    lyrics: String,
    lyricsModified: Boolean,
    coverState: EditorCoverState,
    updatedFields: Set<TagFieldKey>,
    echoSourceLabel: String?,
    onTitleChange: (String) -> Unit,
    onArtistChange: (String) -> Unit,
    onAlbumChange: (String) -> Unit,
    onYearChange: (String) -> Unit,
    onTrackChange: (String) -> Unit,
    onDiscChange: (String) -> Unit,
    onGenreChange: (String) -> Unit,
    onAlbumArtistChange: (String) -> Unit,
    onComposerChange: (String) -> Unit,
    onLyricsChange: (String) -> Unit,
    onClearLyrics: () -> Unit,
    onPickLocalCover: () -> Unit,
    onRemoveCover: () -> Unit,
    onUndoEcho: () -> Unit,
    onResetAll: () -> Unit,
    onReloadFromFile: () -> Unit,
    onOpenSearch: () -> Unit,
    onSave: () -> Unit,
    onBack: () -> Unit,
) {
    val surfaces = AppStyle.surfaces
    val colors = MaterialTheme.colorScheme
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showCoverSheet by remember { mutableStateOf(false) }
    var showCoverPreview by remember { mutableStateOf(false) }
    var showLyricsSheet by remember { mutableStateOf(false) }

    val coverPreviewModel: Any? = remember(coverState) {
        when (coverState) {
            is EditorCoverState.Original -> coverState.embeddedBytes ?: coverState.fallbackModel
            is EditorCoverState.Online -> coverState.fetchedBytes ?: coverState.url
            is EditorCoverState.LocalPicked -> coverState.bytes
            EditorCoverState.Removed -> null
        }
    }
    val coverStatusText = remember(coverState) {
        when (coverState) {
            is EditorCoverState.Original -> {
                val dims = if (coverState.width != null && coverState.height != null) {
                    " · ${coverState.width}×${coverState.height}"
                } else ""
                if (coverState.embeddedBytes != null) "内嵌封面$dims" else if (coverState.fallbackModel != null) "当前封面$dims" else "暂无封面"
            }
            is EditorCoverState.Online -> {
                val dims = if (coverState.width != null && coverState.height != null) {
                    " · ${coverState.width}×${coverState.height}"
                } else ""
                "待写入新封面$dims"
            }
            is EditorCoverState.LocalPicked -> {
                val dims = if (coverState.width != null && coverState.height != null) {
                    " · ${coverState.width}×${coverState.height}"
                } else ""
                "已选本地图片$dims"
            }
            EditorCoverState.Removed -> "已标记移除封面"
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .navigationBarsPadding(),
    ) {
        // 顶部沉浸式封面头图区 + 悬浮操作按钮（使用外层 Box 避免按钮热区被裁剪）
        Box(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(228.dp)
                    .background(Color(0xFF1F191C)),
            ) {
                if (coverPreviewModel != null) {
                    AsyncImage(
                        model = coverPreviewModel,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .blur(24.dp),
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Black.copy(alpha = 0.45f),
                                    Color.Black.copy(alpha = 0.25f),
                                    Color.Black.copy(alpha = 0.78f),
                                )
                            )
                        )
                )

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        GlassIconButton(
                            onClick = onBack,
                            contentDescription = "返回",
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null, tint = Color.White)
                        }
                        Text(
                            text = "标签编辑",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                        )
                        Box {
                            GlassIconButton(
                                onClick = { showOverflowMenu = true },
                                contentDescription = "更多",
                            ) {
                                Icon(Icons.Rounded.MoreVert, contentDescription = null, tint = Color.White)
                            }
                            DropdownMenu(
                                expanded = showOverflowMenu,
                                onDismissRequest = { showOverflowMenu = false },
                            ) {
                                if (isLocalSong) {
                                    DropdownMenuItem(
                                        text = { Text("从文件重读标签") },
                                        leadingIcon = { Icon(Icons.Rounded.Refresh, contentDescription = null) },
                                        onClick = {
                                            showOverflowMenu = false
                                            onReloadFromFile()
                                        },
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("恢复修改前状态") },
                                    leadingIcon = { Icon(Icons.Rounded.DeleteOutline, contentDescription = null) },
                                    onClick = {
                                        showOverflowMenu = false
                                        onResetAll()
                                    },
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 4.dp, end = 4.dp, bottom = 18.dp),
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        // 可点击封面卡片（彻底解决原版封面点不动问题）
                        Box(
                            modifier = Modifier
                                .size(88.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .border(1.5.dp, Color.White.copy(alpha = 0.42f), RoundedCornerShape(10.dp))
                                .background(Color.White.copy(alpha = 0.08f))
                                .clickable { showCoverSheet = true },
                        ) {
                            AsyncImage(
                                model = coverPreviewModel,
                                contentDescription = "专辑封面",
                                contentScale = ContentScale.Crop,
                                fallback = painterResource(R.drawable.default_album_cover),
                                error = painterResource(R.drawable.default_album_cover),
                                modifier = Modifier.fillMaxSize(),
                            )
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = Color.Black.copy(alpha = 0.72f),
                                border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.28f)),
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(4.dp),
                            ) {
                                Text(
                                    text = "换封面",
                                    color = Color.White,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(bottom = 8.dp),
                        ) {
                            Text(
                                text = title.ifBlank { "未知歌曲" },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val sub = listOf(artist, album).filter { it.isNotBlank() }.joinToString(" · ")
                            if (sub.isNotBlank()) {
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = sub,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.78f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Surface(
                                shape = AppShapes.Small,
                                color = Color.White.copy(alpha = 0.16f),
                            ) {
                                Text(
                                    text = coverStatusText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                        }
                    }
                }
            }

            // 三枚悬浮操作按钮：词 / 搜索 / 保存（落在 hero 下沿，无裁剪问题）
            Row(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(top = 204.dp, end = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    onClick = { showLyricsSheet = true },
                    shape = RoundedCornerShape(14.dp),
                    color = surfaces.cardBackground,
                    border = BorderStroke(1.dp, surfaces.activeRowBorder),
                    shadowElevation = 4.dp,
                    modifier = Modifier.height(42.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(horizontal = 12.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Lyrics,
                                contentDescription = null,
                                tint = colors.primary,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = "词",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.primary,
                            )
                        }
                        if (lyrics.isNotBlank() || lyricsModified) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(5.dp)
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF16A34A)),
                            )
                        }
                    }
                }

                SaltPrimaryActionButton(
                    onClick = onOpenSearch,
                    height = 42.dp,
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(17.dp))
                    Text("搜索")
                }

                SaltPrimaryActionButton(
                    onClick = onSave,
                    enabled = !isSaving && !isLoading && title.isNotBlank(),
                    height = 42.dp,
                    shape = RoundedCornerShape(14.dp),
                ) {
                    if (isSaving) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = colors.onPrimary,
                        )
                    } else {
                        Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(17.dp))
                    }
                    Text(if (isSaving) "保存中" else "保存")
                }
            }
        }

        // 表单内容区
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (!isLocalSong) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = surfaces.cardBackground,
                    border = AppStyle.hairlineBorder,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "当前为在线歌曲，无法修改原始音频文件标签；仍可通过「搜索」匹配并应用封面与歌词。",
                        style = MaterialTheme.typography.bodySmall,
                        color = surfaces.subText,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    )
                }
            }

            if (echoSourceLabel != null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = surfaces.activeRowBackground,
                    border = BorderStroke(0.5.dp, surfaces.activeRowBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "已回显来自 $echoSourceLabel 的标签与封面，核对后点击「保存」写入",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = onUndoEcho,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        ) {
                            Text("撤销", fontSize = 12.5.sp)
                        }
                    }
                }
            }

            if (isLoading) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("正在读取音频内嵌标签…", style = MaterialTheme.typography.bodySmall, color = surfaces.subText)
                }
            }

            SaltSectionTitle("基础信息")
            SaltGroupedCard {
                TagFieldRow(
                    label = "标题",
                    value = title,
                    placeholder = "输入歌曲标题",
                    isUpdated = TagFieldKey.TITLE in updatedFields,
                    onValueChange = onTitleChange,
                    showWrench = true,
                )
                HorizontalDivider(thickness = 0.5.dp, color = surfaces.hairlineColor)
                TagFieldRow(
                    label = "艺术家",
                    value = artist,
                    placeholder = "多个歌手用 / 分隔",
                    isUpdated = TagFieldKey.ARTIST in updatedFields,
                    onValueChange = onArtistChange,
                    showWrench = true,
                )
                HorizontalDivider(thickness = 0.5.dp, color = surfaces.hairlineColor)
                TagFieldRow(
                    label = "专辑",
                    value = album,
                    placeholder = "输入专辑名称",
                    isUpdated = TagFieldKey.ALBUM in updatedFields,
                    onValueChange = onAlbumChange,
                    showWrench = true,
                )
                HorizontalDivider(thickness = 0.5.dp, color = surfaces.hairlineColor)
                TagFieldRow(
                    label = "年份",
                    value = year,
                    placeholder = "例如 2007",
                    isUpdated = TagFieldKey.YEAR in updatedFields,
                    onValueChange = onYearChange,
                    keyboardType = KeyboardType.Number,
                    showWrench = true,
                )
            }

            SaltSectionTitle("曲目与发行信息")
            SaltGroupedCard {
                Row(modifier = Modifier.fillMaxWidth()) {
                    Box(modifier = Modifier.weight(1f)) {
                        TagFieldRow(
                            label = "音轨号",
                            value = trackNumber,
                            placeholder = "如 1",
                            isUpdated = TagFieldKey.TRACK in updatedFields,
                            onValueChange = onTrackChange,
                            keyboardType = KeyboardType.Number,
                            showWrench = false,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .width(0.5.dp)
                            .height(60.dp)
                            .background(surfaces.hairlineColor)
                    )
                    Box(modifier = Modifier.weight(1f)) {
                        TagFieldRow(
                            label = "碟号",
                            value = discNumber,
                            placeholder = "如 1",
                            isUpdated = TagFieldKey.DISC in updatedFields,
                            onValueChange = onDiscChange,
                            keyboardType = KeyboardType.Number,
                            showWrench = false,
                        )
                    }
                }
                HorizontalDivider(thickness = 0.5.dp, color = surfaces.hairlineColor)
                TagFieldRow(
                    label = "风格",
                    value = genre,
                    placeholder = "如 Pop / 佛教音乐",
                    isUpdated = TagFieldKey.GENRE in updatedFields,
                    onValueChange = onGenreChange,
                    showWrench = true,
                )
                HorizontalDivider(thickness = 0.5.dp, color = surfaces.hairlineColor)
                TagFieldRow(
                    label = "专辑艺术家",
                    value = albumArtist,
                    placeholder = "输入专辑艺术家",
                    isUpdated = TagFieldKey.ALBUM_ARTIST in updatedFields,
                    onValueChange = onAlbumArtistChange,
                    showWrench = true,
                    syncArtistValue = artist.takeIf { it.isNotBlank() },
                )
                HorizontalDivider(thickness = 0.5.dp, color = surfaces.hairlineColor)
                TagFieldRow(
                    label = "作曲",
                    value = composer,
                    placeholder = "输入作曲人",
                    isUpdated = TagFieldKey.COMPOSER in updatedFields,
                    onValueChange = onComposerChange,
                    showWrench = true,
                )
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    if (showCoverSheet) {
        ModalBottomSheet(
            onDismissRequest = { showCoverSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            shape = AppShapes.BottomSheetTop,
            containerColor = surfaces.sheetBackground,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "专辑封面操作",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                SaltGroupedCard {
                    CoverActionRow(
                        icon = Icons.Rounded.Search,
                        title = "在线搜索匹配标签与高清封面",
                        trailing = "进入搜索",
                        onClick = {
                            showCoverSheet = false
                            onOpenSearch()
                        },
                    )
                    HorizontalDivider(thickness = 0.5.dp, color = surfaces.hairlineColor)
                    CoverActionRow(
                        icon = Icons.Rounded.PhotoLibrary,
                        title = "从本地相册选择图片",
                        trailing = "JPG / PNG",
                        onClick = {
                            showCoverSheet = false
                            onPickLocalCover()
                        },
                    )
                    if (coverPreviewModel != null) {
                        HorizontalDivider(thickness = 0.5.dp, color = surfaces.hairlineColor)
                        CoverActionRow(
                            icon = Icons.Rounded.ZoomIn,
                            title = "查看大图预览",
                            trailing = coverStatusText,
                            onClick = {
                                showCoverSheet = false
                                showCoverPreview = true
                            },
                        )
                    }
                    if (isLocalSong && coverPreviewModel != null) {
                        HorizontalDivider(thickness = 0.5.dp, color = surfaces.hairlineColor)
                        CoverActionRow(
                            icon = Icons.Rounded.DeleteOutline,
                            title = "移除内嵌封面",
                            trailing = "保存后生效",
                            tint = colors.error,
                            onClick = {
                                showCoverSheet = false
                                onRemoveCover()
                            },
                        )
                    }
                }
            }
        }
    }

    if (showCoverPreview && coverPreviewModel != null) {
        Dialog(onDismissRequest = { showCoverPreview = false }) {
            Surface(
                shape = AppShapes.Large,
                color = surfaces.sheetBackground,
                border = AppStyle.hairlineBorder,
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    AsyncImage(
                        model = coverPreviewModel,
                        contentDescription = "封面预览",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .clip(AppShapes.Medium),
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(coverStatusText, style = MaterialTheme.typography.bodySmall, color = surfaces.subText)
                        TextButton(onClick = { showCoverPreview = false }) { Text("关闭") }
                    }
                }
            }
        }
    }

    if (showLyricsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showLyricsSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            shape = AppShapes.BottomSheetTop,
            containerColor = surfaces.sheetBackground,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp)
                    .imePadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "内嵌歌词 (LYRICS)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Row {
                        if (lyrics.isNotBlank()) {
                            TextButton(onClick = onClearLyrics) { Text("清空") }
                        }
                        TextButton(onClick = { showLyricsSheet = false }) { Text("完成") }
                    }
                }
                OutlinedTextField(
                    value = lyrics,
                    onValueChange = onLyricsChange,
                    placeholder = { Text("暂无歌词；可在「搜索」里选择带「词」的结果自动带回，或手动粘贴 LRC 歌词") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 180.dp, max = 300.dp),
                    shape = AppShapes.Medium,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagSearchPage(
    initialQuery: String,
    referenceTitle: String,
    referenceArtist: String,
    onBack: () -> Unit,
    onCandidateSelected: (ResolvedTagDetail) -> Unit,
) {
    val surfaces = AppStyle.surfaces
    val colors = MaterialTheme.colorScheme
    val coroutineScope = rememberCoroutineScope()
    val keyboardController = LocalSoftwareKeyboardController.current

    var query by remember { mutableStateOf(initialQuery) }
    var selectedSource by remember { mutableStateOf<TagSearchSource?>(null) }
    var results by remember { mutableStateOf<List<TagSearchCandidate>>(emptyList()) }
    var currentPage by remember { mutableIntStateOf(1) }
    var hasMore by remember { mutableStateOf(false) }
    var isSearching by remember { mutableStateOf(false) }
    var isLoadingMore by remember { mutableStateOf(false) }
    var isFetchingDetail by remember { mutableStateOf(false) }
    var searchRevision by remember { mutableIntStateOf(0) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    fun executeSearch(reset: Boolean) {
        val clean = query.trim()
        if (clean.isEmpty()) return
        keyboardController?.hide()
        val targetPage = if (reset) 1 else currentPage + 1
        val rev = if (reset) ++searchRevision else searchRevision
        if (reset) {
            isSearching = true
            isLoadingMore = false
            errorMessage = null
        } else {
            isLoadingMore = true
        }
        coroutineScope.launch {
            try {
                val pageResult = PublicTagSearchClient.search(
                    query = clean,
                    sourceFilter = selectedSource,
                    page = targetPage,
                )
                if (rev != searchRevision) return@launch
                results = if (reset) {
                    pageResult.items
                } else {
                    (results + pageResult.items).distinctBy { it.id }
                }
                currentPage = targetPage
                hasMore = pageResult.hasMore
                if (results.isEmpty()) {
                    errorMessage = "未找到匹配的标签结果，请尝试精简关键词或切换音源"
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                if (rev == searchRevision && reset) {
                    errorMessage = "搜索失败，请检查网络连接后重试"
                }
            } finally {
                if (rev == searchRevision) {
                    isSearching = false
                    isLoadingMore = false
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        if (initialQuery.isNotBlank()) {
            executeSearch(reset = true)
        }
    }

    Box(modifier = Modifier.fillMaxSize().navigationBarsPadding()) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 固定 SaltUI 搜索顶栏
            Surface(
                color = surfaces.cardBackground,
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SaltIconActionButton(onClick = onBack, size = 38.dp) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                        }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.background,
                            border = AppStyle.hairlineBorder,
                            modifier = Modifier
                                .weight(1f)
                                .height(40.dp),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    Icons.Rounded.Search,
                                    contentDescription = null,
                                    tint = surfaces.subText,
                                    modifier = Modifier.size(18.dp),
                                )
                                BasicTextField(
                                    value = query,
                                    onValueChange = { query = it },
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface),
                                    cursorBrush = SolidColor(colors.primary),
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                    keyboardActions = KeyboardActions(onSearch = { executeSearch(reset = true) }),
                                    modifier = Modifier.weight(1f),
                                    decorationBox = { inner ->
                                        if (query.isEmpty()) {
                                            Text(
                                                "搜索歌名、歌手或专辑",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = surfaces.subText,
                                            )
                                        }
                                        inner()
                                    },
                                )
                                if (query.isNotEmpty()) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "清除",
                                        tint = surfaces.subText,
                                        modifier = Modifier
                                            .size(18.dp)
                                            .clickable { query = "" },
                                    )
                                }
                                Text(
                                    text = "搜索",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.primary,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable(enabled = query.isNotBlank()) { executeSearch(reset = true) }
                                        .padding(horizontal = 6.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }

                    val refText = listOf(referenceTitle, referenceArtist).filter { it.isNotBlank() }.joinToString(" · ")
                    if (refText.isNotBlank()) {
                        Text(
                            text = "原曲参考：$refText",
                            style = MaterialTheme.typography.bodySmall,
                            color = surfaces.subText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = 46.dp),
                        )
                    }

                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item {
                            SourceFilterChip(
                                label = "全部音源",
                                selected = selectedSource == null,
                                onClick = {
                                    if (selectedSource != null) {
                                        selectedSource = null
                                        executeSearch(reset = true)
                                    }
                                },
                            )
                        }
                        items(TagSearchSource.entries) { source ->
                            SourceFilterChip(
                                label = "${source.displayName} ${source.badge}",
                                selected = selectedSource == source,
                                onClick = {
                                    if (selectedSource != source) {
                                        selectedSource = source
                                        executeSearch(reset = true)
                                    }
                                },
                            )
                        }
                    }
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = surfaces.hairlineColor)

            // 搜索结果列表
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (isSearching && results.isEmpty()) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 48.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                                Text("正在并发检索公开音乐标签…", style = MaterialTheme.typography.bodySmall, color = surfaces.subText)
                            }
                        }
                    }
                } else if (results.isEmpty() && errorMessage != null) {
                    item {
                        SaltGroupedCard {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(errorMessage.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = surfaces.subText)
                                SaltSecondaryActionButton(onClick = { executeSearch(reset = true) }) {
                                    Text("重新搜索")
                                }
                            }
                        }
                    }
                }

                items(results, key = { it.id }) { candidate ->
                    TagCandidateCard(
                        candidate = candidate,
                        onClick = {
                            if (isFetchingDetail) return@TagCandidateCard
                            isFetchingDetail = true
                            coroutineScope.launch {
                                try {
                                    val detail = PublicTagSearchClient.fetchDetail(candidate)
                                    onCandidateSelected(detail)
                                } finally {
                                    isFetchingDetail = false
                                }
                            }
                        },
                    )
                }

                if (results.isNotEmpty()) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp, bottom = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (isLoadingMore) {
                                CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                            } else if (hasMore) {
                                SaltSecondaryActionButton(
                                    onClick = { executeSearch(reset = false) },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text("加载更多")
                                }
                            } else {
                                Text(
                                    "已加载全部结果",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = surfaces.subText,
                                )
                            }
                        }
                    }
                }
            }
        }

        if (isFetchingDetail) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.35f))
                    .clickable(enabled = false) {},
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    shape = AppShapes.Medium,
                    color = surfaces.popupBackground,
                    border = AppStyle.hairlineBorder,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                        Text("正在获取完整标签、高清封面与歌词…", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagCandidateCard(
    candidate: TagSearchCandidate,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val surfaces = AppStyle.surfaces
    val colors = MaterialTheme.colorScheme

    SaltGroupedCard(
        modifier = Modifier
            .clip(AppShapes.Medium)
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AsyncImage(
                model = remember(candidate.thumbnailUrl) {
                    ImageRequest.Builder(context)
                        .data(candidate.thumbnailUrl)
                        .size(256, 256)
                        .build()
                },
                contentDescription = null,
                contentScale = ContentScale.Crop,
                fallback = painterResource(R.drawable.default_album_cover),
                error = painterResource(R.drawable.default_album_cover),
                modifier = Modifier
                    .size(72.dp)
                    .clip(AppShapes.Small)
                    .border(0.5.dp, surfaces.hairlineColor, AppShapes.Small),
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = candidate.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (candidate.artist.isNotBlank()) {
                    Text(
                        text = candidate.artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = surfaces.subText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (candidate.album.isNotBlank()) {
                    Text(
                        text = candidate.album,
                        style = MaterialTheme.typography.bodySmall,
                        color = surfaces.subText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(2.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (candidate.year.isNotBlank()) {
                        MetaBadge(text = candidate.year)
                    }
                    if (candidate.resolutionHint.isNotBlank()) {
                        MetaBadge(text = candidate.resolutionHint, accent = true)
                    }
                    if (candidate.trackNumber.isNotBlank()) {
                        MetaBadge(text = "Track ${candidate.trackNumber}")
                    }
                    if (candidate.supportsLyrics) {
                        MetaBadge(text = "词", accent = true, pill = true)
                    }
                    MetaBadge(text = candidate.source.badge, boldText = true)
                }
            }
        }
    }
}

@Composable
private fun MetaBadge(
    text: String,
    accent: Boolean = false,
    pill: Boolean = false,
    boldText: Boolean = false,
) {
    val surfaces = AppStyle.surfaces
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = if (pill) CircleShape else RoundedCornerShape(6.dp),
        color = if (accent) surfaces.activeRowBackground else MaterialTheme.colorScheme.background,
        border = BorderStroke(0.5.dp, if (accent) surfaces.activeRowBorder else surfaces.hairlineColor),
    ) {
        Text(
            text = text,
            fontSize = 11.sp,
            fontWeight = if (accent || boldText) FontWeight.SemiBold else FontWeight.Normal,
            color = if (accent) colors.primary else if (boldText) colors.onSurface else surfaces.subText,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun SourceFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val surfaces = AppStyle.surfaces
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (selected) surfaces.activeRowBackground else MaterialTheme.colorScheme.background,
        border = BorderStroke(0.5.dp, if (selected) surfaces.activeRowBorder else surfaces.hairlineColor),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) colors.primary else surfaces.subText,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun TagFieldRow(
    label: String,
    value: String,
    placeholder: String,
    isUpdated: Boolean,
    onValueChange: (String) -> Unit,
    keyboardType: KeyboardType = KeyboardType.Text,
    showWrench: Boolean = true,
    syncArtistValue: String? = null,
) {
    val surfaces = AppStyle.surfaces
    val colors = MaterialTheme.colorScheme
    var showTools by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (isUpdated) surfaces.activeRowBackground else Color.Transparent)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = surfaces.subText,
                )
                if (isUpdated) {
                    Surface(
                        shape = RoundedCornerShape(5.dp),
                        color = colors.primary,
                    ) {
                        Text(
                            text = "已更新",
                            fontSize = 10.sp,
                            color = colors.onPrimary,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(2.dp))
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(
                    color = colors.onSurface,
                    fontWeight = FontWeight.Medium,
                ),
                cursorBrush = SolidColor(colors.primary),
                keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
                modifier = Modifier.fillMaxWidth(),
                decorationBox = { inner ->
                    if (value.isEmpty()) {
                        Text(
                            text = placeholder,
                            style = MaterialTheme.typography.bodyMedium,
                            color = surfaces.subText.copy(alpha = 0.6f),
                        )
                    }
                    inner()
                },
            )
        }

        if (showWrench) {
            Box {
                Surface(
                    onClick = { showTools = true },
                    shape = RoundedCornerShape(8.dp),
                    color = Color.Transparent,
                    border = AppStyle.hairlineBorder,
                    modifier = Modifier.size(30.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Build,
                            contentDescription = "快捷处理",
                            tint = surfaces.subText,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
                DropdownMenu(
                    expanded = showTools,
                    onDismissRequest = { showTools = false },
                ) {
                    if (!syncArtistValue.isNullOrBlank()) {
                        DropdownMenuItem(
                            text = { Text("同步自「艺术家」") },
                            onClick = {
                                showTools = false
                                onValueChange(syncArtistValue)
                            },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("繁→简转换") },
                        onClick = {
                            showTools = false
                            onValueChange(ChineseScriptNormalizer.toSimplified(value).trim())
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("清理首尾空白") },
                        onClick = {
                            showTools = false
                            onValueChange(value.trim())
                        },
                    )
                    if (value.isNotEmpty()) {
                        DropdownMenuItem(
                            text = { Text("清空此栏") },
                            onClick = {
                                showTools = false
                                onValueChange("")
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CoverActionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    trailing: String,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            color = tint,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = trailing,
            style = MaterialTheme.typography.bodySmall,
            color = AppStyle.surfaces.subText,
        )
    }
}

@Composable
private fun GlassIconButton(
    onClick: () -> Unit,
    contentDescription: String,
    content: @Composable () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = Color.Black.copy(alpha = 0.28f),
        border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.2f)),
        modifier = Modifier.size(38.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            content()
        }
    }
}
