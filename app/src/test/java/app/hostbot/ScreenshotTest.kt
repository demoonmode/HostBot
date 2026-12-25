package app.hostbot

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File

/** Renders screens to PNG to review the design without a phone. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h860dp-xxhdpi")
class ScreenshotTest {
    private val out = File(System.getProperty("shots.dir") ?: "/tmp/shots").apply { mkdirs() }

    private fun seed() {
        val ctx = RuntimeEnvironment.getApplication()
        Store.init(ctx)
        Store.root.deleteRecursively(); Store.root.mkdirs()
        for (x in listOf(Bot(111, "Музыкальный бот", "chain_music_bot", "1:x", "bot.py", autostart = true),
            Bot(222, "Анкета", "anketa_test_bot", "2:x", "bot_test.py",
                schedule = mutableListOf(Sched("11:59", 6, 0), Sched("17:59", 6, 0b0011111), Sched("21:00", 30, 0b1100000, false))),
            Bot(333, "YT → mp3", "funtest_bbot", "3:x", "yt_mp3_bot.py"),
            Bot(444, "Новый бот", "new_helper_bot", "4:x", ""))) Store.save(x)
        File(Store.codeDir(111), "bot.py").writeText("import telebot\n")
        File(Store.codeDir(111), "requirements.txt").writeText("pyTelegramBotAPI\n")
        File(Store.codeDir(222), "bot_test.py").writeText("x")
        File(Store.codeDir(333), "yt_mp3_bot.py").writeText(YT_BOT)
        File(Store.codeDir(333), "requirements.txt").writeText("yt-dlp[default]\naiogram==3.20.0\n")
        val now = System.currentTimeMillis()
        File(Store.dir(111), "termux.run").writeText("tok ${now - 3_700_000}")
        File(Store.dir(111), "termux.alive").writeText("$now")
        Scheduler.setStopAt(111, now + 40 * 60_000L)
        File(Store.dir(333), "termux.run").writeText("tok2 $now")
        Store.logFile(111).writeText("[HostBot] ▶ Запуск bot.py…\n[Termux] Python 3.14.11\n[Termux] Запускаю bot.py\nБот запущен: @chain_music_bot\n")
    }

    private fun shot(a: Activity, name: String, h: Int = 2258) {
        ShadowLooper.idleMainLooper()
        val v: View = a.window.decorView
        val w = 1050
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, w, h)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(C.BG)
        v.draw(Canvas(bmp))
        File(out, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private val YT_BOT = """
        import os, asyncio
        import numpy as np
        from aiogram import Bot, Dispatcher
        import yt_dlp
        import tkinter
        from helpers import tools

        TOKEN = "PASTE_YOUR_TOKEN_HERE"
        OPENAI_API_KEY = "sk-xxx"
        name = input("Your name: ")

        async def main():
            bot = Bot(token=TOKEN)
            await Dispatcher().start_polling(bot)

        asyncio.run(main())
    """.trimIndent()

    private fun tab(id: Long, i: Int, name: String, h: Int = 2258) {
        val a = Robolectric.buildActivity(BotActivity::class.java, Intent().putExtra("id", id)).setup().get()
        val f = BotActivity::class.java.getDeclaredField("tabs").apply { isAccessible = true }
        (f.get(a) as Tabs).select(i)
        shot(a, name, h)
    }

    /** Opens the analysis sheet with a fake Termux answer and renders the dialog. */
    private fun analysis(name: String) {
        val app = RuntimeEnvironment.getApplication()
        org.robolectric.Shadows.shadowOf(app.packageManager).installPackage(
            android.content.pm.PackageInfo().apply { packageName = "com.termux"
                applicationInfo = android.content.pm.ApplicationInfo().apply { packageName = "com.termux" } })
        org.robolectric.Shadows.shadowOf(app).grantPermissions("com.termux.permission.RUN_COMMAND")
        val a = Robolectric.buildActivity(BotActivity::class.java, Intent().putExtra("id", 333L)).setup().get()
        a.analysisSheet(Store.get(333)!!) {}
        Analyzer.resultFile(a).writeText("PY|Python 3.13.5\nRUST|0\nNODE|1\nLIB|numpy|\nLIB|aiogram|\nLIB|yt-dlp|2026.11.1\n")
        ShadowLooper.idleMainLooper(1, java.util.concurrent.TimeUnit.SECONDS)
        val d = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        val v = d.window!!.decorView
        val w = 1000; val h = 3400
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.AT_MOST))
        v.layout(0, 0, w, v.measuredHeight)
        val bmp = Bitmap.createBitmap(w, v.measuredHeight, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(0xFF000000.toInt())
        v.draw(Canvas(bmp))
        File(out, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun analyzerResult() {
        seed()
        val r = Analyzer.scan(Store.get(333)!!)
        val names = r.libs.map { it.dist }
        org.junit.Assert.assertEquals(setOf("numpy", "aiogram==3.20.0", "yt-dlp[default]", "tkinter"), names.toSet())
        org.junit.Assert.assertTrue(r.warnings.any { it.text.contains("helpers.py") })
        org.junit.Assert.assertTrue(r.libs.first { it.module == "tkinter" }.unsupported)
        org.junit.Assert.assertEquals("python-numpy", r.libs.first { it.module == "numpy" }.pkg)
        org.junit.Assert.assertTrue(r.needsRust && r.needsNode)
        org.junit.Assert.assertTrue(r.warnings.any { it.text.contains("input()") })
        org.junit.Assert.assertTrue(r.token.needsFix)
        val inst = Analyzer.parse("PY|Python 3.13\nRUST|0\nNODE|1\nLIB|numpy|\nLIB|aiogram|\nLIB|yt-dlp|2026.1\n")
        val cmd = Analyzer.installScript(r, inst)
        org.junit.Assert.assertTrue(cmd, cmd.contains("pkg install -y python-numpy rust"))
        org.junit.Assert.assertTrue(cmd, cmd.contains("pip install --disable-pip-version-check 'aiogram==3.20.0'"))
        org.junit.Assert.assertFalse(cmd, cmd.contains("yt-dlp"))
        org.junit.Assert.assertEquals("aiogram", r.libs.first { it.module == "aiogram" }.key)
        File("/tmp/hb_check.sh").writeText(Analyzer.checkScript(r.libs))
        File("/tmp/hb_install.sh").writeText(cmd)
    }

    private fun timer(id: Long, name: String) {
        val a = Robolectric.buildActivity(BotActivity::class.java, Intent().putExtra("id", id)).setup().get()
        val f = BotActivity::class.java.getDeclaredField("tabs").apply { isAccessible = true }
        (f.get(a) as Tabs).select(3)
        shot(a, name, 3900)
    }

    private fun all(suffix: String) {
        seed(); shot(Robolectric.buildActivity(MainActivity::class.java).setup().get(), "1_main$suffix")
        seed(); shot(Robolectric.buildActivity(BotActivity::class.java, Intent().putExtra("id", 111L)).setup().get(), "3_bot_overview$suffix")
        seed(); timer(222, "4_timer$suffix")
        seed(); timer(111, "5_timer_running$suffix")
        seed(); shot(Robolectric.buildActivity(SettingsActivity::class.java).setup().resume().get(), "7_settings$suffix")
        seed(); tab(333, 0, "8_overview_token$suffix")
        seed(); tab(111, 2, "9_log_input$suffix", 2900)
        seed(); analysis("10_analysis$suffix")
    }

    @Test fun russian() { java.util.Locale.setDefault(java.util.Locale("ru")); all("_ru") }
    @Test fun english() { java.util.Locale.setDefault(java.util.Locale.ENGLISH); all("_en") }
}
