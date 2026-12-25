package app.hostbot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class TokenFixTest {
    private val real = "7000000001:AAHreal_token_value_for_tests_1234567"
    private val old = "6111111111:AAold_token_of_another_bot_abcdefghij"

    private fun dir(vararg files: Pair<String, String>): List<File> {
        val d = Files.createTempDirectory("tf").toFile()
        return files.map { (n, c) -> File(d, n).apply { writeText(c) } }
    }

    @Test fun simplePlaceholder() {
        val f = dir("bot.py" to "import json\nTOKEN = \"PASTE_YOUR_TOKEN_HERE\"  # get it from @BotFather\nAPI = f\"x{TOKEN}\"\n")
        val r = TokenFix.scanFiles(f, real)
        assertEquals(1, r.hits.size)
        assertEquals(2, r.hits[0].line)
        assertEquals(1, TokenFix.apply(r.hits, real))
        assertTrue(f[0].readText().contains("TOKEN = \"$real\"  # get it"))
        assertTrue(TokenFix.scanFiles(f, real).let { !it.needsFix && it.okPlaces == 1 })
    }

    @Test fun libraries() {
        val f = dir(
            "a.py" to "import telebot\nbot = telebot.TeleBot('YOUR_BOT_TOKEN')\n",
            "b.py" to "from aiogram import Bot\nbot = Bot(token=\"\")\n",
            "c.py" to "app = ApplicationBuilder().token(\"<token>\").build()\n",
            "d.py" to "client = Client('me', api_id=1, api_hash='abc', bot_token='вставь токен')\n",
        )
        val r = TokenFix.scanFiles(f, real)
        assertEquals(listOf("a.py", "b.py", "c.py", "d.py"), r.hits.map { it.file.name })
        TokenFix.apply(r.hits, real)
        assertTrue(f[3].readText().contains("Client('me', api_id=1, api_hash='abc', bot_token='$real')"))
    }

    @Test fun foreignKeysUntouched() {
        val f = dir("bot.py" to """
            OPENAI_API_KEY = "sk-your-key-here"
            PAYMENT_PROVIDER_TOKEN = "your provider token"
            HF_TOKEN = "hf_your_token"
            CHAT_ID = "-100123"
            WEATHER_TOKEN = "paste here"
            BOT_TOKEN = "PASTE"
        """.trimIndent())
        val r = TokenFix.scanFiles(f, real)
        assertEquals(1, r.hits.size)
        assertTrue(r.hits[0].lineText.startsWith("BOT_TOKEN"))
    }

    @Test fun oldTokenAnywhere() {
        val f = dir("bot.py" to "bot = MyLib(\"$old\")\nOTHER = 'hello'\n")
        val r = TokenFix.scanFiles(f, real)
        assertEquals(TokenFix.Kind.OLD_TOKEN, r.hits.single().kind)
    }

    @Test fun envAndJson() {
        val f = dir(
            ".env" to "# config\nBOT_TOKEN=changeme\nADMIN_ID=1\n",
            "config.json" to "{\n  \"token\": \"\",\n  \"admin\": 5\n}\n",
        )
        val r = TokenFix.scanFiles(f, real)
        assertEquals(2, r.hits.size)
        TokenFix.apply(r.hits, real)
        assertTrue(f[0].readText().contains("BOT_TOKEN=$real\n"))
        assertTrue(f[1].readText().contains("\"token\": \"$real\""))
    }

    @Test fun envNamesDetected() {
        val f = dir("bot.py" to "import os\nTOKEN = os.getenv(\"MY_BOT_TOKEN\")\nKEY = os.environ['OPENAI_TOKEN']\n")
        val r = TokenFix.scanFiles(f, real)
        assertTrue(r.hits.isEmpty())
        assertEquals(listOf("MY_BOT_TOKEN"), r.envNames)
    }

    @Test fun realValueOfSomethingElseKept() {
        val f = dir("bot.py" to "API_TOKEN = \"abc123realvalue\"\n")
        assertTrue(TokenFix.scanFiles(f, real).hits.isEmpty())
    }
}
