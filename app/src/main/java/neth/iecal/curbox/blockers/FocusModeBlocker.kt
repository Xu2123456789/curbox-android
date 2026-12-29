package neth.iecal.curbox.blockers

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.google.gson.Gson
import kotlinx.coroutines.withContext
import neth.iecal.curbox.Constants
import neth.iecal.curbox.CrashLogger
import neth.iecal.curbox.R
import neth.iecal.curbox.data.db.AppDatabase
import neth.iecal.curbox.data.db.BlockEventEntity
import neth.iecal.curbox.data.db.FocusStatsEntity
import neth.iecal.curbox.data.models.AppBlockerWarningScreenConfig
import neth.iecal.curbox.data.models.CycleLockConfig
import neth.iecal.curbox.data.models.CycleLockLogic
import neth.iecal.curbox.data.models.FocusBlockMode
import neth.iecal.curbox.data.models.ManualFocusGroup
import neth.iecal.curbox.data.models.PomodoroPhase
import neth.iecal.curbox.data.models.Settings
import neth.iecal.curbox.hardcoded.URL_BAR_ID_LIST
import neth.iecal.curbox.services.AppBlockerService
import neth.iecal.curbox.services.BaseBlockingService
import neth.iecal.curbox.ui.activity.UrgeSurfActivity
import neth.iecal.curbox.ui.activity.WarningActivity
import neth.iecal.curbox.ui.overlay.FocusBlockOverlayManager
import neth.iecal.curbox.utils.AntiUninstallBridge
import neth.iecal.curbox.utils.AppSuspendHelper
import neth.iecal.curbox.utils.CompiledKeywords
import neth.iecal.curbox.utils.FocusModeSoundPlayer
import neth.iecal.curbox.utils.LauncherSuspender
import neth.iecal.curbox.utils.TimerNotification
import neth.iecal.curbox.utils.getCurrentKeyboardPackageName
import neth.iecal.curbox.utils.getDefaultLauncherPackageName

class FocusModeBlocker : BaseBlocker() {

    private data class ManualFocusModeData(
        val focusGroupData: ManualFocusGroup,
        val endTimeInMillis: Long,
        // 改版：这条数据来自周期锁的锁定阶段（而不是手动专注会话）。
        val isCycleLock: Boolean = false
    )

    companion object {
        private const val TIMER_NOTIFICATION_ID = 1002
        const val INTENT_ACTION_REFRESH_FOCUS_MODE = "neth.iecal.curbox.refresh.focus_mode"
        const val INTENT_ACTION_UNSUSPEND_ALL = "neth.iecal.curbox.unsuspend_all_apps"
        private val FOCUS_WARNING_CONFIG = AppBlockerWarningScreenConfig(message = emptyList(), isProceedDisabled = true)
    }

    @Volatile private var focusModeData: ManualFocusModeData? = null
    /** 改版：当前生效的周期锁配置（用于放行窗口期间对倒计时缺失/延迟的兜底评估）。 */
    @Volatile private var cycleLockConfig: CycleLockConfig? = null
    /** 改版：当前周期锁使用的（已并入必要系统包的）专注组，兜底评估时可立即恢复拦截。 */
    @Volatile private var cycleLockGroup: ManualFocusGroup? = null
    @Volatile private var lastCycleFallbackCheckMs = 0L
    private var lastPackage = ""
    private var lastBlockTime = 0L
    private var lastWebsiteCheckTime = 0L
    // 改版：防止短时间内反复请回桌面/重启提示页；周期锁配置异步重载的节流时间。
    @Volatile private var lastBlockActionMs = 0L
    @Volatile private var lastCycleLoadAttemptMs = 0L
    /** 周期锁刚生效时延迟复查一次前台，覆盖 App 刚启动、窗口切换尚未完成的情况。 */
    private val cycleForegroundRecheck = Runnable { checkCycleLockForeground() }
    private lateinit var service: AppBlockerService
    private lateinit var notificationManager: TimerNotification
    // 改版（测试版）：拦截页改用无障碍悬浮窗显示（不依赖后台 startActivity）。
    private val focusOverlay by lazy { FocusBlockOverlayManager(service) }
    @Volatile private var urgeSurfButtonEnabled = false
    private lateinit var soundPlayer: FocusModeSoundPlayer
    private lateinit var crashLogger: CrashLogger
    private val keywordBlocker = KeywordBlocker()
    private var focusKeywordsPatterns = CompiledKeywords.EMPTY
    private val blockerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val statsMutex = Mutex()
    private val warningHandler = Handler(Looper.getMainLooper())

