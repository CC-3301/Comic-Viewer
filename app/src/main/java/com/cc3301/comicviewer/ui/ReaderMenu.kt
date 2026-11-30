package com.cc3301.comicviewer.ui

import androidx.compose.foundation.Canvas
import com.cc3301.comicviewer.core.source.PerfTiming
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cc3301.comicviewer.core.source.BookHandle
import com.cc3301.comicviewer.core.concurrent.RetryOutcome
import com.cc3301.comicviewer.core.view.PreviewThumbKey
import com.cc3301.comicviewer.core.view.PreviewThumbLoads
import com.cc3301.comicviewer.core.view.ReaderMenuLayout
import com.cc3301.comicviewer.core.view.ReaderOverlayLayout
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect

/**
 * 阅读菜单：书名标题、页面预览条、跳页滑动条、当前页/总页数、上一本/下一本按钮。
 * 面板贴屏幕底部、半透明（不铺满全屏深色遮罩，当前页保持可见），高度由
 * [ReaderMenuTierGeometry.panelHeightDp] 算（档位几何由 [ReaderMenuLayout.tierGeometry] 一次求解）：`min(max(base, 固定行(实际行数) + 预览条目标高度), 屏高 × 80%)`，
 * `base` = 40%（常规视口）/ 52%（矮视口）；**预览条目标高度只由视口档位决定、与标题行数无关**：
 * **按档取值**（**除手机竖屏外其它视口逐像素不变**）：
 * - **手机竖屏**（视口宽 < 600dp 且可用高 ≥ 480dp）：预览条保底 **201dp**（224 → 201），
 *   目标值 = 基础 40% 扣掉固定行后的余量（852dp 高 221.9dp、800dp 高 201.4dp），因此**面板仍是 40%**
 *   （不再是 43.8%）；滑条行 **28dp**、面板底部内边距 **18dp 且不消费底部 inset**
 *   ⇒ 两段各 36dp（一屏张数：405dp 宽机 2.58 张 / 363dp 宽机 2.52 张）。
 * - **其余视口**（平板竖屏/横屏、480–700dp 高横屏、矮视口）：取
 *   `max(80dp, 基础面板 − 一行标题后的余量)`，与改动前**逐像素相同**——平板竖屏 253.8dp、平板横屏 151.4dp、
 *   600dp 高横屏 84.2dp、480dp 高横屏与矮视口 80dp；一行标题时面板回到基础占比（平板竖屏/横屏 40%、
 *   矮视口 360dp 69.3%），滑条行仍 48dp、面板仍消费底部 inset。
 * 标题变 2/3 行只把面板往上长（预览条不变）。
 *
 * 四行结构：标题（1–3 行、动态加高面板）→ 预览条（`weight(1f)`，吃剩下的高度）
 * → **跳页滑动条（独占一行，自绘：2dp 细线 + 8dp 圆球）** → 底部行（上/下一本 + 页数同一行）。滑动条从「叠在预览条下缘」改为独占一行：改前它下缘 16–48dp 的阈值完全盖在缩略图上
 * （设备 `18.jpg`），改后**不遮挡任何缩略图**，整宽可点。
 * 预览条吃剩余高度、面板不再整体滚动，因此**页数与上/下一本按钮永远在面板里**（
 * 现状是面板上限 60% + 整体可滚动，横屏平板上这两行被挤到屏外）。
 *
 * 预览条：横向滑动的 [LazyRow]，内容 = 全书页，打开/跳页后滚到目标页；
 * 单格**固定宽**（格内高 × 2/3，[ReaderMenuLayout.previewCellWidthDp]）、缩略图整页可见（铺满图框、不裁），
 * 一屏几格只由屏幕宽度决定；
 * 内容比面板窄时整条水平居中（`Arrangement.spacedBy` 的对齐参数），不靠左贴边。点某格 = 跳到该页，
 * **菜单保持打开**（与滑动条跳页一致；现状是跳完即关）。
 *
 * 跳页滑动条：拖动中预览跟随目标页、抬手跳到该页；单击轨道与拖动等价，
 * 任意按下位置都落到最近的页（页数少的书同样如此）。
 *
 * 底部行是**三等分三列**：上一本 / 页数 / 下一本各占行宽的一份，**内容在各自列里居中**
 * （因此三个中心分别在行宽的 1/6、1/2、5/6），
 * 与 `docs/SPEC.md` 故事 27 的跨书确认条「三等分三列」同一套。可见行高 36dp，
 * 但上一本/下一本两列的**命中带仍是 48dp**，且**只向下挂**：命中带 = `[行顶, 行顶 + 48dp]`（向上溢出 0、
 * 向下溢出 `48 − 36 = 12dp`；做法见 [BookStepButton]）。
 *
 * 中列的页数**整列可点**：点它弹出 [JumpToPageDialog]（输入页码跳页）。跳页走同一条 `onSeek`，
 * 但**跳完菜单一并关闭**（与点预览格跳页「菜单不关」不同）；点弹窗外那层透明遮罩只关弹窗、
 * 菜单保持打开——遮罩消费了这次点按，面板外的「点空白关菜单」收不到。
 * 按钮文案不变：**透明底 + 橙色文字、无边框**，按下有水波纹；不可用态**不存在**
 * （邻位查不到时点击弹提示「无上一本」/「无下一本」，SPEC 故事 28；「降透明」那一条已撤回）。
 * 页数为**纯白**（橙色是预览图画错，实现本来就白，现已收口到
 * [ReaderMenuLayout.PANEL_PAGE_LABEL_COLOR] 并由用例锁住）。
 *
 * 无返回按钮、无模式切换、无设置入口（spec）。上一本/下一本按钮直接执行（相对：触摸区域跨书需两段式确认）。
 */
