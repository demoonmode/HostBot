package app.hostbot

import java.io.File

/**
 * Finds the places in a bot's files where its Telegram token should be
 * (placeholders like "PASTE_YOUR_TOKEN_HERE", an empty string, an old token)
 * and replaces them with the real token.
 *
 * Only Telegram bot tokens are touched: keys of other services (OpenAI, payments, Hugging Face…)
 * are skipped by name, and real non-token values are never changed.
 */
object TokenFix {
    enum class Kind { PLACEHOLDER, OLD_TOKEN }

    data class Hit(
        val file: File,
        val line: Int,          // 1-based
        val lineText: String,   // the whole line, trimmed
        val start: Int,         // value range in the file text
        val end: Int,
        val value: String,
        val kind: Kind,
    )

    data class Report(
        val hits: List<Hit>,
        val okPlaces: Int,          // places that already hold the right token
        val envNames: List<String>, // env variables the code reads the token from
    ) {
        val needsFix get() = hits.isNotEmpty()
        val nothingFound get() = hits.isEmpty() && okPlaces == 0 && envNames.isEmpty()
    }

    /** Env variables HostBot always sets. */
    val STANDARD_ENV = listOf("BOT_TOKEN", "TOKEN", "TELEGRAM_BOT_TOKEN")

    private const val MAX_SIZE = 300 * 1024

    private val TOKEN_SHAPE = Regex("^\\d{5,12}:[A-Za-z0-9_-]{30,}$")
    private val TOKEN_ANYWHERE = Regex("""(['"])(\d{5,12}:[A-Za-z0-9_-]{30,})\1""")

    private val PLACEHOLDER = Regex(
        "(?i)(token|токен|your|paste|insert|put|enter|вставь|вставить|сюда|здесь|here|xxx|change|replace|" +
            "<[^>]*>|\\.\\.\\.|todo|fixme|bot_?api|api_?key|ключ|secret)"
    )

    /** Names of other services' secrets that must not be replaced. */
    private val FOREIGN = Regex(
        "(?i)(hf|hugging|github|gh_|gitlab|openai|gpt|claude|anthropic|gemini|google|groq|mistral|deepseek|" +
            "replicate|discord|vk|yandex|ya_|weather|notion|spotify|twitch|deepl|stripe|payment|provider|" +
            "crypto|ton_|access|refresh|csrf|jwt|session|admin|channel|chat|user|owner|webhook|secret_token)"
    )

