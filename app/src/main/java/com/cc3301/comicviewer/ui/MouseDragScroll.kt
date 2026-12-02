package com.cc3301.comicviewer.ui

import android.view.ViewTreeObserver
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.DecayAnimationSpec
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.splineBasedDecay
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.cc3301.comicviewer.core.input.MouseDragEffect
import com.cc3301.comicviewer.core.input.MouseDragInput
import com.cc3301.comicviewer.core.input.MouseDragScrollGesture
import com.cc3301.comicviewer.core.input.SystemGestureBands
import com.cc3301.comicviewer.core.input.inSystemGestureBands
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * 鼠标左键按住拖动 = 纵向滚动（spec 故事 36 的补口）。
 *
 * **为什么需要它**：Compose 1.7.2 的 `Modifier.scrollable`（`LazyColumn` / `LazyVerticalGrid` 的地基）
 * 明确拒绝鼠标源拖动——`canDrag` 判定就是 `change.type != PointerType.Mouse`，所以滚轮能滚、
 * 鼠标按住拖动在浏览页与阅读器里都不产生滚动。判定逻辑在 `core/input/MouseDragScrollGesture`（有单测），
 * 本修饰符只做三件事：把指针事件翻译成手势输入、把效果落到 [state] 上、松手按速度做惯性减速。
 *
 * 分层：
 * - 只认 [PointerType.Mouse] 且不是右键/中键（Out of Scope：右键拖动与中键不在本范围内，
 *   不报按键信息时（buttonState 为空）仍当作左键，不至于在个别鼠标上整段失效）；
 *   触摸/触控笔整段不介入（内建滚动照旧）。
 * - 在 [PointerEventPass.Initial] 里读事件，因此**外层的下拉更新先看到、先消费**（`ui/PullToRefreshArea`
 *   在列表顶部向下拖动时消费掉增量），本修饰符看到已消费的增量即整段让位——不会「又刷新又滚动」。
 * - 越过触摸斜率才算拖动（只看纵向累计位移，与内建滚动同一口径）；因此阅读器的左键单击仍走触摸区域。
 * - 唤醒段里的按下整段让位：指针隐藏时的那一次左键按下只唤醒指针（判据在 `core/input/PointerAutoHide`），
 *   本修饰符在按下那一刻问一次，这一段不滚、也不给惯性。
 * - 窗口失焦即作废：失焦一次，焦点代号加一；拖动段与惯性在**要落地的那一刻**比一次代号，
 *   不等即整段作废——不靠取消输入协程、也不等界面重组，因此后到的指针事件同样滚不动，
 *   回到前台不补跑、画面停在失焦那一刻。
 * - 从边上起手的拖动整段作废：按下点（换算到窗口坐标后）落在任一条边的系统手势禁区内即不滚、
 *   也不给惯性——这种拖动会被系统接走，而应用收到的那串事件与「用户真想滚」时完全一样，
 *   没有取消信号可依赖，只能按起手位置划禁区。
 *
 * @param state 该容器自己的滚动状态（`LazyListState` / `LazyGridState` 都是 [ScrollableState]）；
 *   滚动量与内建滚动同口径（正 = 向后滚）。
 */