@Composable
fun ReaderMenu(
    title: String,
    currentPage: Int,
    pageCount: Int,
    handle: BookHandle,
    bookId: String,
    onSeek: (Int) -> Unit,
    onPrevBook: () -> Unit,
    onNextBook: () -> Unit,
    onDismiss: () -> Unit,
) {
    // 跳页滑动条的手势状态：滑块值与「手势结束要跳的页」都从这一个持有者读，手势回调因此只看到当次最新值
    val seekState = remember(pageCount) { SliderGestureState(initialPage = currentPage, pageCount = pageCount) }
    // 菜单打开即显示滑块目标页附近的预览（预览只看滑块目标页；跳页落地后它与当前页相等）
    val previewTarget = seekState.previewTarget
    // 显示页码与格内页码同一口径：0-based 页位 → 1-based 页码在阅读菜单内只有 previewPageLabel 一处换算
    // （阅读页另有同类换算：ReaderScreen 的加载失败提示与页 contentDescription）
    val displayPage = ReaderMenuLayout.previewPageLabel(previewTarget)

    // 菜单打开时用音量键/滚轮翻页：currentPage 变了滑块必须跟上，否则预览与滑块位置互相矛盾。
    // 以 currentPage 为 key：只在页面变化时同步；手势中不回写（key 未变时不触发，跨页拖动时由 !gestureActive 挡住），
    // 松手瞬间不主动回写——避免 onSeek 的 goTo 落地前把滑块闪回旧页。
    LaunchedEffect(currentPage) {
        seekState.syncToPage(currentPage)
        PerfTiming.log {
            "seekSync page=" + currentPage + " value=" + seekState.value + " target=" + seekState.previewTarget
        }
    }

    // 预览条该以哪一页为中心，每变一次一行：跳页链路里它先变、跳页后落地值再变，正好对上「预览图跳两次」
    LaunchedEffect(previewTarget) {
        PerfTiming.log { "readerPreviewTarget page=" + previewTarget }
    }

    // 标题的**实际行数**（短标题 1 行、超长最多 3 行、不省略号）：
    // 由 ReaderMenuTitle 的 onTextLayout 回传；行数只进「固定行合计」，因此标题变长 → 面板变高，预览条不变
    var titleLines by remember(title) { mutableStateOf(1) }

    // 跳页弹窗开合：点底部行中列的页数打开；点弹窗外、或跳页成功都关掉。
    // 弹窗本身不进「固定行合计」，因此它不参与面板高度（弹窗是浮在面板上的一层）
    var jumpDialogVisible by remember { mutableStateOf(false) }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            // 面板外任意空白处点击关闭菜单；不再铺满全屏深色遮罩（当前页保持可见）
            .pointerInput(Unit) { detectTapGestures { onDismiss() } },
        contentAlignment = Alignment.BottomCenter,
    ) {
        // 档位几何：两个档位判据（矮视口 / 手机竖屏）在同一次求解里算齐，六个「按档取值」
        // （行距、标题上留白、滑条行高、面板底内边距、面板占比/基础高、预览条保底）也都由它给出——
        // 本行是面板几何的**唯一入口**，下面各处只读字段或派生值（含「是否消费底部 inset」），
        // 不再各自判档位标志（分档漏改一处就会把其它视口带跑）。
        val density = LocalDensity.current
        val layoutDirection = LocalLayoutDirection.current
        // 面板要避开的底部 inset（dp）：沉浸态由 MIN_BOTTOM_DP 兜底 24dp，是档位几何的输入，
        // 与面板消费端同源（`readerPanelInsets(consumesBottomInset = true)` 的 Bottom 就是它）。
        val panelBottomInsetDp =
            with(density) { readerOverlayInsets().getBottom(this).toDp().value }
        val geometry = ReaderMenuLayout.tierGeometry(maxWidth.value, maxHeight.value, panelBottomInsetDp)
        // 面板整块消费这一份 inset（**四行一致**，标题也吃横向 inset，
        // 与 `docs/SPEC.md` 故事 28「贴底浮层显式消费挖孔 inset」同口径；设备上是否居中由目视判）
        // **手机竖屏档只剩左/右**，其余档仍是左/右/下（改动前口径）
        val panelInsets = readerPanelInsets(geometry.consumesBottomInset)
        // 内容区宽度（生产唯一出处）：屏宽 − 两侧内边距 − 左右 inset。预览区宽度与超宽页收口都读它，
        // 否则侧边 inset 非 0 时会按大一圈的宽度收口
        val panelInnerWidthDp = with(density) {
            val horizontalInsets = panelInsets.getLeft(this, layoutDirection) + panelInsets.getRight(this, layoutDirection)
            ReaderMenuLayout.panelInnerWidthDp(maxWidth.value, horizontalInsets.toDp().value)
        }
        val panelInnerWidth = panelInnerWidthDp.dp
        // 标题**一行**的高按 dp 传：字号是 sp、随 fontScale 放大，
        // 把 sp 数值当 dp 用会把固定行算小、把「预览条目标高度」变成一句假承诺；实际行数（1–3）另传，
        // 乘进固定行的是它们两个（乘在哪一处只有 ReaderMenuLayout 里的口径）
        val titleLineHeightDp = ReaderMenuLayout.titleLineHeightDp(panelInnerWidth.value, density.fontScale)
        // 面板高度（所有视口同一公式）：min(max(base, 固定行(实际行数) + 预览条目标高度), 屏高 × 80%)，
        // base = 40%（常规视口）/ 52%（矮视口）；预览条目标高度只由视口档位决定（标题行数不改它），
        // 行数变多只把面板往上长
        val panelMaxHeight = with(density) {
            geometry.panelHeightDp(titleLineHeightDp, titleLines).dp
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = panelMaxHeight)
                // 面板**直角**、整个预览菜单区域是一个矩形（「预览菜单左上角和右上角
                // 做了个圆弧，改成直角」）：这里不再 clip 成圆角
                // 半透明面板：底下的当前页仍看得清
                .background(Color(0xFF1E1E1E).copy(alpha = 0.85f))
                // 吞掉面板内点击，避免穿透关闭
                .pointerInput(Unit) { detectTapGestures { } }
                // 贴底浮层显式消费系统栏/挖孔 inset：四行（含标题）
                // 一致地贴在扣掉 inset 的内容区里。**手机竖屏档只取左/右**（面板底边贴屏幕下缘、
                // 底部只留 panelBottomPaddingDp 的 18dp ⇒ 两段各 36dp）；其余档仍是左/右/下（逐像素不变）
                .windowInsetsPadding(panelInsets)
                // 上侧内边距为 0：面板顶边 → 标题行顶的留白由标题自己带
                // 面板底部内边距由纯函数**按档**算：手机竖屏 = 滑条行半高 + 行距 = 18dp
                // （不扣 inset）⇒ 两段各 36dp；其余档 = 滑条行半高 24 + 行距 − 实际 inset（下限 4dp）⇒ 回到
                // 改动前的「两段相等」（46dp）。代价（只影响手机竖屏档）：底行连同其
                // 48dp 命中带的下缘落进底部 inset 区
                .padding(
                    start = PANEL_HORIZONTAL_PADDING,
                    end = PANEL_HORIZONTAL_PADDING,
                    bottom = with(density) {
                        geometry.panelBottomPaddingDp.dp
                    },
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(geometry.rowGapDp.dp),
        ) {
            // 书名标题：大字、**在面板内容区里水平居中**（内容区已扣掉横向 inset，
            // 与其它三行同一口径）；行数 1–3：短书名 1 行、超长最多 3 行、不省略号
            ReaderMenuTitle(
                title = title,
                panelInnerWidth = panelInnerWidth,
                topPaddingDp = geometry.titleTopPaddingDp,
                onLineCount = { lines -> titleLines = lines },
            )

            // 预览条：横向滑动、单格固定宽（格内高 × 2/3）、缩略图整页可见，
            // 页数显示在缩略图正下方；点某格（含页数行）= 跳该页 + **不关菜单**
            PreviewStrip(
                handle = handle,
                bookId = bookId,
                target = previewTarget,
                pageCount = pageCount,
                panelInnerWidth = panelInnerWidth,
                modifier = Modifier.fillMaxWidth().weight(1f),
                onTapPage = { page ->
                    PerfTiming.log { "readerSeek src=previewCell page=" + page }
                    onSeek(page)
                },
            )

            // 跳页滑动条独占一行、在预览条下方：不遮挡任何缩略图、整宽可点。
            // 行高按档取：手机竖屏 28dp（可拖区随之变小是取舍）、
            // 其余视口 48dp（改动前口径，逐像素不变）。自绘轨道（2dp 线 + 8dp 圆球）后这一行的高度
            // 不受任何控件最小高牵制（已删掉 Material3 的 Slider）
            SeekSlider(
                seekState = seekState,
                onSeek = onSeek,
                bandHeight = geometry.sliderBandHeightDp.dp,
                modifier = Modifier.fillMaxWidth(),
            )

            // 页码与上/下一本同一行，**三等分三列**：
            // 上一本 / 页数 / 下一本各占一份、内容在列里居中。横向 inset 由面板整块消费（四行一致）；
            // 底部 inset：手机竖屏档面板已不消费 ⇒ 本行不追加；其余档保留改动前的追加
            // （`windowInsetsPadding(panelInsets)`，逐像素不变）
            ReaderMenuFooter(
                displayPage = displayPage,
                pageCount = pageCount,
                panelInnerWidth = panelInnerWidth,
                rowHeight = ReaderMenuLayout.PANEL_FOOTER_HEIGHT_DP.dp,
                onPrevBook = onPrevBook,
                onNextBook = onNextBook,
                onPageLabelClick = { jumpDialogVisible = true },
                modifier = if (geometry.consumesBottomInset) Modifier.windowInsetsPadding(panelInsets) else Modifier,
            )
        }

        // 跳页弹窗声明在面板**之后**（画在面板之上）：它自带一层全屏透明遮罩，
        // 点遮罩 = 只关弹窗、菜单保持打开——遮罩消费了这次点按，面板外的「点空白关菜单」收不到
        if (jumpDialogVisible) {
            JumpToPageDialog(
                currentPage = displayPage,
                pageCount = pageCount,
                viewportWidthDp = maxWidth.value,
                onConfirm = { pageIndex ->
                    jumpDialogVisible = false
                    onSeek(pageIndex)
                    // 从弹窗跳页后菜单一并关闭（与点预览格跳页「菜单不关」不同）
                    onDismiss()
                },
                onDismiss = { jumpDialogVisible = false },
            )
        }
    }
}

