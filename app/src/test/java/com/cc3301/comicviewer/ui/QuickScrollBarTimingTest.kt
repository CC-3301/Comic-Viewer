package com.cc3301.comicviewer.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 快速定位滑条的**动画行为**：滚动中与按住滑条期间**一直可见且不计时**（不重排计时）；
 * 静止 **1.2s** 后**只淡出一次**；出现淡入 **120ms**、淡出 **200ms**。
 *
 * 这些行为由 [QuickScrollBarVisibility] 一台状态机持有（状态只此一处：alpha 目标 + 动作计数），
 * 本用例按界面侧的驱动方式**同源、同序**地对它下输入——所以断言的是**行为**（按住/滚动期间可见、
 * 静止走完才淡出、可见期内再次活动不产生跃迁），不是把常量抄一遍。
 *
 * 时长常量单独一条断言（时长本身无法从行为反推：仓库没有 compose-ui-test 假时钟，`Animatable` 的
 * 单测里起不了帧，同 [QuickScrollBarSizeTest] 的限制），时长常量为此声明成 `internal` 而非文件私有——
 * 与仓内既有的 `QUICK_SCROLL_BAR_MIN_LENGTH` / `EntryProgressBar` 同款先例。
 * 其余各条分三组：目标的不动点（已可见再来活动不重放淡入、已熄灭再结算不反复淡出）；
 * 步进判据（**alpha 为 0 时来活动必须是 [QuickScrollBarVisibility.Step.Show]**——只判可见不驱动
 * `Animatable` 的写法下 alpha 恒 0、渲染出隐形吞点击带；**淡出中（alpha 0.4）来活动必须回到 1f**
 * ——不停在中间值）；以及一条按驱动**同源同序**跑的序列用例（alpha=0 → 活动 → 静止 → 再活动：只熄灭一次）。
 * 另有一条 [quickScrollBarStripAttached]：「右缘 32dp 的抓取带只在滑条可见期间存在（可见期间由
 * 它接管右缘手势）／完全隐藏就不挂（没有 `pointerInput` 就不吞任何事件）」。
 *
 * 不覆盖的部分（写明，避免读成全覆盖）：淡入/淡出的**插值过程**只能设备验收（本用例钉的是每一拍的目标与
 * 判定，帧间插值不在可测范围）；「不重放淡入」在代码上由两处把守——[QuickScrollBarVisibility.onActivity]
 * 的不动点，与 `Animatable.animateTo` 拿到相同目标时直接返回。
 */
class QuickScrollBarTimingTest {

    /** 每条用例一台新机器：状态互不串（目标 0f 起步、计数 0） */
    private fun machine(): QuickScrollBarVisibility = QuickScrollBarVisibility()

    /** 出现动画 120ms；静止 1.2s 后淡出，淡出 200ms */
    @Test
    fun `出现 120ms 静止 1_2 秒后淡出 200ms`() {
        assertEquals(120, QUICK_SCROLL_BAR_FADE_IN_MS)
        assertEquals(1200L, QUICK_SCROLL_BAR_HIDE_DELAY_MS)
        assertEquals(200, QUICK_SCROLL_BAR_FADE_OUT_MS)
    }

    /**
     * 按住滑条与滚动中都要**保持可见且不计时**：滚动中也跑计时的话，1.2s 会熄一次 = 明灭；
     * 按住期间若武装计时，松手前后会莫名熄灭。
     */
    @Test
    fun `按住与滚动期间都保持可见且不计时`() {
        listOf(
            "按住滑条" to (false to true),
            "滚动中" to (true to false),
        ).forEach { (name, state) ->
            val (scrolling, held) = state
            val m = machine()
            assertTrue("$name：应可见", m.visible(scrolling = scrolling, held = held))
            assertFalse("$name：不应武装倒计时（否则 1.2s 熄一次 = 明灭）", m.timerArmed(scrolling = scrolling, held = held))
        }
    }

