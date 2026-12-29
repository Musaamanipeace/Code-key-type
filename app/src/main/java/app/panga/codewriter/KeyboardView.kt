package app.panga.codewriter

import android.annotation.SuppressLint
import android.graphics.*
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.hypot

private class Key(val label: String, val weight: Float = 1f, val run: () -> Unit) { val box = RectF() }

@SuppressLint("ViewConstructor")
class KeyboardView(private val ime: KeyboardService) : View(ime) {
    private val dp = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val store = ime.store
    private var rows = listOf<List<Key>>()
    private var layer = 0 // 0 letters, 1 symbols, 2 more symbols
    private var shift = 0 // 0 off, 1 once, 2 lock
    private var lastShift = 0L
    private var tools = false
    private var dev = false
    private var move = false
    private var ctrl = false
    private var secret = false
    private var swiped = listOf<String>()
    private var swipedLength = 0

    private var down: Key? = null
    private var startX = 0f
    private var startY = 0f
    private var lastX = 0f
    private var dragged = false
    private val path = mutableListOf<PointF>()

    private val repeat = object : Runnable {
        override fun run() { dragged = true; ime.backspace(); postDelayed(this, 60) }
    }

    private fun num(name: String, default: Int) = store.getInt(name, default)
    private fun bump(name: String, default: Int, by: Int, min: Int, max: Int) {
        store.edit().putInt(name, (num(name, default) + by).coerceIn(min, max)).apply()
        build()
    }

    init { build() }

    fun reset(password: Boolean) {
        secret = password; layer = 0; shift = 0; ctrl = false; swiped = emptyList(); build()
    }

    fun refresh() = build()

    private fun chars(text: String) = text.map { c -> Key(c.toString()) { put(c.toString()) } }

    private fun put(text: String) {
        if (ctrl && text[0].isLetter()) { ime.ctrl(text); ctrl = false }
        else ime.type(if (shift > 0) text.uppercase() else text)
        if (shift == 1) shift = 0
        swiped = emptyList()
        build()
    }

    private fun topBar(): List<Key> {
        if (move) return listOf(
            Key("Short") { bump("h", 48, -4, 40, 64) }, Key("Tall") { bump("h", 48, 4, 40, 64) },
            Key("Thin") { bump("w", 100, -5, 75, 100) }, Key("Wide") { bump("w", 100, 5, 75, 100) },
            Key("◀") { bump("x", 50, -25, 0, 100) }, Key("▶") { bump("x", 50, 25, 0, 100) },
            Key("▲") { bump("y", 0, 24, 0, 240) }, Key("▼") { bump("y", 0, -24, 0, 240) },
            Key("Done") { move = false; build() })
        if (tools) return listOf(
            Key("All") { ime.menu(android.R.id.selectAll) }, Key("Copy") { ime.menu(android.R.id.copy) },
            Key("Paste") { ime.paste() }, Key("Undo") { ime.menu(android.R.id.undo) },
            Key("Dev") { dev = !dev; tools = false; build() },
            Key("Move") { move = true; tools = false; build() },
            Key(if (store.getBoolean("swipe", true)) "Swipe ✓" else "Swipe") {
                store.edit().putBoolean("swipe", !store.getBoolean("swipe", true)).apply(); build()
            },
            Key("✕") { tools = false; build() })
        val found = if (swiped.isNotEmpty()) swiped else ime.suggestions()
        val length = if (swiped.isNotEmpty()) swipedLength else ime.prefix().length
        val words = (0..1).map { i ->
            val word = found.getOrNull(i) ?: ""
            Key(word, 3f) {
                if (word.isNotEmpty()) { ime.choose(word, length); swiped = emptyList(); build() }
            }
        }
        return words + Key("Tools") { tools = true; build() }
    }

