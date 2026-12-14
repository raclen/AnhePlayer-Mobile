package com.dd3boh.outertune.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.automirrored.outlined.TrendingUp
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Apartment
import androidx.compose.material.icons.outlined.BusinessCenter
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Church
import androidx.compose.material.icons.outlined.DirectionsCar
import androidx.compose.material.icons.outlined.ElectricBolt
import androidx.compose.material.icons.outlined.Equalizer
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Landscape
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.MicNone
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Piano
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Radio
import androidx.compose.material.icons.outlined.SportsBasketball
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.TheaterComedy
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.dd3boh.outertune.R
import com.dd3boh.outertune.radio.DomesticDirectoryState
import com.dd3boh.outertune.radio.DomesticRadioCatalog
import com.dd3boh.outertune.radio.GlobalDirectoryState
import com.dd3boh.outertune.radio.GlobalRadioDirectoryRequest
import com.dd3boh.outertune.radio.RadioBrowserClient
import com.dd3boh.outertune.radio.RadioCategory
import com.dd3boh.outertune.radio.RadioConstants
import com.dd3boh.outertune.radio.RadioMode
import com.dd3boh.outertune.radio.RadioPlaybackState
import com.dd3boh.outertune.radio.RadioPlayerManager
import com.dd3boh.outertune.radio.RadioRecentHistory
import com.dd3boh.outertune.radio.RadioStation
import com.dd3boh.outertune.radio.RadioViewModel
import com.dd3boh.outertune.radio.isRadioStationUuid
import com.dd3boh.outertune.ui.dialog.DefaultDialog
import com.dd3boh.outertune.ui.utils.LoadMoreOnScroll
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

internal const val RADIO_LIST_ROUTE = "radio/list"
private val tileShape = RoundedCornerShape(16.dp)
private val stationColors = listOf(Color(0xFF70384F), Color(0xFF356261), Color(0xFF56436D), Color(0xFF80563D))
private val radioExpandedBreakpoint = 840.dp
private val radioCompactContentMaxWidth = 640.dp
private val radioExpandedContentMaxWidth = 960.dp
private val radioWideGridMinWidth = 880.dp

private data class RadioPalette(val background: Color, val tile: Color, val ink: Color, val muted: Color, val accent: Color, val tint: Color)
private data class RadioLayout(val isWide: Boolean, val contentMaxWidth: Dp)

