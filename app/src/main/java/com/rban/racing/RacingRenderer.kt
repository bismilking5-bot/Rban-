
package com.rban.racing

import android.content.Context
import android.graphics.*
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.opengl.Matrix
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.*
import kotlin.random.Random

class RacingRenderer(
    private val context: Context,
    private val hud: (Float, Float, Boolean) -> Unit
) : GLSurfaceView.Renderer {

    @Volatile var steer = 0f
    @Volatile var nitro = false
    @Volatile var paused = false

    // 0 = Easy, 1 = Medium, 2 = Hard
    @Volatile private var difficultyLevel = 1

    private var program = 0

    private val projection = FloatArray(16)
    private val view = FloatArray(16)
    private val model = FloatArray(16)
    private val vp = FloatArray(16)
    private val mvp = FloatArray(16)

    private val identity = FloatArray(16).also {
        Matrix.setIdentityM(it, 0)
    }

    private var lastTime = 0L
    private var running = false
    private var crashed = false

    private var speed = 0f
    private var score = 0f
    private var playerX = 0f
    private var roadOffset = 0f
    private var spawnTimer = 0f
    private var clock = 10f
    private var fuel = 1f

    private val traffic = mutableListOf<TrafficCar>()
    private val cars = mutableListOf<List<Geometry>>()
    private val trees = mutableListOf<Tree>()

    private lateinit var road: Geometry
    private lateinit var ground: Geometry
    private lateinit var lane: Geometry
    private lateinit var sun: Geometry
    private lateinit var moon: Geometry
    private lateinit var star: Geometry
    private lateinit var drop: Geometry
    private lateinit var barBack: Geometry
    private lateinit var barFill: Geometry

    private val stars = List(70) {
        Random.nextFloat() * 200f - 100f to
            Random.nextFloat() * 45f + 12f
    }

    private val rain = List(160) {
        Triple(
            Random.nextFloat() * 30f - 15f,
            Random.nextFloat() * 12f,
            Random.nextFloat() * 35f - 28f
        )
    }

    data class TrafficCar(
        var x: Float,
        var z: Float,
        val parts: List<Geometry>
    )

    data class Tree(
        val x: Float,
        val z: Float,
        val size: Float,
        val geo: Geometry
    )

    private fun upload(bmp: Bitmap): Int {
        val id = IntArray(1)

        GLES20.glGenTextures(1, id, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id[0])

        GLUtils.texImage2D(
            GLES20.GL_TEXTURE_2D,
            0,
            bmp,
            0
        )

        bmp.recycle()

        GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D)

        GLES20.glTexParameteri(
            GLES20.GL_TEXTURE_2D,
            GLES20.GL_TEXTURE_MIN_FILTER,
            GLES20.GL_LINEAR_MIPMAP_LINEAR
        )

        GLES20.glTexParameteri(
            GLES20.GL_TEXTURE_2D,
            GLES20.GL_TEXTURE_WRAP_S,
            GLES20.GL_MIRRORED_REPEAT
        )

        GLES20.glTexParameteri(
            GLES20.GL_TEXTURE_2D,
            GLES20.GL_TEXTURE_WRAP_T,
            GLES20.GL_MIRRORED_REPEAT
        )

        return id[0]
    }

    private fun load(name: String): Int =
        upload(
            context.assets.open("textures/$name.png").use {
                BitmapFactory.decodeStream(it)
                    ?: error("Cannot decode texture: $name")
            }
        )

    private fun paintTexture(
        draw: (Canvas, Paint) -> Unit
    ): Int {
        val bmp = Bitmap.createBitmap(
            256,
            256,
            Bitmap.Config.ARGB_8888
        )

        draw(Canvas(bmp), Paint())
        return upload(bmp)
    }

    private fun solid(color: Long) =
        paintTexture { c, _ ->
            c.drawColor(color.toInt())
        }

    private fun treeTexture(pine: Boolean) =
        paintTexture { c, p ->

            val r = Random(if (pine) 7 else 21)

            p.color = 0xFF4E3524.toInt()

            c.drawRect(
                116f, 130f,
                140f, 256f,
                p
            )

            repeat(1400) {

                val y = r.nextFloat() * 190f + 12f

                val half =
                    if (pine) {
                        (y - 5f) * .46f *
                            (.65f + (y % 48f) / 110f)
                    } else {
                        sqrt(
                            max(
                                0f,
                                1f - ((y - 105f) / 98f).pow(2)
                            )
                        ) * 108f
                    }

                val x =
                    128f + (r.nextFloat() * 2f - 1f) * half

                val g =
                    60 + r.nextInt(60) +
                        ((200f - y) * .35f).toInt()

                p.color = Color.rgb(g / 4, g, g / 5)

                c.drawOval(
                    x - 7f, y - 4f,
                    x + 7f, y + 4f,
                    p
                )
            }
        }

    private fun panel(
        w: Float,
        y0: Float,
        h: Float,
        tex: Int,
        cross: Boolean = false
    ): Geometry {

        val a = w / 2

        val v = mutableListOf(
            -a, y0, 0f,
            a, y0, 0f,
            a, y0 + h, 0f,

            -a, y0, 0f,
            a, y0 + h, 0f,
            -a, y0 + h, 0f
        )

        val uv = mutableListOf(
            0f, 1f,
            1f, 1f,
            1f, 0f,

            0f, 1f,
            1f, 0f,
            0f, 0f
        )

        if (cross) {
            v.addAll(
                listOf(
                    0f, y0, -a,
                    0f, y0, a,
                    0f, y0 + h, a,

                    0f, y0, -a,
                    0f, y0 + h, a,
                    0f, y0 + h, -a
                )
            )

            uv.addAll(uv.toList())
        }

        val n = if (cross) 2 else 1

        return Geometry(
            v.toFloatArray(),
            uv.toFloatArray(),
            IntArray(n) { tex },
            FloatArray(n) { 1f }
        )
    }

    override fun onSurfaceCreated(
        gl: GL10?,
        config: EGLConfig?
    ) {

        GLES20.glEnable(GLES20.GL_DEPTH_TEST)

        program = createProgram(
            """
            attribute vec4 aPosition;
            attribute vec2 aUv;
            uniform mat4 uMVP;
            uniform mat4 uVP;
            uniform float uScroll;
            uniform float uCurve;
            uniform float uHill;
            varying vec2 vUv;
            varying float vD;

            void main() {
                vec4 w = uMVP * aPosition;
                float d = max(0.0, -w.z);
                w.x += uCurve * d * d;
                w.y += uHill * d * d;
                vD = d;
                vUv = aUv + vec2(0.0, uScroll);
                gl_Position = uVP * w;
            }
            """.trimIndent(),

            """
            precision mediump float;
            uniform sampler2D uTex;
            uniform float uShade;
            uniform float uFog;
            uniform vec3 uLight;
            uniform vec3 uSky;
            varying vec2 vUv;
            varying float vD;

            void main() {
                vec4 c = texture2D(uTex, vUv);
                if(c.a < 0.5) discard;

                float f = clamp((vD - 30.0) / 60.0, 0.0, 1.0) * uFog;

                gl_FragColor = vec4(
                    mix(c.rgb * uShade * uLight, uSky, f),
                    1.0
                );
            }
            """.trimIndent()
        )

        GLES20.glUseProgram(program)

        road = Geometry.quad(
            -5f, 0f, 0f,
            5f, -5f,
            load("road"), 2f, 1f
        )

        ground = Geometry.quad(
            -90f, -.12f, 0f,
            90f, -5f,
            load("grass"), 36f, 1f
        )

        lane = Geometry.quad(
            -.06f, .02f, 0f,
            .06f, -2.4f,
            solid(0xFFE6E6DB), 1f, 1f
        )

        sun = panel(
            16f, -8f, 16f,
            paintTexture { c, p ->
                p.color = 0xFFFFD84A.toInt()
                c.drawCircle(128f, 128f, 124f, p)
            }
        )

        moon = panel(
            12f, -6f, 12f,
            paintTexture { c, p ->
                p.color = 0xFFE8EEFF.toInt()
                c.drawCircle(128f, 128f, 124f, p)

                p.xfermode = PorterDuffXfermode(
                    PorterDuff.Mode.CLEAR
                )

                c.drawCircle(175f, 100f, 105f, p)
            }
        )

        star = panel(
            .5f, 0f, .5f,
            solid(0xFFFFFFFF)
        )

        drop = panel(
            .025f, 0f, .7f,
            solid(0xFFB8CCE8)
        )

        barBack = Geometry.quad(
            0f, 0f, 0f,
            1f, 1f,
            solid(0xFF182538), 1f, 1f
        )

        barFill = Geometry.quad(
            0f, 0f, 0f,
            1f, 1f,
            solid(0xFF21D4FF), 1f, 1f
        )

        val glass = load("glass")
        val wheel = load("wheel")

        val wheels = listOf(-.88f, .88f).flatMap { z ->
            listOf(-.74f, .74f).map { x ->
                Geometry.box(
                    x, .35f, z,
                    .22f, .55f, .55f,
                    IntArray(6) { wheel },
                    floatArrayOf(
                        .15f, .15f,
                        1f, 1f,
                        .15f, .15f
                    )
                )
            }
        }

        cars.clear()

        for ((c, paint) in listOf(
            "red" to 0xFFD90A1E,
            "blue" to 0xFF0A55E0,
            "yellow" to 0xFFF2B200
        )) {

            val rear = load("${c}_rear")
            val front = load("${c}_front")
            val side = load("${c}_side")

            val top = paintTexture { cv, p ->
                cv.drawColor(paint.toInt())

                p.color = 0xFFF0F0F0.toInt()
                cv.drawRect(80f, 0f, 112f, 256f, p)
                cv.drawRect(144f, 0f, 176f, 256f, p)
            }

            cars.add(
                listOf(
                    Geometry.box(
                        0f, .62f, 0f,
                        1.55f, .55f, 2.8f,
                        intArrayOf(
                            rear, front,
                            side, side,
                            top, top
                        ),
                        tx = .92f,
                        tz = .96f
                    ),

                    Geometry.box(
                        0f, 1.12f, .15f,
                        1.35f, .45f, 1.6f,
                        intArrayOf(
                            glass, glass,
                            glass, glass,
                            top, top
                        ),
                        tx = .8f,
                        tz = .55f
                    )
                ) + wheels
            )
        }

        val shapes = listOf(true, false).map {
            panel(
                3.6f, 0f, 5f,
                treeTexture(it), true
            )
        }

        val r = Random(5)

        trees.clear()

        for (i in 0 until 36) {
            for (side in listOf(-1f, 1f)) {
                for (col in 0 until 3) {
                    trees.add(
                        Tree(
                            side * (
                                6.8f + col * 3.6f +
                                    r.nextFloat() * 1.5f
                            ),
                            i * 3f + r.nextFloat() * 2f,
                            .8f + r.nextFloat() * .6f +
                                col * .15f,
                            shapes[r.nextInt(2)]
                        )
                    )
                }
            }
        }

        traffic.clear()
    }

    override fun onSurfaceChanged(
        gl: GL10?,
        w: Int,
        h: Int
    ) {

        GLES20.glViewport(0, 0, max(1, w), max(1, h))

        Matrix.perspectiveM(
            projection,
            0,
            62f,
            max(1, w).toFloat() / max(1, h),
            .1f,
            200f
        )
    }

    private fun uniform(name: String) =
        GLES20.glGetUniformLocation(program, name)

    private fun set(name: String, v: Float) =
        GLES20.glUniform1f(uniform(name), v)

    private fun mix(a: Float, b: Float, t: Float) =
        a + (b - a) * t

    private fun draw(
        geo: Geometry,
        x: Float,
        y: Float,
        z: Float,
        sx: Float = 1f,
        sy: Float = 1f
    ) {

        Matrix.setIdentityM(model, 0)
        Matrix.translateM(model, 0, x, y, z)
        Matrix.scaleM(model, 0, sx, sy, sx)

        Matrix.multiplyMM(
            mvp, 0,
            model, 0,
            identity, 0
        )

        GLES20.glUniformMatrix4fv(
            uniform("uMVP"),
            1, false, mvp, 0
        )

        geo.draw(program, identity, 0f)
    }

    override fun onDrawFrame(gl: GL10?) {

        val now = System.nanoTime()

        val dt =
            if (lastTime == 0L) {
                .016f
            } else {
                ((now - lastTime) / 1e9f).coerceIn(0f, .05f)
            }

        lastTime = now

        if (!paused) {
            clock += dt
        }

        if (running && !crashed && !paused) {
            update(dt)
        }

        val angle =
            (clock % 90f) / 90f * 2f * PI.toFloat()

        val day =
            (sin(angle) * 2f + .5f).coerceIn(0f, 1f)

        val dusk =
            (1f - abs(sin(angle)) * 3f).coerceIn(0f, 1f)

        val raining = clock % 60f > 35f
        val dim = if (raining) .65f else 1f

        val sky = floatArrayOf(
            mix(mix(.02f, .42f, day), .85f, dusk * .7f) * dim,
            mix(mix(.03f, .64f, day), .45f, dusk * .7f) * dim,
            mix(mix(.10f, .85f, day), .30f, dusk * .7f) * dim
        )

        GLES20.glClearColor(
            sky[0], sky[1], sky[2], 1f
        )

        GLES20.glClear(
            GLES20.GL_COLOR_BUFFER_BIT or
                GLES20.GL_DEPTH_BUFFER_BIT
        )

        Matrix.setLookAtM(
            view, 0,
            playerX * .18f, 5.1f, 9.5f,
            playerX * .10f, .5f, -13f,
            0f, 1f, 0f
        )

        Matrix.multiplyMM(
            vp, 0,
            projection, 0,
            view, 0
        )

        GLES20.glUniformMatrix4fv(
            uniform("uVP"),
            1, false, vp, 0
        )

        GLES20.glUniform3fv(
            uniform("uSky"),
            1, sky, 0
        )

        GLES20.glDisable(GLES20.GL_DEPTH_TEST)

        set("uCurve", 0f)
        set("uHill", 0f)
        set("uFog", 0f)

        GLES20.glUniform3f(
            uniform("uLight"),
            1f, 1f, 1f
        )

        if (day < .35f && !raining) {
            stars.forEach {
                draw(it.let { _ -> star }, it.first, it.second, -150f)
            }
        }

        if (!raining) {
            draw(sun, -cos(angle) * 65f, sin(angle) * 45f, -150f)
            draw(moon, cos(angle) * 65f, -sin(angle) * 45f, -150f)
        }

        GLES20.glEnable(GLES20.GL_DEPTH_TEST)

        set("uCurve", sin(roadOffset * .007f) * .0032f)
        set("uHill", sin(roadOffset * .012f) * .0016f)
        set("uFog", 1f)

        val light = (.3f + .7f * day) * dim

        GLES20.glUniform3f(
            uniform("uLight"),
            light,
            light,
            light + (1f - day) * .12f
        )

        for (i in 0 until 23) {
            val z = -100f + (i * 5f + roadOffset).mod(115f)
            draw(ground, 0f, 0f, z)
            draw(road, 0f, 0f, z)
        }

        for (i in 0 until 18) {
            val z = -95f + (i * 6f + roadOffset).mod(108f)
            draw(lane, -1.1f, 0f, z)
            draw(lane, 1.1f, 0f, z)
        }

        trees.forEach {
            draw(
                it.geo,
                it.x,
                -.1f,
                -95f + (it.z + roadOffset).mod(108f),
                it.size,
                it.size
            )
        }

        traffic.forEach { car ->
            car.parts.forEach {
                draw(it, car.x, 0f, car.z)
            }
        }

        if (cars.isNotEmpty()) {
            cars[0].forEach {
                draw(it, playerX, 0f, 1.4f)
            }
        }

        set("uFog", 0f)
        set("uCurve", 0f)
        set("uHill", 0f)

        if (raining) {
            GLES20.glUniform3f(
                uniform("uLight"),
                .8f, .85f, 1f
            )

            rain.forEach {
                draw(
                    drop,
                    it.first,
                    (it.second - clock * 18f).mod(12f),
                    it.third
                )
            }
        }

        GLES20.glDisable(GLES20.GL_DEPTH_TEST)

        GLES20.glUniformMatrix4fv(
            uniform("uVP"),
            1, false, identity, 0
        )

        GLES20.glUniform3f(
            uniform("uLight"),
            1f, 1f, 1f
        )

        for ((geo, width) in listOf(
            barBack to 1f,
            barFill to fuel
        )) {
            Matrix.setIdentityM(model, 0)

            Matrix.translateM(model, 0, -.2f, .80f, 0f)
            Matrix.scaleM(model, 0, .4f * width, 1f, 1f)
            Matrix.rotateM(model, 0, 90f, 1f, 0f, 0f)
            Matrix.scaleM(model, 0, 1f, 1f, .05f)

            geo.draw(program, model, 0f)
        }

        GLES20.glEnable(GLES20.GL_DEPTH_TEST)

        hud(speed, score, crashed)
    }

    private fun update(dt: Float) {

        val baseSpeed = when (difficultyLevel) {
            0 -> 27f
            2 -> 40f
            else -> 34f
        }

        val boostSpeed = when (difficultyLevel) {
            0 -> 45f
            2 -> 62f
            else -> 55f
        }

        val spawnInterval = when (difficultyLevel) {
            0 -> 2.1f
            2 -> 1.25f
            else -> 1.65f
        }

        val trafficMultiplier = when (difficultyLevel) {
            0 -> .65f
            2 -> .82f
            else -> .72f
        }

        val boost = nitro && fuel > 0f

        fuel = (
            fuel + dt * if (boost) -.25f
            else if (nitro) 0f
            else .07f
        ).coerceIn(0f, 1f)

        speed += (
            (if (boost) boostSpeed else baseSpeed) - speed
        ) * dt * 1.3f

        playerX = (
            playerX + steer * dt * 7f
        ).coerceIn(-3f, 3f)

        roadOffset += speed * dt
        score += speed * dt * .8f
        spawnTimer += dt

        if (spawnTimer > spawnInterval) {
            spawnTimer = 0f

            val x = listOf(-2.2f, 0f, 2.2f).random()

            traffic.add(
                TrafficCar(
                    x,
                    -65f,
                    cars[Random.nextInt(1, 3)]
                )
            )
        }

        val iterator = traffic.iterator()

        while (iterator.hasNext()) {
            val car = iterator.next()

            car.z += speed * dt * trafficMultiplier

            if (
                car.z in -1.3f..4.1f &&
                abs(car.x - playerX) < 1.65f
            ) {
                crashed = true
                running = false
            }

            if (car.z > 7f) {
                iterator.remove()
            }
        }
    }

    fun startRace() {
        running = true
        paused = false
        crashed = false

        speed = 0f
        score = 0f
        playerX = 0f

        spawnTimer = 0f
        fuel = 1f

        traffic.clear()
        lastTime = System.nanoTime()
    }

    fun pauseRace() {
        paused = true
        nitro = false
        steer = 0f
    }

    fun resumeRace() {
        if (running && !crashed) {
            paused = false
            lastTime = System.nanoTime()
        }
    }

    fun setDifficulty(level: Int) {
        difficultyLevel = level.coerceIn(0, 2)
    }

    private fun createProgram(
        vertex: String,
        fragment: String
    ): Int {

        fun shader(type: Int, src: String): Int {
            val s = GLES20.glCreateShader(type)
            GLES20.glShaderSource(s, src)
            GLES20.glCompileShader(s)

            val status = IntArray(1)
            GLES20.glGetShaderiv(
                s,
                GLES20.GL_COMPILE_STATUS,
                status,
                0
            )

            if (status[0] == 0) {
                val error = GLES20.glGetShaderInfoLog(s)
                GLES20.glDeleteShader(s)
                error("Shader compile failed: $error")
            }

            return s
        }

        val p = GLES20.glCreateProgram()

        GLES20.glAttachShader(
            p,
            shader(GLES20.GL_VERTEX_SHADER, vertex)
        )

        GLES20.glAttachShader(
            p,
            shader(GLES20.GL_FRAGMENT_SHADER, fragment)
        )

        GLES20.glLinkProgram(p)

        val status = IntArray(1)

        GLES20.glGetProgramiv(
            p,
            GLES20.GL_LINK_STATUS,
            status,
            0
        )

        if (status[0] == 0) {
            val error = GLES20.glGetProgramInfoLog(p)
            GLES20.glDeleteProgram(p)
            error("Program link failed: $error")
        }

        return p
    }
}
