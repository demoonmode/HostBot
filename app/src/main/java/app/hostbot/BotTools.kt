package app.hostbot

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import kotlin.concurrent.thread

/** Shows which lines will get the token and replaces them after confirmation. */
fun Activity.tokenFixSheet(bot: Bot, onDone: () -> Unit) {
    val report = TokenFix.scan(bot)
    val box = vbox()
    if (!report.needsFix) {
        box.addView(text(tokenSummary(report), 14.5f, C.TEXT))
        sheet(t("Токен", "Token"), box)
        return
    }
    box.addView(text(t("Вставлю токен этого бота (${TokenFix.mask(bot.token)}) вот сюда:",
        "I'll put this bot's token (${TokenFix.mask(bot.token)}) here:"), 14f, C.TEXT2))
    for (h in report.hits) {
        val item = vbox().apply {
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = stripe(C.SURFACE2, C.ACCENT, dp(3), dpf(Rad.CARD))
        }
        val what = if (h.kind == TokenFix.Kind.OLD_TOKEN) t("старый или чужой токен", "an old or another bot's token")
        else t("заглушка вместо токена", "a placeholder instead of the token")
        item.addView(text("${h.file.name} · ${t("строка", "line")} ${h.line} — $what", 12.5f, C.TEXT2, true))
        item.addView(text(h.lineText.take(160), 12.5f, C.TEXT).apply { typeface = F.mono }, lp(top = dp(4)))
        box.addView(item, lp(top = dp(8)))
    }
    box.addView(text(t("Остальной код не меняется. Ключи других сервисов (OpenAI, оплата и т.п.) я не трогаю.",
        "Nothing else in the code changes. Keys of other services (OpenAI, payments…) are left alone."), 12.5f, C.TEXT3), lp(top = dp(12)))
    sheet(t("Починить токен", "Fix token"), ScrollView(this).apply { addView(box) }, t("Заменить", "Replace"), {
        val n = TokenFix.apply(report.hits, bot.token)
        toast(t("Готово: заменено мест — $n", "Done: $n place(s) replaced"))
        Store.appendLog(bot.id, t("[HostBot] ✓ Токен вставлен в код ($n)\n", "[HostBot] ✓ Token put into the code ($n)\n"))
        onDone()
    }, t("Отмена", "Cancel"))
}

fun tokenSummary(r: TokenFix.Report): String = when {
    r.needsFix -> t("Нужно починить: в коде заглушка или старый токен (${r.hits.size})",
        "Needs a fix: the code has a placeholder or an old token (${r.hits.size})")
    r.okPlaces > 0 -> t("В порядке: в коде токен этого бота", "OK: the code has this bot's token")
    r.envNames.isNotEmpty() -> t("В порядке: бот берёт токен из ${r.envNames.joinToString()} — HostBot его передаёт",
        "OK: the bot reads the token from ${r.envNames.joinToString()} — HostBot passes it")
    else -> t("Не нашёл, где бот берёт токен. Если он читает его из своего файла — впиши токен туда вручную",
        "Couldn't find where the bot gets its token. If it reads it from its own file, put the token there by hand")
}

