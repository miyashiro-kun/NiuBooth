package id.photobooth

import android.content.Context
import android.graphics.*
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facedetector.FaceDetector
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.*

val EFFECTS = listOf("Normal", "Mono", "Jadul", "Neon", "Pop Art", "Piksel", "Kembar")
private val EXTRA = """Anjing:*P #7a4a2a 60 -130 150 -150 165 -10 115 -60;@nO #222222 0 0 28 20;@mO #ff6f91 0 42 24 42;@mL #c2185b 4 0 10 0 70
Gentleman:P #1b1b1f -75 -130 -70 -270 70 -270 75 -130;P #1b1b1f -125 -135 125 -135 125 -110 -125 -110;P #c62828 -72 -170 72 -170 73 -145 -73 -145;@n*P #3b2314 0 22 35 12 95 35 115 15 90 58 40 55 0 38
Badut:*O #ff1744 100 -130 48 48;*O #ffd600 60 -175 52 52;O #00e676 0 -195 55 55;*O #2979ff 140 -70 40 40;@nO #ff1744 0 0 34 34;@nO #ffffff -10 -10 9 9
Iblis:*P #b00020 35 -125 110 -250 100 -175 85 -115;*L #b00020 10 20 -35 85 -22;@mP #ffffff 18 -4 32 -4 25 22;@mP #ffffff -32 -4 -18 -4 -25 22
Malaikat:L #ffd54f 16 -90 -215 -45 -240 45 -240 90 -215 45 -190 -45 -190 -90 -215;*O #ffffff 190 -20 35 90;*O #ffffff 215 40 28 70;*O #ff9ebc 70 55 22 12
Bajak Laut:P #212121 -140 -115 -90 -215 0 -250 90 -215 140 -115 0 -140;O #ffffff 0 -185 26 24;O #212121 -9 -188 6 6;O #212121 9 -188 6 6;O #111111 50 0 38 32;L #111111 7 -110 -60 50 0 115 -15
Alien:*L #43a047 7 30 -125 75 -230;*O #76ff03 78 -238 24 24;*O #111111 52 0 40 27;*O #ffffff 40 -9 9 7
Rusa:*L #8d5524 16 45 -130 95 -210 90 -290;*L #8d5524 12 85 -195 155 -240;*L #8d5524 10 93 -245 55 -285;@nO #e53935 0 0 30 26;@nO #ffffff -9 -9 7 6
Ninja:P #263238 -135 35 135 35 110 150 0 185 -110 150;P #c62828 -130 -105 130 -105 130 -55 -130 -55;O #cfd8dc 0 -80 30 20;P #c62828 125 -90 215 -50 185 -20 120 -65
Nangis:*P #4fc3f7 42 22 70 22 92 190 45 190;*O #4fc3f7 68 190 26 18;*L #111111 7 20 -55 80 -35;@mO #5d1020 0 8 30 24""".lines()
val FACES = listOf("Tanpa", "Nekomimi", "Kelinci", "Kacamata", "Mahkota") + EXTRA.map { it.substringBefore(':') }

