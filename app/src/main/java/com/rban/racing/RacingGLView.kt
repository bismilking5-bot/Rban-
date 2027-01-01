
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

    fun pauseRace() {
        queueEvent {
            gameRenderer.pauseRace()
        }
    }

    fun resumeRace() {
        queueEvent {
            gameRenderer.resumeRace()
        }
    }

    fun setDifficulty(level: Int) {
        queueEvent {
            gameRenderer.setDifficulty(level)
        }
    }
}
