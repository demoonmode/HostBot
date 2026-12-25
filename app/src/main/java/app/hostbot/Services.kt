package app.hostbot

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import kotlin.concurrent.thread

class StopReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        Store.init(ctx)
        val id = intent.getLongExtra("id", 0L)
        if (id != 0L) Runner.stop(ctx, id)
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        Store.init(ctx)
        Scheduler.reschedule(ctx)
        if (Store.all().any { it.autostart } || Prefs.remoteEnabled(ctx)) {
            try {
                ctx.startForegroundService(Intent(ctx, ControlService::class.java).setAction(ControlService.ACTION_BOOT))
            } catch (_: Exception) {
            }
        }
    }
}

/** Termux reply to a command: start error, exit code, stdout/stderr. */
class TermuxResultReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        Store.init(ctx)
        val id = intent.getLongExtra("id", 0L)
        val label = intent.getStringExtra("label") ?: "bot"
        val r = intent.getBundleExtra("result")
        val stdout = r?.getString("stdout") ?: ""
        val stderr = r?.getString("stderr") ?: ""
        val exit = r?.getInt("exitCode", -1) ?: -1
        val errmsg = r?.getString("errmsg") ?: ""
        val failed = errmsg.isNotBlank() || (exit != 0 && exit != -1 && label == "bot")
        when (label) {
            "check" -> Termux.checkFile(ctx).writeText(if (errmsg.isNotBlank()) "ERR:" + Termux.explain(errmsg, stderr) else stdout)
            "browse" -> Termux.browseFile(ctx).writeText(if (errmsg.isNotBlank()) "ERR:" + Termux.explain(errmsg, stderr) else stdout)
            "analyze" -> Analyzer.resultFile(ctx).writeText(if (errmsg.isNotBlank()) "ERR:" + Termux.explain(errmsg, stderr) else stdout)
            "bot" -> if (failed && id != 0L) Store.appendLog(id, "[HostBot] ✗ Termux: ${Termux.explain(errmsg, stderr)}\n")
            "stop" -> if (errmsg.contains("allow-external-apps") && id != 0L)
                Store.appendLog(id, "[HostBot] ✗ Termux: ${Termux.explain(errmsg, stderr)}\n")
        }
    }
}

/**
 * Local HostBot server on 127.0.0.1.
 * Plugin endpoints need the key; Termux endpoints (t*) are authorised by the per-run token.
 *
 *   GET  /api/ping, /api/bots, /api/log/<id>
 *   POST /api/start/<id>[?stop_after=min], /api/stop/<id>, /api/toggle/<id>, /api/restart/<id>
 *   POST /api/keep/<id>?minutes=   — extend the stop timer of a bot started by a message
 *   POST /api/tlog/<id>?run=, /api/talive/<id>?run=, /api/texit/<id>?run=&code=   — from Termux
 *   POST /api/tin/<id>?run=   — long poll: text typed for the bot's input()
 */
class ControlService : Service() {
    companion object {
        const val ACTION_BOOT = "app.hostbot.BOOT"

        fun needed(ctx: Context) = Prefs.remoteEnabled(ctx) || Termux.anyActive()

        fun ensure(ctx: Context) {
            try {
                ctx.startForegroundService(Intent(ctx, ControlService::class.java))
            } catch (_: Exception) {
            }
        }

        fun sync(ctx: Context) {
            if (needed(ctx)) ensure(ctx) else ctx.stopService(Intent(ctx, ControlService::class.java))
        }
    }

    @Volatile
    private var server: ServerSocket? = null

    @Volatile
    private var watchdog = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Store.init(this)
        App.createChannels(this)
        val n = notification()
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(1, n)
        if (server == null) startServer()
        if (intent?.action == ACTION_BOOT) {
            thread(name = "hostbot-autostart") {
                Thread.sleep(5000) // give Termux time to wake up after boot
                for (b in Store.all().filter { it.autostart }) {
                    Runner.start(this, b.id)
                    Thread.sleep(3000)
                }
            }
        }
        if (!watchdog) {
            watchdog = true
            thread(name = "hostbot-watchdog") {
                Thread.sleep(90_000)
                while (true) {
                    Store.all().forEach { Termux.state(it.id) }
                    if (!needed(this)) {
                        watchdog = false
                        stopSelf(); break
                    }
                    Thread.sleep(20_000)
                }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        try {
            server?.close()
        } catch (_: Exception) {
        }
        server = null
        super.onDestroy()
    }

    private fun notification(): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val running = Store.all().count { Runner.isRunning(it.id) }
        return Notification.Builder(this, App.CH_CONTROL).basic(this)
            .setContentTitle("HostBot")
            .setContentText(if (running > 0) t("Связь с ботами в Termux", "Link to bots in Termux") else t("Пульт для плагина включён", "Plugin remote is on"))
            .setContentIntent(open)
            .build()
    }

    private fun startServer() {
        val ss = try {
            ServerSocket(Runner.PORT, 32, InetAddress.getByName("127.0.0.1"))
        } catch (e: Exception) {
            return
        }
        server = ss
        thread(name = "hostbot-http") {
            while (!ss.isClosed) {
                val sock = try {
                    ss.accept()
                } catch (e: Exception) {
                    break
                }
                thread { handle(sock) }
            }
        }
    }

    private class Req(val method: String, val path: String, val query: Map<String, String>,
                      val headers: Map<String, String>, val body: ByteArray)

