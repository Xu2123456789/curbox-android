package neth.iecal.curbox.blockers

import neth.iecal.curbox.utils.FocusModeSoundPlayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 周期锁阶段切换 → 作者提示音的映射测试（改版 v19）。 */
class CyclePhaseSoundsTest {

    @Test
    fun enteringWindowPlaysFocusComplete() {
        assertEquals(
            FocusModeSoundPlayer.Effect.FOCUS_COMPLETE,
            CyclePhaseSounds.effectFor(CyclePhaseSounds.PHASE_LOCKED, CyclePhaseSounds.PHASE_WINDOW)
        )
    }

    @Test
    fun enteringLockPlaysFocusResumed() {
        assertEquals(
            FocusModeSoundPlayer.Effect.FOCUS_RESUMED,
            CyclePhaseSounds.effectFor(CyclePhaseSounds.PHASE_WINDOW, CyclePhaseSounds.PHASE_LOCKED)
        )
    }

    @Test
    fun firstRunAndUnchangedPhasesStaySilent() {
        assertNull(CyclePhaseSounds.effectFor(null, CyclePhaseSounds.PHASE_LOCKED))
        assertNull(CyclePhaseSounds.effectFor(null, CyclePhaseSounds.PHASE_WINDOW))
        assertNull(
            CyclePhaseSounds.effectFor(
                CyclePhaseSounds.PHASE_LOCKED,
                CyclePhaseSounds.PHASE_LOCKED
            )
        )
        assertNull(
            CyclePhaseSounds.effectFor(
                CyclePhaseSounds.PHASE_WINDOW,
                CyclePhaseSounds.PHASE_WINDOW
            )
        )
    }

    @Test
    fun cycleEndingStaysSilent() {
        // 放行窗口内用户手动停止（window→null）或数据异常消失（locked→null）都不响。
        assertNull(CyclePhaseSounds.effectFor(CyclePhaseSounds.PHASE_WINDOW, null))
        assertNull(CyclePhaseSounds.effectFor(CyclePhaseSounds.PHASE_LOCKED, null))
    }
}
