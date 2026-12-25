package app.hostbot

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class SettingsActivity : Activity() {
    private lateinit var page: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
        window.statusBarColor = C.BG
        window.navigationBarColor = C.BG
        val col = vbox().apply { setBackgroundColor(C.BG) }
        col.addView(topBar(t("Настройки", "Settings"), true))
        page = vbox().apply { setPadding(dp(16), 0, dp(16), dp(32)) }
        col.addView(ScrollView(this).apply { addView(page) }, lp(h = 0, weight = 1f))
        col.fitSystemBars()
        setContentView(col)
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun render() {
        page.removeAllViews()

        // --- Termux
        page.addView(sectionTitle("TERMUX").apply { setPadding(dp(4), dp(4), 0, dp(8)) })
        val tg = Group(this)
        val installed = Termux.installed(this)
        val permitted = Termux.hasPermission(this)
        val (status, color) = when {
            !installed -> t("Не установлен", "Not installed") to C.AMBER
            !permitted -> t("Установлен, но HostBot не разрешено им управлять", "Installed, but HostBot isn't allowed to control it") to C.AMBER
            else -> t("Готов — боты работают в Termux", "Ready — bots run in Termux") to C.GREEN
        }
        tg.add(row(R.drawable.ic_terminal, t("Состояние", "Status"), status, iconColor = color))
        tg.add(row(R.drawable.ic_info, t("Настройка по шагам", "Step-by-step setup"), t("Ссылки на скачивание и команда настройки", "Download links and setup command"), trailing = chevron()) {
            termuxSetupSheet()
        })
        if (installed && permitted) tg.add(row(R.drawable.ic_check, t("Проверить Termux", "Check Termux"), t("Что установлено и разрешено", "What's installed and allowed"),
            trailing = chevron()) { termuxCheckSheet() })
        if (!installed) {
            tg.add(row(R.drawable.ic_download, t("Скачать с F-Droid", "Download from F-Droid"), null, trailing = icon(R.drawable.ic_open, C.TEXT3, 18)) {
                Termux.openLink(this, Termux.FDROID)
            })
            tg.add(row(R.drawable.ic_download, t("Скачать с GitHub", "Download from GitHub"), null, trailing = icon(R.drawable.ic_open, C.TEXT3, 18)) {
                Termux.openLink(this, Termux.GITHUB)
            })
        } else {
            tg.add(row(R.drawable.ic_open, t("Открыть Termux", "Open Termux"), null) { Termux.openApp(this) })
        }
        page.addView(tg.view)

        // --- Remote
        page.addView(sectionTitle(t("УПРАВЛЕНИЕ ИЗ TELEGRAM", "CONTROL FROM TELEGRAM")))
        val rg = Group(this)
        val on = Prefs.remoteEnabled(this)
        rg.add(row(R.drawable.ic_server, t("Плагин HostBot", "HostBot plugin"), t("Для exteraGram и AyuGram: включать и выключать ботов прямо из чата", "For exteraGram and AyuGram: turn bots on and off right from the chat"),
            trailing = switchView(on) {
                Prefs.setRemoteEnabled(this, it)
                ControlService.sync(this)
                render()
            }))
        if (on) {
            val key = Prefs.key(this)
            val keyRow = row(R.drawable.ic_key, key, t("Ключ — вставь его в настройки плагина", "Key — paste it into the plugin settings"), trailing = icon(R.drawable.ic_copy, C.TEXT2, 20)) {
                copy("HostBot key", key, t("Ключ скопирован", "Key copied"))
            }
            ((keyRow.getChildAt(2) as? LinearLayout)?.getChildAt(0) as? TextView)?.typeface = F.mono
            rg.add(keyRow)
            rg.add(row(R.drawable.ic_refresh, t("Выдать новый ключ", "Generate new key"), t("Старый перестанет работать", "The old one will stop working")) {
                Prefs.resetKey(this); toast(t("Не забудь вставить новый ключ в плагин", "Don't forget to paste the new key into the plugin")); render()
            })
        }
        page.addView(rg.view)

        // --- Background
        page.addView(sectionTitle(t("ФОНОВАЯ РАБОТА", "BACKGROUND")))
        val bg = Group(this)
        val ok = ignoringBattery()
        bg.add(row(R.drawable.ic_battery, t("HostBot без ограничений батареи", "HostBot without battery limits"),
            if (ok) t("Разрешено", "Allowed") else t("Ограничено — нажми, чтобы разрешить", "Restricted — tap to allow"),
            iconColor = if (ok) C.GREEN else C.AMBER, trailing = if (ok) null else chevron()) {
            if (!ok) askBattery()
        })
        bg.add(row(R.drawable.ic_battery, t("Termux без ограничений батареи", "Termux without battery limits"),
            t("Настройки Android → Приложения → Termux → Батарея → Без ограничений. Иначе Android будет усыплять ботов", "Android Settings → Apps → Termux → Battery → Unrestricted. Otherwise Android will put your bots to sleep")))
        // The service needs its notification, but the user may switch the channel off: the service keeps running
        val shown = notificationShown()
        bg.add(row(R.drawable.ic_bell, t("Уведомление HostBot", "HostBot notification"),
            if (shown) t("Показывается. Нажми и выключи его — HostBot продолжит работать", "Shown. Tap and switch it off — HostBot keeps working")
            else t("Скрыто. HostBot работает и без него", "Hidden. HostBot works without it"),
            iconColor = if (shown) C.TEXT2 else C.ACCENT, trailing = chevron()) { openNotificationSettings() })
        page.addView(bg.view)

        // --- About
        page.addView(sectionTitle(t("О ПРИЛОЖЕНИИ", "ABOUT")))
        val ag = Group(this)
        ag.add(row(R.drawable.ic_info, "HostBot $APP_VERSION", t("by $AUTHOR · пульт для ботов в Termux", "by $AUTHOR · remote for bots in Termux")))
        ag.add(row(R.drawable.ic_open, t("Канал $AUTHOR в Telegram", "$AUTHOR channel on Telegram"), t("t.me/fundown — новости и обновления HostBot", "t.me/fundown — HostBot news and updates"),
            iconColor = C.BLUE, trailing = icon(R.drawable.ic_open, C.TEXT3, 18)) { Termux.openLink(this, CHANNEL_URL) })
        page.addView(ag.view)
    }

    private fun notificationShown(): Boolean {
        val nm = getSystemService(android.app.NotificationManager::class.java)
        if (!nm.areNotificationsEnabled()) return false
        val ch = nm.getNotificationChannel(App.CH_CONTROL) ?: return true
        return ch.importance != android.app.NotificationManager.IMPORTANCE_NONE
    }

    /** Opens Android's settings for the service notification channel (or the app's notifications). */
    private fun openNotificationSettings() {
        try {
            startActivity(Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                .putExtra(Settings.EXTRA_CHANNEL_ID, App.CH_CONTROL))
        } catch (e: Exception) {
            startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
        }
    }

    private fun ignoringBattery() = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)

    private fun askBattery() {
        try {
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        } catch (e: Exception) {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        render()
    }
}
