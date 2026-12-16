package fi.jommi.rivi

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserRecoveryPolicyTest {
    private val browser = BrowserRecoveryPolicy.PACKAGE

    @Test fun browserAndDelegatingShortcutsOnly() {
        for (app in listOf(browser, "dev.zane.pretttv.sevenmovies", "dev.zane.pretttv.globetv")) {
            assertTrue(BrowserRecoveryPolicy.isBrowserEntry(app))
        }
        for (app in listOf("", "TV Bro", "$browser.clone", "dev.zane.pretttv", "com.netflix.ninja")) {
            assertFalse(BrowserRecoveryPolicy.isBrowserEntry(app))
        }
    }

    private fun allows(
        target: String = browser,
        actual: String = browser,
        activity: String = BrowserRecoveryPolicy.ACTIVITY,
        affinity: String? = browser,
        enabled: Boolean = true,
        focused: Boolean = true,
        busy: Boolean = false,
    ) = BrowserRecoveryPolicy.allowsWindowReset(target,actual,activity,affinity,enabled,focused,busy)

    @Test fun exactEnabledTaskRequired() {
        assertTrue(allows())
        assertFalse(allows(target = "dev.zane.pretttv.globetv"))
        assertFalse(allows(target = "dev.zane.pretttv.sevenmovies"))
        assertFalse(allows(actual = "$browser.other"))
        assertFalse(allows(activity = "$browser.activity.IncognitoModeMainActivity"))
        assertFalse(allows(affinity = null))
        assertFalse(allows(affinity = "dev.zane.pretttv"))
        assertFalse(allows(enabled = false))
    }

    @Test fun doNotStartAfterFocusLossOrDuringRecovery() {
        assertFalse(allows(focused = false))
        assertFalse(allows(busy = true))
    }
}
