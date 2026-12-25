package app.hostbot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class SchedulerTest {
    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int) = Calendar.getInstance().apply {
        clear(); set(y, mo - 1, d, h, mi, 0)
    }.timeInMillis

    init { TimeZone.setDefault(TimeZone.getTimeZone("Europe/Madrid")) }

    @Test fun everyDay() {
        // Friday 2026-12-25 05:40 → today 11:59
        assertEquals(at(2026, 12, 25, 11, 59), Scheduler.nextStart(Sched("11:59", 6), at(2026, 12, 25, 5, 40)))
        // already passed → tomorrow
        assertEquals(at(2026, 12, 26, 11, 59), Scheduler.nextStart(Sched("11:59", 6), at(2026, 12, 25, 12, 0)))
    }

    @Test fun weekdays() {
        // weekdays, Friday evening → Monday 28.12
        assertEquals(at(2026, 12, 28, 9, 0), Scheduler.nextStart(Sched("09:00", 6, 0b0011111), at(2026, 12, 25, 10, 0)))
        // weekends, Friday → Saturday
        assertEquals(at(2026, 12, 26, 9, 0), Scheduler.nextStart(Sched("09:00", 6, 0b1100000), at(2026, 12, 25, 10, 0)))
        // Sunday only
        assertEquals(at(2026, 12, 27, 9, 0), Scheduler.nextStart(Sched("09:00", 6, 0b1000000), at(2026, 12, 25, 10, 0)))
    }

    @Test fun disabled() {
        assertNull(Scheduler.nextStart(Sched("09:00", 6, 0, on = false), at(2026, 12, 25, 10, 0)))
    }

    @Test fun exactMinute() {
        assertEquals(at(2026, 12, 25, 11, 59), Scheduler.nextStart(Sched("11:59", 6), at(2026, 12, 25, 11, 59)))
    }
}
