package com.cc3301.comicviewer.ui

import android.view.InputDevice
import android.view.MotionEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.runtime.remember
import com.cc3301.comicviewer.core.reader.ZoomGeometry
import com.cc3301.comicviewer.ui.session.ReaderSession
import com.cc3301.comicviewer.ui.session.ReaderSessionPort
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 右键与左键共用同一条 Compose 点按通路（spec 故事 36）：系统对一次右键**同时**发出
 * 「带次键状态的 touch 按下/抬起」与 generic 的 [MotionEvent.ACTION_BUTTON_PRESS]/[MotionEvent.ACTION_BUTTON_RELEASE]，
 * 前者被点按识别器当成一次鼠标点击，后者不得再落成任何效果——否则一次右键会算两次。
 *
 * 真组合 [detectReaderTapGestures]，真往 [ComposeView] 发这两种事件，数点按与双击效果。
 * 要锁住的三件事：一次右键**只数到一次单击**、右键双击**与左键一样只放大一次**、
 * 只有 generic 事件而没有按下的那一段**一个效果都不发**。
 * 正向对照（`鼠标左键点击照常产生一次单击` / `触摸点击照常产生一次单击`）：同一份组合里真点一次要能数到一次，
 * 否则「右键只一次」可能只是因为事件根本没进来，那几条用例就没有判别力。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReaderRightClickSegmentTest {
    /** 识别器发出的效果计数 */
    private class Probe {
        var taps = 0
        var doubles = 0
    }

    /**
     * [onPointerEvent] 每有一个指针事件到这一层就调一次，给「事件确实送达」的正向对照用。
     */
    private fun screen(
        onPointerEvent: () -> Unit = {},
    ): Pair<Probe, ComposeView> {
        val probe = Probe()
        val view = composeViewInActivity {
            val session = remember {
                ReaderSession(
                    scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
                    progressScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
                    frameClock = { awaitCancellation() },
                )
            }
            // 点中区 = 单击（呼出菜单）、双击放大按落点取几何：两个效果在这里计数
            val port = remember {
                object : ReaderSessionPort {
                    override fun canMoveOnePage(forward: Boolean): Boolean = false
                    override suspend fun moveOnePage(forward: Boolean) = Unit
                    override suspend fun goPrev(): Boolean = false
                    override suspend fun goNext(): Boolean = false
                    override suspend fun neighborId(prev: Boolean): String? = null
                    override fun openMenu() { probe.taps++ }
                    override fun onCrossBook(forward: Boolean, targetBookId: String?) = Unit
                    override fun zoomGeometry(page: Int): ZoomGeometry {
                        probe.doubles++
                        return ZoomGeometry(0f, 0f, page, 0f, 0f, 0f, 0f)
                    }
                    override fun doubleTapScale(): Float = 1f
                    override fun pageAt(x: Float, y: Float): Int = 0
                    override fun viewportWidth(): Float = SCREEN_W.toFloat()
                }
            }
            MaterialTheme {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Color.Black)
                        // 只观测不消费：generic 通路的事件是否真进到了组合的指针管道
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    awaitPointerEvent()
                                    onPointerEvent()
                                }
                            }
                        }
                        .pointerInput(Unit) {
                            session.runTapInput(this, port, 0f)
                        },
                )
            }
        }
        view.layoutOnce(SCREEN_W, SCREEN_H)
        return probe to view
    }

    /**
     * 鼠标事件：工具类型标成 [MotionEvent.TOOL_TYPE_MOUSE]（识别器按指针类型分流），
     * [buttonState] 是这一次按下时按着的键（右键 = [MotionEvent.BUTTON_SECONDARY]）。
     */
    private fun mouseEvent(action: Int, buttonState: Int = 0): MotionEvent {
        val pointer = MotionEvent.PointerProperties().apply {
            id = 0
            toolType = MotionEvent.TOOL_TYPE_MOUSE
        }
        val coords = MotionEvent.PointerCoords().apply {
            x = CENTER_X
            y = CENTER_Y
            pressure = 1f
            size = 1f
        }
        return MotionEvent.obtain(
            0L, 0L, action, 1, arrayOf(pointer), arrayOf(coords),
            0, buttonState, 1f, 1f, 0, 0, InputDevice.SOURCE_MOUSE, 0,
        )
    }

    /** 发一次鼠标事件（generic motion 通路） */
    private fun ComposeView.mouse(action: Int) {
        val event = mouseEvent(action, MotionEvent.BUTTON_SECONDARY)
        dispatchGenericMotionEvent(event)
        event.recycle()
    }

    /** 系统发给窗口的一次右键：touch 流（带次键状态）的按下/抬起 + generic 的按下/抬起 */
    private fun ComposeView.rightClick() {
        val down = mouseEvent(MotionEvent.ACTION_DOWN, MotionEvent.BUTTON_SECONDARY)
        dispatchTouchEvent(down)
        down.recycle()
        mouse(MotionEvent.ACTION_BUTTON_PRESS)
        mouse(MotionEvent.ACTION_BUTTON_RELEASE)
        val up = mouseEvent(MotionEvent.ACTION_UP)
        dispatchTouchEvent(up)
        up.recycle()
    }

    /** 真按一次屏幕（触摸）：按下 + 抬起 */
    private fun ComposeView.tapScreen() {
        val down = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, CENTER_X, CENTER_Y, 0)
        dispatchTouchEvent(down)
        down.recycle()
        val up = MotionEvent.obtain(0L, 16L, MotionEvent.ACTION_UP, CENTER_X, CENTER_Y, 0)
        dispatchTouchEvent(up)
        up.recycle()
    }

    @Test
    fun `一次右键只落成一次点击`() {
        val (probe, view) = screen()
        view.rightClick()
        assertTrue(
            "一次右键要能在点按通路里落地（否则下面「只一次」可能是事件根本没进来）",
            view.layoutUntil(SCREEN_W, SCREEN_H) { probe.taps + probe.doubles > 0 },
        )
        assertEquals("一次右键只算一次单击", 1, probe.taps)
        assertEquals("一次右键不构成双击", 0, probe.doubles)
    }

    @Test
    fun `右键双击与左键一致只放大一次`() {
        val (probe, view) = screen()
        view.rightClick()
        view.rightClick()
        assertTrue(
            "右键连点两下要落成一次双击",
            view.layoutUntil(SCREEN_W, SCREEN_H) { probe.doubles == 1 },
        )
        assertEquals("右键双击只放大一次", 1, probe.doubles)
        assertEquals("右键双击不额外产生单击", 0, probe.taps)
    }

    @Test
    fun `次键的通用事件不产生点按效果`() {
        var delivered = 0
        val (probe, view) = screen(onPointerEvent = { delivered++ })
        // 「没有按下」的形态：只有 generic 按下、悬停移动与抬起，没有 touch 流
        view.mouse(MotionEvent.ACTION_BUTTON_PRESS)
        view.mouse(MotionEvent.ACTION_HOVER_MOVE)
        view.mouse(MotionEvent.ACTION_BUTTON_RELEASE)
        assertTrue(
            "generic 通路的事件要真的进到这一层（否则「没有点按效果」可能只是事件没送达）",
            view.layoutUntil(SCREEN_W, SCREEN_H) { delivered > 0 },
        )
        assertEquals("generic 的次键事件不得落成单击", 0, probe.taps)
        assertEquals("generic 的次键事件不得落成双击", 0, probe.doubles)
    }

    @Test
    fun `鼠标左键点击照常产生一次单击`() {
        val (probe, view) = screen()
        // 左键在窗口层是 touch 流（按下 + 抬起），源标鼠标：同一份判据下它必须落地成单击
        val down = mouseEvent(MotionEvent.ACTION_DOWN)
        view.dispatchTouchEvent(down)
        down.recycle()
        val up = mouseEvent(MotionEvent.ACTION_UP)
        view.dispatchTouchEvent(up)
        up.recycle()
        assertTrue(
            "鼠标左键按下要能进点按识别器（否则右键那几条的判别力就落空了）",
            view.layoutUntil(SCREEN_W, SCREEN_H) { probe.taps == 1 },
        )
        assertEquals("左键单击只发一次", 1, probe.taps)
    }

    @Test
    fun `触摸点击照常产生一次单击`() {
        val (probe, view) = screen()
        view.tapScreen()
        // 单击要等满双击窗口（150ms）才落地
        assertTrue(
            "同一份组合里真按一次屏幕要能数到一次单击，否则「没有效果」的用例没有判别力",
            view.layoutUntil(SCREEN_W, SCREEN_H) { probe.taps == 1 },
        )
        assertEquals("单击只发一次", 1, probe.taps)
        assertEquals("单击不构成双击", 0, probe.doubles)
    }

    private companion object {
        /** 屏幕规格（px）：够放下一整块正文，坐标取正中 */
        const val SCREEN_W = 320
        const val SCREEN_H = 480
        const val CENTER_X = SCREEN_W / 2f
        const val CENTER_Y = SCREEN_H / 2f
    }
}
