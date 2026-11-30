package com.dd3boh.outertune.ui.utils

import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle

@Composable
internal fun LoadMoreOnScroll(state: LazyListState, enabled: Boolean, onLoadMore: () -> Unit) {
    ObserveForwardScroll(state, enabled, onLoadMore) {
        val layout = state.layoutInfo
        val last = layout.visibleItemsInfo.lastOrNull()?.index ?: return@ObserveForwardScroll false
        last >= layout.totalItemsCount - 3
    }
}

@Composable
internal fun LoadMoreOnScroll(state: LazyGridState, enabled: Boolean, onLoadMore: () -> Unit) {
    ObserveForwardScroll(state, enabled, onLoadMore) {
        val layout = state.layoutInfo
        val last = layout.visibleItemsInfo.lastOrNull()?.index ?: return@ObserveForwardScroll false
        last >= layout.totalItemsCount - 4
    }
}

@Composable
private fun ObserveForwardScroll(
    state: ScrollableState,
    enabled: Boolean,
    onLoadMore: () -> Unit,
    nearEnd: () -> Boolean,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val canLoad by rememberUpdatedState(enabled)
    val loadMore by rememberUpdatedState(onLoadMore)
    LaunchedEffect(state, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            // 只认向列表末尾滚动的动作。首屏放得下、键盘收起或上页返回都不应触发翻页。
            snapshotFlow { state.isScrollInProgress && state.lastScrolledForward && nearEnd() }
                .collect { approachingEnd ->
                    // 就绪状态不参与滚动边沿判定，避免停在页尾时因请求完成或失败而连续发请求。
                    if (approachingEnd && canLoad) loadMore()
                }
        }
    }
}
