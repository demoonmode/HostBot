package app.hostbot

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import kotlin.concurrent.thread

class BotActivity : Activity() {
    private var botId = 0L
    private lateinit var bot: Bot
    private val handler = Handler(Looper.getMainLooper())

    private lateinit var avatar: ImageView
    private lateinit var nameText: TextView
    private lateinit var userText: TextView
    private lateinit var pillBox: FrameLayout
    private lateinit var actions: LinearLayout
    private lateinit var tabContent: FrameLayout
    private lateinit var tabs: Tabs
    private lateinit var logText: TextView
    private lateinit var logScroll: ScrollView
    private var libsField: EditText? = null
    private var lastLog = ""
    private var lastLogStamp = ""
    private var lastState = ""
    private var lastStatus = ""

    private val ticker = object : Runnable {
        override fun run() {
            refreshState(); if (tabs.current == 2) refreshLog()
            handler.postDelayed(this, 1000)
        }
    }

    companion object {
        const val REQ_MAIN = 10
        const val REQ_FILES = 11
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
        window.statusBarColor = C.BG
        window.navigationBarColor = C.BG
        botId = intent.getLongExtra("id", 0L)
        bot = Store.get(botId) ?: run { finish(); return }
        build()
        tabs.select(if (intent.getBooleanExtra("new", false)) 1 else 0)
    }

    override fun onResume() {
        super.onResume()
        if (!::bot.isInitialized) return
        lastState = ""
        handler.post(ticker)
        if (::tabs.isInitialized && tabs.current == 3) showTab(3) // back from permission settings
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(ticker)
        saveLibs()
    }

    private fun build() {
        val col = vbox().apply { setBackgroundColor(C.BG) }
        col.addView(topBar("", true))
        val page = vbox().apply { setPadding(dp(16), 0, dp(16), dp(32)) }

        val head = hbox()
        avatar = avatarView(bot, 64)
        head.addView(avatar)
        val names = vbox().apply { setPadding(dp(16), 0, 0, 0) }
        nameText = text(bot.name, 22f, C.TEXT, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        userText = text("@${bot.username}", 14f, C.TEXT2)
        pillBox = FrameLayout(this)
        names.addView(nameText); names.addView(userText); names.addView(pillBox, lp(top = dp(8)))
        head.addView(names, lp(0, weight = 1f))
        page.addView(head)

        actions = hbox()
        page.addView(actions, lp(top = dp(18)))

        tabs = Tabs(this, listOf(t("Обзор", "Overview"), t("Файлы", "Files"), t("Лог", "Log"), t("Таймер", "Timer"), t("Ещё", "More"))) { showTab(it) }
        page.addView(tabs.view, lp(top = dp(18)))
        tabContent = FrameLayout(this)
        page.addView(tabContent, lp(top = dp(12)))

        col.addView(ScrollView(this).apply { addView(page); isFillViewport = true }, lp(h = 0, weight = 1f))
        col.fitSystemBars()
        setContentView(col)
        refreshState()
    }

    private fun showTab(i: Int) {
        saveLibs()
        tabContent.removeAllViews()
        tabContent.addView(when (i) {
            0 -> overviewTab(); 1 -> filesTab(); 2 -> logTab(); 3 -> timerTab(); else -> moreTab()
        })
        if (i == 2) {
            lastLog = ""; refreshLog()
        }
    }

    // ------------------------------------------------------------------ state

    private fun refreshState() {
        val st = Runner.state(botId)
        val lost = Termux.isLost(botId)
        val key = "${st?.starting}:${st != null}:${st?.since?.let { uptime(it) }}:$lost"
        if (key == lastState) return
        lastState = key

        pillBox.removeAllViews()
        val wrap = FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT)
        pillBox.addView(when {
            st == null && lost -> pill(t("Нет связи с Termux", "No link to Termux"), C.AMBER, C.AMBER_BG)
            st?.starting == true -> pill(t("Включается…", "Starting…"), C.AMBER, C.AMBER_BG)
            st != null -> pill(t("Работает · ${uptime(st.since)}", "Running · ${uptime(st.since)}"), C.GREEN, C.GREEN_BG)
            else -> pill(t("Выключен", "Off"), C.TEXT2, C.SURFACE2)
        }, wrap)

        actions.removeAllViews()
        if (st == null) {
            actions.addView(primaryButton(t("Включить", "Start"), R.drawable.ic_power) { startBot() }, lp(0, weight = 1f))
            if (lost) {
                actions.addView(hgap(10))
                actions.addView(secondaryButton(t("Выключить", "Stop"), R.drawable.ic_stop, C.RED) { stopBot() })
            }
        } else {
            actions.addView(secondaryButton(t("Выключить", "Stop"), R.drawable.ic_power, C.RED) { stopBot() }, lp(0, weight = 1f))
            actions.addView(hgap(10))
            actions.addView(secondaryButton(t("Заново", "Restart"), R.drawable.ic_restart) { restart() })
        }
        // rebuild the tab only when the status itself changes, not every minute of uptime
        val status = "${st?.starting}:${st != null}:$lost"
        if (status != lastStatus) {
            val first = lastStatus.isEmpty()
            lastStatus = status
            if (!first && (tabs.current == 0 || tabs.current == 3)) showTab(tabs.current)
        }
    }