class Effects(context: Context) {
    var effect = 0
    var face = 0
    val active get() = effect != 0 || face != 0
    private val detector by lazy {
        FaceDetector.createFromOptions(context, FaceDetector.FaceDetectorOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath("face_detector.tflite").build())
            .setRunningMode(RunningMode.IMAGE).build())
    }

    // src sudah dicerminkan; hasilnya bitmap baru
    @Synchronized fun apply(src: Bitmap): Bitmap {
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
        if (face != 0) for (d in detector.detect(BitmapImageBuilder(src).build()).detections()) {
            val k = d.keypoints().orElse(null) ?: continue
            val (a, b) = listOf(k[0], k[1]).sortedBy { it.x() }
            decorate(c, PointF(a.x() * w, a.y() * h), PointF(b.x() * w, b.y() * h),
                PointF(k[2].x() * w, k[2].y() * h), PointF(k[3].x() * w, k[3].y() * h))
        }
        return out
    }

    // satuan gambar = jarak antar mata, titik 0 = tengah mata
    private fun decorate(c: Canvas, a: PointF, b: PointF, nose: PointF, mouth: PointF) {
        val d = hypot(b.x - a.x, b.y - a.y)
        c.save()
        c.translate((a.x + b.x) / 2, (a.y + b.y) / 2)
        c.rotate(Math.toDegrees(atan2(b.y - a.y, b.x - a.x).toDouble()).toFloat())
        c.scale(d / 100, d / 100)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        fun poly(color: Long, vararg v: Int) {
            p.style = Paint.Style.FILL; p.color = color.toInt()
            c.drawPath(Path().apply { moveTo(v[0].toFloat(), v[1].toFloat()); for (i in 2 until v.size step 2) lineTo(v[i].toFloat(), v[i + 1].toFloat()); close() }, p)
        }
        fun oval(color: Long, x: Int, y: Int, rx: Int, ry: Int) {
            p.style = Paint.Style.FILL; p.color = color.toInt()
            c.drawOval((x - rx).toFloat(), (y - ry).toFloat(), (x + rx).toFloat(), (y + ry).toFloat(), p)
        }
        fun line(color: Long, x: Int, y: Int, x2: Int, y2: Int) {
            p.style = Paint.Style.STROKE; p.strokeWidth = 4f; p.color = color.toInt()
            c.drawLine(x.toFloat(), y.toFloat(), x2.toFloat(), y2.toFloat(), p)
        }
        for (s in listOf(-1, 1)) when (face) {
            1 -> {
                poly(0xFF2B2230, s * 40, -135, s * 140, -230, s * 135, -90)
                poly(0xFFFF8FB8, s * 65, -135, s * 125, -195, s * 120, -110)
                for (y in listOf(45, 65, 85)) line(0xFF2B2230, s * 55, y, s * 135, y + (y - 65) / 2)
            }
            2 -> { oval(0xFFFFFFFF, s * 55, -220, 32, 100); oval(0xFFFF8FB8, s * 55, -215, 15, 70) }
            3 -> {
                oval(0x88FF5C9A, s * 50, 0, 42, 34); p.style = Paint.Style.STROKE; p.strokeWidth = 9f; p.color = 0xFFE0005A.toInt()
                c.drawOval(s * 50 - 42f, -34f, s * 50 + 42f, 34f, p); line(0xFFE0005A, s * 8, -8, 0, -12)
            }
        }
        if (face == 4) {
            poly(0xFFFFC928, -90, -110, -105, -220, -48, -165, 0, -245, 48, -165, 105, -220, 90, -110)
            oval(0xFFE0005A, 0, -140, 14, 14)
        }
        if (face >= 5) {
            val angle = atan2(b.y - a.y, b.x - a.x)
            fun local(t: PointF): PointF {
                val x = t.x - (a.x + b.x) / 2; val y = t.y - (a.y + b.y) / 2
                return PointF((x * cos(angle) + y * sin(angle)) * 100 / d, (y * cos(angle) - x * sin(angle)) * 100 / d)
            }
            for (op in EXTRA[face - 5].substringAfter(':').split(';')) {
                val t = op.split(' ')
                val o = if (t[0].startsWith("@n")) local(nose) else if (t[0].startsWith("@m")) local(mouth) else PointF()
                val type = t[0].last()
                val v = t.drop(2).map { it.toFloat() }
                p.color = Color.parseColor(t[1])
                for (s in if ('*' in t[0]) listOf(1, -1) else listOf(1)) {
                    c.save(); c.translate(o.x, o.y); c.scale(s.toFloat(), 1f)
                    p.style = if (type == 'L') Paint.Style.STROKE else Paint.Style.FILL
                    if (type == 'O') c.drawOval(v[0] - v[2], v[1] - v[3], v[0] + v[2], v[1] + v[3], p)
                    else {
                        val pts = if (type == 'L') v.drop(1) else v
                        if (type == 'L') { p.strokeWidth = v[0]; p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND }
                        c.drawPath(Path().apply {
                            moveTo(pts[0], pts[1])
                            for (i in 2 until pts.size step 2) lineTo(pts[i], pts[i + 1])
                            if (type == 'P') close()
                        }, p)
                    }
                    c.restore()
                }
            }
        }
        c.restore()
    }
}
