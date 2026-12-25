package app.hostbot

import java.util.Locale

/** UI language: Russian for ru/be/kk, otherwise English. Follows the phone language. */
object L {
    private val RU = setOf("ru", "be", "kk")
    val ru: Boolean get() = Locale.getDefault().language in RU
    /** Code for Termux and the wrapper: "ru" or "en". */
    val code: String get() = if (ru) "ru" else "en"
}

/** String in the phone's language. */
fun t(ru: String, en: String): String = if (L.ru) ru else en
