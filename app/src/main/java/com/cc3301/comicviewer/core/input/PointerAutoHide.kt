package com.cc3301.comicviewer.core.input

/** 鼠标停止移动多久后隐藏指针（毫秒） */
const val POINTER_HIDE_DELAY_MILLIS = 3_000L

/** 指针移动死区（dp） */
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

/** 指针上一次被承认的位置（px）：判据算的是离这里的直线距离 */
private data class AcceptedPointerPosition(val x: Float, val y: Float)

/**
 * 阅读器鼠标指针自动隐藏的判据（纯逻辑，由 `PointerAutoHideTest` 锁定）。
 *
 * 判据进 `core/input/`、`ui/` 只做事件翻译（与 `core/input/` 其余手势同一分工）。本模块的口径
 * （spec §指针自动隐藏）：
 *
 * - **隐藏**：鼠标停止被承认的移动满 [POINTER_HIDE_DELAY_MILLIS]，计时从最后一次被承认的移动起算
 *   （[advance] 收敛到当前时刻）。
 * - **移动死区**：指针离上一次被承认的位置不足移动死区的位移不算移动——既不恢复指针、也不重置计时，手搭在
 *   鼠标上的抖动因此不打扰隐藏。判据取直线距离，来回摆动互相抵消、不累加。位移达到死区才算移动：按可见处理、
 *   重新计时，该位置成为新的「上一次被承认的位置」。
 * - **起点**：还没观测到指针位置时（进阅读器后指针尚未进入正文就停满 3 秒），第一笔观测只作起点、不算移动，
 *   既不恢复指针也不重置计时；此后的位移按死区判据算。
 * - **点击唤醒**：隐藏时的左键或右键按下调用 [onWakeClick]——恢复指针、重新开始计时，返回 true 表示这一整段被消费
 *   （界面据此不执行任何页面行为），**唤醒段**同时成立；同段的其余通道问 [inWakeSegment]，抬起时 [endWakeSegment] 结束这一段。
 *   可见时返回 false，点击照常。可见时的点击不重置计时。
 * - **立即恢复**：面板出现 [setPanelPresent]、双击放大 [onDoubleTapZoom]。恢复后重新开始计时；面板全部退场后同样重新计时。
 * - **面板在场时不隐藏**：阅读菜单与跨书条都要用鼠标点，指针在这期间藏起来就点不着了；
 *   这期间落在它们上的触摸也不隐藏。
 * - **立即隐藏**：没有面板在场时的触摸（[onTouch]），即触摸正文；开关「进入阅读器后隐藏指针」打开时，
 *   进入阅读页那一次也走这一条（[onEnterReader]），覆盖层在场则不动。
 * - **滚轮**：判据没有这一项输入，界面对滚轮不喂任何东西——它既不恢复也不重置计时。
 *
 * @param nowMillis 时钟（注入以便单测）
 */