    /** Byte-level HTTP parsing (body length is in bytes, logs can be in any language). */
    private fun read(s: Socket): Req? {
        val inp = BufferedInputStream(s.getInputStream())
        val head = ByteArrayOutputStream()
        var matched = 0
        val end = byteArrayOf(13, 10, 13, 10)
        while (matched < 4) {
            val b = inp.read()
            if (b < 0) return null
            head.write(b)
            matched = if (b.toByte() == end[matched]) matched + 1 else if (b == 13) 1 else 0
            if (head.size() > 16_384) return null
        }
        val lines = head.toString("UTF-8").split("\r\n")
        val first = lines[0].split(" ")
        if (first.size < 2) return null
        val headers = HashMap<String, String>()
        for (l in lines.drop(1)) {
            val i = l.indexOf(':')
            if (i > 0) headers[l.substring(0, i).trim().lowercase()] = l.substring(i + 1).trim()
        }
        val len = (headers["content-length"]?.toIntOrNull() ?: 0).coerceIn(0, 2_000_000)
        val body = ByteArray(len)
        var off = 0
        while (off < len) {
            val n = inp.read(body, off, len - off)
            if (n < 0) break
            off += n
        }
        val full = first[1]
        val query = HashMap<String, String>()
        full.substringAfter('?', "").split("&").filter { it.contains('=') }.forEach {
            query[URLDecoder.decode(it.substringBefore('='), "UTF-8")] = URLDecoder.decode(it.substringAfter('='), "UTF-8")
        }
        return Req(first[0], full.substringBefore('?'), query, headers, body)
    }

    private fun handle(sock: Socket) {
        sock.use { s ->
            s.soTimeout = 15_000
            try {
                val r = read(s) ?: return
                val key = r.headers["x-hostbot-key"] ?: r.query["key"] ?: ""
                val out = s.getOutputStream()
                val fromTermux = r.path.trim('/').split("/").getOrNull(1) in TERMUX_ROUTES
                if (!fromTermux && key != Prefs.key(this)) {
                    respond(out, 403, JSONObject().put("ok", false).put("error", t("Неверный ключ", "Wrong key")))
                    return
                }
                respond(out, 200, route(r))
            } catch (_: Exception) {
            }
        }
    }

    private val TERMUX_ROUTES = setOf("tlog", "talive", "texit", "tin")

    private fun route(r: Req): JSONObject {
        val seg = r.path.trim('/').split("/")
        if (seg.size < 2 || seg[0] != "api") return err(t("Нет такого метода", "No such method"))
        val id = seg.getOrNull(2)?.toLongOrNull() ?: 0L
        val run = r.query["run"] ?: ""
        return when (seg[1]) {
            "ping" -> JSONObject().put("ok", true).put("app", "HostBot").put("version", APP_VERSION)
            "bots" -> JSONObject().put("ok", true).put("bots", Runner.botsJson())
            "start", "stop", "toggle", "restart" -> {
                if (r.method != "POST") return err(t("Нужен POST", "POST required"))
                if (Store.get(id) == null) return err(t("Бот не найден", "Bot not found"))
                val wasRunning = Runner.isRunning(id)
                val e = when (seg[1]) {
                    "start" -> Runner.start(this, id)
                    "stop" -> {
                        Runner.stop(this, id); null
                    }
                    "restart" -> {
                        Runner.stop(this, id)
                        thread {
                            Thread.sleep(3500); Runner.start(this, id)
                        }
                        null
                    }
                    else -> Runner.toggle(this, id)
                }
                // started by the plugin with "stop after silence": the timer lives here, not in Telegram
                val stopAfter = r.query["stop_after"]?.toIntOrNull() ?: 0
                if (e == null && seg[1] == "start" && !wasRunning && stopAfter > 0) {
                    Scheduler.setStopAt(id, System.currentTimeMillis() + stopAfter * 60_000L)
                    Scheduler.reschedule(this)
                }
                if (e != null) err(Runner.human(e)).put("code", e)
                else JSONObject().put("ok", true).put("running", seg[1] == "restart" || Runner.isRunning(id))
            }
            "keep" -> {
                val minutes = r.query["minutes"]?.toIntOrNull() ?: 0
                val at = Scheduler.stopAt(id)
                // only bots that are already on a timer get extended; manually started bots stay on
                if (minutes > 0 && at > 0 && Runner.isRunning(id)) {
                    val until = System.currentTimeMillis() + minutes * 60_000L
                    if (until > at) {
                        Scheduler.setStopAt(id, until); Scheduler.reschedule(this)
                    }
                }
                JSONObject().put("ok", true).put("stop_at", Scheduler.stopAt(id))
            }
            "log" -> if (Store.get(id) == null) err(t("Бот не найден", "Bot not found"))
            else JSONObject().put("ok", true).put("log", Store.tailLog(id, 6000))
            "tlog" -> JSONObject().put("ok", Termux.onLog(id, run, String(r.body, Charsets.UTF_8)))
            "talive" -> JSONObject().put("ok", Termux.onAlive(id, run))
            "texit" -> JSONObject().put("ok", Termux.onExit(id, run, r.query["code"]?.toIntOrNull() ?: 0))
            "tin" -> Termux.takeInput(id, run, 20_000)?.let { JSONObject().put("ok", true).put("input", it) }
                ?: err("run")
            else -> err(t("Нет такого метода", "No such method"))
        }
    }

    private fun err(m: String) = JSONObject().put("ok", false).put("error", m)

    private fun respond(out: OutputStream, code: Int, body: JSONObject) {
        val bytes = body.toString().toByteArray(Charsets.UTF_8)
        val head = "HTTP/1.1 $code ${if (code == 200) "OK" else "Forbidden"}\r\n" +
            "Content-Type: application/json; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
        out.write(head.toByteArray(Charsets.UTF_8))
        out.write(bytes)
        out.flush()
    }
}
