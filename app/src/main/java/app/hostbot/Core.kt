package app.hostbot

import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.SecureRandom

const val APP_VERSION = "2.4"
const val CHANNEL_URL = "https://t.me/fundown"
const val AUTHOR = "FunDown"

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Store.init(this)
        createChannels(this)
    }

    companion object {
        const val CH_CONTROL = "control"

        fun createChannels(ctx: Context) {
            ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CH_CONTROL, t("Служба HostBot", "HostBot service"), NotificationManager.IMPORTANCE_MIN)
            )
        }
    }
}

/** One schedule entry: start at time (HH:MM) for minutes; days = bits Mon..Sun (0 = every day). */
data class Sched(var time: String, var minutes: Int, var days: Int = 0, var on: Boolean = true) {
    val hour get() = time.substringBefore(':').toIntOrNull() ?: 0
    val minute get() = time.substringAfter(':').toIntOrNull() ?: 0

    fun toJson(): JSONObject = JSONObject().put("time", time).put("minutes", minutes).put("days", days).put("on", on)

    companion object {
        fun fromJson(j: JSONObject) = Sched(j.optString("time", "12:00"), j.optInt("minutes", 6), j.optInt("days", 0), j.optBoolean("on", true))
    }
}

data class Bot(
    val id: Long,
    var name: String,
    var username: String,
    var token: String,
    var script: String = "",
    var libs: String = "",
    var autostart: Boolean = false,
    var schedule: MutableList<Sched> = mutableListOf(),
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("username", username).put("token", token)
        .put("script", script).put("libs", libs).put("autostart", autostart)
        .put("schedule", JSONArray().apply { schedule.forEach { put(it.toJson()) } })

    companion object {
        fun fromJson(j: JSONObject) = Bot(
            j.getLong("id"), j.optString("name"), j.optString("username"), j.optString("token"),
            j.optString("script"), j.optString("libs"), j.optBoolean("autostart", false),
            j.optJSONArray("schedule")?.let { a -> MutableList(a.length()) { Sched.fromJson(a.getJSONObject(it)) } } ?: mutableListOf(),
        )
    }
}

/** files/bots/<id>/: bot.json, code/, log.txt, avatar.jpg, termux.* */
object Store {
    lateinit var root: File

    fun init(ctx: Context) {
        root = File(ctx.filesDir, "bots").apply { mkdirs() }
    }

    fun dir(id: Long) = File(root, id.toString())
    fun codeDir(id: Long) = File(dir(id), "code").apply { mkdirs() }
    fun logFile(id: Long) = File(dir(id), "log.txt")
    fun avatar(id: Long) = File(dir(id), "avatar.jpg")

    fun all(): List<Bot> = (root.listFiles() ?: emptyArray()).mapNotNull { load(it) }.sortedBy { it.name.lowercase() }

    fun get(id: Long): Bot? = load(dir(id))

    private fun load(d: File): Bot? = try {
        Bot.fromJson(JSONObject(File(d, "bot.json").readText()))
    } catch (e: Exception) {
        null
    }

    @Synchronized
    fun save(b: Bot) {
        dir(b.id).mkdirs()
        val tmp = File(dir(b.id), "bot.json.tmp")
        tmp.writeText(b.toJson().toString(2))
        tmp.renameTo(File(dir(b.id), "bot.json"))
    }

    fun delete(id: Long) {
        dir(id).deleteRecursively()
    }

    fun codeFiles(id: Long): List<File> =
        (codeDir(id).listFiles() ?: emptyArray()).filter { it.isFile }.sortedBy { it.name.lowercase() }

    @Synchronized
    fun appendLog(id: Long, text: String) {
        try {
            val f = logFile(id)
            if (f.length() > 1_000_000) {
                val keep = tailLog(id, 300_000)
                f.writeText(t("[HostBot] ...лог подрезан...\n$keep", "[HostBot] ...log trimmed...\n$keep"))
            }
            f.appendText(text)
        } catch (_: Exception) {
        }
    }

    fun tailLog(id: Long, maxBytes: Int = 60_000): String {
        val f = logFile(id)
        if (!f.exists()) return ""
        return try {
            RandomAccessFile(f, "r").use { raf ->
                val len = raf.length()
                val start = maxOf(0L, len - maxBytes)
                raf.seek(start)
                val buf = ByteArray((len - start).toInt())
                raf.readFully(buf)
                var s = String(buf, Charsets.UTF_8)
                if (start > 0) s = s.substringAfter('\n', s)
                s
            }
        } catch (e: Exception) {
            ""
        }
    }
}

object Prefs {
    private fun sp(ctx: Context): SharedPreferences = ctx.getSharedPreferences("hostbot", Context.MODE_PRIVATE)

    fun remoteEnabled(ctx: Context) = sp(ctx).getBoolean("remote", false)
    fun setRemoteEnabled(ctx: Context, v: Boolean) = sp(ctx).edit().putBoolean("remote", v).apply()

    fun key(ctx: Context): String = sp(ctx).getString("key", null) ?: resetKey(ctx)

    fun resetKey(ctx: Context): String {
        val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789"
        val r = SecureRandom()
        val k = (1..20).map { alphabet[r.nextInt(alphabet.length)] }.joinToString("")
        sp(ctx).edit().putString("key", k).apply()
        return k
    }
}

/** Remote: all bots run in Termux, HostBot starts and stops them. */
object Runner {
    const val PORT = 47321

    const val E_TERMUX_MISSING = "E:TERMUX_MISSING"
    const val E_TERMUX_PERMISSION = "E:TERMUX_PERMISSION"

    data class RunState(val since: Long, val starting: Boolean)

    fun state(id: Long): RunState? = Termux.state(id)
    fun isRunning(id: Long) = state(id) != null

