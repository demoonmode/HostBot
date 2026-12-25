package app.hostbot

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import java.io.File
import java.util.Calendar
import kotlin.concurrent.thread

/**
 * Timer and schedule. One Android alarm for the nearest event (scheduled start or timed stop);
 * when it fires, run everything that is due and set the next one.
 */
object Scheduler {
    private const val SLACK = 30_000L        // events within the next 30 s run right away
    private const val PREF_LAST = "sched_last"

    fun stopAtFile(id: Long) = File(Store.dir(id), "stop_at")

    fun stopAt(id: Long): Long = try {
        stopAtFile(id).takeIf { it.exists() }?.readText()?.trim()?.toLong() ?: 0L
    } catch (e: Exception) {
        0L
    }

    fun setStopAt(id: Long, ts: Long) = stopAtFile(id).writeText(ts.toString())
    fun clearStopAt(id: Long) = stopAtFile(id).delete()

    /** Next start time of a schedule entry, not earlier than from. */
    fun nextStart(s: Sched, from: Long): Long? {
        if (!s.on) return null
        val c = Calendar.getInstance().apply {
            timeInMillis = from
            set(Calendar.HOUR_OF_DAY, s.hour); set(Calendar.MINUTE, s.minute)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        if (c.timeInMillis < from) c.add(Calendar.DAY_OF_YEAR, 1)
        repeat(8) {
            // Calendar: Sunday = 1 … Saturday = 7  →  bit: Mon = 0 … Sun = 6
            val bit = (c.get(Calendar.DAY_OF_WEEK) + 5) % 7
            if (s.days == 0 || (s.days shr bit) and 1 == 1) return c.timeInMillis
            c.add(Calendar.DAY_OF_YEAR, 1)
        }
        return null
    }

    fun nextStartForBot(b: Bot, from: Long = System.currentTimeMillis()): Long? =
        b.schedule.mapNotNull { nextStart(it, from) }.minOrNull()

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("hostbot", Context.MODE_PRIVATE)

    fun canExact(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 31 || ctx.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    private fun pending(ctx: Context) = PendingIntent.getBroadcast(
        ctx, 4242, Intent(ctx, ScheduleReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** Sets the alarm for the nearest event (or cancels it if there is none). */
    fun reschedule(ctx: Context) {
        val now = System.currentTimeMillis()
        val times = mutableListOf<Long>()
        for (b in Store.all()) {
            nextStartForBot(b, now + 1000)?.let { times += it }
            stopAt(b.id).takeIf { it > 0 }?.let { times += maxOf(it, now + 1000) }
        }
        val am = ctx.getSystemService(AlarmManager::class.java)
        val pi = pending(ctx)
        val next = times.minOrNull()
        if (next == null) {
            am.cancel(pi); return
        }
        if (prefs(ctx).getLong(PREF_LAST, 0L) == 0L) prefs(ctx).edit().putLong(PREF_LAST, now).apply()
        try {
            if (canExact(ctx)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi)
        } catch (e: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi)
        }
    }

    /** Runs everything that is due. */
    @Synchronized
    fun process(ctx: Context) {
        val now = System.currentTimeMillis()
        // look back up to a day: a late alarm (Doze) still starts a bot whose window is open
        val last = prefs(ctx).getLong(PREF_LAST, now - 60_000).coerceAtLeast(now - 86_400_000L)
        for (b in Store.all()) {
            // timed stop
            val stop = stopAt(b.id)
            if (stop in 1..(now + SLACK)) {
                clearStopAt(b.id)
                if (Runner.isRunning(b.id) || Termux.isLost(b.id)) {
                    Store.appendLog(b.id, t("[HostBot] ⏰ Выключаю по таймеру\n", "[HostBot] ⏰ Stopping on timer\n"))
                    Termux.stop(ctx, b.id)
                }
            }
            // scheduled start
            for (s in b.schedule) {
                // skip occurrences whose window is already over (phone was off), keep the open one
                var t = nextStart(s, last + 1) ?: continue
                while (t + s.minutes * 60_000L <= now) t = nextStart(s, t + 60_000L) ?: break
                if (t > now + SLACK) continue
                val until = t + s.minutes * 60_000L
                if (until <= now) continue
                if (Runner.isRunning(b.id)) {
                    // already running: extend if it's on a timer, leave alone if started manually
                    if (stopAt(b.id) > 0 && stopAt(b.id) < until) setStopAt(b.id, until)
                    continue
                }
                Store.appendLog(b.id, t("[HostBot] ⏰ Включаю по расписанию (${s.time}, на ${s.minutes} мин)\n", "[HostBot] ⏰ Starting on schedule (${s.time}, for ${s.minutes} min)\n"))
                val err = Runner.start(ctx, b.id)
                if (err == null) setStopAt(b.id, until)
                else Store.appendLog(b.id, t("[HostBot] ✗ По расписанию не включился: ${Runner.human(err)}\n", "[HostBot] ✗ Scheduled start failed: ${Runner.human(err)}\n"))
            }
        }
        prefs(ctx).edit().putLong(PREF_LAST, now + SLACK).apply()
        reschedule(ctx)
    }

    fun formatClock(ts: Long): String {
        val c = Calendar.getInstance().apply { timeInMillis = ts }
        return "%02d:%02d".format(c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))
    }

    fun formatTime(ts: Long): String {
        val c = Calendar.getInstance().apply { timeInMillis = ts }
        val today = Calendar.getInstance()
        val hm = "%02d:%02d".format(c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))
        val days = ((c.timeInMillis - today.apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis) / 86_400_000L).toInt()
        return when (days) {
            0 -> t("сегодня в $hm", "today at $hm")
            1 -> t("завтра в $hm", "tomorrow at $hm")
            else -> t("%02d.%02d в %s", "%02d.%02d at %s").format(c.get(Calendar.DAY_OF_MONTH), c.get(Calendar.MONTH) + 1, hm)
        }
    }

    private val DAY_NAMES get() = if (L.ru) listOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс") else listOf("Mo", "Tu", "We", "Th", "Fr", "Sa", "Su")

    fun daysText(days: Int): String = when (days) {
        0, 0b1111111 -> t("каждый день", "every day")
        0b0011111 -> t("по будням", "weekdays")
        0b1100000 -> t("по выходным", "weekends")
        else -> (0..6).filter { (days shr it) and 1 == 1 }.joinToString(", ") { DAY_NAMES[it] }
    }

    fun dayName(i: Int) = DAY_NAMES[i]
}

class ScheduleReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        Store.init(ctx)
        val pending = goAsync()
        thread {
            try {
                Scheduler.process(ctx)
            } finally {
                pending.finish()
            }
        }
    }
}
