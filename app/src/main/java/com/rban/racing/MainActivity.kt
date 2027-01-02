package com.rban.racing

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Surface
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.SeekBar
import kotlin.random.Random

class MainActivity : Activity(), SensorEventListener {
    private enum class Screen { MENU, SETTINGS, GARAGE, PLAYING, PAUSED, OVER }

    private val prefs by lazy { getSharedPreferences("rban", Context.MODE_PRIVATE) }
    private lateinit var gameView: RacingGLView
    private lateinit var root: FrameLayout
    private lateinit var hud: FrameLayout
    private var overlay: View? = null
    private var screen = Screen.MENU
    private var settingsFrom = Screen.MENU

    private val speedText by lazy { label("0", 34f) }
    private val speedBox by lazy { column() }
    private val scoreText by lazy { label("SCORE 0", 20f) }
    private val fpsText by lazy { label("", 13f, Color.GREEN) }
    private lateinit var nitroBar: ProgressBar
    private lateinit var distanceBar: ProgressBar
    private val coinText by lazy { label("0", 30f, 0xFFFFD84A.toInt()) }
    private val totalText by lazy { label("", 11f, Color.LTGRAY) }
    private val distanceText by lazy { label("0.0 KM", 12f) }

    private var lastScore = 0
    private var banked = 0
    private var buttonSteer = 0f
    private val powerText by lazy { label("", 14f, 0xFF66CCFF.toInt()) }
    private val sensors by lazy { getSystemService(Context.SENSOR_SERVICE) as SensorManager }
    private val prices = intArrayOf(0, 200, 500)
    private var frames = 0
    private var fpsStart = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        gameView = RacingGLView(this)
        root = FrameLayout(this).apply { setBackgroundColor(BLACK) }
        root.addView(gameView, FrameLayout.LayoutParams(-1, -1))
        hud = buildHud()
        root.addView(hud, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
        gameView.onHudUpdate = { speed, score, crashed -> runOnUiThread { onFrame(speed, score, crashed) } }
        applySettings()
        show(Screen.MENU)
    }

