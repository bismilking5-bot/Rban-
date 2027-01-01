
package com.rban.racing

import android.content.Context
import android.opengl.GLSurfaceView

class RacingGLView(context: Context) : GLSurfaceView(context) {

    private val gameRenderer: RacingRenderer

    var onHudUpdate: ((Float, Float, Boolean) -> Unit)? = null

    init {
        setEGLContextClientVersion(2)

        gameRenderer = RacingRenderer(context) { speed, score, crashed ->
            onHudUpdate?.invoke(speed, score, crashed)
        }

        setRenderer(gameRenderer)

        renderMode = RENDERMODE_CONTINUOUSLY
    }

    fun setSteer(value: Float) {
        queueEvent {
            gameRenderer.steer = value
        }
    }

    fun setNitro(value: Boolean) {
        queueEvent {
            gameRenderer.nitro = value
        }
    }

    fun startRace() {
        queueEvent {
            gameRenderer.startRace()
        }
    }

    fun restartRace() {
        queueEvent {
            gameRenderer.startRace()
        }
    }

    // Pause current race
    fun pauseRace() {
        queueEvent {
            gameRenderer.pauseRace()
        }
    }

    // Continue current race
    fun resumeRace() {
        queueEvent {
            gameRenderer.resumeRace()
        }
    }

    // 0 = Easy, 1 = Medium, 2 = Hard
    fun setDifficulty(level: Int) {
        queueEvent {
            gameRenderer.setDifficulty(level)
        }
    }
}
