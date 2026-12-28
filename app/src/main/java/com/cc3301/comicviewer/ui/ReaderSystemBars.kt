package com.cc3301.comicviewer.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.view.View
import android.view.Window
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.delay

/**
 * 阅读器的沉浸式系统栏：[immersive] 为真时隐藏状态栏与导航栏，为假时恢复可见。
 *
 * 调用点只有一处：`AppNav` 组合期按**当前路由**算（阅读器 = 沉浸）——`currentRoute == Routes.READER`。
 * 为什么用路由而不是「阅读页组合是否存活」：换书（菜单上/下一本、跨书确认条）会 pop 掉旧阅读页 entry 再压入新的
 * （[newReaderNavOptions]），旧 entry 的组合销毁可能落在新 entry 组合之后的一帧；按组合存活期开关的话，
 * 旧 entry 的「恢复」会盖掉新 entry 的「隐藏」，阅读页里就会突然冒出系统栏。按路由驱动则换书前后路由串不变
 * （`reader/{bookId}` 是同一个 destination），效果根本不会重跑，进/出阅读器的过渡也影响不到它。
 *
 * **取消「多留一个过渡窗口」**。曾按「离开阅读器后再多留一个过渡窗口才恢复」来避开「黑底阅读页
 * 还在往外滑、系统栏先冒出来」，验收把它否了：从阅读器返回时顶部系统 UI 会一直藏着、约 0.5s 后才**突然蹦
 * 出来**（比早出来更刺眼）。现在回到按路由直接判：**返回动作一开始就恢复系统栏**。
 *
 * 两条边都做对称设置，避免状态残留（AC：「反复进出阅读器 ≥5 次、旋转、深浅主题切换后无残留」）：
 * - 隐藏：行为取 [WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE]——边缘滑动仍能**临时**
 *   唤出系统栏（AC「手势导航仍可用」），短暂显示后自动收起，不留半透明残影；
 * - 恢复：栏重新可见，行为回到 `BEHAVIOR_DEFAULT`，不把沉浸态的行为旗标留给列表界面。
 *
 * 与既有接线共存：窗口的 edge-to-edge 与挖孔模式在 `MainActivity.onCreate` 设置、系统栏图标明暗由
 * `MainActivity` 的 `LaunchedEffect(dark)` 设置；本函数只改可见性、行为与低调栏外观，不碰图标明暗。
 *
 * 沉浸期间系统栏外观设为低调（low-profile），用于让系统在阅读器内采用 3 秒档的指针空闲隐藏；
 * Android 13/14 的系统只在「全屏状态与系统栏外观同时变化」时更新 Lights Out 标志，
 * 因此进出阅读器时再用一次不可见的瞬时焦点往返（1×1 透明、无触摸、无变暗的对话框）触发它重新比较；
 * Android 15 起系统条件已放宽，不再需要这次往返。
 *
 * 列表界面按**稳定版** inset 布局（`ui/SystemBarInsets.kt`）：栏的收放因此不动列表。
 *
 * 测试面：Robolectric 的 `rootWindowInsets` 恒为全 0、探不到系统栏可见性，仓库也没有 Compose UI 测试基建，
 * 因此这里只做接线，真正落地由设备验收把守（手机手势导航 + 平板各一次、附前后对比截图）；
 * 沉浸态下贴底浮层的 inset 兜底口径另有纯函数单测（[com.cc3301.comicviewer.core.view.ReaderOverlayLayout]）。
 * 之前的「过渡窗口」判定类（`ReaderImmersiveBarsState`）与它的用例已一并删除。
 */
@Composable
internal fun ReaderImmersiveSystemBars(immersive: Boolean) {
    val view = LocalView.current
    LaunchedEffect(view, immersive) {
        val window = view.context.findActivity()?.window ?: return@LaunchedEffect
        val controller = WindowCompat.getInsetsController(window, view)
        if (immersive) {
            controller.hideReaderSystemBars()
            window.setLowProfileSystemBars(true)
            if (needsLightsOutFocusBounce() && window.decorView.hasWindowFocus()) {
                delay(100)
                val dialog = createFocusBounceDialog(view.context)
                try {
                    dialog.show()
                    delay(60)
                } finally {
                    if (dialog.isShowing) dialog.dismiss()
                }
            }
        } else {
            if (needsLightsOutFocusBounce() && window.decorView.hasWindowFocus()) {
                val dialog = createFocusBounceDialog(view.context)
                try {
                    dialog.show()
                    delay(60)
                    window.setLowProfileSystemBars(false)
                    controller.showReaderSystemBars()
                    delay(60)
                } finally {
                    if (dialog.isShowing) dialog.dismiss()
                }
            } else {
                window.setLowProfileSystemBars(false)
                controller.showReaderSystemBars()
            }
        }
    }
}

/**
 * 系统栏的低调外观：阅读器沉浸期间设置，退出时清除。
 * 系统只在「全屏状态变化且系统栏外观变化」时把指针空闲隐藏切到 3 秒档；
 * 书库、浏览页、设置页不设置，保持系统默认档位。
 */
@SuppressLint("WrongConstant")
private fun Window.setLowProfileSystemBars(lowProfile: Boolean) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        val mask = APPEARANCE_LOW_PROFILE_BARS
        insetsController?.setSystemBarsAppearance(if (lowProfile) mask else 0, mask)
    } else {
        @Suppress("DEPRECATION")
        val flags = decorView.systemUiVisibility
        @Suppress("DEPRECATION")
        decorView.systemUiVisibility = if (lowProfile) {
            flags or View.SYSTEM_UI_FLAG_LOW_PROFILE
        } else {
            flags and View.SYSTEM_UI_FLAG_LOW_PROFILE.inv()
        }
    }
}

/** 平台 `WindowInsetsController.APPEARANCE_LOW_PROFILE_BARS` 的固定取值（SDK 未公开该常量）。 */
private const val APPEARANCE_LOW_PROFILE_BARS = 1 shl 2

/** Android 13/14 需要焦点往返来触发 Lights Out 更新；Android 15 起系统条件已放宽，不再需要。 */
private fun needsLightsOutFocusBounce(): Boolean =
    Build.VERSION.SDK_INT in Build.VERSION_CODES.TIRAMISU..Build.VERSION_CODES.UPSIDE_DOWN_CAKE

/** 1×1 透明、不可触摸、不变暗的焦点窗口：只为制造一次瞬时焦点往返，不显示任何内容。 */
private fun createFocusBounceDialog(context: Context): Dialog =
    Dialog(context, android.R.style.Theme_Translucent_NoTitleBar).apply {
        setCancelable(false)
        window?.apply {
            setDimAmount(0f)
            clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(1, 1)
        }
    }

/** 收栏：可见性与手势行为**成对**设置（隐藏时边缘滑动仍能临时唤出、短时后自动收起） */
private fun WindowInsetsControllerCompat.hideReaderSystemBars() {
    systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    hide(WindowInsetsCompat.Type.systemBars())
}

/** 放栏：栏重新可见，行为回到默认（不把沉浸态的行为旗标留给列表界面） */
private fun WindowInsetsControllerCompat.showReaderSystemBars() {
    systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
    show(WindowInsetsCompat.Type.systemBars())
}

/**
 * 视图上下文 → 承载它的 Activity（[WindowCompat] 与帧量测需要窗口，而 Compose 侧只给得到 view 的 context）；
 * 调用点是本文件的系统栏接线与 [BrowseScrollFrameMetrics]。
 */
internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
