package com.cc3301.comicviewer.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.PointerType
import com.cc3301.comicviewer.core.input.PointerLedger
import com.cc3301.comicviewer.core.reader.ZoomController
import com.cc3301.comicviewer.core.reader.ZoomFrame
import com.cc3301.comicviewer.ui.session.ReaderSession
import com.cc3301.comicviewer.ui.session.ReaderSessionPort

/**
 * 阅读页手势的 Compose 事件翻译层：判定与让位顺序在 core/input、core/reader 与 [ReaderSession]，
 * 这里只把指针事件翻成喂帧与调用。
 */

/** 单击 / 双击（spec 故事 26/36）：准入判据与点按效果由 [ReaderSession] 给，这里只把事件接上 */
internal suspend fun PointerInputScope.readerTapInput(
    session: ReaderSession,
    port: ReaderSessionPort,
    bottomStripPx: Float,
) {
    detectReaderTapGestures(
        admission = session.clickAdmission(bottomStripPx),
        onEffect = { effect -> session.onTapEffect(effect, port) },
    )
}

/**
 * 放大态的平移 + 双指缩放（spec 故事 33/34）。
 * 读 [PointerEventPass.Initial]：抢在列表内建滚动（Main 阶段、最内层）之前消费，拖动因此不会被列表吞掉。
 * [pageIndexAt] 与 [gestureFrame] 由界面按当前视口与页框给出。
 */
internal suspend fun PointerInputScope.readerZoomPanInput(
    session: ReaderSession,
    zoom: ZoomController,
    pageIndexAt: (Offset) -> Int,
    gestureFrame: (page: Int, segmentStart: Boolean, count: Int, pos: Offset, spanPx: Float, slopPx: Float) -> ZoomFrame,
) {
    awaitEachGesture {
        val down = awaitFreshPointerDown(pass = PointerEventPass.Initial)
        // 作用页与双击同一口径：指针位置所在的那一页，手势期间锁定
        val page = pageIndexAt(down.position)
        val slopPx = session.panSlop(viewConfiguration.touchSlop, isMouse = down.type == PointerType.Mouse)
        val consumed = zoom.onGestureFrame(
            gestureFrame(page, true, 1, down.position, 0f, slopPx),
        )
        if (consumed) down.consume()
        val ledger = PointerLedger()
        ledger.start(currentEvent.toPointerFrame())
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val ownIds = ledger.advance(event.toPointerFrame())
            val own = event.changes.filter { it.id.value in ownIds }
            if (own.isEmpty()) {
                zoom.onGestureFrame(
                    gestureFrame(page, false, 0, Offset.Zero, 0f, slopPx),
                )
                return@awaitEachGesture
            }
            val centroid = centroidOf(own)
            val stepConsumed = zoom.onGestureFrame(
                gestureFrame(page, false, own.size, centroid, centroidSizeOf(own, centroid), slopPx),
            )
            if (stepConsumed) own.forEach { it.consume() }
        }
    }
}

/** 本段指针的质心（容器本地 px）：只算本段自己的指针，不是事件里所有按下的指针 */
private fun centroidOf(changes: List<PointerInputChange>): Offset {
    var sum = Offset.Zero
    changes.forEach { sum += it.position }
    return sum / changes.size.toFloat()
}

/** 本段指针的双指缩放幅度 = 质心到各指针的平均距离 */
private fun centroidSizeOf(changes: List<PointerInputChange>, centroid: Offset): Float {
    if (changes.size < 2) return 0f
    var sum = 0f
    changes.forEach { sum += (it.position - centroid).getDistance() }
    return sum / changes.size
}