    private fun startBot() {
        saveLibs()
        Runner.start(this, botId)?.let { handleStartError(it) }
        lastState = ""
        refreshState()
    }

    private fun stopBot() {
        Runner.stop(this, botId)
        lastState = ""
        refreshState()
    }

    private fun restart() {
        Runner.stop(this, botId)
        handler.postDelayed({ startBot() }, 3500)
        toast(t("Перезапускаю…", "Restarting…"))
    }

    // ------------------------------------------------------------------ tabs

    private fun overviewTab(): View {
        val box = vbox()
        box.addView(secondaryButton(t("Анализ бота", "Analyze bot"), R.drawable.ic_analyze, C.ACCENT) {
            analysisSheet(bot) { showTab(tabs.current) }
        })
        box.addView(text(t("Библиотеки, токен и что не заработает на телефоне", "Libraries, token and what won't work on a phone"), 12.5f, C.TEXT3)
            .apply { setPadding(dp(2), dp(6), 0, dp(14)) })
        val fix = TokenFix.scan(bot)
        if (fix.needsFix) {
            val n = notice(R.drawable.ic_key, C.ACCENT, C.ACCENT_BG, t("В коде не тот токен", "Wrong token in the code"),
                t("Нашёл мест: ${fix.hits.size} — там заглушка или старый токен. Бот не запустится, пока это не исправить.",
                    "Found ${fix.hits.size} place(s) with a placeholder or an old token. The bot won't work until it's fixed."))
            n.addView(primaryButton(t("Починить токен", "Fix token"), R.drawable.ic_key) { tokenFixSheet(bot) { showTab(0) } }, lp(top = dp(12)))
            box.addView(n); box.addView(gap(14))
        }
        val g = Group(this)
        val st = Runner.state(botId)
        g.add(row(R.drawable.ic_file, t("Скрипт", "Script"), bot.script.ifEmpty { t("не выбран — прикрепи .py", "not chosen — attach a .py") }, trailing = chevron()) { tabs.select(1) })
        g.add(row(R.drawable.ic_power, t("Автозапуск", "Autostart"), if (bot.autostart) t("После перезагрузки телефона включится сам", "Starts by itself after the phone reboots") else t("Выключен", "Off"),
            trailing = switchView(bot.autostart) { bot.autostart = it; Store.save(bot) }))
        if (st != null && !st.starting) g.add(row(R.drawable.ic_check, t("Работает", "Running"), uptime(st.since), iconColor = C.GREEN))
        g.add(row(R.drawable.ic_timer, t("Таймер", "Timer"), timerSummary(), trailing = chevron()) { tabs.select(3) })
        box.addView(g.view)

        box.addView(sectionTitle("TERMUX"))
        val tg = Group(this)
        val ready = Termux.ready(this)
        tg.add(row(R.drawable.ic_terminal, if (ready) t("Termux готов", "Termux is ready") else t("Termux не настроен", "Termux is not set up"),
            if (ready) t("Бот работает в Termux, а HostBot его включает и выключает", "The bot runs in Termux, HostBot turns it on and off") else t("Нажми, чтобы настроить", "Tap to set up"),
            iconColor = if (ready) C.GREEN else C.AMBER, trailing = chevron()) {
            if (ready) termuxCheckSheet() else termuxSetupSheet()
        })
        box.addView(tg.view)
        box.addView(text(t("Библиотеки из import и requirements.txt Termux поставит сам при включении.", "Termux installs libraries from imports and requirements.txt by itself on start."), 13f, C.TEXT3)
            .apply { setPadding(dp(4), dp(8), dp(4), 0) })
        return box
    }

