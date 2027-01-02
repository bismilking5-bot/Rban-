package com.rban.racing

import android.opengl.GLES20
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

private fun buf(a: FloatArray): FloatBuffer =
    ByteBuffer.allocateDirect(a.size * 4).order(ByteOrder.nativeOrder())
        .asFloatBuffer().apply { put(a); position(0) }

class Geometry(vertices: FloatArray, uvs: FloatArray, private val tex: IntArray,
               private val shade: FloatArray,
               private val per: Int = 6) {
    private val vb = buf(vertices)
    private val tb = buf(uvs)

    fun draw(program: Int, mvp: FloatArray, scroll: Float) {
        val pos = GLES20.glGetAttribLocation(program, "aPosition")
        val uv = GLES20.glGetAttribLocation(program, "aUv")
        GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program, "uMVP"), 1, false, mvp, 0)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uScroll"), scroll)
        val light = GLES20.glGetUniformLocation(program, "uShade")
        GLES20.glEnableVertexAttribArray(pos)
        GLES20.glEnableVertexAttribArray(uv)
        GLES20.glVertexAttribPointer(pos, 3, GLES20.GL_FLOAT, false, 0, vb)
        GLES20.glVertexAttribPointer(uv, 2, GLES20.GL_FLOAT, false, 0, tb)
        for (i in tex.indices) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex[i])
            GLES20.glUniform1f(light, shade[i])
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, i * per, per)
        }
    }

    companion object {
        fun quad(x1: Float, y: Float, z1: Float, x2: Float, z2: Float,
                 tex: Int, u: Float, v: Float) = Geometry(
            floatArrayOf(x1,y,z1, x2,y,z1, x2,y,z2, x1,y,z1, x2,y,z2, x1,y,z2),
            floatArrayOf(0f,0f, u,0f, u,v, 0f,0f, u,v, 0f,v),
            intArrayOf(tex), floatArrayOf(1f))

        // faces: rear, front, left, right, top, bottom
        fun box(cx: Float, cy: Float, cz: Float, sx: Float, sy: Float, sz: Float,
                tex: IntArray,
                shade: FloatArray = floatArrayOf(1f,.8f,.75f,.75f,1f,.4f),
                tx: Float = 1f, tz: Float = 1f): Geometry {
            val x0=cx-sx/2; val x1=cx+sx/2
            val y0=cy-sy/2; val y1=cy+sy/2
            val z0=cz-sz/2; val z1=cz+sz/2
            val v = floatArrayOf(
                x0,y0,z1, x1,y0,z1, x1,y1,z1, x0,y0,z1, x1,y1,z1, x0,y1,z1,
                x1,y0,z0, x0,y0,z0, x0,y1,z0, x1,y0,z0, x0,y1,z0, x1,y1,z0,
                x0,y0,z0, x0,y0,z1, x0,y1,z1, x0,y0,z0, x0,y1,z1, x0,y1,z0,
                x1,y0,z1, x1,y0,z0, x1,y1,z0, x1,y0,z1, x1,y1,z0, x1,y1,z1,
                x0,y1,z1, x1,y1,z1, x1,y1,z0, x0,y1,z1, x1,y1,z0, x0,y1,z0,
                x0,y0,z0, x1,y0,z0, x1,y0,z1, x0,y0,z0, x1,y0,z1, x0,y0,z1)
            // upar wala hissa chhota karke dhalaan banana
            for (i in v.indices step 3) if (v[i+1] == y1) {
                v[i] = cx+(v[i]-cx)*tx
                v[i+2] = cz+(v[i+2]-cz)*tz
            }
            val face = floatArrayOf(0f,1f, 1f,1f, 1f,0f, 0f,1f, 1f,0f, 0f,0f)
            val uvs = FloatArray(72) { face[it % 12] }
            for (i in 36 until 48 step 2) uvs[i] = 1f - uvs[i]
            return Geometry(v, uvs, tex, shade)
        }
    }
}
