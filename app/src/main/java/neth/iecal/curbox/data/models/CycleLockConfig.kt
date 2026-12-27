package neth.iecal.curbox.data.models

/**
 * 周期锁（改版新增）。
 *
 * 规则：从 [anchorAt] 起，先锁定 [lockMillis]，再放行 [windowMillis]，然后自动开始下一轮锁定，
 * 如此循环，直到用户在放行窗口里手动停止。
 *
 * 任意时刻处于哪个阶段完全由墙上时钟推算（见 [CycleLockLogic.phaseAt]），不依赖任何定时任务，
 * 所以重启、杀进程、隔很久再看，状态都自动正确。
 */
data class CycleLockConfig(
    val isActive: Boolean = false,
    val groupId: String = "",
    val lockMillis: Long = 0L,
    val windowMillis: Long = 0L,
    val anchorAt: Long = 0L
)

/** 周期锁在某一时刻所处阶段：在锁定期(on)还是放行窗口(off)，以及这个阶段的起止时间。 */
data class CycleLockPhase(
    val isLocked: Boolean,
    val phaseStart: Long,
    val phaseEnd: Long,
    val cycleIndex: Long
)

object CycleLockLogic {
    const val MINUTE_MS = 60_000L
    const val HOUR_MS = 60 * MINUTE_MS
    const val DAY_MS = 24 * HOUR_MS

    const val MIN_LOCK_DAYS = 1
    const val MAX_LOCK_DAYS = 3650
    const val MIN_WINDOW_HOURS = 1
    const val MAX_WINDOW_HOURS = 8760

    fun phaseAt(config: CycleLockConfig?, now: Long): CycleLockPhase? {
        if (config == null || !config.isActive) return null
        val lock = config.lockMillis
        val window = config.windowMillis
        if (lock <= 0L || window < 0L) return null
        val cycle = lock + window
        if (cycle <= 0L) return null
        val since = now - config.anchorAt
        if (since < 0L) {
            // 系统时间被往回调：保守处理，仍视为锁定的第一轮。
            return CycleLockPhase(true, config.anchorAt, config.anchorAt + lock, 0L)
        }
        val cycleIndex = since / cycle
        val offset = since % cycle
        val start = config.anchorAt + cycleIndex * cycle
        return if (offset < lock) {
            CycleLockPhase(true, start, start + lock, cycleIndex)
        } else {
            CycleLockPhase(false, start + lock, start + cycle, cycleIndex)
        }
    }
}
