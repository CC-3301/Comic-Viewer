package com.cc3301.comicviewer.core.input

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 阅读器点击准入：五条拦截的先后与合取（规格见 `docs/spec/reader.md` §回前台点击屏蔽、
 * §底边系统手势带、§指针自动隐藏）。
 *
 * 判据按固定顺序——唤醒段 → 回前台 300ms → 底边系统手势带 → 双指同落 → 位移越斜率；
 * 先命中的一条就是结论，五条全过才是 [ClickVerdict.Admitted]。按下那一刻判前四条（位移必然为零），
 * 后两条的位移一半在本段逐帧再判。
 */
class ClickAdmissionTest {

    /** 一份准入判据：默认五条全过，用例按需打开某一条 */
    private fun admission(
        inWakeSegment: Boolean = false,
        foregroundAllowsClick: Boolean = true,
        bottomStripPx: Float = 0f,
    ) = ClickAdmission(
        inWakeSegment = { inWakeSegment },
        foregroundAllowsClick = { foregroundAllowsClick },
        bottomStripPx = bottomStripPx,
    )

    /** 按下那一刻的结论 */
    private fun ClickAdmission.down(
        y: Float = 0f,
        heightPx: Float = 1000f,
        multiDown: Boolean = false,
    ) = atDown(y = y, heightPx = heightPx, multiDown = multiDown)

    /** 本段逐帧的结论：按下点在原点，默认没有移动、没有新落下的指 */
    private fun ClickAdmission.held(
        x: Float = 0f,
        y: Float = 0f,
        foreignNewDown: Boolean = false,
        slopPx: Float = 5f,
    ) = whileHeld(x = x, y = y, downX = 0f, downY = 0f, slopPx = slopPx, foreignNewDown = foreignNewDown)

    @Test
    fun `五条全过才算点击`() {
        val admission = admission()
        assertEquals("按下那一刻五条全过", ClickVerdict.Admitted, admission.down())
        assertEquals("本段没有移动、没有第二指", ClickVerdict.Admitted, admission.held())
    }

    @Test
    fun `唤醒段优先于其余四条`() {
        val verdict = admission(inWakeSegment = true, foregroundAllowsClick = false, bottomStripPx = 100f)
            .down(y = 950f, multiDown = true)
        assertEquals("隐藏时那一次按下只唤醒指针，其余四条不再看", ClickVerdict.WakeSegment, verdict)
    }

    @Test
    fun `回前台屏蔽优先于手势带与双指`() {
        val verdict = admission(foregroundAllowsClick = false, bottomStripPx = 100f)
            .down(y = 950f, multiDown = true)
        assertEquals("回前台 300ms 内的点击一律丢弃", ClickVerdict.ForegroundGate, verdict)
    }

    @Test
    fun `底边系统手势带优先于双指同落`() {
        val verdict = admission(bottomStripPx = 100f).down(y = 950f, multiDown = true)
        assertEquals("带内的按下不算点击", ClickVerdict.BottomGestureStrip, verdict)
    }

    @Test
    fun `双指同落优先于位移越斜率`() {
        val verdict = admission().held(x = 40f, y = 40f, foreignNewDown = true)
        assertEquals("先判双指：位移再大也只报这一条", ClickVerdict.MultiPointerDown, verdict)
    }

    @Test
    fun `五条各自单独都能拦下`() {
        assertEquals("唤醒段", ClickVerdict.WakeSegment, admission(inWakeSegment = true).down())
        assertEquals("回前台屏蔽", ClickVerdict.ForegroundGate, admission(foregroundAllowsClick = false).down())
        assertEquals("底边系统手势带", ClickVerdict.BottomGestureStrip, admission(bottomStripPx = 100f).down(y = 950f))
        assertEquals("双指同落", ClickVerdict.MultiPointerDown, admission().down(multiDown = true))
        assertEquals("位移越斜率", ClickVerdict.MovedBeyondSlop, admission().held(x = 40f, y = 0f))
    }

    @Test
    fun `底边系统手势带只看按下点`() {
        val admission = admission(bottomStripPx = 100f)
        assertEquals("带的上边界算在带内", ClickVerdict.BottomGestureStrip, admission.down(y = 900f))
        assertEquals("高出一行就不算带内", ClickVerdict.Admitted, admission.down(y = 899f))
        assertEquals("按下点在带内，本段移到带外也不算点击", ClickVerdict.BottomGestureStrip, admission.down(y = 950f))
    }

    @Test
    fun `位移按直线距离判不按横纵分量`() {
        val admission = admission()
        assertEquals("横向不足容差", ClickVerdict.Admitted, admission.held(x = 4f, y = 0f))
        assertEquals("纵横各自不足、斜边越过容差", ClickVerdict.MovedBeyondSlop, admission.held(x = 4f, y = 4f))
    }

    @Test
    fun `位移恰好等于容差不算越`() {
        assertEquals(
            "走到容差上还是点按，越过才算被别的手势接管",
            ClickVerdict.Admitted,
            admission().held(x = 3f, y = 4f),
        )
    }
}
