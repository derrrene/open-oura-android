package md.thomas.openoura.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class UnitsTest {
    @Test
    fun formatsDistancesInMilesAndFeet() {
        assertEquals("—", fmtMiles(null))
        assertEquals("328 ft", fmtMiles(100.0))
        assertEquals("1.00 mi", fmtMiles(1609.344))
        assertEquals("12.4 mi", fmtMiles(20_000.0))
    }

    @Test
    fun convertsHeightBetweenMetersAndFeetInches() {
        assertEquals(5 to 10, metersToFeetInches(1.778))
        assertEquals(1.778, feetInchesToMeters(5.0, 10.0), 0.001)
    }

    @Test
    fun convertsWeightBetweenKilogramsAndPounds() {
        assertEquals(165, kgToPounds(75.0))
        assertEquals(74.84, poundsToKg(165.0), 0.05)
    }
}
