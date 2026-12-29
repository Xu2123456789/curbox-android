package neth.iecal.curbox.blockers

import neth.iecal.curbox.utils.FocusModeSoundPlayer

/**
 * 周期锁（改版）：阶段切换到作者提示音体系的映射，语义与手动专注/番茄钟一致：
 * 进入锁定阶段（重新开始专注）→ [FocusModeSoundPlayer.Effect.FOCUS_RESUMED]；
 * 进入放行窗口（这段强制专注结束）→ [FocusModeSoundPlayer.Effect.FOCUS_COMPLETE]。
 * 首次运行（previous 为 null）、阶段未变化、周期锁直接结束（current 为 null，例如用户
 * 在放行窗口手动停止）都不出声，避免开机/改设置时误响。
 */
object CyclePhaseSounds {
    const val PHASE_LOCKED = "locked"
    const val PHASE_WINDOW = "window"

    fun effectFor(previousPhase: String?, currentPhase: String?): FocusModeSoundPlayer.Effect? {
        if (previousPhase == null || currentPhase == null || previousPhase == currentPhase) return null
        return when (currentPhase) {
            PHASE_WINDOW -> FocusModeSoundPlayer.Effect.FOCUS_COMPLETE
            PHASE_LOCKED -> FocusModeSoundPlayer.Effect.FOCUS_RESUMED
            else -> null
        }
    }
}