    private fun filesTab(): View {
        val box = vbox()
        val files = Store.codeFiles(botId)
        if (files.isNotEmpty()) {
            val g = Group(this)
            for (f in files) {
                val main = f.name == bot.script
                val tag = if (main) text(t("главный", "main").uppercase(), 11f, C.ACCENT, true).apply {
                    setPadding(dp(7), dp(3), dp(7), dp(3)); background = shape(C.ACCENT_BG, dpf(Rad.BTN))
                } else null
                g.add(row(R.drawable.ic_file, f.name, sizeStr(f.length()), if (main) C.ACCENT else C.TEXT2, trailing = tag) { fileMenu(f) })
            }
            box.addView(g.view)
        }
        val btns = vbox()
        btns.addView(primaryButton(if (bot.script.isEmpty()) t("Выбрать главный .py", "Choose main .py") else t("Заменить главный .py", "Replace main .py"), R.drawable.ic_attach) {
            pick(REQ_MAIN, false)
        })
        btns.addView(secondaryButton(t("Добавить файлы", "Add files"), R.drawable.ic_add) { pick(REQ_FILES, true) }, lp(top = dp(8)))
        box.addView(btns, lp(top = dp(if (files.isEmpty()) 0 else 14)))
        val tg = Group(this)
        tg.add(row(R.drawable.ic_folder, t("Папка бота в Termux", "Bot folder in Termux"),
            t("Базы данных, сессии и всё, что создал бот", "Databases, sessions and everything the bot created"), trailing = chevron()) { botFolderSheet(botId) })
        box.addView(tg.view, lp(top = dp(14)))
        box.addView(text(t("Рядом с главным файлом можно положить модули, config, .env, requirements.txt и базу данных. ", "Next to the main file you can put modules, config, .env, requirements.txt and a database. ") +
            t("Файлы больше 300 КБ в Termux не переносятся.", "Files over 300 KB are not copied to Termux."), 13f, C.TEXT3), lp(top = dp(12)))
        return box
    }

    private fun logTab(): View {
        val box = vbox()
        val bar = hbox()
        bar.addView(text(t("Вывод бота из Termux", "Bot output from Termux"), 13f, C.TEXT3), lp(0, weight = 1f))
        bar.addView(iconButton(R.drawable.ic_copy) { copy("log", Store.tailLog(botId), t("Лог скопирован", "Log copied")) })
        bar.addView(iconButton(R.drawable.ic_delete) { Store.logFile(botId).writeText(""); lastLog = "x"; refreshLog() })
        box.addView(bar)
        logText = text("", 11.5f, 0xFFC9D1D9.toInt()).apply {
            typeface = F.mono
            setTextIsSelectable(true)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setLineSpacing(0f, 1.15f)
        }
        logScroll = ScrollView(this).apply {
            background = shape(C.LOG_BG, dpf(Rad.CARD), 1, C.STROKE)
            addView(logText)
            isNestedScrollingEnabled = true
        }
        box.addView(logScroll, lp(h = (resources.displayMetrics.heightPixels * 0.48).toInt(), top = dp(4)))
        box.addView(inputBar(botId) { lastLog = "x"; refreshLog() }, lp(top = dp(8)))
        box.addView(text(t("Если бот спрашивает что-то через input() (например, номер и код для входа в юзербота) — отвечай здесь. Глаз скрывает ввод в логе.",
            "If the bot asks something via input() (e.g. phone and code for a userbot login), answer here. The eye hides your input in the log."), 12f, C.TEXT3)
            .apply { setPadding(dp(2), dp(6), 0, 0) })
        return box
    }