    @Volatile private var essentialPackages: Set<String> = emptySet()

    @Volatile private var isDndRequested = false

    private var settingsJob: Job? = null
    private var phaseTransitionJob: Job? = null

    @Synchronized
    private fun updateSuspendedPackages(serviceContext: Context) {
        val newSuspendedPackages = mutableSetOf<String>()
        var shouldDndBeOn = false
        focusModeData?.focusGroupData?.let { group ->
            if (group.autoTurnOnDnd) shouldDndBeOn = true
            newSuspendedPackages.addAll(
                AppSuspendHelper.getPackagesToSuspend(serviceContext, group.blockMode, group.packages, essentialPackages)
            )
        }

        service.launcherSuspender.setPackages(LauncherSuspender.Source.FOCUS_MODE, newSuspendedPackages)

        if (isDndRequested != shouldDndBeOn) {
            isDndRequested = shouldDndBeOn
            service.syncDndState()
        }
    }

    fun isDndRequested(): Boolean = isDndRequested

    private fun turnOffFocusMode(groupId: String, expectedEndTimeInMillis: Long) {
        focusModeData = null
        hideFocusBlockOverlay()
        blockerScope.launchSafely {
            val settings = service.dataStoreManager.settings.first()
            if (settings.activeManualFocusGroupId != Pair(groupId, expectedEndTimeInMillis)) {
                return@launchSafely
            }
            completeRunningSessions(groupId)
            service.dataStoreManager.setManualFocusStateToInactive()
            soundPlayer.play(FocusModeSoundPlayer.Effect.FOCUS_COMPLETE)
        }
        notificationManager.stopTimer()
        updateSuspendedPackages(service)
    }

    private fun requestPhaseTransition(expectedEndTimeInMillis: Long) {
        if (phaseTransitionJob?.isActive == true) return
        phaseTransitionJob = blockerScope.launchSafely {
            val settings = service.dataStoreManager.settings.first()
            val (groupId, endTimeInMillis) = settings.activeManualFocusGroupId
            if (groupId == null || endTimeInMillis != expectedEndTimeInMillis) {
                return@launchSafely
            }

            if (settings.activePomodoroState.isActive) {
                val finishedPhase = settings.activePomodoroState.phase
                val updated = service.dataStoreManager
                    .advancePomodoroState(expectedEndTimeInMillis)
                    ?: return@launchSafely
                if (finishedPhase == PomodoroPhase.FOCUS) {
                    focusModeData = null
                    updateSuspendedPackages(service)
                    soundPlayer.play(
                        if (updated.activePomodoroState.isActive) {
                            FocusModeSoundPlayer.Effect.BREAK_STARTED
                        } else {
                            FocusModeSoundPlayer.Effect.POMODORO_COMPLETE
                        }
                    )
                    completeRunningSessions(groupId)
                } else {
                    soundPlayer.play(FocusModeSoundPlayer.Effect.FOCUS_RESUMED)
                }
            } else {
                turnOffFocusMode(groupId, expectedEndTimeInMillis)
            }
        }
    }

    /**
     * 周期锁（改版新增）：当前阶段的倒计时结束（或检测到已过期）时重新按墙上时钟评估阶段。
     * 锁定→放行、放行→锁定 的切换都由 applySettings 根据 [CycleLockLogic.phaseAt] 重算，不保存额外状态。
     */
    private fun requestCycleTransition() {
        blockerScope.launchSafely {
            val settings = service.dataStoreManager.settings.first()
            applySettings(settings)
        }
    }

