package neth.iecal.curbox.ui.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import androidx.appcompat.view.ContextThemeWrapper
import neth.iecal.curbox.R

/**
 * 改版（测试版）：周期锁/专注模式的拦截页，由无障碍服务直接添加全屏悬浮窗显示。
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

    // 服务进程的默认 Context 主题不含 Material3 属性（colorSurfaceContainerHigh 等），
    // 直接加载 MaterialCardView 会 InflateException，因此这里套上应用主题再加载布局。
    private val themedContext = ContextThemeWrapper(context, R.style.Theme_Curbox)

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
            windowManager.addView(view, params)
            overlayView = view
            true
        } catch (t: Throwable) {
            Log.e("FocusBlockOverlay", "failed to show focus block overlay", t)
            overlayView = null
            false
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
}
