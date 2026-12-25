package app.hostbot

import android.content.Context
import java.io.File

/**
 * "Bot analysis": which libraries the bot uses, which are installed in Termux,
 * what won't work on a phone, and whether the token is in place.
 *
 * The static part (imports, requirements.txt, code warnings) runs inside HostBot.
 * Installed versions are asked from Termux (label "analyze").
 */
object Analyzer {
    enum class Level { OK, NOTE, BAD }

    data class Lib(
        val dist: String,          // pip name, e.g. "pyTelegramBotAPI" or "yt-dlp[default]"
        val module: String,        // import name, e.g. "telebot" ("" if only in requirements.txt)
        val fromRequirements: Boolean,
        val level: Level,
        val note: String?,         // what to know about this library on a phone
        val pkg: String?,          // Termux package that is better than pip, e.g. "python-numpy"
        val unsupported: Boolean,  // can't work in Termux at all
    ) {
        /** Package name without extras and version: "aiogram==3.20.0" → "aiogram", "yt-dlp[default]" → "yt-dlp". */
        val baseName get() = Regex("^[A-Za-z0-9][A-Za-z0-9_.-]*").find(dist.trim())?.value ?: dist
        val key get() = norm(baseName)
    }

    data class Warn(val level: Level, val text: String)

    data class Result(
        val libs: List<Lib>,
        val warnings: List<Warn>,
        val token: TokenFix.Report,
        val needsRust: Boolean,
        val needsNode: Boolean,
    )

    /** Results of the Termux check: installed version per lib key ("" = missing). */
    data class Installed(val versions: Map<String, String>, val python: String, val rust: Boolean, val node: Boolean, val error: String?)

    fun norm(name: String) = name.lowercase().replace('_', '-').replace('.', '-')

    private val STDLIB = (
        "abc argparse array ast asyncio atexit base64 bdb binascii bisect builtins bz2 cProfile calendar cmath cmd code " +
            "codecs codeop collections colorsys compileall concurrent configparser contextlib contextvars copy copyreg csv " +
            "ctypes curses dataclasses datetime dbm decimal difflib dis doctest email encodings ensurepip enum errno " +
            "faulthandler fcntl filecmp fileinput fnmatch fractions ftplib functools gc genericpath getopt getpass gettext " +
            "glob graphlib grp gzip hashlib heapq hmac html http idlelib imaplib importlib inspect io ipaddress itertools " +
            "json keyword linecache locale logging lzma mailbox marshal math mimetypes mmap modulefinder msvcrt " +
            "multiprocessing netrc nt ntpath numbers opcode operator optparse os pathlib pdb pickle pickletools pkgutil " +
            "platform plistlib poplib posix posixpath pprint profile pstats pty pwd py_compile pyclbr pydoc queue quopri " +
            "random re readline reprlib resource rlcompleter runpy sched secrets select selectors shelve shlex shutil " +
            "signal site smtplib socket socketserver sqlite3 ssl stat statistics string stringprep struct subprocess " +
            "symtable sys sysconfig syslog tabnanny tarfile tempfile termios textwrap threading time timeit tkinter token " +
            "tokenize tomllib trace traceback tracemalloc tty turtle types typing unicodedata unittest urllib uuid venv " +
            "warnings wave weakref webbrowser winreg winsound wsgiref xml xmlrpc zipapp zipfile zipimport zlib zoneinfo " +
            "__future__ imp asynchat asyncore distutils smtpd cgi cgitb crypt nntplib telnetlib uu xdrlib audioop chunk " +
            "imghdr mailcap msilib nis ossaudiodev pipes sndhdr spwd sunau"
        ).split(' ').toSet()

    /** Import name → pip name, when they differ. */
    private val IMPORT_TO_PYPI = mapOf(
        "bs4" to "beautifulsoup4", "PIL" to "Pillow", "cv2" to "opencv-python", "yaml" to "PyYAML",
        "dotenv" to "python-dotenv", "telebot" to "pyTelegramBotAPI", "telegram" to "python-telegram-bot",
        "Crypto" to "pycryptodome", "Cryptodome" to "pycryptodomex", "jwt" to "PyJWT", "dateutil" to "python-dateutil",
        "gtts" to "gTTS", "yt_dlp" to "yt-dlp[default]", "youtube_dl" to "youtube-dl", "docx" to "python-docx",
        "fitz" to "PyMuPDF", "socks" to "PySocks", "sqlalchemy" to "SQLAlchemy", "flask" to "Flask",
        "websocket" to "websocket-client", "deep_translator" to "deep-translator", "apscheduler" to "APScheduler",
        "dns" to "dnspython", "tgcrypto" to "TgCrypto", "sklearn" to "scikit-learn", "attr" to "attrs",
        "nacl" to "PyNaCl", "speech_recognition" to "SpeechRecognition", "magic" to "python-magic",
        "googleapiclient" to "google-api-python-client", "discord" to "discord.py", "serial" to "pyserial",
        "pyrogram" to "pyrogram", "aiohttp_socks" to "aiohttp-socks", "telegraph" to "telegraph",
        "multipart" to "python-multipart", "OpenSSL" to "pyOpenSSL", "pydub" to "pydub", "qrcode" to "qrcode",
    )