    private fun build() {
        val out = mutableListOf(topBar())
        if (dev) {
            out += listOf(
                Key("Tab") { ime.key(KeyEvent.KEYCODE_TAB) }, Key("Esc") { ime.key(KeyEvent.KEYCODE_ESCAPE) },
                Key(if (ctrl) "CTRL" else "Ctrl") { ctrl = !ctrl; build() },
                Key("←") { ime.key(KeyEvent.KEYCODE_DPAD_LEFT) }, Key("↑") { ime.key(KeyEvent.KEYCODE_DPAD_UP) },
                Key("↓") { ime.key(KeyEvent.KEYCODE_DPAD_DOWN) }, Key("→") { ime.key(KeyEvent.KEYCODE_DPAD_RIGHT) })
            out += chars("{}[]<>=|_\\")
        }
        val shiftKey = Key(if (shift == 2) "⇪" else if (shift == 1) "⬆" else "⇧", 1.5f) {
            val now = System.currentTimeMillis()
            shift = if (shift == 2) 0 else if (now - lastShift < 380) 2 else if (shift == 1) 0 else 1
            lastShift = now; build()
        }
        val back = Key("⌫", 1.5f) { ime.backspace(); swiped = emptyList() }
        if (layer == 0) {
            val case = { s: String -> if (shift > 0) s.uppercase() else s }
            fun letters(s: String) = s.map { c -> Key(case(c.toString())) { put(c.toString()) } }
            out += chars("1234567890")
            out += letters("qwertyuiop")
            out += letters("asdfghjkl")
            out += listOf(shiftKey) + letters("zxcvbnm") + back
        } else {
            val more = layer == 2
            out += chars(if (more) "`~|\\{}[]<>" else "1234567890")
            out += chars(if (more) "^_=€£¥¢©®™" else "@#$%&-+()/")
            val swap = Key(if (more) "?123" else "=\\<", 1.5f) { layer = if (more) 1 else 2; build() }
            out += listOf(swap) + chars(if (more) "—–«»°¿¡" else "*\"':;!?") + back
        }
        out += listOf(
            Key(if (layer == 0) "?123" else "ABC", 1.5f) { layer = if (layer == 0) 1 else 0; build() },
            Key(",") { put(",") },
            Key("space", 5f) { ime.space(); swiped = emptyList(); build() },
            Key(".") { put(".") },
            Key("↵", 1.5f) { ime.enter() })
        rows = out
        requestLayout(); invalidate()
    }

