package app.hostbot

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.widget.LinearLayout
import android.widget.Toast

const val REQ_TERMUX_PERMISSION = 77

fun Activity.toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

fun Activity.copy(label: String, value: String, done: String = t("Скопировано", "Copied")) {
    getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(label, value))
    Toast.makeText(this, done, Toast.LENGTH_SHORT).show()
}

/** What to do when Runner.start returns an error. */
fun Activity.handleStartError(code: String) {
    when (code) {
        Runner.E_TERMUX_MISSING, Runner.E_TERMUX_PERMISSION -> termuxSetupSheet()
        else -> toast(code)
    }
}

/** Step-by-step Termux setup with download links. */
fun Activity.termuxSetupSheet() {
    val installed = Termux.installed(this)
    val permitted = Termux.hasPermission(this)
    val box = vbox()

    fun step(n: Int, done: Boolean, title: String, body: String?): LinearLayout {
        val r = hbox().apply { gravity = android.view.Gravity.TOP }
        val badge = text(if (done) "✓" else "$n", 13f, if (done) C.ON_ACCENT else C.TEXT, true).apply {
            gravity = android.view.Gravity.CENTER
            background = shape(if (done) C.ACCENT else C.SURFACE2, dpf(Rad.BTN))
        }
        r.addView(badge, LinearLayout.LayoutParams(dp(26), dp(26)))
        val t = vbox().apply { setPadding(dp(12), dp(2), 0, 0) }
        t.addView(text(title, 15f, if (done) C.TEXT2 else C.TEXT, true))
        if (body != null) t.addView(text(body, 13.5f, C.TEXT2), lp(top = dp(3)))
        r.addView(t, lp(0, weight = 1f))
        return r
    }

    box.addView(step(1, installed, t("Установи Termux", "Install Termux"), t("Только из F-Droid или GitHub — в Google Play старая версия, она не подойдёт", "Only from F-Droid or GitHub — the Google Play version is outdated and won't work")))
    if (!installed) {
        val links = hbox()
        links.addView(secondaryButton("F-Droid", R.drawable.ic_download) { Termux.openLink(this, Termux.FDROID) }, lp(0, weight = 1f))
        links.addView(hgap(8))
        links.addView(secondaryButton("GitHub", R.drawable.ic_download) { Termux.openLink(this, Termux.GITHUB) }, lp(0, weight = 1f))
        box.addView(links, lp(top = dp(10)))
    }
    box.addView(step(2, false, t("Один раз вставь команду в Termux", "Paste the command into Termux once"), t("Разрешит HostBot отдавать команды, обновит Termux и поставит Python, ffmpeg и Node.js (несколько минут)", "Lets HostBot send commands, updates Termux and installs Python, ffmpeg and Node.js (a few minutes)")), lp(top = dp(18)))
    box.addView(text(Termux.SETUP_COMMAND, 12f, C.TEXT2).apply {
        typeface = F.mono
        setTextIsSelectable(true)
        setPadding(dp(12), dp(10), dp(12), dp(10))
        background = shape(C.LOG_BG, dpf(Rad.CARD), 1, C.STROKE)
    }, lp(top = dp(10)))
    val cmdBtns = hbox()
    cmdBtns.addView(secondaryButton(t("Копировать", "Copy"), R.drawable.ic_copy) { copy("Termux", Termux.SETUP_COMMAND, t("Команда скопирована", "Command copied")) }, lp(0, weight = 1f))
    if (installed) {
        cmdBtns.addView(hgap(8))
        cmdBtns.addView(secondaryButton(t("Открыть Termux", "Open Termux"), R.drawable.ic_open) { Termux.openApp(this) }, lp(0, weight = 1f))
    }
    box.addView(cmdBtns, lp(top = dp(8)))
    box.addView(step(3, permitted, t("Разреши HostBot управлять Termux", "Allow HostBot to control Termux"), null), lp(top = dp(18)))
    if (!permitted) {
        box.addView(primaryButton(t("Разрешить", "Allow"), R.drawable.ic_key) {
            if (!Termux.installed(this)) toast(t("Сначала установи Termux", "Install Termux first"))
            else requestPermissions(arrayOf(Termux.PERMISSION), REQ_TERMUX_PERMISSION)
        }, lp(top = dp(10)))
    }
    box.addView(step(4, false, t("Отключи для Termux экономию батареи", "Turn off battery saving for Termux"), t("Настройки Android → Приложения → Termux → Батарея → Без ограничений", "Android Settings → Apps → Termux → Battery → Unrestricted")), lp(top = dp(18)))
    box.addView(step(5, false, t("Проверь, что всё работает", "Check that everything works"), null), lp(top = dp(18)))
    box.addView(primaryButton(t("Проверить Termux", "Check Termux"), R.drawable.ic_check) { termuxCheckSheet() }, lp(top = dp(10)))
    box.addView(text(t("Если боту нужно компилировать библиотеки (pip пишет про clang или Rust), вставь ещё одну команду (~1 ГБ):", "If your bot needs to compile libraries (pip mentions clang or Rust), paste one more command (~1 GB):"), 13f, C.TEXT3),
        lp(top = dp(18)))
    box.addView(text(Termux.EXTRA_COMMAND, 12f, C.TEXT2).apply {
        typeface = F.mono; setTextIsSelectable(true)
        setPadding(dp(12), dp(10), dp(12), dp(10)); background = shape(C.LOG_BG, dpf(Rad.CARD), 1, C.STROKE)
        setOnClickListener { copy("Termux", Termux.EXTRA_COMMAND, t("Команда скопирована", "Command copied")) }
    }, lp(top = dp(8)))
    sheet(t("Настройка Termux", "Termux setup"), android.widget.ScrollView(this).apply { addView(box) })
}

