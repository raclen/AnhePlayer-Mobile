package com.dd3boh.outertune.ui.utils

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dd3boh.outertune.ui.theme.AppStyle

/**
 * 判断当前容器是否适合启用横屏双栏（Master-Detail / 左右分栏）布局。
 */
fun BoxWithConstraintsScope.isLandscapeTwoPane(minWidth: Dp = 600.dp): Boolean =
    maxWidth >= minWidth && maxWidth > maxHeight

/**
 * 根据可用宽度计算列表展示列数；窄屏保持单列，横屏宽屏自动展开为多列。
 */
fun BoxWithConstraintsScope.adaptiveListColumns(
    minColumnWidth: Dp = 380.dp,
    maxColumns: Int = 2,
): Int = (maxWidth / minColumnWidth).toInt().coerceIn(1, maxColumns)

/**
 * 在 [LazyListScope] 中按列数统一渲染条目：单列保持原样，多列按行均分并裁剪边界防止滑动操作越界。
 */
inline fun <T> LazyListScope.itemsInGridRows(
    items: List<T>,
    columns: Int,
    crossinline key: (index: Int, item: T) -> Any,
    crossinline contentType: (index: Int, item: T) -> Any? = { _, _ -> null },
    horizontalSpacing: Dp = 12.dp,
    crossinline itemContent: @Composable BoxScope.(index: Int, item: T) -> Unit,
) {
    if (columns <= 1) {
        itemsIndexed(
            items = items,
            key = { index, item -> key(index, item) },
            contentType = { index, item -> contentType(index, item) },
        ) { index, item ->
            Box(modifier = Modifier.fillMaxWidth()) {
                itemContent(index, item)
            }
        }
    } else {
        val rows = items.chunked(columns)
        itemsIndexed(
            items = rows,
            key = { rowIndex, row ->
                "grid_row_${key(rowIndex * columns, row.first())}"
            },
            contentType = { rowIndex, row ->
                contentType(rowIndex * columns, row.first())
            },
        ) { rowIndex, row ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(horizontalSpacing),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            ) {
                row.forEachIndexed { colIndex, item ->
                    val globalIndex = rowIndex * columns + colIndex
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                    ) {
                        itemContent(globalIndex, item)
                    }
                }
                repeat(columns - row.size) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

/**
 * 横屏详情页通用的左右分栏容器：左侧固定信息与主操作区（超矮屏可内部滚动），右侧为可滚动歌曲列表。
 */
@Composable
fun LandscapeDetailSplit(
    insetsPadding: PaddingValues,
    modifier: Modifier = Modifier,
    leftWeight: Float = 0.36f,
    leftContent: @Composable ColumnScope.() -> Unit,
    rightContent: @Composable (listContentPadding: PaddingValues) -> Unit,
) {
    val direction = LocalLayoutDirection.current
    val leftScrollState = rememberScrollState()
    val rightContentPadding = PaddingValues(
        start = 4.dp,
        end = insetsPadding.calculateEndPadding(direction),
        top = insetsPadding.calculateTopPadding(),
        bottom = insetsPadding.calculateBottomPadding() + 12.dp,
    )

    Row(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .weight(leftWeight)
                .fillMaxHeight()
                .verticalScroll(leftScrollState)
                .padding(
                    start = insetsPadding.calculateStartPadding(direction) + 4.dp,
                    end = 8.dp,
                    top = insetsPadding.calculateTopPadding(),
                    bottom = insetsPadding.calculateBottomPadding() + 12.dp,
                ),
            content = leftContent,
        )

        VerticalDivider(
            modifier = Modifier
                .fillMaxHeight()
                .padding(vertical = 8.dp),
            thickness = Dp.Hairline,
            color = AppStyle.surfaces.hairlineColor,
        )

        Box(
            modifier = Modifier
                .weight(1f - leftWeight)
                .fillMaxHeight()
        ) {
            rightContent(rightContentPadding)
        }
    }
}