/** 面板左右内边距（预览条宽度按「面板内宽 − 两侧内边距」算，与 [ReaderMenuLayout] 同一个值） */
private val PANEL_HORIZONTAL_PADDING = ReaderMenuLayout.PANEL_HORIZONTAL_PADDING_DP.dp

/**
 * 贴底浮层要避开的系统区域：系统栏 + 挖孔，底部再分两支处理。
 * **跨书确认条**用这一份（阅读菜单面板改用 [readerPanelInsets]，见下）；横屏挖孔在左/右时同样不被切。
 *
 * 底部那一支的必要性：阅读器路由进入沉浸后系统栏被隐藏（见 `ui/ReaderSystemBars.kt`），
 * `WindowInsets.systemBars` 随之变成 0，这份 inset 在竖屏无挖孔时就只剩 0——确认条按钮
 * 会贴到屏幕下缘、落进手势导航的上滑带。判据（**栏占位时用真实 inset、栏缺席时用「挖孔底 ∪ 24dp」**）
 * 与常量都在 [ReaderOverlayLayout.overlayBottomPx]（一处口径），这里只做「读当前 inset → 交给它算 → 并进结果」。
 */
@Composable
internal fun readerOverlayInsets(): WindowInsets {
    val density = LocalDensity.current
    val bars = WindowInsets.systemBars
    val cutout = WindowInsets.displayCutout
    val bottomPx = ReaderOverlayLayout.overlayBottomPx(
        systemBarsBottomPx = bars.getBottom(density),
        cutoutBottomPx = cutout.getBottom(density),
        density = density.density,
    )
    return bars.union(cutout).union(WindowInsets(0, 0, 0, bottomPx))
}

/**
 * 阅读菜单面板要避开的系统区域（从 [readerOverlayInsets] 里收窄；**按档**取值）：
 * **手机竖屏档只取左/右**，**其余档取左/右/下三边**（改动前口径，逐像素不变）。
 * 取哪一支由 [consumesBottomInset] 决定（= [ReaderMenuTierGeometry.consumesBottomInset]）：面板消费底部
 * inset 的档才追加下边。
 *
 * - 面板贴底、高度上限是视口 40%，因此它的**顶边恒在屏幕 60% 以下**，与屏幕顶部的状态栏/挖孔永不相交
 *   （横屏挖孔在左/右，那两侧照旧保留）。而 `windowInsetsPadding` 是无条件加内边距的，
 *   带着上边 inset 只会在面板顶部凭空多出一条状态栏高的空白——那正是「上方留白太多」的一部分
 *   （要收掉的留白：状态栏 inset + 原 16dp 内边距）。
 * - **手机竖屏档的底部不取**：面板底只留 [ReaderMenuTierGeometry.panelBottomPaddingDp]
 *   的 18dp，于是「上/下两段各 36dp」成立。代价：底行连同其 48dp 命中带的下缘
 *   落进底部 inset 区，手势导航下差异小、三键导航下可能被导航栏区域压住（残余风险）。
 * - **其余档照旧取底部**（「逐像素不变」）：底部那段留白仍把面板内容抬离手势带。
 *   跨书确认条**不走这份**（它仍用 [readerOverlayInsets]，底部照旧让开栏高/挖孔）。
 */
@Composable
internal fun readerPanelInsets(consumesBottomInset: Boolean): WindowInsets =
    if (consumesBottomInset) {
        // 消费底部 inset 的档（「逐像素不变」的改动前口径）：左/右/下三边
        readerOverlayInsets().only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
    } else {
        // 不消费底部 inset 的档（手机竖屏）：只剩左/右 —— 面板底边贴屏幕下缘，底部只留 panelBottomPaddingDp
        readerOverlayInsets().only(WindowInsetsSides.Horizontal)
    }

/**
 * 菜单标题：书名大字、**水平居中** + 自有的面板顶部留白。
 *
 * - 字号随面板内宽放大（[ReaderMenuLayout.panelTitleSp]，夹 18–24sp）：字号/行高一起给
 *   （三者共用 [ReaderMenuLayout.PANEL_TEXT_LINE_HEIGHT_RATIO]），否则大字号会被 `titleMedium` 自带的行高压扁。
 * - 水平居中：`textAlign = TextAlign.Center` + 盒宽铺满面板内宽（两者缺一不可——只居中不铺满时
 *   盒宽 = 文字宽，居中没有可观测效果）；横向 inset 由面板整块消费（四行一致，见 `readerPanelInsets`
 *   的调用点），标题不额外处理。
 * - 断行与浏览页条目名同一条路（[EntryNameText]）：零宽空格 + 贪心断行配置，
 *   **1–3 行、不省略号**（短书名 1 行、超长最多 3 行，上限见
 *   [ReaderMenuLayout.READER_MENU_TITLE_MAX_LINES]；实际行数回填给面板的固定行）。
 * - 顶部留白挂在标题自己身上（[ReaderMenuTierGeometry.titleTopPaddingDp]）：面板 Column 的上侧内边距因此为 0，
 *   「面板顶边 → 标题行顶」的距离只有这一处来源，`ReaderMenuTitleTest` 直接在 Robolectric 里量它；
 *   矮视口（横屏手机）把这份留白去掉（「标题行去掉上下留白」）。
 */
@Composable
internal fun ReaderMenuTitle(
    title: String,
    panelInnerWidth: Dp,
    modifier: Modifier = Modifier,
    topPaddingDp: Float = ReaderMenuLayout.PANEL_TITLE_TOP_PADDING_DP,
    /** 实际行数回传：`ReaderMenu` 按它算面板高度；其它调用点不传 */
    onLineCount: ((Int) -> Unit)? = null,
) {
    val titleSp = with(LocalDensity.current) { ReaderMenuLayout.panelTitleSp(panelInnerWidth.value).sp }
    EntryNameText(
        name = title,
        style = MaterialTheme.typography.titleMedium.copy(
            color = Color.White,
            fontSize = titleSp,
            lineHeight = titleSp * ReaderMenuLayout.PANEL_TEXT_LINE_HEIGHT_RATIO,
        ),
        // 标题只占实际行数（列表档口径，取值来自 entryNameMinLines —— 行数下限口径只有那一处）
        minLines = entryNameMinLines(gridMode = false),
        // 行数上限 3——浏览页条目名不传这个参数，仍是最多两行
        maxLines = ReaderMenuLayout.READER_MENU_TITLE_MAX_LINES,
        onLineCount = onLineCount,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .padding(top = topPaddingDp.dp)
            .fillMaxWidth()
            .then(modifier),
    )
}

