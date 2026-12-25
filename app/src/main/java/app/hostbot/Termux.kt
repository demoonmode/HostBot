package app.hostbot

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.util.Base64
import java.io.File
import java.security.SecureRandom
import kotlin.concurrent.thread

/**
 * Termux bridge. Commands go through RUN_COMMAND, bot files through the command's stdin,
 * and wrap.py in Termux sends the log, heartbeat and exit code to the local HostBot server.
 */
object Termux {
    const val PKG = "com.termux"
    const val PERMISSION = "com.termux.permission.RUN_COMMAND"
    const val FDROID = "https://f-droid.org/packages/com.termux/"
    const val GITHUB = "https://github.com/termux/termux-app/releases/latest"
    const val ACTION_RESULT = "app.hostbot.TERMUX_RESULT"

    /** One-time Termux setup: allow HostBot first, then a full upgrade and Python. */
    val SETUP_COMMAND get() =
        "mkdir -p ~/.termux; sed -i '/^allow-external-apps/d' ~/.termux/termux.properties 2>/dev/null; " +
            "echo 'allow-external-apps=true' >> ~/.termux/termux.properties; termux-reload-settings; " +
            "yes | pkg upgrade -y -o Dpkg::Options::=--force-confnew; pkg install -y python python-pip ffmpeg nodejs; " +
            "echo; echo '" + t("Готово! Возвращайся в HostBot", "Done! Go back to HostBot") + "'"

    /** For bots that need to compile libraries (optional, ~1 GB). */
    const val EXTRA_COMMAND = "pkg install -y clang rust binutils make pkg-config"

    private const val CHECK_SCRIPT =
        "echo HB_OK\n" +
            "if command -v python >/dev/null 2>&1; then echo \"python=ok=$(python --version 2>&1)\"; else echo 'python=no='; fi\n" +
            "if python -m pip --version >/dev/null 2>&1; then echo 'pip=ok='; else echo 'pip=broken=pkg reinstall -y python-pip'; fi\n" +
            "if ffmpeg -version >/dev/null 2>&1; then echo 'ffmpeg=ok='; elif command -v ffmpeg >/dev/null 2>&1; then echo 'ffmpeg=broken=pkg upgrade -y'; else echo 'ffmpeg=no='; fi\n" +
            "if command -v node >/dev/null 2>&1; then echo \"nodejs=ok=$(node --version)\"; else echo 'nodejs=no='; fi\n" +
            "if grep -q '^allow-external-apps *= *true' ~/.termux/termux.properties 2>/dev/null; then echo 'allow-external-apps=ok='; else echo 'allow-external-apps=no='; fi\n"

    /**
     * Writes the attached files (stdin: "name<TAB>base64") into the bot folder. A file is written only when
     * it is new or was replaced in the app, so a database or session the bot has changed is not rolled back.
     */
    internal const val WRITE_FILES =
        "mkdir -p \"@S@\"\n" +
            "while IFS=\$'\\t' read -r n data; do\n" +
            "  [ -n \"\$n\" ] || continue\n" +
            "  h=\$(printf '%s' \"\$data\" | sha256sum | cut -c1-64)\n" +
            "  if [ -e \"@D@/\$n\" ]; then\n" +
            "    old=\$(cat \"@S@/\$n\" 2>/dev/null)\n" +
            "    [ \"\$old\" = \"\$h\" ] && continue\n" +
            // no record yet (bot started by an older HostBot): keep the data the bot already has
            "    if [ -z \"\$old\" ]; then case \"\$n\" in *.db|*.sqlite|*.sqlite3|*.session) printf '%s' \"\$h\" > \"@S@/\$n\"; continue;; esac; fi\n" +
            "  fi\n" +
            "  printf '%s' \"\$data\" | base64 -d > \"@D@/\$n\" && printf '%s' \"\$h\" > \"@S@/\$n\"\n" +
            "done"

    private val random = SecureRandom()

