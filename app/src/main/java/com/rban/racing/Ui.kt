package com.rban.racing

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

const val RED = 0xFFE10600.toInt()
const val DARK_RED = 0xFF6E0300.toInt()
const val GREY = 0xFF2A2A2E.toInt()
const val BLACK = 0xFF0B0B0D.toInt()

fun Context.dp(v: Int) = (v * resources.displayMetrics.density).toInt()

fun Context.box(top: Int, bottom: Int, stroke: Int = 0x55FF2A20, radius: Int = 14) =
    GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(top, bottom)).apply {
        cornerRadius = dp(radius).toFloat()
        setStroke(dp(2), stroke)
    }

fun Context.label(value: String, size: Float = 16f, color: Int = Color.WHITE) = TextView(this).apply {
    text = value
    textSize = size
    setTextColor(color)
    typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD_ITALIC)
    gravity = Gravity.CENTER
    setPadding(dp(10), dp(4), dp(10), dp(4))
}

fun Context.button(value: String, primary: Boolean = false, click: () -> Unit = {}) = Button(this).apply {
    text = value
    textSize = 16f
    setTextColor(Color.WHITE)
    typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD_ITALIC)
    background = if (primary) box(RED, DARK_RED, 0xFFFF5A50.toInt()) else box(GREY, BLACK)
    stateListAnimator = null
    minHeight = 0
    minimumHeight = 0
    setPadding(dp(8), 0, dp(8), 0)
    setOnClickListener { click() }
    setOnTouchListener { v, e ->
        val down = e.actionMasked == MotionEvent.ACTION_DOWN || e.actionMasked == MotionEvent.ACTION_MOVE
        v.animate().scaleX(if (down) .94f else 1f).scaleY(if (down) .94f else 1f).setDuration(80).start()
        false
    }
}

fun Context.column() = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    gravity = Gravity.CENTER
}

fun Context.row() = LinearLayout(this).apply { gravity = Gravity.CENTER }

fun LinearLayout.add(v: android.view.View, w: Int = -2, h: Int = -2, gap: Int = 4) {
    addView(v, LinearLayout.LayoutParams(w, h).apply { val g = context.dp(gap); setMargins(g, g, g, g) })
}