    private fun timerSummary(): String {
        val stop = Scheduler.stopAt(botId)
        val next = Scheduler.nextStartForBot(bot)
        return when {
            stop > 0 && Runner.isRunning(botId) -> t("Выключится ${Scheduler.formatTime(stop)}", "Stops ${Scheduler.formatTime(stop)}")
            next != null -> t("Включится ${Scheduler.formatTime(next)}", "Starts ${Scheduler.formatTime(next)}")
            else -> t("Не задан", "Not set")
        }
    }

    private fun timerTab(): View {
        val box = vbox()
        box.addView(notice(R.drawable.ic_info, C.BLUE, C.BLUE_BG, t("Бот публикует посты по времени?", "Does your bot post on a schedule?"),
            t("Ставь включение за 1 минуту до публикации и держи бота включённым хотя бы 5 минут. ", "Start it 1 minute before the post and keep it on for at least 5 minutes. ") +
                t("Например: пост в 12:00 → включать в 11:59 на 6 минут.", "Example: post at 12:00 → start at 11:59 for 6 minutes.")))

        val exact = Scheduler.canExact(this)
        val battery = getSystemService(android.os.PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
        if (!exact || !battery) {
            val n = notice(R.drawable.ic_warning, C.AMBER, C.AMBER_BG, t("Таймер может опаздывать", "The timer may be late"),
                t("Чтобы бот включался минута в минуту даже при выключенном экране, дай HostBot эти разрешения:",
                    "To start bots right on time even with the screen off, give HostBot these permissions:"))
            if (!exact) n.addView(secondaryButton(t("Будильники и напоминания", "Alarms & reminders")) {
                try {
                    startActivity(Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
                } catch (e: Exception) {
                    toast(t("Открой настройки приложения → «Будильники и напоминания»", "Open app settings → “Alarms & reminders”"))
                }
            }, lp(top = dp(12)))
            if (!battery) n.addView(secondaryButton(t("Без ограничений батареи", "No battery restrictions")) {
                try {
                    startActivity(Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
                } catch (e: Exception) {
                    startActivity(Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                }
            }, lp(top = dp(8)))
            box.addView(n, lp(top = dp(10)))
        }

        // --- quick timer
        box.addView(sectionTitle(t("ВЫКЛЮЧИТЬ ЧЕРЕЗ", "STOP AFTER")))
        val qg = Group(this)
        val stop = Scheduler.stopAt(botId)
        if (stop > 0 && Runner.isRunning(botId)) {
            qg.add(row(R.drawable.ic_timer, t("Выключится ${Scheduler.formatTime(stop)}", "Stops ${Scheduler.formatTime(stop)}"), t("Нажми, чтобы отменить таймер", "Tap to cancel the timer"),
                iconColor = C.GREEN) {
                Scheduler.clearStopAt(botId); Scheduler.reschedule(this); showTab(3)
            })
        }
        val quick = hbox()
        for ((label, min) in listOf(t("15 мин", "15 min") to 15, t("30 мин", "30 min") to 30, t("1 ч", "1 h") to 60, t("3 ч", "3 h") to 180)) {
            val chip = secondaryButton(label) { quickTimer(min) }.apply {
                setPadding(dp(4), dp(12), dp(4), dp(12))
                (getChildAt(childCount - 1) as TextView).apply { isSingleLine = true; textSize = 14f }
            }
            quick.addView(chip, lp(0, weight = 1f).apply { rightMargin = dp(6) })
        }
        quick.setPadding(dp(10), dp(10), dp(4), dp(10))
        qg.add(quick)
        qg.add(row(R.drawable.ic_add, t("Своё время…", "Custom…"), t("Сколько минут поработать", "How many minutes to run"), trailing = chevron()) { customQuickTimer() })
        box.addView(qg.view)
        box.addView(text(t("Если бот выключен — включится сейчас и выключится сам через выбранное время.", "If the bot is off, it starts now and stops by itself after the chosen time."), 13f, C.TEXT3)
            .apply { setPadding(dp(4), dp(8), dp(4), 0) })

        // --- schedule
        box.addView(sectionTitle(t("РАСПИСАНИЕ", "SCHEDULE")))
        val sg = Group(this)
        if (bot.schedule.isEmpty()) {
            sg.add(row(R.drawable.ic_timer, t("Расписания нет", "No schedule"), t("Добавь время — бот будет включаться сам", "Add a time and the bot will start by itself")))
        }
        bot.schedule.forEachIndexed { i, s ->
            sg.add(row(R.drawable.ic_timer, t("${s.time} · ${s.minutes} мин", "${s.time} · ${s.minutes} min"), Scheduler.daysText(s.days),
                iconColor = if (s.on) C.ACCENT else C.TEXT3,
                trailing = switchView(s.on) { on ->
                    s.on = on; Store.save(bot); Scheduler.reschedule(this)
                }) { editSchedule(i) })
        }
        box.addView(sg.view)
        Scheduler.nextStartForBot(bot)?.let {
            box.addView(text(t("Следующее включение: ${Scheduler.formatTime(it)}", "Next start: ${Scheduler.formatTime(it)}"), 13.5f, C.ACCENT).apply { setPadding(dp(4), dp(8), 0, 0) })
        }
        box.addView(primaryButton(t("Добавить время", "Add time"), R.drawable.ic_add) { editSchedule(-1) }, lp(top = dp(12)))
        return box
    }

    private fun quickTimer(minutes: Int) {
        if (!Runner.isRunning(botId)) {
            val err = Runner.start(this, botId)
            if (err != null) {
                handleStartError(err); return
            }
        }
        Scheduler.setStopAt(botId, System.currentTimeMillis() + minutes * 60_000L)
        Scheduler.reschedule(this)
        toast(t("Выключится через $minutes мин", "Stops in $minutes min"))
        lastState = ""; refreshState(); showTab(3)
    }

    private fun customQuickTimer() {
        val box = vbox()
        val f = inputField(t("минут, например 45", "minutes, e.g. 45")).apply { inputType = android.text.InputType.TYPE_CLASS_NUMBER }
        box.addView(f)
        val d = sheet(t("Сколько минут поработать?", "How many minutes to run?"), box, t("Готово", "Done"), null, t("Отмена", "Cancel"))
        d.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val m = f.text.toString().toIntOrNull()
            if (m == null || m < 1 || m > 7 * 24 * 60) {
                f.error = t("Число минут от 1", "Minutes, 1 or more"); return@setOnClickListener
            }
            d.dismiss(); quickTimer(m)
        }
    }

    /** Add (index = -1) or edit a schedule entry. */
    private fun editSchedule(index: Int) {
        val s = if (index >= 0) bot.schedule[index].copy() else Sched("11:59", 6, 0, true)
        val box = vbox()
        val timeBtn = secondaryButton(s.time) {}
        val timeLabel = timeBtn.getChildAt(timeBtn.childCount - 1) as TextView
        timeLabel.textSize = 28f
        timeBtn.setOnClickListener {
            android.app.TimePickerDialog(this, android.R.style.Theme_Material_Dialog_Alert, { _, h, m ->
                s.time = "%02d:%02d".format(h, m); timeLabel.text = s.time
            }, s.hour, s.minute, true).show()
        }
        box.addView(text(t("Во сколько включать", "Start at"), 13f, C.TEXT3))
        box.addView(timeBtn, lp(top = dp(6)))

        box.addView(text(t("Сколько минут работать", "Run for (minutes)"), 13f, C.TEXT3), lp(top = dp(16)))
        val mins = inputField("6").apply {
            inputType = android.text.InputType.TYPE_CLASS_NUMBER; setText(s.minutes.toString())
        }
        box.addView(mins, lp(top = dp(6)))

        box.addView(text(t("Дни", "Days"), 13f, C.TEXT3), lp(top = dp(16)))
        val daysRow = hbox()
        val chips = mutableListOf<TextView>()
        fun paint() {
            chips.forEachIndexed { i, c ->
                val on = s.days == 0 || (s.days shr i) and 1 == 1
                c.background = shape(if (on) C.ACCENT_BG else C.SURFACE, dpf(Rad.BTN), dp(1), if (on) C.ACCENT else C.STROKE)
                c.setTextColor(if (on) C.ACCENT else C.TEXT2)
            }
        }
        for (i in 0..6) {
            val c = text(Scheduler.dayName(i), 13f, C.TEXT2, true).apply {
                gravity = android.view.Gravity.CENTER
                setPadding(0, dp(9), 0, dp(9))
                setOnClickListener {
                    var mask = if (s.days == 0) 0b1111111 else s.days
                    mask = mask xor (1 shl i)
                    s.days = if (mask == 0b1111111 || mask == 0) 0 else mask
                    paint()
                }
            }
            chips += c
            daysRow.addView(c, lp(0, weight = 1f).apply { rightMargin = if (i < 6) dp(4) else 0 })
        }
        paint()
        box.addView(daysRow, lp(top = dp(6)))
        box.addView(text(t("Все дни выбраны — значит каждый день", "All days selected means every day"), 12f, C.TEXT3), lp(top = dp(6)))

        var dlg: android.app.AlertDialog? = null
        if (index >= 0) {
            box.addView(secondaryButton(t("Удалить это время", "Delete this time"), R.drawable.ic_delete, C.RED) {
                bot.schedule.removeAt(index); Store.save(bot); Scheduler.reschedule(this)
                dlg?.dismiss(); showTab(3)
            }, lp(top = dp(18)))
        }
        val d = sheet(if (index >= 0) t("Изменить время", "Edit time") else t("Новое время", "New time"), android.widget.ScrollView(this).apply { addView(box) },
            t("Сохранить", "Save"), null, t("Отмена", "Cancel"))
        dlg = d
        d.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val m = mins.text.toString().toIntOrNull()
            if (m == null || m < 1 || m > 24 * 60) {
                mins.error = t("От 1 до 1440 минут", "From 1 to 1440 minutes"); return@setOnClickListener
            }
            s.minutes = m
            if (index >= 0) bot.schedule[index] = s else bot.schedule.add(s)
            bot.schedule.sortBy { it.time }
            Store.save(bot)
            Scheduler.reschedule(this)
            d.dismiss(); showTab(3)
            Scheduler.nextStart(s, System.currentTimeMillis())?.let { toast(t("Включится ${Scheduler.formatTime(it)} на $m мин", "Starts ${Scheduler.formatTime(it)} for $m min")) }
        }
    }

    private fun moreTab(): View {
        val box = vbox()
        box.addView(sectionTitle(t("ДОП. БИБЛИОТЕКИ", "EXTRA LIBRARIES")).apply { setPadding(dp(4), 0, 0, dp(8)) })
        box.addView(text(t("Обычно не нужно — Termux сам ставит всё из import и requirements.txt. Сюда — если нужна конкретная версия или что-то особенное.", "Usually not needed — Termux installs everything from imports and requirements.txt. Use this for a specific version or something unusual."),
            13f, C.TEXT3).apply { setPadding(dp(4), 0, dp(4), dp(8)) })
        val f = inputField(t("например: yt-dlp[default] aiogram==3.20.0", "e.g. yt-dlp[default] aiogram==3.20.0"), true).apply { setText(bot.libs); minLines = 2 }
        libsField = f
        box.addView(f)

        box.addView(sectionTitle(t("ДРУГОЕ", "OTHER")))
        val g = Group(this)
        g.add(row(R.drawable.ic_refresh, t("Обновить имя и аватарку", "Refresh name and avatar"), null) { refreshFromTg() })
        g.add(row(R.drawable.ic_key, t("Сменить токен", "Change token"), null) { changeToken() })
        g.add(row(R.drawable.ic_delete, t("Удалить бота", "Delete bot"), null, iconColor = C.RED, titleColor = C.RED) { confirmDelete() })
        box.addView(g.view)
        return box
    }

    // ------------------------------------------------------------------ log

    private fun refreshLog() {
        if (!::logText.isInitialized) return
        // read the file only when it changed (the ticker runs every second)
        val f = Store.logFile(botId)
        val stamp = "${f.length()}:${f.lastModified()}"
        if (stamp == lastLogStamp && lastLog.isNotEmpty()) return
        lastLogStamp = stamp
        val t = Store.tailLog(botId)
        if (t == lastLog) return
        val atBottom = !logScroll.canScrollVertically(1)
        lastLog = t
        logText.text = t.ifEmpty { t("Здесь появится вывод бота: print(), ошибки и сообщения HostBot.", "The bot's output shows up here: print(), errors and HostBot messages.") }
        if (atBottom) logScroll.post { logScroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    // ------------------------------------------------------------------ files

    private fun sizeStr(n: Long) = when {
        n < 1024 -> t("$n Б", "$n B"); n < 1024 * 1024 -> t("${n / 1024} КБ", "${n / 1024} KB"); else -> t("${n / 1024 / 1024} МБ", "${n / 1024 / 1024} MB")
    }

    private fun fileMenu(f: File) {
        val box = vbox()
        val g = Group(this)
        var d: android.app.AlertDialog? = null
        if (f.name.endsWith(".py") && f.name != bot.script) g.add(row(R.drawable.ic_play, t("Сделать главным", "Make main"), null) {
            bot.script = f.name; Store.save(bot); d?.dismiss(); showTab(tabs.current)
        })
        g.add(row(R.drawable.ic_delete, t("Удалить файл", "Delete file"), null, iconColor = C.RED, titleColor = C.RED) {
            f.delete()
            if (f.name == bot.script) {
                bot.script = ""; Store.save(bot)
            }
            d?.dismiss(); showTab(tabs.current)
        })
        box.addView(g.view)
        d = sheet(f.name, box)
    }

    private fun pick(req: Int, multiple: Boolean) {
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE); type = "*/*"; putExtra(Intent.EXTRA_ALLOW_MULTIPLE, multiple)
        }, req)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data == null) return
        val uris = mutableListOf<Uri>()
        data.clipData?.let { cd -> for (i in 0 until cd.itemCount) uris += cd.getItemAt(i).uri }
        if (uris.isEmpty()) data.data?.let { uris += it }
        var lastName: String? = null
        for (u in uris) {
            val name = displayName(u)?.replace(Regex("[/\\\\\\t\\n]"), "_")?.trim() ?: continue
            if (name.isEmpty() || name == "." || name == "..") continue
            if (requestCode == REQ_MAIN && !name.endsWith(".py")) {
                toast(t("Нужен файл .py", "A .py file is required")); continue
            }
            try {
                contentResolver.openInputStream(u)?.use { inp -> File(Store.codeDir(botId), name).outputStream().use { inp.copyTo(it) } }
                lastName = name
            } catch (e: Exception) {
                toast(t("Не удалось скопировать $name", "Couldn't copy $name"))
            }
        }
        if (requestCode == REQ_MAIN && lastName != null) {
            bot.script = lastName; Store.save(bot)
            if (Runner.isRunning(botId)) toast(t("Нажми «Заново», чтобы бот подхватил новые файлы", "Tap “Restart” so the bot picks up the new files"))
        } else {
            if (bot.script.isBlank()) Store.codeFiles(botId).firstOrNull { it.name.endsWith(".py") }?.let { bot.script = it.name; Store.save(bot) }
            if (Runner.isRunning(botId) && lastName != null) toast(t("Нажми «Заново», чтобы бот подхватил новые файлы", "Tap “Restart” so the bot picks up the new files"))
        }
        showTab(tabs.current)
        // new files may have a placeholder instead of the token
        if (lastName != null && TokenFix.scan(bot).needsFix) tokenFixSheet(bot) { showTab(tabs.current) }
    }

