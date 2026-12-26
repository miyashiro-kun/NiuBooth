package id.photobooth

import android.content.Context
import android.graphics.*
import android.net.Uri
import android.view.*
import android.widget.PopupWindow
import com.google.android.material.button.MaterialButton
import kotlin.math.*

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

// over = foto digambar di atas template (template di area itu tidak tembus pandang)
class Hole(val rect: Rect, val bits: BooleanArray, val mask: Bitmap, var over: Boolean = false) {
    fun contains(x: Int, y: Int) = rect.contains(x, y) && bits[(y - rect.top) * rect.width() + x - rect.left]
}
class Frame(val img: Bitmap, val holes: List<Hole>)
class Shot(val b: Bitmap, var z: Float = 1f, var dx: Float = 0f, var dy: Float = 0f)
class Sticker(val img: Bitmap, var x: Float, var y: Float, var s: Float, var rot: Float = 0f)

fun standardFrame(s: Size, dpc: Float, title: String = "", date: String = ""): Bitmap {
    val b = Bitmap.createBitmap((s.w * dpc).toInt(), (s.h * dpc).toInt(), Bitmap.Config.ARGB_8888)
    val c = Canvas(b)
    c.drawColor(Color.rgb(95, 211, 243))
    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textAlign = Paint.Align.CENTER; textSize = s.h * dpc * .04f }
    fun line(t: String, size: Float, y: Float) {
        p.textSize = s.h * dpc * size
        val wide = p.measureText(t)
        if (wide > b.width * .9f) p.textSize *= b.width * .9f / wide
        c.drawText(t, b.width / 2f, b.height * y, p)
    }
    val head = title.ifBlank { "♥ Photo Booth ♥" }
    if (date.isEmpty()) line(head, .04f, .965f) else { line(head, .035f, .935f); line(date, .025f, .975f) }
    p.xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
    for (i in 0 until s.count) s.slot(i).let { c.drawRect(it.left * dpc, it.top * dpc, it.right * dpc, it.bottom * dpc, p) }
    return b
}

fun emojiBitmap(t: String): Bitmap {
    val b = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 150f; textAlign = Paint.Align.CENTER }
    Canvas(b).drawText(t, 100f, 155f, p)
    return b
}

fun loadImage(c: Context, uri: Uri, max: Int): Bitmap? {
    fun open(o: BitmapFactory.Options) = c.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    open(o)
    o.inSampleSize = 1
    while (maxOf(o.outWidth, o.outHeight) / (o.inSampleSize * 2) >= max) o.inSampleSize *= 2
    o.inJustDecodeBounds = false
    val b = open(o) ?: return null
    val k = minOf(1f, max.toFloat() / maxOf(b.width, b.height))
    return Bitmap.createScaledBitmap(b, (b.width * k).toInt(), (b.height * k).toInt(), true)
        .copy(Bitmap.Config.ARGB_8888, true).apply { setHasAlpha(true) }
}

// area tersambung mulai dari start yang lolos ok()
private fun flood(w: Int, h: Int, start: Int, seen: BooleanArray, q: IntArray, ok: (Int) -> Boolean): Int {
    var n = 0
    var end = 1
    q[0] = start; seen[start] = true
    fun push(t: Int) { if (!seen[t] && ok(t)) { seen[t] = true; q[end++] = t } }
    while (n < end) {
        val p = q[n++]
        if (p % w > 0) push(p - 1)
        if (p % w < w - 1) push(p + 1)
        if (p >= w) push(p - w)
        if (p < w * (h - 1)) push(p + w)
    }
    return end
}

// tempat foto dari lasso. Template yang sudah bolong di situ: foto di bawah; kalau tertutup: foto di atas
fun lassoHoles(template: Bitmap, shape: Bitmap) = findHoles(shape, true).onEach { h ->
    var total = 0
    var clear = 0
    for (y in h.rect.top until h.rect.bottom step 4) for (x in h.rect.left until h.rect.right step 4)
        if (h.contains(x, y)) { total++; if (template.getPixel(x, y) ushr 24 < 128) clear++ }
    h.over = clear < total * .05f
}