    // NAME = "value"   /   NAME: str = 'value'   (py, ini, toml)
    private val ASSIGN_QUOTED = Regex("""(?m)^[ \t]*([A-Za-z_][A-Za-z0-9_]*)[ \t]*(?::[ \t]*str[ \t]*)?[=:][ \t]*(['"])(.*?)\2""")
    // NAME=value   (.env, unquoted)
    private val ASSIGN_ENV = Regex("""(?m)^[ \t]*(?:export[ \t]+)?([A-Za-z_][A-Za-z0-9_]*)[ \t]*=[ \t]*([^\s#'"]*)[ \t]*(?:#.*)?$""")
    // token="..."  /  bot_token='...'  anywhere (keyword arguments)
    private val KWARG = Regex("""\b((?:bot_)?token)[ \t]*=[ \t]*(['"])(.*?)\2""", RegexOption.IGNORE_CASE)
    // TeleBot("..."), Bot("..."), Updater("..."), .token("...")
    private val POSITIONAL = Regex("""(?:\b(?:Async)?TeleBot|\bBot|\bUpdater|\.token)\([ \t]*(['"])(.*?)\1""")
    // "token": "..." in JSON
    private val JSON_KEY = Regex(""""((?:bot_?)?token)"[ \t]*:[ \t]*"(.*?)"""", RegexOption.IGNORE_CASE)
    // os.getenv("X") / os.environ["X"] / os.environ.get("X") / getenv('X')
    private val ENV_READ = Regex("""(?:getenv|environ\.get|environ\[)\(?[ \t]*['"]([A-Za-z_][A-Za-z0-9_]*)['"]""")

    private fun isTokenName(name: String) = name.contains("token", ignoreCase = true) && !FOREIGN.containsMatchIn(name)

    private fun textFile(f: File): Boolean {
        val n = f.name.lowercase()
        if (f.length() > MAX_SIZE) return false
        if (n == "requirements.txt") return false
        return n.endsWith(".py") || n == ".env" || n.endsWith(".env") || n.endsWith(".ini") ||
            n.endsWith(".cfg") || n.endsWith(".toml") || n.endsWith(".json") || n.endsWith(".conf")
    }

    fun scan(bot: Bot): Report = scanFiles(Store.codeFiles(bot.id), bot.token)

    fun scanFiles(files: List<File>, token: String): Report {
        val hits = mutableListOf<Hit>()
        var ok = 0
        val env = linkedSetOf<String>()
        for (f in files) {
            if (!f.isFile || !textFile(f)) continue
            val text = try {
                f.readText()
            } catch (e: Exception) {
                continue
            }
            val isPy = f.name.endsWith(".py")
            val isEnv = f.name.lowercase().let { it == ".env" || it.endsWith(".env") }
            val isJson = f.name.lowercase().endsWith(".json")
            val seen = HashSet<Int>()

            fun consider(start: Int, end: Int, value: String, nameOk: Boolean) {
                if (!seen.add(start)) return
                val kind = when {
                    value == token -> {
                        ok++; return
                    }
                    TOKEN_SHAPE.matches(value) -> Kind.OLD_TOKEN
                    nameOk && (value.isBlank() || PLACEHOLDER.containsMatchIn(value)) -> Kind.PLACEHOLDER
                    else -> return // a real value of something else: leave it alone
                }
                val lineNo = text.substring(0, start).count { it == '\n' } + 1
                val ls = text.lastIndexOf('\n', start - 1) + 1
                val le = text.indexOf('\n', start).let { if (it < 0) text.length else it }
                hits += Hit(f, lineNo, text.substring(ls, le).trim(), start, end, value, kind)
            }

            if (isJson) {
                JSON_KEY.findAll(text).forEach { m ->
                    val g = m.groups[2]!!
                    consider(g.range.first, g.range.last + 1, g.value, true)
                }
            } else if (isEnv) {
                ASSIGN_ENV.findAll(text).forEach { m ->
                    val name = m.groupValues[1]
                    val g = m.groups[2] ?: return@forEach
                    if (isTokenName(name)) consider(g.range.first, g.range.first + g.value.length, g.value, true)
                }
                ASSIGN_QUOTED.findAll(text).forEach { m ->
                    val g = m.groups[3]!!
                    if (isTokenName(m.groupValues[1])) consider(g.range.first, g.range.first + g.value.length, g.value, true)
                }
            } else {
                ASSIGN_QUOTED.findAll(text).forEach { m ->
                    val g = m.groups[3]!!
                    if (isTokenName(m.groupValues[1])) consider(g.range.first, g.range.first + g.value.length, g.value, true)
                }
                if (isPy) {
                    KWARG.findAll(text).forEach { m ->
                        val g = m.groups[3]!!
                        consider(g.range.first, g.range.first + g.value.length, g.value, true)
                    }
                    POSITIONAL.findAll(text).forEach { m ->
                        val g = m.groups[2]!!
                        consider(g.range.first, g.range.first + g.value.length, g.value, true)
                    }
                    ENV_READ.findAll(text).forEach { m ->
                        val name = m.groupValues[1]
                        if (isTokenName(name)) env += name
                    }
                }
            }
            // A literal token of another bot anywhere (e.g. after "Change token")
            TOKEN_ANYWHERE.findAll(text).forEach { m ->
                val g = m.groups[2]!!
                consider(g.range.first, g.range.last + 1, g.value, false)
            }
        }
        return Report(hits.sortedWith(compareBy({ it.file.name }, { it.start })), ok, env.toList())
    }

    /** Replaces every hit with the token. Returns how many places were changed. */
    fun apply(hits: List<Hit>, token: String): Int {
        var n = 0
        for ((file, list) in hits.groupBy { it.file }) {
            var text = file.readText()
            // from the end, so earlier ranges stay valid
            for (h in list.sortedByDescending { it.start }) {
                if (text.substring(h.start, h.end) != h.value) continue // file changed meanwhile
                text = text.substring(0, h.start) + token + text.substring(h.end)
                n++
            }
            file.writeText(text)
        }
        return n
    }

    /** Env names to export for this bot besides the standard ones (validated shell identifiers). */
    fun extraEnvNames(bot: Bot): List<String> =
        scan(bot).envNames.filter { it !in STANDARD_ENV && Regex("^[A-Za-z_][A-Za-z0-9_]*$").matches(it) }

    fun mask(token: String): String = token.substringBefore(':') + ":••••••" + token.takeLast(4)
}
