package com.cc3301.comicviewer.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 页面按路由 connId 解析来源的两个纯函数：抽自浏览列表与书柜柜内原本各持一份的
 * 「连接查询 → 解析来源 → 局部 source/sourceError」样板。判定与提示口径都收在这里，
 * 两侧的界面接线（Composable）走设备清单。
 */
class ConnectionSourceTest {

    // ---------- 连接被删除即退栈（原 BrowserScreen / CabinetScreen 各写一遍的判定） ----------

    @Test
    fun `连接列表已加载完却查不到该 id 视为已删除`() {
        assertTrue(connectionVanished(listOf(1L, 2L), connId = 7))
    }

    // ---------- 解析失败提示（原来两侧各写一份同样的兜底串） ----------

    @Test
    fun `来源构造器的中文提示原样展示`() {
        assertEquals(
            "SMB 连接配置损坏，请重新添加",
            sourceFailureMessage(IllegalArgumentException("SMB 连接配置损坏，请重新添加")),
        )
    }

    @Test
    fun `来源构造失败没有消息时用统一兜底串`() {
        assertEquals("连接配置不可用", sourceFailureMessage(IllegalStateException()))
    }

    // ---------- 进连接的落位（来源的起点层） ----------

    @Test
    fun `起点层是根层时 落位就是根层 不给名字`() {
        val location = startBrowseLocation(connId = 7, connectionName = "连接名", startLayerId = null)

        assertNull("根层的容器 id 是 null", location.containerId)
        assertNull("根层的标题取连接名，路由名字不带", location.containerName)
    }

    @Test
    fun `起点层不是根层时 落在那一层 标题沿用连接名`() {
        val location = startBrowseLocation(connId = 7, connectionName = "连接名", startLayerId = "cat/series")

        assertEquals("cat/series", location.containerId)
        assertEquals("起点层那一屏的标题沿用连接名", "连接名", location.containerName)
    }
}