/** shape = false: area transparan di template; true: area terisi pada gambar lasso */
fun findHoles(b: Bitmap, shape: Boolean = false): List<Hole> {
    val w = b.width; val h = b.height
    val px = IntArray(w * h).also { b.getPixels(it, 0, w, 0, 0, w, h) }
    val seen = BooleanArray(w * h); val q = IntArray(w * h)
    val out = mutableListOf<Hole>()
    fun open(i: Int) = (px[i] ushr 24 >= 128) == shape
    for (p in px.indices) {
        if (seen[p] || !open(p)) continue
        val n = flood(w, h, p, seen, q, ::open)
        if (n < w * h * if (shape) .001 else .005) continue
        val r = Rect(w, h, 0, 0)
        for (i in 0 until n) {
            val x = q[i] % w; val y = q[i] / w
            r.left = min(r.left, x); r.top = min(r.top, y); r.right = max(r.right, x + 1); r.bottom = max(r.bottom, y + 1)
        }
        if (!shape && (r.left == 0 || r.top == 0 || r.right == w || r.bottom == h)) continue // transparan di luar bingkai
        val bits = BooleanArray(r.width() * r.height())
        val colors = IntArray(bits.size)
        for (i in 0 until n) {
            val j = (q[i] / w - r.top) * r.width() + q[i] % w - r.left
            bits[j] = true; colors[j] = Color.BLACK
        }
        val raw = Bitmap.createBitmap(colors, r.width(), r.height(), Bitmap.Config.ARGB_8888)
        // lebarkan 3px supaya tepi halus tidak bercelah
        val mask = Bitmap.createBitmap(r.width() + 6, r.height() + 6, Bitmap.Config.ARGB_8888)
        val c = Canvas(mask)
        for (x in 0..6 step 3) for (y in 0..6 step 3) c.drawBitmap(raw, x.toFloat(), y.toFloat(), null)
        out.add(Hole(r, bits, mask))
    }
    val row = max(1, h / 20)
    return out.sortedWith(compareBy({ it.rect.top / row }, { it.rect.left }))
}

/** Lasso hanya menandai tempat foto di [shape]; gambar template [bmp] tidak diubah. */
class MakerView(c: Context, val bmp: Bitmap) : View(c) {
    var shape: Bitmap = Bitmap.createBitmap(bmp.width, bmp.height, Bitmap.Config.ARGB_8888)
        private set
    private var holes = emptyList<Hole>()
    private val history = mutableListOf<Bitmap>()
    private val path = Path()
    private var points = 0
    private val pink = Paint().apply { colorFilter = PorterDuffColorFilter(0x99FF5C9A.toInt(), PorterDuff.Mode.SRC_IN) }
    private val dash = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0xFFE0005A.toInt() }
    val marked get() = holes.isNotEmpty()
    private fun k() = min(width / bmp.width.toFloat(), height / bmp.height.toFloat())
    fun undo() { history.removeLastOrNull()?.let { shape = it; holes = findHoles(shape, true); invalidate() } }
    override fun onDraw(c: Canvas) {
        c.translate((width - bmp.width * k()) / 2, (height - bmp.height * k()) / 2); c.scale(k(), k())
        c.drawBitmap(bmp, 0f, 0f, null)
        for (h in holes) c.drawBitmap(h.mask, h.rect.left - 3f, h.rect.top - 3f, pink)
        dash.strokeWidth = 5 / k(); dash.pathEffect = DashPathEffect(floatArrayOf(14 / k(), 8 / k()), 0f)
        c.drawPath(path, dash)
    }
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val x = ((e.x - (width - bmp.width * k()) / 2) / k()).coerceIn(0f, bmp.width.toFloat())
        val y = ((e.y - (height - bmp.height * k()) / 2) / k()).coerceIn(0f, bmp.height.toFloat())
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { path.reset(); path.moveTo(x, y); points = 1 }
            MotionEvent.ACTION_MOVE -> { path.lineTo(x, y); points++ }
            MotionEvent.ACTION_UP -> {
                if (points > 5) {
                    path.close()
                    history.add(shape.copy(Bitmap.Config.ARGB_8888, true))
                    Canvas(shape).drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK })
                    holes = findHoles(shape, true)
                }
                path.reset()
            }
            MotionEvent.ACTION_CANCEL -> path.reset()
        }
        invalidate()
        return true
    }
}

