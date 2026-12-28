package neth.iecal.curbox.api

import neth.iecal.curbox.Constants
import neth.iecal.curbox.data.models.AppBlockerWarningScreenConfig
import neth.iecal.curbox.data.models.Settings
import neth.iecal.curbox.data.models.hasWebsites

internal object ApiRestrictionPolicy {
    fun canReplaceFocus(settings: Settings, nowMs: Long): Boolean {
        // 周期锁（改版）：运行期间不允许通过手动专注的接口开始/结束/替换会话。
        if (settings.activeCycleLock?.isActive == true) return false
        val (groupId, endTime) = settings.activeManualFocusGroupId
        return groupId == null || endTime <= nowMs ||
            settings.manualFocusGroups.firstOrNull { it.groupId == groupId }?.exitable == true
    }

    fun warningStillCurrent(
        settings: Settings, mode: Int, target: String, expected: AppBlockerWarningScreenConfig
    ): Boolean {
        if (expected.externalUnlockCondition == null) return false
        val current = when (mode) {
            Constants.WARNING_SCREEN_MODE_APP_BLOCKER -> settings.blockedAppGroups
                .firstOrNull { it.id == target && it.isActive }?.warningScreenConfig
            Constants.WARNING_SCREEN_MODE_KEYWORD_BLOCKER -> settings.blockedAppGroups
                .firstOrNull { it.id == target && it.isActive && it.hasWebsites }
                ?.warningScreenConfig
            Constants.WARNING_SCREEN_MODE_VIEW_BLOCKER -> settings.reelBlockerConfig
                .takeIf { it.isActive }?.warningScreenConfig
            else -> null
        }
        return current == expected
    }
}