/** "Bot analysis": token, libraries (asked from Termux), warnings, install-all. */
fun Activity.analysisSheet(bot: Bot, onChanged: () -> Unit) {
    var result = Analyzer.scan(bot)
    val box = vbox()
    val handler = Handler(Looper.getMainLooper())
    var installed: Analyzer.Installed? = null
    var checking = false
    lateinit var render: () -> Unit

    fun check() {
        if (!Termux.ready(this)) {
            render(); return
        }
        checking = true; installed = null; render()
        if (!Termux.runAnalyze(this, Analyzer.checkScript(result.libs))) {
            checking = false
            installed = Analyzer.Installed(emptyMap(), "", false, false, t("Termux не принял команду", "Termux didn't accept the command"))
            render(); return
        }
        val started = System.currentTimeMillis()
        val f = Analyzer.resultFile(this)
        handler.post(object : Runnable {
            override fun run() {
                if (f.exists()) {
                    checking = false; installed = Analyzer.parse(f.readText()); render()
                } else if (System.currentTimeMillis() - started > 25_000) {
                    checking = false
                    installed = Analyzer.Installed(emptyMap(), "", false, false,
                        t("Termux не ответил. Открой Termux один раз и нажми «Проверить снова»",
                            "Termux didn't answer. Open Termux once and tap “Check again”"))
                    render()
                } else handler.postDelayed(this, 500)
            }
        })
    }

    render = render@{
        box.removeAllViews()
        val inst = installed

        // ---- token
        box.addView(sectionTitle(t("Токен", "Token")).apply { setPadding(dp(2), 0, 0, dp(8)) })
        val tr = result.token
        val tokenCard = notice(
            if (tr.needsFix) R.drawable.ic_warning else if (tr.nothingFound) R.drawable.ic_info else R.drawable.ic_check,
            if (tr.needsFix) C.ACCENT else if (tr.nothingFound) C.AMBER else C.GREEN,
            C.SURFACE2, tokenSummary(tr), null,
        )
        if (tr.needsFix) tokenCard.addView(primaryButton(t("Починить токен", "Fix token"), R.drawable.ic_key) {
            tokenFixSheet(bot) {
                result = Analyzer.scan(bot); render(); onChanged()
            }
        }, lp(top = dp(12)))
        box.addView(tokenCard)

        // ---- libraries
        box.addView(sectionTitle(t("Библиотеки", "Libraries")))
        if (result.libs.isEmpty()) {
            box.addView(text(t("Сторонних библиотек нет — только стандартный Python", "No third-party libraries — standard Python only"), 14f, C.TEXT2))
        } else {
            val g = Group(this)
            for (lib in result.libs) {
                val v = inst?.versions?.get(lib.key)
                val (iconRes, color, status) = when {
                    lib.unsupported -> Triple(R.drawable.ic_block, C.ACCENT, t("не заработает в Termux", "won't work in Termux"))
                    inst == null && checking -> Triple(R.drawable.ic_refresh, C.TEXT3, t("проверяю…", "checking…"))
                    inst == null || inst.error != null -> Triple(R.drawable.ic_lib, C.TEXT2, t("не проверено", "not checked"))
                    v.isNullOrEmpty() -> Triple(R.drawable.ic_download, C.AMBER, t("нет — нужно скачать", "missing — needs installing"))
                    else -> Triple(R.drawable.ic_check, C.GREEN, if (v == "ok") t("есть", "installed") else t("есть · $v", "installed · $v"))
                }
                val sub = listOfNotNull(status, lib.note, if (lib.module.isNotEmpty() && lib.module != lib.baseName) "import ${lib.module}" else null)
                    .joinToString("\n")
                g.add(row(iconRes, lib.dist, sub, iconColor = color))
            }
            box.addView(g.view)
        }
        inst?.error?.let { box.addView(text(it, 13f, C.ACCENT).apply { setPadding(dp(2), dp(8), 0, 0) }) }
        if (inst != null && inst.error == null && inst.python.isNotEmpty())
            box.addView(text("Termux: ${inst.python}", 12.5f, C.TEXT3).apply { setPadding(dp(2), dp(8), 0, 0) })

        // ---- warnings
        val extra = mutableListOf<Analyzer.Warn>()
        if (inst != null && inst.error == null) {
            if (result.needsRust && !inst.rust) extra += Analyzer.Warn(Analyzer.Level.NOTE,
                t("Нужен Rust для pydantic — «Скачать всё» поставит его", "Rust is needed for pydantic — “Install all” will add it"))
            if (result.needsNode && !inst.node) extra += Analyzer.Warn(Analyzer.Level.NOTE,
                t("Нужен Node.js для yt-dlp — «Скачать всё» поставит его", "Node.js is needed for yt-dlp — “Install all” will add it"))
        }
        val warns = result.warnings + extra
        if (warns.isNotEmpty()) {
            box.addView(sectionTitle(t("Предупреждения", "Warnings")))
            for (w in warns) {
                box.addView(notice(if (w.level == Analyzer.Level.BAD) R.drawable.ic_block else R.drawable.ic_info,
                    if (w.level == Analyzer.Level.BAD) C.ACCENT else C.AMBER, C.SURFACE2, w.text, null), lp(top = dp(6)))
            }
        }

        // ---- actions
        val actions = vbox()
        if (!Termux.ready(this)) {
            actions.addView(notice(R.drawable.ic_terminal, C.AMBER, C.SURFACE2, t("Termux не настроен", "Termux is not set up"),
                t("Чтобы проверить и скачать библиотеки, сначала настрой Termux.", "Set up Termux first to check and install libraries.")))
            actions.addView(primaryButton(t("Настроить Termux", "Set up Termux"), R.drawable.ic_terminal) { termuxSetupSheet() }, lp(top = dp(10)))
        } else if (inst != null && inst.error == null) {
            if (Analyzer.nothingToInstall(result, inst)) {
                actions.addView(text(t("Всё нужное уже есть ✓", "Everything needed is installed ✓"), 14.5f, C.GREEN, true))
            } else {
                val n = result.libs.count { !it.unsupported && inst.versions[it.key].isNullOrEmpty() }
                actions.addView(primaryButton(t("Скачать всё ($n)", "Install all ($n)"), R.drawable.ic_download) {
                    if (Termux.runVisible(this, Analyzer.installScript(result, inst)))
                        toast(t("Открываю Termux — там идёт установка. Потом вернись и нажми «Проверить снова»",
                            "Opening Termux — installing there. Then come back and tap “Check again”"))
                    else toast(t("Termux не принял команду", "Termux didn't accept the command"))
                })
                actions.addView(text(t("Termux откроется и покажет установку. Первая установка aiogram 3 может идти 5–15 минут.",
                    "Termux opens and shows the install. The first aiogram 3 install can take 5–15 minutes."), 12.5f, C.TEXT3)
                    .apply { setPadding(dp(2), dp(8), 0, 0) })
            }
        }
        if (Termux.ready(this) && !checking) actions.addView(secondaryButton(t("Проверить снова", "Check again"), R.drawable.ic_refresh) {
            result = Analyzer.scan(bot); check()
        }, lp(top = dp(10)))
        box.addView(actions, lp(top = dp(20)))
    }

    render()
    val d = sheet(t("Анализ бота", "Bot analysis"), ScrollView(this).apply { addView(box) })
    d.setOnDismissListener { handler.removeCallbacksAndMessages(null) }
    check()
}

