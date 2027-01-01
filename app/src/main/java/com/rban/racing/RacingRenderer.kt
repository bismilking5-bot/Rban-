
package com.rban.racing

import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import java.util.Random
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.abs
import kotlin.math.max

class RacingRenderer(
    private val hud: (Float, Float, Boolean) -> Unit
) : GLSurfaceView.Renderer {

    @Volatile var steer = 0f
    @Volatile var nitro = false

    private var program = 0
    private val projection = FloatArray(16)
    private val view = FloatArray(16)
    private val model = FloatArray(16)
    private val vp = FloatArray(16)
    private val mvp = FloatArray(16)

    private var lastTime = 0L
    private var running = false
    private var crashed = false
    private var speed = 0f
    private var score = 0f
    private var playerX = 0f
    private var roadOffset = 0f
    private var spawnTimer = 0f

    private val random = Random()
    private val traffic = mutableListOf<TrafficCar>()
    private val scenery = mutableListOf<Geometry>()
    private val sceneryPositions = mutableListOf<Float>()

    private lateinit var road: Geometry
    private lateinit var ground: Geometry
    private lateinit var playerCabin: Geometry
    private lateinit var playerGlass: Geometry
    private lateinit var wheels: List<Geometry>
    private lateinit var trafficCabin: Geometry
    private lateinit var trafficGlass: Geometry

    data class TrafficCar(
        var x: Float,
        var z: Float,
        val color: FloatArray
    )

    override fun onSurfaceCreated(
        gl: GL10?,
        config: EGLConfig?
    ) {
        GLES20.glClearColor(0.35f, 0.55f, 0.70f, 1f)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)

        program = createProgram(
            """
            attribute vec4 aPosition;
            uniform mat4 uMVP;
            void main() {
                gl_Position = uMVP * aPosition;
            }
            """,
            """
            precision mediump float;
            uniform vec4 uColor;
            void main() {
                gl_FragColor = uColor;
            }
            """
        )

        road = Geometry.quad(
            -5f, 0f, 18f,
            5f, -90f,
            floatArrayOf(.12f, .14f, .17f, 1f)
        )

        ground = Geometry.quad(
            -80f, -.12f, 20f,
            80f, -100f,
            floatArrayOf(.12f, .28f, .18f, 1f)
        )

        playerCabin = Geometry.box(
            0f, 1.08f, -.12f,
            1.12f, .55f, 1.45f,
            floatArrayOf(.68f, .03f, .09f, 1f)
        )

        playerGlass = Geometry.box(
            0f, 1.12f, -.14f,
            1.14f, .34f, 1.30f,
            floatArrayOf(.10f, .30f, .42f, 1f)
        )

        wheels = listOf(
            Geometry.box(-.82f, .35f, .88f, .22f, .55f, .55f,
                floatArrayOf(.025f, .03f, .04f, 1f)),
            Geometry.box(.82f, .35f, .88f, .22f, .55f, .55f,
                floatArrayOf(.025f, .03f, .04f, 1f)),
            Geometry.box(-.82f, .35f, -.88f, .22f, .55f, .55f,
                floatArrayOf(.025f, .03f, .04f, 1f)),
            Geometry.box(.82f, .35f, -.88f, .22f, .55f, .55f,
                floatArrayOf(.025f, .03f, .04f, 1f))
        )

        trafficCabin = Geometry.box(
            0f, 1.08f, -.12f,
            1.12f, .55f, 1.45f,
            floatArrayOf(.2f, .2f, .2f, 1f)
        )

        trafficGlass = Geometry.box(
            0f, 1.12f, -.14f,
            1.14f, .34f, 1.30f,
            floatArrayOf(.12f, .24f, .32f, 1f)
        )

        scenery.clear()
        sceneryPositions.clear()

        for (i in 0 until 22) {
            val z = 12f - i * 5f

            for (side in listOf(-1f, 1f)) {
                val x = side * (7f + (i % 3) * 1.5f)

                scenery.add(
                    Geometry.box(
                        x, .65f, z,
                        .45f, 1.3f, .45f,
                        floatArrayOf(.28f, .16f, .08f, 1f)
                    )
                )
                sceneryPositions.add(z)

                scenery.add(
                    Geometry.box(
                        x, 1.8f, z,
                        2.3f, 2.5f, 2.3f,
                        floatArrayOf(.08f, .32f, .16f, 1f)
                    )
                )
                sceneryPositions.add(z)
            }
        }
    }

    override fun onSurfaceChanged(
        gl: GL10?,
        w: Int,
        h: Int
    ) {
        GLES20.glViewport(0, 0, max(1, w), max(1, h))

        Matrix.perspectiveM(
            projection, 0, 62f,
            max(1, w).toFloat() / max(1, h).toFloat(),
            .1f, 180f
        )
    }

    override fun onDrawFrame(gl: GL10?) {
        val now = System.nanoTime()

        val dt = if (lastTime == 0L) {
            .016f
        } else {
            ((now - lastTime) / 1_000_000_000f)
                .coerceIn(0f, .05f)
        }

        lastTime = now

        if (running && !crashed) {
            update(dt)
        }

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

        Matrix.multiplyMM(vp, 0, projection, 0, view, 0)

        draw(ground, 0f, 0f, 0f)
        draw(road, 0f, 0f, 0f)

        scenery.forEachIndexed { index, geo ->
            val base = sceneryPositions[index]
            val z = ((base - roadOffset % 110f + 110f) % 110f) - 90f
            draw(geo, 0f, 0f, z - base)
        }

        traffic.forEach { car ->
            drawCar(car.x, car.z, car.color, false)
        }

        drawCar(
            playerX,
            1.4f,
            floatArrayOf(.9f, .035f, .12f, 1f),
            true
        )

        hud(speed, score, crashed)
    }

    private fun update(dt: Float) {
        val targetSpeed = if (nitro) 48f else 34f

        speed += (targetSpeed - speed) * dt * 1.3f
        playerX = (playerX + steer * dt * 7f)
            .coerceIn(-3f, 3f)

        roadOffset += speed * dt
        score += speed * dt * .8f

        spawnTimer += dt

        if (spawnTimer > 1.65f) {
            spawnTimer = 0f

            val lanes = listOf(-2.2f, 0f, 2.2f)
            val lane = lanes[random.nextInt(lanes.size)]

            traffic.add(
                TrafficCar(
                    lane,
                    -65f,
                    floatArrayOf(
                        random.nextFloat() * .6f + .2f,
                        random.nextFloat() * .5f + .15f,
                        random.nextFloat() * .5f + .25f,
                        1f
                    )
                )
            )
        }

        val iterator = traffic.iterator()

        while (iterator.hasNext()) {
            val car = iterator.next()
            car.z += speed * dt * .72f

            if (car.z > 7f) {
                iterator.remove()
                continue
            }

            if (
                car.z in -1f..3.2f &&
                abs(car.x - playerX) < 1.35f
            ) {
                crashed = true
                running = false
            }
        }
    }

    private fun drawCar(
        x: Float,
        z: Float,
        color: FloatArray,
        isPlayer: Boolean
    ) {
        val body = Geometry.box(
            0f, .62f, 0f,
            1.55f, .55f, 2.8f,
            color
        )

        draw(body, x, 0f, z)

        draw(
            if (isPlayer) playerCabin else trafficCabin,
            x, 0f, z
        )

        draw(
            if (isPlayer) playerGlass else trafficGlass,
            x, 0f, z
        )

        wheels.forEach {
            draw(it, x, 0f, z)
        }
    }

    private fun draw(
        geo: Geometry,
        x: Float,
        y: Float,
        z: Float
    ) {
        Matrix.setIdentityM(model, 0)
        Matrix.translateM(model, 0, x, y, z)

        Matrix.multiplyMM(mvp, 0, vp, 0, model, 0)
        geo.draw(program, mvp)
    }

    fun startRace() {
        running = true
        crashed = false
        speed = 0f
        score = 0f
        playerX = 0f
        roadOffset = 0f
        spawnTimer = 0f
        traffic.clear()
    }

    private fun createProgram(
        vertex: String,
        fragment: String
    ): Int {
        fun shader(type: Int, source: String): Int {
            val s = GLES20.glCreateShader(type)
            GLES20.glShaderSource(s, source)
            GLES20.glCompileShader(s)
            return s
        }

        val vs = shader(GLES20.GL_VERTEX_SHADER, vertex)
        val fs = shader(GLES20.GL_FRAGMENT_SHADER, fragment)

        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, vs)
        GLES20.glAttachShader(p, fs)
        GLES20.glLinkProgram(p)

        return p
    }
}
