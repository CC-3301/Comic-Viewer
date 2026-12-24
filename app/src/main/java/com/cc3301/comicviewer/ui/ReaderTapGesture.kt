package com.cc3301.comicviewer.ui

/**
 * 阅读页单击 / 双击的产品口径：双击等待窗口 = [DOUBLE_TAP_WINDOW_MILLIS]（150ms，平台默认 300ms），
 * 鼠标的「太早」下限 = [MOUSE_DOUBLE_TAP_MIN_INTERVAL_MILLIS]（0）。
 * 判定在 core/input/ReaderTapGestureState.kt，指针事件循环在 ui/session/ReaderSession.kt。
 */
internal object ReaderTapGesture {

    /**
     * 双击等待窗口（毫秒）：第一下抬起后最多等这么久，同时是单击感知延迟里那段静等。
     * 触摸与鼠标同一窗口；取 150ms（平台默认 300ms）。
     */
    const val DOUBLE_TAP_WINDOW_MILLIS: Long = 150

    /** 鼠标双击的「太早」下限：平台 40ms 下限只防触摸抖动，鼠标不需要 */
    const val MOUSE_DOUBLE_TAP_MIN_INTERVAL_MILLIS: Long = 0
}
