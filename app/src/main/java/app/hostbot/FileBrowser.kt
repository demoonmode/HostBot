package app.hostbot

import android.app.Activity
import android.os.Handler
import android.util.Base64
import android.widget.ScrollView

/** Read-only browser of the bot's folder in Termux. */

data class Entry(val dir: Boolean, val size: Long, val name: String)

fun parseListing(out: String): List<Entry> = out.lineSequence().mapNotNull { line ->
    val p = line.split('\t')
    if (p.size != 3 || (p[0] != "D" && p[0] != "F")) return@mapNotNull null
    val name = try {
        String(Base64.decode(p[2], Base64.DEFAULT), Charsets.UTF_8)
    } catch (e: IllegalArgumentException) {
        return@mapNotNull null
    }
    Entry(p[0] == "D", p[1].toLongOrNull() ?: 0L, name)
}.sortedWith(compareBy({ !it.dir }, { it.name.lowercase() })).toList()

/** null = not a text file. */
fun previewText(bytes: ByteArray): String? = if (bytes.any { it == 0.toByte() }) null else String(bytes, Charsets.UTF_8)

private fun size(n: Long) = when {
    n < 1024 -> t("$n Б", "$n B"); n < 1024 * 1024 -> t("${n / 1024} КБ", "${n / 1024} KB"); else -> t("${n / 1024 / 1024} МБ", "${n / 1024 / 1024} MB")
}

/** Asks Termux and calls done with the output after the "HB_OK <nonce>" line, or fail with a message. */
private fun Activity.askTermux(id: Long, path: String, view: Boolean, alive: () -> Boolean, fail: (String) -> Unit, done: (String) -> Unit) {
    val nonce = System.nanoTime().toString()
    if (!Termux.browse(this, id, path, nonce, view)) {
        fail(t("Termux не принял команду", "Termux didn't accept the command")); return
    }
    val h = Handler(mainLooper)
    var tries = 0
    h.postDelayed(object : Runnable {
        override fun run() {
            if (!alive()) return
            val f = Termux.browseFile(this@askTermux)
            val out = if (f.exists()) f.readText() else ""
            if (out.startsWith("ERR:")) return fail(out.removePrefix("ERR:"))
            if (out.startsWith("HB_OK $nonce\n")) return done(out.substringAfter('\n'))
            if (++tries > 50) return fail(t("Termux не ответил. Открой Termux один раз и попробуй снова", "Termux didn't answer. Open Termux once and try again"))
            h.postDelayed(this, 300)
        }
    }, 300)
}

fun Activity.botFolderSheet(id: Long) {
    if (!Termux.ready(this)) { termuxSetupSheet(); return }
    val box = vbox()
    val where = text("", 13f, C.TEXT3)
    val list = vbox()
    box.addView(where)
    box.addView(list, lp(top = dp(8)))
    val dialog = sheet(t("Папка бота", "Bot folder"), ScrollView(this).apply { addView(box) })
    var request = 0

    fun open(path: String) {
        val mine = ++request
        where.text = "~/hostbot/$id/code" + if (path.isEmpty()) "" else "/$path"
        list.removeAllViews()
        list.addView(text(t("Спрашиваю Termux…", "Asking Termux…"), 14.5f, C.TEXT2))
        askTermux(id, path, false, { dialog.isShowing && mine == request }, { msg ->
            list.removeAllViews()
            list.addView(text(msg, 14.5f, C.AMBER))
        }) { out ->
            val entries = parseListing(out)
            list.removeAllViews()
            val g = Group(this)
            if (path.isNotEmpty()) g.add(row(R.drawable.ic_back, "..", t("Назад", "Up")) { open(path.substringBeforeLast('/', "")) })
            for (e in entries) {
                val child = if (path.isEmpty()) e.name else "$path/${e.name}"
                if (e.dir) g.add(row(R.drawable.ic_folder, e.name, null, iconColor = C.ACCENT, trailing = chevron()) { open(child) })
                else g.add(row(R.drawable.ic_file, e.name, size(e.size)) { filePreview(id, child, e) })
            }
            if (path.isNotEmpty() || entries.isNotEmpty()) list.addView(g.view)
            if (entries.isEmpty()) list.addView(text(t("Пусто. Файлы появятся после первого запуска бота.", "Empty. Files appear after the bot's first start."), 14f, C.TEXT2), lp(top = dp(10)))
            if (out.lines().contains("MORE")) list.addView(text(t("Показаны первые ${Termux.LIST_LIMIT}", "Showing the first ${Termux.LIST_LIMIT}"), 13f, C.TEXT3), lp(top = dp(10)))
        }
    }
    open("")
}

private fun Activity.filePreview(id: Long, path: String, entry: Entry) {
    val box = vbox()
    val body = text(t("Спрашиваю Termux…", "Asking Termux…"), 12f, C.TEXT2)
    box.addView(body)
    val dialog = sheet(entry.name, ScrollView(this).apply { addView(box) })
    askTermux(id, path, true, { dialog.isShowing }, { body.text = it }) { out ->
        val text = previewText(Base64.decode(out.trim(), Base64.DEFAULT))
        if (text == null) {
            body.text = t("Это не текстовый файл (${size(entry.size)})", "Not a text file (${size(entry.size)})")
        } else {
            body.typeface = F.mono
            body.setTextIsSelectable(true)
            body.text = if (entry.size > Termux.VIEW_LIMIT) text + t("\n\n… показано начало файла", "\n\n… only the beginning is shown") else text
        }
    }
}