    private fun keyHeight() = num("h", 48) * dp

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val height = rows.size * keyHeight() + num("y", 0) * dp
        setMeasuredDimension(MeasureSpec.getSize(widthSpec), height.toInt())
    }

    private fun place() {
        val total = width * num("w", 100) / 100f
        val left = (width - total) * num("x", 50) / 100f
        rows.forEachIndexed { r, row ->
            val unit = total / maxOf(10f, row.sumOf { it.weight.toDouble() }.toFloat())
            var x = left + (total - unit * row.sumOf { it.weight.toDouble() }.toFloat()) / 2
            for (k in row) {
                k.box.set(x, r * keyHeight(), x + unit * k.weight, (r + 1) * keyHeight())
                x += unit * k.weight
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        place()
        canvas.drawColor(Color.rgb(20, 20, 22))
        for (k in rows.flatten()) {
            paint.style = Paint.Style.FILL
            paint.color = if (k === down) Color.rgb(230, 126, 34) else Color.rgb(48, 48, 52)
            canvas.drawRoundRect(k.box.left + 2 * dp, k.box.top + 3 * dp, k.box.right - 2 * dp,
                k.box.bottom - 3 * dp, 7 * dp, 7 * dp, paint)
            paint.color = Color.WHITE
            paint.textSize = (if (k.label.length > 1) 13 else 21) * dp
            canvas.drawText(k.label, k.box.centerX(), k.box.centerY() - (paint.ascent() + paint.descent()) / 2, paint)
        }
        if (dragged && path.size > 1) {
            paint.color = Color.rgb(230, 126, 34); paint.style = Paint.Style.STROKE; paint.strokeWidth = 5 * dp
            val line = Path().apply { moveTo(path[0].x, path[0].y); path.drop(1).forEach { lineTo(it.x, it.y) } }
            canvas.drawPath(line, paint)
        }
    }

    private fun isLetter(k: Key?) = k != null && k.label.length == 1 && k.label[0].isLetter()

    private fun press(x: Float, y: Float) {
        down = rows.flatten().firstOrNull { it.box.contains(x, y) }
        startX = x; startY = y; lastX = x; dragged = false
        path.clear(); path.add(PointF(x, y))
        if (down != null) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        if (down?.label == "⌫") postDelayed(repeat, 380)
    }

    private fun release() {
        removeCallbacks(repeat)
        val k = down ?: return
        down = null
        when {
            !dragged -> k.run()
            k.label == "⌫" && startX - lastX > 36 * dp -> ime.deleteWord()
            isLetter(k) -> swipeWord()
        }
        dragged = false
        build()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val i = e.actionIndex
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> press(e.x, e.y)
            MotionEvent.ACTION_POINTER_DOWN -> { release(); place(); press(e.getX(i), e.getY(i)) }
            MotionEvent.ACTION_MOVE -> move(e.getX(0), e.getY(0))
            MotionEvent.ACTION_UP -> release()
            MotionEvent.ACTION_CANCEL -> { removeCallbacks(repeat); down = null; dragged = false }
        }
        invalidate()
        return true
    }

    private fun move(x: Float, y: Float) {
        val k = down ?: return
        val far = hypot(x - startX, y - startY) > 18 * dp
        if (k.label == "space") {
            val step = 12 * dp
            while (abs(x - lastX) >= step) {
                val right = x > lastX
                ime.key(if (right) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT)
                lastX += if (right) step else -step
                dragged = true
            }
            return
        }
        lastX = x
        if (k.label == "⌫") {
            if (far) { removeCallbacks(repeat); dragged = true }
        } else if (isLetter(k) && !secret && !ctrl && store.getBoolean("swipe", true)) {
            if (far) dragged = true
            path.add(PointF(x, y))
        }
    }

    private fun resample(p: List<PointF>, n: Int = 24): List<PointF> {
        val at = FloatArray(p.size)
        for (i in 1 until p.size) at[i] = at[i - 1] + hypot(p[i].x - p[i - 1].x, p[i].y - p[i - 1].y)
        var j = 1
        return List(n) { s ->
            val d = at.last() * s / (n - 1)
            while (j < p.size - 1 && at[j] < d) j++
            val span = at[j] - at[j - 1]
            val t = if (span == 0f) 0f else ((d - at[j - 1]) / span).coerceIn(0f, 1f)
            PointF(p[j - 1].x + (p[j].x - p[j - 1].x) * t, p[j - 1].y + (p[j].y - p[j - 1].y) * t)
        }
    }

    private fun swipeWord() {
        val centers = rows.flatten().filter { isLetter(it) }
            .associate { it.label.lowercase()[0] to PointF(it.box.centerX(), it.box.centerY()) }
        val unit = width * num("w", 100) / 1000f
        fun gap(a: PointF, b: PointF) = hypot(a.x - b.x, a.y - b.y) / unit
        val swipe = resample(path)
        val words = (ime.learned() + WORDS).distinct()
        val best = words.mapIndexedNotNull { rank, word ->
            val points = word.mapNotNull { centers[it] }
            if (points.size < 2 || gap(points.first(), swipe.first()) > 1.3f ||
                gap(points.last(), swipe.last()) > 1.3f) return@mapIndexedNotNull null
            val shape = resample(points)
            val miss = swipe.indices.sumOf { gap(swipe[it], shape[it]).toDouble() } / swipe.size
            word to miss - 0.25 * (1 - rank.toDouble() / words.size)
        }.filter { it.second < 1.6 }.sortedBy { it.second }.take(3).map { it.first }
        if (best.isEmpty()) return
        fun cased(w: String) = when (shift) { 2 -> w.uppercase(); 1 -> w.replaceFirstChar { it.uppercase() }; else -> w }
        val first = cased(best[0])
        ime.type("$first ")
        swipedLength = first.length + 1
        swiped = best.drop(1).map { cased(it) }
        if (shift == 1) shift = 0
    }
}