/**
 * 底部行：**上一本 / 页数 / 下一本三列等宽**，
 * 每列的内容在**自己那一列里居中**——因此三个水平中心分别落在行宽的 1/6、1/2、5/6
 * （与 `docs/SPEC.md` 故事 27 的跨书确认条同一套三列口径）。**不要「两个等权按钮 + 页数贴行右端」那种排法**：
 * 它把「下一本」顶偏（页数贴右端、下一本偏左）。
 *
 * 按钮：**整列**是按钮（`clickable` 铺满列宽与命中高，
 * 可点区不是文字大小），文案为透明底 + 橙色文字、无边框。按下的水波纹由**涟漪层**（可见行那一条的
 * `clickable` 默认 indication，M3 的 ripple）提供。
 *
 * **可见矮 / 命中不矮，且命中带只向下挂**：[rowHeight] 是**可见**行高（36dp），
 * 两列的命中带是 [ReaderMenuLayout.PANEL_FOOTER_HIT_HEIGHT_DP]（48dp = 触摸目标下限），用 `requiredHeight` 量出 48dp，
 * 再与行同心后**下移** `(48 − 行高) / 2`（见 [BookStepButton]）：命中带 = `[行顶, 行顶 + 48dp]`，
 * **向上溢出 0、向下溢出 12dp**（`ReaderMenuFooterTest` 用真触摸逐点钉住）。
 * 为何不能在行里居中：居中时 48dp 命中带向上溢出 6dp，其中 4dp 落在行距上、**2dp 压进上方那行 48dp 的滑条行**
 * （矮视口行距 0 时 6dp 全压进去）——在那 2dp 里点滑动条会走「上一本/下一本」直接跳书
 * （菜单里的跳书按钮是直接执行、无确认），与「滑条整行可点」冲突。向下挂后两处不再重叠：
 * 向上溢出 0 ≤ 行距（含矮视口的 0），`ReaderMenuFooterTest` 对 4dp / 0dp 两种行距各验一次。
 * 向下的 12dp 落在面板底部内边距那一段上，**按档不同**：
 * - **手机竖屏档**：内边距 = 滑条行半高 + 行距 = **18dp**（面板不消费底部 inset）⇒ 12dp 全部落在
 *   内边距内、命中带不伸出面板底边；代价是面板底边贴屏幕下缘、底行连同命中带下缘整体落进底部 inset 区（残余风险）。
 * - **其余档**：内边距 = 滑条行半高 24 + 行距 4 − 实际底部 inset（下限 4dp）⇒ inset 取沉浸态下限 24dp 时
 *   P = 4dp，12dp 里有 **8dp 伸进底部 inset（系统手势带）**（命中带高度不许缩，只影响点击、不抢上滑，
 *   由设备目视判；残余风险）。
 * 可见本体（[BookStepLabel]）仍与行同心（文字中心不动），它只是透明的一层、不带手势。
 *
 * 页数为**纯白**：色值收口在 [ReaderMenuLayout.PANEL_PAGE_LABEL_COLOR]（上/下一本用橙，见 [BookStepLabel]）。
 *
 * 中列（页数）**整列可点**：点它回调 [onPageLabelClick]（生产接的是跳页弹窗）。
 * 命中带就是行高本身（36dp）、**不向下挂**——与左右两列不同：面板底部内边距**最小只有 4dp**
 * （非手机竖屏档解出的下限），再挂 12dp 会伸出面板底边、落到屏幕外。
 *
 * **邻位查不到时仍可点**（不置灰）：`ReaderScreen` 的做法是弹提示「无上一本」/「无下一本」——
 * SPEC 故事 28 明确要求「不置灰、弹提示」，「不可用态橙字降透明」那一条与之冲突，
 * 已撤回，因此本组件**没有** enabled 参数。
 *
 * [modifier] 由调用方追加：生产只在**非手机竖屏档**追加底部 inset
 * （`windowInsetsPadding(readerPanelInsets(consumesBottomInset))`；手机竖屏档的面板已不消费底部 inset，不追加），
 * 测试传测量钩子（量行高与宽度）。
 */
@Composable
internal fun ReaderMenuFooter(
    displayPage: Int,
    pageCount: Int,
    panelInnerWidth: Dp,
    onPrevBook: () -> Unit,
    onNextBook: () -> Unit,
    onPageLabelClick: () -> Unit,
    modifier: Modifier = Modifier,
    rowHeight: Dp = ReaderMenuLayout.PANEL_FOOTER_HEIGHT_DP.dp,
) {
    // 页码文字（格式只有 ReaderMenuLayout.pageLabelText 一处）与字号：
    // 字号 = 内宽 × 0.05 夹 16–24sp **再按中列宽度收口**：
    // 三等分把页数锁进 1/3 列宽，而它 maxLines = 1（常规档不省略号、极端档才省略号，见下面 overflow），
    // 字号只按比例算就会在窄屏 + 大字体下把整串截掉
    val pageText = ReaderMenuLayout.pageLabelText(displayPage, pageCount)
    val pageLabelSp = with(LocalDensity.current) {
        ReaderMenuLayout.pageLabelSp(
            displayPage = displayPage,
            pageCount = pageCount,
            panelInnerWidthDp = panelInnerWidth.value,
            fontScale = fontScale,
        ).sp
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(rowHeight),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 三列等宽：上一本 / 页数 / 下一本——每列内容在自己列里居中，
        // 因此三个中心就是 1/6、1/2、5/6
        BookStepButton(text = "上一本", onClick = onPrevBook, rowHeight = rowHeight, modifier = Modifier.weight(1f))
        // 中列（页数）**整列可点**：点它弹出跳页弹窗。可点一层 = 整列（与左右两列的整列可点同口径），
        // 可见一层 = 纯白页数文字。命中带就是行高本身（36dp）、**不向下挂**：
        // 面板底部内边距最小只有 4dp（非手机竖屏档解出的下限），再挂 12dp 会伸出面板底边、落到屏幕外
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .noRippleClick(onClick = onPageLabelClick),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = pageText,
                style = MaterialTheme.typography.bodyMedium,
                // 纯白：色值只剩 ReaderMenuLayout 这一处
                color = Color(ReaderMenuLayout.PANEL_PAGE_LABEL_COLOR),
                textAlign = TextAlign.Center,
                fontSize = pageLabelSp,
                // 字号/行高一起给：放大后行高不能沿用 bodyMedium 的 20sp，否则数字被压；
                // 行高比例与格内页码、菜单标题共用一处口径（ReaderMenuLayout.PANEL_TEXT_LINE_HEIGHT_RATIO）
                lineHeight = pageLabelSp * ReaderMenuLayout.PANEL_TEXT_LINE_HEIGHT_RATIO,
                // 手机不得因放大而换行：页码恒为一行；`softWrap = false` 是不换行的落法。
                // 字号已按列宽收口（见 [ReaderMenuLayout.pageLabelSp]），常规场合放得下；
                // 只有「连层级下限（格内页码字号）都放不下」的极端档才截断，那时给省略号（比硬切更看得出是截断）
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
        BookStepButton(text = "下一本", onClick = onNextBook, rowHeight = rowHeight, modifier = Modifier.weight(1f))
    }
}

/** 无涟漪点击：用于不需要水波纹的整片可点区（命中带 / 缩略格）。 */
private fun Modifier.noRippleClick(onClick: () -> Unit): Modifier =
    clickable(interactionSource = null, indication = null, onClick = onClick)

