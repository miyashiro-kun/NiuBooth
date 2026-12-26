package id.photobooth

import android.content.Context
import android.graphics.*
import android.graphics.Matrix
import android.opengl.*
import java.nio.*
import kotlin.math.*

val MODEL_NAMES = listOf("Anjing 3D", "Kacamata 3D", "Helm 3D", "Harimau 3D")

private class Part(val mesh: String, val tex: String? = null, val alphaTex: String? = null,
                   val color: FloatArray = floatArrayOf(1f, 1f, 1f, 1f), val gloss: Float = .1f, val eyes: Boolean = false)

private val MODELS = listOf(
    listOf(Part("dog_ears", "dog_ears.jpg", "dog_ears_a.jpg"), Part("dog_nose", "dog_nose.jpg", gloss = .35f)),
    listOf(Part("frames", color = floatArrayOf(.08f, .06f, .05f, 1f), gloss = .6f), Part("lenses", color = floatArrayOf(.1f, .14f, .18f, .5f), gloss = .9f)),
    listOf(Part("helmet", "helmet.jpg", gloss = .5f), Part("visor", color = floatArrayOf(.6f, .75f, .85f, .25f), gloss = 1f)),
    listOf(Part("tiger", "tiger.png", eyes = true))
)

private const val VS = """attribute vec3 p; attribute vec3 n; attribute vec2 t;
uniform mat3 R; uniform vec3 E; uniform float s; uniform vec2 size;
varying vec3 vn; varying vec2 vt; varying vec3 m;
void main(){ vec3 q = E + s * (R * p); vn = R * n; vt = t; m = p;
gl_Position = vec4(q.x / size.x * 2.0 - 1.0, -q.y / size.y * 2.0 - 1.0, -(q.z - E.z) / (s * 1000.0), 1.0); }"""

private const val FS = """precision mediump float;
uniform sampler2D tx; uniform sampler2D ax; uniform vec4 col; uniform float gloss; uniform float light; uniform float eyes;
varying vec3 vn; varying vec2 vt; varying vec3 m;
void main(){ vec3 n = normalize(vn); if (n.z < 0.0) n = -n;
vec3 l = normalize(vec3(-0.35, 0.55, 0.75));
vec4 c = texture2D(tx, vt) * col;
float a = c.a * texture2D(ax, vt).r;
if (eyes > 0.5) a *= smoothstep(14.0, 30.0, min(length((m.xy - vec2(50.0, 0.0)) * vec2(0.7, 1.0)), length((m.xy + vec2(50.0, 0.0)) * vec2(0.7, 1.0))));
vec3 rgb = c.rgb * (0.45 + 0.65 * max(dot(n, l), 0.0)) + gloss * pow(max(dot(n, normalize(l + vec3(0.0, 0.0, 1.0))), 0.0), 40.0);
gl_FragColor = vec4(min(rgb * light, 1.0) * a, a); }"""

/** Perender OpenGL offscreen; hasilnya ditempel di atas foto. Kepala tak terlihat ikut menutupi bagian belakang model. */
class Model3D(private val context: Context) {
    private val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
    private var surface: EGLSurface = EGL14.EGL_NO_SURFACE
    private lateinit var egl: EGLContext
    private lateinit var config: EGLConfig
    private var program = 0
    private var w = 0
    private var h = 0
    private val meshes = HashMap<String, FloatBuffer>()
    private val textures = HashMap<String, Int>()

    private fun floats(a: FloatArray) = ByteBuffer.allocateDirect(a.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(a); position(0) }

    private val head by lazy {
        val v = ArrayList<Float>()
        fun add(i: Int, j: Int) {
            val a = PI * i / 16 - PI / 2; val b = 2 * PI * j / 24
            v.add((74 * cos(a) * sin(b)).toFloat()); v.add((-20 + 120 * sin(a)).toFloat()); v.add((-75 + 85 * cos(a) * cos(b)).toFloat())
            repeat(5) { v.add(0f) }
        }
        for (i in 0 until 16) for (j in 0 until 24) { add(i, j); add(i + 1, j); add(i, j + 1); add(i + 1, j); add(i + 1, j + 1); add(i, j + 1) }
        floats(v.toFloatArray())
    }

