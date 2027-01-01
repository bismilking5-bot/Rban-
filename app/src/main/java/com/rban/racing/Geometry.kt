
package com.rban.racing

import android.opengl.GLES20
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

class Geometry(
    vertices: FloatArray,
    private val color: FloatArray
) {
    private val buffer: FloatBuffer =
        ByteBuffer.allocateDirect(vertices.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(vertices)
                position(0)
            }

    private val count = vertices.size / 3

    fun draw(program: Int, mvp: FloatArray) {
        val pos = GLES20.glGetAttribLocation(program, "aPosition")
        val col = GLES20.glGetUniformLocation(program, "uColor")
        val matrix = GLES20.glGetUniformLocation(program, "uMVP")

        GLES20.glUniformMatrix4fv(matrix, 1, false, mvp, 0)
        GLES20.glUniform4fv(col, 1, color, 0)

        GLES20.glEnableVertexAttribArray(pos)
        GLES20.glVertexAttribPointer(
            pos, 3, GLES20.GL_FLOAT, false, 12, buffer
        )

        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, count)
        GLES20.glDisableVertexAttribArray(pos)
    }

    companion object {

        fun quad(
            x1: Float,
            y: Float,
            z1: Float,
            x2: Float,
            z2: Float,
            color: FloatArray
        ): Geometry {
            val vertices = floatArrayOf(
                x1, y, z1,
                x2, y, z1,
                x2, y, z2,

                x1, y, z1,
                x2, y, z2,
                x1, y, z2
            )

            return Geometry(vertices, color)
        }

        fun box(
            cx: Float,
            cy: Float,
            cz: Float,
            sx: Float,
            sy: Float,
            sz: Float,
            color: FloatArray
        ): Geometry {

            val x0 = cx - sx / 2
            val x1 = cx + sx / 2
            val y0 = cy - sy / 2
            val y1 = cy + sy / 2
            val z0 = cz - sz / 2
            val z1 = cz + sz / 2

            val vertices = floatArrayOf(
                x0,y0,z1, x1,y0,z1, x1,y1,z1,
                x0,y0,z1, x1,y1,z1, x0,y1,z1,

                x1,y0,z0, x0,y0,z0, x0,y1,z0,
                x1,y0,z0, x0,y1,z0, x1,y1,z0,

                x0,y0,z0, x0,y0,z1, x0,y1,z1,
                x0,y0,z0, x0,y1,z1, x0,y1,z0,

                x1,y0,z1, x1,y0,z0, x1,y1,z0,
                x1,y0,z1, x1,y1,z0, x1,y1,z1,

                x0,y1,z1, x1,y1,z1, x1,y1,z0,
                x0,y1,z1, x1,y1,z0, x0,y1,z0,

                x0,y0,z0, x1,y0,z0, x1,y0,z1,
                x0,y0,z0, x1,y0,z1, x0,y0,z1
            )

            return Geometry(vertices, color)
        }
    }
}
