package app.hostbot

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private lateinit var listBox: LinearLayout
    private lateinit var summary: TextView
    private lateinit var banners: LinearLayout
    private val handler = Handler(Looper.getMainLooper())
    private var lastSnapshot = ""
    private val ticker = object : Runnable {
        override fun run() {
            refresh(); handler.postDelayed(this, 2000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
        window.statusBarColor = C.BG
        window.navigationBarColor = C.BG
        build()
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        ControlService.sync(this)
        Scheduler.reschedule(this)
    }

    override fun onResume() {
        super.onResume()
        lastSnapshot = ""
        handler.post(ticker)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(ticker)
    }

    private fun build() {
        val root = FrameLayout(this).apply { setBackgroundColor(C.BG) }
        val column = vbox()
        val bar = topBar("HostBot", false, R.drawable.ic_settings to {
            startActivity(Intent(this, SettingsActivity::class.java))
        })
        bar.addView(ImageView(this).apply { setImageResource(R.drawable.ic_logo) },
            1, LinearLayout.LayoutParams(dp(30), dp(30)).apply { rightMargin = dp(10) })
        column.addView(bar)
        val content = vbox().apply { setPadding(dp(16), 0, dp(16), dp(110)) }
        summary = text("", 14f, C.TEXT2).apply { setPadding(dp(4), 0, 0, dp(6)) }
        content.addView(summary)
        banners = vbox()
        content.addView(banners)
        listBox = vbox()
        content.addView(listBox, lp(top = dp(8)))
        content.addView(text("HostBot by $AUTHOR · t.me/fundown", 12.5f, C.TEXT3).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(28), 0, dp(96)) // room for the "+" button
            setOnClickListener { Termux.openLink(this@MainActivity, CHANNEL_URL) }
        })
        column.addView(ScrollView(this).apply { addView(content) }, lp(h = 0, weight = 1f))
        root.addView(column)

        val fab = FrameLayout(this).apply {
            elevation = dpf(6f)
            pressable(shape(C.ACCENT, dpf(Rad.CARD)), dpf(Rad.CARD))
            addView(icon(R.drawable.ic_add, C.ON_ACCENT, 26), FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER))
            setOnClickListener { addBotDialog() }
        }
        root.addView(fab, FrameLayout.LayoutParams(dp(60), dp(60), Gravity.END or Gravity.BOTTOM).apply {
            rightMargin = dp(20); bottomMargin = dp(28)
        })
        root.fitSystemBars()
        setContentView(root)
    }

    private fun ignoringBattery() =
        getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)

    private fun refresh() {
        val bots = Store.all()
        val states = bots.associate { it.id to Runner.state(it.id) }
        val snap = bots.joinToString {
            "${it.id}:${it.name}:${it.script}:${states[it.id]?.starting}:${states[it.id] != null}:${Termux.isLost(it.id)}:" +
                "${states[it.id]?.since?.let { s -> uptime(s) }}:${Scheduler.stopAt(it.id)}:${Scheduler.nextStartForBot(it)}:" +
                "${Store.avatar(it.id).lastModified()}"
        } + ignoringBattery() + Termux.installed(this) + Termux.hasPermission(this)
        if (snap == lastSnapshot) return
        lastSnapshot = snap

        val running = states.values.count { it != null }
        summary.text = when {
            bots.isEmpty() -> ""
            running == 0 -> t("${bots.size} ${plural(bots.size, "бот", "бота", "ботов")} · все выключены",
                "${bots.size} ${if (bots.size == 1) "bot" else "bots"} · all off")
            else -> t("Работает $running из ${bots.size}", "$running of ${bots.size} running")
        }

        banners.removeAllViews()
        if (!Termux.ready(this)) {
            val n = notice(R.drawable.ic_terminal, C.BLUE, C.BLUE_BG,
                if (!Termux.installed(this)) t("Боты работают в Termux — установи его", "Bots run in Termux — install it") else t("Разреши HostBot управлять Termux", "Allow HostBot to control Termux"),
                t("Один раз: скачать Termux, вставить в него команду и нажать «Разрешить». Это займёт пару минут.", "Once: download Termux, paste a command into it and tap “Allow”. It takes a couple of minutes."))
            n.addView(primaryButton(t("Настроить Termux", "Set up Termux"), R.drawable.ic_terminal) { termuxSetupSheet() }, lp(top = dp(12)))
            banners.addView(n, lp(top = dp(8)))
        }
        if (!ignoringBattery()) {
            val n = notice(R.drawable.ic_battery, C.AMBER, C.AMBER_BG, t("Android может останавливать ботов", "Android may stop your bots"),
                t("Разреши HostBot и Termux работать без ограничений батареи.", "Let HostBot and Termux run without battery restrictions."))
            n.addView(secondaryButton(t("Разрешить для HostBot", "Allow for HostBot")) { askBattery() }, lp(top = dp(12)))
            banners.addView(n, lp(top = dp(8)))
        }

        listBox.removeAllViews()
        if (bots.isEmpty()) {
            listBox.addView(emptyState(), lp(top = dp(40)))
            return
        }
        val g = Group(this)
        for (b in bots) g.add(botRow(b, states[b.id]))
        listBox.addView(g.view)
    }

    private fun emptyState(): View = vbox().apply {
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(dp(24), dp(24), dp(24), dp(24))
        addView(ImageView(context).apply { setImageResource(R.drawable.ic_logo) }, LinearLayout.LayoutParams(dp(72), dp(72)))
        addView(text(t("Здесь будут твои боты", "Your bots will be here"), 18f, C.TEXT, true).apply { gravity = Gravity.CENTER }, lp(top = dp(16)))
        addView(text(t("Нажми «+», вставь токен от @BotFather и прикрепи .py файл. Включать и выключать — одной кнопкой.", "Tap “+”, paste a token from @BotFather and attach a .py file. One button turns it on and off."),
            14f, C.TEXT2).apply { gravity = Gravity.CENTER }, lp(top = dp(6)))
    }

    private fun botRow(b: Bot, st: Runner.RunState?): View {
        val r = hbox().apply {
            setPadding(dp(14), dp(12), dp(10), dp(12))
            pressable(null)
            setOnClickListener { startActivity(Intent(this@MainActivity, BotActivity::class.java).putExtra("id", b.id)) }
        }
        r.addView(avatarView(b, 46))
        val info = vbox().apply { setPadding(dp(14), 0, dp(8), 0) }
        info.addView(text(b.name, 16f, C.TEXT, true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
        val (label, color) = when {
            st == null && Termux.isLost(b.id) -> t("Нет связи с Termux", "No link to Termux") to C.AMBER
            st?.starting == true -> t("Включается…", "Starting…") to C.AMBER
            st != null && Scheduler.stopAt(b.id) > 0 -> t("Работает · до ${Scheduler.formatClock(Scheduler.stopAt(b.id))}", "Running · until ${Scheduler.formatClock(Scheduler.stopAt(b.id))}") to C.GREEN
            st != null -> t("Работает · ${uptime(st.since)}", "Running · ${uptime(st.since)}") to C.GREEN
            b.script.isBlank() -> t("Нет скрипта", "No script") to C.TEXT3
            else -> (Scheduler.nextStartForBot(b)?.let { t("Выключен · включится ${Scheduler.formatTime(it)}", "Off · starts ${Scheduler.formatTime(it)}") } ?: t("Выключен", "Off")) to C.TEXT2
        }
        val line = hbox()
        line.addView(View(this).apply { background = oval(color) }, LinearLayout.LayoutParams(dp(7), dp(7)))
        line.addView(hgap(7))
        line.addView(text(label, 13f, color))
        info.addView(line, lp(top = dp(4)))
        r.addView(info, lp(0, weight = 1f))
        r.addView(powerButton(st != null) { toggle(b) })
        return r
    }

    private fun powerButton(on: Boolean, onClick: () -> Unit): View = FrameLayout(this).apply {
        val bg = if (on) shape(C.ACCENT_BG, dpf(Rad.CARD), dp(1), C.ACCENT) else shape(C.SURFACE2, dpf(Rad.CARD), dp(1), C.STROKE)
        pressable(bg, dpf(Rad.CARD))
        addView(icon(R.drawable.ic_power, if (on) C.ACCENT else C.TEXT2, 22),
            FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
        layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
        setOnClickListener { onClick() }
    }

    private fun toggle(b: Bot) {
        Runner.toggle(this, b.id)?.let { handleStartError(it) }
        lastSnapshot = ""
        refresh()
        handler.postDelayed({ lastSnapshot = ""; refresh() }, 800)
    }

    private fun addBotDialog() {
        val box = vbox()
        box.addView(text(t("Токен выдаёт @BotFather, когда создаёшь бота", "@BotFather gives you the token when you create a bot"), 14f, C.TEXT2))
        val field = inputField("123456789:AAH…")
        box.addView(field, lp(top = dp(12)))
        val status = text("", 13f, C.RED)
        box.addView(status, lp(top = dp(6)))
        val d = sheet(t("Новый бот", "New bot"), box, t("Добавить", "Add"), null, t("Отмена", "Cancel"))
        d.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener { btn ->
            val token = field.text.toString().trim()
            if (!Regex("^\\d+:[\\w-]{20,}$").matches(token)) {
                status.text = t("Это не похоже на токен", "This doesn't look like a token"); return@setOnClickListener
            }
            btn.isEnabled = false
            status.setTextColor(C.TEXT2); status.text = t("Проверяю токен…", "Checking token…")
            thread {
                try {
                    val info = Tg.getMe(token)
                    val bot = Store.get(info.id)?.apply { name = info.name; username = info.username; this.token = token } ?: info
                    Store.save(bot)
                    Tg.downloadAvatar(token, bot.id, Store.avatar(bot.id))
                    runOnUiThread {
                        d.dismiss()
                        startActivity(Intent(this, BotActivity::class.java).putExtra("id", bot.id).putExtra("new", true))
                    }
                } catch (e: Exception) {
                    runOnUiThread {
                        btn.isEnabled = true
                        status.setTextColor(C.RED)
                        status.text = if (e is Tg.TgError) e.message else t("Нет связи с Telegram", "Can't reach Telegram")
                    }
                }
            }
        }
    }

    private fun askBattery() {
        try {
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        } catch (e: Exception) {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        lastSnapshot = ""
        refresh()
    }
}