/**
 * 上/下一本按钮：**整列可点**，列里居中放一个**可见本体**（[BookStepLabel]）。
 *
 * 两层分开的理由：可点一层 = 整列（靠外层 `clickable` 铺满列宽），
 * 可见一层 = 橙字本体（「按钮加大」，靠 [ReaderMenuLayout.BOOK_STEP_MIN_WIDTH_DP] /
 * [ReaderMenuLayout.BOOK_STEP_MIN_HEIGHT_DP] 两个下限守住）——两层各自可验。
 *
 * 可点一条的**高度**用 `requiredHeight`：行可见高已压到 36dp，
 * `height` 会被行的约束夹回 36dp，`requiredHeight` 忽略传入约束、量出 48dp（触摸目标下限）。
 *
 * **命中层只向下挂**：命中层与行同心后再用 `offset` 下移 `(48 − 行高) / 2 = 6dp`，
 * 命中带 = `[行顶, 行顶 + 48]`（`ReaderMenuFooterTest` 的 5 个探点：行顶上方 5dp / 1dp 点不中，
 * 行顶下方 1dp / 44dp 点得中，行顶下方 52dp 点不中）——**向上溢出 0**，不抢上方 4dp 行距与滑条行下缘
 * （矮视口行距 0 时也不抢）。
 * 为何不用 `align(TopCenter)` 一步到位：它在「子项比容器高」时不生效（带会被居中），
 * 所以改成「先与行同心、再下移」这条可验证的路子。列容器同时用 `fillMaxHeight()` 钉在行高上，
 * 保证下移量是相对行（而不是相对一个被内容撑大的容器）。
 * 可见本体（[BookStepLabel]）仍与行同心（文字中心不动），它只是透明的一层、不带手势。
 *
 * **涟漪层单列一条**（高 = 行高、与行同心）：涟漪按节点边界裁剪，挂在 48dp 命中带上会因两者不同心
 * 而**上窄下宽**（文字中心上方 18dp、下方 30dp）。它声明在命中带之后，可见行内的手势由它接。
 */
@Composable
private fun BookStepButton(
    text: String,
    onClick: () -> Unit,
    rowHeight: Dp,
    modifier: Modifier = Modifier,
) {
    // 列容器的高度钉在行高上（fillMaxHeight）：命中层的下移量是相对**行**算的，
    // 容器若被内容撑大再被 Row 居中，下移基准就跟着漂
    Box(modifier = modifier.fillMaxHeight()) {
        // 命中层：48dp，与行同心后再**下移** (48 − 行高) / 2（⇒ 顶边落在行顶、只向下挂）；整列宽可点
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth()
                .requiredHeight(ReaderMenuLayout.PANEL_FOOTER_HIT_HEIGHT_DP.dp)
                .offset(
                    y = ReaderMenuLayout
                        .hitBandDropDp(rowHeight.value, ReaderMenuLayout.PANEL_FOOTER_HIT_HEIGHT_DP).dp,
                )
                .noRippleClick(onClick = onClick),
        )
        // 涟漪层 = 可见行本身（与行同心）：白层因此上下等宽，且不越出行底。
        // 声明在命中带之后：重叠区（可见行内）由它接手势，两层回同一个 onClick
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth()
                .requiredHeight(rowHeight)
                .clickable(onClick = onClick),
        )
        // 可见本体：与行同心（文字中心 = 行中心），透明无手势；`requiredHeight` 让它保住 48dp 的可见尺寸
        BookStepLabel(
            text = text,
            modifier = Modifier
                .align(Alignment.Center)
                .requiredHeight(ReaderMenuLayout.BOOK_STEP_MIN_HEIGHT_DP.dp),
        )
    }
}

/**
 * 上/下一本按钮的**可见本体**：**透明底 + 橙色文字、无边框**（按下水波纹由 [BookStepButton] 的涟漪层给）。
 *
 * **底色与描边都不要，只留文字**（设备反馈：不要「白边 + 灰底 + 黑字」那种药丸），
 * 文字色取 [ACCENT_ORANGE]。**没有不可用态**：邻位查不到时点击弹提示（SPEC 故事 28），不置灰。
 *
 * 本体尺寸仍由两个下限守住（96 × 48dp，「按钮加大」）——底色去掉后它就是一块透明的点击承接区，
 * 尺寸可量（`ReaderMenuFooterTest` 量它的放置框）。
 */
@Composable
internal fun BookStepLabel(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .widthIn(min = ReaderMenuLayout.BOOK_STEP_MIN_WIDTH_DP.dp)
            .heightIn(min = ReaderMenuLayout.BOOK_STEP_MIN_HEIGHT_DP.dp)
            .padding(horizontal = 20.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = ACCENT_ORANGE,
        )
    }
}

/**
 * 跳页滑动条。
 *
 * **整行只有一个手势主人**（本组件自己的 `pointerInput`），样式也自己画，不再用 Material3 的 `Slider`。
 *
 * 样式：轨道是 [ReaderMenuLayout.SLIDER_TRACK_HEIGHT_DP]（2dp）的细线、拇指是
 * [ReaderMenuLayout.SLIDER_THUMB_DIAMETER_DP]（8dp）的圆球；**已划过**的线段与圆球用仓库既有强调色
 * [ACCENT_ORANGE]（黄）、未划过用灰（[ReaderMenuLayout.SLIDER_TRACK_REMAINDER_COLOR]）。
 * **不画任何底色/渐变**（只有细线与圆球两层画上去）。命中行高 = [bandHeight]，
 * 由调用方**按档**传（`ReaderMenuTierGeometry.sliderBandHeightDp`：**手机竖屏 28dp** / 其余视口 48dp＝触摸目标下限），
 * 整宽可点。
 *
 * 手势（「3 页书点进度条任意位置都能跳页」这条要求的根）：**不叠 Material3 `Slider`**——
 * M3 对按下位置做「扣掉拇指半宽」的换算，与本组件自接的 `pointerInput`「行上比例」是两条口径，
 * 并存时会互相抢（200 页书按下行宽 25% 处，M3 给第 50 页 = 线性口径第 51 页；3 页书按下行中点 M3 什么都没发出）。
 * 按下 / 拖动 / 抬手因此全归本组件，
 * 比例 → 值/页只剩 [ReaderMenuLayout.seekTargetPageForFraction] 一个函数，不存在「哪条生效」的问题。
 *
 * 三条行为：
 * ① **拖动**（越过触摸阈值）→ 每一帧 `onValueChange`（连续值，拇指跟手；预览按页跟随）；
 * ② **抬手** → 拖动路径走 [SliderGestureState.onGestureFinished]（值没挪动就不发跳页）、
 *    点按路径走 [SliderGestureState.onTapFraction]（按**按下位置的比例**算页，与拖动同一映射）；
 *    **手势被系统取消**（指针从事件里消失）→ 走 [SliderGestureState.onGestureCancelled]，与抬手同一收尾；
 * ③ **事件全消费**：祖先（面板的 `detectTapGestures`、背景的「点空白关菜单」）收不到这次点按，
 *    菜单因此**保持打开**。
 */
