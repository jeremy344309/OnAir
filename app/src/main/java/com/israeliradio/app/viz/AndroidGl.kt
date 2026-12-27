package com.israeliradio.app.viz

import android.graphics.Bitmap
import android.opengl.GLES20
import android.opengl.GLUtils
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** [Gl] on a device: OpenGL ES 2. Only on the thread that has the context. */
internal class AndroidGl : Gl {
    private var room = ByteBuffer.allocateDirect(256 * 1024).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private fun direct(a: FloatArray): java.nio.FloatBuffer { if (room.capacity() < a.size) room = ByteBuffer.allocateDirect(a.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer(); room.clear(); room.put(a); room.flip(); return room }
    private fun shader(kind: Int, source: String): Int {
        val s = GLES20.glCreateShader(kind); GLES20.glShaderSource(s, source); GLES20.glCompileShader(s); val ok = IntArray(1); GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0)
        if (ok[0] == 0) { val why = GLES20.glGetShaderInfoLog(s); GLES20.glDeleteShader(s); throw IllegalStateException("shader: ${why.take(300)}") }
        return s
    }
    override fun program(vertex: String, fragment: String): Int {
        val p = GLES20.glCreateProgram(); val v = shader(GLES20.GL_VERTEX_SHADER, vertex); val f = shader(GLES20.GL_FRAGMENT_SHADER, fragment); GLES20.glAttachShader(p, v); GLES20.glAttachShader(p, f); GLES20.glBindAttribLocation(p, 0, "v"); GLES20.glBindAttribLocation(p, 1, "n"); GLES20.glBindAttribLocation(p, 2, "c"); GLES20.glLinkProgram(p); GLES20.glDeleteShader(v); GLES20.glDeleteShader(f)
        val ok = IntArray(1); GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0); if (ok[0] == 0) throw IllegalStateException("program: ${GLES20.glGetProgramInfoLog(p).take(300)}"); return p
    }
    override fun use(program: Int) = GLES20.glUseProgram(program)
    override fun place(program: Int, name: String) = GLES20.glGetUniformLocation(program, name)
    override fun set(place: Int, x: Float) = GLES20.glUniform1f(place, x)
    override fun set(place: Int, x: Float, y: Float) = GLES20.glUniform2f(place, x, y)
    override fun set(place: Int, x: Float, y: Float, z: Float) = GLES20.glUniform3f(place, x, y, z)
    override fun set(place: Int, x: Float, y: Float, z: Float, w: Float) = GLES20.glUniform4f(place, x, y, z, w)
    override fun setAll(place: Int, values: FloatArray) = GLES20.glUniform1fv(place, values.size, values, 0)
    override fun setMatrix(place: Int, m: FloatArray) = GLES20.glUniformMatrix4fv(place, 1, false, m, 0)
    private fun name(make: (IntArray) -> Unit) = IntArray(1).also(make)[0]
    override fun buffer(data: FloatArray): Int { val b = name { GLES20.glGenBuffers(1, it, 0) }; update(b, data); return b }
    override fun update(buffer: Int, data: FloatArray) { GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, buffer); GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, data.size * 4, direct(data), GLES20.GL_DYNAMIC_DRAW) }
    override fun delete(buffers: List<Int>) = GLES20.glDeleteBuffers(buffers.size, buffers.toIntArray(), 0)
    override fun indices(data: ShortArray): Int { val b = name { GLES20.glGenBuffers(1, it, 0) }; val d = ByteBuffer.allocateDirect(data.size * 2).order(ByteOrder.nativeOrder()).asShortBuffer(); d.put(data); d.flip(); GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, b); GLES20.glBufferData(GLES20.GL_ELEMENT_ARRAY_BUFFER, data.size * 2, d, GLES20.GL_STATIC_DRAW); return b }
    override fun attribute(i: Int, buffer: Int, n: Int, stride: Int, offset: Int) { GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, buffer); GLES20.glEnableVertexAttribArray(i); GLES20.glVertexAttribPointer(i, n, GLES20.GL_FLOAT, false, stride, offset) }
    override fun attributeOff(i: Int) = GLES20.glDisableVertexAttribArray(i)
    override fun triangles(count: Int) = GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, count)
    override fun triangles(indices: Int, count: Int) { GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, indices); GLES20.glDrawElements(GLES20.GL_TRIANGLES, count, GLES20.GL_UNSIGNED_SHORT, 0) }
    override fun view(w: Int, h: Int) = GLES20.glViewport(0, 0, w, h)
    override fun clear(color: Boolean) { GLES20.glClearColor(0f, 0f, 0f, 1f); GLES20.glClear(GLES20.GL_DEPTH_BUFFER_BIT or if (color) GLES20.GL_COLOR_BUFFER_BIT else 0) }
    override fun depth(on: Boolean) = if (on) GLES20.glEnable(GLES20.GL_DEPTH_TEST) else GLES20.glDisable(GLES20.GL_DEPTH_TEST)
    override fun depthWrite(on: Boolean) = GLES20.glDepthMask(on)
    override fun mix(how: Gl.Mix) { if (how == Gl.Mix.REPLACE) GLES20.glDisable(GLES20.GL_BLEND) else { GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, if (how == Gl.Mix.OVER) GLES20.GL_ONE_MINUS_SRC_ALPHA else GLES20.GL_ONE) } }
    override fun texture(argb: IntArray, size: Int, old: Int): Int {
        // (The chip counts rows from the bottom up.)
        val turned = IntArray(argb.size); for (y in 0 until size) System.arraycopy(argb, y * size, turned, (size - 1 - y) * size, size)
        val t = if (old != 0) old else name { GLES20.glGenTextures(1, it, 0) }; bind(t); val b = Bitmap.createBitmap(turned, size, size, Bitmap.Config.ARGB_8888); GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, b, 0); b.recycle(); GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR_MIPMAP_LINEAR); GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR); return t
    }
    override fun bind(texture: Int) { GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture) }
}
