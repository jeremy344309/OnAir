package com.israeliradio.app.viz

/**
 * The few things the moving pictures ask of the graphics chip. On a device this is OpenGL ES 2
 * ([AndroidGl]); behind an interface so the same drawings can be tried out without one.
 */
interface Gl {
    /** Compiles and links; attribute 0 is "v", attribute 1 is "n". */
    fun program(vertex: String, fragment: String): Int
    fun use(program: Int)
    fun place(program: Int, name: String): Int
    fun set(place: Int, x: Float)
    fun set(place: Int, x: Float, y: Float)
    fun set(place: Int, x: Float, y: Float, z: Float)
    fun set(place: Int, x: Float, y: Float, z: Float, w: Float)
    fun setAll(place: Int, values: FloatArray)
    fun setMatrix(place: Int, m: FloatArray)
    fun buffer(data: FloatArray): Int
    fun update(buffer: Int, data: FloatArray)
    fun delete(buffers: List<Int>)
    fun indices(data: ShortArray): Int
    /** Attribute [i] reads [n] numbers at a time from [buffer]. */
    fun attribute(i: Int, buffer: Int, n: Int, stride: Int = 0, offset: Int = 0)
    fun attributeOff(i: Int)
    fun triangles(count: Int)
    fun triangles(indices: Int, count: Int)
    fun view(w: Int, h: Int)
    fun clear(color: Boolean = true)
    fun depth(on: Boolean)
    fun depthWrite(on: Boolean)
    /** How new color mixes with what is there. */
    fun mix(how: Mix)
    /** A picture with smaller copies of itself, [argb] from the top row down; it repeats. */
    fun texture(argb: IntArray, size: Int, old: Int = 0): Int
    fun bind(texture: Int)

    enum class Mix { REPLACE, OVER, ADD }
}
