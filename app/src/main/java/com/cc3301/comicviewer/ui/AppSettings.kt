package com.cc3301.comicviewer.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.cc3301.comicviewer.core.nav.StartupPage
import com.cc3301.comicviewer.core.reader.DEFAULT_DOUBLE_TAP_SCALE
import com.cc3301.comicviewer.core.reader.OrientationMode
import com.cc3301.comicviewer.core.reader.PageDirection
import com.cc3301.comicviewer.core.reader.ReadingMode
import com.cc3301.comicviewer.core.reader.ThemeMode
import com.cc3301.comicviewer.core.reader.clampDoubleTapScale
import com.cc3301.comicviewer.core.source.DiagnosticsLog
/**
 * 应用设置（SharedPreferences 最小实现，后续扩充阅读模式 / 单页方向等）。
 */
object AppSettings {

    /**
     * 每次访问现取：测试/进程重建后不持有陈旧 Context（懒持有会让 AppSettings 绑定首个 Activity 的上下文）。
     */
    private val prefs: android.content.SharedPreferences
        get() = ServiceLocator.context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** 「始终从第一页打开」：打开定位第 1 页（不改写落盘进度） */
    var alwaysOpenFirstPage: Boolean
        get() = prefs.getBoolean(KEY_ALWAYS_FIRST_PAGE, false)
        set(value) {
            prefs.edit().putBoolean(KEY_ALWAYS_FIRST_PAGE, value).apply()
            notifyChanged()
        }

    /**
     * 「进入阅读器后隐藏指针」：默认关。
     *
     * 只管**进入**这一件事：打开时进阅读页当帧就隐藏指针（含黑屏加载阶段），
     * 此后唤醒与计时照常规规则（移动够死区、点击、开菜单、双击放大恢复，恢复后停 3 秒再隐藏）；
     * 关闭后仍按停止移动满 3 秒隐藏。开关改动下次进阅读器生效，不打断正在看的书。
     */
    var hidePointerOnEntry: Boolean
        get() = prefs.getBoolean(KEY_HIDE_POINTER_ON_ENTRY, false)
        set(value) {
            prefs.edit().putBoolean(KEY_HIDE_POINTER_ON_ENTRY, value).apply()
            notifyChanged()
        }

    /** 全局阅读模式：条漫 / 单页（只在此处切换，阅读菜单无入口） */
    var readingMode: ReadingMode
        get() = ReadingMode.fromKey(prefs.getString(KEY_READING_MODE, null))
        set(value) {
            prefs.edit().putString(KEY_READING_MODE, value.key).apply()
            notifyChanged()
        }

    /** 单页模式横向方向：左→右 / 右→左（仅单页模式生效） */
    var pageDirection: PageDirection
        get() = PageDirection.fromKey(prefs.getString(KEY_PAGE_DIRECTION, null))
        set(value) {
            prefs.edit().putString(KEY_PAGE_DIRECTION, value.key).apply()
            notifyChanged()
        }

    /** 双击放大倍率（spec 故事 31：默认 2.0x，可设 1.5x–4.0x） */
    var doubleTapScale: Float
        get() = clampDoubleTapScale(prefs.getFloat(KEY_DOUBLE_TAP_SCALE, DEFAULT_DOUBLE_TAP_SCALE))
        set(value) {
            prefs.edit().putFloat(KEY_DOUBLE_TAP_SCALE, clampDoubleTapScale(value)).apply()
            notifyChanged()
        }

    /** 页面旋转（spec 故事 50）：竖屏 / 横屏 / 跟随系统（默认） */
    var orientation: OrientationMode
        get() = OrientationMode.fromKey(prefs.getString(KEY_ORIENTATION, null))
        set(value) {
            prefs.edit().putString(KEY_ORIENTATION, value.key).apply()
            notifyChanged()
        }

    /** 主题（spec 故事 51）：跟随系统（默认）/ 深色 / 浅色 */
    var themeMode: ThemeMode
        get() = ThemeMode.fromKey(prefs.getString(KEY_THEME_MODE, null))
        set(value) {
            prefs.edit().putString(KEY_THEME_MODE, value.key).apply()
            notifyChanged()
        }

    /** 音量键翻页（spec 故事 39）：默认开、设置可关 */
    var volumeKeysEnabled: Boolean
        get() = prefs.getBoolean(KEY_VOLUME_KEYS, true)
        set(value) {
            prefs.edit().putBoolean(KEY_VOLUME_KEYS, value).apply()
            notifyChanged()
        }

    /**
     * 「进入子目录时回到顶部」：默认关，应用级、不分连接。
     *
     * 只影响**下一次向前进入浏览层**（点文件夹下钻、从首页/书柜点连接）：目标层从顶部开始。
     * 已打开的目录不立即跳顶；返回上级、路径菜单跳层、启动恢复、从阅读器返回与鼠标前进历史都不受影响。
     */
    var scrollToTopOnEnterSubdirectory: Boolean
        get() = prefs.getBoolean(KEY_SCROLL_TOP_ON_ENTER_SUBDIRECTORY, false)
        set(value) {
            prefs.edit().putBoolean(KEY_SCROLL_TOP_ON_ENTER_SUBDIRECTORY, value).apply()
            notifyChanged()
        }

    /** 启动页面（spec 故事 46）：上次阅读的位置（默认）/ 上次停留的位置 / 书柜 / 阅读器 / 首页 */
    var startupPage: StartupPage
        get() = StartupPage.fromKey(prefs.getString(KEY_STARTUP_PAGE, null))
        set(value) {
            prefs.edit().putString(KEY_STARTUP_PAGE, value.key).apply()
            notifyChanged()
        }

    /**
     * 诊断日志：默认关，开启后打点写进内存环形缓冲供导出（开关读 [DiagnosticsLog.enabled]，
     * 与 adb 的 `log.tag.ComicViewerPerf` **取或**）。写入时同步运行期值——打点侧（core）因此不必读设置。
     */
    var diagnosticsEnabled: Boolean
        get() = prefs.getBoolean(KEY_DIAGNOSTICS, false)
        set(value) {
            prefs.edit().putBoolean(KEY_DIAGNOSTICS, value).apply()
            DiagnosticsLog.enabled = value
            notifyChanged()
        }

    /**
     * 设置版本号：Compose 侧读取它即可在任一设置变化后重组
     * （主题、旋转等全局外观需要跨屏生效，而 AppSettings 本身不是可观察状态）。
     */
    var revision by mutableStateOf(0)
        private set

    /** 设置项写入后调用（各 setter 均已自动调用），版本号 +1 触发全局重组 */
    fun notifyChanged() {
        revision++
    }

    /** 设置存储名（旧数据的清理入口也要按同一个名字取这份 prefs） */
    internal const val PREFS_NAME = "settings"

    private const val KEY_ALWAYS_FIRST_PAGE = "always_open_first_page"
    private const val KEY_HIDE_POINTER_ON_ENTRY = "hide_pointer_on_entry"
    private const val KEY_READING_MODE = "reading_mode"
    private const val KEY_PAGE_DIRECTION = "page_direction"
    private const val KEY_DOUBLE_TAP_SCALE = "double_tap_scale"
    private const val KEY_ORIENTATION = "orientation"
    private const val KEY_THEME_MODE = "theme_mode"
    private const val KEY_VOLUME_KEYS = "volume_keys_enabled"
    private const val KEY_SCROLL_TOP_ON_ENTER_SUBDIRECTORY = "scroll_top_on_enter_subdirectory"
    private const val KEY_STARTUP_PAGE = "startup_page"
    private const val KEY_DIAGNOSTICS = "diagnostics_log"
}