    // ---------- HUD ----------
    private fun buildHud() = FrameLayout(this).apply {
        fun at(v: View, w: Int, h: Int, g: Int, x: Int = 16, y: Int = 12) =
            addView(v, FrameLayout.LayoutParams(w, h, g).apply { setMargins(dp(x), dp(y), dp(x), dp(y)) })

        at(column().apply {
            gravity = Gravity.START
            add(coinChip(coinText, totalText), gap = 2)
            background = box(0xCC1A1A1E.toInt(), 0xCC0B0B0D.toInt())
            add(scoreText)
            add(powerText)
            add(fpsText)
        }, -2, -2, Gravity.TOP or Gravity.START)

        nitroBar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000
            progressDrawable = android.graphics.drawable.LayerDrawable(arrayOf(
                box(GREY, BLACK, 0x88FFFFFF.toInt(), 8),
                ClipDrawable(GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                    intArrayOf(DARK_RED, RED, 0xFFFF8A00.toInt())), Gravity.START, ClipDrawable.HORIZONTAL)
            )).apply {
                setId(0, android.R.id.background)
                setId(1, android.R.id.progress)
            }
        }
        at(column().apply {
            add(distanceText, gap = 0)
            distanceBar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 1000
                progressDrawable.setTint(0xFFFFD84A.toInt())
            }
            add(distanceBar, dp(220), dp(10), 0)
            add(label("NITRO", 12f))
            add(nitroBar, dp(180), dp(12), 0)
        }, -2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL)

        at(button("❚❚") { show(Screen.PAUSED) }, dp(52), dp(48), Gravity.TOP or Gravity.END)

        speedBox.apply {
            background = box(0xCC1A1A1E.toInt(), 0xCC0B0B0D.toInt(), RED, 40)
            add(speedText, gap = 0)
            add(label("KM/H", 11f, RED), gap = 0)
        }
        at(speedBox, dp(120), dp(76), Gravity.BOTTOM or Gravity.END, 22, 96)

        val left = button("◀")
        val right = button("▶")
        val nitro = button("NITRO", true)
        at(row().apply {
            add(left, dp(92), dp(68), 6)
            add(right, dp(92), dp(68), 6)
        }, -2, -2, Gravity.BOTTOM or Gravity.START)
        at(nitro, dp(120), dp(68), Gravity.BOTTOM or Gravity.END, 22, 18)
        bindHold(left, { steer(-1f) }, { steer(0f) })
        bindHold(right, { steer(1f) }, { steer(0f) })
        bindHold(nitro, { gameView.setNitro(true) }, { gameView.setNitro(false) })
    }

    private fun steer(value: Float) {
        buttonSteer = value
        gameView.setSteer(value)
    }

    override fun onSensorChanged(e: SensorEvent) {
        if (screen != Screen.PLAYING || buttonSteer != 0f || !prefs.getBoolean("tilt", false)) return
        @Suppress("DEPRECATION")
        val flip = if (windowManager.defaultDisplay.rotation == Surface.ROTATION_270) -1f else 1f
        val tilt = (e.values[1] * flip / 3.5f).coerceIn(-1f, 1f)
        gameView.setSteer(if (kotlin.math.abs(tilt) < .1f) 0f else tilt)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private fun bankCoins() {
        val now = gameView.coins
        prefs.edit().putInt("coins", prefs.getInt("coins", 0) + now - banked).apply()
        banked = now
    }

    private fun coinChip(value: android.widget.TextView, total: android.widget.TextView?) = row().apply {
        add(android.widget.ImageView(context).apply {
            setImageBitmap(assets.open("textures/coin.png").use { android.graphics.BitmapFactory.decodeStream(it) })
        }, dp(34), dp(34), 2)
        add(value, gap = 0)
        if (total != null) add(total, gap = 0)
    }

    private fun bindHold(view: View, down: () -> Unit, up: () -> Unit) {
        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> down()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> up()
            }
            true
        }
    }

    private fun onFrame(speed: Float, score: Float, crashed: Boolean) {
        frames++
        val now = SystemClock.elapsedRealtime()
        if (now - fpsStart >= 1000) {
            fpsText.text = "FPS ${frames * 1000 / (now - fpsStart)}"
            frames = 0
            fpsStart = now
        }
        if (screen != Screen.PLAYING) return
        speedText.text = "${speed.toInt()}"
        lastScore = score.toInt()
        scoreText.text = "SCORE $lastScore"
        nitroBar.progress = (gameView.nitroFuel * 1000).toInt()
        coinText.text = "${gameView.coins}"
        totalText.text = "TOTAL ${prefs.getInt("coins", 0) + gameView.coins - banked}"
        powerText.text = listOfNotNull(if (gameView.shield) "SHIELD" else null,
            if (gameView.magnet > 0f) "MAGNET ${gameView.magnet.toInt() + 1}s" else null).joinToString("  ")
        val metres = gameView.distance.toInt()
        distanceText.text = "%.1f KM".format(metres / 1000f)
        distanceBar.progress = metres % 1000
        // UI camera shake: nitro chalte waqt
        val boosting = prefs.getBoolean("shake", true) && speed > 38f
        if (boosting) shake(3) else resetShake()
        if (crashed) {
            if (lastScore > prefs.getInt("best", 0)) prefs.edit().putInt("best", lastScore).apply()
            vibrate()
            show(Screen.OVER)
            if (prefs.getBoolean("shake", true)) crashShake(10)
        }
    }

    private fun shake(amount: Int) {
        gameView.scaleX = 1.02f
        gameView.scaleY = 1.02f
        gameView.translationX = (Random.nextFloat() - .5f) * dp(amount)
        gameView.translationY = (Random.nextFloat() - .5f) * dp(amount)
    }

    private fun resetShake() {
        gameView.scaleX = 1f
        gameView.scaleY = 1f
        gameView.translationX = 0f
        gameView.translationY = 0f
    }

    private fun crashShake(times: Int) {
        if (times == 0 || screen != Screen.OVER) return resetShake()
        shake(14)
        gameView.postDelayed({ crashShake(times - 1) }, 30)
    }

    @Suppress("DEPRECATION")
    private fun vibrate() {
        if (!prefs.getBoolean("vibration", true)) return
        val v = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createOneShot(250, VibrationEffect.DEFAULT_AMPLITUDE))
        else v.vibrate(250)
    }

    // ---------- Screens ----------
    private fun startRace() {
        overlay?.let { root.removeView(it) }
        overlay = null
        gameView.startRace {
            lastScore = 0
            banked = 0
            show(Screen.PLAYING)
        }
    }

    private fun toMenu() {
        gameView.resetIdle()
        show(Screen.MENU)
    }

    private fun show(next: Screen) {
        screen = next
        if (next == Screen.PAUSED || next == Screen.OVER) bankCoins()
        overlay?.let { root.removeView(it) }
        overlay = null
        resetShake()
        hud.visibility = if (next == Screen.PLAYING) View.VISIBLE else View.GONE
        if (next == Screen.PLAYING) gameView.setPaused(false)
        if (next == Screen.PAUSED) {
            gameView.setPaused(true)
            gameView.setSteer(0f)
            gameView.setNitro(false)
        }
        gameView.setCar(prefs.getInt("car", 0))
        val view = when (next) {
            Screen.MENU -> menu()
            Screen.SETTINGS -> settings()
            Screen.GARAGE -> garage(prefs.getInt("car", 0))
            Screen.PAUSED -> pauseMenu()
            Screen.OVER -> gameOver()
            Screen.PLAYING -> return
        }
        present(view)
    }

    private fun present(view: View) {
        overlay?.let { root.removeView(it) }
        overlay = view
        view.isClickable = true
        root.addView(view, FrameLayout.LayoutParams(-1, -1))
        view.alpha = 0f
        view.translationY = dp(24).toFloat()
        view.animate().alpha(1f).translationY(0f).setDuration(250).start()
    }

    private fun shade(left: Int, right: Int) =
        GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(left, right))

    private fun menu() = FrameLayout(this).apply {
        background = shade(0xF20B0B0D.toInt(), 0x336E0300)
        addView(coinChip(label("${prefs.getInt("coins", 0)}", 24f, 0xFFFFD84A.toInt()), null),
            FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { setMargins(dp(40), dp(10), 0, 0) })
        addView(column().apply {
            add(label("RBAN", 46f, RED).apply { setShadowLayer(24f, 0f, 0f, RED) }, gap = 0)
            add(label("RACING", 30f), gap = 0)
            add(label("BY BISMIL", 12f, Color.LTGRAY), gap = 0)
        }, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_VERTICAL or Gravity.START).apply { marginStart = dp(48) })
        addView(column().apply {
            add(button("PLAY", true) { startRace() }, dp(220), dp(56))
            add(button("GARAGE") { show(Screen.GARAGE) }, dp(220), dp(50))
            add(button("SETTINGS") { settingsFrom = Screen.MENU; show(Screen.SETTINGS) }, dp(220), dp(50))
            add(button("EXIT") { finish() }, dp(220), dp(50))
        }, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_VERTICAL or Gravity.END).apply { marginEnd = dp(48) })
    }

    private fun panel(title: String, body: android.widget.LinearLayout.() -> Unit) = FrameLayout(this).apply {
        setBackgroundColor(0xB3000000.toInt())
        val content = column().apply {
            setPadding(dp(28), dp(12), dp(28), dp(12))
            add(label(title, 28f, RED))
            body()
        }
        addView(ScrollView(context).apply {
            background = box(0xF21C1C20.toInt(), 0xF20B0B0D.toInt(), RED, 20)
            addView(content)
        }, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER).apply { setMargins(0, dp(12), 0, dp(12)) })
    }

    private fun pauseMenu() = panel("PAUSED") {
        add(button("RESUME", true) { show(Screen.PLAYING) }, dp(220), dp(48))
        add(button("RESTART") { startRace() }, dp(220), dp(48))
        add(button("SETTINGS") { settingsFrom = Screen.PAUSED; show(Screen.SETTINGS) }, dp(220), dp(48))
        add(button("MAIN MENU") { toMenu() }, dp(220), dp(48))
    }

    private fun gameOver() = panel("GAME OVER") {
        add(label("SCORE  $lastScore", 24f))
        add(label("BEST  ${prefs.getInt("best", 0)}", 18f, Color.LTGRAY))
        add(label("COINS +${gameView.coins}  •  TOTAL ${prefs.getInt("coins", 0)}", 16f, 0xFFFFD84A.toInt()))
        add(button("RESTART", true) { startRace() }, dp(220), dp(50))
        add(button("MAIN MENU") { toMenu() }, dp(220), dp(50))
    }

    // ---------- Settings ----------
    private fun settings() = panel("SETTINGS") {
        fun choice(name: String, key: String, options: List<String>, def: Int) {
            add(row().apply {
                add(label(name).apply { gravity = Gravity.START }, dp(130))
                val buttons = mutableListOf<View>()
                fun paint() = buttons.forEachIndexed { i, b ->
                    b.background = if (i == prefs.getInt(key, def)) box(RED, DARK_RED) else box(GREY, BLACK)
                }
                options.forEachIndexed { i, text ->
                    val b = button(text) {
                        prefs.edit().putInt(key, i).apply()
                        paint()
                        applySettings()
                    }
                    buttons.add(b)
                    add(b, dp(if (options.size > 3) 64 else 86), dp(40), 2)
                }
                paint()
            })
        }
        fun toggle(name: String, key: String, def: Boolean) {
            add(row().apply {
                add(label(name).apply { gravity = Gravity.START }, dp(130))
                fun text() = if (prefs.getBoolean(key, def)) "ON" else "OFF"
                val b = button(text())
                b.setOnClickListener {
                    prefs.edit().putBoolean(key, !prefs.getBoolean(key, def)).apply()
                    b.text = text()
                    applySettings()
                }
                add(b, dp(264), dp(40), 2)
            })
        }
        choice("Difficulty", "difficulty", listOf("EASY", "NORMAL", "HARD"), 1)
        choice("Graphics", "quality", listOf("LOW", "MEDIUM", "HIGH"), 2)
        choice("FPS limit", "fps", listOf("30", "60", "90", "120"), 3)
        toggle("Camera shake", "shake", true)
        toggle("Vibration", "vibration", true)
        toggle("Show FPS", "showFps", false)
        toggle("Speedometer", "speedo", true)
        toggle("Tilt control", "tilt", false)
        for ((name, key) in listOf("Music*" to "music", "Effects*" to "sfx")) {
            add(row().apply {
                add(label(name).apply { gravity = Gravity.START }, dp(130))
                add(SeekBar(context).apply {
                    max = 100
                    progress = prefs.getInt(key, 80)
                    progressDrawable.setTint(RED)
                    thumb.setTint(RED)
                    setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                        override fun onProgressChanged(s: SeekBar?, p: Int, u: Boolean) { prefs.edit().putInt(key, p).apply() }
                        override fun onStartTrackingTouch(s: SeekBar?) {}
                        override fun onStopTrackingTouch(s: SeekBar?) {}
                    })
                }, dp(264), dp(36))
            })
        }
        add(label("* Audio abhi game mein nahi hai", 12f, Color.GRAY))
        add(row().apply {
            add(button("RESET") {
                val edit = prefs.edit()
                listOf("difficulty","quality","fps","shake","vibration","showFps","speedo","tilt","music","sfx")
                    .forEach { edit.remove(it) }
                edit.apply()
                applySettings()
                show(Screen.SETTINGS)
            }, dp(150), dp(46))
            add(button("BACK", true) { show(settingsFrom) }, dp(150), dp(46))
        })
    }

    private fun applySettings() {
        gameView.setSpawnInterval(floatArrayOf(2.1f, 1.65f, 1.3f)[prefs.getInt("difficulty", 1)])
        gameView.quality = floatArrayOf(.55f, .75f, 1f)[prefs.getInt("quality", 2)]
        val fps = intArrayOf(30, 60, 90, 120)[prefs.getInt("fps", 3)]
        gameView.fpsLimit = fps
        window.attributes = window.attributes.apply { preferredRefreshRate = maxOf(60, fps).toFloat() }
        fpsText.visibility = if (prefs.getBoolean("showFps", false)) View.VISIBLE else View.GONE
        speedBox.visibility = if (prefs.getBoolean("speedo", true)) View.VISIBLE else View.GONE
    }

    // ---------- Garage ----------
    private fun garage(index: Int): View = FrameLayout(this).apply {
        val names = listOf("RED FURY", "BLUE BOLT", "GOLD RUSH")
        val colors = intArrayOf(RED, 0xFF0A55E0.toInt(), 0xFFF2B200.toInt())
        val unlocked = index == 0 || prefs.getBoolean("owned$index", false)
        val total = prefs.getInt("coins", 0)
        gameView.setCar(index)
        fun at(v: View, g: Int, w: Int = -2, h: Int = -2) =
            addView(v, FrameLayout.LayoutParams(w, h, g).apply { setMargins(dp(20), dp(10), dp(20), dp(10)) })
        fun go(i: Int) = present(garage((i + names.size) % names.size))

        at(column().apply {
            add(label("GARAGE  •  COINS $total", 22f, RED))
            add(row().apply {
                names.forEachIndexed { i, n ->
                    val card = button(if (i == 0 || prefs.getBoolean("owned$i", false)) n else "$n\n${prices[i]} COINS") { go(i) }
                    card.textSize = 13f
                    card.background = box(GREY, BLACK, if (i == index) colors[i] else Color.DKGRAY)
                    add(card, dp(130), dp(54))
                }
            })
        }, Gravity.TOP or Gravity.CENTER_HORIZONTAL)
        at(button("‹ PREV") { go(index - 1) }, Gravity.CENTER_VERTICAL or Gravity.START, dp(100), dp(56))
        at(button("NEXT ›") { go(index + 1) }, Gravity.CENTER_VERTICAL or Gravity.END, dp(100), dp(56))
        at(button("BACK") { show(Screen.MENU) }, Gravity.BOTTOM or Gravity.START, dp(120), dp(48))
        at(label(names[index], 22f), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        val selected = prefs.getInt("car", 0) == index
        val action = button(when {
            selected -> "SELECTED ✓"
            unlocked -> "SELECT"
            else -> "BUY ${prices[index]}"
        }, true) {
            if (unlocked) prefs.edit().putInt("car", index).apply()
            else prefs.edit().putInt("coins", total - prices[index]).putBoolean("owned$index", true)
                .putInt("car", index).apply()
            go(index)
        }
        action.isEnabled = !selected && (unlocked || total >= prices[index])
        action.alpha = if (unlocked || total >= prices[index]) 1f else .5f
        at(action, Gravity.BOTTOM or Gravity.END, dp(140), dp(48))
    }

    // ---------- Lifecycle ----------
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when (screen) {
            Screen.MENU -> finish()
            Screen.PLAYING -> show(Screen.PAUSED)
            Screen.PAUSED -> show(Screen.PLAYING)
            Screen.SETTINGS -> show(settingsFrom)
            Screen.GARAGE -> show(Screen.MENU)
            Screen.OVER -> toMenu()
        }
    }

    @Suppress("DEPRECATION")
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
    }

    override fun onResume() {
        super.onResume()
        gameView.onResume()
        sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let {
            sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
    }

    override fun onPause() {
        if (screen == Screen.PLAYING) show(Screen.PAUSED)
        gameView.onPause()
        sensors.unregisterListener(this)
        super.onPause()
    }
}