@Composable
private fun radioPalette(): RadioPalette {
    val colors = MaterialTheme.colorScheme
    val surfaces = com.dd3boh.outertune.ui.theme.AppStyle.surfaces
    val isDark = colors.surface.luminance() < 0.5f
    return if (isDark) {
        RadioPalette(
            background = colors.background,
            tile = surfaces.cardBackground,
            ink = colors.onSurface,
            muted = colors.onSurfaceVariant,
            accent = Color(0xFFFF8FA6),
            tint = Color(0xFF412B34),
        )
    } else {
        RadioPalette(
            background = colors.background,
            tile = surfaces.cardBackground,
            ink = colors.onSurface,
            muted = colors.onSurfaceVariant,
            accent = Color(0xFFBE2140),
            tint = Color(0xFFF8E4E8),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RadioScreen(
    viewModel: RadioViewModel,
    isCurrentDestination: Boolean,
    onExit: () -> Unit,
    onList: (categoryId: Int, region: String, query: String, favorites: Boolean) -> Unit,
    onGlobalList: (countryCode: String, genreTag: String?, query: String) -> Unit,
    onRecentList: (global: Boolean) -> Unit,
) {
    val palette = radioPalette()
    val radioMode by viewModel.radioMode.collectAsStateWithLifecycle()
    val domesticRegion by viewModel.domesticRegion.collectAsStateWithLifecycle()
    val recent by viewModel.recent.collectAsStateWithLifecycle()
    val globalRecent by viewModel.globalRecent.collectAsStateWithLifecycle()
    val domesticFavoriteStations by viewModel.domesticFavoriteStations.collectAsStateWithLifecycle()
    val globalFavoriteStations by viewModel.globalFavoriteStations.collectAsStateWithLifecycle()

    val isGlobalMode = radioMode == RadioMode.INTERNATIONAL
    val activeRecent = if (isGlobalMode) globalRecent else recent
    val activeFavorites = if (isGlobalMode) globalFavoriteStations else domesticFavoriteStations
    val favoriteIds = remember(activeFavorites) { activeFavorites.map(RadioStation::stationUuid).toSet() }
    val recentCards = remember(activeRecent, activeFavorites, isGlobalMode) {
        activeRecent.take(RadioConstants.RECENT_CARD_LIMIT).map {
            val resolved = if (isGlobalMode) {
                RadioRecentHistory.resolveGlobalForPlayback(it.station, activeFavorites)
            } else {
                RadioRecentHistory.resolveForPlayback(it.station, activeFavorites)
            }
            it to resolved
        }
    }
    val recentStations = remember(recentCards) { recentCards.mapNotNull { it.second } }
    val now = rememberRecentClockTick(
        enabled = isCurrentDestination,
        entries = remember(recentCards) { recentCards.map { it.first } },
    )

    BackHandler(enabled = isCurrentDestination, onBack = onExit)
    RadioPage(
        palette = palette,
        title = "在线电台",
        subtitle = radioMode.label,
        navIcon = Icons.Rounded.Close,
        navLabel = "退出电台",
        onBack = onExit,
        viewModel = viewModel,
        actions = {
            TextButton(onClick = { onList(0, DomesticRadioCatalog.regions.first(), "", true) }) {
                Icon(Icons.Outlined.StarBorder, null, tint = palette.accent)
                Text("收藏", Modifier.padding(start = 4.dp), color = palette.accent)
            }
        },
    ) { modifier, layout ->
        if (isGlobalMode) {
            GlobalRadioContent(
                viewModel = viewModel,
                palette = palette,
                layout = layout,
                modifier = modifier,
                recentCards = recentCards,
                recentStations = recentStations,
                now = now,
                onList = onGlobalList,
                onViewAllRecent = { onRecentList(true) },
            )
        } else {
            DomesticRadioContent(
                viewModel = viewModel,
                palette = palette,
                layout = layout,
                modifier = modifier,
                region = domesticRegion,
                recentCards = recentCards,
                recentStations = recentStations,
                favoriteIds = favoriteIds,
                now = now,
                onList = onList,
                onViewAllRecent = { onRecentList(false) },
            )
        }
    }
}

@Composable
private fun DomesticRadioContent(
    viewModel: RadioViewModel,
    palette: RadioPalette,
    layout: RadioLayout,
    modifier: Modifier,
    region: String,
    recentCards: List<Pair<RadioRecentHistory.Entry, RadioStation?>>,
    recentStations: List<RadioStation>,
    favoriteIds: Set<String>,
    now: Long,
    onList: (categoryId: Int, region: String, query: String, favorites: Boolean) -> Unit,
    onViewAllRecent: () -> Unit,
) {
    val featured = remember { DomesticRadioCatalog.networkStations().take(4) }
    var query by rememberSaveable { mutableStateOf("") }
    var showRegions by rememberSaveable { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val search = {
        keyboard?.hide()
        focus.clearFocus()
        onList(0, region, query.trim(), false)
    }

    val featuredColumns = if (layout.contentMaxWidth >= radioWideGridMinWidth) 4 else 2
    val categoryColumns = if (layout.contentMaxWidth >= radioWideGridMinWidth) 5 else 4
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RadioSearch(query, { query = it }, "搜索电台名称", palette, Modifier.weight(1f), search)
                Row(
                    modifier = Modifier.clip(tileShape).background(palette.tile)
                        .clickable { keyboard?.hide(); showRegions = true }
                        .heightIn(min = 52.dp).padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(Icons.Outlined.LocationOn, null, Modifier.size(18.dp), tint = palette.muted)
                    Text(region, color = palette.ink, style = MaterialTheme.typography.labelLarge)
                    Icon(Icons.Rounded.ExpandMore, "切换地区", Modifier.size(18.dp), tint = palette.muted)
                }
            }
        }
        if (recentCards.isNotEmpty()) {
            item { RecentRadioSectionHeader(palette, Modifier.padding(top = 6.dp), onViewAllRecent) }
            item {
                RecentRadioRow(
                    recentCards = recentCards,
                    now = now,
                    palette = palette,
                    onClick = { playable -> viewModel.play(playable, recentStations, isGlobalMode = false) },
                )
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                RadioHeading("网络电台", palette, Modifier.weight(1f))
                TextButton(onClick = { onList(0, DomesticRadioCatalog.NETWORK_REGION, "", false) }) {
                    Text("全部", color = palette.accent)
                    Icon(Icons.Rounded.ChevronRight, null, tint = palette.accent)
                }
            }
        }
        if (featured.isEmpty()) item {
            Text("暂无网络台", color = palette.muted)
        }
        items(featured.chunked(featuredColumns), key = { it.first().stationUuid }) { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { station ->
                    StationCard(station, stationColors[featured.indexOf(station)], station.stationUuid in favoriteIds,
                        Modifier.weight(1f), { viewModel.play(station, featured, isGlobalMode = false) }, { viewModel.toggleFavorite(station) })
                }
                repeat(featuredColumns - row.size) { Box(Modifier.weight(1f)) }
            }
        }
        item { RadioHeading("分类", palette, Modifier.padding(top = 6.dp)) }
        items(RadioCategory.entries.chunked(categoryColumns)) { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { category ->
                    Column(
                        Modifier.weight(1f).clip(tileShape).background(palette.tile)
                            .clickable { onList(category.id, region, "", false) }
                            .heightIn(min = 64.dp).padding(horizontal = 2.dp, vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
                    ) {
                        Icon(category.icon, null, Modifier.size(24.dp), tint = palette.accent)
                        Text(category.label, color = palette.ink, style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                    }
                }
                repeat(categoryColumns - row.size) { Box(Modifier.weight(1f)) }
            }
        }
    }

    if (showRegions) {
        val selectRegion: (String) -> Unit = { selected ->
            viewModel.updateDomesticRegion(selected)
            showRegions = false
            onList(0, selected, "", false)
        }
        RadioRegionPicker(
            palette = palette,
            region = region,
            layout = layout,
            onSelect = selectRegion,
            onDismiss = { showRegions = false },
        )
    }
}

@Composable
private fun GlobalRadioContent(
    viewModel: RadioViewModel,
    palette: RadioPalette,
    layout: RadioLayout,
    modifier: Modifier,
    recentCards: List<Pair<RadioRecentHistory.Entry, RadioStation?>>,
    recentStations: List<RadioStation>,
    now: Long,
    onList: (countryCode: String, genreTag: String?, query: String) -> Unit,
    onViewAllRecent: () -> Unit,
) {
    val filters by viewModel.globalFilters.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var selectedGenreTag by rememberSaveable { mutableStateOf<String?>(RadioConstants.DEFAULT_GENRE_TAG) }
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val categoryColumns = ((layout.contentMaxWidth - 32.dp) / (70.dp * fontScale + 8.dp)).toInt()
        .coerceIn(2, if (layout.contentMaxWidth >= radioWideGridMinWidth) 5 else 4)
    val compactCountryLabel = layout.contentMaxWidth < 360.dp || fontScale > 1.2f
    val showCountryLabel = layout.contentMaxWidth >= 300.dp && fontScale < 1.5f
    var showCountries by rememberSaveable { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RadioSearch(
                    query = query,
                    onChange = { query = it },
                    placeholder = "搜索电台名称或标签",
                    palette = palette,
                    modifier = Modifier.weight(1f),
                    onSearch = {
                        keyboard?.hide()
                        focus.clearFocus()
                        onList(filters.countryCode, null, query.trim())
                    },
                )
                Row(
                    modifier = Modifier.widthIn(max = if (compactCountryLabel) 96.dp else 136.dp).clip(tileShape).background(palette.tile)
                        .clickable {
                            keyboard?.hide()
                            focus.clearFocus()
                            showCountries = true
                        }
                        .heightIn(min = 52.dp).padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(Icons.Outlined.Public, RadioConstants.getCountryOptionLabel(filters.countryCode), Modifier.size(18.dp), tint = palette.muted)
                    if (showCountryLabel) {
                        Text(
                            text = when {
                                filters.countryCode.isEmpty() -> "全球"
                                compactCountryLabel -> filters.countryCode
                                else -> RadioConstants.formatCountryName(filters.countryCode)
                            },
                            modifier = Modifier.weight(1f, fill = false),
                            color = palette.ink,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Icon(Icons.Rounded.ExpandMore, "选择国家和地区", Modifier.size(18.dp), tint = palette.muted)
                }
            }
        }

        if (recentCards.isNotEmpty()) {
            item { RecentRadioSectionHeader(palette, Modifier.padding(top = 4.dp), onViewAllRecent) }
            item {
                RecentRadioRow(
                    recentCards = recentCards,
                    now = now,
                    palette = palette,
                    onClick = { playable -> viewModel.play(playable, recentStations, isGlobalMode = true) },
                )
            }
        }

        item {
            RadioHeading("流派分类", palette)
        }

        item {
            Column(
                modifier = Modifier.fillMaxWidth().selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                RadioConstants.GENRE_FILTERS.chunked(categoryColumns).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { genre ->
                            val selected = selectedGenreTag == genre.tag
                            Column(
                                modifier = Modifier.weight(1f).aspectRatio(1f).clip(tileShape)
                                    .background(if (selected) palette.accent else palette.tile)
                                    .selectable(selected = selected, role = Role.RadioButton) {
                                        keyboard?.hide()
                                        focus.clearFocus()
                                        selectedGenreTag = genre.tag
                                        onList(filters.countryCode, genre.tag, "")
                                    }
                                    .padding(horizontal = 4.dp, vertical = 4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
                            ) {
                                Icon(globalGenreIcon(genre.tag), null, Modifier.size(24.dp), tint = if (selected) Color.White else palette.accent)
                                Text(
                                    text = genre.label,
                                    color = if (selected) Color.White else palette.ink,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    textAlign = TextAlign.Center,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        repeat(categoryColumns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }

    if (showCountries) {
        RadioRegionPicker(
            palette = palette,
            region = filters.countryCode,
            layout = layout,
            title = "选择国家和地区",
            options = RadioConstants.COUNTRY_OPTIONS,
            onSelect = { selected ->
                viewModel.updateGlobalCountry(selected)
                showCountries = false
            },
            onDismiss = { showCountries = false },
        )
    }
}

@Composable
private fun GlobalRadioListScreen(
    viewModel: RadioViewModel,
    countryCode: String,
    genreTag: String?,
    initialQuery: String,
    onBack: () -> Unit,
) {
    val initialRequest = remember(countryCode, genreTag, initialQuery) {
        GlobalRadioDirectoryRequest.create(countryCode, genreTag, initialQuery)
    }
    var submittedGenreTag by rememberSaveable(initialRequest) { mutableStateOf(initialRequest.genreTag) }
    var submittedQuery by rememberSaveable(initialRequest) { mutableStateOf(initialRequest.query) }
    val request = remember(countryCode, submittedGenreTag, submittedQuery) {
        GlobalRadioDirectoryRequest.create(countryCode, submittedGenreTag, submittedQuery)
    }
    val activeDirectory by viewModel.globalDirectory.collectAsStateWithLifecycle()
    val directory = if (activeDirectory.request == request) activeDirectory else GlobalDirectoryState(request = request, loading = true)
    val current by RadioPlayerManager.currentStation.collectAsStateWithLifecycle()
    val favorites by viewModel.globalFavoriteStations.collectAsStateWithLifecycle()
    val favoriteIds = remember(favorites) { favorites.map(RadioStation::stationUuid).toSet() }
    var query by rememberSaveable(initialRequest) { mutableStateOf(initialRequest.query) }
    val palette = radioPalette()
    val listState = rememberLazyListState()
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current

    LaunchedEffect(request) { viewModel.openGlobalDirectory(request) }
    DisposableEffect(viewModel) {
        onDispose { viewModel.cancelGlobalDirectoryRequests() }
    }
    LaunchedEffect(request) { listState.scrollToItem(0) }
    LoadMoreOnScroll(
        state = listState,
        enabled = directory.stations.isNotEmpty() && directory.canLoadMore && !directory.failed,
        onLoadMore = viewModel::loadMoreGlobalDirectory,
    )
    val genreLabel = RadioConstants.GENRE_FILTERS.firstOrNull { it.tag == request.genreTag }?.label ?: "全部"
    RadioPage(
        palette = palette,
        title = if (request.query.isNotEmpty()) "搜索电台" else "$genreLabel 电台",
        subtitle = RadioMode.INTERNATIONAL.label,
        navIcon = Icons.AutoMirrored.Rounded.ArrowBack,
        navLabel = "返回电台首页",
        onBack = onBack,
        viewModel = viewModel,
        actions = {
            IconButton(onClick = { viewModel.loadGlobalDirectory(force = true) }, enabled = !directory.loading) {
                Icon(Icons.Rounded.Refresh, "刷新电台", tint = palette.accent)
            }
        },
    ) { modifier, layout ->
        val stationColumns = if (layout.isWide) 2 else 1
        LazyColumn(
            state = listState,
            modifier = modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                RadioSearch(query, { query = it }, "搜索电台名称", palette, Modifier.fillMaxWidth()) {
                    keyboard?.hide()
                    focus.clearFocus()
                    submittedGenreTag = null
                    submittedQuery = query.trim().take(120)
                    viewModel.openGlobalDirectory(GlobalRadioDirectoryRequest.create(countryCode, query = submittedQuery))
                }
            }
            item {
                Text("国家和地区：${RadioConstants.getCountryOptionLabel(request.countryCode)}", color = palette.muted,
                    style = MaterialTheme.typography.bodySmall)
            }
            if (directory.loading && directory.stations.isEmpty()) item {
                Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CircularProgressIndicator(Modifier.size(18.dp), color = palette.accent, strokeWidth = 2.dp)
                    Text("正在加载全球电台…", color = palette.muted)
                }
            }
            if (directory.failed) item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (directory.stations.isNotEmpty()) "目录更新失败，仍可浏览已有电台" else "全球电台目录加载失败",
                        Modifier.weight(1f), color = palette.muted)
                    TextButton(onClick = {
                        if (directory.loadMoreFailed) viewModel.loadMoreGlobalDirectory()
                        else viewModel.loadGlobalDirectory(force = true)
                    }) { Text("重试", color = palette.accent) }
                }
            } else if (directory.cached) item {
                Text("已显示缓存目录 · 直播需要联网", color = palette.muted, style = MaterialTheme.typography.bodySmall)
            }
            if (directory.stations.isEmpty() && directory.loaded && !directory.loading && !directory.failed) item {
                Text("没有找到符合条件的全球电台", Modifier.padding(vertical = 12.dp), color = palette.muted)
            }
            items(directory.stations.chunked(stationColumns), key = { it.first().stationUuid }) { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { station ->
                        StationListRow(
                            station = station,
                            isCurrent = current?.stationUuid == station.stationUuid,
                            isFavorite = station.stationUuid in favoriteIds,
                            subtitle = RadioConstants.formatGlobalSubtitle(station),
                            canPlay = RadioBrowserClient.canPlayGlobal(station),
                            palette = palette,
                            modifier = Modifier.weight(1f),
                            onPlay = { viewModel.play(station, directory.stations, isGlobalMode = true) },
                            onFavorite = { viewModel.toggleFavorite(station) },
                        )
                    }
                    repeat(stationColumns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            if (directory.loadingMore) item {
                Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(18.dp), color = palette.accent, strokeWidth = 2.dp)
                    Text("正在加载更多电台…", Modifier.padding(start = 8.dp), color = palette.muted)
                }
            } else if (directory.canLoadMore && !directory.failed) item {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    TextButton(onClick = viewModel::loadMoreGlobalDirectory) { Text("加载更多电台", color = palette.accent) }
                }
            }
        }
    }
}

@Composable
private fun RecentRadioSectionHeader(
    palette: RadioPalette,
    modifier: Modifier = Modifier,
    onViewAll: () -> Unit,
) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        RadioHeading("最近播放", palette, Modifier.weight(1f))
        TextButton(onClick = onViewAll) {
            Text("全部", color = palette.accent)
            Icon(Icons.Rounded.ChevronRight, null, tint = palette.accent)
        }
    }
}

