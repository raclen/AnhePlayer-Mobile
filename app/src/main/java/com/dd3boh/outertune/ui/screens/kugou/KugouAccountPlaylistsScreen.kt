package com.dd3boh.outertune.ui.screens.kugou

import android.net.Uri
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation.NavController
import com.dd3boh.outertune.source.kugou.KugouAccountStatus
import com.dd3boh.outertune.ui.utils.LoadMoreOnScroll
import com.dd3boh.outertune.viewmodels.KugouAccountPlaylistsViewModel

internal fun kugouAccountPlaylistRoute(listId: String, accountScope: String): String =
    "kugou/account-playlist/${Uri.encode(listId)}?accountScope=${Uri.encode(accountScope)}"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KugouAccountPlaylistsScreen(
    navController: NavController,
    scrollBehavior: TopAppBarScrollBehavior,
    viewModel: KugouAccountPlaylistsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsState()
    val account by viewModel.accountState.collectAsState()
    val signedIn = account.status == KugouAccountStatus.SIGNED_IN
    val current = state.accountScope == account.accountScope
    val listState = rememberLazyListState()
    LoadMoreOnScroll(listState, enabled = signedIn && current && state.playlists.isNotEmpty() && state.pagination.hasMore && !state.loading && state.error == null,
        onLoadMore = viewModel::loadMore)
    CancelOnKugouPageStop(viewModel::cancelLoading)
    KugouScreenFrame("我的歌单", navController, scrollBehavior) {
        LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = kugouContentPadding()) {
            if (!signedIn) {
                item("account") {
                    if (account.status == KugouAccountStatus.RESTORING) KugouMessage("正在恢复酷狗账号…")
                    else KugouAuthNotice(if (account.status == KugouAccountStatus.EXPIRED) "酷狗授权已过期，请重新登录查看我的歌单。" else "登录酷狗账号，查看创建、收藏和默认歌单。") {
                        navController.navigate("settings/kugou")
                    }
                }
            } else if (!current) {
                item("restoring") { KugouLoadingStatus("正在加载我的歌单…", Modifier.padding(horizontal = 16.dp)) }
            } else {
                item("header") {
                    KugouSectionTitle("我的歌单", "刷新", "本人账号创建、收藏及默认歌单") { viewModel.refresh() }
                    if (state.loading) TextButton(onClick = viewModel::cancelLoading) { Text("取消加载") }
                }
                items(state.playlists, key = { it.listId }) { playlist ->
                    KugouAccountPlaylistRow(playlist, account.accountScope.orEmpty(), navController)
                }
                if (state.pagination.page > 0 && state.playlists.isEmpty() && !state.loading && state.error == null) item("empty") {
                    KugouMessage(if (state.pagination.hasMore) "此页暂无歌单，可继续加载。" else "此账号暂无歌单。")
                }
                item("footer") { KugouPageFooter(state.loading, state.pagination.hasMore, state.error, viewModel::retry, state.pagination.page) }
            }
        }
    }
}
