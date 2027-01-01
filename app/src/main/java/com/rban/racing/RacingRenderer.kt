package com.rban.racing

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.opengl.Matrix
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.abs
import kotlin.math.max
import kotlin.random.Random

class RacingRenderer(
    private val context: Context,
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
    private val cars = mutableListOf<List<Geometry>>()
    private lateinit var road: Geometry
    private lateinit var ground: Geometry

    data class TrafficCar(var x: Float, var z: Float, val parts: List<Geometry>)

    private fun upload(bmp: Bitmap): Int {
        val id = IntArray(1)
        GLES20.glGenTextures(1, id, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id[0])
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
        bmp.recycle()
        GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR_MIPMAP_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_MIRRORED_REPEAT)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_MIRRORED_REPEAT)
        return id[0]
    }

    private fun load(name: String): Int =
        upload(context.assets.open("textures/$name.png").use { BitmapFactory.decodeStream(it) })

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0.35f, 0.55f, 0.70f, 1f)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        program = createProgram(
            "attribute vec4 aPosition; attribute vec2 aUv; uniform mat4 uMVP; uniform float uScroll; varying vec2 vUv; void main(){ vUv=aUv+vec2(0.0,uScroll); gl_Position=uMVP*aPosition; }",
            "precision mediump float; uniform sampler2D uTex; uniform float uShade; varying vec2 vUv; void main(){ vec4 c=texture2D(uTex,vUv); if(c.a<0.5) discard; gl_FragColor=vec4(c.rgb*uShade,1.0); }"
        )
        GLES20.glUseProgram(program)

        road = Geometry.quad(-5f,0f,18f, 5f,-90f, load("road"), 2f, 21.6f)
        ground = Geometry.quad(-80f,-.12f,20f, 80f,-100f, load("grass"), 32f, 24f)
        val glass = load("glass")
        val wheel = load("wheel")
        val white = upload(Bitmap.createBitmap(
            intArrayOf(0xFFE6E6DB.toInt()), 1, 1, Bitmap.Config.ARGB_8888))
        val wheels = listOf(-.88f, .88f).flatMap { z ->
            listOf(-.74f, .74f).map { x ->
                Geometry.box(x,.35f,z,.22f,.55f,.55f, IntArray(6){wheel},
                    floatArrayOf(.15f,.15f,1f,1f,.15f,.15f))
            }
        }
        cars.clear()
        for ((c, paint) in listOf("red" to 0xFFD90A1E, "blue" to 0xFF0A55E0, "yellow" to 0xFFF2B200)) {
            val rear = load("${c}_rear")
            val front = load("${c}_front")
            val side = load("${c}_side")
            val px = IntArray(16) { if (it in 5..6 || it in 9..10) 0xFFF0F0F0.toInt() else paint.toInt() }
            val top = upload(Bitmap.createBitmap(px, 16, 1, Bitmap.Config.ARGB_8888))
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST)
            cars.add(listOf(
                Geometry.box(0f,.62f,0f,1.55f,.55f,2.8f, intArrayOf(rear,front,side,side,top,top), tx=.92f, tz=.96f),
                Geometry.box(0f,1.12f,.15f,1.35f,.45f,1.6f, intArrayOf(glass,glass,glass,glass,top,top), tx=.8f, tz=.55f)
            ) + wheels)
        }
        traffic.clear()
        laneMarks.clear()
        for (i in 0 until 18) {
            val z = 12f - i * 5.5f
            for (x in listOf(-1.1f,1.1f)) {
                laneMarks.add(Geometry.quad(x-.05f,.02f,z+1.2f, x+.05f,z-1.2f, white, 1f, 1f))
            }
        }
        scenery.clear()
        val bark = load("bark")
        val leaves = load("leaves")
        for (i in 0 until 22) {
            val z = 12f - i * 5f
            for (side in listOf(-1f,1f)) {
                val x = side * (7f + (i % 3) * 1.5f)
                scenery.add(Geometry.box(x,1f,z,.4f,2f,.4f, IntArray(6){bark}))
                scenery.add(Geometry.box(x,2.5f,z,2.4f,1.4f,2.4f, IntArray(6){leaves}, tx=.7f, tz=.7f))
                scenery.add(Geometry.box(x,3.8f,z,1.6f,1.4f,1.6f, IntArray(6){leaves}, tx=.2f, tz=.2f))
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
        val scroll = (roadOffset/5f) % 2f
        draw(ground,0f,0f,0f,scroll)
        draw(road,0f,0f,0f,scroll)
        scenery.forEachIndexed { index, geo ->
            val zBase = 12f-(index/6)*5f
            val z = (zBase+90f+roadOffset).mod(110f)-90f
            draw(geo,0f,0f,z-zBase)
        }
        laneMarks.forEachIndexed { i, geo ->
            val base = 12f-(i/2)*5.5f
            val z = (base+87f+roadOffset).mod(99f)-87f
            draw(geo,0f,0f,z-base)
        }
        traffic.forEach { drawCar(it.x,0f,it.z,it.parts) }
        drawCar(playerX,0f,1.4f,cars[0])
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
            traffic.add(TrafficCar(lane,-65f,cars[Random.nextInt(1,3)]))
        }
        val iterator = traffic.iterator()
        while (iterator.hasNext()) {
            val car = iterator.next()
            car.z += speed*dt*.72f
            if (car.z in -1.3f..4.1f && abs(car.x-playerX) < 1.65f) {
                crashed = true
                running = false
            }
            if (car.z > 7f) iterator.remove()
        }
    }

    private fun drawCar(x: Float, y: Float, z: Float, parts: List<Geometry>) =
        parts.forEach { draw(it,x,y,z) }

    private fun draw(geo: Geometry, x: Float, y: Float, z: Float, scroll: Float = 0f) {
        Matrix.setIdentityM(model,0)
        Matrix.translateM(model,0,x,y,z)
        Matrix.multiplyMM(mvp,0,vp,0,model,0)
        geo.draw(program,mvp,scroll)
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
