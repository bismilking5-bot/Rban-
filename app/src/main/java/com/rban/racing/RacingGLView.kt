package com.rban.racing

import android.content.Context
import android.opengl.GLSurfaceView
import android.view.Choreographer

class RacingGLView(context: Context) : GLSurfaceView(context), Choreographer.FrameCallback {
    private val gameRenderer: RacingRenderer

    var onHudUpdate: ((Float, Float, Boolean) -> Unit)? = null
    var fpsLimit = 120
    var quality = 1f
        set(value) { field = value; applyQuality() }
    val nitroFuel get() = gameRenderer.nitroFuel
    val coins get() = gameRenderer.coins
    val distance get() = gameRenderer.distance
    val shield get() = gameRenderer.shield
    val magnet get() = gameRenderer.magnet
    fun setCar(index: Int, engine: Int, nitro: Int, handling: Int) {
        queueEvent {
            gameRenderer.playerCar = index
            gameRenderer.engine = engine
            gameRenderer.nitroLevel = nitro
            gameRenderer.handling = handling
        }
    }
    fun setDrive(gearFactor: Float, braking: Boolean) {
        queueEvent {
            gameRenderer.gearFactor = gearFactor
            gameRenderer.braking = braking
        }
    }
    fun setDetail(level: Int) { queueEvent { gameRenderer.detail = level } }
    private var nextFrame = 0L

    init {
        setEGLContextClientVersion(2)
        gameRenderer = RacingRenderer(context) { speed, score, crashed ->
            onHudUpdate?.invoke(speed, score, crashed)
        }
        setRenderer(gameRenderer)
        renderMode = RENDERMODE_WHEN_DIRTY
        addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
            if (r - l != or - ol || b - t != ob - ot) applyQuality()
        }
    }

    // Graphics quality = render resolution
    private fun applyQuality() {
        if (width == 0 || height == 0) return
        if (quality >= 1f) holder.setSizeFromLayout()
        else holder.setFixedSize((width * quality).toInt(), (height * quality).toInt())
    }

    // FPS limit
    override fun doFrame(time: Long) {
        if (time >= nextFrame - 4_000_000L) {
            requestRender()
            nextFrame = maxOf(nextFrame + 1_000_000_000L / fpsLimit, time)
        }
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun onResume() {
        super.onResume()
        Choreographer.getInstance().removeFrameCallback(this)
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun onPause() {
        Choreographer.getInstance().removeFrameCallback(this)
        super.onPause()
    }

    fun setSteer(value: Float) { queueEvent { gameRenderer.steer = value } }
    fun setNitro(value: Boolean) { queueEvent { gameRenderer.nitro = value } }
    fun setPaused(value: Boolean) { queueEvent { gameRenderer.paused = value } }
    fun setSpawnInterval(value: Float) { queueEvent { gameRenderer.spawnInterval = value } }
    fun resetIdle() { queueEvent { gameRenderer.paused = false; gameRenderer.resetIdle() } }
    fun startRace(onStarted: () -> Unit) {
        queueEvent {
            gameRenderer.paused = false
            gameRenderer.startRace()
            post(onStarted)
        }
    }
}
