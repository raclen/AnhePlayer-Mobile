package com.dd3boh.outertune.ui.screens.search

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import com.dd3boh.outertune.LocalDatabase
import com.dd3boh.outertune.constants.PauseSearchHistoryKey
import com.dd3boh.outertune.constants.SearchSourceKey
import com.dd3boh.outertune.db.entities.SearchHistory
import com.dd3boh.outertune.source.SearchPlatform
import com.dd3boh.outertune.source.subsonic.SubsonicServerStore
import com.dd3boh.outertune.ui.component.button.IconButton
import com.dd3boh.outertune.ui.screens.online.SaltZonePillChip
import com.dd3boh.outertune.ui.theme.AppShapes
import com.dd3boh.outertune.ui.theme.AppStyle
import com.dd3boh.outertune.ui.utils.songSearchRoute
import com.dd3boh.outertune.viewmodels.OnlineSearchType
import com.dd3boh.outertune.utils.dataStore
import com.dd3boh.outertune.utils.get
import com.dd3boh.outertune.utils.rememberPreference

/** 全局搜索统一页面：输入、历史与结果共用一条导航栈。 */
@Composable
fun SearchScreen(navController: NavController, entry: NavBackStackEntry) {
    // 固定绑定当前路由对应的 NavBackStackEntry，避免转场动画期间受 currentBackStackEntry 变化影响而误切回历史输入页。
    val route = entry.destination.route.orEmpty()
    val resultPage = route.startsWith("search/")
    val routeQuery = entry.arguments?.getString("query").orEmpty()
    val routeSource = entry.arguments?.getString("source")
    val routeType = entry.arguments?.getString("type")
    val context = androidx.compose.ui.platform.LocalContext.current
    val database = LocalDatabase.current
    val focusManager = LocalFocusManager.current
    val focusRequester = remember { FocusRequester() }
    val serverStore = remember(context) { SubsonicServerStore.get(context) }
    val servers by serverStore.servers.collectAsState()
    val platforms = remember(servers) { SearchPlatform.entries(servers) }
    val (preferredPlatformId, setPreferredPlatformId) = rememberPreference(
        SearchSourceKey,
        SearchPlatform.KUGOU.platformId,
    )
    var query by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue(routeQuery)) }
    var platformId by rememberSaveable(routeSource) {
        mutableStateOf(
            SearchPlatform.resolveInitial(routeSource, preferredPlatformId, servers)?.platformId
                ?: SearchPlatform.KUWO.platformId,
        )
    }
    val platform = remember(platformId, platforms) {
        platforms.firstOrNull { it.platformId == platformId }
            ?: platforms.firstOrNull()
            ?: SearchPlatform.KUWO
    }
    var searchType by rememberSaveable {
        mutableStateOf(OnlineSearchType.fromRoute(routeType))
    }
    var queryFieldFocused by remember { mutableStateOf(false) }

    LaunchedEffect(resultPage, routeQuery) {
        if (resultPage && query.text != routeQuery) query = TextFieldValue(routeQuery, TextRange(routeQuery.length))
        if (!resultPage) focusRequester.requestFocus()
    }
    LaunchedEffect(platforms, platform) {
        if (platforms.none { it.platformId == platformId }) {
            platformId = platforms.firstOrNull()?.platformId ?: SearchPlatform.KUWO.platformId
        }
        if (!searchType.supportedBy(platform)) {
            searchType = OnlineSearchType.SONGS
        }
    }

    fun submit(value: String = query.text) {
        val keyword = value.trim()
        if (keyword.isEmpty()) return
        focusManager.clearFocus()
        setPreferredPlatformId(platform.platformId)
        navController.navigate(songSearchRoute(keyword, platform.platformId, searchType = searchType.routeValue)) {
            popUpTo("search") { inclusive = false }
            launchSingleTop = true
        }
        if (context.dataStore[PauseSearchHistoryKey] != true) {
            database.query { insert(SearchHistory(query = keyword)) }
        }
    }

    BackHandler {
        val shouldNavigateUp = !resultPage || !queryFieldFocused
        focusManager.clearFocus()
        if (shouldNavigateUp) navController.navigateUp()
    }

    Column(
        modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
    ) {
        SearchInput(query, { query = it }, ::submit, {
            val shouldNavigateUp = !resultPage || !queryFieldFocused
            focusManager.clearFocus()
            if (shouldNavigateUp) navController.navigateUp()
        }, focusRequester, onFocusChanged = { queryFieldFocused = it })
        if (!resultPage) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SearchPlatformTabBar(
                    platforms = platforms,
                    selectedPlatform = platform,
                    searchType = searchType,
                    onSelectPlatform = {
                        platformId = it.platformId
                        setPreferredPlatformId(it.platformId)
                        if (!searchType.supportedBy(it)) {
                            searchType = OnlineSearchType.SONGS
                        }
                    },
                )
                SearchTypePicker(platform, searchType) { searchType = it }
            }
            Box(Modifier.weight(1f).fillMaxWidth().zIndex(1f)) {
                OnlineSearchScreen(
                    query = query.text,
                    onFill = { value -> query = TextFieldValue(value, TextRange(value.length)) },
                    onSearch = ::submit,
                )
            }
        } else {
            Box(Modifier.weight(1f).fillMaxWidth().zIndex(1f)) {
                OnlineSearchResult(
                    navController,
                    platforms = platforms,
                    onTypeChange = { searchType = it },
                    onSourceChange = {
                        platformId = it.platformId
                        setPreferredPlatformId(it.platformId)
                    },
                )
            }
        }
    }
}

@Composable
private fun SearchInput(
    query: TextFieldValue,
    onQueryChange: (TextFieldValue) -> Unit,
    onSubmit: () -> Unit,
    onBack: () -> Unit,
    focusRequester: FocusRequester,
    onFocusChanged: (Boolean) -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        shape = AppShapes.Medium,
        color = AppStyle.surfaces.cardBackground,
        border = AppStyle.hairlineBorder,
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            IconButton(
                onClick = onBack,
            ) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回") }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                modifier = Modifier.weight(1f).focusRequester(focusRequester).onFocusChanged { onFocusChanged(it.isFocused) },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
                decorationBox = { input ->
                    Box(contentAlignment = Alignment.CenterStart, modifier = Modifier.fillMaxWidth().padding(vertical = 13.dp)) {
                        if (query.text.isEmpty()) Text("搜索歌曲、歌手或歌单", color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        input()
                    }
                },
            )
            if (query.text.isNotEmpty()) {
                IconButton(onClick = { onQueryChange(TextFieldValue()) }) { Icon(Icons.Rounded.Close, "清空搜索词") }
            }
            IconButton(onClick = onSubmit, enabled = query.text.isNotBlank()) { Icon(Icons.Rounded.Search, "搜索") }
        }
    }
}

@Composable
private fun SearchTypePicker(platform: SearchPlatform, selected: OnlineSearchType, onSelect: (OnlineSearchType) -> Unit) {
    val visibleTypes = remember(platform) {
        OnlineSearchType.entries.filter { it.supportedBy(platform) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(horizontal = 16.dp)) {
        visibleTypes.forEach { type ->
            SaltZonePillChip(
                text = type.displayName,
                selected = type == selected,
                onClick = { onSelect(type) },
            )
        }
    }
}