/** Input bar under the log: sends a line to the bot's input(). */
fun Activity.inputBar(botId: Long, onSent: () -> Unit): View {
    val bar = hbox().apply { gravity = android.view.Gravity.CENTER_VERTICAL }
    var hidden = false
    val field = inputField(t("Ответ для input() бота…", "Reply to the bot's input()…")).apply {
        typeface = F.mono; textSize = 14f
        imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEND
        isSingleLine = true
    }
    val eye = iconButton(R.drawable.ic_eye) {}
    fun applyHidden() {
        field.inputType = android.text.InputType.TYPE_CLASS_TEXT or
            (if (hidden) android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD else android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
        field.typeface = F.mono
        field.setSelection(field.text.length)
        (eye.getChildAt(0) as android.widget.ImageView).setImageResource(if (hidden) R.drawable.ic_eye_off else R.drawable.ic_eye)
    }
    eye.setOnClickListener { hidden = !hidden; applyHidden() }
    fun send() {
        val s = field.text.toString()
        if (!Runner.isRunning(botId)) {
            toast(t("Бот выключен", "The bot is off")); return
        }
        Termux.queueInput(botId, s)
        Store.appendLog(botId, "⌨ " + (if (hidden) "•".repeat(minOf(s.length, 8).coerceAtLeast(3)) else s) + "\n")
        field.setText("")
        onSent()
    }
    field.setOnEditorActionListener { _, _, _ -> send(); true }
    bar.addView(field, lp(0, weight = 1f))
    bar.addView(eye)
    bar.addView(iconButton(R.drawable.ic_send, C.ACCENT) { send() })
    applyHidden()
    return bar
}
