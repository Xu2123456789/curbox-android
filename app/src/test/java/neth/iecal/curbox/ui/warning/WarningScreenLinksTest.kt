package neth.iecal.curbox.ui.warning

import neth.iecal.curbox.data.models.UrgeSurfConfig
import org.junit.Assert.assertEquals
import org.junit.Test

/** 悬浮窗拦截页与 WarningActivity 共用的破戒冲浪按钮决策测试。 */
class WarningScreenLinksTest {

    private val bothOn = UrgeSurfConfig(isButtonEnabled = true, isAutoOfferEnabled = true)
    private val buttonOff = UrgeSurfConfig(isButtonEnabled = false, isAutoOfferEnabled = true)
    private val autoOff = UrgeSurfConfig(isButtonEnabled = true, isAutoOfferEnabled = false)
    private val bothOff = UrgeSurfConfig(isButtonEnabled = false, isAutoOfferEnabled = false)

    @Test
    fun buttonSettingShowsTextButton() {
        assertEquals(UrgeSurfOffer.TEXT_BUTTON, WarningScreenLinks.urgeSurfOffer(bothOn, 0))
        assertEquals(UrgeSurfOffer.TEXT_BUTTON, WarningScreenLinks.urgeSurfOffer(autoOff, 5))
    }

    @Test
    fun bothSettingsOffHidesOffer() {
        assertEquals(UrgeSurfOffer.HIDDEN, WarningScreenLinks.urgeSurfOffer(bothOff, 0))
        assertEquals(UrgeSurfOffer.HIDDEN, WarningScreenLinks.urgeSurfOffer(bothOff, 99))
    }

    @Test
    fun repeatedUnlocksOfferMainButtonEvenWhenButtonOff() {
        val threshold = UrgeSurfConfig.AUTO_OFFER_UNLOCK_COUNT
        assertEquals(UrgeSurfOffer.HIDDEN, WarningScreenLinks.urgeSurfOffer(buttonOff, threshold - 1))
        assertEquals(UrgeSurfOffer.MAIN_BUTTON, WarningScreenLinks.urgeSurfOffer(buttonOff, threshold))
        assertEquals(UrgeSurfOffer.MAIN_BUTTON, WarningScreenLinks.urgeSurfOffer(bothOn, threshold))
    }

    @Test
    fun autoOfferOffIgnoresLongStreak() {
        assertEquals(UrgeSurfOffer.HIDDEN, WarningScreenLinks.urgeSurfOffer(bothOff, 10))
        assertEquals(UrgeSurfOffer.TEXT_BUTTON, WarningScreenLinks.urgeSurfOffer(autoOff, 10))
    }
}