    /** Names people use for their own modules (keep in sync with LOCAL_NAMES in wrap.py). */
    val LOCAL_NAMES = setOf(
        "config", "configs", "settings", "utils", "util", "helpers", "helper", "database", "db", "keyboards", "keyboard",
        "handlers", "handler", "states", "models", "middlewares", "filters", "services", "texts", "messages", "loader",
        "data", "misc", "app", "bot", "main", "core", "lib", "tools", "constants", "commands", "routers", "functions",
        "admin", "markups", "buttons", "strings", "lang", "locales", "api", "parser", "scheduler", "storage", "common",
    )

    /** Top-level names that don't map to one pip package. */
    private val AMBIGUOUS = setOf("google", "pkg_resources", "setuptools", "pip", "typing_extensions")

    private val UNSUPPORTED = mapOf(
        "tkinter" to ("окна (tkinter) в Termux не открываются" to "windows (tkinter) don't open in Termux"),
        "pygame" to ("pygame нужен экран — в Termux не работает" to "pygame needs a screen — doesn't work in Termux"),
        "pyautogui" to ("управление мышью и экраном в Termux не работает" to "mouse and screen control doesn't work in Termux"),
        "keyboard" to ("перехват клавиатуры в Termux не работает" to "keyboard hooks don't work in Termux"),
        "mouse" to ("управление мышью в Termux не работает" to "mouse control doesn't work in Termux"),
        "pynput" to ("перехват клавиатуры и мыши в Termux не работает" to "keyboard/mouse hooks don't work in Termux"),
        "win32api" to ("это только для Windows" to "Windows only"),
        "win32con" to ("это только для Windows" to "Windows only"),
        "win32gui" to ("это только для Windows" to "Windows only"),
        "winreg" to ("это только для Windows" to "Windows only"),
        "msvcrt" to ("это только для Windows" to "Windows only"),
        "winsound" to ("это только для Windows" to "Windows only"),
        "selenium" to ("браузер (selenium) в Termux почти никогда не запускается" to "a browser (selenium) almost never runs in Termux"),
        "playwright" to ("playwright в Termux не ставится" to "playwright can't be installed in Termux"),
    )

    /** Better installed through pkg than pip in Termux. */
    private val PKG = mapOf(
        "numpy" to "python-numpy", "PIL" to "python-pillow", "cryptography" to "python-cryptography",
        "lxml" to "python-lxml", "matplotlib" to "matplotlib", "scipy" to "python-scipy",
    )

    private val IMPORT_LINE = Regex("""(?m)^[ \t]*import[ \t]+([A-Za-z_][\w.]*(?:[ \t]+as[ \t]+\w+)?(?:[ \t]*,[ \t]*[A-Za-z_][\w.]*(?:[ \t]+as[ \t]+\w+)?)*)""")
    private val FROM_LINE = Regex("""(?m)^[ \t]*from[ \t]+([A-Za-z_][\w.]*)[ \t]+import\b""")
    private val REQ_LINE = Regex("""^([A-Za-z0-9][A-Za-z0-9_.-]*)(\[[^\]]*\])?(.*)$""")