/** Sends a check to Termux and shows what is set up and what isn't. */
fun Activity.termuxCheckSheet() {
    if (!Termux.installed(this)) { toast(t("Termux не установлен", "Termux is not installed")); return }
    if (!Termux.hasPermission(this)) { toast(t("Сначала разреши HostBot управлять Termux", "First allow HostBot to control Termux")); return }
    val box = vbox()
    val status = text(t("Спрашиваю Termux…", "Asking Termux…"), 14.5f, C.TEXT2)
    box.addView(status)
    val list = vbox()
    box.addView(list, lp(top = dp(8)))
    sheet(t("Проверка Termux", "Termux check"), box)
    if (!Termux.runCheck(this)) {
        status.text = t("Termux не принял команду", "Termux didn't accept the command"); status.setTextColor(C.RED); return
    }
    val h = android.os.Handler(mainLooper)
    var tries = 0
    val poll = object : Runnable {
        override fun run() {
            val f = Termux.checkFile(this@termuxCheckSheet)
            if (f.exists()) {
                val t = f.readText()
                list.removeAllViews()
                if (t.startsWith("ERR:")) {
                    status.text = t.removePrefix("ERR:"); status.setTextColor(C.RED)
                    return
                }
                status.text = t("Termux отвечает", "Termux responds"); status.setTextColor(C.GREEN)
                for (line in t.lines().filter { it.count { c -> c == '=' } >= 2 }) {
                    val (name, state, detail) = line.split("=", limit = 3)
                    val bad = state != "ok"
                    val optional = name == "ffmpeg" || name == "nodejs"
                    val shown = when (state) {
                        "ok" -> if (name == "allow-external-apps") t("да", "yes") else detail.ifBlank { t("есть", "installed") }
                        "broken" -> t("сломан", "broken") + " — $detail"
                        else -> t("НЕТ", "MISSING")
                    }
                    val r = hbox().apply { setPadding(0, dp(6), 0, dp(6)) }
                    r.addView(icon(if (bad) R.drawable.ic_warning else R.drawable.ic_check,
                        if (!bad) C.GREEN else if (optional) C.AMBER else C.RED, 18))
                    r.addView(hgap(10))
                    r.addView(text("$name: $shown" + if (bad && optional) t(" (нужно не всем ботам)", " (not every bot needs it)") else "", 14f, C.TEXT))
                    list.addView(r)
                }
                return
            }
            if (++tries > 30) {
                status.text = t("Termux не ответил за 15 секунд. Открой Termux один раз и попробуй снова", "Termux didn't answer in 15 seconds. Open Termux once and try again")
                status.setTextColor(C.AMBER); return
            }
            h.postDelayed(this, 500)
        }
    }
    h.postDelayed(poll, 500)
}
