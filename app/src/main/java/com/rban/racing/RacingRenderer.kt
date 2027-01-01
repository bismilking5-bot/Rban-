package com.rban.racing

import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.abs
import kotlin.math.max
import kotlin.random.Random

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
    private val traffic = mutableListOf<TrafficCar>()
    private val scenery = mutableListOf<Geometry>()
    private val laneMarks = mutableListOf<Geometry>()
    private lateinit var road: Geometry
    private lateinit var ground: Geometry
    private lateinit var playerBody: Geometry
    private lateinit var playerCabin: Geometry
    private lateinit var playerGlass: Geometry
    private lateinit var wheels: List<Geometry>

    data class TrafficCar(var x: Float, var z: Float, val body: Geometry)

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0.35f, 0.55f, 0.70f, 1f)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        program = createProgram(
            "attribute vec4 aPosition; uniform mat4 uMVP; void main(){ gl_Position=uMVP*aPosition; }",
            "precision mediump float; uniform vec4 uColor; void main(){ gl_FragColor=uColor; }"
        )
        GLES20.glUseProgram(program)

        road = Geometry.quad(-5f,0f,18f, 5f,0f,-90f, floatArrayOf(.12f,.14f,.17f,1f))
        ground = Geometry.quad(-80f,-.12f,20f, 80f,-.12f,-100f, floatArrayOf(.12f,.28f,.18f,1f))
        playerBody = carBody(floatArrayOf(.9f,.035f,.12f,1f))
        playerCabin = Geometry.box(0f,1.08f,-.12f,1.12f,.55f,1.45f, floatArrayOf(.68f,.03f,.09f,1f))
        playerGlass = Geometry.box(0f,1.12f,-.14f,1.14f,.34f,1.30f, floatArrayOf(.10f,.30f,.42f,1f))
        val black = floatArrayOf(.025f,.03f,.04f,1f)
        wheels = listOf(
            Geometry.box(-.82f,.35f,.88f,.22f,.55f,.55f,black),
            Geometry.box(.82f,.35f,.88f,.22f,.55f,.55f,black),
            Geometry.box(-.82f,.35f,-.88f,.22f,.55f,.55f,black),
            Geometry.box(.82f,.35f,-.88f,.22f,.55f,.55f,black)
        )
        laneMarks.clear()
        val white = floatArrayOf(.9f,.9f,.86f,1f)
        for (i in 0 until 18) {
            val z = 12f - i * 5.5f
            laneMarks.add(Geometry.box(-1.1f,.015f,z,.10f,.03f,2.4f,white))
            laneMarks.add(Geometry.box(1.1f,.015f,z,.10f,.03f,2.4f,white))
        }
        scenery.clear()
        for (i in 0 until 22) {
            val z = 12f - i * 5f
            for (side in listOf(-1f,1f)) {
                val x = side * (7f + (i % 3) * 1.5f)
                scenery.add(Geometry.box(x,.65f,z,.45f,1.3f,.45f, floatArrayOf(.28f,.16f,.08f,1f)))
                scenery.add(Geometry.box(x,1.8f,z,2.3f,2.5f,2.3f, floatArrayOf(.08f,.32f,.16f,1f)))
            }
        }
    }

    override fun onSurfaceChanged(gl: GL10?, w: Int, h: Int) {
        val width = max(1,w)
        val height = max(1,h)
        GLES20.glViewport(0,0,width,height)
        Matrix.perspectiveM(projection,0,62f,width.toFloat()/height.toFloat(),.1f,180f)
    }

    override fun onDrawFrame(gl: GL10?) {
        val now = System.nanoTime()
        val dt = if (lastTime == 0L) 0.016f
            else ((now-lastTime)/1_000_000_000f).coerceIn(0f,.05f)
        lastTime = now
        if (running && !crashed) update(dt)

        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        Matrix.setLookAtM(view,0, playerX*.18f,5.1f,9.5f, playerX*.10f,.5f,-13f, 0f,1f,0f)
        Matrix.multiplyMM(vp,0,projection,0,view,0)
        draw(ground,0f,0f,0f)
        draw(road,0f,0f,0f)
        scenery.forEachIndexed { index, geo ->
            val zBase = 12f-(index/4)*5f
            val z = (zBase+90f+roadOffset).mod(110f)-90f
            draw(geo,0f,0f,z-zBase)
        }
        laneMarks.forEachIndexed { i, geo ->
            val base = 12f-(i/2)*5.5f
            val z = (base+87f+roadOffset).mod(99f)-87f
            draw(geo,0f,0f,z-base)
        }
        traffic.forEach { drawCar(it.x,0f,it.z,it.body) }
        drawCar(playerX,0f,1.4f,playerBody)
        hud(speed,score,crashed)
    }

    private fun update(dt: Float) {
        val targetSpeed = if (nitro) 48f else 34f
        speed += (targetSpeed-speed)*dt*1.3f
        playerX = (playerX+steer*dt*7f).coerceIn(-3f,3f)
        roadOffset += speed*dt
        score += speed*dt*.8f
        spawnTimer += dt
        if (spawnTimer > 1.65f) {
            spawnTimer = 0f
            val lane = listOf(-2.2f,0f,2.2f).random()
            val color = floatArrayOf(
                Random.nextFloat()*.6f+.2f,
                Random.nextFloat()*.5f+.15f,
                Random.nextFloat()*.5f+.25f,
                1f
            )
            traffic.add(TrafficCar(lane,-65f,carBody(color)))
        }
        val iterator = traffic.iterator()
        while (iterator.hasNext()) {
            val car = iterator.next()
            car.z += speed*dt*.72f
            if (car.z in -1.3f..4.1f && abs(car.x-playerX) < 1.75f) {
                crashed = true
                running = false
            }
            if (car.z > 7f) iterator.remove()
        }
    }

    private fun carBody(color: FloatArray) =
        Geometry.box(0f,.62f,0f,1.55f,.55f,2.8f,color)

    private fun drawCar(x: Float, y: Float, z: Float, body: Geometry) {
        draw(body,x,y,z)
        draw(playerCabin,x,y,z)
        draw(playerGlass,x,y,z)
        wheels.forEach { draw(it,x,y,z) }
    }

    private fun draw(geo: Geometry, x: Float, y: Float, z: Float) {
        Matrix.setIdentityM(model,0)
        Matrix.translateM(model,0,x,y,z)
        Matrix.multiplyMM(mvp,0,vp,0,model,0)
        geo.draw(program,mvp)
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

    private fun createProgram(vertex: String, fragment: String): Int {
        fun shader(type: Int, src: String): Int {
            val s = GLES20.glCreateShader(type)
            GLES20.glShaderSource(s,src)
            GLES20.glCompileShader(s)
            return s
        }
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p,shader(GLES20.GL_VERTEX_SHADER,vertex))
        GLES20.glAttachShader(p,shader(GLES20.GL_FRAGMENT_SHADER,fragment))
        GLES20.glLinkProgram(p)
        return p
    }
}