@Composable
internal fun SeekSlider(
    seekState: SliderGestureState,
    onSeek: (Int) -> Unit,
    bandHeight: Dp,
    modifier: Modifier = Modifier,
) {
    // 页数从状态回推（滑块值域就是 0..末页页位）：比例 → 页 与 值 → 比例 都读这一处，避免两处各写一份
    val pageCount = seekState.lastPage + 1
    val fraction = ReaderMenuLayout.sliderFraction(seekState.value, pageCount)
    val thumbDiameter = ReaderMenuLayout.SLIDER_THUMB_DIAMETER_DP.dp
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(bandHeight)
            .pointerInput(seekState) {
                awaitEachGesture {
                    val down = awaitFreshPointerDown()
                    // 按下即消费：祖先的「点空白关菜单」与面板自身的点击都不起手
                    down.consume()
                    // 行宽**每次手势现读**：`pointerInput` 块在 key 不变时不会重启，
                    // 起手读一次的写法会在「协程早于首帧布局启动」时把 rowWidth 永久钉在 0
                    // （startX / 0 = ∞ ⇒ 每次点按都跳末页）。宽度没量出来就整次手势不处理。
                    val rowWidth = size.width.toFloat()
                    val startX = down.position.x
                    var dragging = false
                    while (true) {
                        val event = awaitPointerEvent()
                        // 指针从事件里消失 = 手势被系统取消（来电、切后台、被祖先抢先）：
                        // 与抬手同一收尾，否则页码会冻在拖动位置
                        val change = event.changes.firstOrNull { it.id == down.id }
                        if (change == null) {
                            if (rowWidth > 0f) {
                                seekState.onGestureCancelled()?.let { page ->
                                    PerfTiming.log { "readerSeek src=sliderCancel page=" + page }
                                    onSeek(page)
                                }
                            }
                            break
                        }
                        change.consume()
                        if (!change.pressed) {
                            if (rowWidth > 0f) {
                                val page = if (dragging) {
                                    seekState.onGestureFinished()
                                } else {
                                    seekState.onTapFraction(startX / rowWidth)
                                }
                                page?.let { target ->
                                    PerfTiming.log {
                                        "readerSeek src=" + (if (dragging) "sliderFinish" else "sliderTap") +
                                            " page=" + target + " fraction=" + (startX / rowWidth)
                                    }
                                    onSeek(target)
                                }
                            }
                            break
                        }
                        if (!dragging &&
                            (change.position - down.position).getDistance() > viewConfiguration.touchSlop
                        ) {
                            dragging = true
                        }
                        if (dragging && rowWidth > 0f) {
                            seekState.onValueChange(
                                ReaderMenuLayout.sliderValueForFraction(change.position.x / rowWidth, pageCount),
                            )
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxWidth().height(bandHeight)) {
            val radius = thumbDiameter.toPx() / 2f
            val centerY = size.height / 2f
            // 拇指圆心：**传整条轨道宽**给几何口径，半径的收口只在 [ReaderMenuLayout.sliderThumbCenterXPx] 里
            // 做一次（外面再减一次半径会让圆球行程比手势映射窄 2r）
            val centerX = ReaderMenuLayout.sliderThumbCenterXPx(
                fraction = fraction,
                trackWidthPx = size.width,
                thumbDiameterPx = thumbDiameter.toPx(),
            )
            // 轨道线画在 [radius, size.width − radius] 上：两端各留一个半径，圆球不出行两端
            val trackLeft = radius
            val trackRight = (size.width - radius).coerceAtLeast(trackLeft)
            val strokeWidth = ReaderMenuLayout.SLIDER_TRACK_HEIGHT_DP.dp.toPx()
            drawLine(
                color = Color(ReaderMenuLayout.SLIDER_TRACK_REMAINDER_COLOR),
                start = Offset(trackLeft, centerY),
                end = Offset(trackRight, centerY),
                strokeWidth = strokeWidth,
                cap = StrokeCap.Round,
            )
            drawLine(
                color = ACCENT_ORANGE,
                start = Offset(trackLeft, centerY),
                end = Offset(centerX.coerceIn(trackLeft, trackRight), centerY),
                strokeWidth = strokeWidth,
                cap = StrokeCap.Round,
            )
            drawCircle(color = ACCENT_ORANGE, radius = radius, center = Offset(centerX, centerY))
        }
    }
}

/**
 * 页面预览条：全书页横向滑动，单格**固定宽**（格内高 × 2/3，见 [ReaderMenuLayout.previewCellWidthDp]）、
 * 缩略图整页可见（铺满图框）、**底透明**（图以外的区域什么都不画；框只贴图，见 [PreviewThumb]）。
 *
 * - 内容 = `0 until pageCount` 的**全部页**：一屏显示几格由
 *   屏幕宽度自然决定，滑动可看到任意页。
 * - 打开菜单第一帧就锚在目标页
 *   （`rememberLazyListState(initialFirstVisibleItemIndex = clampPage(target, pageCount))`）：
 *   不再先排前面的页、再跳过去。
 * - **当前页始终摆在预览区正中**（先滚到该页，再按它自己的宽补一个居中偏移；首页贴**内容区**左缘、末页贴**内容区**右缘
 *   ——内容区 = 预览区左右各内缩一个框宽，见 [ReaderMenuLayout.PREVIEW_FRAME_DP]——
 *   两端的居中量由 `LazyList` 夹掉）。**拖动滑条期间也一样**：位置只有一个，不分拖动/非拖动。
 * - **格宽是常量**（[ReaderMenuLayout.previewCellWidthDp]），所以这一偏移不随缩略图到货变；
 *   重算时机只有两个（判据见 `docs/spec/reader.md` 的「预览条」）：**目标页变化**、
 *   **格高变化**（预览条高度变，如标题行数回填——那时目标项自己的尺寸也跟着变）。
 *   **到货不触发重算**：它只换格子里画什么。重算对已居中状态幂等：第一步只在目标项不可见时才滚。
 * - 用户**手指拖动**过预览条之后（`DragInteraction.Start`）不再重算，不会与手指抢交互；
 *   跳页（`target` 变）重置该标志（「居中」针对目标页变化/跳页）。
 * - 整条比面板窄时（1–2 页的书、全是竖版页时）水平居中，不靠左贴边：
 *   `Arrangement.spacedBy` 的对齐参数负责这件事。
 * - 单格高度 = **预览条高 − 页数那一行**（页数改到缩略图下方）；
 *   滑动条已经不在这条预览条上（它独占一行），因此预览条里没有任何遮挡；
 *   缩略图到货前格子里是**空的**（底透明、不画灰块）。
 * - **取解挂在条子上**（[PreviewThumbLoads]）：格子进场先同步查内存里已解好的那张，请求由**格子被组合**触发
 *   （列表会预取视口边上一格），格子滚走**不取消**（跑完存进内存，滑回来第一帧就有图）；
 *   在飞最多 2 个、视口外排队最多 2 个（预取那几格因此不会一直占额度）。
 *
 * [panelInnerWidth] 是面板可用内宽（格内页码字号按它走）。
 * [onTapPage] 是某格被点击时给的回调：参数是**该格自己的 0-based 页位**。
 */
@Composable
private fun PreviewStrip(
    handle: BookHandle,
    bookId: String,
    target: Int,
    pageCount: Int,
    panelInnerWidth: Dp,
    modifier: Modifier = Modifier,
    onTapPage: (Int) -> Unit,
) {
    // 取数/解码两个模块沿组合树取（提供点在 MainActivity），预览条不自己去取全局
    val images = LocalPageImages.current
    val pageBytes = LocalPageBytes.current
    val listState = rememberLazyListState(
        // 开菜单第一帧就锚在目标页：否则先排前面的页、再跳过去（设备反馈的「先在前面页抽搐」）
        initialFirstVisibleItemIndex = ReaderMenuLayout.clampPage(target, pageCount),
    )
    // 条子宽与左右内缩（px）：居中偏移要用（见 `previewCenterScrollOffsetPx` 的第三参）
    val stripWidthPx = with(LocalDensity.current) { panelInnerWidth.roundToPx() }
    val framePadPx = with(LocalDensity.current) { ReaderMenuLayout.PREVIEW_FRAME_DP.dp.roundToPx() }
    // 「用户已接管」：预览条被**手指拖动**过之后，不再把当前页拉回中心
    //（否则会跟手指抢交互，且「居中」针对的是目标页变化/跳页）；跳页（`target` 变）是新一次
    //「把当前页摆正」的请求，因此会重置这个标志
    var userTookOver by remember { mutableStateOf(false) }
    LaunchedEffect(target) { userTookOver = false }
    LaunchedEffect(listState) {
        listState.interactionSource.interactions.collect { interaction ->
            if (interaction is DragInteraction.Start) userTookOver = true
        }
    }
    // **目标项的实测宽**（px）：格宽是常量，它只在**格高变**时变（预览条高度变，如标题行数回填）；
    // 缩略图到货**不改它**，所以到货不触发重算（这正是格宽固定的意义）。
    // `pageCount` 与 `userTookOver` 不进 key（前者菜单打开期间恒定；后者为真时下面直接返回）
    val targetItemSize by remember(target, pageCount) {
        derivedStateOf { listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == target }?.size }
    }
    // **声明顺序有依赖**：上面那个 `LaunchedEffect(target) { userTookOver = false }` 必须先跑，
    // 本效果才读到复位后的值（「拖预览条后 target 变」才不会带着旧标志提前返回）
    LaunchedEffect(target, targetItemSize) {
        if (target !in 0 until pageCount || userTookOver) return@LaunchedEffect
        // 两步走：① **只在目标项不在视口里时**才把它滚进视口（跳很远时它还没组合）——它已经可见就不动，
        // 否则「居中后露出的前一格」会再次改签名、第一步又把它推回去，形成自激；
        // ② 量出**目标项自己**的宽与视口宽，补一个居中偏移
        //（首/末页不用特判：两头想推的方向正好是列表滚不动的那一侧，LazyList 自己把滚动量夹在界内）
        var info = listState.layoutInfo
        if (info.visibleItemsInfo.none { it.index == target }) {
            listState.scrollToItem(target)
            PerfTiming.log { "previewCenter target=" + target + " step=intoViewport" }
            info = listState.layoutInfo
        }
        // 手指正在拖预览条：跟随步已经做了，这里再补一次居中就是跟手指抢
        //（`userTookOver` 已不在 key 里：效果可能正挂在 `scrollToItem` 上，取消不到它）
        if (userTookOver) return@LaunchedEffect
        val item = info.visibleItemsInfo.firstOrNull { it.index == target } ?: return@LaunchedEffect
        val offset = ReaderMenuLayout.previewCenterScrollOffsetPx(
            itemWidthPx = item.size,
            // 视口宽取条子自己的宽（= 面板内宽；`layoutInfo.viewportSize` 在有条子内缩时口径不定）
            viewportWidthPx = stripWidthPx,
            contentPaddingPx = framePadPx,
        )
        // 已经居中就什么都不做（重算因此对已居中状态幂等：不会再滚一次）
        if (offset != 0 && item.offset != -offset) {
            listState.scrollToItem(target, scrollOffset = offset)
            PerfTiming.log { "previewCenter target=" + target + " step=center" }
        }
    }
    // 取到的缩略图（键含解码高度：换个预览条高就是另一张）：`mutableStateMapOf` 是可观察状态，值一变本格就重组
    val loadedThumbs = remember(handle, bookId) { mutableStateMapOf<PreviewThumbKey, ImageBitmap>() }
    // 本格要的图只有这一个出处：条子上已取到的，否则问内存里上一轮解好的那张
    val thumbAt: (PreviewThumbKey) -> ImageBitmap? = remember(bookId, images) {
        { key -> loadedThumbs[key] ?: images.cachedPageByHeight(bookId, key.index, key.heightPx) }
    }
    // 取解调度挂在**条子自己**的作用域上（菜单关闭才停）：格子被回收或滑动都不再掉那个在飞的请求
    val scope = rememberCoroutineScope()
    val thumbs = remember(handle, bookId, images, pageBytes, thumbAt) {
        ServiceLocator.newPreviewThumbLoads(
            scope = scope,
            cached = { key -> thumbAt(key) != null },
            load = { key, stillVisible ->
                // 有界重试（口径见 [loadPreviewPageWithRetry]）；退避只为**还在屏上**的那一格服务：
                // 格子滚走了就不再重试，只让它把当前这一次跑完（额度见 `PreviewThumbLoads`）
                val outcome = loadPreviewPageWithRetry(
                    images = images,
                    pageBytes = pageBytes,
                    handle = handle,
                    index = key.index,
                    decodeHeightPx = key.heightPx,
                ) { millis ->
                    if (stillVisible()) delay(millis) else throw CancellationException()
                }
                if (outcome is RetryOutcome.Loaded) loadedThumbs[key] = outcome.value
            },
        )
    }
    // 可见页位：视口外排队中的请求按它出队
    val visibleIndices by remember {
        derivedStateOf { listState.layoutInfo.visibleItemsInfo.map { it.index }.toSet() }
    }
    LaunchedEffect(thumbs, visibleIndices) { thumbs.onVisible(visibleIndices) }
    val onNeed: (PreviewThumbKey) -> Unit = remember(thumbs) { { key -> thumbs.request(key) } }
    LazyRow(
        state = listState,
        modifier = modifier,
        // 左右各让出一个框宽：框画在格子**外侧**，格子贴着条子边界时（第 1 页 / 最后一页）条子会把它裁掉
        contentPadding = PaddingValues(horizontal = ReaderMenuLayout.PREVIEW_FRAME_DP.dp),
        horizontalArrangement = Arrangement.spacedBy(
            space = ReaderMenuLayout.PREVIEW_GAP_DP.dp,
            alignment = Alignment.CenterHorizontally,
        ),
    ) {
        // key=页位：格子被回收/重建时它自己不带状态（位图在条子上，见 `loadedThumbs`）
        items(count = pageCount, key = { it }) { index ->
            PreviewItem(
                index = index,
                panelInnerWidth = panelInnerWidth,
                highlighted = index == target,
                bitmapOf = thumbAt,
                onNeed = onNeed,
                onClick = { onTapPage(index) },
            )
        }
    }
}

/**
 * 单个预览格：**固定格宽**（格内高 × 2/3，[ReaderMenuLayout.previewCellWidthDp]）+ 格内高（预览条高 − 页数行）；
 * 缩略图**铺满图框**（**整页可见**：长图两侧留白、宽图上下留白，不裁；比例误差只在取整那一像素内）；
 * **页数在缩略图正下方居中**。
 *
 * 格子里**底透明、不画占位**：图还没到货（或取不到）就是一格空的，只有下方页码——
 * 因此快速滑动不会出现「灰块再变成图」的跳变。图**自己带框**（见 [PreviewThumb]）：框贴图轮廓、只有当前页有框。
 *
 * 格高从 [BoxWithConstraints] 的 `maxHeight` 拿（= 预览条的高度 = 面板剩下的那部分），先扣掉页数那一行
 * （[ReaderMenuLayout.previewLabelHeightSp] 算 sp、再用 `Density.toDp()` 换成 dp，fontScale 因此被如实带入）。
 * **格宽与页面比例无关**：整个格子的尺寸不解码结果（缩略图到货只换格子里画什么），
 * 「当前页摆到正中」的偏移因此固定、拖动与到货都不会推动整条（判据见 `docs/spec/reader.md` 的「预览条」）。
 *
 * 点击**整格**（缩略图 + 下方页数行）= 跳到该页（页位就是格位，预览条按 `items(count = pageCount)` 枚举
 * ⇒ 天然在界内，**不经过** [ReaderMenuLayout.clampPage]），菜单保持打开。
 * `clickable` 挂在外层 `Column`（而不是缩略图那个 `Box`）：页数那一行（约 15dp）也属于这一格的点击目标，
 * 否则那一行会变成“看得见但点不动”的真空带。
 * 点击为何不会被父级抢走（**未在设备上复核**，依据 Compose 事件分发顺序推演）：
 * 整格上的 `clickable` 在 Main pass 里比祖先先拿到事件并消费 down，因此面板 Column 的
 * `detectTapGestures {}` 与背板 Box 的「点空白关菜单」用的 `awaitFirstDown(requireUnconsumed = true)` 都收不到这次按下。
 */
@Composable
private fun PreviewItem(
    index: Int,
    panelInnerWidth: Dp,
    highlighted: Boolean,
    /** 本格这一帧要画的图：条子上已取到的 / 内存里上一轮解好的（进场第一帧就有） */
    bitmapOf: (PreviewThumbKey) -> ImageBitmap?,
    /** 这一格要图（取解挂在条子作用域上，格子被回收不掰断） */
    onNeed: (PreviewThumbKey) -> Unit,
    onClick: () -> Unit,
) {
    BoxWithConstraints(modifier = Modifier.fillMaxHeight(), contentAlignment = Alignment.Center) {
        val stripHeight = maxHeight
        // 页数那一行的行高：缩略图高度 = 预览条高 − 它
        val labelSp = with(LocalDensity.current) {
            ReaderMenuLayout.previewPageLabelSp(panelInnerWidth.value).sp
        }
        // 页数那一行的行高：字号是 sp，先用 `Density.toDp()` 换成 dp（fontScale 如实带入）——
        // 直接把 sp 数值当 dp 用会在放大字体下把这一行算小、把页数压扁
        val labelHeightDp = with(LocalDensity.current) {
            ReaderMenuLayout.previewLabelHeightSp(labelSp.value).sp.toDp().value
        }
        // 解码目标高度按预览条高度分桶：格子变大后不会拿旧高度的位图拉伸变糊。
        // 用预览条高（而非扣掉页数行后的图片高）分桶：分桶只上取到 32px 的整数倍，多解的那一点保证
        // 解码高度恒 ≥ 图片高度（宁可多解不可拉伸）
        val decodeHeightPx = with(LocalDensity.current) {
            ReaderMenuLayout.previewDecodeHeightPx(stripHeight.toPx())
        }
        // 本格这一帧要画的图：条子上已取到的（到货即重组）优先，没有就问内存里上一轮解好的那张
        val key = PreviewThumbKey(index, decodeHeightPx)
        val bitmap = bitmapOf(key)
        // 要图：取解挂在**条子**的作用域上，本格滑走也让它跑完（判据见 `PreviewThumbLoads`）
        LaunchedEffect(key) { onNeed(key) }
        // 固定格宽（常量）+ 格内高（预览条高 − 页数行）：整个格子的尺寸与解码结果无关，
        // 缩略图到货只换格子里画什么（判据见 `docs/spec/reader.md` 的「预览条」）
        val bodyHeightDp = ReaderMenuLayout.previewBodyHeightDp(stripHeight.value, labelHeightDp)
        val cellWidth = with(LocalDensity.current) {
            ReaderMenuLayout.previewCellWidthDp(bodyHeightDp).dp
        }
        Column(
            modifier = Modifier
                .fillMaxHeight()
                // 整格可点：缩略图 + 下方页数行
                .noRippleClick(onClick = onClick),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            // 格子的空间照旧（尺寸是常量），但**底透明、不画占位**：图没到货就是一格空的（只有下方页码）
            Box(
                modifier = Modifier.width(cellWidth).height(bodyHeightDp.dp),
                contentAlignment = Alignment.Center,
            ) {
                bitmap?.let { PreviewThumb(it, cellWidth, bodyHeightDp.dp, highlighted) }
            }
            // 页码在缩略图正下方居中：不再叠在图上，因此不需要半透明底
            Text(
                text = ReaderMenuLayout.previewPageLabel(index).toString(),
                style = MaterialTheme.typography.labelSmall,
                // 字号/行高一起给：字号大于 labelSmall 的 16sp 行高时数字不会被压（行高比例在 ReaderMenuLayout）
                fontSize = labelSp,
                lineHeight = labelSp * ReaderMenuLayout.PANEL_TEXT_LINE_HEIGHT_RATIO,
                color = if (highlighted) ACCENT_ORANGE else Color.LightGray,
                maxLines = 1,
                textAlign = TextAlign.Center,
                // 行高与 [ReaderMenuLayout.previewLabelHeightSp]（经 `toDp` 换算后）同值：
                // 缩略图尺寸就是按它算的，不能两处漂移
                modifier = Modifier.height(labelHeightDp.dp),
            )
        }
    }
}

/**
 * 一格的图与框：图整页缩进格子（长图两侧留缝、宽图上下留缝，不裁），
 * 框画在图的**轮廓外侧**（外扩 [ReaderMenuLayout.PREVIEW_FRAME_DP]，不盖住图的像素），**只有当前页有框**。
 *
 * 框外那块空间是透明的、不画底——相邻两格之间看起来的缝宽由图的形状决定（格子本身仍等宽等距）。
 * 格子量不出高（`BoxWithConstraints` 首帧）或位图宽高比读不出来时不画。
 *
 * 实现要点：**盒就是图的实际显示矩形，图铺满盒，框由 [drawBehind] 画在盒外**。
 * 不给图留内边距：`Image` 的 `ContentScale` 按**节点尺寸**缩放，内边距缩的是内容约束而不是它拿到的尺寸；
 * 两者不一致时图会跟着节点长到「框盒」那么大、框就压在图的外圈上。
 * 盒与图同尺寸后缩放基准只有一处，框的向外一圈也不再受格子约束影响。
 */
@Composable
private fun PreviewThumb(bitmap: ImageBitmap, cellWidth: Dp, cellHeight: Dp, highlighted: Boolean) {
    val aspect = bitmap.width.toFloat() / bitmap.height
    val imageWidth = with(LocalDensity.current) {
        ReaderMenuLayout.previewImageWidthDp(cellWidth.value, cellHeight.value, aspect).dp
    }
    if (imageWidth <= 0.dp) return
    Box(
        modifier = Modifier
            .width(imageWidth)
            .height(imageWidth / aspect)
            .drawBehind {
                // 描边路径沿「盒外扩半个框宽」走，实线因此**整圈落在盒外**（内缘贴着图的边缘、不盖图的像素）
                if (!highlighted) return@drawBehind
                val widthPx = ReaderMenuLayout.PREVIEW_FRAME_DP.dp.toPx()
                drawRect(
                    color = ACCENT_ORANGE,
                    topLeft = Offset(-widthPx / 2f, -widthPx / 2f),
                    size = Size(size.width + widthPx, size.height + widthPx),
                    style = Stroke(width = widthPx),
                )
            },
    ) {
        // **铺满盒**：盒的尺寸是 dp 取整来的、图的比例是实数，`Fit` 会把这点差（≤1px）摊到两边、
        // 在框内缘与图之间留一条背景缝；铺满则这条缝不存在，代价是比例误差那点拉伸（≤1px，看不出来）
        Image(
            bitmap,
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.FillBounds,
        )
    }
}
