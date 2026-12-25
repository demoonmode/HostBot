package app.hostbot

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView

/**
 * Palette: near-black with the cat icon's red as the only accent.
 * Running / OK and errors share the red (icons tell them apart), warnings are a lighter red.
 */
object C {
    const val BG = 0xFF0B0B0C.toInt()
    const val SURFACE = 0xFF141415.toInt()
    const val SURFACE2 = 0xFF1C1C1E.toInt()
    const val STROKE = 0xFF2A2A2D.toInt()
    const val DIVIDER = 0xFF202022.toInt()
    const val TEXT = 0xFFEDEDEE.toInt()
    const val TEXT2 = 0xFF9C9CA2.toInt()
    const val TEXT3 = 0xFF66666C.toInt()
    const val ACCENT = 0xFFE0281F.toInt()
    const val ACCENT_BG = 0xFF261211.toInt()
    const val GREEN = 0xFFE0281F.toInt()
    const val GREEN_BG = 0xFF261211.toInt()
    const val RED = 0xFFE0281F.toInt()
    const val RED_BG = 0xFF261211.toInt()
    const val AMBER = 0xFFFF8A75.toInt()
    const val AMBER_BG = 0xFF181312.toInt()
    const val BLUE = 0xFFE0281F.toInt()
    const val BLUE_BG = 0xFF141415.toInt()
    const val LOG_BG = 0xFF0A0B0D.toInt()
    const val ON_ACCENT = 0xFFFFFFFF.toInt()
}

/** Corner radii (dp): sharp, almost square. */
object Rad {
    const val BTN = 2f
    const val CARD = 4f
    const val DIALOG = 6f
}

object F {
    val regular: Typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    val medium: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    val mono: Typeface = Typeface.MONOSPACE
}

fun Context.dp(v: Int): Int =
    TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

fun Context.dpf(v: Float): Float =
    TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics)

fun shape(color: Int, radius: Float, strokeW: Int = 0, strokeColor: Int = 0) = GradientDrawable().apply {
    setColor(color)
    cornerRadius = radius
    if (strokeW > 0) setStroke(strokeW, strokeColor)
}

fun oval(color: Int, strokeW: Int = 0, strokeColor: Int = 0) = GradientDrawable().apply {
    shape = GradientDrawable.OVAL
    setColor(color)
    if (strokeW > 0) setStroke(strokeW, strokeColor)
}

/** Ripple press effect over the background. */
fun View.pressable(bg: android.graphics.drawable.Drawable?, radius: Float = 0f) {
    val mask = shape(0xFFFFFFFF.toInt(), radius)
    background = RippleDrawable(ColorStateList.valueOf(0x22FFFFFF), bg, mask)
    isClickable = true
    isFocusable = true
}

fun lp(w: Int = ViewGroup.LayoutParams.MATCH_PARENT, h: Int = ViewGroup.LayoutParams.WRAP_CONTENT,
       top: Int = 0, weight: Float = 0f) =
    LinearLayout.LayoutParams(w, h, weight).apply { topMargin = top }

fun Context.vbox(): LinearLayout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

fun Context.hbox(): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
}

fun Context.text(s: CharSequence, size: Float = 15f, color: Int = C.TEXT, medium: Boolean = false): TextView =
    TextView(this).apply {
        text = s
        textSize = size
        setTextColor(color)
        typeface = if (medium) F.medium else F.regular
        includeFontPadding = true
        setLineSpacing(0f, 1.1f)
    }

fun Context.icon(res: Int, color: Int = C.TEXT2, sizeDp: Int = 22): ImageView = ImageView(this).apply {
    setImageResource(res)
    imageTintList = ColorStateList.valueOf(color)
    layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
}

fun Context.gap(h: Int): View = View(this).apply { layoutParams = LinearLayout.LayoutParams(1, dp(h)) }
fun Context.hgap(w: Int): View = View(this).apply { layoutParams = LinearLayout.LayoutParams(dp(w), 1) }

