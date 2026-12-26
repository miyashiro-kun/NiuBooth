package id.photobooth

import android.content.Context
import android.graphics.*
import android.view.*
import android.widget.PopupMenu

class Size(val name: String, val w: Float, val h: Float, val cols: Int, val rows: Int) {
    val count get() = cols * rows
    fun slot(i: Int): RectF {
        val m = w * .05f
        val sw = (w - m * (cols + 1)) / cols
        val sh = (h * .9f - m * (rows + 1)) / rows
        val x = m + (i % cols) * (sw + m)
        val y = m + (i / cols) * (sh + m)
        return RectF(x, y, x + sw, y + sh)
    }
}
val SIZES = listOf(Size("Strip 3 (5x15)", 5f, 15f, 1, 3), Size("Strip 4 (6x18)", 6f, 18f, 1, 4),
    Size("Polaroid (7.5x9)", 7.5f, 9f, 1, 1), Size("Grid 4 (10x15)", 10f, 15f, 2, 2),
    Size("Grid 6 (10x15)", 10f, 15f, 2, 3), Size("Landscape (15x10)", 15f, 10f, 1, 1))

class Sticker(val text: String, var x: Float, var y: Float, var s: Float)

class BoothView(c: Context, val size: Size, val photos: Array<Bitmap?>, val stickers: MutableList<Sticker>) : View(c) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private var k = 1f
    private var held: Sticker? = null
    private fun hit(x: Float, y: Float) = stickers.lastOrNull { Math.hypot((x - it.x).toDouble(), (y - it.y).toDouble()) < it.s / 2 }
    private fun slotAt(x: Float, y: Float) = (0 until size.count).firstOrNull { size.slot(it).contains(x, y) }

    private val gestures = GestureDetector(c, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean { held = hit(e.x / k, e.y / k); return true }
        override fun onScroll(a: MotionEvent?, b: MotionEvent, dx: Float, dy: Float): Boolean {
            held?.let { it.x -= dx / k; it.y -= dy / k; invalidate() }; return true
        }
        override fun onSingleTapUp(e: MotionEvent): Boolean {
            held?.let { it.s = if (it.s > size.w * .5f) size.w * .1f else it.s * 1.3f; invalidate() }; return true
        }
        override fun onLongPress(e: MotionEvent) {
            val s = held
            val i = slotAt(e.x / k, e.y / k)
            if (s == null && (i == null || photos[i] == null)) return
            PopupMenu(context, this@BoothView).apply {
                menu.add("Hapus")
                setOnMenuItemClickListener { if (s != null) stickers.remove(s) else photos[i!!] = null; invalidate(); true }
            }.show()
        }
    })
    init {
        setOnTouchListener { _, e -> gestures.onTouchEvent(e) }
        setOnDragListener { _, e ->
            if (e.action == DragEvent.ACTION_DROP) {
                val x = e.x / k; val y = e.y / k
                when (val d = e.localState) {
                    is Bitmap -> slotAt(x, y)?.let { photos[it] = d }
                    is String -> stickers.add(Sticker(d, x, y, size.w * .22f))
                }
                invalidate()
            }
            true
        }
    }
    override fun onMeasure(ws: Int, hs: Int) {
        k = minOf(MeasureSpec.getSize(ws) / size.w, MeasureSpec.getSize(hs) / size.h)
        setMeasuredDimension((size.w * k).toInt(), (size.h * k).toInt())
    }
    override fun onDraw(c: Canvas) = render(c, k)

    private fun render(c: Canvas, scale: Float) {
        c.save(); c.scale(scale / 100, scale / 100) // 1 cm = 100 unit
        fun r(f: RectF) = RectF(f.left * 100, f.top * 100, f.right * 100, f.bottom * 100)
        paint.color = Color.rgb(242, 155, 184)
        c.drawRect(0f, 0f, size.w * 100, size.h * 100, paint)
        for (i in 0 until size.count) {
            val d = r(size.slot(i))
            paint.color = Color.WHITE; c.drawRect(d, paint)
            val b = photos[i] ?: continue
            val z = maxOf(d.width() / b.width, d.height() / b.height) // center crop
            val cw = d.width() / z; val ch = d.height() / z
            val l = ((b.width - cw) / 2).toInt(); val t = ((b.height - ch) / 2).toInt()
            c.drawBitmap(b, Rect(l, t, l + cw.toInt(), t + ch.toInt()), d, paint)
        }
        paint.textAlign = Paint.Align.CENTER
        paint.color = Color.WHITE; paint.textSize = size.h * 4.5f
        c.drawText("♥ Photo Booth ♥", size.w * 50, size.h * 96.5f, paint)
        paint.color = Color.BLACK
        for (s in stickers) { paint.textSize = s.s * 100; c.drawText(s.text, s.x * 100, s.y * 100 + s.s * 35, paint) }
        c.restore()
    }
    fun export(): Bitmap { // 300 dpi
        val b = Bitmap.createBitmap((size.w * 118).toInt(), (size.h * 118).toInt(), Bitmap.Config.ARGB_8888)
        render(Canvas(b), 118f)
        return b
    }
}
