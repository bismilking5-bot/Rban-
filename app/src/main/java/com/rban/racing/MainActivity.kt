package com.rban.racing

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {
    private lateinit var gameView: RacingGLView
    private var started = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN

        gameView = RacingGLView(this)
        val root = FrameLayout(this)
        root.addView(gameView, FrameLayout.LayoutParams(-1,-1))

        val top = LinearLayout(this).apply { setPadding(24,14,24,8) }
        val brand = hudText("RBAN RACING  |  BY BISMIL")
        val speedText = hudText("0 KM/H")
        val scoreText = hudText("SCORE 0")
        top.addView(brand, LinearLayout.LayoutParams(0,-2,1f))
        top.addView(speedText)
        top.addView(scoreText)
        root.addView(top, FrameLayout.LayoutParams(-1,-2,Gravity.TOP))

        val left = controlButton("◀")
        val nitro = controlButton("NITRO")
        val right = controlButton("▶")
        val steering = LinearLayout(this)
        steering.addView(left, LinearLayout.LayoutParams(dp(96),dp(68)).apply { marginEnd = dp(18) })
        steering.addView(right, LinearLayout.LayoutParams(dp(96),dp(68)))
        root.addView(steering, FrameLayout.LayoutParams(-2,-2,Gravity.BOTTOM or Gravity.LEFT).apply {
            setMargins(dp(24),0,0,dp(16))
        })
        root.addView(nitro, FrameLayout.LayoutParams(dp(120),dp(68),Gravity.BOTTOM or Gravity.RIGHT).apply {
            setMargins(0,0,dp(24),dp(16))
        })

        bindHold(left, { gameView.setSteer(-1f) }, { gameView.setSteer(0f) })
        bindHold(right, { gameView.setSteer(1f) }, { gameView.setSteer(0f) })
        bindHold(nitro, { gameView.setNitro(true) }, { gameView.setNitro(false) })

        val message = hudText("TAP TO START").apply {
            textSize = 26f
            gravity = Gravity.CENTER
            setBackgroundColor(0xB9000000.toInt())
            setPadding(30,24,30,24)
        }
        root.addView(message, FrameLayout.LayoutParams(-2,-2,Gravity.CENTER))
        message.setOnClickListener {
            started = true
            message.visibility = View.GONE
            gameView.startRace()
        }

        gameView.onHudUpdate = { speed, score, crashed ->
            runOnUiThread {
                speedText.text = "${speed.toInt()} KM/H"
                scoreText.text = "SCORE ${score.toInt()}"
                if (crashed && started) {
                    started = false
                    message.text = "RACE OVER\nSCORE ${score.toInt()}\nTAP TO RACE AGAIN"
                    message.visibility = View.VISIBLE
                }
            }
        }
        setContentView(root)
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun hudText(value: String) = TextView(this).apply {
        text = value
        textSize = 16f
        setTextColor(Color.WHITE)
        typeface = Typeface.DEFAULT_BOLD
        setPadding(14,4,14,4)
    }

    private fun controlButton(label: String) = Button(this).apply {
        text = label
        textSize = 16f
        setTextColor(Color.WHITE)
        setBackgroundColor(0xCC182538.toInt())
        isAllCaps = false
        setPadding(0,0,0,0)
    }

    private fun bindHold(view: View, down: () -> Unit, up: () -> Unit) {
        view.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> down()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> up()
            }
            true
        }
    }

    override fun onResume() { super.onResume(); gameView.onResume() }
    override fun onPause() { gameView.onPause(); super.onPause() }
}