    private fun mesh(name: String) = meshes.getOrPut(name) {
        val bytes = context.assets.open("3d/$name.bin").use { it.readBytes() }
        val f = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        floats(FloatArray(f.remaining()).also { f.get(it) })
    }

    private fun texture(name: String?) = textures.getOrPut(name ?: "") {
        val b = if (name == null) Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        else context.assets.open("3d/$name").use { BitmapFactory.decodeStream(it) }
        val id = IntArray(1); GLES20.glGenTextures(1, id, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id[0])
        // UV three.js: v=0 di bawah
        val flipped = Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postScale(1f, -1f) }, false)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, flipped, 0)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        id[0]
    }

    private fun prepare(width: Int, height: Int) {
        if (program == 0) {
            EGL14.eglInitialize(display, IntArray(2), 0, IntArray(2), 1)
            val configs = arrayOfNulls<EGLConfig>(1)
            EGL14.eglChooseConfig(display, intArrayOf(EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_DEPTH_SIZE, 16, EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT, EGL14.EGL_NONE), 0, configs, 0, 1, IntArray(1), 0)
            config = configs[0]!!
            egl = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        }
        if (width != w || height != h) {
            if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface)
            surface = EGL14.eglCreatePbufferSurface(display, config, intArrayOf(EGL14.EGL_WIDTH, width, EGL14.EGL_HEIGHT, height, EGL14.EGL_NONE), 0)
            w = width; h = height
        }
        EGL14.eglMakeCurrent(display, surface, surface, egl)
        if (program == 0) {
            program = GLES20.glCreateProgram()
            for ((type, code) in listOf(GLES20.GL_VERTEX_SHADER to VS, GLES20.GL_FRAGMENT_SHADER to FS)) {
                val s = GLES20.glCreateShader(type); GLES20.glShaderSource(s, code); GLES20.glCompileShader(s); GLES20.glAttachShader(program, s)
            }
            GLES20.glLinkProgram(program)
        }
    }

    private fun loc(n: String) = GLES20.glGetUniformLocation(program, n)

    private fun draw(data: FloatBuffer) {
        for ((name, size, offset) in listOf(Triple("p", 3, 0), Triple("n", 3, 3), Triple("t", 2, 6))) {
            val a = GLES20.glGetAttribLocation(program, name)
            if (a < 0) continue
            data.position(offset); GLES20.glEnableVertexAttribArray(a)
            GLES20.glVertexAttribPointer(a, size, GLES20.GL_FLOAT, false, 32, data)
        }
        data.position(0)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, data.capacity() / 8)
    }

    /** r = matriks rotasi kolom (kanan, atas, depan); e = tengah mata (y ke atas); s = piksel per satuan */
    fun render(model: Int, width: Int, height: Int, r: FloatArray, e: FloatArray, s: Float, light: Float): Bitmap {
        prepare(width, height)
        GLES20.glViewport(0, 0, width, height)
        GLES20.glClearColor(0f, 0f, 0f, 0f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        GLES20.glUseProgram(program)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glUniformMatrix3fv(loc("R"), 1, false, r, 0)
        GLES20.glUniform3fv(loc("E"), 1, e, 0)
        GLES20.glUniform1f(loc("s"), s); GLES20.glUniform2f(loc("size"), width.toFloat(), height.toFloat())
        GLES20.glUniform1f(loc("light"), light); GLES20.glUniform1i(loc("tx"), 0); GLES20.glUniform1i(loc("ax"), 1)
        if (model != 3) { GLES20.glColorMask(false, false, false, false); draw(head); GLES20.glColorMask(true, true, true, true) }
        for (part in MODELS[model]) {
            GLES20.glActiveTexture(GLES20.GL_TEXTURE1); val a = texture(part.alphaTex)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0); val t = texture(part.tex)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE1); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, a)
            GLES20.glUniform4fv(loc("col"), 1, part.color, 0); GLES20.glUniform1f(loc("gloss"), part.gloss)
            GLES20.glUniform1f(loc("eyes"), if (part.eyes) 1f else 0f)
            GLES20.glDepthMask(part.color[3] == 1f)
            draw(mesh(part.mesh))
            GLES20.glDepthMask(true)
        }
        val pixels = ByteBuffer.allocateDirect(width * height * 4)
        GLES20.glReadPixels(0, 0, width, height, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixels)
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { copyPixelsFromBuffer(pixels) }
    }
}