@Composable
private fun rememberRecentClockTick(
    enabled: Boolean,
    entries: List<RadioRecentHistory.Entry>,
): Long {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(enabled, entries, lifecycle) {
        if (!enabled || entries.isEmpty()) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                val tick = System.currentTimeMillis()
                now = tick
                delay(entries.minOf { entry -> 60_000L - (tick - entry.playedAt).coerceAtLeast(0L) % 60_000L })
            }
        }
    }
    return now
}

@Composable
private fun RecentRadioRow(
    recentCards: List<Pair<RadioRecentHistory.Entry, RadioStation?>>,
    now: Long,
    palette: RadioPalette,
    onClick: (RadioStation) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        recentCards.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (entry, playable) ->
                    Row(
                        modifier = Modifier.weight(1f).clip(tileShape).background(palette.tile)
                            .clickable(enabled = playable != null) { playable?.let(onClick) }
                            .heightIn(min = 62.dp).padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        RadioBadge(Icons.Outlined.Radio, palette, 38)
                        Column(Modifier.weight(1f)) {
                            Text(entry.station.displayTitle, color = palette.ink, fontWeight = FontWeight.SemiBold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(if (playable != null) recentTime(entry.playedAt, now) else "直播地址不可用",
                                color = palette.muted, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun RecentRadioListScreen(
    viewModel: RadioViewModel,
    isGlobalMode: Boolean,
    onBack: () -> Unit,
) {
    val palette = radioPalette()
    val recentEntries by (if (isGlobalMode) viewModel.globalRecent else viewModel.recent).collectAsStateWithLifecycle()
    val favorites by (if (isGlobalMode) viewModel.globalFavoriteStations else viewModel.domesticFavoriteStations).collectAsStateWithLifecycle()
    val favoriteIds = remember(favorites) { favorites.map(RadioStation::stationUuid).toSet() }
    val current by RadioPlayerManager.currentStation.collectAsStateWithLifecycle()
    val recentItems = remember(recentEntries, favorites, isGlobalMode) {
        recentEntries.map { entry ->
            val playable = if (isGlobalMode) {
                RadioRecentHistory.resolveGlobalForPlayback(entry.station, favorites)
            } else {
                RadioRecentHistory.resolveForPlayback(entry.station, favorites)
            }
            entry to playable
        }
    }
    val playableStations = remember(recentItems) { recentItems.mapNotNull { it.second } }
    val now = rememberRecentClockTick(enabled = true, entries = recentEntries)
    var confirmClear by remember { mutableStateOf(false) }
    val modeLabel = if (isGlobalMode) "全球电台" else "国内电台"

    if (confirmClear) {
        DefaultDialog(
            onDismiss = { confirmClear = false },
            title = { Text("清空${modeLabel}最近播放？") },
            buttons = {
                TextButton(onClick = { confirmClear = false }) { Text("取消") }
                TextButton(onClick = {
                    viewModel.clearRecent(isGlobalMode)
                    confirmClear = false
                }) { Text("清空", color = MaterialTheme.colorScheme.error) }
            },
        ) {
            Text(
                "只会清除${modeLabel}的 ${recentEntries.size} 条历史记录，收藏、播放队列和其他目录不受影响。",
                color = palette.muted,
            )
        }
    }

    RadioPage(
        palette = palette,
        title = "最近播放",
        subtitle = if (isGlobalMode) RadioMode.INTERNATIONAL.label else RadioMode.DOMESTIC.label,
        navIcon = Icons.AutoMirrored.Rounded.ArrowBack,
        navLabel = "返回电台首页",
        onBack = onBack,
        viewModel = viewModel,
        actions = {
            if (recentEntries.isNotEmpty()) {
                TextButton(onClick = { confirmClear = true }) {
                    Icon(Icons.Rounded.Delete, null, tint = palette.accent)
                    Text("清空", Modifier.padding(start = 4.dp), color = palette.accent)
                }
            }
        },
    ) { modifier, layout ->
        val stationColumns = if (layout.isWide) 2 else 1
        LazyColumn(
            modifier = modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (recentItems.isEmpty()) {
                item {
                    RadioEmptyState(
                        title = "暂无最近播放",
                        message = "收听电台后会在这里保留最近 ${RadioRecentHistory.MAX_ENTRIES} 条记录",
                        palette = palette,
                        modifier = Modifier.fillParentMaxHeight(0.9f),
                    )
                }
            } else {
                items(recentItems.chunked(stationColumns), key = { row -> row.first().first.station.stationUuid }) { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        row.forEach { (entry, playable) ->
                            val targetStation = playable ?: entry.station
                            val subtitle = if (playable == null) {
                                "直播地址不可用"
                            } else {
                                val detail = if (isGlobalMode) {
                                    RadioConstants.formatGlobalSubtitle(playable)
                                } else {
                                    playable.country?.takeIf { it.isNotBlank() }.orEmpty()
                                }
                                listOf(recentTime(entry.playedAt, now), detail)
                                    .filter { it.isNotBlank() }
                                    .joinToString(" · ")
                            }
                            StationListRow(
                                station = targetStation,
                                isCurrent = current?.stationUuid == targetStation.stationUuid,
                                isFavorite = targetStation.stationUuid in favoriteIds,
                                subtitle = subtitle,
                                canPlay = playable != null,
                                palette = palette,
                                modifier = Modifier.weight(1f),
                                onPlay = { playable?.let { viewModel.play(it, playableStations, isGlobalMode = isGlobalMode) } },
                                onFavorite = {
                                    if (playable != null || targetStation.stationUuid in favoriteIds) {
                                        viewModel.toggleFavorite(targetStation)
                                    }
                                },
                                onRemove = { viewModel.removeRecent(entry.station.stationUuid, isGlobalMode) },
                            )
                        }
                        repeat(stationColumns - row.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun RadioListScreen(
    viewModel: RadioViewModel,
    categoryId: Int,
    region: String,
    initialQuery: String,
    favorites: Boolean,
    recent: Boolean = false,
    global: Boolean,
    genreTag: String?,
    onBack: () -> Unit,
) {
    if (recent) {
        RecentRadioListScreen(viewModel, global, onBack)
        return
    }
    if (global && !favorites) {
        GlobalRadioListScreen(viewModel, region, genreTag, initialQuery, onBack)
        return
    }
    val palette = radioPalette()
    val radioMode by viewModel.radioMode.collectAsStateWithLifecycle()
    val isGlobalFavorites = favorites && radioMode == RadioMode.INTERNATIONAL
    val category = RadioCategory.fromId(categoryId)
    val onlineCategoryId = DomesticRadioCatalog.onlineDirectoryId(categoryId, region, favorites)
    val domesticFavoriteStations by viewModel.domesticFavoriteStations.collectAsStateWithLifecycle()
    val globalFavoriteStations by viewModel.globalFavoriteStations.collectAsStateWithLifecycle()
    val favoriteStations = if (isGlobalFavorites) globalFavoriteStations else domesticFavoriteStations
    val favoriteIds = remember(favoriteStations) { favoriteStations.map(RadioStation::stationUuid).toSet() }
    val directories by viewModel.directories.collectAsStateWithLifecycle()
    val directory = if (onlineCategoryId == null) DomesticDirectoryState(loaded = true)
        else directories[onlineCategoryId] ?: DomesticDirectoryState(loading = true)
    val current by RadioPlayerManager.currentStation.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf(initialQuery) }
    LaunchedEffect(onlineCategoryId) { onlineCategoryId?.let { viewModel.loadDirectory(it) } }
    val stations = remember(category, directory.stations, favoriteStations, favorites, isGlobalFavorites, region, query) {
        if (isGlobalFavorites) {
            val term = query.trim().take(120)
            if (term.isEmpty()) favoriteStations
            else favoriteStations.filter {
                it.displayTitle.contains(term, ignoreCase = true) ||
                    RadioConstants.formatGlobalSubtitle(it).contains(term, ignoreCase = true)
            }
        } else {
            val candidates = when {
                favorites -> favoriteStations
                region == DomesticRadioCatalog.NETWORK_REGION -> DomesticRadioCatalog.networkStations(category)
                else -> DomesticRadioCatalog.list(category, directory.stations)
            }
            DomesticRadioCatalog.filter(candidates, if (favorites) DomesticRadioCatalog.regions.first() else region, query)
        }
    }
    val title = when {
        favorites -> if (isGlobalFavorites) "全球电台收藏" else "电台收藏"
        category != null -> category.label
        region == DomesticRadioCatalog.NETWORK_REGION -> "全部网络台"
        region != DomesticRadioCatalog.regions.first() -> "$region 电台"
        else -> "全部电台"
    }
    val favoritesEmptyHint = stringResource(R.string.radio_favorites_empty_hint)
    val favoritesSearchEmpty = stringResource(R.string.radio_favorites_search_empty)
    RadioPage(palette, title, null, Icons.AutoMirrored.Rounded.ArrowBack, "返回电台首页", onBack, viewModel, actions = {
        if (onlineCategoryId != null) IconButton(onClick = { viewModel.loadDirectory(onlineCategoryId, force = true) }, enabled = !directory.loading) {
            Icon(Icons.Rounded.Refresh, "刷新电台", tint = palette.accent)
        }
    }) { modifier, layout ->
        val stationColumns = if (layout.isWide) 2 else 1
        val hideNetworkRegion = !favorites && region == DomesticRadioCatalog.NETWORK_REGION
        LazyColumn(
            modifier = modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (!favorites || favoriteStations.isNotEmpty() || query.isNotBlank()) {
                item { RadioSearch(query, { query = it }, "搜索电台名称", palette, Modifier.fillMaxWidth(), null) }
            }
            if (!favorites && !hideNetworkRegion) {
                item { Text("地区：$region", color = palette.muted, style = MaterialTheme.typography.bodySmall) }
            }
            if (directory.loading) item {
                Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CircularProgressIndicator(Modifier.size(18.dp), color = palette.accent, strokeWidth = 2.dp)
                    Text("正在加载国内电台…", color = palette.muted)
                }
            }
            if (directory.failed) item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (directory.loaded || stations.isNotEmpty()) "目录更新失败，仍可查看已有电台" else "电台目录加载失败",
                        Modifier.weight(1f), color = palette.muted)
                    TextButton(onClick = { onlineCategoryId?.let { viewModel.loadDirectory(it, force = true) } }) {
                        Text("重试", color = palette.accent)
                    }
                }
            } else if (directory.cached) item {
                Text("已显示缓存目录 · 直播需要联网", color = palette.muted, style = MaterialTheme.typography.bodySmall)
            }
            if (stations.isEmpty() && !directory.loading && !directory.failed) {
                if (favorites && query.isBlank()) {
                    item {
                        RadioEmptyState(
                            title = "还没有收藏电台",
                            message = favoritesEmptyHint,
                            palette = palette,
                            modifier = Modifier.fillParentMaxHeight(0.9f),
                        )
                    }
                } else {
                    item {
                        Text(when {
                            favorites && query.isNotBlank() -> favoritesSearchEmpty
                            category == RadioCategory.BILINGUAL && query.isBlank() -> "暂未收录可用的双语电台"
                            else -> "没有找到符合条件的电台"
                        },
                            Modifier.padding(vertical = 12.dp), color = palette.muted)
                    }
                }
            }
            items(stations.chunked(stationColumns), key = { row -> row.first().stationUuid }) { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // 双列只改变呈现顺序；点击仍把完整 stations 交给原播放链路。
                    row.forEach { station ->
                        val isGlobalStation = isGlobalFavorites && station.stationUuid.isRadioStationUuid()
                        val canPlay = if (isGlobalStation) RadioBrowserClient.canPlayGlobal(station) else DomesticRadioCatalog.canPlay(station)
                        val subtitle = when {
                            !canPlay -> "旧收藏 · 当前不可收听"
                            isGlobalStation -> RadioConstants.formatGlobalSubtitle(station)
                            hideNetworkRegion -> null
                            else -> station.country
                        }
                        StationListRow(
                            station = station,
                            isCurrent = current?.stationUuid == station.stationUuid,
                            isFavorite = station.stationUuid in favoriteIds,
                            subtitle = subtitle,
                            canPlay = canPlay,
                            palette = palette,
                            modifier = Modifier.weight(1f),
                            onPlay = { viewModel.play(station, stations, favorites, isGlobalMode = isGlobalStation) },
                            onFavorite = { viewModel.toggleFavorite(station) },
                        )
                    }
                    repeat(stationColumns - row.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RadioPage(
    palette: RadioPalette,
    title: String,
    subtitle: String?,
    navIcon: ImageVector,
    navLabel: String,
    onBack: () -> Unit,
    viewModel: RadioViewModel,
    actions: @Composable () -> Unit = {},
    content: @Composable (Modifier, RadioLayout) -> Unit,
) {
    val station by RadioPlayerManager.currentStation.collectAsStateWithLifecycle()
    val state by RadioPlayerManager.playbackState.collectAsStateWithLifecycle()
    val error by RadioPlayerManager.errorMessage.collectAsStateWithLifecycle()
    BoxWithConstraints(
        Modifier.fillMaxSize().background(palette.background).windowInsetsPadding(WindowInsets.safeDrawing).imePadding()
    ) {
        // 使用页面实际可用宽度切换布局，不依赖 smallestScreenWidth。
        val isWide = maxWidth >= radioExpandedBreakpoint
        val contentMaxWidth = if (isWide) {
            minOf(maxWidth - 48.dp, radioExpandedContentMaxWidth)
        } else {
            minOf(maxWidth, radioCompactContentMaxWidth)
        }
        val layout = RadioLayout(isWide = isWide, contentMaxWidth = contentMaxWidth)
        Column(Modifier.fillMaxSize()) {
            CenterAlignedTopAppBar(
                title = {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(title, color = palette.ink, fontWeight = FontWeight.Bold)
                        if (!subtitle.isNullOrBlank()) {
                            Box(
                                modifier = Modifier
                                    .padding(top = 1.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(palette.tint)
                                    .padding(horizontal = 8.dp, vertical = 1.dp),
                            ) {
                                Text(
                                    text = subtitle,
                                    color = palette.accent,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                },
                navigationIcon = { IconButton(onClick = onBack) { Icon(navIcon, navLabel, tint = palette.accent) } },
                actions = { actions() },
                windowInsets = WindowInsets(0, 0, 0, 0),
                colors = TopAppBarDefaults.topAppBarColors(containerColor = palette.background),
            )
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                content(Modifier.widthIn(max = contentMaxWidth), layout)
            }
            val activeStation = station
            if (activeStation != null && state != RadioPlaybackState.IDLE) {
                Row(
                    Modifier.align(Alignment.CenterHorizontally).widthIn(max = contentMaxWidth).fillMaxWidth()
                        .padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 8.dp)
                        .clip(RoundedCornerShape(20.dp)).background(palette.tile).padding(start = 10.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    RadioBadge(Icons.Outlined.Radio, palette, 40)
                    Column(Modifier.weight(1f).padding(vertical = 9.dp)) {
                        Text(activeStation.displayTitle, color = palette.ink, fontWeight = FontWeight.Bold, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                        val status = when (state) {
                            RadioPlaybackState.PLAYING -> "● 直播中"
                            RadioPlaybackState.PAUSED -> "已暂停"
                            RadioPlaybackState.BUFFERING -> error ?: "正在连接…"
                            RadioPlaybackState.ERROR -> error ?: "电台暂时无法播放"
                            RadioPlaybackState.IDLE -> ""
                        }
                        Text(status, color = palette.accent, style = MaterialTheme.typography.bodySmall, maxLines = 2,
                            overflow = TextOverflow.Ellipsis)
                    }
                    val active = state == RadioPlaybackState.PLAYING || state == RadioPlaybackState.BUFFERING
                    IconButton(onClick = if (state == RadioPlaybackState.ERROR) viewModel::retryPlayback else RadioPlayerManager::togglePlay) {
                        Icon(when { state == RadioPlaybackState.ERROR -> Icons.Rounded.Refresh; active -> Icons.Rounded.Pause; else -> Icons.Rounded.PlayArrow },
                            when { state == RadioPlaybackState.ERROR -> "重试播放"; active -> "暂停电台"; else -> "播放电台" }, tint = palette.ink)
                    }
                }
            }
        }
    }
}

@Composable
private fun StationListRow(
    station: RadioStation,
    isCurrent: Boolean,
    isFavorite: Boolean,
    subtitle: String?,
    canPlay: Boolean,
    palette: RadioPalette,
    modifier: Modifier = Modifier,
    onPlay: () -> Unit,
    onFavorite: () -> Unit,
    onRemove: (() -> Unit)? = null,
) {
    Row(
        modifier.fillMaxWidth().clip(tileShape)
            .background(if (isCurrent) palette.tint else palette.tile)
            .clickable(enabled = canPlay, onClick = onPlay)
            .heightIn(min = 62.dp).padding(start = 10.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        RadioBadge(if (isCurrent) Icons.Rounded.PlayArrow else Icons.Outlined.Radio, palette, 36)
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            Text(station.displayTitle, color = palette.ink, fontWeight = FontWeight.SemiBold,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            subtitle?.takeIf { it.isNotBlank() }?.let {
                Text(it, color = palette.muted, style = MaterialTheme.typography.bodySmall,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (onRemove != null) {
            IconButton(onClick = onRemove) {
                Icon(Icons.Rounded.Close, "从最近播放移除", tint = palette.muted)
            }
        }
        FavoriteIcon(isFavorite, palette.accent, onFavorite)
    }
}

@Composable
private fun RadioEmptyState(
    title: String,
    message: String,
    palette: RadioPalette,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.fillMaxWidth().padding(vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
    ) {
        Box(
            Modifier.size(56.dp).background(palette.tint, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Outlined.StarBorder, null, Modifier.size(30.dp), tint = palette.accent)
        }
        Text(title, color = palette.ink, style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Text(message, color = palette.muted, style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center)
    }
}

@Composable
private fun RadioRegionChoice(
    selected: String,
    isCurrent: Boolean,
    palette: RadioPalette,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Row(
        modifier.clip(tileShape).clickable(onClick = onClick)
            .heightIn(min = 48.dp).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(selected, color = palette.ink, modifier = Modifier.weight(1f))
        if (isCurrent) Icon(Icons.Rounded.Check, "当前地区", tint = palette.accent)
    }
}

@Composable
private fun RadioRegionPicker(
    palette: RadioPalette,
    region: String,
    layout: RadioLayout,
    title: String = "选择地区",
    options: List<Pair<String, String>> = DomesticRadioCatalog.regions.map { it to it },
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    if (layout.isWide) {
        RadioRegionDialog(palette, region, title, options, onSelect, onDismiss)
    } else {
        RadioRegionSheet(palette, region, title, options, onSelect, onDismiss)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RadioRegionSheet(
    palette: RadioPalette,
    region: String,
    title: String,
    options: List<Pair<String, String>>,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        shape = com.dd3boh.outertune.ui.theme.AppShapes.BottomSheetTop,
        containerColor = com.dd3boh.outertune.ui.theme.AppStyle.surfaces.sheetBackground,
        dragHandle = { androidx.compose.material3.BottomSheetDefaults.DragHandle(width = 40.dp, height = 4.dp) },
        modifier = Modifier.widthIn(max = 560.dp),
    ) {
        LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 20.dp)) {
            item { RadioHeading(title, palette, Modifier.padding(bottom = 8.dp)) }
            items(options, key = { it.first }) { (key, label) ->
                RadioRegionChoice(
                    selected = label,
                    isCurrent = key == region,
                    palette = palette,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { onSelect(key) },
                )
            }
        }
    }
}

@Composable
private fun RadioRegionDialog(
    palette: RadioPalette,
    region: String,
    title: String,
    options: List<Pair<String, String>>,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp).widthIn(max = 600.dp).fillMaxWidth().heightIn(max = 700.dp),
            shape = com.dd3boh.outertune.ui.theme.AppShapes.Large,
            color = com.dd3boh.outertune.ui.theme.AppStyle.surfaces.sheetBackground,
            border = com.dd3boh.outertune.ui.theme.AppStyle.hairlineBorder,
            tonalElevation = 0.dp,
            shadowElevation = 6.dp,
        ) {
            Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 16.dp)) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 24.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioHeading(title, palette, Modifier.weight(1f))
                    IconButton(onClick = onDismiss) {
                        Icon(
                            Icons.Rounded.Close,
                            stringResource(R.string.radio_region_dialog_close),
                            tint = palette.muted,
                        )
                    }
                }
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 620.dp),
                    contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    items(options.chunked(3), key = { it.first().first }) { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { (key, label) ->
                                RadioRegionChoice(
                                    selected = label,
                                    isCurrent = key == region,
                                    palette = palette,
                                    modifier = Modifier.weight(1f),
                                    onClick = { onSelect(key) },
                                )
                            }
                            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RadioHeading(title: String, palette: RadioPalette, modifier: Modifier = Modifier) {
    Text(title, modifier, color = palette.ink, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge)
}

@Composable
private fun RadioSearch(
    query: String,
    onChange: (String) -> Unit,
    placeholder: String,
    palette: RadioPalette,
    modifier: Modifier,
    onSearch: (() -> Unit)?,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    OutlinedTextField(
        value = query, onValueChange = { onChange(it.take(120)) }, modifier = modifier,
        singleLine = true, shape = tileShape,
        placeholder = { Text(placeholder, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = {
            if (onSearch == null) Icon(Icons.Rounded.Search, null, tint = palette.muted)
            else IconButton(onClick = onSearch) { Icon(Icons.Rounded.Search, "搜索电台", tint = palette.muted) }
        },
        trailingIcon = if (query.isNotEmpty()) {
            { IconButton(onClick = { onChange("") }) { Icon(Icons.Rounded.Close, "清除搜索", tint = palette.muted) } }
        } else null,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { keyboard?.hide(); focus.clearFocus(); onSearch?.invoke() }),
        colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = palette.tile, unfocusedContainerColor = palette.tile,
            focusedTextColor = palette.ink, unfocusedTextColor = palette.ink, focusedBorderColor = palette.accent,
            unfocusedBorderColor = Color.Transparent, unfocusedPlaceholderColor = palette.muted, focusedPlaceholderColor = palette.muted,
            cursorColor = palette.accent),
    )
}

@Composable
private fun StationCard(station: RadioStation, color: Color, favorite: Boolean, modifier: Modifier, onPlay: () -> Unit, onFavorite: () -> Unit) {
    val title = if (station.stationUuid == "qtfm:15318569") "亚洲粤语台" else station.displayTitle
    Box(modifier.clip(tileShape).background(color).clickable(onClick = onPlay).heightIn(min = 92.dp)) {
        Canvas(Modifier.matchParentSize()) {
            val origin = Offset(size.width * .9f, size.height * .24f)
            repeat(5) { index ->
                drawCircle(Color.White.copy(alpha = .075f), (25 + index * 17).dp.toPx(), origin,
                    style = Stroke(1.dp.toPx()))
            }
        }
        Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, bottom = 12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    Box(Modifier.size(30.dp).background(Color.Black.copy(alpha = .13f), CircleShape), contentAlignment = Alignment.Center) {
                        Icon(if (station.stationUuid == "cn:cnr-music") Icons.Outlined.MusicNote else Icons.Outlined.Radio,
                            null, Modifier.size(19.dp), tint = Color.White)
                    }
                }
                FavoriteIcon(favorite, Color.White, onFavorite)
            }
            Text(title, Modifier.padding(end = 8.dp, top = 5.dp), color = Color.White,
                fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun FavoriteIcon(favorite: Boolean, color: Color, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(if (favorite) Icons.Rounded.Star else Icons.Outlined.StarBorder,
            if (favorite) "取消收藏" else "收藏电台", tint = color)
    }
}

@Composable
private fun RadioBadge(icon: ImageVector, palette: RadioPalette, size: Int) {
    Box(Modifier.size(size.dp).background(palette.tint, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(23.dp), tint = palette.accent)
    }
}

private fun globalGenreIcon(tag: String?): ImageVector = when (tag) {
    "pop" -> Icons.Outlined.MusicNote
    "news" -> Icons.AutoMirrored.Outlined.Article
    "rock" -> Icons.Outlined.ElectricBolt
    "electronic" -> Icons.Outlined.Equalizer
    "world" -> Icons.Outlined.Public
    "religious" -> Icons.Outlined.Church
    "classical" -> Icons.Outlined.Piano
    "jazz" -> Icons.Outlined.LibraryMusic
    "country" -> Icons.Outlined.Landscape
    "hip hop" -> Icons.Outlined.Headphones
    else -> Icons.Outlined.GridView
}

private val RadioCategory.icon: ImageVector
    get() = when (this) {
        RadioCategory.MUSIC -> Icons.Outlined.MusicNote
        RadioCategory.TRAFFIC -> Icons.Outlined.DirectionsCar
        RadioCategory.ECONOMY -> Icons.AutoMirrored.Outlined.TrendingUp
        RadioCategory.ARTS -> Icons.Outlined.TheaterComedy
        RadioCategory.CITY -> Icons.Outlined.Apartment
        RadioCategory.SPORTS -> Icons.Outlined.SportsBasketball
        RadioCategory.BILINGUAL -> Icons.Outlined.Translate
        RadioCategory.GENERAL -> Icons.Outlined.GridView
        RadioCategory.LIFE -> Icons.Outlined.Home
        RadioCategory.TRAVEL -> Icons.Outlined.BusinessCenter
        RadioCategory.FOLK -> Icons.Outlined.MicNone
        RadioCategory.DIALECT -> Icons.Outlined.ChatBubbleOutline
        RadioCategory.NEWS -> Icons.AutoMirrored.Outlined.Article
    }

private fun recentTime(timestamp: Long, now: Long): String {
    val minutes = (now - timestamp).coerceAtLeast(0) / 60_000
    if (minutes < 1) return "刚刚"
    if (minutes < 60) return "${minutes} 分钟前"
    val yesterday = Calendar.getInstance().apply { timeInMillis = now; add(Calendar.DAY_OF_YEAR, -1) }
    val date = Calendar.getInstance().apply { timeInMillis = timestamp }
    if (yesterday.get(Calendar.YEAR) == date.get(Calendar.YEAR) && yesterday.get(Calendar.DAY_OF_YEAR) == date.get(Calendar.DAY_OF_YEAR)) return "昨天"
    if (minutes < 1_440) return "${minutes / 60} 小时前"
    return SimpleDateFormat("M月d日", Locale.CHINA).format(Date(timestamp))
}