    private suspend fun completeRunningSessions(groupId: String) = statsMutex.withLock {
        val statsDao = AppDatabase.getInstance(service).focusStatsDao()
        val runningSessions = statsDao.getRunningSessions().filter { it.groupId == groupId }
        for (session in runningSessions) {
            statsDao.update(
                session.copy(
                    status = 1,
                    actualEndTimeInMillis = session.estimatedEndTimeInMillis
                )
            )
        }
    }

    private suspend fun reconcileFocusStats(settings: Settings) = statsMutex.withLock {
        val pomodoro = settings.activePomodoroState
        val groupId = settings.activeManualFocusGroupId.first ?: return@withLock
        val endTimeInMillis = settings.activeManualFocusGroupId.second
        val statsDao = AppDatabase.getInstance(service).focusStatsDao()
        val runningForGroup = statsDao.getRunningSessions().filter { it.groupId == groupId }

        if (pomodoro.isActive && pomodoro.phase == PomodoroPhase.BREAK) {
            for (session in runningForGroup) {
                statsDao.update(
                    session.copy(
                        status = 1,
                        actualEndTimeInMillis = session.estimatedEndTimeInMillis
                    )
                )
            }
            return@withLock
        }

        if (runningForGroup.any { it.estimatedEndTimeInMillis == endTimeInMillis }) {
            return@withLock
        }
        val now = System.currentTimeMillis()
        // A session or Pomodoro round that has not ended yet was given more time, so it keeps going.
        val extended = runningForGroup.firstOrNull {
            it.estimatedEndTimeInMillis > now && it.estimatedEndTimeInMillis < endTimeInMillis
        }
        if (extended != null) {
            statsDao.update(extended.copy(estimatedEndTimeInMillis = endTimeInMillis))
            return@withLock
        }
        if (!pomodoro.isActive) return@withLock
        for (session in runningForGroup) {
            statsDao.update(session.stoppedAt(now))
        }
        statsDao.insert(
            FocusStatsEntity(
                groupId = groupId,
                startTimeInMillis = endTimeInMillis - pomodoro.currentPhaseDurationMs(),
                estimatedEndTimeInMillis = endTimeInMillis,
                actualEndTimeInMillis = 0L,
                status = 0,
                pomodoroCycleId = pomodoro.cycleId
            )
        )
    }

