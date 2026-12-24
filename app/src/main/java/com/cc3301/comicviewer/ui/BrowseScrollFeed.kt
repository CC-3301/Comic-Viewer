package com.cc3301.comicviewer.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.cc3301.comicviewer.core.view.ViewMode
import com.cc3301.comicviewer.ui.session.BrowseSession

/**
 * 滚动位置的测量接线：只把界面这一侧的滚动状态读数喂给浏览会话模块，
 * 「记一次 + 结束进屏会话 + 打点」都在 [BrowseSession.onLayerLeft] 里。
 *
 * 档位用 [rememberUpdatedState] 读当下值：切档位不重建两档滚动状态，捕值会读到另一个容器的索引。
 *
 * 离场时点是事件时刻（既不经短帧，也不订阅滚动状态），因此首个可见项不会先被短帧夹过。
 */
/** 当下档位的首个可见项索引：两档滚动状态只取当前档位那一份（网格按列数折算） */
private fun currentScrollItemIndex(
    listState: LazyListState,
    gridState: LazyGridState,
    view: ViewMode,
): Int = restoredScrollItemIndex(
    listIndex = listState.firstVisibleItemIndex,
    gridIndex = gridState.firstVisibleItemIndex,
    columns = view.columns,
)

@Composable
internal fun BrowseScrollLeaveEffect(
    view: ViewMode,
    listState: LazyListState,
    gridState: LazyGridState,
    session: BrowseSession,
    resetKey: BrowseScrollResetKey,
) {
    val viewNow by rememberUpdatedState(view)
    DisposableEffect(listState, gridState) {
        onDispose {
            session.onLayerLeft(resetKey, currentScrollItemIndex(listState, gridState, viewNow), viewNow.isGrid)
        }
    }
}

/**
 * 切后台 / 被阅读页整屏盖住（生命周期 `ON_STOP`）的测量接线：只读当下索引并交给 [BrowseSession.onStop]，
 * 「只记一次、不结束进屏会话」的判据在模块里。
 *
 * 读数与效果键同 [BrowseScrollLeaveEffect] 同一口径：两份滚动状态直接进闭包、也进效果键——换代重建状态时
 * 观察者必然重登记、闭包必然拿着新状态。
 */
@Composable
internal fun BrowseScrollOnStopEffect(
    session: BrowseSession,
    resetKey: BrowseScrollResetKey,
    listState: LazyListState,
    gridState: LazyGridState,
    view: ViewMode,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val viewNow by rememberUpdatedState(view)
    DisposableEffect(lifecycleOwner, listState, gridState) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                session.onStop(resetKey, currentScrollItemIndex(listState, gridState, viewNow), viewNow.isGrid)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
}