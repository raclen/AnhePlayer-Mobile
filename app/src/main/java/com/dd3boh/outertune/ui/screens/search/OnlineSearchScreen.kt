package com.dd3boh.outertune.ui.screens.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowOutward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.dd3boh.outertune.LocalDatabase
import com.dd3boh.outertune.LocalPlayerAwareWindowInsets
import com.dd3boh.outertune.R
import com.dd3boh.outertune.ui.component.LazyColumnScrollbar
import com.dd3boh.outertune.ui.dialog.DefaultDialog
import com.dd3boh.outertune.ui.theme.AppShapes
import com.dd3boh.outertune.ui.theme.AppStyle
import com.dd3boh.outertune.viewmodels.OnlineSearchSuggestionViewModel
import kotlinx.coroutines.delay

@Composable
internal fun OnlineSearchScreen(
    query: String,
    onFill: (String) -> Unit,
    onSearch: (String) -> Unit,
    viewModel: OnlineSearchSuggestionViewModel = hiltViewModel(),
) {
    val database = LocalDatabase.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val viewState by viewModel.viewState.collectAsState()
    val lazyListState = rememberLazyListState()
    var showClearConfirm by rememberSaveable { mutableStateOf(false) }
    val keyword = query.trim()
    val history = viewState.history.takeIf { viewState.query == keyword }.orEmpty()
    val suggestionInsets = LocalPlayerAwareWindowInsets.current
        .only(WindowInsetsSides.Bottom)
        .union(WindowInsets.ime.only(WindowInsetsSides.Bottom))

    LaunchedEffect(query) {
        if (keyword.isNotEmpty()) delay(300)
        viewModel.query.value = keyword
        lazyListState.scrollToItem(0)
    }
    LaunchedEffect(lazyListState) {
        // 只在用户拖动历史列表时收起键盘，过滤或删除记录造成的布局变化不影响输入。
        lazyListState.interactionSource.interactions.collect { interaction ->
            if (interaction is DragInteraction.Start) keyboardController?.hide()
        }
    }

    if (showClearConfirm) {
        DefaultDialog(
            onDismiss = { showClearConfirm = false },
            title = { Text(stringResource(R.string.clear_search_history)) },
            buttons = {
                TextButton(onClick = { showClearConfirm = false }) { Text("取消") }
                TextButton(onClick = {
                    database.query { clearSearchHistory() }
                    showClearConfirm = false
                }) { Text("清空") }
            },
        ) {
            Text(stringResource(R.string.clear_search_history_confirm))
        }
    }

    Box(
        modifier = Modifier.fillMaxSize().windowInsetsPadding(suggestionInsets),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 720.dp)
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp),
        ) {
            if (history.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (keyword.isEmpty()) "最近搜索" else "匹配的搜索历史",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f).padding(start = 4.dp),
                    )
                    if (keyword.isEmpty()) {
                        TextButton(onClick = { showClearConfirm = true }) {
                            Text("清空", color = AppStyle.surfaces.subText)
                        }
                    }
                }
                Surface(
                    modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                    shape = AppShapes.Medium,
                    color = AppStyle.surfaces.cardBackground,
                    border = AppStyle.hairlineBorder,
                    shadowElevation = 0.dp,
                    tonalElevation = 0.dp,
                ) {
                    Box {
                        LazyColumn(state = lazyListState, modifier = Modifier.fillMaxWidth()) {
                            itemsIndexed(history, key = { _, entry -> entry.query }) { index, entry ->
                                Column(Modifier.animateItem()) {
                                    SearchHistoryRow(
                                        query = entry.query,
                                        onClick = { onSearch(entry.query) },
                                        onDelete = { database.query { delete(entry) } },
                                        onFill = { onFill(entry.query) },
                                    )
                                    if (index != history.lastIndex) {
                                        HorizontalDivider(
                                            modifier = Modifier.padding(start = 48.dp, end = 16.dp),
                                            thickness = Dp.Hairline,
                                            color = AppStyle.surfaces.hairlineColor,
                                        )
                                    }
                                }
                            }
                        }
                        LazyColumnScrollbar(state = lazyListState, modifier = Modifier.matchParentSize())
                    }
                }
            } else if (viewState.initialized && viewState.query == keyword) {
                if (keyword.isEmpty()) {
                    SearchHistoryEmptyState()
                } else {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 28.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text("没有匹配的历史记录", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "点击上方搜索按钮，或使用键盘搜索。",
                            style = MaterialTheme.typography.bodySmall,
                            color = AppStyle.surfaces.subText,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchHistoryRow(
    query: String,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    onFill: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClickLabel = "搜索此关键词", onClick = onClick)
            .padding(start = 16.dp, end = 4.dp),
    ) {
        Icon(
            Icons.Rounded.History,
            contentDescription = null,
            tint = AppStyle.surfaces.subText,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = query,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
            Icon(
                Icons.Rounded.Close,
                contentDescription = "删除搜索记录",
                tint = AppStyle.surfaces.subText,
                modifier = Modifier.size(18.dp),
            )
        }
        IconButton(onClick = onFill, modifier = Modifier.size(48.dp)) {
            Icon(
                Icons.Rounded.ArrowOutward,
                contentDescription = "填入搜索框",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun SearchHistoryEmptyState() {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
        ) {
            Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) {
                Icon(
                    Icons.Rounded.MusicNote,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(30.dp),
                )
            }
        }
        Text(
            "找到想听的音乐",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
        Text(
            "输入歌名、歌手或歌单，选择平台开始搜索。",
            style = MaterialTheme.typography.bodyMedium,
            color = AppStyle.surfaces.subText,
            textAlign = TextAlign.Center,
        )
    }
}