    /**
     * 短窗口内多次可见性翻转（滚动中反复活动 → 静止 → 再落一次结算）**只应发生一次动画序列**：
     * 把输入序列折过机器，目标只变两次（0f → 1f 一次淡入、1f → 0f 一次淡出），
     * 不会出现「淡出一半又淡入」这类中间态（目标再没被抬起来）。
     * 判别力：目标把每个活动都当成新的一趟（或结算能被重复消费）时，变化次数会 > 2。
     *
     * 同时钉淡出中途：alpha 0.4 时来活动必须回到 **1f**，不停在 0.4
     * （把这一步判成 WaitThenHide / 目标返回当前值时变红 ⇒「淡出一半卡住」）。
     */
    @Test
    fun `短窗口内只一次淡入一次淡出 淡出中来活动回到 1f`() {
        val m = machine()
        var previous = m.alphaTarget
        val changes = mutableListOf<Float>()

        fun record() {
            val now = m.alphaTarget
            if (now != previous) changes += now
            previous = now
        }

        m.onActivity()
        record()
        m.onActivity()
        record()
        m.onActivity()
        record()
        m.onIdleSettled()
        record()
        m.onIdleSettled()
        record()
        assertEquals(listOf(1f, 0f), changes)

        val mid = machine()
        mid.onActivity()
        val step = mid.step(scrolling = false, held = false, alpha = 0.4f)
        assertEquals(QuickScrollBarVisibility.Step.Show, step)
        assertEquals(1f, mid.fadeTarget(step = step, current = 0.4f))
    }

    /**
     * alpha 为 0 时的两种「该现身」都要淡入到 1f：
     * - **活动**（带内滚轮 / 鼠标左键拖动这类不置 `isScrollInProgress` 的活动）必须判为
     *   [QuickScrollBarVisibility.Step.Show] ⇒ 界面侧把目标交给 `Animatable` 淡入；只判可见、不驱动
     *   `Animatable` 的写法下 alpha 恒 0（`showing` 为真却渲染出隐形吞点击带）；
     * - **按住期间从隐藏现身**：按下不算「活动」（不计数、不抬目标），但按住本身让滑条该可见——
     *   回答 Show 的**同一拍**要把目标抬到 1f，否则松手那一刻目标仍是 0f ⇒ 没有静止窗、滑条立即淡出
     *   （也留不下「变橙」的按住态）。
     */
    @Test
    fun `alpha 为 0 时的活动与按住都淡入到 1f`() {
        val m = machine()
        m.onActivity()
        assertEquals(
            QuickScrollBarVisibility.Step.Show,
            m.step(scrolling = false, held = false, alpha = 0f),
        )
        assertEquals(
            1f,
            m.fadeTarget(step = QuickScrollBarVisibility.Step.Show, current = 0f),
        )

        val held = machine()
        assertEquals(0f, held.alphaTarget)
        assertEquals(
            QuickScrollBarVisibility.Step.Show,
            held.step(scrolling = false, held = true, alpha = 0f),
        )
        assertEquals(1f, held.alphaTarget)
        // 松手（held=false）：目标还在 ⇒ 走满静止窗才淡出，而不是立即熄
        assertTrue("松手后仍有静止窗", held.visible(scrolling = false, held = false))
    }

    /**
     * **活动重启静止计时**：活动计数是倒计时的重启键（每次活动 +1）；静止结算只动目标、**不**动计数。
     * 界面侧把这两个读数读进效果协程的 key——计数变则重启本趟计时，结算则不重启。
     */
    @Test
    fun `活动会重启静止计时 结算不重启`() {
        val m = machine()
        m.onActivity()
        val count = m.activityCount
        assertEquals("结算不改计数", count, run { m.onIdleSettled(); m.activityCount })
        m.onActivity()
        assertEquals("活动使计数 +1（⇒ 倒计时重启）", count + 1, m.activityCount)
    }

    /**
     * **可见期间抓取带才存在 / 完全隐藏就不挂**——第 1 条是「可见期间生效」（带子宽 32dp 的那条
     * 断言在 [QuickScrollBarSizeTest]），第 2 条是「隐藏期间不吞任何事件」。
     *
     * 界面侧就调这一个纯函数决定挂不挂那个 32dp 带盒子：没有盒子就没有 `pointerInput`，也就不吞事件，
     * 因此「隐藏期间右缘照常可点条目、可拖动列表」是结构性的。同时钉住**有几何是前提**：首帧没量到尺寸时
     * 不挂（免得留下一条既没滑条又吞点击的带子）。
     *
     * 判别力：退回只看「该可见」不看 alpha（只看该可见、不看 alpha 的写法）时第 3 条变红；把 alpha > 0 当成挂载条件写成恒真时第 4
     * 条（无几何）变红。
     */
    @Test
    fun `滑条可见期间才有抓取带 隐藏期间没有`() {
        assertTrue(quickScrollBarStripAttached(hasGeometry = true, alpha = 1f))
        assertTrue(quickScrollBarStripAttached(hasGeometry = true, alpha = 0.4f))
        assertFalse("完全隐藏（alpha 到 0）时不该组合抓取带", quickScrollBarStripAttached(hasGeometry = true, alpha = 0f))
        assertFalse("没有几何时不挂", quickScrollBarStripAttached(hasGeometry = false, alpha = 1f))
    }
}
