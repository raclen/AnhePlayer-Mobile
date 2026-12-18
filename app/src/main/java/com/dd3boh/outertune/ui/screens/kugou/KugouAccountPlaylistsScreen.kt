package com.dd3boh.outertune.ui.screens.kugou

import android.net.Uri
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import com.dd3boh.outertune.source.kugou.KugouAccountStatus
import com.dd3boh.outertune.ui.utils.LoadMoreOnScroll
import com.dd3boh.outertune.viewmodels.KugouAccountPlaylistsViewModel

internal fun kugouAccountPlaylistRoute(listId: String, accountScope: String): String =
    "kugou/account-playlist/${Uri.encode(listId)}?accountScope=${Uri.encode(accountScope)}"

// 自动翻页补足当前分区条目的上限，避免账号只有另一类歌单时一直翻到底。
private const val AUTO_LOAD_PAGE_LIMIT = 10

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KugouAccountPlaylistsScreen(
    navController: NavController,
    scrollBehavior: TopAppBarScrollBehavior,
    initialSection: String = "",
    viewModel: KugouAccountPlaylistsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    val account by viewModel.accountState.collectAsState()
    val signedIn = account.status == KugouAccountStatus.SIGNED_IN
    val current = state.accountScope == account.accountScope
    // 「我的歌单」与「收藏歌单」的查看全部各自只看本分区，不把另一分区混进同一个列表。
    val collectedOnly = initialSection == "collected"
    val playlists = remember(state.playlists, collectedOnly) {
        state.playlists.filter { it.isCollected == collectedOnly }
    }
    val pageTitle = if (collectedOnly) "收藏歌单" else "我的歌单"
    val subtitle = if (collectedOnly) "账号收藏的他人歌单" else "账号创建及默认歌单"
    val listState = rememberLazyListState()
    // 账号列表接口按「自建 + 收藏」混合分页，当前分区的这一页可能没有条目，自动继续翻页直到出现或加载完（有上限）。
    var autoLoadedPages by rememberSaveable(collectedOnly) { mutableIntStateOf(0) }
    // 手动刷新或切换账号后重新计数，避免上一次翻到上限后无法再自动补足。
    LaunchedEffect(state.accountScope) { autoLoadedPages = 0 }
    LaunchedEffect(state.loading, state.retryRefresh) { if (state.loading && state.retryRefresh) autoLoadedPages = 0 }
    LaunchedEffect(collectedOnly, signedIn, current, state.loading, state.error, state.pagination.hasMore, state.pagination.page, playlists.size) {
        if (signedIn && current && playlists.isEmpty() && state.pagination.hasMore &&
            state.pagination.page > 0 && !state.loading && state.error == null &&
            autoLoadedPages < AUTO_LOAD_PAGE_LIMIT) {
            autoLoadedPages += 1
            viewModel.loadMore()
        }
    }
    LoadMoreOnScroll(
        listState,
        enabled = signedIn && current && state.pagination.hasMore && !state.loading && state.error == null,
        onLoadMore = viewModel::loadMore,
    )
    CancelOnKugouPageStop(viewModel::cancelLoading)
    KugouScreenFrame(pageTitle, navController, scrollBehavior) {
        LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = kugouContentPadding()) {
            if (!signedIn) {
                item("account") {
                    if (account.status == KugouAccountStatus.RESTORING) KugouMessage("正在恢复酷狗账号…")
                    else KugouAuthNotice(if (account.status == KugouAccountStatus.EXPIRED) "酷狗授权已过期，请重新登录查看$pageTitle。" else "登录酷狗账号，查看$pageTitle。") {
                        navController.navigate("settings/kugou")
                    }
                }
            } else if (!current) {
                item("restoring") { KugouLoadingStatus("正在加载$pageTitle…", Modifier.padding(horizontal = 16.dp)) }
            } else {
                val hasMoreSuffix = if (state.pagination.hasMore) "+" else ""
                item("header") {
                    KugouSectionTitle("$pageTitle (${playlists.size}$hasMoreSuffix)", "刷新", subtitle) { viewModel.refresh() }
                    if (state.loading) TextButton(onClick = viewModel::cancelLoading) { Text("取消加载") }
                }
                items(playlists, key = { it.listId }) { playlist ->
                    KugouAccountPlaylistRow(playlist, account.accountScope.orEmpty(), navController)
                }
                // 自动翻页补足当前分区时先不显示空态，避免每页闪一下提示。
                val autoLoadingMore = playlists.isEmpty() && state.pagination.hasMore &&
                    autoLoadedPages < AUTO_LOAD_PAGE_LIMIT && state.error == null
                if (state.pagination.page > 0 && playlists.isEmpty() && !state.loading && !autoLoadingMore && state.error == null) {
                    item("empty") {
                        KugouMessage(when {
                            state.pagination.hasMore -> "此页暂无歌单，可继续加载。"
                            collectedOnly -> "暂无收藏歌单。"
                            else -> "此账号暂无自建或默认歌单。"
                        })
                    }
                }
                item("footer") { KugouPageFooter(state.loading, state.pagination.hasMore, state.error, viewModel::retry, state.pagination.page) }
            }
        }
    }
}
