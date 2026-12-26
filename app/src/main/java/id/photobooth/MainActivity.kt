package id.photobooth

import android.Manifest
import android.app.ActivityManager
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : ComponentActivity() {
    private val shots = mutableListOf<Bitmap>()
    private val stickers = mutableListOf<Sticker>()
    private var size = SIZES[0]
    private var frame: Frame? = null
    private var slots = arrayOfNulls<Shot>(0)
    private var pickFrame = true
    private val picker = registerForActivityResult(GetContent()) { uri: Uri? ->
        val b = uri?.let { loadImage(this, it, if (pickFrame) 1800 else 600) } ?: return@registerForActivityResult
        if (pickFrame) maker(b) else { store("acc", b); editor(true) }
    }
    private fun folder(name: String) = File(filesDir, name).apply { mkdirs() }
    private fun files(name: String) = folder(name).listFiles()?.sortedBy { it.name } ?: emptyList()
    private fun store(name: String, b: Bitmap) =
        File(folder(name), "${System.currentTimeMillis()}.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    private fun title(t: String) = label(t, 18f).apply { typeface = Typeface.DEFAULT_BOLD; setPadding(0, 0, 0, dp(4)) }
    private fun page(vararg v: View) = column(*v).apply { setPadding(dp(16), dp(8), dp(16), dp(12)) }
    private fun confirmDelete(f: File, after: () -> Unit) {
        MaterialAlertDialogBuilder(this).setMessage("Hapus item ini?")
            .setPositiveButton("Hapus") { _, _ -> f.delete(); after() }.setNegativeButton("Batal", null).show()
    }
    private fun maker(b: Bitmap) {
        val view = MakerView(this, b)
        show(page(title("Tandai tempat foto"), label("Tarik garis mengelilingi tempat foto. Bisa lebih dari satu.", 13f), fill(view),
            spaced(button("Undo", true) { view.undo() }),
            nav({ adminPage() }, "Simpan") {
                if (!view.marked && findHoles(view.bmp).isEmpty()) toast("Lingkari tempat foto dulu") else {
                    val name = "${System.currentTimeMillis()}.png"
                    fun save(dir: String, image: Bitmap) = File(folder(dir), name).outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    save("frames", view.bmp)
                    if (view.marked) save("shapes", view.shape)
                    adminPage(); toast("Bingkai tersimpan")
                }
            })) { adminPage() }
    }
    private fun askPin() {
        val prefs = getSharedPreferences("admin", MODE_PRIVATE)
        val saved = prefs.getString("pin", null)
        val input = EditText(this).apply { inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD }
        MaterialAlertDialogBuilder(this).setTitle(if (saved == null) "Buat PIN admin (min. 4 angka)" else "Masukkan PIN admin")
            .setView(input).setNegativeButton("Batal", null)
            .setPositiveButton("OK") { _, _ ->
                val pin = input.text.toString()
                if (saved == null && pin.length >= 4) { prefs.edit().putString("pin", pin).apply(); adminPage() }
                else if (pin == saved) adminPage() else toast("PIN salah / terlalu pendek")
            }.show()
    }
    private fun adminPage() {
        val list = column()
        files("frames").forEach { f ->
            list.addView(spaced(card(ImageView(this).apply {
                adjustViewBounds = true; maxHeight = dp(220); setPadding(dp(10), dp(10), dp(10), dp(10))
                setImageBitmap(BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = 4 }))
                setOnClickListener { confirmDelete(f) { File(folder("shapes"), f.name).delete(); adminPage() } }
            })))
        }
        files("bg").forEachIndexed { i, f ->
            list.addView(spaced(button("Background ${i + 1} (ketuk untuk hapus)", true) { confirmDelete(f) { adminPage() } }))
        }
        list.addView(spaced(button("+ Upload background", true) { pickBg.launch("image/*") }))
        list.addView(spaced(button("Teks acara & tanggal", true) { eventDialog() }))
        list.addView(spaced(button(if (kiosk) "Matikan mode kiosk" else "Aktifkan mode kiosk", true) {
            settings.edit().putBoolean("kiosk", !kiosk).apply(); applyKiosk(); adminPage()
        }))
        show(page(title("Pengaturan admin"), label("Ketuk bingkai untuk menghapus", 13f), fill(ScrollView(this).apply { addView(list) }),
            spaced(button("+ Upload template") { pickFrame = true; picker.launch("image/*") }),
            nav({ menu() }))) { menu() }
    }

    private val settings by lazy { getSharedPreferences("admin", MODE_PRIVATE) }
    private val kiosk get() = settings.getBoolean("kiosk", false)
    private var timer = 0 // detik, 0 = langsung jepret
    private var target = 4 // jumlah foto mode otomatis
    private var burst = 0 // sisa jepretan otomatis
    @Volatile private var recording = false
    private val pickBg = registerForActivityResult(GetContent()) { uri: Uri? ->
        uri?.let { loadImage(this, it, 1600) }?.let { store("bg", it); adminPage() }
    }
    private val saveGif = registerForActivityResult(CreateDocument("image/gif")) { uri: Uri? -> copyTo(uri) }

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
    private val fx by lazy { Effects(this) }
    private val permission = registerForActivityResult(RequestPermission()) { if (it) camera() else toast("Izin kamera ditolak") }
    private val saveAs = registerForActivityResult(CreateDocument("image/jpeg")) { uri: Uri? ->
        copyTo(uri)
    }

    private fun copyTo(uri: Uri?) {
        val f = current
        if (uri != null && f != null) {
            contentResolver.openOutputStream(uri)?.use { o -> f.inputStream().use { it.copyTo(o) } }
            toast("Tersimpan")
        }
    }

    private fun locked() = getSystemService(ActivityManager::class.java).lockTaskModeState != ActivityManager.LOCK_TASK_MODE_NONE
    private fun applyKiosk() {
        if (kiosk) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if (!locked()) startLockTask()
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if (locked()) stopLockTask()
        }
    }
    private fun eventDialog() {
        val input = EditText(this).apply { hint = "mis. Ulang Tahun Niu"; setText(settings.getString("event", "")) }
        val date = CheckBox(this).apply { text = "Tampilkan tanggal"; isChecked = settings.getBoolean("date", false) }
        MaterialAlertDialogBuilder(this).setTitle("Teks acara (bingkai bawaan)")
            .setView(column(input, date).apply { setPadding(dp(20), dp(8), dp(20), 0) })
            .setNegativeButton("Batal", null)
            .setPositiveButton("Simpan") { _, _ ->
                settings.edit().putString("event", input.text.toString().trim()).putBoolean("date", date.isChecked).apply()
            }.show()
    }
    private fun caption() = settings.getString("event", "") ?: ""
    private fun today() = if (settings.getBoolean("date", false)) SimpleDateFormat("d MMMM yyyy", Locale("id", "ID")).format(Date()) else ""

    override fun onCreate(b: Bundle?) {
        val start = SystemClock.uptimeMillis()
        installSplashScreen().setKeepOnScreenCondition { SystemClock.uptimeMillis() - start < 900 }
        super.onCreate(b)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { dir = -1; back() }
        })
        menu()
        if (kiosk) window.decorView.post { applyKiosk() }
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
        if (onCamera) { onCamera = false; provider?.unbindAll(); ui.removeCallbacksAndMessages(null); busy = false; burst = 0; recording = false }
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
            spaced(button("Pengaturan (admin)", true) { askPin() }),
            button("Gallery", true) { gallery() })) { if (!kiosk) finish() }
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

        val live = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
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
        var nextShot: () -> Unit = {}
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
                        .withEndAction { thumb.alpha = 1f; root.removeView(shot); busy = false; if (burst > 0 && --burst > 0) nextShot() }
                }
        }
        fun snap() {
            capture.takePicture(worker, object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(p: ImageProxy) {
                    val raw = p.toBitmap()
                    val z = minOf(1f, 1600f / maxOf(raw.width, raw.height))
                    val m = Matrix().apply { postRotate(p.imageInfo.rotationDegrees.toFloat()); postScale(-z, z) } // mirror
                    val plain = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
                    val b = if (fx.active) fx.apply(plain) else plain
                    p.close()
                    ui.post {
                        if (!onCamera) return@post
                        val index = if (retake in shots.indices) retake.also { shots[it] = b } else shots.size.also { shots.add(b) }
                        retake = -1
                        refresh()
                        sound.play(MediaActionSound.SHUTTER_CLICK)
                        fly(b, index)
                    }
                }
                override fun onError(e: ImageCaptureException) { ui.post { busy = false; burst = 0; toast("Gagal: ${e.message}") } }
            })
        }
        fun countdown(n: Int, then: () -> Unit) {
            if (n == 0) { count.text = ""; then(); return }
            busy = true; count.text = "$n"
            ui.postDelayed({ countdown(n - 1, then) }, 1000)
        }
        fun jeda() = if (timer > 0) timer else 3
        nextShot = { countdown(jeda()) { snap() } }
        fun auto() {
            if (burst > 0) { burst = 0; toast("Otomatis berhenti setelah foto ini") }
            else if (!busy) { retake = -1; burst = target; nextShot() }
        }

        val clip = mutableListOf<Bitmap>() // hanya disentuh di thread worker
        fun boomerang() {
            if (busy) return
            countdown(jeda()) {
                count.text = "●"; busy = true
                worker.execute { clip.clear(); recording = true }
            }
        }
        fun finishClip(frames: List<Bitmap>) {
            count.text = ""; toast("Membuat GIF…")
            val f = File(getExternalFilesDir(null), "booth_${System.currentTimeMillis()}.gif")
            kotlin.concurrent.thread {
                val w = frames[0].width; val h = frames[0].height
                val pixels = frames.map { b -> IntArray(w * h).also { b.getPixels(it, 0, w, 0, 0, w, h) } }
                // maju lalu mundur
                f.outputStream().buffered().use { Gif.write(it, w, h, pixels + pixels.subList(1, pixels.size - 1).reversed(), 10) }
                ui.post { if (onCamera) output(f) { camera() } }
            }
        }

        val bar = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            addView(button("◀", true) { dir = -1; menu() })
            addView(button("⬤") { if (!busy) { if (timer == 0) { busy = true; snap() } else countdown(timer) { snap() } } }.apply {
                textSize = 30f; insetTop = 0; insetBottom = 0; setPadding(0, 0, 0, 0); cornerRadius = dp(40)
                layoutParams = LinearLayout.LayoutParams(dp(80), dp(80)).apply { marginStart = dp(24); marginEnd = dp(24) }
            })
            addView(button("Next ▶") { if (shots.isEmpty()) toast("Ambil foto dulu") else sizes() })
        }
        root.addView(preview)
        root.addView(live)
        root.addView(stack, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END))
        root.addView(count, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        fun chips(names: List<String>, selected: Int, pick: (Int) -> Unit) = HorizontalScrollView(this).apply {
            val row = LinearLayout(context)
            fun mark(n: Int) = (0 until row.childCount).forEach { row.getChildAt(it).alpha = if (it == n) 1f else .5f }
            names.forEachIndexed { i, t ->
                row.addView(button(t) { pick(i); mark(i) }.apply { textSize = 13f; minHeight = dp(40) },
                    LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) })
            }
            mark(selected); addView(row)
        }
        val backgrounds = BACKGROUNDS + files("bg").indices.map { "Custom ${it + 1}" }
        if (fx.bg >= backgrounds.size) fx.bg = 0
        val timers = listOf(0, 3, 5, 10)
        val counts = listOf(3, 4, 6)
        val fxMenu = column(chips(EFFECTS, fx.effect) { fx.effect = it }, chips(FACES, fx.face) { fx.face = it },
            chips(backgrounds, fx.bg) { fx.bg = it },
            chips(listOf("Tanpa timer", "3 dtk", "5 dtk", "10 dtk"), timers.indexOf(timer)) { timer = timers[it] },
            chips(counts.map { "Otomatis $it foto" }, counts.indexOf(target)) { target = counts[it] })
            .apply { setPadding(0, 0, 0, dp(8)); visibility = View.GONE }
        bar.setPadding(0, 0, 0, 0)
        val tools = LinearLayout(this).apply {
            fun add(t: String, f: () -> Unit) = addView(button(t, true, f).apply { textSize = 13f }, LinearLayout.LayoutParams(0, -2, 1f))
            add("✨ Efek") { fxMenu.visibility = if (fxMenu.visibility == View.GONE) View.VISIBLE else View.GONE }
            add("⚡ Otomatis") { auto() }
            add("🎞 GIF") { boomerang() }
        }
        val content = column(fxMenu, tools, bar).apply { setPadding(dp(12), dp(8), dp(12), dp(12)) }
        val panel = card(content, 0xE6F5FCFF.toInt())
        root.addView(panel, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { setMargins(dp(16), 0, dp(16), dp(24)) })
        show(root) { menu() }
        onCamera = true
        toastAnchor = panel
        refresh()
        toast("Tekan ⬤ atau tunjukkan telapak tangan ✋")

        var last = 0L
        var palm = 0
        var drawn = 0L
        var grabbed = 0L
        val analysis = ImageAnalysis.Builder().setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888).build()
        analysis.setAnalyzer(worker) { p ->
            val now = SystemClock.uptimeMillis()
            val gesture = now - last > 300 && !busy
            val draw = fx.active && now - drawn >= 66 // maks. 15 fps
            val grab = recording && now - grabbed >= 100
            if (gesture || draw || grab) {
                val raw = p.toBitmap()
                val z = minOf(1f, 480f / maxOf(raw.width, raw.height))
                val m = Matrix().apply { postRotate(p.imageInfo.rotationDegrees.toFloat()); postScale(z, z) }
                val b = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
                if (draw || grab) {
                    val mirror = Matrix().apply { postScale(-1f, 1f) }
                    val mirrored = Bitmap.createBitmap(b, 0, 0, b.width, b.height, mirror, true)
                    val shown = if (fx.active) fx.apply(mirrored, now) else mirrored
                    if (draw) {
                        drawn = now
                        ui.post { if (onCamera) live.setImageBitmap(if (fx.active) shown else null) }
                    }
                    if (grab) {
                        grabbed = now
                        clip.add(shown)
                        if (clip.size == 12) {
                            recording = false
                            val frames = clip.toList(); clip.clear()
                            ui.post { if (onCamera) finishClip(frames) }
                        }
                    }
                }
                if (!fx.active) ui.post { live.setImageDrawable(null) }
                if (gesture) {
                    last = now
                    val found = recognizer.recognizeForVideo(BitmapImageBuilder(b).build(), now)
                        .gestures().any { it.firstOrNull()?.categoryName() == "Open_Palm" }
                    palm = if (found) palm + 1 else 0
                    if (palm >= 2) { palm = 0; ui.post { if (onCamera && !busy) countdown(jeda()) { snap() } } }
                }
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
        val cols = List(2) { column().apply { setPadding(dp(5), 0, dp(5), 0) } }
        val heights = FloatArray(2)
        fun add(img: Bitmap, name: String, load: () -> Frame) {
            val c = card(column(ImageView(this).apply { adjustViewBounds = true; setImageBitmap(img) }, label(name, 13f))
                .apply { setPadding(dp(14), dp(14), dp(14), dp(8)) })
            c.setOnClickListener {
                val f = load()
                frame = f; slots = arrayOfNulls(f.holes.size); stickers.clear(); editor(false)
            }
            val n = if (heights[0] <= heights[1]) 0 else 1
            heights[n] += img.height.toFloat() / img.width + .4f
            cols[n].addView(spaced(c))
        }
        SIZES.forEach { s -> add(standardFrame(s, 30f, caption(), today()), "${s.name} cm, ${s.count} foto") { size = s; standardFrame(s, 118f, caption(), today()).let { Frame(it, findHoles(it)) } } }
        files("frames").forEach { f ->
            val small = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = 4 }) ?: return@forEach
            add(small, "Bingkai custom") {
                val img = BitmapFactory.decodeFile(f.path)
                val shape = BitmapFactory.decodeFile(File(folder("shapes"), f.name).path)
                Frame(img, if (shape != null) lassoHoles(img, shape) else findHoles(img))
            }
        }
        val grid = LinearLayout(this).apply { cols.forEach { addView(it, LinearLayout.LayoutParams(0, -2, 1f)) } }
        show(page(title("Pilih bingkai"), fill(ScrollView(this).apply { addView(grid) }),
            nav({ camera() })) ) { camera() }
    }

    private fun editor(deco: Boolean) {
        val booth = BoothView(this, frame!!, slots, stickers, deco)
        val tray = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val accs = if (deco) files("acc") else emptyList()
        val items: List<Pair<Any, File?>> = if (!deco) shots.map { it to null }
            else listOf("🎀", "👑", "❤️", "⭐", "🕶️", "🌸", "🦋", "🎉", "🐱", "✨").map { emojiBitmap(it) to null } +
                accs.mapNotNull { f -> BitmapFactory.decodeFile(f.path)?.let { it to f } }
        for ((item, file) in items) {
            val bmp = item as Bitmap
            tray.addView(ImageView(this).apply {
                setImageBitmap(bmp); setPadding(6, 6, 6, 6)
                layoutParams = LinearLayout.LayoutParams(dp(if (deco) 56 else 72), dp(if (deco) 56 else 92))
                setOnClickListener { if (deco) booth.addSticker(bmp) else booth.addPhoto(bmp) }
                setOnLongClickListener {
                    if (file != null) confirmDelete(file) { editor(true) }
                    else startDragAndDrop(null, View.DragShadowBuilder(this), bmp, 0)
                    true
                }
            })
        }
        if (deco) tray.addView(button("+ Sendiri", true) { pickFrame = false; picker.launch("image/*") })
        val holder = FrameLayout(this).apply {
            setPadding(0, dp(4), 0, dp(16)); addView(booth, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        }
        val prev = { if (deco) editor(false) else sizes() }
        show(page(title(if (deco) "Hias fotomu" else "Susun fotomu"),
            label(if (deco) "Ketuk aksesoris: geser, ✕ hapus, ↻ putar, ⤡ ubah ukuran." else "Ketuk foto untuk pasang. Geser, cubit zoom, tahan untuk hapus.", 13f),
            fill(holder), spaced(card(HorizontalScrollView(this).apply { setPadding(dp(8), dp(8), dp(8), dp(8)); addView(tray) })),
            nav(prev, "Next ▶") {
                if (deco) finishPhoto(booth.export())
                else if (slots.any { it == null }) toast("Isi semua lubang dulu") else editor(true)
            })) { prev() }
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
        val gif = f.extension == "gif"
        val image = ImageView(this).apply { setImageBitmap(b) }
        if (gif && Build.VERSION.SDK_INT >= 28) ImageDecoder.decodeDrawable(ImageDecoder.createSource(f)).let {
            image.setImageDrawable(it); (it as? android.graphics.drawable.Animatable)?.start()
        }
        show(column(fill(image),
            button("Print (WiFi / USB)") {
                PrintHelper(this).apply { scaleMode = PrintHelper.SCALE_MODE_FIT }.printBitmap(f.name, b)
            },
            button("Save As (termasuk flashdisk USB)", true) { (if (gif) saveGif else saveAs).launch(f.name) },
            button("Share", true) {
                val uri = FileProvider.getUriForFile(this, "id.photobooth.files", f)
                startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(if (gif) "image/gif" else "image/jpeg")
                    .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Bagikan"))
            },
            nav(onBack, "Menu utama") { menu() }).also { if (gif) it.getChildAt(1).visibility = View.GONE }) { onBack() }
    }
}