internal fun Modifier.mouseDragScroll(
    state: ScrollableState,
    /**
     * 这一次按下是不是「隐藏时按下唤醒指针」那一段里的（判据在 `core/input/PointerAutoHide.inWakeSegment`）：
     * 是则本段整段让位，不滚也不给惯性。必填：不处理指针的页面给 `{ false }`，不靠省参数静默失效。
     */
    inWakeSegment: () -> Boolean,
    /**
     * 每真的落地一份拖动增量报一次（容器吃下的增量非零）：条漫据此解除跳页钉住
     * （见 `core/touch/WebtoonJumpPin`）。带内起手的段整段作废、一帧都不滚，滚到头的增量
     * 容器一点都不吃，两种都不报。读的是最新一次组合给的那一份。
     * 必填：不关心滚动的地方给空 lambda，不靠省参数静默失效。
     */
    onUserScroll: () -> Unit,
): Modifier = composed {
    val scrollNotify = rememberUpdatedState(onUserScroll)
    val hostView = LocalView.current
    // 窗口焦点代号：每次失焦加一。判据在「这一条输入要不要落地」上（见 [MouseDragScrollGesture]），
    // 所以这里要的是一个随时可读的普通计数：它不是快照状态，读它不引起重组，也不受重组时机影响。
    val focusEpoch = remember { AtomicInteger(0) }
    DisposableEffect(hostView) {
        val listener = ViewTreeObserver.OnWindowFocusChangeListener { hasFocus ->
            if (!hasFocus) focusEpoch.incrementAndGet()
        }
        hostView.viewTreeObserver.addOnWindowFocusChangeListener(listener)
        onDispose { hostView.viewTreeObserver.removeOnWindowFocusChangeListener(listener) }
    }
    // 用可更新的状态揣着，系统栏收放不重启输入协程（在飞的那段拖动与惯性不受影响）
    val gestureBands = rememberUpdatedState(systemGestureBands(LocalDensity.current))
    // 按下点是节点本地坐标，禁区从窗口边量起：记住本节点在窗口里的位置
    val windowOrigin = remember { mutableStateOf(Offset.Zero) }
    pointerInput(state) {
        val gesture = MouseDragScrollGesture(touchSlopPx = viewConfiguration.touchSlop)
        val tracker = VelocityTracker()
        val decay = splineBasedDecay<Float>(this)
        coroutineScope {
            var flingJob: Job? = null
            awaitPointerEventScope {
                while (true) {
                    val down = awaitFreshPointerDown(pass = PointerEventPass.Initial)
                    // 按下即「抓住」内容：上一次松手留下的惯性就地停住（与内建滚动同一手感）
                    flingJob?.cancel()
                    // 本段按下时的焦点代号：这一段之后每一条输入都拿它比，跨过失焦即整段作废
                    val downFocusEpoch = focusEpoch.get()
                    gesture.handle(
                        MouseDragInput.Down(
                            y = down.position.y,
                            fromMousePrimary = down.type == PointerType.Mouse &&
                                !currentEvent.buttons.isSecondaryPressed &&
                                !currentEvent.buttons.isTertiaryPressed,
                            focusEpoch = downFocusEpoch,
                            systemOwnsGesture = inSystemGestureBands(
                                x = down.position.x + windowOrigin.value.x,
                                y = down.position.y + windowOrigin.value.y,
                                windowWidthPx = hostView.rootView.width.toFloat(),
                                windowHeightPx = hostView.rootView.height.toFloat(),
                                bands = gestureBands.value,
                            ),
                            inWakeSegment = inWakeSegment(),
                        ),
                    )
                    tracker.resetTracking()
                    tracker.addPosition(down.uptimeMillis, down.position)
                    var cancelled = false
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == down.id }
                        if (change == null) {
                            cancelled = true
                            break
                        }
                        if (!change.pressed) break
                        // 滚轮/触控板：不属本手势，也不得被本修饰符消费（内层照常滚动）
                        if (event.type == PointerEventType.Scroll) continue
                        tracker.addPosition(change.uptimeMillis, change.position)
                        var takenOver = false
                        gesture.handle(
                            MouseDragInput.Drag(
                                y = change.position.y,
                                consumed = change.isConsumed,
                                focusEpoch = focusEpoch.get(),
                            ),
                        ).forEach { effect ->
                            // 穷尽 when：拖动阶段只可能产生 ScrollBy（惯性在抬手那一侧给）；
                            // 将来 handle 若在 Drag 上也给出别的效果，编译器会在这里报错（不再只写在注释里）
                            when (effect) {
                                is MouseDragEffect.ScrollBy -> if (effect.deltaPx != 0f) {
                                    val landedPx = state.dispatchRawDelta(effect.deltaPx)
                                    // 容器真的吃下了增量才算用户滚了：滚到头时增量被吃掉 0，列表一帧没动
                                    if (landedPx != 0f) scrollNotify.value()
                                    takenOver = true
                                }

                                is MouseDragEffect.Fling -> Unit
                            }
                        }
                        if (takenOver) change.consume()
                    }
                    val velocityY = if (cancelled) 0f else tracker.calculateVelocity().y
                    gesture.handle(
                        if (cancelled) {
                            MouseDragInput.Cancel
                        } else {
                            MouseDragInput.Up(velocityY = velocityY, focusEpoch = focusEpoch.get())
                        },
                    ).forEach { effect ->
                        if (effect is MouseDragEffect.Fling) {
                            flingJob?.cancel()
                            flingJob = launch {
                                // 惯性每帧落地前比一次代号：失焦后的第一帧就停，不补跑也不跳
                                flingBy(state, effect.velocityPxPerSec, decay) {
                                    gesture.flingMayLand(focusEpoch.get())
                                }
                            }
                        }
                    }
                }
            }
        }
    }
        .onGloballyPositioned { windowOrigin.value = it.boundsInWindow().topLeft }
}

/**
 * 松手惯性：按 [velocityPxPerSec]（正 = 向后滚）减速滚动；撞到边界后容器吃不掉增量，动画自然收尾。
 *
 * [mayLand] 每帧问一次（判据是「这一段按下之后窗口有没有失焦」）：作废后不再把增量交给容器，
 * 动画自己跑完就收——这样不依赖输入协程被取消的时机，回到前台也不再滚动。
 */
private suspend fun flingBy(
    state: ScrollableState,
    velocityPxPerSec: Float,
    decay: DecayAnimationSpec<Float>,
    mayLand: () -> Boolean,
) {
    var last = 0f
    Animatable(0f).animateDecay(velocityPxPerSec, decay) {
        val delta = value - last
        last = value
        if (mayLand()) state.dispatchRawDelta(delta)
    }
}

/** 本窗口的四边禁区；取法与判据见 [SystemGestureBands] */
@Composable
private fun systemGestureBands(density: Density): SystemGestureBands =
    WindowInsets.systemGestures.toBands(density).union(WindowInsets.systemBars.toBands(density))

private fun WindowInsets.toBands(density: Density): SystemGestureBands = SystemGestureBands(
    top = getTop(density).toFloat(),
    bottom = getBottom(density).toFloat(),
    // 左右是屏幕的物理边，与界面语言方向无关
    left = getLeft(density, LayoutDirection.Ltr).toFloat(),
    right = getRight(density, LayoutDirection.Ltr).toFloat(),
)
