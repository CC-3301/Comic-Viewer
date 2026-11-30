package com.cc3301.comicviewer.core.input

/**
 * 四条边上的系统手势禁区（窗口坐标，px，从各边向窗口内量）。
 *
 * 每边取 `WindowInsets.systemGestures` 与 `WindowInsets.systemBars` 在该边上的较大值：
 * 手势区管从边上起手的手势（上滑回桌面、侧滑返回、下拉通知栏），系统栏管栏自身占住的那一段，
 * 两者谁大听谁的——三键导航下手势区为 0，底边靠系统栏兜住。
 */
data class SystemGestureBands(
    val top: Float,
    val bottom: Float,
    val left: Float,
    val right: Float,
) {

    /** 同一个窗口的两份 inset 合成一份禁区：每边取较大值 */
    fun union(other: SystemGestureBands): SystemGestureBands = SystemGestureBands(
        top = maxOf(top, other.top),
        bottom = maxOf(bottom, other.bottom),
        left = maxOf(left, other.left),
        right = maxOf(right, other.right),
    )
}

/**
 * 按下点（窗口坐标）是否落在任一条边的系统手势禁区内（含带的内边界）。
 *
 * 判定只看按下点：落在带内即整段作废，按下之后拖到哪里都不改变结论。
 * 从中间起手的拖动因此不受影响。
 */
fun inSystemGestureBands(
    x: Float,
    y: Float,
    windowWidthPx: Float,
    windowHeightPx: Float,
    bands: SystemGestureBands,
): Boolean =
    y <= bands.top ||
        windowHeightPx - y <= bands.bottom ||
        x <= bands.left ||
        windowWidthPx - x <= bands.right
