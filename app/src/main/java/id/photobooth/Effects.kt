package id.photobooth

import android.content.Context
import android.graphics.*
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.framework.image.ByteBufferExtractor
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
import com.google.mediapipe.tasks.vision.imagesegmenter.ImageSegmenter
import java.io.File
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.*

val EFFECTS = listOf("Normal", "Mono", "Jadul", "Neon", "Pop Art", "Piksel", "Kembar")
private val STIKER = listOf("neko", "kelinci", "kacamata", "mahkota", "anjing", "rusa", "badut", "gentleman", "iblis", "malaikat")
val FACES = listOf("Tanpa", "Nekomimi", "Kelinci", "Kacamata", "Mahkota", "Anjing", "Rusa", "Badut", "Gentleman", "Iblis", "Malaikat") + MODEL_NAMES

val BACKGROUNDS = listOf("Asli", "Blur", "Studio", "Pantai", "Malam", "Pink")

class Effects(private val context: Context) {
    var effect = 0
    var face = 0
    var bg = 0 // indeks BACKGROUNDS, selebihnya gambar unggahan admin
    val active get() = effect != 0 || face != 0 || bg != 0
    private fun landmarker(mode: RunningMode, faces: Int) =
        FaceLandmarker.createFromOptions(context, FaceLandmarker.FaceLandmarkerOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath("face_landmarker.task").build())
            .setRunningMode(mode).setNumFaces(faces).build())
    private val detector by lazy { landmarker(RunningMode.IMAGE, 5) }
    // pratinjau: mode VIDEO melacak wajah antar frame, jauh lebih ringan
    private val tracker by lazy { landmarker(RunningMode.VIDEO, 2) }
    private fun faces(src: Bitmap, time: Long?) = BitmapImageBuilder(src).build().let {
        if (time == null) detector.detect(it) else tracker.detectForVideo(it, time)
    }.faceLandmarks()

    // src sudah dicerminkan; hasilnya bitmap baru
    @Synchronized fun apply(input: Bitmap, time: Long? = null): Bitmap {
        val src = if (bg == 0) input else replaceBackground(input)
        val w = src.width; val h = src.height
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        val all = Rect(0, 0, w, h)
        fun tone(dark: Int, light: Int): ColorMatrixColorFilter {
            fun row(a: Int, b: Int) = ((b - a) / 255f).let { floatArrayOf(.3f * it, .59f * it, .11f * it, 0f, a.toFloat()) }
            return ColorMatrixColorFilter(row(Color.red(dark), Color.red(light)) + row(Color.green(dark), Color.green(light)) +
                row(Color.blue(dark), Color.blue(light)) + floatArrayOf(0f, 0f, 0f, 1f, 0f))
        }
        when (effect) {
            1 -> p.colorFilter = tone(Color.BLACK, Color.WHITE)
            2 -> p.colorFilter = tone(0xFF3B2314.toInt(), 0xFFFFEBC4.toInt())
            3 -> p.colorFilter = tone(0xFF2B0A6B.toInt(), 0xFF5CFFF1.toInt())
        }
        c.drawBitmap(src, 0f, 0f, p)
        when (effect) {
            2 -> c.drawText(SimpleDateFormat("''yy MM dd", Locale.US).format(Date()), w * .95f, h * .94f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFF8A1F.toInt(); textSize = w * .05f; textAlign = Paint.Align.RIGHT; typeface = Typeface.MONOSPACE })
            4 -> listOf(0xFF3A0CA3 to 0xFFFFD60A, 0xFFD00070 to 0xFF9BF6FF, 0xFF005F40 to 0xFFFF99C8, 0xFFB02000 to 0xFFCAFFBF)
                .forEachIndexed { i, (a, b) ->
                    val x = i % 2 * w / 2; val y = i / 2 * h / 2
                    p.colorFilter = tone(a.toInt(), b.toInt())
                    c.drawBitmap(src, all, Rect(x, y, x + w / 2, y + h / 2), p)
                }
            5 -> c.drawBitmap(Bitmap.createScaledBitmap(src, 64, max(1, 64 * h / w), true), null, all, Paint())
            6 -> { c.save(); c.scale(-1f, 1f, w / 2f, 0f); c.clipRect(w / 2, 0, w, h); c.drawBitmap(src, 0f, 0f, null); c.restore() }
        }
        if (face != 0) for (l in faces(src, time)) {
            fun pt(i: Int) = PointF(l[i].x() * w, l[i].y() * h)
            fun mid(i: Int, j: Int) = PointF((pt(i).x + pt(j).x) / 2, (pt(i).y + pt(j).y) / 2)
            val (a, b) = listOf(mid(33, 133), mid(362, 263)).sortedBy { it.x }
            val model = face - 1 - STIKER.size
            if (model < 0) { decorate(c, src, a, b, pt(4), pt(10)); continue }
            // ruang 3D: x kanan, y atas, z ke kamera
            fun v(i: Int) = floatArrayOf(l[i].x() * w, -l[i].y() * h, -l[i].z() * w)
            fun sub(p: FloatArray, q: FloatArray) = FloatArray(3) { p[it] - q[it] }
            fun unit(p: FloatArray) = hypot(hypot(p[0], p[1]), p[2]).let { n -> FloatArray(3) { p[it] / n } }
            fun center(i: Int, j: Int) = FloatArray(3) { (v(i)[it] + v(j)[it]) / 2 }
            val (left, right) = listOf(center(33, 133), center(362, 263)).sortedBy { it[0] }
            val across = sub(right, left)
            val x = unit(across)
            val up = sub(v(10), v(152))
            val dot = up[0] * x[0] + up[1] * x[1] + up[2] * x[2]
            val y = unit(FloatArray(3) { up[it] - dot * x[it] })
            val z = floatArrayOf(x[1] * y[2] - x[2] * y[1], x[2] * y[0] - x[0] * y[2], x[0] * y[1] - x[1] * y[0])
            val size = hypot(hypot(across[0], across[1]), across[2]) / 100
            if (size < .08f) continue
            val mata = FloatArray(3) { (left[it] + right[it]) / 2 }
            val px = src.getPixel(pt(4).x.toInt().coerceIn(0, w - 1), pt(4).y.toInt().coerceIn(0, h - 1))
            val light = ((Color.red(px) + Color.green(px) + Color.blue(px)) / 450f).coerceIn(.55f, 1.15f)
            c.drawBitmap(model3d.render(model, w, h, x + y + z, mata, size, light), 0f, 0f, null)
        }
        return out
    }

    private val segmenter by lazy {
        ImageSegmenter.createFromOptions(context, ImageSegmenter.ImageSegmenterOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath("selfie_segmenter.tflite").build())
            .setRunningMode(RunningMode.IMAGE).setOutputConfidenceMasks(true).setOutputCategoryMask(false).build())
    }
    private val customs = HashMap<String, Bitmap?>()

    private fun replaceBackground(input: Bitmap): Bitmap {
        val w = input.width; val h = input.height
        // mask terakhir = peluang piksel adalah orang
        val mask = segmenter.segment(BitmapImageBuilder(input).build()).confidenceMasks().get().last()
        val values = ByteBufferExtractor.extract(mask).order(ByteOrder.nativeOrder()).asFloatBuffer()
        val alpha = IntArray(mask.width * mask.height) { (((values.get(it) - .3f) / .4f).coerceIn(0f, 1f) * 255).toInt() shl 24 }
        val person = Bitmap.createBitmap(alpha, mask.width, mask.height, Bitmap.Config.ARGB_8888)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        backdrop(c, input)
        c.saveLayer(0f, 0f, w.toFloat(), h.toFloat(), null)
        c.drawBitmap(input, 0f, 0f, null)
        c.drawBitmap(person, null, Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) })
        c.restore()
        return out
    }

    private fun backdrop(c: Canvas, input: Bitmap) {
        val w = input.width.toFloat(); val h = input.height.toFloat()
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        fun sky(top: Int, bottom: Int) {
            p.shader = LinearGradient(0f, 0f, 0f, h, top, bottom, Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, w, h, p); p.shader = null
        }
        when (bg) {
            1 -> {
                val small = Bitmap.createScaledBitmap(input, max(1, input.width / 24), max(1, input.height / 24), true)
                c.drawBitmap(small, null, RectF(0f, 0f, w, h), p)
            }
            2 -> {
                p.shader = RadialGradient(w / 2, h * .4f, max(w, h) * .75f, 0xFFF4F4F4.toInt(), 0xFF6E6E78.toInt(), Shader.TileMode.CLAMP)
                c.drawRect(0f, 0f, w, h, p)
            }
            3 -> {
                sky(0xFF4FC3F7.toInt(), 0xFFE1F5FE.toInt())
                p.color = 0xFFFFE066.toInt(); c.drawCircle(w * .8f, h * .15f, w * .09f, p)
                p.color = 0xFF0288D1.toInt(); c.drawRect(0f, h * .58f, w, h * .75f, p)
                p.color = 0xFFF2D49B.toInt(); c.drawRect(0f, h * .75f, w, h, p)
            }
            4 -> {
                sky(0xFF050522.toInt(), 0xFF3B1F6B.toInt())
                val r = java.util.Random(7) // tetap, supaya bintang tidak berkedip
                p.color = Color.WHITE
                repeat(90) { c.drawCircle(r.nextFloat() * w, r.nextFloat() * h, w * (.002f + r.nextFloat() * .004f), p) }
            }
            5 -> {
                sky(0xFFFF9AC1.toInt(), 0xFFFFE3EE.toInt())
                p.color = 0x55FFFFFF
                for (i in 0..7) for (j in 0..10) c.drawCircle((i + j % 2 * .5f) * w / 7, j * h / 10, w * .025f, p)
            }
            else -> {
                val f = File(context.filesDir, "bg").listFiles()?.sortedBy { it.name }?.getOrNull(bg - BACKGROUNDS.size)
                val b = f?.let { customs.getOrPut(it.path) { BitmapFactory.decodeFile(it.path) } }
                if (b == null) c.drawBitmap(input, 0f, 0f, null)
                else {
                    val z = max(w / b.width, h / b.height)
                    c.drawBitmap(b, null, RectF((w - b.width * z) / 2, (h - b.height * z) / 2, (w + b.width * z) / 2, (h + b.height * z) / 2), p)
                }
            }
        }
    }

    private val model3d by lazy { Model3D(context) }
    private val cache = HashMap<String, Bitmap?>()
    private fun sticker(name: String) = cache.getOrPut(name) {
        runCatching { context.assets.open("face/$name.png").use { BitmapFactory.decodeStream(it) } }.getOrNull()
    }

    // satuan = jarak antar mata; kanvas stiker: x -250..250, y -340..180
    private fun decorate(c: Canvas, src: Bitmap, a: PointF, b: PointF, nose: PointF, top: PointF) {
        val d = hypot(b.x - a.x, b.y - a.y)
        if (d < 8f) return
        val angle = atan2(b.y - a.y, b.x - a.x)
        fun local(t: PointF): PointF {
            val x = t.x - (a.x + b.x) / 2; val y = t.y - (a.y + b.y) / 2
            return PointF((x * cos(angle) + y * sin(angle)) * 100 / d, (y * cos(angle) - x * sin(angle)) * 100 / d)
        }
        // samakan terang stiker dengan cahaya di wajah
        var sum = 0f
        for (i in -3..3) for (j in -3..3) {
            val px = src.getPixel((nose.x + i * d / 12).toInt().coerceIn(0, src.width - 1), (nose.y + j * d / 12).toInt().coerceIn(0, src.height - 1))
            sum += .3f * Color.red(px) + .59f * Color.green(px) + .11f * Color.blue(px)
        }
        val k = (sum / 49 / 145).coerceIn(.45f, 1.12f)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        p.colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setScale(k, k, k, 1f) })
        if (effect == 1) p.colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
        c.save()
        c.translate((a.x + b.x) / 2, (a.y + b.y) / 2)
        c.rotate(Math.toDegrees(angle.toDouble()).toFloat())
        c.scale(d / 100, d / 100)
        fun put(layer: String, dx: Float, dy: Float) {
            val s = sticker("${STIKER[face - 1]}_$layer") ?: return
            c.drawBitmap(s, null, RectF(-250f + dx, -340f + dy, 250f + dx, 180f + dy), p)
        }
        val n = local(nose)
        val lift = if (face == 3) 0f else (local(top).y + 100f).coerceIn(-40f, 40f)
        put("head", if (face == 3) 0f else n.x * .25f, lift)
        put("nose", n.x, n.y - 60f)
        c.restore()
    }
}
