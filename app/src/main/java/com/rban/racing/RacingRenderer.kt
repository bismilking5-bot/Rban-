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
    // GUI hooks (defaults = original gameplay)
    @Volatile var paused = false
    @Volatile var spawnInterval = 1.65f
    val nitroFuel get() = fuel
    private var program = 0
    private val projection = FloatArray(16)
    private val view = FloatArray(16)
    private val model = FloatArray(16)
    private val vp = FloatArray(16)
    private val identity = FloatArray(16).also { Matrix.setIdentityM(it,0) }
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
    private val stars = List(70) { Random.nextFloat()*200f-100f to Random.nextFloat()*45f+12f }
    private val rain = List(160) { Triple(Random.nextFloat()*30f-15f, Random.nextFloat()*12f, Random.nextFloat()*35f-28f) }

    // zones: 0 = jungle, 1 = pul, 2 = buildings (har 30 second mein badalte hain)
    private val zones = mutableListOf(-1e9f to 0)
    private var zoneTimer = 0f
    private val buildings = mutableListOf<Tree>()
    private lateinit var water: Geometry
    private lateinit var street: Geometry
    private lateinit var rail: Geometry
    private lateinit var post: Geometry
    private lateinit var pillar: Geometry
    private lateinit var beam: Geometry
    private lateinit var deck: Geometry

    // z par rakhi cheez kis zone mein hai
    private fun zoneAt(z: Float): Int {
        val d = roadOffset + 1.4f - z
        return zones.last { it.first <= d }.second
    }

    data class TrafficCar(var x: Float, var z: Float, val parts: List<Geometry>,
                          val extraZ: Float = 0f, val extraX: Float = 0f)
    class Coin(var x: Float, var z: Float)
    // 0 shield, 1 magnet, 3 barricade
    class Item(val kind: Int, val x: Float, var z: Float)
    private val items = mutableListOf<Item>()
    private var powerTimer = 0f
    private var hazardTimer = 0f
    private var powerCount = 0
    @Volatile var shield = false
        private set
    @Volatile var magnet = 0f
        private set
    @Volatile var playerCar = 0
    // upgrade levels 0..5 (0 = original)
    @Volatile var engine = 0
    @Volatile var nitroLevel = 0
    @Volatile var handling = 0
    // real controls (1f / false = normal)
    @Volatile var gearFactor = 1f
    // ULTRA graphics: realistic biomes
    @Volatile var detail = 2   // 0 low, 1 medium, 2 high, 3 ultra, 4 pbr
    private val low get() = detail == 0
    private val realistic get() = detail >= 3

    // PBR: photo wali sadak, imaratein, ped aur aasman
    private class Pbr(val road: Geometry, val water: Geometry, val peak: Geometry,
                      val blocks: List<Geometry>, val plants: Map<Int, Geometry>, val skies: List<Geometry>)
    private var pbr: Pbr? = null
    private var storm3d: List<Geometry>? = null

    // assets/storm.bin: har vertex ke x,y,z,u,v (float)
    private fun loadStorm(): List<Geometry> {
        val bytes = context.assets.open("storm.bin").use { it.readBytes() }
        val data = java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        val count = data.limit()/5
        val v = FloatArray(count*3); val uv = FloatArray(count*2)
        for (i in 0 until count) {
            for (k in 0..2) v[i*3+k] = data.get(i*5+k)
            for (k in 0..1) uv[i*2+k] = data.get(i*5+3+k)
        }
        return listOf(Geometry(v, uv, intArrayOf(load("storm_paint")), floatArrayOf(1f), count))
    }

    private fun photoTex(name: String, w: Int, h: Int, fromTop: Float = 0f): Int {
        val src = context.assets.open("textures/$name.png").use { BitmapFactory.decodeStream(it) }
        val top = (src.height*fromTop).toInt()
        val cut = Bitmap.createBitmap(src, 0, top, src.width, src.height-top)
        return upload(Bitmap.createScaledBitmap(cut, w, h, true))
    }

    // ubad-khabad asli pahad (dabba/pyramid nahi)
    private fun mountain(tex: Int): Geometry {
        val rings = 7; val sides = 16
        val rnd = Random(12)
        val points = Array(rings+1) { k -> Array(sides) { i ->
            val t = k/rings.toFloat()
            val angle = i*6.2832f/sides
            val radius = if (k == rings) 0f else .5f*(1f-t)*(.75f+rnd.nextFloat()*.5f)
            val height = if (k == 0) 0f else t*(.8f+rnd.nextFloat()*.3f)
            floatArrayOf(cos(angle)*radius, height, sin(angle)*radius)
        } }
        val top = floatArrayOf(0f,1f,0f)
        val v = mutableListOf<Float>(); val uv = mutableListOf<Float>(); val shade = mutableListOf<Float>()
        for (k in 0 until rings) for (i in 0 until sides) {
            val a = points[k][i]; val b = points[k][(i+1) % sides]
            val c = if (k == rings-1) top else points[k+1][(i+1) % sides]
            val d = if (k == rings-1) top else points[k+1][i]
            for (q in listOf(a,b,c,a,c,d)) q.forEach { v.add(it) }
            val u0 = i*3f/sides; val u1 = (i+1)*3f/sides
            val v0 = k*2f/rings; val v1 = (k+1)*2f/rings
            uv.addAll(listOf(u0,v0, u1,v0, u1,v1, u0,v0, u1,v1, u0,v1))
            shade.add(.75f + .3f*cos(i*6.2832f/sides - 2.2f) + rnd.nextFloat()*.12f)
        }
        return Geometry(v.toFloatArray(), uv.toFloatArray(), IntArray(shade.size){tex}, shade.toFloatArray())
    }

    private fun loadPbr(): Pbr {
        fun tex(name: String) = photoTex(name, 512, 512)
        val roof = solid(0xFF2B2C31)
        val rock = tex("real_rock")
        return Pbr(
            Geometry.quad(-5f,0f,0f, 5f,-5f, tex("real_road"), 2f, 1f),
            Geometry.quad(-90f,-1.6f,0f, 90f,-5f, tex("real_water"), 18f, 1f),
            mountain(rock),
            listOf("facade_glass","facade_brick","facade_concrete").map {
                val f = tex(it)
                Geometry.box(0f,.5f,0f,4f,1f,4f, intArrayOf(f,f,f,f,roof,roof))
            },
            mapOf(0 to panel(4.2f,0f,5f,tex("tree"),true), 3 to panel(2.6f,0f,3.6f,tex("cactus"),true),
                4 to panel(3.6f,0f,5f,tex("pine_snow"),true)),
            listOf("sky_day","sky_evening","sky_night").map {
                panel(430f,-8f,80f, photoTex(it, 1024, 256, .55f))
            })
    }
    // LOW: bina photo ke seedhe 3D shapes
    private val lowCars = mutableListOf<List<Geometry>>()
    private val lowBlocks = mutableListOf<Geometry>()
    private val lowGround = mutableListOf<Geometry>()
    private lateinit var lowTree: List<Geometry>
    private lateinit var lowRoad: Geometry
    private lateinit var lowLane: Geometry
    private lateinit var lowCoin: Geometry
    private lateinit var peak: Geometry
    private lateinit var puddle: Geometry
    private val realGround = mutableMapOf<Int, Geometry>()
    private val props = mutableMapOf<Int, List<Geometry>>()
    private lateinit var lamp: Geometry
    private lateinit var lampArm: Geometry
    private val tint = floatArrayOf(.5f,.7f,.9f)
    @Volatile var braking = false
    private var aspect = 1.8f
    private var lean = 0f   // body roll
    private var dive = 0f   // brake par aage dabna
    private lateinit var tyreMark: Geometry
    // effects: chingari, dhuan, speed lines
    private class Spark(var x: Float, var y: Float, var z: Float, val vx: Float, var vy: Float,
                        val vz: Float, var life: Float, val size: Float, val kind: Int)
    private val sparks = mutableListOf<Spark>()
    private val glows = mutableListOf<Geometry>()
    private lateinit var smoke: Geometry
    private lateinit var streak: Geometry
    private lateinit var neon: Geometry
    private lateinit var shadow: Geometry
    private lateinit var hills: Geometry
    private lateinit var haze: Geometry
    private lateinit var shieldGeo: Geometry
    private lateinit var magnetGeo: Geometry
    private lateinit var barrier: Geometry
    private lateinit var leg: Geometry
    private lateinit var sand: Geometry
    private lateinit var snow: Geometry
    private lateinit var cactus: Geometry
    private lateinit var snowPine: Geometry
    private val coinList = mutableListOf<Coin>()
    private var coinTimer = 0f
    private lateinit var coinGeo: Geometry
    @Volatile var coins = 0
        private set
    @Volatile var distance = 0f
        private set
    data class Tree(val x: Float, val z: Float, val size: Float, val geo: Geometry)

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

    private fun paintTexture(draw: (Canvas, Paint) -> Unit): Int {
        val bmp = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        draw(Canvas(bmp), Paint())
        return upload(bmp)
    }

    private fun solid(color: Long) = paintTexture { c, _ -> c.drawColor(color.toInt()) }

    // asli jaisa ped: tana aur hazaron patte
    private fun treeTexture(pine: Boolean) = paintTexture { c, p ->
        val r = Random(if (pine) 7 else 21)
        p.color = 0xFF4E3524.toInt()
        c.drawRect(116f, 130f, 140f, 256f, p)
        repeat(1400) {
            val y = r.nextFloat()*190f + 12f
            val half = if (pine) (y-5f)*.46f*(.65f+(y%48f)/110f)
                else sqrt(max(0f, 1f-((y-105f)/98f).pow(2)))*108f
            val x = 128f + (r.nextFloat()*2f-1f)*half
            val g = 60 + r.nextInt(60) + ((200f-y)*.35f).toInt()
            p.color = Color.rgb(g/4, g, g/5)
            c.drawOval(x-7f, y-4f, x+7f, y+4f, p)
        }
    }

    // khadi deewar jaisa panel (ped, sooraj, tare, baarish)
    private fun panel(w: Float, y0: Float, h: Float, tex: Int, cross: Boolean = false): Geometry {
        val a = w/2
        val v = mutableListOf(-a,y0,0f, a,y0,0f, a,y0+h,0f, -a,y0,0f, a,y0+h,0f, -a,y0+h,0f)
        val uv = mutableListOf(0f,1f, 1f,1f, 1f,0f, 0f,1f, 1f,0f, 0f,0f)
        if (cross) {
            v.addAll(listOf(0f,y0,-a, 0f,y0,a, 0f,y0+h,a, 0f,y0,-a, 0f,y0+h,a, 0f,y0+h,-a))
            uv.addAll(uv.toList())
        }
        val n = if (cross) 2 else 1
        return Geometry(v.toFloatArray(), uv.toFloatArray(), IntArray(n){tex}, FloatArray(n){1f})
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        pbr = null
        storm3d = null
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        program = createProgram(
            "attribute vec4 aPosition; attribute vec2 aUv; uniform mat4 uMVP; uniform mat4 uVP; uniform float uScroll; uniform float uCurve; uniform float uHill; varying vec2 vUv; varying float vD; varying vec2 vP; void main(){ vec4 w=uMVP*aPosition; vP=w.xz; float d=max(0.0,-w.z); w.x+=uCurve*d*d; w.y+=uHill*d*d; vD=d; vUv=aUv+vec2(0.0,uScroll); gl_Position=uVP*w; }",
            "precision mediump float; uniform sampler2D uTex; uniform float uShade; uniform float uFog; uniform vec3 uLight; uniform vec3 uSky; uniform float uBeam; uniform float uCar; uniform float uCut; uniform float uAlpha; uniform float uGloss; uniform float uUltra; varying vec2 vUv; varying float vD; varying vec2 vP; void main(){ vec4 c=texture2D(uTex,vUv,uUltra*clamp((vD-28.0)/18.0,0.0,2.5)); if(c.a<uCut) discard; float f=clamp((vD-30.0)/60.0,0.0,1.0)*uFog; float a=-vP.y; float b=step(0.0,a)*clamp(1.0-a/24.0,0.0,1.0)*clamp(1.5-1.5*abs(vP.x-uCar)/(1.0+a*0.12),0.0,1.0)*uBeam; gl_FragColor=vec4(mix(c.rgb*uShade*uLight,uSky,f)+(c.rgb+0.15)*vec3(1.0,0.95,0.7)*b,c.a); gl_FragColor.rgb=mix(vec3(dot(gl_FragColor.rgb,vec3(0.3,0.59,0.11))),gl_FragColor.rgb,1.35)*1.04; vec3 o=gl_FragColor.rgb; o+=uGloss*0.3*pow(max(0.0,1.0-abs(fract(vUv.y*1.3+vUv.x*0.4)-0.5)*4.0),3.0); o=mix(o,uSky*1.25+0.08,uGloss*0.4*(1.0-smoothstep(0.05,0.65,vUv.y))); if(uUltra>0.5){ o=mix(o,(o*(2.51*o+0.03))/(o*(2.43*o+0.59)+0.14),0.6); o*=mix(vec3(0.9,0.97,1.12),vec3(1.1,1.0,0.9),smoothstep(0.2,0.8,dot(o,vec3(0.3,0.59,0.11)))); } gl_FragColor=vec4(o,gl_FragColor.a*uAlpha); }"
        )
        GLES20.glUseProgram(program)

        road = Geometry.quad(-5f,0f,0f, 5f,-5f, load("road"), 2f, 1f)
        ground = Geometry.quad(-90f,-.12f,0f, 90f,-5f, load("grass"), 36f, 1f)
        lane = Geometry.quad(-.06f,.02f,0f, .06f,-2.4f, solid(0xFFE6E6DB), 1f, 1f)
        sun = panel(16f,-8f,16f, paintTexture { c,p -> p.color=0xFFFFD84A.toInt(); c.drawCircle(128f,128f,124f,p) })
        moon = panel(12f,-6f,12f, paintTexture { c,p ->
            p.color=0xFFE8EEFF.toInt(); c.drawCircle(128f,128f,124f,p)
            p.xfermode=PorterDuffXfermode(PorterDuff.Mode.CLEAR); c.drawCircle(175f,100f,105f,p)
        })
        star = panel(.5f,0f,.5f, solid(0xFFFFFFFF))
        drop = panel(.025f,0f,.7f, solid(0xFFB8CCE8))

        water = Geometry.quad(-90f,-1.6f,0f, 90f,-5f, paintTexture { c,p ->
            c.drawColor(0xFF12618F.toInt()); p.color = 0xFF3C93BE.toInt()
            val w = Random(9)
            repeat(90) {
                val x = w.nextFloat()*230f; val y = w.nextFloat()*250f
                c.drawRect(x, y, x+26f, y+4f, p)
            }
        }, 18f, 1f)
        street = Geometry.quad(-90f,-.12f,0f, 90f,-5f, solid(0xFF55565C), 1f, 1f)
        fun block(x: Float, y: Float, z: Float, t: Int) = Geometry.box(0f,0f,0f,x,y,z, IntArray(6){t})
        val steel = solid(0xFFB9BEC6)
        val red = solid(0xFFC4161C)
        rail = block(.18f,.18f,5f, steel)
        post = block(.2f,1f,.2f, steel)
        pillar = block(.6f,8f,.6f, red)
        beam = block(11.6f,.6f,.5f, red)
        deck = block(.6f,1.4f,5f, solid(0xFF6B6E75))

        val roof = solid(0xFF26272C)
        val blocks = listOf(0xFF6D7A8C, 0xFF9A6650, 0xFF3F4A66).map { wall ->
            val face = paintTexture { c,p ->
                c.drawColor(wall.toInt())
                val w = Random(wall.toInt())
                for (row in 0 until 9) for (col in 0 until 5) {
                    p.color = if (w.nextInt(3) == 0) 0xFFFFE08A.toInt() else 0xFF1C2A3A.toInt()
                    c.drawRect(col*50f+14f, row*28f+8f, col*50f+42f, row*28f+26f, p)
                }
            }
            Geometry.box(0f,.5f,0f,4f,1f,4f, intArrayOf(face,face,face,face,roof,roof))
        }
        val b = Random(11)
        buildings.clear()
        for (i in 0 until 18) for (side in listOf(-1f,1f)) for (col in 0 until 2) {
            buildings.add(Tree(side*(9f + col*6.5f + b.nextFloat()), i*6f + col*3f,
                4f + b.nextFloat()*6f + col*3f, blocks[b.nextInt(3)]))
        }

        val glass = load("glass")
        val wheel = load("wheel")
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
            val top = paintTexture { cv,p ->
                cv.drawColor(paint.toInt()); p.color=0xFFF0F0F0.toInt()
                cv.drawRect(80f,0f,112f,256f,p); cv.drawRect(144f,0f,176f,256f,p)
            }
            cars.add(listOf(
                Geometry.box(0f,.62f,0f,1.55f,.55f,2.8f, intArrayOf(rear,front,side,side,top,top), tx=.92f, tz=.96f),
                Geometry.box(0f,1.12f,.15f,1.35f,.45f,1.6f, intArrayOf(glass,glass,glass,glass,top,top), tx=.8f, tz=.55f)
            ) + wheels)
        }

        // bus, truck, police (cars index 3, 4, 5)
        val dark = solid(0xFF151518)
        fun vehicle(name: String, w: Float, h: Float, len: Float, rearZ: Float, frontZ: Float,
                    wheelSize: Float, tx: Float = 1f, tz: Float = 1f): List<Geometry> {
            val side = load("${name}_side")
            val top = load("${name}_top")
            val body = Geometry.box(0f, .3f+h/2, 0f, w, h, len,
                intArrayOf(load("${name}_rear"), load("${name}_front"), side, side, top, dark), tx=tx, tz=tz)
            return listOf(body) + listOf(frontZ, rearZ).flatMap { z ->
                listOf(-w/2+.08f, w/2-.08f).map { x ->
                    Geometry.box(x, wheelSize/2+.07f, z, .24f, wheelSize, wheelSize, IntArray(6){wheel},
                        floatArrayOf(.15f,.15f,1f,1f,.15f,.15f))
                }
            }
        }
        cars.add(vehicle("bus", 1.9f, 2f, 4.6f, 1.01f, -1.38f, .7f))
        cars.add(vehicle("truck", 1.9f, 2.2f, 4.6f, 1.15f, -1.6f, .7f))
        fun part(name: String, u0: Float, v0: Float, u1: Float, v1: Float, bg: Long = 0xFF111114): Int {
            val src = context.assets.open("textures/$name.png").use { BitmapFactory.decodeStream(it) }
            val out = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
            val from = Rect((u0*src.width).toInt(), (v0*src.height).toInt(), (u1*src.width).toInt(), (v1*src.height).toInt())
            Canvas(out).apply {
                drawColor(bg.toInt())
                drawBitmap(src, from, Rect(0,0,256,256), Paint(Paint.FILTER_BITMAP_FLAG))
            }
            src.recycle()
            return upload(out)
        }
        val low = part("police_side", 0f, .42f, 1f, .88f)
        val cab = part("police_side", .22f, .10f, .78f, .42f)
        val roofTop = part("police_top", .18f, .15f, .82f, .82f)
        cars.add(listOf(
            Geometry.box(0f,.62f,0f,1.55f,.55f,2.8f, intArrayOf(
                part("police_rear", .02f,.42f,.98f,.90f), part("police_front", .02f,.42f,.98f,.90f),
                low, low, dark, dark), tx=.92f, tz=.96f),
            Geometry.box(0f,1.12f,.15f,1.35f,.45f,1.6f, intArrayOf(
                part("police_rear", .15f,.08f,.85f,.40f), part("police_front", .15f,.08f,.85f,.40f),
                cab, cab, roofTop, dark), tx=.8f, tz=.55f)
        ) + wheels)

        // Yellow Storm (cars index 6)
        val y = 0xFFC99400
        val sSide = part("storm_side", 0f,.40f,.98f,.80f, y)
        val sCab = part("storm_side", .15f,.08f,.78f,.42f, y)
        cars.add(listOf(
            Geometry.box(0f,.6f,0f,1.6f,.5f,2.9f, intArrayOf(
                part("storm_rear", .06f,.48f,.90f,.94f, y), part("storm_front", .04f,.45f,.96f,.82f, y),
                sSide, sSide, part("storm_top", .15f,.05f,.82f,.40f, y), dark), tx=.92f, tz=.96f),
            Geometry.box(0f,1.06f,.2f,1.4f,.44f,1.7f, intArrayOf(
                part("storm_rear", .14f,.14f,.82f,.48f, y), part("storm_front", .18f,.15f,.82f,.45f, y),
                sCab, sCab, part("storm_top", .18f,.25f,.80f,.80f, y), dark), tx=.78f, tz=.5f)
        ) + wheels)

        // truck: alag cabin + container (cars index 4, pahiye wahi)
        val cabSide = part("truck_side", 0f, .03f, .24f, .96f, 0xFF8E0B05)
        val boxSide = part("truck_side", .26f, .03f, .98f, .68f, 0xFF8E0B05)
        val cabRed = solid(0xFFB8140C)
        val truckWheels = cars[4].drop(1)
        cars[4] = listOf(
            Geometry.box(0f,1.25f,-1.75f,1.75f,1.7f,1.1f, intArrayOf(
                cabRed, load("truck_front"), cabSide, cabSide, cabRed, dark), tx=.94f, tz=.88f),
            Geometry.box(0f,1.7f,.65f,1.9f,1.85f,3.3f, intArrayOf(
                load("truck_rear"), cabRed, boxSide, boxSide, load("truck_top"), dark)),
            Geometry.box(0f,.6f,0f,1.3f,.35f,4.4f, IntArray(6){dark})
        ) + truckWheels

        neon = Geometry.quad(-1.5f,.05f,2.2f, 1.5f,-2.2f, paintTexture { c,p ->
            p.shader = RadialGradient(128f,128f,128f, intArrayOf(-1, 0xFFFF1030.toInt(), 0x00FF1030),
                floatArrayOf(0f,.55f,1f), Shader.TileMode.CLAMP)
            c.drawRect(0f,0f,256f,256f,p)
        }, 1f, 1f)

        // photo texture ho to wahi, warna code wala noise
        val files = context.assets.list("textures")?.toSet() ?: emptySet()
        fun noise(dark: Long, light: Long, ripple: Float = 0f): Bitmap {
            val size = 256
            val out = IntArray(size*size)
            val rnd = Random(21)
            val grids = listOf(8, 32, 128).map { n -> n to FloatArray(n*n) { rnd.nextFloat() } }
            for (y in 0 until size) for (x in 0 until size) {
                var v = 0f
                var amp = .5f
                for ((n, g) in grids) {
                    val fx = x*n/size.toFloat(); val fy = y*n/size.toFloat()
                    val ix = fx.toInt(); val iy = fy.toInt(); val tx = fx-ix; val ty = fy-iy
                    fun at(a: Int, b: Int) = g[(b % n)*n + a % n]
                    val top = at(ix,iy) + (at(ix+1,iy)-at(ix,iy))*tx
                    val bottom = at(ix,iy+1) + (at(ix+1,iy+1)-at(ix,iy+1))*tx
                    v += (top + (bottom-top)*ty)*amp
                    amp *= .6f
                }
                v = ((v-.55f)*1.6f + .5f + ripple*sin(y*.2f + v*9f)).coerceIn(0f,1f)
                fun ch(shift: Int): Int {
                    val a = (dark shr shift and 255).toInt(); val b = (light shr shift and 255).toInt()
                    return a + ((b-a)*v).toInt()
                }
                out[y*size+x] = (255 shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
            }
            return Bitmap.createBitmap(out, size, size, Bitmap.Config.ARGB_8888).copy(Bitmap.Config.ARGB_8888, true)
        }
        fun photo(name: String): Int? = if ("$name.png" !in files) null else {
            val src = context.assets.open("textures/$name.png").use { BitmapFactory.decodeStream(it) }
            upload(Bitmap.createScaledBitmap(src, 512, 512, true))
        }
        fun floor(name: String, dark: Long, light: Long, ripple: Float = 0f) = Geometry.quad(
            -90f,-.12f,0f, 90f,-5f, photo(name) ?: upload(noise(dark, light, ripple)), 22f, 1f)
        realGround[0] = floor("real_grass", 0xFF1E3A12, 0xFF6C8F35)
        realGround[2] = floor("real_pavement", 0xFF35363A, 0xFF77787C)
        realGround[3] = floor("real_sand", 0xFFA87842, 0xFFE8C48A, .16f)
        realGround[4] = floor("real_snow", 0xFFBFCDE2, 0xFFFFFFFF, .06f)

        fun clump(name: String, w: Float, h: Float, color: Long, shade: Long) =
            panel(w, 0f, h, photo(name) ?: paintTexture { c,p ->
                p.isAntiAlias = true
                val r = Random(color.toInt())
                repeat(420) {
                    val a = r.nextFloat()*6.283f; val d = r.nextFloat()
                    p.color = (if (r.nextFloat() < d) shade else color).toInt()
                    c.drawCircle(128f + cos(a)*d*110f, 256f - abs(sin(a))*d*200f - 8f, 5f + r.nextFloat()*11f, p)
                }
            }, true)
        props[0] = listOf(clump("bush", 2f, 1.3f, 0xFF2F5D22, 0xFF6E9A3A), clump("rock", 1.3f, .8f, 0xFF5B5C55, 0xFF8D8D80))
        props[3] = listOf(clump("rock_sand", 2.6f, 1.6f, 0xFF8A5A34, 0xFFC08A55), clump("dry_bush", 1.4f, .9f, 0xFF6E5B2C, 0xFFA8904A))
        props[4] = listOf(clump("rock_snow", 2.4f, 1.5f, 0xFF6E7787, 0xFFF4F8FF), clump("bush_snow", 1.5f, 1f, 0xFF3B5A4C, 0xFFEAF2FF))
        val metal = solid(0xFF4A4D55)
        lamp = Geometry.box(0f,2.2f,0f,.14f,4.4f,.14f, IntArray(6){metal})
        lampArm = Geometry.box(0f,0f,0f,1.1f,.1f,.14f, IntArray(6){metal})

        fun block(x: Float, y: Float, z: Float, w: Float, h: Float, d: Float, t: Int, tx: Float = 1f, tz: Float = 1f) =
            Geometry.box(x,y,z,w,h,d, IntArray(6){t}, tx=tx, tz=tz)
        val black = solid(0xFF18181B)
        val glassy = solid(0xFF27384C)
        lowCars.clear()
        // red, blue, yellow, bus, truck, police, storm
        listOf(0xFFD3121A, 0xFF1256D8, 0xFFF2B200, 0xFF1565C0, 0xFFC4161C, 0xFFE8E8EC, 0xFFFFC400).forEachIndexed { i, colour ->
            val paint = solid(colour)
            val big = i == 3 || i == 4
            val len = if (big) 4.6f else 2.8f
            val wheel4 = listOf(-.75f,.75f).flatMap { x -> listOf(-len*.32f, len*.32f).map { z -> block(x,.35f,z,.3f,.6f,.6f,black) } }
            lowCars.add(wheel4 + if (big) listOf(block(0f,1.4f,0f,1.8f,1.8f,len,paint))
                else listOf(block(0f,.62f,0f,1.55f,.5f,len,paint,.9f,.95f), block(0f,1.1f,.2f,1.3f,.46f,1.4f,glassy,.75f,.55f)))
        }
        val leaf = solid(0xFF2E7D32)
        lowTree = listOf(block(0f,.5f,0f,.4f,1f,.4f,solid(0xFF6D4C2F)), block(0f,2.4f,0f,2.2f,3f,2.2f,leaf,.08f,.08f))
        lowBlocks.clear()
        listOf(0xFF6D7A8C, 0xFF9A6650, 0xFF3F4A66).forEach { lowBlocks.add(block(0f,.5f,0f,4f,1f,4f,solid(it))) }
        lowGround.clear()
        listOf(0xFF3F7A34, 0xFF12618F, 0xFF55565C, 0xFFD9B36C, 0xFFEEF3FA).forEach {
            lowGround.add(Geometry.quad(-90f,-.12f,0f, 90f,-5f, solid(it), 1f, 1f))
        }
        lowRoad = Geometry.quad(-5f,0f,0f, 5f,-5f, solid(0xFF33343A), 1f, 1f)
        lowLane = block(0f,0f,0f,.12f,.04f,2.4f,solid(0xFFF2F2F2))
        lowCoin = block(0f,.5f,0f,.8f,.8f,.15f,solid(0xFFFFD000))
        peak = block(0f,.5f,0f,1f,1f,1f,paintTexture { c,p ->
            c.drawColor(0xFF6D665E.toInt()); p.color = 0xFF443E39.toInt()
            val w = Random(8)
            repeat(260) { c.drawCircle(w.nextFloat()*256f, w.nextFloat()*256f, 3f+w.nextFloat()*10f, p) }
        },.08f,.08f)
        puddle = Geometry.quad(-1.6f,.02f,2.4f, 1.6f,-2.4f, paintTexture { c,p ->
            p.shader = RadialGradient(128f,128f,128f, 0xFF8FB8FF.toInt(), 0x008FB8FF, Shader.TileMode.CLAMP)
            c.drawRect(0f,0f,256f,256f,p)
        }, 1f, 1f)

        tyreMark = Geometry.quad(-.14f,.015f,4f, .14f,-4f, paintTexture { c,p ->
            p.shader = LinearGradient(0f,0f,0f,256f, intArrayOf(0, 0x90000000.toInt(), 0), null, Shader.TileMode.CLAMP)
            c.drawRect(0f,0f,256f,256f,p)
        }, 1f, 1f)

        fun icon(bg: Long, text: String) = panel(1.2f, 0f, 1.2f, paintTexture { c,p ->
            p.isAntiAlias = true
            p.color = -1; c.drawCircle(128f,128f,124f,p)
            p.color = bg.toInt(); c.drawCircle(128f,128f,108f,p)
            p.color = -1; p.textSize = 150f; p.isFakeBoldText = true; p.textAlign = Paint.Align.CENTER
            c.drawText(text, 128f, 180f, p)
        })
        shadow = Geometry.quad(-1.15f,0f,1.9f, 1.15f,-1.9f, paintTexture { c,p ->
            p.shader = RadialGradient(128f,128f,128f, intArrayOf(0xB0000000.toInt(), 0x90000000.toInt(), 0),
                floatArrayOf(0f,.6f,1f), Shader.TileMode.CLAMP)
            c.drawRect(0f,0f,256f,256f,p)
        }, 1f, 1f)
        hills = panel(260f, -4f, 20f, paintTexture { c,p ->
            p.isAntiAlias = true
            val w = Random(4)
            for ((col, base) in listOf(0xFF8795AC to 60f, 0xFF56657A to 130f)) {
                p.color = col.toInt()
                val path = Path().apply { moveTo(0f,256f); lineTo(0f,base+40f) }
                for (i in 1..16) path.lineTo(i*16f, base + w.nextFloat()*70f)
                path.lineTo(256f,256f)
                c.drawPath(path,p)
            }
        })
        haze = panel(400f, -8f, 20f, paintTexture { c,p ->
            p.shader = LinearGradient(0f,0f,0f,256f, 0x00FFFFFF, -1, Shader.TileMode.CLAMP)
            c.drawRect(0f,0f,256f,256f,p)
        })
        fun glow(color: Long) = panel(1f, -.5f, .5f, paintTexture { c,p ->
            p.shader = RadialGradient(128f,128f,128f, intArrayOf(-1, color.toInt(), color.toInt() and 0xFFFFFF),
                floatArrayOf(0f,.35f,1f), Shader.TileMode.CLAMP)
            c.drawRect(0f,0f,256f,256f,p)
        })
        glows.clear()
        // 0 aag, 1 coin, 2 shield, 3 neon laal
        listOf(0xFFFF7A00, 0xFFFFD000, 0xFF19B4FF, 0xFFFF1030).forEach { glows.add(glow(it)) }
        smoke = glow(0xFF77777D)
        streak = Geometry.box(0f,0f,0f,.04f,.04f,3f, IntArray(6){solid(0xFFBFE8FF)})
        shieldGeo = icon(0xFF0A7BE0, "S")
        magnetGeo = icon(0xFFD90A1E, "M")
        val stripes = paintTexture { c,p ->
            c.drawColor(-1); p.color = 0xFFD90A1E.toInt(); p.strokeWidth = 45f
            for (i in -4..8) c.drawLine(i*70f, 0f, i*70f-256f, 256f, p)
        }
        barrier = Geometry.box(0f,.7f,0f,1.7f,.55f,.25f, IntArray(6){stripes})
        leg = Geometry.box(0f,.25f,0f,.18f,.5f,.4f, IntArray(6){dark})
        fun speckle(base: Long, dot: Long) = paintTexture { c,p ->
            c.drawColor(base.toInt()); p.color = dot.toInt()
            val w = Random(3)
            repeat(500) { c.drawCircle(w.nextFloat()*256f, w.nextFloat()*256f, 1f+w.nextFloat()*3f, p) }
        }
        sand = Geometry.quad(-90f,-.12f,0f, 90f,-5f, speckle(0xFFD9B36C, 0xFFB8904E), 24f, 1f)
        snow = Geometry.quad(-90f,-.12f,0f, 90f,-5f, speckle(0xFFEEF3FA, 0xFFC8D6EA), 24f, 1f)
        cactus = panel(1.8f, 0f, 3f, paintTexture { c,p ->
            p.color = 0xFF2E7D32.toInt()
            c.drawRoundRect(104f,10f,152f,256f,24f,24f,p)
            c.drawRoundRect(30f,80f,70f,170f,20f,20f,p); c.drawRect(50f,135f,110f,170f,p)
            c.drawRoundRect(186f,50f,226f,140f,20f,20f,p); c.drawRect(146f,105f,206f,140f,p)
        }, true)
        snowPine = panel(3.6f, 0f, 5f, paintTexture { c,p ->
            p.color = 0xFF4E3524.toInt(); c.drawRect(116f,180f,140f,256f,p)
            for (i in 0 until 4) {
                val y = 10f + i*44f; val half = 45f + i*22f
                for ((col, h) in listOf(0xFF1F4D3A to 80f, 0xFFF4F8FF to 34f)) {
                    p.color = col.toInt()
                    c.drawPath(Path().apply { moveTo(128f,y); lineTo(128f+half*h/80f,y+h); lineTo(128f-half*h/80f,y+h); close() }, p)
                }
            }
        }, true)
        coinGeo = panel(1f, 0f, 1f, load("coin"))

        val shapes = listOf(true,false).map { panel(3.6f, 0f, 5f, treeTexture(it), true) }
        val r = Random(5)
        trees.clear()
        for (i in 0 until 36) for (side in listOf(-1f,1f)) for (col in 0 until 3) {
            trees.add(Tree(
                side*(6.8f + col*3.6f + r.nextFloat()*1.5f),
                i*3f + r.nextFloat()*2f,
                .8f + r.nextFloat()*.6f + col*.15f,
                shapes[r.nextInt(2)]))
        }
        traffic.clear()
        coinList.clear()
    }

    override fun onSurfaceChanged(gl: GL10?, w: Int, h: Int) {
        GLES20.glViewport(0,0,max(1,w),max(1,h))
        aspect = max(1,w).toFloat()/max(1,h)
        Matrix.perspectiveM(projection,0,62f,max(1,w).toFloat()/max(1,h),.1f,200f)
    }

    private fun uniform(name: String) = GLES20.glGetUniformLocation(program, name)
    private fun set(name: String, v: Float) = GLES20.glUniform1f(uniform(name), v)
    private fun mix(a: Float, b: Float, t: Float) = a+(b-a)*t

    private fun draw(geo: Geometry, x: Float, y: Float, z: Float, sx: Float = 1f, sy: Float = 1f, yaw: Float = 0f, roll: Float = 0f, pitch: Float = 0f) {
        Matrix.setIdentityM(model,0)
        Matrix.translateM(model,0,x,y,z)
        if (yaw != 0f) Matrix.rotateM(model,0,yaw,0f,1f,0f)
        if (roll != 0f) Matrix.rotateM(model,0,roll,0f,0f,1f)
        if (pitch != 0f) Matrix.rotateM(model,0,pitch,1f,0f,0f)
        Matrix.scaleM(model,0,sx,sy,sx)
        geo.draw(program,model,0f)
    }

    override fun onDrawFrame(gl: GL10?) {
        val now = System.nanoTime()
        val dt = if (lastTime == 0L) .016f else ((now-lastTime)/1e9f).coerceIn(0f,.05f)
        lastTime = now
        if (!paused) {
            clock += dt
            val i = sparks.iterator()
            while (i.hasNext()) {
                val p = i.next()
                p.x += p.vx*dt; p.y += p.vy*dt; p.z += p.vz*dt
                if (p.kind < 4 || p.kind == 6) p.vy -= 7f*dt
                p.life -= dt
                if (p.life <= 0f) i.remove()
            }
            if (running && !crashed && nitro && fuel > 0f) {
                val side = if (Random.nextBoolean()) 1f else -1f
                sparks.add(Spark(side*(3.5f+Random.nextFloat()*3f), .5f+Random.nextFloat()*3.5f, -30f,
                    0f, 0f, 75f, .5f, 1f, 4))
            }
        }
        if (running && !crashed && !paused) update(dt)

        // 90 second ka din-raat, har minute ke aakhir mein baarish
        val angle = (clock % 90f)/90f * 2f*PI.toFloat()
        val day = (sin(angle)*2f+.5f).coerceIn(0f,1f)
        val dusk = (1f-abs(sin(angle))*3f).coerceIn(0f,1f)
        val raining = clock % 60f > 35f
        val dim = if (raining) .65f else 1f
        val sky = floatArrayOf(
            mix(mix(.02f,.42f,day),.85f,dusk*.7f)*dim,
            mix(mix(.03f,.64f,day),.45f,dusk*.7f)*dim,
            mix(mix(.10f,.85f,day),.30f,dusk*.7f)*dim)
        if (realistic) {
            // har biome ka apna aasman
            val target = when (zoneAt(-20f)) {
                1 -> floatArrayOf(.45f,.75f,.95f)
                2 -> floatArrayOf(.55f,.52f,.68f)
                3 -> floatArrayOf(.98f,.72f,.45f)
                4 -> floatArrayOf(.78f,.85f,.94f)
                else -> floatArrayOf(.50f,.75f,.80f)
            }
            for (i in 0..2) {
                tint[i] += (target[i]-tint[i])*.02f
                sky[i] = sky[i] + (tint[i]*(.25f+.75f*day)*dim - sky[i])*.6f
            }
        }
        GLES20.glClearColor(sky[0],sky[1],sky[2],1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)

        if (detail == 4) {
            // neeche wala chase camera, speed par halka hilta hai
            val bump = if (running && !paused) sin(clock*37f)*.01f*(speed/34f)*(speed/34f)*(speed/34f) else 0f
            Matrix.setLookAtM(view,0, playerX*.65f,3.3f+bump,7.8f, playerX*.45f,.9f,-13f, 0f,1f,0f)
        } else Matrix.setLookAtM(view,0, playerX*.18f,5.1f,9.5f, playerX*.10f,.5f,-13f, 0f,1f,0f)
        // tez speed par camera thoda khulta hai
        Matrix.perspectiveM(projection,0, 62f + (speed-34f).coerceIn(0f,21f)*.45f, aspect, .1f, 200f)
        Matrix.multiplyMM(vp,0,projection,0,view,0)
        GLES20.glUniformMatrix4fv(uniform("uVP"),1,false,vp,0)
        GLES20.glUniform3fv(uniform("uSky"),1,sky,0)

        // aasman
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        set("uCurve",0f); set("uHill",0f); set("uFog",0f); set("uBeam",0f)
        GLES20.glUniform3f(uniform("uLight"),1f,1f,1f)
        if (day < .35f && !raining) stars.forEach { draw(star,it.first,it.second,-150f) }
        if (!raining) {
            draw(sun, -cos(angle)*65f, sin(angle)*45f, -150f)
            draw(moon, cos(angle)*65f, -sin(angle)*45f, -150f)
        }
        val p = if (detail == 4) pbr ?: loadPbr().also { pbr = it } else null
        // PBR mein Yellow Storm asli 3D model hai
        val heroCar = if (detail == 4 && playerCar == 6) storm3d ?: loadStorm().also { storm3d = it }
            else cars[playerCar]
        set("uCut",.5f); set("uAlpha",1f); set("uGloss",0f)
        if (p != null) {
            set("uUltra",0f)
            GLES20.glUniform3f(uniform("uLight"), dim, dim, dim)
            draw(p.skies[if (day > .65f) 0 else if (day > .25f) 1 else 2], -playerX*.6f, 0f, -145f)
        }
        set("uUltra", if (realistic) 1f else 0f)
        GLES20.glUniform3f(uniform("uLight"), sky[0]*.6f+.35f*day+.05f, sky[1]*.6f+.35f*day+.05f, sky[2]*.6f+.35f*day+.08f)
        if (!low && p == null) draw(hills, -playerX*.6f, 0f, -140f)
        GLES20.glUniform3f(uniform("uLight"), min(1f,sky[0]*1.15f+.05f), min(1f,sky[1]*1.15f+.05f), min(1f,sky[2]*1.1f+.05f))
        if (!low && p == null) soft { draw(haze,0f,0f,-130f) }
        if (realistic && p == null) {
            // shaam ki naarangi roshni
            GLES20.glUniform3f(uniform("uLight"), 1f, .45f, .2f)
            soft { set("uAlpha",.55f); draw(haze,0f,3f,-135f); set("uAlpha",1f) }
        }
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)

        // tede-mede aur upar-neeche raaste
        set("uCurve", sin(roadOffset*.007f)*.0032f)
        set("uHill", sin(roadOffset*.012f)*.0016f)
        set("uFog",1f)
        set("uCar",playerX)
        set("uBeam",1f-day)
        val light = (.3f+.7f*day)*dim
        GLES20.glUniform3f(uniform("uLight"), light, light, light + (1f-day)*.12f)
        for (i in 0 until 23) {
            val z = -100f + (i*5f+roadOffset).mod(115f)
            val zone = zoneAt(z)
            draw(p?.water.takeIf { zone == 1 } ?: lowGround.getOrNull(zone).takeIf { low } ?: realGround[zone].takeIf { realistic } ?: when (zone) { 1 -> water; 2 -> street; 3 -> sand; 4 -> snow; else -> ground },0f,0f,z)
            if (low) {
                draw(lowRoad,0f,0f,z)
                for (x in listOf(-1.1f,1.1f)) draw(lowLane,x,.03f,z-2.5f)
            } else draw(p?.road ?: road,0f,0f,z)
            if (zone != 1) for (x in listOf(-5.35f,5.35f)) {
                draw(rail,x,.55f,z-2.5f)
                draw(post,x,.1f,z)
            }
            if (zone == 1) for (x in listOf(-5.3f,5.3f)) {
                draw(deck,x,-.72f,z-2.5f)
                draw(rail,x,1f,z-2.5f)
                draw(post,x,.5f,z)
                draw(post,x,.5f,z-2.5f)
            }
        }
        // pul ke bade khambe
        for (i in 0 until 5) {
            val z = -95f + (i*23f+roadOffset).mod(115f)
            if (zoneAt(z) != 1) continue
            draw(pillar,-5.6f,3f,z)
            draw(pillar,5.6f,3f,z)
            draw(beam,0f,6.8f,z)
        }
        for (i in 0 until 18) {
            val z = -95f + (i*6f+roadOffset).mod(108f)
            draw(lane,-1.1f,0f,z)
            draw(lane,1.1f,0f,z)
        }
        trees.forEach {
            val z = -95f+(it.z+roadOffset).mod(108f)
            val zn = zoneAt(z)
            if (low) {
                if (zn == 0 || zn == 3 || zn == 4) lowTree.forEach { part -> draw(part, it.x, -.1f, z, it.size, it.size) }
            } else if (p != null) {
                val plant = p.plants[zn]
                if (plant != null && (zn == 0 || it.z.toInt() % (if (zn == 3) 4 else 2) == 0))
                {
                    val j = ((it.z*13f).toInt() + (it.x*7f).toInt()).mod(10)/10f
                    val side = if (it.x > 0f) 1f else -1f
                    draw(plant, it.x + side*j*2.5f, -.15f, z, it.size*(.8f+j*.5f), it.size*(.75f+j*.6f))
                    if (zn != 3) draw(plant, it.x + side*(5f+j*4f), -.15f, z-1.5f, it.size*1.2f, it.size*(1.1f+j*.3f))
                }
            } else when (zn) {
                0 -> draw(it.geo, it.x, -.1f, z, it.size, it.size)
                3 -> if (it.z.toInt() % 4 == 0) draw(cactus, it.x, -.1f, z, it.size, it.size)
                4 -> if (it.z.toInt() % 2 == 0) draw(snowPine, it.x, -.1f, z, it.size, it.size)
            }
        }
        if (realistic) {
            // 3D pahad
            for (i in 0 until 12) for (side in listOf(-1f,1f)) {
                val z = -100f + (i*10f + side*3f + roadOffset).mod(120f)
                val zn = zoneAt(z)
                if (zn == 0 || zn == 3 || zn == 4) {
                    draw(p?.peak ?: peak, side*(27f + i*7 % 9), -.5f, z, (11f + i % 4 * 2f)*(if (p != null) 1.8f else 1f), 6f + i*5 % 7)
                    draw(p?.peak ?: peak, side*(23f + i*3 % 5), -.5f, z+4f, 6f, 3f + i % 3)
                }
            }
            // geeli sadak: paani aur car ka reflection
            soft(true) {
                set("uAlpha",.22f)
                for (i in 0 until 6) {
                    val z = -95f + (i*19f + roadOffset).mod(114f)
                    draw(puddle, if (i % 2 == 0) -2.2f else 1.4f, 0f, z)
                }
                set("uAlpha",1f)
            }
            GLES20.glDisable(GLES20.GL_DEPTH_TEST)
            soft {
                set("uCut",.5f); set("uAlpha", if (p != null) .1f else .25f)
                heroCar.forEach { draw(it,playerX,0f,1.4f,1f,-1f) }
                set("uAlpha",1f)
            }
            GLES20.glEnable(GLES20.GL_DEPTH_TEST)
            // jhaadiyan, patthar aur street lamp
            for (i in 0 until 36) for (side in listOf(-1f,1f)) {
                val z = -95f + (i*3f + (if (side > 0f) 1.3f else 0f) + roadOffset).mod(108f)
                val list = props[zoneAt(z)] ?: continue
                val n = (i*7 + if (side > 0f) 3 else 0) % 11
                draw(list[n % 2], side*(6.2f + n*.55f), -.12f, z, .7f + n*.07f, .7f + n*.07f)
            }
            for (i in 0 until 7) {
                val z = -95f + (i*16f + roadOffset).mod(112f)
                if (zoneAt(z) != 2) continue
                for (side in listOf(-1f,1f)) {
                    draw(lamp, side*6f, -.1f, z)
                    draw(lampArm, side*5.5f, 4.3f, z)
                }
            }
        }
        buildings.forEachIndexed { n, it ->
            val z = -95f+(it.z+roadOffset).mod(108f)
            if (zoneAt(z) == 2) {
                if (p == null) draw(if (low) lowBlocks[n % 3] else it.geo, it.x, -.12f, z, 1f, it.size)
                else {
                    // photo na khinche, isliye manzilein ek ke upar ek
                    val floors = max(1, (it.size/4f).toInt())
                    for (k in 0 until floors) draw(p.blocks[n % 3], it.x, -.12f + k*4f, z, 1f, 4f)
                }
            }
        }
        if (realistic) soft {
            for (i in 0 until 5) {
                val z = -95f + (i*23f + roadOffset).mod(115f)
                val x = listOf(-2.2f, 0f, 2.2f, 0f, -2.2f)[i]
                draw(tyreMark, x-.55f, 0f, z); draw(tyreMark, x+.55f, 0f, z)
            }
            trees.forEach {
                val z = -95f+(it.z+roadOffset).mod(108f)
                val zn = zoneAt(z)
                if (zn == 0 || zn == 4) draw(shadow, it.x-1.2f, -.09f, z, it.size*1.1f)
            }
        }
        // dhoop ek taraf se, isliye parchhai tirchi
        if (detail >= 2) soft {
            traffic.forEach { draw(shadow, it.x-.7f, .025f, it.z+.4f, if (it.extraZ > 0f) 1.5f else 1.05f) }
            draw(shadow, playerX-.7f, .025f, 1.8f, 1.05f)
        }
        if (!low) for (pass in 0..(if (realistic) 1 else 0)) soft {
            traffic.forEach { draw(shadow, it.x, .03f, it.z, if (it.extraZ > 0f) 1.4f else 1f) }
            draw(shadow, playerX, .03f, 1.4f)
        }
        set("uGloss", if (realistic) 1f else 0f)
        traffic.forEach { car -> (if (low) lowCars[cars.indexOf(car.parts)] else car.parts).forEach { draw(it,car.x,0f,car.z) } }
        coinList.forEach {
            draw(if (low) lowCoin else coinGeo, it.x, .35f, it.z, abs(cos(clock*4f)).coerceAtLeast(.15f), 1f)
        }
        items.forEach {
            when (it.kind) {
                0 -> draw(shieldGeo, it.x, .3f, it.z)
                1 -> draw(magnetGeo, it.x, .3f, it.z)
                else -> {
                    draw(barrier, it.x, 0f, it.z)
                    draw(leg, it.x-.6f, 0f, it.z); draw(leg, it.x+.6f, 0f, it.z)
                }
            }
        }
        (if (low) lowCars[playerCar] else heroCar).forEach {
            draw(it,playerX,0f,1.4f, yaw = if (detail == 4) -steer*5f else 0f, roll = lean, pitch = dive)
        }
        if (realistic) soft(true) {
            set("uAlpha",.14f)
            // headlight beam aur tail light
            for (k in 1..5) draw(glows[1], playerX, .6f, -k*1.8f, 1f + k*.7f, .6f + k*.25f)
            set("uAlpha",.7f)
            for (x in listOf(-.5f,.5f)) draw(glows[3], playerX+x, .75f, 2.9f, if (p != null) .3f else .6f, if (p != null) .3f else .6f)
            set("uAlpha",1f)
        }
        set("uGloss",0f)
        if (shield) draw(shieldGeo, playerX, 1.7f, 1.4f, .6f, .6f)
        GLES20.glUniform3f(uniform("uLight"), 1f, 1f, 1f)
        if (!low) soft(true) {
            traffic.forEach { car ->
                val back = car.z + 1.45f + car.extraZ
                for (x in listOf(-.55f,.55f)) draw(glows[3], car.x+x, .75f, back, .45f, .45f)
                val id = System.identityHashCode(car)
                if (id % 3 == 0 && clock % .8f < .4f)
                    draw(glows[0], car.x + if (id % 2 == 0) .8f else -.8f, .75f, back, .6f, .6f)
            }
            if (realistic) for (i in 0 until 7) {
                val z = -95f + (i*16f + roadOffset).mod(112f)
                if (zoneAt(z) == 2) for (side in listOf(-1f,1f)) draw(glows[1], side*5f, 4.2f, z, 1.4f, 1.4f)
            }
            if (p == null) draw(neon, playerX, 0f, 1.4f)
            if (running && nitro && fuel > 0f) for (x in listOf(-.4f,.4f)) {
                val f = .6f + Random.nextFloat()*.35f
                draw(glows[0], playerX+x, .5f, 3.05f, f, f)
                draw(glows[2], playerX+x, .5f, 3.1f, f*.45f, f*.45f)
            }
            sparks.forEach {
                if (it.kind >= 0 && it.kind < 4) draw(glows[it.kind], it.x, it.y, it.z, it.size, it.size)
                if (it.kind == 4) draw(streak, it.x, it.y, it.z)
            }
        }
        if (!low) soft { sparks.forEach { if (it.kind == 5 || it.kind == 6) draw(smoke, it.x, it.y, it.z, it.size*(2f-it.life), it.size*(2f-it.life)) } }

        set("uFog",0f); set("uCurve",0f); set("uHill",0f); set("uBeam",0f)
        if (!paused) {
            val ease = min(1f, dt*6f)
            val drive = if (!running) 0f else if (braking) -3.5f else if (nitro && fuel > 0f) 1.8f else 0f
            lean += ((if (running) steer*4.5f else 0f) - lean)*ease
            dive += (drive - dive)*ease
        }
        // tyre se paani ke chheente
        if (!paused && realistic && raining && running) for (x in listOf(-.75f,.75f)) {
            sparks.add(Spark(playerX+x, .25f, 2.5f, x*1.5f, 1f+Random.nextFloat()*2f, 6f, .35f, .35f, 6))
        }
        if (raining && !low) {
            GLES20.glUniform3f(uniform("uLight"),.8f,.85f,1f)
            rain.forEach { draw(drop, it.first, (it.second-clock*18f).mod(12f), it.third) }
        }

        hud(speed,score,crashed)
    }

    private fun update(dt: Float) {
        val boost = nitro && fuel > 0f
        fuel = (fuel + dt * if (boost) -.25f/(1f + .15f*nitroLevel) else if (nitro) 0f else .07f).coerceIn(0f,1f)
        speed += ((if (braking) 12f else if (boost) 55f else 34f*gearFactor)*(1f + .04f*engine)-speed)*dt*1.3f
        magnet = max(0f, magnet-dt)
        playerX = (playerX+steer*dt*7f*(1f + .08f*handling)).coerceIn(-3f,3f)
        roadOffset += speed*dt
        zoneTimer += dt
        if (zoneTimer >= 30f) {
            zoneTimer -= 30f
            // naya zone door se dikhna shuru hota hai
            zones.add(roadOffset+100f to (zones.last().second+1)%5)
            if (zones.size > 3) zones.removeAt(0)
        }
        score += speed*dt*.8f
        spawnTimer += dt
        if (spawnTimer > spawnInterval) {
            spawnTimer = 0f
            val x = listOf(-2.2f,0f,2.2f).random()
            val type = Random.nextInt(1,6)
            val long = type == 3 || type == 4
            traffic.add(TrafficCar(x,-65f,cars[type], if (long) .9f else 0f, if (long) .17f else 0f))
        }
        val iterator = traffic.iterator()
        while (iterator.hasNext()) {
            val car = iterator.next()
            car.z += speed*dt*.72f
            if (car.z in (-1.3f-car.extraZ)..(4.1f+car.extraZ) && abs(car.x-playerX) < 1.65f+car.extraX) {
                if (shield) {
                    shield = false
                    burst(car.x, 1f, 1f, 2, 24, .6f)
                    iterator.remove()
                    continue
                }
                explode()
                crashed = true
                running = false
            }
            if (car.z > 7f + car.extraZ*2) iterator.remove()
        }
        distance += speed*dt
        // 5 coins ki line
        coinTimer += dt
        if (coinTimer > 4f) {
            coinTimer = 0f
            val x = listOf(-2.2f,0f,2.2f).random()
            repeat(5) { coinList.add(Coin(x, -65f - it*3f)) }
        }
        val c = coinList.iterator()
        while (c.hasNext()) {
            val coin = c.next()
            coin.z += speed*dt
            if (magnet > 0f && coin.z in -16f..3f) coin.x += (playerX-coin.x)*min(1f, dt*9f)
            if (abs(coin.z-1.4f) < 1.6f && abs(coin.x-playerX) < 1.2f) {
                coins++
                burst(coin.x, .8f, 1.4f, 1, 10, .3f)
                c.remove()
            } else if (coin.z > 7f) c.remove()
        }
        powerTimer += dt
        if (powerTimer > 13f) {
            powerTimer = 0f
            items.add(Item(powerCount++ % 2, listOf(-2.2f,0f,2.2f).random(), -65f))
        }
        hazardTimer += dt
        if (hazardTimer > 12f) {
            hazardTimer = 0f
            items.add(Item(3, listOf(-2.2f,0f,2.2f).random(), -65f))
        }
        val it = items.iterator()
        while (it.hasNext()) {
            val item = it.next()
            item.z += speed*dt
            if (abs(item.z-1.4f) < 1.5f && abs(item.x-playerX) < 1.4f) {
                when (item.kind) {
                    0 -> { shield = true; burst(playerX, 1f, 1.4f, 2, 16, .5f) }
                    1 -> magnet = 8f
                    else -> if (shield) shield = false else { explode(); crashed = true; running = false }
                }
                it.remove()
            } else if (item.z > 7f) it.remove()
        }
    }

    fun startRace() {
        running = true
        crashed = false
        speed = 0f
        score = 0f
        playerX = 0f
        spawnTimer = 0f
        fuel = 1f
        zoneTimer = 0f
        coinTimer = 0f
        coinList.clear()
        items.clear()
        sparks.clear()
        shield = false
        magnet = 0f
        powerTimer = 5f
        hazardTimer = 0f
        coins = 0
        distance = 0f
        zones.clear()
        zones.add(-1e9f to 0)
        traffic.clear()
    }

    // menu ke liye khali road
    fun resetIdle() {
        startRace()
        running = false
    }

    // halki transparent cheezein (parchhai, dhund)
    private fun soft(glow: Boolean = false, block: () -> Unit) {
        set("uCut",.02f)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, if (glow) GLES20.GL_ONE else GLES20.GL_ONE_MINUS_SRC_ALPHA)
        GLES20.glDepthMask(false)
        block()
        GLES20.glDepthMask(true)
        GLES20.glDisable(GLES20.GL_BLEND)
        set("uCut",.5f)
    }

    private fun burst(x: Float, y: Float, z: Float, kind: Int, count: Int, size: Float) {
        repeat(count) {
            fun r() = Random.nextFloat()*2f - 1f
            sparks.add(Spark(x, y, z, r()*4f, 1f+Random.nextFloat()*4f, r()*3f,
                .4f+Random.nextFloat()*.5f, size, kind))
        }
    }

    private fun explode() {
        burst(playerX, .8f, .8f, 0, 40, .9f)
        burst(playerX, .8f, .8f, 1, 20, .4f)
        repeat(12) {
            sparks.add(Spark(playerX+Random.nextFloat()-.5f, .6f, .6f, Random.nextFloat()-.5f,
                .6f+Random.nextFloat(), 0f, 1f+Random.nextFloat()*.8f, 1f, 5))
        }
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