class BoothView(c: Context, private val frame: Frame, private val photos: Array<Shot?>, private val stickers: MutableList<Sticker>, private val deco: Boolean) : View(c) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val empty = Paint().apply { colorFilter = PorterDuffColorFilter(0x66FF5C9A, PorterDuff.Mode.SRC_IN) }
    private val cut = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
    private val fw = frame.img.width
    private var k = 1f
    private var sticker: Sticker? = null
    private var hole = -1
    private var lastX = 0f
    private var lastY = 0f
    private var span = 0f
    private var angle = 0f
    private var travel = 0f
    private var selected: Sticker? = null
    private var mode = 0 // 0 geser, 1 ubah ukuran, 2 putar
    private var startDist = 1f
    private var startSize = 0f
    private var startRot = 0f
    private val knob get() = 16 * resources.displayMetrics.density / k
    private fun halfH(s: Sticker) = s.s / 2 * s.img.height / s.img.width
    // titik sentuh dalam koordinat aksesoris (tanpa rotasi)
    private fun local(s: Sticker, x: Float, y: Float): PointF {
        val r = Math.toRadians(-s.rot.toDouble()).toFloat()
        return PointF((x - s.x) * cos(r) - (y - s.y) * sin(r), (x - s.x) * sin(r) + (y - s.y) * cos(r))
    }
    private fun angleTo(s: Sticker, x: Float, y: Float) = Math.toDegrees(atan2(y - s.y, x - s.x).toDouble()).toFloat()
    // true bila sentuhan mengenai tombol pada aksesoris terpilih
    private fun handle(x: Float, y: Float): Boolean {
        val s = selected ?: return false
        val p = local(s, x, y); val hw = s.s / 2; val hh = halfH(s)
        fun near(hx: Float, hy: Float) = hypot(p.x - hx, p.y - hy) < knob * 1.4f
        when {
            near(-hw, -hh) -> { stickers.remove(s); selected = null; sticker = null }
            near(hw, hh) -> { mode = 1; sticker = s; startSize = s.s; startDist = max(1f, hypot(x - s.x, y - s.y)) }
            near(0f, -hh - knob * 2.5f) -> { mode = 2; sticker = s; startRot = s.rot - angleTo(s, x, y) }
            else -> return false
        }
        hole = -1; invalidate()
        return true
    }

    private val hold = Runnable {
        val s = sticker; val i = hole
        if (s != null || i < 0 || photos[i] == null) return@Runnable
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        val button = MaterialButton(context).apply { text = "🗑 Hapus" }
        val pop = PopupWindow(button, -2, -2, true)
        button.setOnClickListener { photos[i] = null; invalidate(); pop.dismiss() }
        val at = IntArray(2); getLocationOnScreen(at)
        pop.showAtLocation(this, Gravity.NO_GRAVITY, at[0] + lastX.toInt(), at[1] + lastY.toInt())
    }

    fun addPhoto(b: Bitmap, at: Int = photos.indexOfFirst { it == null }) { if (at in photos.indices) photos[at] = Shot(b); invalidate() }
    fun addSticker(b: Bitmap, x: Float = fw / 2f, y: Float = frame.img.height / 2f) {
        Sticker(b, x, y, fw * .25f).let { stickers.add(it); selected = it }; invalidate()
    }
    private fun holeAt(x: Float, y: Float) = frame.holes.indexOfFirst { it.contains(x.toInt(), y.toInt()) }

    init {
        setOnDragListener { _, e ->
            val b = e.localState
            if (e.action == DragEvent.ACTION_DROP && b is Bitmap) {
                if (deco) addSticker(b, e.x / k, e.y / k)
                else holeAt(e.x / k, e.y / k).let { if (it >= 0) addPhoto(b, it) }
            }
            true
        }
    }

    // skala supaya foto selalu menutup lubang
    private fun scale(s: Shot, h: Hole) = max(h.rect.width() / s.b.width.toFloat(), h.rect.height() / s.b.height.toFloat()) * s.z
    private fun clamp(s: Shot, h: Hole) {
        val mx = (s.b.width * scale(s, h) - h.rect.width()) / 2
        val my = (s.b.height * scale(s, h) - h.rect.height()) / 2
        s.dx = s.dx.coerceIn(-max(0f, mx), max(0f, mx)); s.dy = s.dy.coerceIn(-max(0f, my), max(0f, my))
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val two = e.pointerCount > 1
        val x = if (two) (e.getX(0) + e.getX(1)) / 2 else e.x
        val y = if (two) (e.getY(0) + e.getY(1)) / 2 else e.y
        val d = if (two) hypot(e.getX(1) - e.getX(0), e.getY(1) - e.getY(0)) else 0f
        val a = if (two) Math.toDegrees(atan2(e.getY(1) - e.getY(0), e.getX(1) - e.getX(0)).toDouble()).toFloat() else 0f
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                travel = 0f; mode = 0
                if (!handle(x / k, y / k)) {
                    sticker = stickers.lastOrNull { val p = local(it, x / k, y / k); abs(p.x) < it.s / 2 && abs(p.y) < halfH(it) }
                    selected = sticker
                    hole = if (sticker == null) holeAt(x / k, y / k) else -1
                    postDelayed(hold, 500); invalidate()
                }
            }
            MotionEvent.ACTION_POINTER_DOWN -> removeCallbacks(hold)
            MotionEvent.ACTION_MOVE -> {
                val mx = (x - lastX) / k; val my = (y - lastY) / k
                travel += abs(x - lastX) + abs(y - lastY)
                if (travel > ViewConfiguration.get(context).scaledTouchSlop) removeCallbacks(hold)
                val z = if (two && span > 0) d / span else 1f
                if (mode != 0) sticker?.also {
                    if (mode == 1) it.s = (startSize * hypot(x / k - it.x, y / k - it.y) / startDist).coerceIn(fw * .05f, fw * 1.5f)
                    else it.rot = angleTo(it, x / k, y / k) + startRot
                } else sticker?.also {
                    it.x += mx; it.y += my; it.s = (it.s * z).coerceIn(fw * .05f, fw * 1.5f)
                    if (two) it.rot += a - angle
                }
                photos.getOrNull(hole)?.let {
                    it.z = (it.z * z).coerceIn(1f, 5f); it.dx += mx; it.dy += my; clamp(it, frame.holes[hole])
                }
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> removeCallbacks(hold)
        }
        // setelah jumlah jari berubah, mulai hitung dari posisi jari yang tersisa
        if (e.actionMasked == MotionEvent.ACTION_POINTER_UP && e.pointerCount == 2) {
            val o = 1 - e.actionIndex; lastX = e.getX(o); lastY = e.getY(o); span = 0f
        } else { lastX = x; lastY = y; span = d; angle = a }
        return true
    }

    override fun onMeasure(ws: Int, hs: Int) {
        k = min(MeasureSpec.getSize(ws) / fw.toFloat(), MeasureSpec.getSize(hs) / frame.img.height.toFloat())
        setMeasuredDimension((fw * k).toInt(), (frame.img.height * k).toInt())
    }
    override fun onDraw(c: Canvas) {
        c.scale(k, k); render(c)
        if (!deco) frame.holes.forEachIndexed { i, h ->
            if (h.over && photos[i] == null) c.drawBitmap(h.mask, h.rect.left - 3f, h.rect.top - 3f, empty)
        }
        val s = selected ?: return
        val hw = s.s / 2; val hh = halfH(s); val r = knob
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = r * 1.3f }
        c.save(); c.rotate(s.rot, s.x, s.y); c.translate(s.x, s.y)
        p.style = Paint.Style.STROKE; p.strokeWidth = r / 6; p.color = 0xFF007DA8.toInt()
        c.drawRect(-hw, -hh, hw, hh, p); c.drawLine(0f, -hh, 0f, -hh - r * 2.5f, p)
        p.style = Paint.Style.FILL
        for ((icon, x, y) in listOf(Triple("✕", -hw, -hh), Triple("⤡", hw, hh), Triple("↻", 0f, -hh - r * 2.5f))) {
            p.color = 0xFF007DA8.toInt(); c.drawCircle(x, y, r, p)
            p.color = Color.WHITE; c.drawText(icon, x, y + r * .45f, p)
        }
        c.restore()
    }

    private fun render(c: Canvas) {
        holes(c, false)
        c.drawBitmap(frame.img, 0f, 0f, paint)
        holes(c, true)
        decorations(c)
    }

    private fun holes(c: Canvas, over: Boolean) {
        frame.holes.forEachIndexed { i, h ->
            if (h.over != over || (over && photos[i] == null)) return@forEachIndexed
            val l = h.rect.left - 3f; val t = h.rect.top - 3f
            c.saveLayer(l, t, l + h.mask.width, t + h.mask.height, null)
            c.drawColor(Color.WHITE)
            photos[i]?.let { s ->
                clamp(s, h)
                val z = scale(s, h)
                val x = h.rect.exactCenterX() - s.b.width * z / 2 + s.dx
                val y = h.rect.exactCenterY() - s.b.height * z / 2 + s.dy
                c.drawBitmap(s.b, null, RectF(x, y, x + s.b.width * z, y + s.b.height * z), paint)
            }
            c.drawBitmap(h.mask, l, t, cut)
            c.restore()
        }
    }

    private fun decorations(c: Canvas) {
        for (s in stickers) {
            val half = s.s / 2; val hh = half * s.img.height / s.img.width
            c.save(); c.rotate(s.rot, s.x, s.y)
            c.drawBitmap(s.img, null, RectF(s.x - half, s.y - hh, s.x + half, s.y + hh), paint)
            c.restore()
        }
    }
    fun export(): Bitmap = Bitmap.createBitmap(fw, frame.img.height, Bitmap.Config.ARGB_8888).also { render(Canvas(it)) }
}