    /** null = sent to Termux, otherwise an E:* code or error text. */
    @Synchronized
    fun start(ctx: Context, id: Long): String? {
        if (isRunning(id)) return null
        val bot = Store.get(id) ?: return t("Бот не найден", "Bot not found")
        if (bot.script.isBlank() || !File(Store.codeDir(id), bot.script).exists()) return t("Сначала прикрепи .py файл", "Attach a .py file first")
        Termux.clearInput(id)
        val fix = TokenFix.scan(bot)
        if (fix.needsFix) {
            val where = fix.hits.joinToString(", ") { "${it.file.name}:${it.line}" }
            Store.appendLog(id, t("[HostBot] ⚠ В коде вместо токена этого бота заглушка или старый токен ($where). Нажми «Анализ бота» → «Починить токен»\n",
                "[HostBot] ⚠ The code has a placeholder or an old token instead of this bot's token ($where). Tap “Analyze bot” → “Fix token”\n"))
        }
        return Termux.start(ctx, bot)
    }

    @Synchronized
    fun stop(ctx: Context, id: Long) {
        if (isRunning(id) || Termux.isLost(id)) Termux.stop(ctx, id)
        if (Scheduler.stopAt(id) > 0) {
            Scheduler.clearStopAt(id); Scheduler.reschedule(ctx)
        }
    }

    fun toggle(ctx: Context, id: Long): String? = if (isRunning(id)) {
        stop(ctx, id); null
    } else start(ctx, id)

    fun human(code: String): String = when (code) {
        E_TERMUX_MISSING -> t("Termux не установлен. Открой HostBot, чтобы скачать его", "Termux is not installed. Open HostBot to download it")
        E_TERMUX_PERMISSION -> t("HostBot не может управлять Termux. Открой HostBot и разреши", "HostBot can't control Termux. Open HostBot and allow it")
        else -> code
    }

    fun botsJson(): JSONArray {
        val arr = JSONArray()
        for (b in Store.all()) {
            val st = state(b.id)
            arr.put(
                JSONObject()
                    .put("id", b.id).put("name", b.name).put("username", b.username)
                    .put("script", b.script).put("running", st != null).put("starting", st?.starting == true)
                    .put("since", st?.since ?: 0).put("autostart", b.autostart).put("mode", "termux")
                    .put("lost", Termux.isLost(b.id)).put("problem", "")
                    .put("stop_at", if (st != null) Scheduler.stopAt(b.id) else 0L)
                    .put("next_start", Scheduler.nextStartForBot(b) ?: 0L)
                    .put("schedule", JSONArray().apply { b.schedule.filter { it.on }.forEach { put("${it.time}/${it.minutes}") } })
            )
        }
        return arr
    }
}

object Tg {
    class TgError(msg: String) : Exception(msg)

    private fun get(url: String): JSONObject {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 20_000
        try {
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            val body = stream?.bufferedReader()?.readText() ?: ""
            val j = try {
                JSONObject(body)
            } catch (e: Exception) {
                throw TgError(t("Telegram ответил непонятно (HTTP $code)", "Unexpected answer from Telegram (HTTP $code)"))
            }
            if (!j.optBoolean("ok")) {
                throw TgError(if (code == 401 || code == 404) t("Неверный токен", "Wrong token") else j.optString("description", t("Ошибка", "Error")))
            }
            return j
        } finally {
            c.disconnect()
        }
    }

    /** Bot token format: digits, colon, 30+ url-safe chars. Checked before it goes into a URL. */
    val TOKEN_RE = Regex("^\\d{5,12}:[A-Za-z0-9_-]{30,}$")

    fun getMe(token: String): Bot {
        if (!TOKEN_RE.matches(token)) throw TgError(t("Это не похоже на токен", "This doesn't look like a token"))
        val r = get("https://api.telegram.org/bot$token/getMe").getJSONObject("result")
        if (!r.optBoolean("is_bot")) throw TgError(t("Это не бот", "This is not a bot"))
        return Bot(r.getLong("id"), r.optString("first_name"), r.optString("username"), token)
    }

    fun downloadAvatar(token: String, userId: Long, dest: File) {
        try {
            val photos = get("https://api.telegram.org/bot$token/getUserProfilePhotos?user_id=$userId&limit=1")
                .getJSONObject("result").getJSONArray("photos")
            if (photos.length() == 0) return
            val sizes = photos.getJSONArray(0)
            var pick = sizes.getJSONObject(0)
            for (i in 0 until sizes.length()) {
                val s = sizes.getJSONObject(i)
                if (s.optInt("width") <= 320) pick = s
            }
            val fileId = URLEncoder.encode(pick.getString("file_id"), "UTF-8")
            val path = get("https://api.telegram.org/bot$token/getFile?file_id=$fileId")
                .getJSONObject("result").getString("file_path")
            val c = URL("https://api.telegram.org/file/bot$token/$path").openConnection() as HttpURLConnection
            c.connectTimeout = 15_000
            c.readTimeout = 20_000
            try {
                val tmp = File(dest.path + ".tmp")
                c.inputStream.use { inp -> tmp.outputStream().use { inp.copyTo(it) } }
                tmp.renameTo(dest) // never leave a half-written avatar
            } finally {
                c.disconnect()
            }
        } catch (_: Exception) {
        }
    }
}

/** Only the small icon on the left: no large icon, so nothing is drawn on the right. */
@Suppress("UNUSED_PARAMETER")
fun Notification.Builder.basic(ctx: Context): Notification.Builder =
    setSmallIcon(R.drawable.ic_stat).setColor(0xFFD6241C.toInt()).setOngoing(true).setShowWhen(false)
