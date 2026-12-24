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
 * 为什么必须读**当下**档位：[view] 是不可变枚举，而切档位**不会**重建两档滚动状态（那两个 key 只有复位键）
 * ⇒ 捕值（把 `view` 捕进效应闭包）会去读**另一个容器**的索引（网格档进屏 → 切列表档 → 滚到 20 → 离场，
 * 记下的是 gridState 的 600），再经 `unclippedRestoredScrollIndex` 的「取较大者」抬成「未夹的值」
 * ⇒ 返回后从错位置恢复、还多发请求。[rememberUpdatedState] 读当下值才记 20。
 *
 * 离场时点是事件时刻（既不经短帧，也不订阅滚动状态），因此首个可见项不会先被短帧夹过。
 */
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
            val indexOnLeave = restoredScrollItemIndex(
                listIndex = listState.firstVisibleItemIndex,
                gridIndex = gridState.firstVisibleItemIndex,
                columns = viewNow.columns,
            )
            session.onLayerLeft(resetKey, indexOnLeave, viewNow.isGrid)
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
                val index = restoredScrollItemIndex(
                    listIndex = listState.firstVisibleItemIndex,
                    gridIndex = gridState.firstVisibleItemIndex,
                    columns = viewNow.columns,
                )
                session.onStop(resetKey, index, viewNow.isGrid)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
}