internal class PointerAutoHide(
    private val nowMillis: () -> Long = System::currentTimeMillis,
) {
    /** 指针当前是否隐藏（两态：可见 = 系统默认指针，隐藏 = 透明指针） */
    var hidden = false
        private set

    /** 在场的面板：非空时指针不隐藏（菜单与跨书条同一口径） */
    private val panelsPresent = mutableSetOf<PointerPanel>()

    /** 最近一次被承认的移动的时刻：可见时隐藏计时从这里起算 */
    private var lastMoveMillis = nowMillis()

    /** 上一次被承认的指针位置；还没观测到指针位置时为空（起点口径见类注释） */
    private var lastAccepted: AcceptedPointerPosition? = null

    /** 唤醒段是否成立：隐藏时的左键或右键按下那一段，从 [onWakeClick] 返回 true 起、到 [endWakeSegment] 止 */
    private var wakeSegmentActive = false

    /**
     * 喂一次鼠标指针位置（px）：按移动死区判这一次算不算移动，够格才恢复可见并重新计时。
     * @param deadZonePx 移动死区（px）：界面侧把 [POINTER_MOVE_DEAD_ZONE_DP] 按当前密度换算后每次传入
     */
    fun onMove(x: Float, y: Float, deadZonePx: Float) {
        val last = lastAccepted
        if (last == null) {
            lastAccepted = AcceptedPointerPosition(x, y)
            return
        }
        val dx = x - last.x
        val dy = y - last.y
        if (dx * dx + dy * dy < deadZonePx * deadZonePx) return
        lastAccepted = AcceptedPointerPosition(x, y)
        show()
    }

    /** 触摸 / 手写笔按下：没有面板在场时立即隐藏（菜单开着时触摸落在菜单上，点菜单不隐藏指针） */
    fun onTouch() = hideUnlessPanelPresent()

    /**
     * 「进入阅读器后隐藏指针」（spec §指针自动隐藏「进入即隐藏」）：进入阅读页时喂一次。
     * 覆盖层在场则不动（覆盖层在场不隐藏的规则同样适用于进入时刻），否则立即隐藏。
     */
    fun onEnterReader() = hideUnlessPanelPresent()

    /**
     * 隐藏时的左键或右键按下：恢复指针并重新开始计时，唤醒段从这一刻成立。
     * 返回 true = 这一段被消费（按下、按住移动与抬起都不执行页面行为）；可见时返回 false。
     */
    fun onWakeClick(): Boolean {
        if (!hidden) return false
        show()
        wakeSegmentActive = true
        return true
    }

    /** 这一次按下是否落在唤醒段里：同段的其余通道（点按、放大平移、鼠标拖动）各问一次，是则整段让位 */
    fun inWakeSegment(): Boolean = wakeSegmentActive

    /** 唤醒段结束（按下已抬起）：之后的输入不再属于这一段 */
    fun endWakeSegment() {
        wakeSegmentActive = false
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

    private fun hideUnlessPanelPresent() {
        if (panelsPresent.isEmpty()) hide()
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

/**
 * 阅读页在「进入即隐藏」口径下的情形（spec §指针自动隐藏「进入即隐藏」）。
 *
 * 只有 [LOADING] 算「进入阅读页的加载阶段」；空书与打开失败都不算进入阅读页，指针保持可见。
 */
internal enum class ReaderEntryPhase {
    /** 加载层：书还没落地，也没有打开失败 */
    LOADING,

    /** 空书（0 页）：不算进入阅读页，指针保持可见 */
    EMPTY_BOOK,

    /** 打开失败界面：不算进入阅读页，错误提示与重试要能看见光标 */
    FAILED,

    /** 已有正文：隐藏由正文的根容器接续 */
    READING,
}

/** 本页处在哪一种情形：打开失败优先，其次「书还没落地」是加载中，落地后按页数分空书与正文 */
internal fun readerEntryPhase(opened: Boolean, failed: Boolean, pageCount: Int): ReaderEntryPhase = when {
    failed -> ReaderEntryPhase.FAILED
    !opened -> ReaderEntryPhase.LOADING
    pageCount == 0 -> ReaderEntryPhase.EMPTY_BOOK
    else -> ReaderEntryPhase.READING
}

/**
 * 加载层是否挂无图标：开关「进入阅读器后隐藏指针」打开、本页确实在加载中、且这次进入还没执行过隐藏。
 *
 * 加载层是除正文根容器外唯一允许挂指针图标的地方（`overrideDescendants = false`），
 * 书落地后由根容器接管。[entryHideDone] 与正文共用同一个「只执行一次」的门——
 * 窗口重建（旋转、切主题、分屏）后不再挂无图标，指针保持可见。
 */
internal fun readerLoadingLayerHidesPointer(
    hidePointerOnEntry: Boolean,
    phase: ReaderEntryPhase,
    entryHideDone: Boolean,
): Boolean = hidePointerOnEntry && phase == ReaderEntryPhase.LOADING && !entryHideDone