/** Top bar: [back] title [actions] */
fun Activity.topBar(title: String, back: Boolean, vararg actions: Pair<Int, () -> Unit>): LinearLayout {
    val bar = hbox().apply { setPadding(dp(8), dp(10), dp(8), dp(6)) }
    if (back) {
        bar.addView(iconButton(R.drawable.ic_back, C.TEXT) { finish() })
    } else {
        bar.addView(hgap(12))
    }
    bar.addView(text(title, 20f, C.TEXT, true).apply {
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
        setPadding(dp(if (back) 4 else 0), 0, 0, 0)
    }, lp(0, weight = 1f))
    for ((res, action) in actions) bar.addView(iconButton(res, C.TEXT2, action))
    return bar
}

fun Context.iconButton(res: Int, color: Int = C.TEXT2, onClick: () -> Unit): FrameLayout =
    FrameLayout(this).apply {
        val s = dp(44)
        layoutParams = LinearLayout.LayoutParams(s, s)
        pressable(null, dpf(22f))
        addView(icon(res, color, 22), FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
        setOnClickListener { onClick() }
    }

/** Filled button. */
fun Context.primaryButton(label: String, iconRes: Int? = null, bg: Int = C.ACCENT, fg: Int = C.ON_ACCENT,
                          onClick: () -> Unit): LinearLayout = hbox().apply {
    gravity = Gravity.CENTER
    minimumHeight = dp(48)
    setPadding(dp(18), dp(12), dp(18), dp(12))
    pressable(shape(bg, dpf(Rad.BTN)), dpf(Rad.BTN))
    if (iconRes != null) {
        addView(icon(iconRes, fg, 20))
        addView(hgap(8))
    }
    addView(buttonLabel(label, fg))
    setOnClickListener { onClick() }
}

private fun Context.buttonLabel(label: String, fg: Int) = text(label.uppercase(), 13.5f, fg, true).apply {
    letterSpacing = 0.06f
}

/** Quiet secondary button. */
fun Context.secondaryButton(label: String, iconRes: Int? = null, fg: Int = C.TEXT, onClick: () -> Unit): LinearLayout =
    hbox().apply {
        gravity = Gravity.CENTER
        minimumHeight = dp(48)
        setPadding(dp(16), dp(12), dp(16), dp(12))
        pressable(shape(C.SURFACE, dpf(Rad.BTN), dp(1), C.STROKE), dpf(Rad.BTN))
        if (iconRes != null) {
            addView(icon(iconRes, fg, 20))
            addView(hgap(8))
        }
        addView(buttonLabel(label, fg))
        setOnClickListener { onClick() }
    }

/** Caption above a group. */
fun Context.sectionTitle(s: String): TextView = text(s.uppercase(), 12f, C.TEXT2, true).apply {
    setPadding(dp(2), dp(24), 0, dp(8))
    letterSpacing = 0.12f
    val bar = shape(C.ACCENT, 0f).apply { setSize(dp(3), dp(12)) }
    setCompoundDrawablesWithIntrinsicBounds(bar, null, null, null)
    compoundDrawablePadding = dp(8)
}

/** Group of rows in a rounded card, separated by dividers. */
class Group(private val ctx: Context) {
    val view: LinearLayout = ctx.vbox().apply { background = shape(C.SURFACE, ctx.dpf(Rad.CARD), 1, C.STROKE) }
    private var count = 0

    fun add(row: View): View {
        if (count > 0) view.addView(View(ctx).apply { setBackgroundColor(C.DIVIDER) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply { leftMargin = ctx.dp(56) })
        view.addView(row)
        count++
        return row
    }

    fun clear() {
        view.removeAllViews(); count = 0
    }
}

/** Settings row: icon, title, subtitle, any trailing view. */
fun Context.row(iconRes: Int?, title: String, subtitle: String? = null, iconColor: Int = C.TEXT2,
                titleColor: Int = C.TEXT, trailing: View? = null, onClick: (() -> Unit)? = null): LinearLayout =
    hbox().apply {
        setPadding(dp(16), dp(13), dp(14), dp(13))
        minimumHeight = dp(56)
        if (iconRes != null) {
            addView(icon(iconRes, iconColor, 22))
            addView(hgap(18))
        }
        val texts = vbox()
        texts.addView(text(title, 15.5f, titleColor))
        if (subtitle != null) texts.addView(text(subtitle, 13f, C.TEXT2), lp(top = dp(2)))
        addView(texts, lp(0, weight = 1f))
        if (trailing != null) {
            addView(hgap(10)); addView(trailing)
        }
        if (onClick != null) {
            pressable(null)
            setOnClickListener { onClick() }
        }
    }

fun Context.chevron(): ImageView = icon(R.drawable.ic_chevron, C.TEXT3, 20)

fun Context.switchView(checked: Boolean, onChange: (Boolean) -> Unit): Switch = Switch(this).apply {
    isChecked = checked
    thumbTintList = ColorStateList(
        arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
        intArrayOf(0xFFFFFFFF.toInt(), 0xFFB8BEC7.toInt())
    )
    trackTintList = ColorStateList(
        arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
        intArrayOf(C.ACCENT, C.STROKE)
    )
    setOnCheckedChangeListener { _, v -> onChange(v) }
}

/** Status pill: dot + text. */
fun Context.pill(label: String, color: Int, bg: Int): LinearLayout = hbox().apply {
    setPadding(dp(9), dp(4), dp(10), dp(4))
    background = shape(bg, dpf(Rad.BTN))
    addView(View(context).apply { background = shape(color, 0f) }, LinearLayout.LayoutParams(dp(6), dp(6)))
    addView(hgap(6))
    addView(text(label, 12.5f, color, true))
}

/** Colored notice card. */
fun Context.notice(iconRes: Int, color: Int, bg: Int, title: String, body: String?): LinearLayout = vbox().apply {
    setPadding(dp(16), dp(14), dp(16), dp(14))
    background = stripe(bg, color, dp(3), dpf(Rad.CARD))
    val head = hbox()
    head.addView(icon(iconRes, color, 20))
    head.addView(hgap(10))
    head.addView(text(title, 15f, color, true), lp(0, weight = 1f))
    addView(head)
    if (body != null) addView(text(body, 13.5f, C.TEXT), lp(top = dp(8)))
}

fun Context.inputField(hint: String, multiline: Boolean = false): EditText = EditText(this).apply {
    this.hint = hint
    setHintTextColor(C.TEXT3)
    setTextColor(C.TEXT)
    textSize = 15f
    typeface = F.regular
    background = shape(C.SURFACE, dpf(Rad.BTN), dp(1), C.STROKE)
    setPadding(dp(14), dp(12), dp(14), dp(12))
    inputType = if (multiline) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
        InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
    else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
}

/** Tabs with a red underline on the selected one. */
class Tabs(private val ctx: Context, titles: List<String>, private val onSelect: (Int) -> Unit) {
    val view: LinearLayout = ctx.hbox().apply {
        background = underline(C.STROKE, 1)
    }
    private val items = titles.mapIndexed { i, t ->
        ctx.text(t.uppercase(), 12.5f, C.TEXT3, true).apply {
            gravity = Gravity.CENTER
            letterSpacing = 0.05f
            isSingleLine = true
            setPadding(0, ctx.dp(12), 0, ctx.dp(12))
            setOnClickListener { select(i) }
        }.also { view.addView(it, lp(0, weight = 1f)) }
    }
    var current = -1
        private set

    private fun underline(color: Int, h: Int): android.graphics.drawable.Drawable =
        android.graphics.drawable.LayerDrawable(arrayOf(shape(color, 0f))).apply {
            setLayerGravity(0, Gravity.BOTTOM or Gravity.FILL_HORIZONTAL)
            setLayerHeight(0, ctx.dp(h))
        }

    fun select(i: Int) {
        if (i == current) return
        current = i
        items.forEachIndexed { k, tv ->
            tv.background = if (k == i) underline(C.ACCENT, 2) else null
            tv.setTextColor(if (k == i) C.TEXT else C.TEXT3)
        }
        onSelect(i)
    }
}

/** Card background with a colored stripe on the left. */
fun stripe(bg: Int, color: Int, width: Int, radius: Float): android.graphics.drawable.Drawable =
    android.graphics.drawable.LayerDrawable(arrayOf(shape(bg, radius), shape(color, 0f))).apply {
        setLayerGravity(1, Gravity.START or Gravity.FILL_VERTICAL)
        setLayerWidth(1, width)
    }

/** App-styled dialog. */
fun Activity.sheet(title: String, content: View, positive: String? = null, onPositive: (() -> Unit)? = null,
                   negative: String? = t("Закрыть", "Close")): AlertDialog {
    val box = vbox().apply { setPadding(dp(22), dp(20), dp(22), dp(8)) }
    box.addView(text(title, 19f, C.TEXT, true))
    box.addView(content, lp(top = dp(14)))
    val b = AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert).setView(box)
    if (positive != null) b.setPositiveButton(positive) { _, _ -> onPositive?.invoke() }
    if (negative != null) b.setNegativeButton(negative, null)
    val d = b.create()
    d.window?.setBackgroundDrawable(shape(C.SURFACE, dpf(Rad.DIALOG), dp(1), C.STROKE))
    d.setOnShowListener {
        d.getButton(AlertDialog.BUTTON_POSITIVE)?.apply { setTextColor(C.ACCENT); isAllCaps = true; textSize = 14f; typeface = F.medium }
        d.getButton(AlertDialog.BUTTON_NEGATIVE)?.apply { setTextColor(C.TEXT2); isAllCaps = true; textSize = 14f; typeface = F.medium }
    }
    d.show()
    return d
}

/** Decoded avatars, so the list doesn't decode every photo on each refresh. */
private val avatarCache = android.util.LruCache<String, Bitmap>(24)

/** Rounded-square avatar: bot photo or a letter on a dark background. */
fun Context.avatarView(bot: Bot, sizeDp: Int): ImageView = ImageView(this).apply {
    val size = dp(sizeDp)
    val key = "${bot.id}:$size:${bot.name.take(1)}:${Store.avatar(bot.id).lastModified()}"
    setImageBitmap(avatarCache.get(key) ?: avatarBitmap(this@avatarView, bot, size).also { avatarCache.put(key, it) })
    layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
}

fun avatarBitmap(ctx: Context, bot: Bot, size: Int): Bitmap {
    val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    val r = size * 0.16f
    canvas.clipPath(Path().apply { addRoundRect(0f, 0f, size.toFloat(), size.toFloat(), r, r, Path.Direction.CW) })
    val f = Store.avatar(bot.id)
    val photo = if (f.exists()) BitmapFactory.decodeFile(f.absolutePath) else null
    if (photo != null) {
        canvas.drawBitmap(Bitmap.createScaledBitmap(photo, size, size, true), 0f, 0f, null)
    } else {
        val colors = intArrayOf(0xFF2A2A2E.toInt(), 0xFF3A1614.toInt(), 0xFF26262A.toInt(), 0xFF331512.toInt())
        canvas.drawColor(colors[((bot.id % colors.size) + colors.size).toInt() % colors.size])
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt(); textSize = size * 0.42f; textAlign = Paint.Align.CENTER; typeface = F.medium
        }
        val letter = bot.name.trim().take(1).uppercase().ifEmpty { "B" }
        canvas.drawText(letter, size / 2f, size / 2f - (p.descent() + p.ascent()) / 2, p)
    }
    return out
}

fun uptime(since: Long): String {
    if (since <= 0) return ""
    val s = (System.currentTimeMillis() - since) / 1000
    return when {
        s < 60 -> t("${s} с", "${s} s")
        s < 3600 -> t("${s / 60} мин", "${s / 60} min")
        s < 86400 -> t("${s / 3600} ч ${s % 3600 / 60} мин", "${s / 3600} h ${s % 3600 / 60} min")
        else -> t("${s / 86400} д ${s % 86400 / 3600} ч", "${s / 86400} d ${s % 86400 / 3600} h")
    }
}

fun plural(n: Int, one: String, few: String, many: String): String {
    val m10 = n % 10
    val m100 = n % 100
    return when {
        m10 == 1 && m100 != 11 -> one
        m10 in 2..4 && m100 !in 12..14 -> few
        else -> many
    }
}

/**
 * Android 15 draws the app under the status and navigation bars.
 * Pad the content by their height so nothing is covered.
 */
fun View.fitSystemBars() {
    setOnApplyWindowInsetsListener { v, insets ->
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            val b = insets.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout())
            v.setPadding(b.left, b.top, b.right, b.bottom)
        } else {
            @Suppress("DEPRECATION")
            v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
        }
        insets
    }
    requestApplyInsets()
}
