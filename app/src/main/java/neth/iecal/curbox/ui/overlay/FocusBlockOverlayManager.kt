package neth.iecal.curbox.ui.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.view.animation.PathInterpolator
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import neth.iecal.curbox.R
import neth.iecal.curbox.utils.AppThemes

/**
 * 改版：周期锁/专注模式的拦截页，由无障碍服务直接添加全屏悬浮窗显示。
 *
 * 原实现先 pressHome() 再 startActivity(WarningActivity)：在澎湃OS 等系统上，回到桌面后
 * 服务已处于后台，启动 Activity 会被「后台弹出界面 / 后台启动限制」中止，表现就是
 * “第一次打开直接回桌面、看不到拦截页”。TYPE_ACCESSIBILITY_OVERLAY 由无障碍服务持有，
 * 不受后台启动限制，因此这里改用悬浮窗展示拦截页（“好的”/“我现在很难熬”）。
 */
class FocusBlockOverlayManager(context: Context) {

    // 必须用无障碍服务自己的 WindowManager：它带有无障碍窗口 token，TYPE_ACCESSIBILITY_OVERLAY
    // 才能成功 addView（用 applicationContext 的会报 BadTokenException: token null is not valid）。
    private val windowManager =
        context.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    // 配色与字体跟随用户在应用内选择的主题（含 Material You 动态取色），与原版 WarningActivity
    // 通过 AppThemes 应用主题的方式保持一致；同时补上无障碍服务默认主题缺失的 Material3 属性。
    private val themedContext = AppThemes.wrap(context)

    private val density = context.resources.displayMetrics.density

    private var overlayView: View? = null

    val isShowing: Boolean get() = overlayView != null

    /**
     * 显示拦截悬浮窗。已经显示时直接返回 true。
     * 注意：点击“好的”会先收起再回调 onDismiss；点击“我现在很难熬”只回调 onStruggle，
     * 由调用方决定何时收起（例如先启动目标页面，成功后再收起，失败则保留拦截页）。
     * @param showStruggling 是否显示“我现在很难熬”按钮（跟随用户设置）
     * @param onDismiss 点击“好的”后的回调
     * @param onStruggle 点击“我现在很难熬”后的回调
     * @return 是否成功显示；失败时调用方可回退到原来的 WarningActivity 方式
     */
    @SuppressLint("InflateParams")
    fun show(
        showStruggling: Boolean,
        onDismiss: () -> Unit,
        onStruggle: () -> Unit
    ): Boolean {
        if (overlayView != null) return true
        return try {
            val view = LayoutInflater.from(themedContext).inflate(R.layout.view_focus_block_overlay, null)
            // 拦截页铺满全屏，点空白处也吞掉事件，避免穿透到下面的桌面/应用。
            view.setOnClickListener { }
            view.findViewById<View>(R.id.btn_focus_block_ok).setOnClickListener {
                hide()
                onDismiss()
            }
            val struggle = view.findViewById<View>(R.id.btn_focus_block_struggle)
            if (showStruggling) {
                struggle.visibility = View.VISIBLE
                struggle.setOnClickListener {
                    onStruggle()
                }
            } else {
                struggle.visibility = View.GONE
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
            playEntranceAnimation(view)
            true
        } catch (t: Throwable) {
            Log.e("FocusBlockOverlay", "failed to show focus block overlay", t)
            overlayView = null
            false
        }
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
        try {
            windowManager.removeView(view)
        } catch (_: Throwable) {
        }
    }

    private companion object {
        const val SCRIM_FADE_MS = 220L
        const val CARD_ENTER_MS = 420L
        const val MESSAGE_ENTER_DELAY_MS = 140L
        const val MESSAGE_ENTER_MS = 600L
        val EMPHASIZED_EASE = PathInterpolator(0.05f, 0.7f, 0.1f, 1f)
    }
}
