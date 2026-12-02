package com.cc3301.comicviewer.ui.nav

import com.cc3301.comicviewer.core.nav.BrowseLocation
import com.cc3301.comicviewer.core.source.BrowseEntry

/** 根层在路径菜单里的文案 */
private const val ROOT_LABEL = "/"

/**
 * 路径菜单的一项：[label] 显示的文案、[location] 点它要落到的那一层、
 * [anchor] 目标不在当前浏览链上时要钉在链底的层（起点层）；`null` = 目标自己就是链底，
 * [isCurrentLayer] 目标就是**当前层**（点它 = 刷新这一层，不导航）。
 */
internal data class BrowseJumpTarget(
    val label: String,
    val location: BrowseLocation,
    val anchor: BrowseLocation?,
    val isCurrentLayer: Boolean,
)

/**
 * 浏览层路径菜单的判定（spec 故事 55）：**纯函数**——输入就是浏览链、根层条目与起点层，
 * 不读全局状态、不取数、不碰导航。
 *
 * [chain] = 浏览链（回退栈里实际的浏览层，栈底 → 当前层），[rootListing] = 来源的根层条目
 *（`Source.rootListing`：Komga 恒为四入口），[startLayerId] = 来源的起点层容器 id
 *（`Source.startLayer`；`null` = 起点层就是根层），[connectionName] = 连接显示名
 *（起点层那一屏的标题沿用它，写法见下）。
 *
 * 菜单 = `/`（根层那一屏）＋根层里的**目录**（`isBook = false`）**全部**列出
 *（顺序由调用方保证：菜单固定用名称升序那一档；菜单窗口的行数上限在呈现侧，不在这里截断）。
 *
 * 两种情形**不弹菜单**（返回空）：
 * - 链首的容器不是来源的起点层（链不可信）：宁可不给入口，也不跳到一层不是起点层的地方
 * - 链长 < 2（停在起点层）：那时菜单里列的都是身后那张列表已经列着的一级目录
 *
 * 每个目录项的 [BrowseJumpTarget.anchor] 都是链首：目标若不在当前链上（兄弟目录、Komga 的四入口），
 * 导航据此把链钉成「起点层 → 目标」，返回因此落起点层而不是跳走前那一层。
 * 与起点层 id 相等的那一项**目标就是起点层**（两者同一屏内容，指回它才不会压出内容相同的一层）：
 * 菜单文案取根层条目名（[BrowseJumpTarget.label]），那一屏的标题（[BrowseLocation.containerName]）沿用连接名。
 * 目标**就是当前层**时标 [BrowseJumpTarget.isCurrentLayer]：界面据此只刷新这一层而不导航。
 */
internal fun browseJumpTargets(
    chain: List<BrowseLocation>,
    rootListing: List<BrowseEntry>,
    startLayerId: String?,
    connectionName: String?,
): List<BrowseJumpTarget> {
    val start = chain.firstOrNull() ?: return emptyList()
    if (start.containerId != startLayerId) return emptyList()
    if (chain.size < 2) return emptyList()
    val startLocation = BrowseLocation(
        connId = start.connId,
        containerId = startLayerId,
        containerName = connectionName?.takeIf { startLayerId != null },
    )
    val rootLocation = BrowseLocation(start.connId, null)
    // 当前层 = 链尾（本屏只在它是栈顶时组合）
    val current = chain.last()
    // 「/」= 根层那一屏：起点层就是根层时已在链底（截断即可），否则钉在起点层之上
    val targets = mutableListOf(
        BrowseJumpTarget(
            label = ROOT_LABEL,
            location = rootLocation,
            anchor = if (rootLocation == startLocation) null else startLocation,
            isCurrentLayer = rootLocation == current,
        ),
    )
    rootListing.asSequence()
        .filter { !it.isBook }
        .forEach { entry ->
            val location = if (entry.id == startLayerId) {
                startLocation
            } else {
                BrowseLocation(start.connId, entry.id, entry.name)
            }
            targets += BrowseJumpTarget(
                label = entry.name,
                location = location,
                anchor = if (location == startLocation) null else startLocation,
                // 目标就是现在这一层（在 A 层又选 A）：跳过去只会压出内容相同的一层，界面据此改成刷新
                isCurrentLayer = location == current,
            )
        }
    return targets
}