    private const val NO_ANSWER_MS = 60_000L
    private const val ALIVE_MS = 45_000L
    private const val MAX_FILE = 300_000L
    private const val MAX_TOTAL = 600_000L

    fun installed(ctx: Context): Boolean = try {
        ctx.packageManager.getPackageInfo(PKG, 0); true
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }

    fun hasPermission(ctx: Context) = ctx.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED
    fun ready(ctx: Context) = installed(ctx) && hasPermission(ctx)

    fun openApp(ctx: Context) {
        ctx.packageManager.getLaunchIntentForPackage(PKG)?.let { ctx.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    fun openLink(ctx: Context, url: String) {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun runFile(id: Long) = File(Store.dir(id), "termux.run")
    private fun aliveFile(id: Long) = File(Store.dir(id), "termux.alive")
    private fun lostFile(id: Long) = File(Store.dir(id), "termux.lost")

    fun token(id: Long): String? = try {
        runFile(id).takeIf { it.exists() }?.readText()?.trim()?.split(" ")?.getOrNull(0)
    } catch (e: Exception) {
        null
    }

    private fun since(id: Long): Long = try {
        runFile(id).readText().trim().split(" ").getOrNull(1)?.toLongOrNull() ?: 0L
    } catch (e: Exception) {
        0L
    }

    fun anyActive(): Boolean = Store.all().any { runFile(it.id).exists() }

    /** Link lost, but the bot may still be alive in Termux. */
    fun isLost(id: Long) = runFile(id).exists() && lostFile(id).exists()

    fun state(id: Long): Runner.RunState? {
        if (!runFile(id).exists()) return null
        val since = since(id)
        val now = System.currentTimeMillis()
        val alive = aliveFile(id).let { if (it.exists()) it.lastModified() else 0L }
        if (alive >= since && now - alive < ALIVE_MS) return Runner.RunState(since, false)
        if (alive < since && now - since < NO_ANSWER_MS) return Runner.RunState(since, true)
        if (alive < since) {
            runFile(id).delete()
            Store.appendLog(id, t("[HostBot] ✗ Termux не ответил. Нажми «Настройки → Проверить Termux» — там видно, что не так\n", "[HostBot] ✗ Termux didn't answer. Open “Settings → Check Termux” to see what's wrong\n"))
            return null
        }
        if (!lostFile(id).exists()) {
            lostFile(id).writeText(now.toString())
            Store.appendLog(id, t("[HostBot] ⚠ Нет связи с ботом в Termux. Похоже, Android усыпил Termux — ", "[HostBot] ⚠ Lost the link to the bot in Termux. Android probably put Termux to sleep — ") +
                t("отключи для Termux экономию батареи\n", "turn off battery saving for Termux\n"))
        }
        return null
    }

    // ------------------------------------------------------------------ commands

    private fun sh(s: String) = "'" + s.replace("'", "'\"'\"'") + "'"

    private fun exec(ctx: Context, script: String, stdin: String? = null, botId: Long = 0L, label: String = "bot",
                     background: Boolean = true): Boolean {
        val result = Intent(ctx, TermuxResultReceiver::class.java).setAction(ACTION_RESULT)
            .putExtra("id", botId).putExtra("label", label)
        val pi = android.app.PendingIntent.getBroadcast(
            ctx, (System.nanoTime() and 0x7fffffff).toInt(), result,
            android.app.PendingIntent.FLAG_MUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val i = Intent().setClassName(PKG, "com.termux.app.RunCommandService")
            .setAction("com.termux.RUN_COMMAND")
            .putExtra("com.termux.RUN_COMMAND_PATH", "/data/data/com.termux/files/usr/bin/bash")
            .putExtra("com.termux.RUN_COMMAND_ARGUMENTS", arrayOf("-c", script))
            .putExtra("com.termux.RUN_COMMAND_WORKDIR", "/data/data/com.termux/files/home")
            .putExtra("com.termux.RUN_COMMAND_BACKGROUND", background)
            .putExtra("com.termux.RUN_COMMAND_SESSION_ACTION", "0")
            .putExtra("com.termux.RUN_COMMAND_PENDING_INTENT", pi)
        if (stdin != null) i.putExtra("com.termux.RUN_COMMAND_STDIN", stdin)
        return try {
            ctx.startForegroundService(i); true
        } catch (e: Exception) {
            try {
                ctx.startService(i); true
            } catch (e2: Exception) {
                false
            }
        }
    }

    private fun b64(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.NO_WRAP)

    /** Start command and stdin data (bot files: one "name<TAB>base64" line per file). */
    private fun buildStart(ctx: Context, bot: Bot, run: String): Pair<String, String> {
        val stdin = StringBuilder()
        val skipped = mutableListOf<String>()
        var total = 0L
        val files = Store.codeFiles(bot.id).sortedWith(compareBy({ !it.name.endsWith(".py") }, { it.length() }))
        for (f in files) {
            val name = f.name.replace(Regex("[/\\t\\n\\r]"), "_")
            if (f.length() > MAX_FILE || total + f.length() > MAX_TOTAL) {
                skipped += name; continue
            }
            total += f.length()
            stdin.append(name).append('\t').append(b64(f.readBytes())).append('\n')
        }
        val wrap = b64(ctx.assets.open("wrap.py").use { it.readBytes() })
        // Termux endpoints are authorised by the per-run token, so the plugin key never leaves HostBot
        val url = "http://127.0.0.1:${Runner.PORT}/api/tlog/${bot.id}?run=$run"
        val d = "\$HOME/hostbot/${bot.id}/code"
        val lines = mutableListOf(
            "HB_URL=${sh(url)}",
            "log() { curl -s -m 5 -X POST --data-binary \"\$1\" \"\$HB_URL\" >/dev/null 2>&1 || true; }",
            t("if ! command -v python >/dev/null 2>&1; then echo 'HB_ERR: Python не установлен в Termux — выполни команду настройки из HostBot' >&2; exit 3; fi", "if ! command -v python >/dev/null 2>&1; then echo 'HB_ERR: Python is not installed in Termux — run the setup command from HostBot' >&2; exit 3; fi"),
            "mkdir -p \"$d\"",
            WRITE_FILES.replace("@D@", d).replace("@S@", "\$HOME/hostbot/${bot.id}/sent"),
            "echo $wrap | base64 -d > \$HOME/hostbot/wrap.py",
        )
        if (skipped.isNotEmpty()) {
            val names = skipped.joinToString(", ")
            lines += "log ${sh(t("[Termux] ⚠ Не перенесены большие файлы: $names\n", "[Termux] ⚠ Large files not copied: $names\n"))}"
        }
        lines += "export HB_TOKEN=${sh(bot.token)}"
        lines += "export HB_LANG=${L.code}"
        // the code reads the token from its own env variable names too
        for (name in TokenFix.extraEnvNames(bot)) lines += "export $name=${sh(bot.token)}"
        lines += "exec python \$HOME/hostbot/wrap.py ${bot.id} $run - ${Runner.PORT} ${sh(bot.script)} ${sh(bot.libs.trim())}"
        return lines.joinToString("\n") to stdin.toString()
    }

    /** null or a Runner.E_* error code. */
    fun start(ctx: Context, bot: Bot): String? {
        if (!installed(ctx)) return Runner.E_TERMUX_MISSING
        if (!hasPermission(ctx)) return Runner.E_TERMUX_PERMISSION
        val run = (1..16).map { "abcdefghijkmnpqrstuvwxyz23456789"[random.nextInt(32)] }.joinToString("")
        runFile(bot.id).writeText("$run ${System.currentTimeMillis()}")
        aliveFile(bot.id).delete()
        lostFile(bot.id).delete()
        Store.appendLog(bot.id, t("\n[HostBot] ▶ Запуск ${bot.script}…\n", "\n[HostBot] ▶ Starting ${bot.script}…\n"))
        ControlService.ensure(ctx)
        val app = ctx.applicationContext
        thread(name = "hostbot-termux-start") {
            try {
                val (script, stdin) = buildStart(app, bot, run)
                // stopped (or restarted) while we were packing the files: don't launch an orphan
                if (token(bot.id) != run) return@thread
                if (!exec(app, script, stdin, bot.id, "bot")) {
                    Store.appendLog(bot.id, t("[HostBot] ✗ Termux не принял команду\n", "[HostBot] ✗ Termux didn't accept the command\n"))
                    runFile(bot.id).delete()
                }
            } catch (e: Throwable) {
                Store.appendLog(bot.id, t("[HostBot] ✗ Не получилось отправить бота в Termux: $e\n", "[HostBot] ✗ Couldn't send the bot to Termux: $e\n"))
                runFile(bot.id).delete()
            }
        }
        return null
    }

    fun stop(ctx: Context, id: Long) {
        runFile(id).delete()
        aliveFile(id).delete()
        lostFile(id).delete()
        Store.appendLog(id, t("[HostBot] ■ Остановлен\n", "[HostBot] ■ Stopped\n"))
        // The pids are read once at the start, so a new run started a moment later (restart)
        // is never killed and its pid files are never removed.
        val b = "\$HOME/hostbot/$id"
        val script = "W=\$(cat $b/wrap.pid 2>/dev/null); C=\$(cat $b/child.pid 2>/dev/null)\n" +
            "[ -n \"\$W\" ] && kill -TERM \$W 2>/dev/null\n" +
            // wrap.py gives the bot 4 s to exit cleanly; wait for it, then the hard stop
            "for i in 1 2 3 4 5 6; do [ -n \"\$W\" ] && kill -0 \$W 2>/dev/null || break; sleep 1; done\n" +
            "[ -n \"\$C\" ] && kill -KILL -\$C 2>/dev/null\n" +
            "[ \"\$(cat $b/wrap.pid 2>/dev/null)\" = \"\$W\" ] && rm -f $b/wrap.pid\n" +
            "[ \"\$(cat $b/child.pid 2>/dev/null)\" = \"\$C\" ] && rm -f $b/child.pid\n" +
            "exit 0\n"
        exec(ctx.applicationContext, script, null, id, "stop")
    }

    // ------------------------------------------------------------------ bot folder

    const val LIST_LIMIT = 300
    const val VIEW_LIMIT = 40_000

    fun browseFile(ctx: Context) = File(ctx.filesDir, "termux_browse.txt")

    private fun botPath(id: Long, path: String) = "\"\$HOME/hostbot/$id/code\"/" + sh(path)

    /** Lines "D|F <TAB> size <TAB> base64(name)", folders first. */
    internal fun listScript(id: Long, path: String, nonce: String) =
        "echo HB_OK $nonce\n" +
            "cd ${botPath(id, path)} 2>/dev/null || exit 0\n" +
            "shopt -s nullglob dotglob\n" +
            "c=0\n" +
            "for f in */ *; do\n" +
            "  case \"\$f\" in */) k=D; f=\"\${f%/}\";; *) [ -d \"\$f\" ] && continue; k=F;; esac\n" +
            "  c=\$((c+1)); [ \$c -gt $LIST_LIMIT ] && { echo MORE; break; }\n" +
            "  s=0; [ \$k = F ] && s=\$(stat -c %s -- \"\$f\" 2>/dev/null)\n" +
            "  printf '%s\\t%s\\t%s\\n' \$k \"\${s:-0}\" \"\$(printf '%s' \"\$f\" | base64 | tr -d '\\n')\"\n" +
            "done\n" +
            "exit 0\n"

    internal fun viewScript(id: Long, path: String, nonce: String) =
        "echo HB_OK $nonce\n" +
            "head -c $VIEW_LIMIT -- ${botPath(id, path)} | base64 | tr -d '\\n'\n"

    fun browse(ctx: Context, id: Long, path: String, nonce: String, view: Boolean): Boolean {
        browseFile(ctx).delete()
        val script = if (view) viewScript(id, path, nonce) else listScript(id, path, nonce)
        return exec(ctx.applicationContext, script, null, id, "browse")
    }

    // ------------------------------------------------------------------ check

    fun checkFile(ctx: Context) = File(ctx.filesDir, "termux_check.txt")

    /** Asks Termux which of the bot's libraries are installed (result: Analyzer.resultFile). */
    fun runAnalyze(ctx: Context, script: String): Boolean {
        Analyzer.resultFile(ctx).delete()
        return exec(ctx.applicationContext, script, null, 0L, "analyze")
    }

    /** Runs a command in a visible Termux session (installing libraries), then opens Termux. */
    fun runVisible(ctx: Context, script: String): Boolean {
        val ok = exec(ctx.applicationContext, script, null, 0L, "install", background = false)
        if (ok) try {
            openApp(ctx)
        } catch (_: Exception) {
        }
        return ok
    }

    // ------------------------------------------------------------------ stdin for input()

    private val inputs = HashMap<Long, StringBuilder>()
    private val inputLock = Object()

    /** Queues a line for the bot's input(). */
    fun queueInput(id: Long, text: String) = synchronized(inputLock) {
        inputs.getOrPut(id) { StringBuilder() }.append(text).append('\n')
        inputLock.notifyAll()
    }

    fun clearInput(id: Long) = synchronized(inputLock) { inputs.remove(id) }

    /** Long poll from wrap.py: waits up to waitMs for input. null = wrong run token. */
    fun takeInput(id: Long, token: String, waitMs: Long): String? {
        if (token != token(id)) return null
        val end = System.currentTimeMillis() + waitMs
        synchronized(inputLock) {
            while (true) {
                val sb = inputs[id]
                if (sb != null && sb.isNotEmpty()) {
                    val s = sb.toString(); sb.setLength(0); return s
                }
                val left = end - System.currentTimeMillis()
                if (left <= 0) return ""
                inputLock.wait(left)
            }
        }
    }

    fun runCheck(ctx: Context): Boolean {
        checkFile(ctx).delete()
        return exec(ctx.applicationContext, CHECK_SCRIPT, null, 0L, "check")
    }

    fun explain(errmsg: String, stderr: String): String = when {
        errmsg.contains("allow-external-apps") ->
            t("В Termux не включено разрешение для HostBot (allow-external-apps). Выполни в Termux команду настройки из HostBot", "Termux doesn't allow HostBot yet (allow-external-apps). Run the setup command from HostBot in Termux")
        errmsg.contains("permission", true) -> t("HostBot не разрешено управлять Termux. Разреши в настройках HostBot", "HostBot isn't allowed to control Termux. Allow it in HostBot settings")
        stderr.contains("HB_ERR:") -> stderr.substringAfter("HB_ERR:").trim().lines().first()
        errmsg.isNotBlank() -> errmsg.lines().first()
        else -> stderr.trim().lines().takeLast(3).joinToString(" / ")
    }

    // ------------------------------------------------------------------ wrapper messages

    fun onLog(id: Long, token: String, text: String): Boolean {
        if (token != token(id)) return false
        Store.appendLog(id, text)
        return true
    }

    fun onAlive(id: Long, token: String): Boolean {
        if (token != token(id)) return false
        if (lostFile(id).exists()) {
            lostFile(id).delete()
            Store.appendLog(id, t("[HostBot] ✓ Связь с ботом в Termux восстановилась\n", "[HostBot] ✓ Link to the bot in Termux is back\n"))
        }
        val f = aliveFile(id)
        f.writeText(System.currentTimeMillis().toString())
        f.setLastModified(System.currentTimeMillis())
        return true
    }

    fun onExit(id: Long, token: String, code: Int): Boolean {
        if (token != token(id)) return false
        runFile(id).delete()
        aliveFile(id).delete()
        lostFile(id).delete()
        Store.appendLog(id, t("[HostBot] ■ Бот завершился (код $code)\n", "[HostBot] ■ Bot exited (code $code)\n"))
        return true
    }
}
