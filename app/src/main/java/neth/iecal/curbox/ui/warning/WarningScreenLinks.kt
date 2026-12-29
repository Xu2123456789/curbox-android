package neth.iecal.curbox.ui.warning

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import neth.iecal.curbox.blockers.AppBlocker
import neth.iecal.curbox.data.models.UrgeSurfConfig
import kotlin.random.Random

/** How the "I'm struggling" offer should be shown, following WarningActivity.setupUrgeSurf(). */
enum class UrgeSurfOffer {
    /** The setting is off and the unlock streak is not high enough to offer help. */
    HIDDEN,

    /** A text button below the main action. */
    TEXT_BUTTON,

    /** A filled button above a softened main action, after repeated unlocks. */
    MAIN_BUTTON
}

/**
 * The parts of the warning screen that talk to the rest of the app: the urge-surf settings and
 * unlock streak, the warning-screen visibility broadcast AppBlocker listens to, and the attention
 * vibration. Both WarningActivity and the accessibility overlay use this so the two warning
 * screens follow the same settings and state instead of each keeping its own copy.
 */
object WarningScreenLinks {
    private const val URGE_SURF_PREFS = "urge_surf"
    private const val KEY_UNLOCK_STREAK = "unlock_streak"
    private const val KEY_RECENT_UNLOCKS = "recent_unlocks"

    /** Unlocks in a row without the user backing out. Strong cravings show up as long streaks. */
    fun unlockStreak(context: Context): Int =
        context.getSharedPreferences(URGE_SURF_PREFS, Context.MODE_PRIVATE)
            .getInt(KEY_UNLOCK_STREAK, 0)

    fun resetUnlockStreak(context: Context) {
        context.getSharedPreferences(URGE_SURF_PREFS, Context.MODE_PRIVATE).edit()
            .putInt(KEY_UNLOCK_STREAK, 0)
            .putInt(KEY_RECENT_UNLOCKS, 0)
            .apply()
    }

    /** Same rules as the warning screen: repeated unlocks override the button switch. */
    fun urgeSurfOffer(config: UrgeSurfConfig, unlockStreak: Int): UrgeSurfOffer {
        val isRepeated = config.isAutoOfferEnabled &&
            unlockStreak >= UrgeSurfConfig.AUTO_OFFER_UNLOCK_COUNT
        return when {
            isRepeated -> UrgeSurfOffer.MAIN_BUTTON
            config.isButtonEnabled -> UrgeSurfOffer.TEXT_BUTTON
            else -> UrgeSurfOffer.HIDDEN
        }
    }

    /** Tells AppBlocker whether a warning screen is up, so it treats Curbox windows as the warning. */
    fun sendWarningScreenVisibility(context: Context, isVisible: Boolean) {
        context.sendBroadcast(
            Intent(AppBlocker.INTENT_ACTION_WARNING_SCREEN_VISIBILITY)
                .setPackage(context.packageName)
                .putExtra(AppBlocker.EXTRA_WARNING_SCREEN_VISIBLE, isVisible)
        )
    }

    /** Leaves the blocked app first so it is not waiting behind the urge-surf exercise. */
    fun homeIntent(): Intent =
        Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_HOME)
            .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun urgeSurfIntent(context: Context, mode: Int, launchPackage: String?): Intent {
        val blockedPackage = if (mode == neth.iecal.curbox.Constants.WARNING_SCREEN_MODE_APP_BLOCKER) {
            launchPackage ?: ""
        } else {
            ""
        }
        return Intent(context, neth.iecal.curbox.ui.activity.UrgeSurfActivity::class.java)
            .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(
                neth.iecal.curbox.ui.activity.UrgeSurfActivity.EXTRA_PACKAGE_NAME,
                blockedPackage
            )
    }

    /**
     * Jagged rhythm prevents habituation and breaks the habit loop.
     * Returns the vibrator so the caller can cancel it when the warning closes.
     */
    fun startJaggedVibration(context: Context, durationMillis: Long): Vibrator? {
        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vibratorManager =
                context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
            vibratorManager.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        }
        if (!vibrator.hasVibrator()) return vibrator

        val patternList = mutableListOf<Long>()
        patternList.add(0L)
        var elapsedTime = 0L
        while (elapsedTime < durationMillis) {
            val vibrateDuration = Random.nextLong(40, 250)
            val pauseDuration = Random.nextLong(40, 150)
            if (elapsedTime + vibrateDuration >= durationMillis) {
                patternList.add(durationMillis - elapsedTime)
                break
            }
            patternList.add(vibrateDuration)
            elapsedTime += vibrateDuration
            if (elapsedTime + pauseDuration >= durationMillis) {
                patternList.add(durationMillis - elapsedTime)
                break
            }
            patternList.add(pauseDuration)
            elapsedTime += pauseDuration
        }
        vibrator.vibrate(VibrationEffect.createWaveform(patternList.toLongArray(), -1))
        return vibrator
    }
}
