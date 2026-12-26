package md.thomas.openoura.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdaterTest {
    @Test
    fun normalizesVersionStrings() {
        assertEquals(listOf(0, 2, 0), AppUpdater.normalizeVersion("v0.2.0"))
        assertEquals(listOf(0, 2, 0), AppUpdater.normalizeVersion("0.2.0-lite"))
        assertEquals(listOf(1, 0, 3), AppUpdater.normalizeVersion("V1.0.3-beta"))
    }

    @Test
    fun comparesVersionsCorrectly() {
        assertTrue(AppUpdater.isNewerVersion("v0.2.1", "0.2.0-lite"))
        assertFalse(AppUpdater.isNewerVersion("v0.2.0", "0.2.0-lite"))
        assertFalse(AppUpdater.isNewerVersion("v0.1.9", "0.2.0-lite"))
        assertTrue(AppUpdater.isNewerVersion("v1.0.0", "0.9.9-lite"))
    }
}
