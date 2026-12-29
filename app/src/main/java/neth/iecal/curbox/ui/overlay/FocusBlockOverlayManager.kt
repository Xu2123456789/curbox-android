package neth.iecal.curbox.ui.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.PixelFormat
import android.os.Build
import android.os.Vibrator
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.view.animation.PathInterpolator
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.color.MaterialColors
import neth.iecal.curbox.R
import neth.iecal.curbox.data.models.AppBlockerWarningScreenConfig
import neth.iecal.curbox.data.models.UrgeSurfConfig
import neth.iecal.curbox.ui.warning.UrgeSurfOffer
import neth.iecal.curbox.ui.warning.WarningScreenLinks
import neth.iecal.curbox.utils.AppThemes

/**
 * 改版：周期锁/专注模式的拦截页，由无障碍服务直接添加全屏悬浮窗显示。
 *
 * 原实现先 pressHome() 再 startActivity(WarningActivity)：在澎湃OS 等系统上，回到桌面后
 * 服务已处于后台，启动 Activity 会被「后台弹出界面 / 后台启动限制」中止，表现就是
 * “第一次打开直接回桌面、看不到拦截页”。TYPE_ACCESSIBILITY_OVERLAY 由无障碍服务持有，
 * 不受后台启动限制，因此这里改用悬浮窗展示拦截页（“好的”/“我现在很难熬”）。
 *
 * 联动：文案、振动/亮度、破戒冲浪按钮（开关 + 连续解锁自动提议 + 连击重置）、警告屏可见性
 * 广播都与 WarningActivity 共用 [WarningScreenLinks]，跟随原代码的设置与状态，而不是单独一套。
 */
class FocusBlockOverlayManager(private val ownerContext: Context) {

    private val appContext = ownerContext.applicationContext

    // 必须用无障碍服务自己的 WindowManager：它带有无障碍窗口 token，TYPE_ACCESSIBILITY_OVERLAY
    // 才能成功 addView（用 applicationContext 的会报 BadTokenException: token null is not valid）。
    private val windowManager =
        ownerContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    // 配色与字体跟随用户在应用内选择的主题（含 Material You 动态取色），与原版 WarningActivity
    // 通过 AppThemes 应用主题的方式保持一致；同时补上无障碍服务默认主题缺失的 Material3 属性。
    // 注意：必须每次 show() 时重新解析——无障碍服务进程常驻，若在这里缓存 themed Context，
    // 用户切换主题后悬浮窗会一直停在旧配色（作者的主题系统对 Activity 是 recreate 跟随的，
    // 这里对非 Activity 绘制也保持同样的跟随行为）。
    private val density = ownerContext.resources.displayMetrics.density

    private var overlayView: View? = null
    private var vibrator: Vibrator? = null

    val isShowing: Boolean get() = overlayView != null

