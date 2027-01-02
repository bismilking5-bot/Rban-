package com.rban.racing

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.atan2

// Ungli se ghumane wala steering; onSteer -1 (left) se 1 (right)
class SteeringWheel(context: Context, private val onSteer: (Float) -> Unit) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private var angle = 0f
    private var last = 0f

    override fun onDraw(canvas: Canvas) {
        val c = width / 2f
        val r = c * .86f
        canvas.rotate(angle, c, c)
        paint.style = Paint.Style.STROKE
        paint.color = 0xEE17171A.toInt()
        paint.strokeWidth = c * .24f
        canvas.drawCircle(c, c, r, paint)
        paint.color = 0xFF55565C.toInt()
        paint.strokeWidth = c * .03f
        canvas.drawCircle(c, c, r, paint)
        paint.strokeWidth = c * .13f
        paint.color = 0xFFB9BEC6.toInt()
        canvas.drawLine(c - r, c, c + r, c, paint)
        canvas.drawLine(c, c, c, c + r, paint)
        paint.color = RED
        paint.strokeWidth = c * .18f
        canvas.drawPoint(c, c - r, paint)
        paint.style = Paint.Style.FILL
        canvas.drawCircle(c, c, c * .25f, paint)
        paint.color = Color.WHITE
        paint.textSize = c * .22f
        paint.textAlign = Paint.Align.CENTER
        canvas.drawText("R", c, c + c * .08f, paint)
    }

    private fun touchAngle(e: MotionEvent) =
        Math.toDegrees(atan2((e.y - height / 2f).toDouble(), (e.x - width / 2f).toDouble())).toFloat()

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> last = touchAngle(e)
            MotionEvent.ACTION_MOVE -> {
                val now = touchAngle(e)
                var change = now - last
                if (change > 180f) change -= 360f
                if (change < -180f) change += 360f
                last = now
                turn((angle + change).coerceIn(-120f, 120f))
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> turn(0f)
        }
        return true
    }

    fun turn(value: Float) {
        angle = value
        invalidate()
        onSteer(if (abs(value) < 4f) 0f else (value / 75f).coerceIn(-1f, 1f))
    }
}