    private fun CoroutineScope.launchSafely(block: suspend () -> Unit): Job = launch {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Log.e("FocusMode", "Focus mode worker failed", t)
            crashLogger.logNonFatalError(Exception(t))
        }
    }

    fun doFocusModeCheck(event: AccessibilityEvent?) {
        val packageName = event?.let(service.webAppResolver::appPackageOf) ?: return
        if (packageName == service.packageName) return
        // 改版：不再在入口用 1 秒节流直接吞掉事件；被锁 App 第一次（或很快再次）打开时也要立即拦住，
        // 重复事件只在 blockAppNow 的调用处做短时间节流。

        var currentFocusModeData = focusModeData
        if (currentFocusModeData == null) {
            // 周期锁（改版）：放行窗口期间 focusModeData 为空。这里按墙上时钟做兜底：
            // 若放行窗口的倒计时没能把状态切回锁定（进程被杀、定时被延迟、系统时间跳变等），
            // 就在用户打开 App 的这一刻恢复锁定状态，并在本次事件里立即完成拦截。
            val cycleConfig = cycleLockConfig
            val lockedGroup = cycleLockGroup
            if (cycleConfig == null || lockedGroup == null) {
                // 改版：服务刚连接、或周期锁刚开启时 applySettings 可能还没跑完。
                // 异步把最新设置读出来应用一次（内部会在锁定阶段做前台兜底检查）。
                ensureCycleLockLoaded()
                return
            }
            val nowMs = System.currentTimeMillis()
            if (nowMs - lastCycleFallbackCheckMs >= 500L) {
                lastCycleFallbackCheckMs = nowMs
                val phase = CycleLockLogic.phaseAt(cycleConfig, nowMs)
                if (phase != null && phase.isLocked) {
                    // 先用内存里的配置恢复锁定数据，让下面的拦截逻辑立即生效；
                    // 挂起列表、倒计时通知等由异步的 applySettings 重新对齐。
                    focusKeywordsPatterns = keywordBlocker.compileKeywords(lockedGroup.keywords)
                    currentFocusModeData = ManualFocusModeData(lockedGroup, phase.phaseEnd, isCycleLock = true)
                    focusModeData = currentFocusModeData
                    requestCycleTransition()
                }
            }
            if (currentFocusModeData == null) return
        }
        if (currentFocusModeData.endTimeInMillis <= System.currentTimeMillis()) {
            if (currentFocusModeData.isCycleLock) {
                focusModeData = null
                requestCycleTransition()
            } else {
                requestPhaseTransition(currentFocusModeData.endTimeInMillis)
            }
            return
        }

        val isNewApp = lastPackage != packageName
        lastPackage = packageName
        // A blocked app can reopen itself on top of the warning without another app in between.
        if (isAppBlocked(currentFocusModeData.focusGroupData, packageName) &&
            (isNewApp || service.activeAppPackage() == packageName)
        ) {
            // 改版：新打开的被锁 App 立即拦；同一 App 的连续事件每 1 秒最多再动作一次。
            val nowMs = SystemClock.uptimeMillis()
            if (isNewApp || nowMs - lastBlockActionMs >= 1000L) {
                blockAppNow(packageName)
            }
            return
        }

        if (currentFocusModeData.focusGroupData.keywords.isNotEmpty() &&
            URL_BAR_ID_LIST.containsKey(packageName)) {

            val now = System.currentTimeMillis()
            // Throttle website checks to every 400ms within the same app to preserve performance
            if (now - lastWebsiteCheckTime > 400) {
                lastWebsiteCheckTime = now
                if (keywordBlocker.isFocusWebsiteBlocked(packageName, focusKeywordsPatterns, currentFocusModeData.focusGroupData.blockMode)) {
                    if (now - lastBlockTime > 1500) {
                        service.pressBack()
                        showBlockedScreen(packageName, isPressHome = false)
                        Log.d("focus mode","back pressed")
                        lastBlockTime = now
                    }
                }
            }
        }
    }

    /** 改版（测试版）：把被锁 App 请回桌面，并用无障碍悬浮窗展示拦截页（失败时回退到 WarningActivity）。 */
    private fun blockAppNow(packageName: String) {
        lastBlockActionMs = SystemClock.uptimeMillis()
        service.pressHome()
        showFocusBlockOverlay(packageName)
        Log.d("focus mode", "home pressed $packageName")
    }

    /** 改版（测试版）：优先用无障碍悬浮窗显示拦截页；显示失败时回退到原来的 WarningActivity。 */
    private fun showFocusBlockOverlay(packageName: String) {
        warningHandler.removeCallbacksAndMessages(null)
        warningHandler.post {
            try {
                service.blockLog.record(
                    BlockEventEntity.SOURCE_FOCUS,
                    packageName,
                    focusModeData?.focusGroupData?.groupName.orEmpty()
                )
                val shown = focusOverlay.show(
                    showStruggling = urgeSurfButtonEnabled,
                    onDismiss = { /* 已回桌面，直接收起拦截页即可 */ },
                    onStruggle = {
                        try {
                            service.startActivity(
                                Intent(Intent.ACTION_MAIN)
                                    .addCategory(Intent.CATEGORY_HOME)
                                    .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                            service.startActivity(
                                Intent(service, UrgeSurfActivity::class.java)
                                    .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    .putExtra(UrgeSurfActivity.EXTRA_PACKAGE_NAME, "")
                            )
                        } catch (e: Exception) {
                            crashLogger.logNonFatalError(e)
                        }
                    }
                )
                if (!shown) {
                    Log.e("FocusBlockOverlay", "overlay unavailable, falling back to WarningActivity")
                    launchWarningActivity(packageName, isPressHome = true)
                }
            } catch (t: Throwable) {
                crashLogger.logNonFatalError(Exception(t))
            }
        }
    }

    private fun hideFocusBlockOverlay() {
        if (!::service.isInitialized) return
        try {
            // applySettings 跑在 IO 线程，弹/收悬浮窗统一放到主线程执行。
            if (Looper.myLooper() == Looper.getMainLooper()) {
                focusOverlay.hide()
            } else {
                warningHandler.post {
                    try {
                        focusOverlay.hide()
                    } catch (_: Throwable) {
                    }
                }
            }
        } catch (t: Throwable) {
            Log.e("FocusBlockOverlay", "failed to hide focus block overlay", t)
        }
    }

    private fun launchWarningActivity(packageName: String, isPressHome: Boolean) {
        try {
            val intent = Intent(service, WarningActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK or
                    Intent.FLAG_ACTIVITY_NO_ANIMATION
                putExtra("mode", Constants.WARNING_SCREEN_MODE_FOCUS_MODE)
                putExtra("is_press_home", isPressHome)
                putExtra("warning_config", Gson().toJson(FOCUS_WARNING_CONFIG))
            }
            service.startActivity(intent)
        } catch (e: Exception) {
            crashLogger.logNonFatalError(e)
        }
    }

    /** 改版：服务启动或周期锁刚开启时设置可能还没读到内存，这里补一次异步加载。 */
    private fun ensureCycleLockLoaded() {
        val nowMs = SystemClock.uptimeMillis()
        if (nowMs - lastCycleLoadAttemptMs < 1000L) return
        lastCycleLoadAttemptMs = nowMs
        blockerScope.launchSafely {
            applySettings(service.dataStoreManager.settings.first())
        }
    }

    /** 改版：周期锁锁定阶段检查当前前台 App 是否属于被锁组，若是则立即拦下。 */
    private fun checkCycleLockForeground() {
        val data = focusModeData ?: return
        if (!data.isCycleLock || data.endTimeInMillis <= System.currentTimeMillis()) return
        try {
            val foreground = service.activeAppPackage() ?: return
            if (foreground == service.packageName) return
            if (!isAppBlocked(data.focusGroupData, foreground)) return
            val nowMs = SystemClock.uptimeMillis()
            if (nowMs - lastBlockActionMs < 500L) return
            lastPackage = ""
            blockAppNow(foreground)
        } catch (t: Throwable) {
            Log.e("FocusMode", "Cycle lock foreground check failed", t)
        }
    }

    private fun isAppBlocked(group: ManualFocusGroup, packageName: String): Boolean =
        when (group.blockMode) {
            FocusBlockMode.BLOCK_SELECTED -> group.packages.contains(packageName)
            FocusBlockMode.BLOCK_ALL_EXCEPT_SELECTED -> !group.packages.contains(packageName)
        } && !AntiUninstallBridge.isCommitmentLock(service, packageName)

    /**
     * Called when the user taps an app that [LauncherSuspender] paused.
     * Shows the focus screen and returns true when focus mode still blocks the app.
     */
    fun onSuspendedAppOpened(packageName: String): Boolean {
        val currentFocusModeData = focusModeData ?: return false
        if (currentFocusModeData.endTimeInMillis <= System.currentTimeMillis()) {
            // 周期锁的锁定阶段已到点结束：清掉过期数据并触发阶段重算（进入放行窗口）。
            if (currentFocusModeData.isCycleLock) {
                focusModeData = null
                requestCycleTransition()
            }
            return false
        }
        if (!isAppBlocked(currentFocusModeData.focusGroupData, packageName)) return false
        lastPackage = ""
        blockAppNow(packageName)
        return true
    }

    private fun showBlockedScreen(packageName: String, isPressHome: Boolean) {
        service.blockLog.record(
            BlockEventEntity.SOURCE_FOCUS,
            packageName,
            focusModeData?.focusGroupData?.groupName.orEmpty()
        )
        warningHandler.removeCallbacksAndMessages(null)
        warningHandler.postDelayed({
            launchWarningActivity(packageName, isPressHome)
        }, 100)
    }

    fun setupReceivers() {
        val filter = IntentFilter().apply {
            addAction(INTENT_ACTION_REFRESH_FOCUS_MODE)
            addAction(INTENT_ACTION_UNSUSPEND_ALL)
        }
        ContextCompat.registerReceiver(
            service, refreshReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    fun removeReceivers() {
        if (!::service.isInitialized) return
        service.unregisterReceiver(refreshReceiver)
    }

    fun setupFocusMode(service: BaseBlockingService) {
        if (service !is AppBlockerService) return
        this.service = service
        crashLogger = CrashLogger(service)
        keywordBlocker.setupBlocker(service, watchSettings = false)
        if (!this::notificationManager.isInitialized) {
            notificationManager = TimerNotification(service, TIMER_NOTIFICATION_ID)
        }
        if (!this::soundPlayer.isInitialized) {
            soundPlayer = FocusModeSoundPlayer(service)
        }

        // cache essential packages
        val essential = mutableSetOf("com.android.systemui")
        getDefaultLauncherPackageName(service.packageManager)?.let { essential.add(it) }
        getCurrentKeyboardPackageName(service)?.let { essential.add(it) }
        essentialPackages = essential

        Log.d("essential package", essentialPackages.toString())
        blockerScope.launchSafely {
            val db = AppDatabase.getInstance(service)
            val statsDao = db.focusStatsDao()
            val runningSessions = statsDao.getRunningSessions()
            for (session in runningSessions) {
                if (session.estimatedEndTimeInMillis < System.currentTimeMillis()) {
                     statsDao.update(session.copy(status = 1, actualEndTimeInMillis = session.estimatedEndTimeInMillis))
                }
            }
        }

        settingsJob?.cancel()
        settingsJob = blockerScope.launchSafely {
            service.dataStoreManager.settings.collectLatest { settings ->
                applySettings(settings)
            }
        }
    }

    /** 改版：BLOCK_ALL_EXCEPT_SELECTED 时确保系统必要包不被拦截。 */
    private fun withEssentialPackages(group: ManualFocusGroup): ManualFocusGroup {
        if (group.blockMode != FocusBlockMode.BLOCK_ALL_EXCEPT_SELECTED) return group
        val packagesCopy = HashSet(group.packages)
        packagesCopy.addAll(essentialPackages)
        return group.copy(packages = packagesCopy)
    }

    /**
     * Applies settings to in-memory state and updates suspended packages.
     * Must be called from a coroutine context.
     */
    private suspend fun applySettings(settings: Settings) {
        val now = System.currentTimeMillis()
        urgeSurfButtonEnabled = settings.urgeSurfConfig.isButtonEnabled

        // 周期锁（改版新增）：锁定阶段拦 App、放行阶段不拦；每个阶段结束靠倒计时通知回调重新评估。
        // 周期锁激活期间优先于普通手动专注；找不到专注组则视为失效，回落到原有逻辑。
        val cycleConfig = settings.activeCycleLock
        val cyclePhase = CycleLockLogic.phaseAt(cycleConfig, now)
        val cycleGroup = cycleConfig?.let { cfg -> settings.manualFocusGroups.find { it.groupId == cfg.groupId } }
        val activeCycleGroup = if (cyclePhase != null && cycleGroup != null) withEssentialPackages(cycleGroup) else null
        cycleLockConfig = if (activeCycleGroup != null) cycleConfig else null
        cycleLockGroup = activeCycleGroup
        if (cyclePhase != null && activeCycleGroup != null) {
            val effectiveCycleGroup = activeCycleGroup
            focusModeData = if (cyclePhase.isLocked) {
                ManualFocusModeData(effectiveCycleGroup, cyclePhase.phaseEnd, isCycleLock = true)
            } else {
                null
            }
            if (!cyclePhase.isLocked) {
                // 进入放行窗口：收起仍停留的拦截悬浮窗。
                hideFocusBlockOverlay()
            }
            if (cyclePhase.isLocked) {
                focusKeywordsPatterns = keywordBlocker.compileKeywords(effectiveCycleGroup.keywords)
            }
            withContext(Dispatchers.Main) {
                notificationManager.startTimer(
                    totalMillis = (cyclePhase.phaseEnd - now).coerceAtLeast(1L),
                    timerId = "cycle_lock_${cyclePhase.phaseEnd}",
                    title = service.getString(
                        if (cyclePhase.isLocked) {
                            R.string.notification_title_cycle_lock_locked
                        } else {
                            R.string.notification_title_cycle_lock_window
                        }
                    ),
                    onFinishCallback = {
                        requestCycleTransition()
                    }
                )
            }
            updateSuspendedPackages(service)
            // 刚切回锁定阶段时如果目标 App 正停在前台（例如放行窗口结束前一直开着），立刻请回桌面；
            // 再延迟复查一次，覆盖 App 刚启动、窗口还未切换完成的情况。
            if (cyclePhase.isLocked) {
                checkCycleLockForeground()
                warningHandler.removeCallbacks(cycleForegroundRecheck)
                warningHandler.postDelayed(cycleForegroundRecheck, 700L)
            }
            return
        }

        val (groupId, endTimeInMillis) = settings.activeManualFocusGroupId
        val currentFocusingGroup = settings.manualFocusGroups.find { it.groupId == groupId }
        if (groupId != null && currentFocusingGroup != null) {
            val remainingTimeInMillis = endTimeInMillis - System.currentTimeMillis()
            if (remainingTimeInMillis > 0) {
                val pomodoro = settings.activePomodoroState
                val isBreak = pomodoro.isActive && pomodoro.phase == PomodoroPhase.BREAK
                // Fix: copy the packages set instead of mutating the original data object
                val effectiveGroup = withEssentialPackages(currentFocusingGroup)
                focusModeData = if (isBreak) {
                    null
                } else {
                    ManualFocusModeData(effectiveGroup, endTimeInMillis)
                }
                if (!isBreak) {
                    focusKeywordsPatterns = keywordBlocker.compileKeywords(effectiveGroup.keywords)
                }

                try {
                    reconcileFocusStats(settings)
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    Log.e("FocusMode", "Failed to reconcile focus stats", t)
                    crashLogger.logNonFatalError(Exception(t))
                }

                withContext(Dispatchers.Main) {
                    notificationManager.startTimer(
                        totalMillis = (endTimeInMillis - System.currentTimeMillis())
                            .coerceAtLeast(1L),
                        timerId = "focus_mode_${pomodoro.phase}_$endTimeInMillis",
                        title = service.getString(
                            if (isBreak) {
                                R.string.notification_title_pomodoro_break
                            } else {
                                R.string.notification_title_focus_mode_on
                            }
                        ),
                        onFinishCallback = {
                            requestPhaseTransition(endTimeInMillis)
                        }
                    )
                }
            } else {
                focusModeData = null
                withContext(Dispatchers.Main) {
                    notificationManager.stopTimer()
                }
                requestPhaseTransition(endTimeInMillis)
            }
        } else {
            focusModeData = null
            withContext(Dispatchers.Main) {
                notificationManager.stopTimer()
            }
        }

        updateSuspendedPackages(service)
        if (focusModeData == null) {
            hideFocusBlockOverlay()
        }
    }

    fun onDestroy() {
        hideFocusBlockOverlay()
        warningHandler.removeCallbacksAndMessages(null)
        settingsJob?.cancel()
        phaseTransitionJob?.cancel()
        if (this::notificationManager.isInitialized) {
            notificationManager.release()
        }
        if (this::soundPlayer.isInitialized) {
            soundPlayer.release()
        }
        blockerScope.cancel()
    }

    private val refreshReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent == null) return
            when (intent.action) {
                INTENT_ACTION_REFRESH_FOCUS_MODE -> {
                    blockerScope.launchSafely {
                        val settings = service.dataStoreManager.settings.first()
                        applySettings(settings)
                    }
                }
                INTENT_ACTION_UNSUSPEND_ALL -> {
                    AppSuspendHelper.unsuspendAllApps(context ?: service)
                }
            }
        }
    }
}
