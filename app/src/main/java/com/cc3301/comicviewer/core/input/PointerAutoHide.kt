package com.cc3301.comicviewer.core.input

/** 鼠标停止移动多久后隐藏指针（毫秒） */
const val POINTER_HIDE_DELAY_MILLIS = 3_000L

/**
 * 指针移动死区（dp）：离上一次被承认位置不足这个距离的指针移动不算移动。
 * 判据只吃像素，dp→px 由界面侧按 LocalDensity 换算后传入。
 */
const val POINTER_MOVE_DEAD_ZONE_DP = 50f

/** 带按钮的面板：在场期间指针不隐藏，触摸它们也不隐藏 */
internal enum class PointerPanel {
    /** 阅读菜单 */
    MENU,
    /** 跨书确认条 */
    CROSS_BOOK,
}

/**
 * 指针自动隐藏在界面侧的全部状态：显隐 + 距离隐藏还剩的毫秒数。
 * 两者由 [PointerAutoHide.state] 在同一时刻读出，界面因此只有一个状态出处。
 */
internal data class PointerAutoHideState(val hidden: Boolean, val hideDelayMillis: Long)

/**
 * 阅读器鼠标指针自动隐藏的判据（纯逻辑，由 `PointerAutoHideTest` 锁定）。
 *
 * 判据进 `core/input/`、`ui/` 只做事件翻译（与 `core/input/` 其余手势同一分工）。本模块的口径
 * （spec §指针自动隐藏）：
 *
 * - **隐藏**：鼠标停止被承认的移动满 [POINTER_HIDE_DELAY_MILLIS]，计时从最后一次被承认的移动起算
 *   （[advance] 收敛到当前时刻）。
 * - **移动死区**：指针离上一次被承认位置不足 `deadZonePx` 的移动既不恢复指针、也不重置计时——手搭在鼠标上的
 *   抖动不算移动。判据取直线距离，来回摆动互相抵消、不累加。位移达到死区才算移动：按可见处理、重新计时，
 *   该位置成为新锚点。第一次观测只定锚、不计位移。
 * - **点击唤醒**：隐藏时的左键或右键按下调用 [onWakeClick]——恢复指针、重新开始计时，返回 true 表示这一整段被消费
 *   （界面据此不执行任何页面行为）；可见时返回 false，点击照常。可见时的点击不重置计时。
 * - **立即恢复**：面板出现 [setPanelPresent]、双击放大 [onDoubleTapZoom]。恢复后重新开始计时；面板全部退场后同样重新计时。
 * - **面板在场时不隐藏**：阅读菜单与跨书条都要用鼠标点，指针在这期间藏起来就点不着了；
 *   这期间落在它们上的触摸也不隐藏。
 * - **立即隐藏**：没有面板在场时的触摸（[onTouch]），即触摸正文。
 * - **滚轮**：判据没有这一项输入，界面对滚轮不喂任何东西——它既不恢复也不重置计时。
 *
 * @param nowMillis 时钟（注入以便单测）
 */
internal class PointerAutoHide(
    /** 移动死区（px）：位移不足这个距离的指针移动既不恢复指针也不重置计时 */
    private val deadZonePx: Float,
    private val nowMillis: () -> Long = System::currentTimeMillis,
) {
    /** 指针当前是否隐藏（两态：可见 = 系统默认指针，隐藏 = 透明指针） */
    var hidden = false
        private set

    /** 在场的面板：非空时指针不隐藏（菜单与跨书条同一口径） */
    private val panelsPresent = mutableSetOf<PointerPanel>()

    /** 最近一次被承认的移动的时刻：可见时是隐藏计时的起点 */
    private var lastMoveMillis = nowMillis()

    /** 上一次被承认的指针位置（px）：判据算的就是离这里的直线距离；还没观测到位置时为空 */
    private var anchorX = 0f
    private var anchorY = 0f
    private var hasAnchor = false

    /**
     * 喂一次鼠标指针位置（px）：离上一次被承认位置达到死区才算移动——按可见处理、重新计时，并把这个位置
     * 记成新锚点；不足死区的位移（手搭在鼠标上的抖动）既不恢复指针也不重置计时。按住拖动同样走这里。
     * 隐藏期间还没观测到位置时，第一笔只定锚、不计位移。
     */
    fun onMove(x: Float, y: Float) {
        if (!hasAnchor) {
            hasAnchor = true
            anchorX = x
            anchorY = y
            return
        }
        val dx = x - anchorX
        val dy = y - anchorY
        if (dx * dx + dy * dy < deadZonePx * deadZonePx) return
        anchorX = x
        anchorY = y
        show()
    }

    /** 触摸 / 手写笔按下：没有面板在场时立即隐藏（菜单开着时触摸落在菜单上，点菜单不隐藏指针） */
    fun onTouch() {
        if (panelsPresent.isEmpty()) hide()
    }

    /**
     * 隐藏时的左键或右键按下：恢复指针并重新开始计时。
     * 返回 true = 这一段被消费（按下、按住移动与抬起都不执行页面行为）；可见时返回 false。
     */
    fun onWakeClick(): Boolean {
        if (!hidden) return false
        show()
        return true
    }

    /** 双击放大：恢复指针并重新开始计时 */
    fun onDoubleTapZoom() = show()

    /** 面板出现/退场：出现立即恢复指针；全部退场后重新开始计时 */
    fun setPanelPresent(panel: PointerPanel, present: Boolean) {
        if (present) {
            panelsPresent += panel
            show()
        } else {
            panelsPresent -= panel
            if (panelsPresent.isEmpty()) lastMoveMillis = nowMillis()
        }
    }

    /** 把状态收敛到当前时刻：鼠标停满 3 秒就隐藏 */
    fun advance() {
        if (panelsPresent.isEmpty() && !hidden && nowMillis() - lastMoveMillis >= POINTER_HIDE_DELAY_MILLIS) hide()
    }

    /**
     * 界面一次读到的指针状态：显隐与剩余延时出自同一个时钟，界面据此只等这一次剩余值，
     * 不再另读时钟算绝对时刻。
     */
    fun state(): PointerAutoHideState =
        PointerAutoHideState(hidden = hidden, hideDelayMillis = hideDelayRemaining())

    /** 距离隐藏还剩多少毫秒；已经隐藏或任一面板在场时返回 0（没有待处理的计时）。 */
    private fun hideDelayRemaining(): Long =
        if (hidden || panelsPresent.isNotEmpty()) {
            0L
        } else {
            (lastMoveMillis + POINTER_HIDE_DELAY_MILLIS - nowMillis()).coerceAtLeast(0L)
        }

    private fun hide() {
        hidden = true
    }

    /** 恢复指针并重新开始计时 */
    private fun show() {
        hidden = false
        lastMoveMillis = nowMillis()
    }
}