    fun scan(bot: Bot): Result {
        val files = Store.codeFiles(bot.id)
        val py = files.filter { it.name.endsWith(".py") && it.length() < 300 * 1024 }
        val code = py.associateWith { f ->
            try {
                f.readText()
            } catch (e: Exception) {
                ""
            }
        }
        val local = files.map { it.name.substringBeforeLast('.') }.toSet()
        val all = code.values.joinToString("\n")

        // ---- imports
        val modules = linkedMapOf<String, MutableSet<String>>()
        val missingLocal = linkedSetOf<String>()
        for ((f, text) in code) {
            val found = mutableListOf<String>()
            IMPORT_LINE.findAll(text).forEach { m ->
                m.groupValues[1].split(',').forEach { part -> found += part.trim().split(Regex("\\s+"))[0] }
            }
            FROM_LINE.findAll(text).forEach { m -> found += m.groupValues[1] }
            for (full in found) {
                val top = full.substringBefore('.')
                if (top.isEmpty() || top in local || top in AMBIGUOUS) continue
                if (top in LOCAL_NAMES) {
                    missingLocal += top; continue
                }
                if (top in STDLIB && top !in UNSUPPORTED) continue
                modules.getOrPut(top) { linkedSetOf() } += f.name
            }
        }

        // ---- requirements.txt
        val reqs = linkedMapOf<String, String>() // key -> full line
        files.firstOrNull { it.name.equals("requirements.txt", true) }?.let { rf ->
            rf.readLines().map { it.substringBefore('#').trim() }
                .filter { it.isNotEmpty() && !it.startsWith("-") }
                .forEach { line -> REQ_LINE.find(line)?.let { reqs[norm(it.groupValues[1])] = line } }
        }

        val aiogram2 = Regex("""aiogram\s*(==\s*2|<\s*3|~=\s*2)""").containsMatchIn(reqs["aiogram"] ?: "") ||
            Regex("""from\s+aiogram\.utils\s+import\s+executor|executor\.start_polling|Dispatcher\(\s*bot\s*\)""").containsMatchIn(all)
        val hasSession = files.any { it.name.endsWith(".session") }

        val libs = mutableListOf<Lib>()
        val seen = HashSet<String>()
        fun add(dist: String, module: String, fromReq: Boolean) {
            val unsupported = UNSUPPORTED[module]
            var level = Level.OK
            var note: String? = null
            when {
                unsupported != null -> {
                    level = Level.BAD; note = t(unsupported.first, unsupported.second)
                }
                module == "aiogram" && aiogram2 -> {
                    level = Level.BAD
                    note = t("похоже на aiogram 2 — он не работает на новом Python. Нужен aiogram 3",
                        "looks like aiogram 2 — it doesn't work on new Python. Use aiogram 3")
                }
                module == "aiogram" || norm(dist).startsWith("pydantic") -> {
                    level = Level.NOTE
                    note = t("нужен Rust (pydantic): первая установка 5–15 минут", "needs Rust (pydantic): first install takes 5–15 minutes")
                }
                (module == "telethon" || module == "pyrogram") && !hasSession -> {
                    level = Level.NOTE
                    note = t("юзербот: один раз войди в аккаунт вручную в Termux, чтобы появился .session",
                        "userbot: log in once by hand in Termux so a .session file appears")
                }
                module == "tgcrypto" -> {
                    level = Level.NOTE; note = t("собирается из исходников: нужен clang", "builds from source: needs clang")
                }
                module == "yt_dlp" -> {
                    level = Level.NOTE; note = t("для YouTube нужен Node.js", "YouTube needs Node.js")
                }
                PKG[module] != null -> {
                    level = Level.NOTE; note = t("лучше ставить через pkg — быстрее и надёжнее", "better installed via pkg — faster and more reliable")
                }
            }
            val lib = Lib(dist, module, fromReq, level, note, PKG[module], unsupported != null)
            if (seen.add(lib.key)) libs += lib
        }
        // imports first (they're what the code really uses), requirements fill the rest
        for (m in modules.keys) {
            val dist = IMPORT_TO_PYPI[m] ?: m
            val req = reqs[norm(dist.substringBefore('['))]
            add(req ?: dist, m, req != null)
        }
        for ((key, line) in reqs) {
            if (libs.none { it.key == key }) {
                val mod = IMPORT_TO_PYPI.entries.firstOrNull { norm(it.value.substringBefore('[')) == key }?.key ?: ""
                add(line, mod, true)
            }
        }

        // ---- code warnings
        val warns = mutableListOf<Warn>()
        if (Regex("""set_webhook|start_webhook|run_webhook|setWebhook|SimpleRequestHandler""").containsMatchIn(all))
            warns += Warn(Level.BAD, t("Бот работает через webhook — ему нужен публичный адрес, на телефоне его нет. Нужен polling",
                "The bot uses a webhook — it needs a public address, a phone doesn't have one. Use polling"))
        if (Regex("""(?<![\w.])input\(""").containsMatchIn(all))
            warns += Warn(Level.NOTE, t("В коде есть input() — когда бот спросит, ответь во вкладке «Лог». При автозапуске и по расписанию он будет ждать, пока ты не ответишь",
                "The code calls input() — answer in the Log tab when the bot asks. On autostart or schedule it will wait until you answer"))
        if (Regex("""[A-Za-z]:\\\\|os\.startfile""").containsMatchIn(all))
            warns += Warn(Level.NOTE, t("Есть пути или команды Windows (C:\\…) — на телефоне их нет",
                "There are Windows paths or commands (C:\\…) — they don't exist on a phone"))
        val polling = Regex("""polling|getUpdates|run_until_disconnected|idle\(|\.run\(|start\(\)|asyncio\.run""")
        if (all.isNotBlank() && !polling.containsMatchIn(all))
            warns += Warn(Level.NOTE, t("Не нашёл, где бот запускается (polling) — проверь, что скрипт не завершается сразу",
                "Couldn't find where the bot starts (polling) — check that the script doesn't exit right away"))
        if (py.isEmpty()) warns += Warn(Level.BAD, t("Нет ни одного .py файла", "No .py files"))
        for (m in missingLocal) warns += Warn(Level.BAD, t(
            "Код импортирует $m, но файла $m.py нет — прикрепи его во вкладке «Файлы». Папки (пакеты) HostBot пока не переносит",
            "The code imports $m, but there's no $m.py — attach it in the Files tab. HostBot can't copy folders (packages) yet"))

        val needsRust = libs.any { it.module == "aiogram" && !aiogram2 || norm(it.baseName).startsWith("pydantic") }
        val needsNode = libs.any { it.module == "yt_dlp" }
        return Result(libs, warns, TokenFix.scan(bot), needsRust, needsNode)
    }

