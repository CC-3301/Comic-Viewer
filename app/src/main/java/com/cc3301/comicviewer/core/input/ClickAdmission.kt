package com.cc3301.comicviewer.core.input

import com.cc3301.comicviewer.core.touch.inBottomGestureStrip

/** 一次按下的准入结论：五条拦截先命中哪一条就报哪一条，全过才是 [Admitted] */
internal enum class ClickVerdict {

    /** 五条全过：这一下算一次点击 */
    Admitted,

    /** 唤醒段：隐藏时那一整段只唤醒指针，不执行页面行为 */
    WakeSegment,

    /** 回前台屏蔽：窗口重新获得焦点起 [FOREGROUND_CLICK_BLOCK_MILLIS] 内的点击一律丢弃 */
    ForegroundGate,

    /** 底边系统手势带：按下点落在带内 */
    BottomGestureStrip,

    /** 双指同落：本段一起落下的第二指，或本段期间新落下的第二指（双指缩放，不是点按） */
    MultiPointerDown,

    /** 位移越过点击容差：本段已被别的手势接管 */
    MovedBeyondSlop,
}

/**
 * 点击准入：一次按下算不算点击，由这里一处给结论（纯逻辑，由 `ClickAdmissionTest` 锁定）。
 *
 * 五条拦截按固定顺序判——唤醒段 → 回前台屏蔽 → 底边系统手势带 → 双指同落 → 位移越斜率；
 * 先命中的一条就是结论，五条全过才是 [ClickVerdict.Admitted]。前三条读调用方给的三个来源
 * （隐藏态判据、焦点闸、系统手势带高），后两条用 `tapTakenOver` 的同一份判据。
 *
 * 按下那一刻位移为零，因此 [atDown] 判前四条、[whileHeld] 判双指与位移。
 *
 * @param inWakeSegment 这一次按下是否落在唤醒段里（判据见 [PointerAutoHide.inWakeSegment]）
 * @param foregroundAllowsClick 这一次点击是否已过回前台屏蔽（判据见 [ForegroundClickGate.allowsClick]）
 * @param bottomStripPx 底边系统手势带的高（px）：界面侧把 `WindowInsets.systemGestures` 的底部 inset
 *   按当前密度折成像素后传入
 */
internal class ClickAdmission(
    private val inWakeSegment: () -> Boolean,
    private val foregroundAllowsClick: () -> Boolean,
    private val bottomStripPx: Float,
) {

    /** 按下那一刻的结论：前四条，先命中的说话 */
    fun atDown(y: Float, heightPx: Float, multiDown: Boolean): ClickVerdict {
        if (inWakeSegment()) return ClickVerdict.WakeSegment
        if (!foregroundAllowsClick()) return ClickVerdict.ForegroundGate
        if (inBottomGestureStrip(y, heightPx, bottomStripPx)) return ClickVerdict.BottomGestureStrip
        return if (multiDown) ClickVerdict.MultiPointerDown else ClickVerdict.Admitted
    }

    /**
     * 本段逐帧的结论：双指同落在前、位移越斜率在后（同一条 `tapTakenOver` 判据的两半）。
     *
     * @param x 当前指针位置（px）
     * @param y 当前指针位置（px）
     * @param downX 按下点（px）：位移从这里量
     * @param downY 按下点（px）
     * @param slopPx 点击容差（= `viewConfiguration.touchSlop`），由界面侧按次传入
     * @param foreignNewDown 本段期间是否有新落下的第二指（判据见 `PointerLedger.foreignNewDown`）
     */
    fun whileHeld(
        x: Float,
        y: Float,
        downX: Float,
        downY: Float,
        slopPx: Float,
        foreignNewDown: Boolean,
    ): ClickVerdict {
        if (!tapTakenOver(x, y, downX, downY, secondPointerDown = foreignNewDown, slopPx = slopPx)) {
            return ClickVerdict.Admitted
        }
        return if (foreignNewDown) ClickVerdict.MultiPointerDown else ClickVerdict.MovedBeyondSlop
    }
}