    /**
     * 显示拦截悬浮窗。已经显示时直接返回 true。
     * 注意：点击“好的”/空白处会先收起再回调 onDismiss；点击“我现在很难熬”只回调 onStruggle，
     * 由调用方决定何时收起（例如先启动目标页面，成功后再收起，失败则保留拦截页）。
     * 破戒冲浪按钮的显示形态由原版设置（[urgeSurfConfig] 与解锁连击）决定，与原版拦截页一致。
     * @param config 与原版 WarningActivity 相同的拦截页配置（消息、振动/亮度等）
     * @param onDismiss 点击“好的”或空白处后的回调
     * @param onStruggle 点击“我现在很难熬”后的回调
     * @return 是否成功显示；失败时调用方可回退到原来的 WarningActivity 方式
     */
    @SuppressLint("InflateParams")
    fun show(
        config: AppBlockerWarningScreenConfig,
        urgeSurfConfig: UrgeSurfConfig,
        onDismiss: () -> Unit,
        onStruggle: () -> Unit
    ): Boolean {
        if (overlayView != null) return true
        return try {
            val themedContext = AppThemes.wrap(ownerContext)
            val view = LayoutInflater.from(themedContext).inflate(R.layout.view_focus_block_overlay, null)
            // 点击卡片外空白处与原版一致：按“取消”处理（重置连击、请回桌面并收起）。
            val dismissFromUser = {
                WarningScreenLinks.resetUnlockStreak(appContext)
                hide()
                onDismiss()
            }
            view.setOnClickListener { dismissFromUser() }
            view.findViewById<View>(R.id.btn_focus_block_ok).setOnClickListener {
                dismissFromUser()
            }

            // 原版配置里的自定义消息：有则替换标题，默认标题/说明用于专注模式的空消息配置。
            config.message.randomOrNull()?.let { message ->
                view.findViewById<android.widget.TextView>(R.id.focus_block_title).text = message
            }

            // 破戒冲浪按钮：与原版 setupUrgeSurf 相同的规则（开关；连续解锁自动提议时显示
            // 实心主按钮并把“好的”弱化）。
            val offer = WarningScreenLinks.urgeSurfOffer(
                urgeSurfConfig,
                WarningScreenLinks.unlockStreak(appContext)
            )
            val struggleMain = view.findViewById<View>(R.id.btn_focus_block_struggle_main)
            val struggle = view.findViewById<View>(R.id.btn_focus_block_struggle)
            val startStruggle = View.OnClickListener {
                WarningScreenLinks.resetUnlockStreak(appContext)
                onStruggle()
            }
            when (offer) {
                UrgeSurfOffer.MAIN_BUTTON -> {
                    struggleMain.visibility = View.VISIBLE
                    struggleMain.setOnClickListener(startStruggle)
                    softenOkButton(view.findViewById(R.id.btn_focus_block_ok))
                }
                UrgeSurfOffer.TEXT_BUTTON -> {
                    struggle.visibility = View.VISIBLE
                    struggle.setOnClickListener(startStruggle)
                }
                UrgeSurfOffer.HIDDEN -> Unit
            }

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT
            ).apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    fitInsetsTypes = 0
                }
                if (config.vibrateAndIncBrightness) {
                    screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL
                }
            }
            // 与原版 WarningActivity 一样把系统栏/刘海区域让给内容，横屏时卡片也不会顶到挖孔。
            val scroll = view.findViewById<View>(R.id.focus_block_scroll)
            ViewCompat.setOnApplyWindowInsetsListener(scroll) { v, insets ->
                val bars = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() or
                        WindowInsetsCompat.Type.displayCutout()
                )
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                WindowInsetsCompat.CONSUMED
            }
            windowManager.addView(view, params)
            overlayView = view
            // 与原版 WarningActivity 一样登记警告屏可见状态，AppBlocker 依赖它识别警告页。
            WarningScreenLinks.sendWarningScreenVisibility(appContext, true)
            if (config.vibrateAndIncBrightness) {
                vibrator = WarningScreenLinks.startJaggedVibration(
                    appContext,
                    maxOf(3000L, (config.proceedDelayInSecs / 2) * 1000L)
                )
            }
            playEntranceAnimation(view)
            true
        } catch (t: Throwable) {
            Log.e("FocusBlockOverlay", "failed to show focus block overlay", t)
            overlayView = null
            vibrator?.cancel()
            vibrator = null
            false
        }
    }

    /** 与原版 WarningActivity 连续解锁后的 softenCancelButton 一致：把“好的”弱化为次要容器色。 */
    private fun softenOkButton(button: View) {
        val materialButton = button as? com.google.android.material.button.MaterialButton ?: return
        materialButton.backgroundTintList = ColorStateList.valueOf(
            MaterialColors.getColor(button, com.google.android.material.R.attr.colorSecondaryContainer)
        )
        materialButton.setTextColor(
            MaterialColors.getColor(button, com.google.android.material.R.attr.colorOnSecondaryContainer)
        )
    }

    /** 与原版拦截页相同的入场节奏：遮罩淡入 → 卡片上浮放大 → 文字延迟淡入。 */
    private fun playEntranceAnimation(root: View) {
        root.alpha = 0f
        root.animate().alpha(1f).setDuration(SCRIM_FADE_MS).start()
        val card = root.findViewById<View>(R.id.focus_block_card)
        card.alpha = 0f
        card.translationY = 24f * density
        card.scaleX = 0.96f
        card.scaleY = 0.96f
        card.animate()
            .alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
            .setDuration(CARD_ENTER_MS)
            .setInterpolator(EMPHASIZED_EASE)
            .start()
        listOf(R.id.focus_block_title, R.id.focus_block_body).forEach { id ->
            root.findViewById<View>(id).apply {
                alpha = 0f
                translationY = 8f * density
                animate().alpha(1f).translationY(0f)
                    .setStartDelay(MESSAGE_ENTER_DELAY_MS)
                    .setDuration(MESSAGE_ENTER_MS)
                    .setInterpolator(EMPHASIZED_EASE)
                    .start()
            }
        }
    }

    fun hide() {
        val view = overlayView ?: return
        overlayView = null
        vibrator?.cancel()
        vibrator = null
        try {
            windowManager.removeView(view)
        } catch (_: Throwable) {
        }
        WarningScreenLinks.sendWarningScreenVisibility(appContext, false)
    }

    private companion object {
        const val SCRIM_FADE_MS = 220L
        const val CARD_ENTER_MS = 420L
        const val MESSAGE_ENTER_DELAY_MS = 140L
        const val MESSAGE_ENTER_MS = 600L
        val EMPHASIZED_EASE = PathInterpolator(0.05f, 0.7f, 0.1f, 1f)
    }
}
