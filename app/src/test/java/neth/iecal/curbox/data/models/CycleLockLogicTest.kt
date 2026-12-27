package neth.iecal.curbox.data.models

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 周期锁（改版）阶段推算的纯函数测试：锁定 D 天 → 放行 W 小时 → 自动回锁，循环。 */
class CycleLockLogicTest {

    private val day = CycleLockLogic.DAY_MS
    private val hour = CycleLockLogic.HOUR_MS
    private val anchor = 1_000_000_000_000L

    /** 锁 30 天、放行 24 小时：一轮 31 天。 */
    private val config = CycleLockConfig(
        isActive = true,
        groupId = "g1",
        lockMillis = 30 * day,
        windowMillis = 24 * hour,
        anchorAt = anchor
    )

    @Test
    fun nullOrInactiveConfigHasNoPhase() {
        assertNull(CycleLockLogic.phaseAt(null, anchor))
        assertNull(CycleLockLogic.phaseAt(config.copy(isActive = false), anchor))
    }

    @Test
    fun invalidDurationsHaveNoPhase() {
        assertNull(CycleLockLogic.phaseAt(config.copy(lockMillis = 0L), anchor))
        assertNull(CycleLockLogic.phaseAt(config.copy(lockMillis = -1L), anchor))
        assertNull(CycleLockLogic.phaseAt(config.copy(windowMillis = -1L), anchor))
    }

    @Test
    fun lockedFromTheAnchorForWholeLockPhase() {
        val start = CycleLockLogic.phaseAt(config, anchor)!!
        assertTrue(start.isLocked)
        assertEquals(0L, start.cycleIndex)
        assertEquals(anchor, start.phaseStart)
        assertEquals(anchor + 30 * day, start.phaseEnd)

        // 锁定期最后一毫秒仍然是锁定。
        val lastMs = CycleLockLogic.phaseAt(config, anchor + 30 * day - 1)!!
        assertTrue(lastMs.isLocked)
        assertEquals(start.phaseEnd, lastMs.phaseEnd)
    }

    @Test
    fun windowStartsExactlyWhenLockEnds() {
        val open = CycleLockLogic.phaseAt(config, anchor + 30 * day)!!
        assertFalse(open.isLocked)
        assertEquals(0L, open.cycleIndex)
        assertEquals(anchor + 30 * day, open.phaseStart)
        assertEquals(anchor + 31 * day, open.phaseEnd)

        // 放行窗口最后一毫秒仍然放行。
        assertFalse(CycleLockLogic.phaseAt(config, anchor + 31 * day - 1)!!.isLocked)
    }

    @Test
    fun locksAgainAutomaticallyWhenWindowEnds() {
        val second = CycleLockLogic.phaseAt(config, anchor + 31 * day)!!
        assertTrue(second.isLocked)
        assertEquals(1L, second.cycleIndex)
        assertEquals(anchor + 31 * day, second.phaseStart)
        assertEquals(anchor + 61 * day, second.phaseEnd)

        // 第二轮放行窗口。
        val secondOpen = CycleLockLogic.phaseAt(config, anchor + 61 * day + 5 * hour)!!
        assertFalse(secondOpen.isLocked)
        assertEquals(1L, secondOpen.cycleIndex)
        assertEquals(anchor + 61 * day, secondOpen.phaseStart)
        assertEquals(anchor + 62 * day, secondOpen.phaseEnd)
    }

    @Test
    fun manyCyclesLaterIsStillCorrect() {
        // 第 100 轮（从 0 数）的锁定中段。
        val now = anchor + 100 * 31 * day + 12 * day
        val phase = CycleLockLogic.phaseAt(config, now)!!
        assertTrue(phase.isLocked)
        assertEquals(100L, phase.cycleIndex)
        assertEquals(anchor + 100 * 31 * day, phase.phaseStart)
        assertEquals(anchor + (100 * 31 + 30) * day, phase.phaseEnd)

        // 第 100 轮的放行段。
        val openNow = anchor + 100 * 31 * day + 30 * day + 23 * hour
        val openPhase = CycleLockLogic.phaseAt(config, openNow)!!
        assertFalse(openPhase.isLocked)
        assertEquals(100L, openPhase.cycleIndex)
    }

    @Test
    fun clockSetBackwardsStaysLocked() {
        val phase = CycleLockLogic.phaseAt(config, anchor - 5 * day)!!
        assertTrue(phase.isLocked)
        assertEquals(0L, phase.cycleIndex)
        assertEquals(anchor + 30 * day, phase.phaseEnd)
    }

    @Test
    fun zeroWindowNeverOpens() {
        val noWindow = config.copy(windowMillis = 0L)
        assertTrue(CycleLockLogic.phaseAt(noWindow, anchor + 30 * day)!!.isLocked)
        assertTrue(CycleLockLogic.phaseAt(noWindow, anchor + 30 * day + 1)!!.isLocked)
    }

    @Test
    fun halfMonthLockWithDayWindowIsA30DayCycle() {
        // 用户想“整月一次”：锁 29 天 + 放行 24 小时 = 30 天一轮。
        val monthly = config.copy(lockMillis = 29 * day, windowMillis = 24 * hour)
        assertTrue(CycleLockLogic.phaseAt(monthly, anchor + 29 * day - 1)!!.isLocked)
        assertFalse(CycleLockLogic.phaseAt(monthly, anchor + 29 * day)!!.isLocked)
        assertEquals(
            anchor + 30 * day,
            CycleLockLogic.phaseAt(monthly, anchor + 29 * day)!!.phaseEnd
        )
        assertTrue(CycleLockLogic.phaseAt(monthly, anchor + 30 * day)!!.isLocked)
        assertEquals(1L, CycleLockLogic.phaseAt(monthly, anchor + 30 * day)!!.cycleIndex)
    }

    @Test
    fun fifteenDayLockAndDayWindowRepeatsEvery16Days() {
        val half = config.copy(lockMillis = 15 * day, windowMillis = 24 * hour)
        assertTrue(CycleLockLogic.phaseAt(half, anchor + 15 * day - 1)!!.isLocked)
        assertFalse(CycleLockLogic.phaseAt(half, anchor + 15 * day)!!.isLocked)
        val next = CycleLockLogic.phaseAt(half, anchor + 16 * day)!!
        assertTrue(next.isLocked)
        assertEquals(1L, next.cycleIndex)
        assertEquals(anchor + 16 * day, next.phaseStart)
        assertEquals(anchor + 31 * day, next.phaseEnd)
    }

    @Test
    fun veryLongLockWorksWithoutOverflow() {
        // 锁 10 年（3650 天）也只是一个普通 Long。
        val longLock = config.copy(lockMillis = 3650 * day, windowMillis = 24 * hour)
        val mid = anchor + 2000 * day
        assertTrue(CycleLockLogic.phaseAt(longLock, mid)!!.isLocked)
        assertFalse(CycleLockLogic.phaseAt(longLock, anchor + 3650 * day)!!.isLocked)
        assertEquals(
            anchor + 3651 * day,
            CycleLockLogic.phaseAt(longLock, anchor + 3650 * day)!!.phaseEnd
        )
    }
}