    private fun displayName(u: Uri): String? {
        contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) return c.getString(0)
        }
        return u.lastPathSegment?.substringAfterLast('/')
    }

    // ------------------------------------------------------------------ other

    private fun saveLibs() {
        val f = libsField ?: return
        if (!f.isAttachedToWindow) return
        val v = f.text.toString().trim()
        if (v != bot.libs) {
            bot.libs = v; Store.save(bot)
        }
    }

    private fun refreshFromTg() {
        toast(t("Обновляю…", "Refreshing…"))
        thread {
            try {
                val info = Tg.getMe(bot.token)
                bot.name = info.name; bot.username = info.username; Store.save(bot)
                Store.avatar(botId).delete()
                Tg.downloadAvatar(bot.token, botId, Store.avatar(botId))
                runOnUiThread {
                    nameText.text = bot.name; userText.text = "@${bot.username}"
                    avatar.setImageBitmap(avatarBitmap(this, bot, dp(64)))
                }
            } catch (e: Exception) {
                runOnUiThread { toast(e.message ?: t("Ошибка", "Error")) }
            }
        }
    }

    private fun changeToken() {
        val box = vbox()
        val field = inputField(t("новый токен", "new token"))
        val status = text("", 13f, C.RED)
        box.addView(field); box.addView(status, lp(top = dp(6)))
        val d = sheet(t("Сменить токен", "Change token"), box, t("Сохранить", "Save"), null, t("Отмена", "Cancel"))
        d.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val token = field.text.toString().trim()
            status.setTextColor(C.TEXT2); status.text = t("Проверяю…", "Checking…")
            thread {
                try {
                    val info = Tg.getMe(token)
                    runOnUiThread {
                        if (info.id != botId) {
                            status.setTextColor(C.RED); status.text = t("Это токен другого бота (@${info.username})", "This is another bot's token (@${info.username})")
                        } else {
                            bot.token = token; Store.save(bot); d.dismiss(); toast(t("Токен сохранён", "Token saved"))
                            // the old token may still be written in the code
                            if (TokenFix.scan(bot).needsFix) tokenFixSheet(bot) { showTab(tabs.current) }
                        }
                    }
                } catch (e: Exception) {
                    runOnUiThread { status.setTextColor(C.RED); status.text = e.message ?: t("Ошибка", "Error") }
                }
            }
        }
    }

    private fun confirmDelete() {
        sheet(t("Удалить ${bot.name}?", "Delete ${bot.name}?"), text(t("Скрипт, файлы и лог удалятся из HostBot. Сам бот в Telegram останется.", "The script, files and log will be removed from HostBot. The bot itself stays in Telegram."), 14.5f, C.TEXT2),
            t("Удалить", "Delete"), {
                Runner.stop(this, botId)
                Store.delete(botId)
                finish()
            }, t("Отмена", "Cancel"))
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_TERMUX_PERMISSION)
            toast(if (Termux.hasPermission(this)) t("Готово, HostBot может управлять Termux", "Done, HostBot can control Termux") else t("Без разрешения HostBot не сможет включать ботов", "Without this permission HostBot can't start bots"))
        lastState = ""
        refreshState()
    }
}
