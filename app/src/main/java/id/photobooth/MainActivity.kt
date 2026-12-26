package id.photobooth

import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.graphics.*
import android.media.MediaActionSound
import android.net.Uri
import android.os.*
import android.view.*
import android.view.animation.*
import android.widget.*
import androidx.activity.*
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.print.PrintHelper
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.gesturerecognizer.GestureRecognizer
import java.io.File
import java.util.concurrent.Executors

class MainActivity : ComponentActivity() {
    private val shots = mutableListOf<Bitmap>()
    private val stickers = mutableListOf<Sticker>()
    private var size = SIZES[0]
    private var slots = arrayOfNulls<Bitmap>(0)
    private var retake = -1
    private var dir = 1
    private var toastAnchor: View? = null
    private var toastView: View? = null
    private val sound by lazy { MediaActionSound() }
    private var busy = false
    private var onCamera = false
    private var back: () -> Unit = { finish() }
    private var current: File? = null
    private var provider: ProcessCameraProvider? = null
    private val worker = Executors.newSingleThreadExecutor()
    private val ui = Handler(Looper.getMainLooper())
    private val recognizer by lazy {
        GestureRecognizer.createFromOptions(this, GestureRecognizer.GestureRecognizerOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath("gesture_recognizer.task").build())
            .setRunningMode(RunningMode.VIDEO).build())
    }
    private val permission = registerForActivityResult(RequestPermission()) { if (it) camera() else toast("Izin kamera ditolak") }
    private val saveAs = registerForActivityResult(CreateDocument("image/jpeg")) { uri: Uri? ->
        val f = current
        if (uri != null && f != null) {
            contentResolver.openOutputStream(uri)?.use { o -> f.inputStream().use { it.copyTo(o) } }
            toast("Tersimpan")
        }
    }

    override fun onCreate(b: Bundle?) {
        val start = SystemClock.uptimeMillis()
        installSplashScreen().setKeepOnScreenCondition { SystemClock.uptimeMillis() - start < 900 }
        super.onCreate(b)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { dir = -1; back() }
        })
        menu()
    }

    // ---- helper UI ----
    private fun toast(s: String) {
        val root = findViewById<ViewGroup>(android.R.id.content)
        root.post {
            toastView?.let { root.removeView(it) }
            val text = label(s, 14f).apply { setTextColor(Color.WHITE); setPadding(dp(20), dp(10), dp(20), dp(10)) }
            val pill = card(text, 0xF2007DA8.toInt())
            val bottom = toastAnchor?.let { root.height - it.top + dp(12) } ?: dp(96)
            root.addView(pill, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = bottom })
            toastView = pill
            pill.alpha = 0f; pill.translationY = dp(20).toFloat()
            pill.animate().alpha(1f).translationY(0f).setDuration(200)
            pill.postDelayed({ pill.animate().alpha(0f).setDuration(250).withEndAction { root.removeView(pill) } }, 2000)
        }
    }
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun button(t: String, outlined: Boolean = false, f: () -> Unit): MaterialButton {
        val b = if (outlined) MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle) else MaterialButton(this)
        return b.apply { text = t; textSize = 16f; minHeight = dp(56); cornerRadius = dp(28); setOnClickListener { f() } }
    }
    private fun label(t: String, sp: Float = 16f) = TextView(this).apply {
        text = t; textSize = sp; gravity = Gravity.CENTER; setPadding(0, dp(8), 0, dp(8))
        if (sp > 20f) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private fun card(v: View, color: Int = 0xFFE3F6FD.toInt()) = MaterialCardView(this).apply {
        radius = dp(24).toFloat(); strokeWidth = 0; setCardBackgroundColor(color); addView(v)
    }
    private fun spaced(v: View) = v.apply { layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) } }
    private fun column(vararg v: View) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
        setPadding(dp(20), dp(24), dp(20), dp(20)); v.forEach { addView(it) }
    }
    private fun fill(v: View) = v.apply { layoutParams = LinearLayout.LayoutParams(-1, 0, 1f) }
    private fun show(v: View, onBack: () -> Unit) {
        if (onCamera) { onCamera = false; provider?.unbindAll(); ui.removeCallbacksAndMessages(null); busy = false }
        back = onBack; toastAnchor = null; setContentView(v)
        v.alpha = 0f; v.translationX = dir * dp(96).toFloat()
        v.animate().alpha(1f).translationX(0f).setDuration(350).setInterpolator(DecelerateInterpolator(2f))
        dir = 1
    }

    private fun nav(onBack: () -> Unit, next: String? = null, go: () -> Unit = {}) = LinearLayout(this).apply {
        fun wide() = LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(4), 0, dp(4), 0) }
        addView(button("◀ Kembali", true) { dir = -1; onBack() }, wide())
        if (next != null) addView(button(next) { go() }, wide())
    }

    private fun menu() {
        val hero = card(label("📸", 96f).apply { setPadding(0, dp(48), 0, dp(48)) }, 0xFFC2EEFF.toInt())
        show(column(label("Photo Booth", 36f), label("Abadikan momen serumu ✨"), spaced(hero),
            fill(View(this)),
            spaced(button("Mulai Foto") { shots.clear(); retake = -1; camera() }),
            button("Gallery", true) { gallery() })) { finish() }
    }

    private fun gallery() {
        val files = getExternalFilesDir(null)?.listFiles()?.sortedByDescending { it.name } ?: emptyList()
        val grid = GridLayout(this).apply { columnCount = 3 }
        for (f in files) grid.addView(card(ImageView(this).apply {
            setImageBitmap(BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = 4 }))
            layoutParams = ViewGroup.LayoutParams(resources.displayMetrics.widthPixels / 3 - dp(22), dp(160))
            setOnClickListener { output(f) { gallery() } }
        }).apply { layoutParams = GridLayout.LayoutParams().apply { setMargins(dp(4), dp(4), dp(4), dp(4)) } })
        val title = label(if (files.isEmpty()) "Belum ada foto" else "Gallery", 28f)
        show(column(title, fill(ScrollView(this).apply { addView(grid) }), nav({ menu() }))) { menu() }
    }

    // ---- kamera ----
    private fun camera() {
        if (checkSelfPermission(Manifest.permission.CAMERA) != 0) { permission.launch(Manifest.permission.CAMERA); return }
        val root = FrameLayout(this)
        val preview = PreviewView(this).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE }
        val stack = column().apply { setPadding(0, dp(32), dp(8), 0) }
        val count = TextView(this).apply { textSize = 96f; setTextColor(Color.WHITE); setShadowLayer(8f, 0f, 0f, Color.BLACK) }
        val capture = ImageCapture.Builder().build()

        fun refresh() {
            stack.removeAllViews()
            shots.forEachIndexed { i, b ->
                stack.addView(ImageView(this).apply {
                    setImageBitmap(b); scaleType = ImageView.ScaleType.CENTER_CROP; setPadding(3, 3, 3, 3)
                    setBackgroundColor(Color.WHITE)
                    layoutParams = LinearLayout.LayoutParams(dp(60), dp(80)).apply { bottomMargin = dp(6) }
                    setOnClickListener {
                        MaterialAlertDialogBuilder(this@MainActivity)
                            .setView(ImageView(this@MainActivity).apply { setImageBitmap(b); adjustViewBounds = true })
                            .setPositiveButton("Retake") { _, _ -> retake = i; toast("Jepret ulang foto ${i + 1}") }
                            .setNegativeButton("Hapus") { _, _ -> shots.removeAt(i); retake = -1; refresh() }
                            .setNeutralButton("Tutup", null).show()
                    }
                })
            }
        }
        fun fly(b: Bitmap, index: Int) {
            val flash = View(this).apply { setBackgroundColor(Color.WHITE) }
            root.addView(flash)
            flash.animate().alpha(0f).setDuration(280).withEndAction { root.removeView(flash) }
            val shot = ImageView(this).apply {
                setImageBitmap(b); scaleType = ImageView.ScaleType.CENTER_CROP
                setBackgroundColor(Color.WHITE); setPadding(dp(12), dp(12), dp(12), dp(48)); elevation = dp(12).toFloat()
                rotation = -9f; scaleX = 1.3f; scaleY = 1.3f; alpha = 0f
            }
            root.addView(shot, FrameLayout.LayoutParams(dp(240), dp(320), Gravity.CENTER))
            val thumb = stack.getChildAt(index)
            thumb.alpha = 0f
            shot.animate().alpha(1f).scaleX(1f).scaleY(1f).rotation(-6f).setDuration(260)
                .setInterpolator(OvershootInterpolator()).withEndAction {
                    val z = thumb.width / shot.width.toFloat()
                    shot.animate().setStartDelay(500).setDuration(700).setInterpolator(PathInterpolator(.3f, 0f, 0f, 1f))
                        .translationX(stack.left + thumb.left + thumb.width / 2f - shot.left - shot.width / 2f)
                        .translationY(stack.top + thumb.top + thumb.height / 2f - shot.top - shot.height / 2f)
                        .scaleX(z).scaleY(z).rotation(0f)
                        .withEndAction { thumb.alpha = 1f; root.removeView(shot); busy = false }
                }
        }
        fun snap() {
            capture.takePicture(ContextCompat.getMainExecutor(this), object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(p: ImageProxy) {
                    val raw = p.toBitmap()
                    val z = minOf(1f, 1600f / maxOf(raw.width, raw.height))
                    val m = Matrix().apply { postRotate(p.imageInfo.rotationDegrees.toFloat()); postScale(-z, z) } // mirror
                    val b = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
                    p.close()
                    if (!onCamera) return
                    val index = if (retake in shots.indices) retake.also { shots[it] = b } else shots.size.also { shots.add(b) }
                    retake = -1
                    refresh()
                    sound.play(MediaActionSound.SHUTTER_CLICK)
                    fly(b, index)
                }
                override fun onError(e: ImageCaptureException) { busy = false; toast("Gagal: ${e.message}") }
            })
        }
        fun countdown(n: Int) {
            if (n == 0) { count.text = ""; snap(); return }
            busy = true; count.text = "$n"
            ui.postDelayed({ countdown(n - 1) }, 1000)
        }

        val bar = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            addView(button("◀", true) { dir = -1; menu() })
            addView(button("⬤") { if (!busy) { busy = true; snap() } }.apply {
                textSize = 30f; insetTop = 0; insetBottom = 0; setPadding(0, 0, 0, 0); cornerRadius = dp(40)
                layoutParams = LinearLayout.LayoutParams(dp(80), dp(80)).apply { marginStart = dp(24); marginEnd = dp(24) }
            })
            addView(button("Next ▶") { if (shots.isEmpty()) toast("Ambil foto dulu") else sizes() })
        }
        root.addView(preview)
        root.addView(stack, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END))
        root.addView(count, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        bar.setPadding(dp(16), dp(16), dp(16), dp(16))
        val panel = card(bar, 0xE6F5FCFF.toInt())
        root.addView(panel, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { setMargins(dp(16), 0, dp(16), dp(24)) })
        show(root) { menu() }
        onCamera = true
        toastAnchor = panel
        refresh()
        toast("Tekan ⬤ atau tunjukkan telapak tangan ✋")

        var last = 0L
        var palm = 0
        val analysis = ImageAnalysis.Builder().setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888).build()
        analysis.setAnalyzer(worker) { p ->
            val now = SystemClock.uptimeMillis()
            if (now - last > 300 && !busy) {
                last = now
                val raw = p.toBitmap()
                val m = Matrix().apply { postRotate(p.imageInfo.rotationDegrees.toFloat()) }
                val b = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
                val found = recognizer.recognizeForVideo(BitmapImageBuilder(b).build(), now)
                    .gestures().any { it.firstOrNull()?.categoryName() == "Open_Palm" }
                palm = if (found) palm + 1 else 0
                if (palm >= 2) { palm = 0; ui.post { if (onCamera && !busy) countdown(3) } }
            }
            p.close()
        }
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            if (!onCamera) return@addListener
            provider = future.get().also {
                it.unbindAll()
                val cam = if (it.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                val pv = Preview.Builder().build().apply { setSurfaceProvider(preview.surfaceProvider) }
                it.bindToLifecycle(this, cam, pv, capture, analysis)
            }
        }, ContextCompat.getMainExecutor(this))
    }

    // ---- ukuran, bingkai, aksesoris ----
    private fun sizes() {
        var pick = SIZES.indexOf(size)
        val cards = mutableListOf<MaterialCardView>()
        val cols = List(2) { column().apply { setPadding(dp(5), 0, dp(5), 0) } }
        val heights = FloatArray(2)
        fun mark() = cards.forEachIndexed { j, c -> c.isChecked = j == pick; c.strokeWidth = if (j == pick) dp(3) else 0 }
        SIZES.forEachIndexed { i, s ->
            val paper = ImageView(this).apply {
                adjustViewBounds = true
                setImageBitmap(BoothView(this@MainActivity, s, arrayOfNulls(s.count), mutableListOf()).export(40f))
            }
            val c = card(column(paper, label("${s.name} cm\n${s.count} foto", 13f)).apply { setPadding(dp(14), dp(14), dp(14), dp(8)) })
            c.isCheckable = true; c.strokeColor = 0xFF007DA8.toInt()
            c.setOnClickListener { pick = i; mark() }
            cards.add(c)
            val n = if (heights[0] <= heights[1]) 0 else 1
            heights[n] += s.h / s.w + .4f
            cols[n].addView(spaced(c))
        }
        mark()
        val grid = LinearLayout(this).apply { cols.forEach { addView(it, LinearLayout.LayoutParams(0, -2, 1f)) } }
        show(column(label("Pilih ukuran", 28f), fill(ScrollView(this).apply { addView(grid) }),
            nav({ camera() }, "Next ▶") { size = SIZES[pick]; slots = arrayOfNulls(size.count); stickers.clear(); editor(false) })) { camera() }
    }

    private fun editor(deco: Boolean) {
        val booth = BoothView(this, size, slots, stickers)
        val tray = LinearLayout(this)
        val items: List<Any> = if (deco) listOf("🎀", "👑", "❤️", "⭐", "🕶️", "🌸", "🦋", "🎉", "🐱", "✨") else shots
        for (item in items) tray.addView((if (item is Bitmap) ImageView(this).apply {
            setImageBitmap(item); layoutParams = LinearLayout.LayoutParams(dp(80), dp(100)); setPadding(6, 6, 6, 6)
        } else TextView(this).apply { text = item as String; textSize = 40f; setPadding(12, 0, 12, 0) }).apply {
            setOnLongClickListener { startDragAndDrop(null, View.DragShadowBuilder(this), item, 0) }
        })
        val holder = FrameLayout(this).apply { addView(booth, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER)) }
        show(column(
            label(if (deco) "Hias fotomu ✨" else "Susun fotomu", 28f),
            label(if (deco) "Tahan & seret aksesoris. Ketuk: ubah ukuran" else "Tahan & seret foto ke bingkai"),
            fill(holder), spaced(card(HorizontalScrollView(this).apply { setPadding(dp(8), dp(8), dp(8), dp(8)); addView(tray) })),
            nav({ if (deco) editor(false) else sizes() }, "Next ▶") {
                if (deco) finishPhoto(booth.export())
                else if (slots.any { it == null }) toast("Isi semua kotak dulu") else editor(true)
            })) { if (deco) editor(false) else sizes() }
    }

    // ---- hasil ----
    private fun finishPhoto(b: Bitmap) {
        val f = File(getExternalFilesDir(null), "booth_${System.currentTimeMillis()}.jpg")
        f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        output(f) { editor(true) }
    }

    private fun output(f: File, onBack: () -> Unit) {
        current = f
        val b = BitmapFactory.decodeFile(f.path)
        val image = ImageView(this).apply { setImageBitmap(b) }
        show(column(fill(image),
            button("Print (WiFi / USB)") {
                PrintHelper(this).apply { scaleMode = PrintHelper.SCALE_MODE_FIT }.printBitmap(f.name, b)
            },
            button("Save As (termasuk flashdisk USB)", true) { saveAs.launch(f.name) },
            button("Share", true) {
                val uri = FileProvider.getUriForFile(this, "id.photobooth.files", f)
                startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("image/jpeg")
                    .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Bagikan"))
            },
            nav(onBack, "Menu utama") { menu() })) { onBack() }
    }
}
