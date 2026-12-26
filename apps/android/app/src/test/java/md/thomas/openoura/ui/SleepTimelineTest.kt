package md.thomas.openoura.ui

import md.thomas.openoura.data.NightRow
import md.thomas.openoura.data.NightSeries
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SleepTimelineTest {
    @Test
    fun formats12HourClockLabels() {
        assertEquals("12:00 AM", formatClock12h(0))
        assertEquals("6:50 AM", formatClock12h(410))
        assertEquals("12:00 PM", formatClock12h(720))
        assertEquals("10:45 PM", formatClock12h(1365))
        assertEquals("10:45 PM", formatHm12h("22:45"))
        assertEquals("6:50 AM", formatHm12h("06:50"))
        assertEquals("—", formatHm12h(null))
    }

    @Test
    fun mapsDayTimelineAnchoredAt6Pm() {
        assertEquals(0f, dayTimelineFraction(18 * 60), 0.0001f)
        assertEquals(0.25f, dayTimelineFraction(0), 0.0001f)
        assertEquals(0.5f, dayTimelineFraction(6 * 60), 0.0001f)

        val night = NightRow(start = "22:30", end = "06:30")
        val span = computeDaySleepSpan(night)
        assertNotNull(span)
        assertEquals(4.5f / 24f, span!!.startFrac, 0.001f)
        assertEquals(12.5f / 24f, span.endFrac, 0.001f)
        assertTrue(span.endFrac > span.startFrac)
        assertEquals("10:30 PM", span.bedtimeLabel)
        assertEquals("6:30 AM", span.wakeLabel)
    }

    @Test
    fun buildsHourlySleepBucketsWithStagesAndHr() {
        val stages = List(60) { idx ->
            when {
                idx < 20 -> 1
                idx < 45 -> 2
                else -> 3
            }
        }
        val hr = List(30) { 55.0 + (it % 5) }
        val night = NightRow(
            start = "22:30",
            end = "06:15",
            stages = stages,
            series = NightSeries(hr = hr),
        )
        val buckets = buildHourlySleepBuckets(night)
        assertEquals(9, buckets.size)
        assertEquals(30.0, buckets.first().totalMin, 0.01)
        assertEquals(60.0, buckets[1].totalMin, 0.01)
        assertEquals(15.0, buckets.last().totalMin, 0.01)
        assertEquals(465.0, buckets.sumOf { it.totalMin }, 0.01)
        assertNotNull(buckets[1].avgHr)
    }
}