    // ------------------------------------------------------------------ Termux side

    fun resultFile(ctx: Context) = File(ctx.filesDir, "termux_analyze.txt")

    /** Bash script that prints "LIB|key|version" for each lib (empty version = missing). */
    fun checkScript(libs: List<Lib>): String {
        val list = libs.filter { !it.unsupported }.joinToString("\\n") { "${it.key}|${it.baseName}|${it.module}" }
        return "if ! command -v python >/dev/null 2>&1; then echo 'NOPY'; exit 0; fi\n" +
            "echo \"PY|$(python --version 2>&1)\"\n" +
            "command -v rustc >/dev/null 2>&1 && echo 'RUST|1' || echo 'RUST|0'\n" +
            "command -v node >/dev/null 2>&1 && echo 'NODE|1' || echo 'NODE|0'\n" +
            "python - <<'HB_EOF'\n" +
            "import importlib.util, importlib.metadata as md\n" +
            "for line in \"$list\".split('\\n'):\n" +
            "    if not line: continue\n" +
            "    key, dist, mod = line.split('|')\n" +
            "    v = ''\n" +
            "    try:\n" +
            "        v = md.version(dist)\n" +
            "    except Exception:\n" +
            "        try:\n" +
            "            if mod and importlib.util.find_spec(mod): v = 'ok'\n" +
            "        except Exception:\n" +
            "            pass\n" +
            "    print('LIB|%s|%s' % (key, v))\n" +
            "HB_EOF\n"
    }

    fun parse(text: String): Installed {
        if (text.startsWith("ERR:")) return Installed(emptyMap(), "", false, false, text.removePrefix("ERR:"))
        if (text.lines().any { it.trim() == "NOPY" })
            return Installed(emptyMap(), "", false, false, t("В Termux нет Python — выполни команду настройки", "No Python in Termux — run the setup command"))
        val v = mutableMapOf<String, String>()
        var py = ""
        var rust = false
        var node = false
        for (l in text.lines()) {
            val p = l.trim().split('|')
            when (p.getOrNull(0)) {
                "LIB" -> if (p.size >= 2) v[p[1]] = p.getOrElse(2) { "" }
                "PY" -> py = p.getOrElse(1) { "" }
                "RUST" -> rust = p.getOrNull(1) == "1"
                "NODE" -> node = p.getOrNull(1) == "1"
            }
        }
        return Installed(v, py, rust, node, null)
    }

    /** Command that installs everything missing; runs in a visible Termux session. */
    fun installScript(r: Result, inst: Installed): String {
        val missing = r.libs.filter { !it.unsupported && inst.versions[it.key].isNullOrEmpty() }
        val pkgs = linkedSetOf<String>()
        missing.mapNotNullTo(pkgs) { it.pkg }
        if (r.needsRust && !inst.rust) pkgs += "rust"
        if (r.needsNode && !inst.node) pkgs += "nodejs"
        if (missing.any { it.module == "tgcrypto" }) pkgs += "clang"
        val pipList = missing.filter { it.pkg == null }.map { it.dist }
        val sb = StringBuilder()
        sb.append("echo '== HostBot: ").append(t("ставлю библиотеки", "installing libraries")).append(" ==' ; echo\n")
        if (pkgs.isNotEmpty()) sb.append("pkg install -y ").append(pkgs.joinToString(" ")).append("\n")
        if (pipList.isNotEmpty()) {
            sb.append("python -m pip install --disable-pip-version-check ")
                .append(pipList.joinToString(" ") { shq(it) }).append("\n")
        }
        sb.append("echo; echo '== ").append(t("Готово! Вернись в HostBot и нажми «Проверить снова»", "Done! Go back to HostBot and tap “Check again”"))
            .append(" =='\n")
        return sb.toString()
    }

    fun nothingToInstall(r: Result, inst: Installed): Boolean =
        r.libs.none { !it.unsupported && inst.versions[it.key].isNullOrEmpty() } &&
            !(r.needsRust && !inst.rust) && !(r.needsNode && !inst.node)

    private fun shq(s: String) = "'" + s.replace("'", "'\"'\"'") + "'"
}
