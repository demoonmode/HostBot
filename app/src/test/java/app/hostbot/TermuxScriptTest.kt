package app.hostbot

import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** Dumps the Termux command built by the app so it can be run in real bash. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TermuxScriptTest {
    @Test fun dump() {
        val ctx = RuntimeEnvironment.getApplication()
        Store.init(ctx)
        val bot = Bot(777, "Тест", "test_bot", "123456:SECRET'q", "bot.py", libs = "schedule")
        Store.save(bot)
        File(Store.codeDir(777), "bot.py").writeText(File("/tmp/hb_bot.py").readText())
        File(Store.codeDir(777), "мой конфиг.json").writeText("{\"a\": 1}")
        File(Store.codeDir(777), "big.bin").writeBytes(ByteArray(400_000))
        val m = Termux::class.java.getDeclaredMethod("buildStart", android.content.Context::class.java, Bot::class.java, String::class.java)
        m.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val r = m.invoke(Termux, ctx, bot, "RUNTOK") as Pair<String, String>
        File("/tmp/hb_script.sh").writeText(r.first)
        File("/tmp/hb_stdin.txt").writeText(r.second)
        File("/tmp/hb_key.txt").writeText(Prefs.key(ctx))
    }
}
