package shop.terramoor.github.io

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import shop.terramoor.github.io.settings.needsLegacyProviderNotice

class LegacyProviderUpgradeTest {
    @Test fun showsForTrackedAndUntrackedLegacyUpgrades() {
        assertTrue(needsLegacyProviderNotice(recordedMajor = 1, firstInstall = false))
        assertTrue(needsLegacyProviderNotice(recordedMajor = 0, firstInstall = false))
    }

    @Test fun skipsFreshInstallsAndAlreadyAcknowledgedUpgrades() {
        assertFalse(needsLegacyProviderNotice(recordedMajor = 0, firstInstall = true))
        assertFalse(needsLegacyProviderNotice(recordedMajor = 2, firstInstall = false))
    }
}
