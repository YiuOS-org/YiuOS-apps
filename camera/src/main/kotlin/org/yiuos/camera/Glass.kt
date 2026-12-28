package org.yiuos.camera

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLUtils
import android.opengl.Matrix
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import androidx.camera.core.CameraEffect
import androidx.camera.core.SurfaceOutput
import androidx.camera.core.SurfaceProcessor
import androidx.camera.core.SurfaceRequest
import androidx.core.util.Consumer
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executor

/** Draws a picture on a surface with the graphics chip, through a filter. Everything must run on one thread. */
class Glass {
    private val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY); private val config: EGLConfig; private val context: android.opengl.EGLContext; private val nowhere: EGLSurface; private val programs = HashMap<Boolean, Int>()
    private val corners = floats(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f); private val picture = floats(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f)
    init {
        val version = IntArray(2); check(EGL14.eglInitialize(display, version, 0, version, 1)) { "no display" }; val found = arrayOfNulls<EGLConfig>(1); val count = IntArray(1); val recordable = 0x3142
        check(EGL14.eglChooseConfig(display, intArrayOf(EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT, recordable, 1, EGL14.EGL_NONE), 0, found, 0, 1, count, 0) && count[0] > 0) { "no way to draw" }
        config = found[0]!!; context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0); nowhere = EGL14.eglCreatePbufferSurface(display, config, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0); current(nowhere)
    }
    private fun floats(vararg all: Float) = ByteBuffer.allocateDirect(all.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().put(all).also { it.position(0) }
    fun current(on: EGLSurface?) = check(EGL14.eglMakeCurrent(display, on ?: nowhere, on ?: nowhere, context)) { "cannot draw here" }
    fun window(surface: Surface): EGLSurface = EGL14.eglCreateWindowSurface(display, config, surface, intArrayOf(EGL14.EGL_NONE), 0).also { check(it != EGL14.EGL_NO_SURFACE) { "no window" } }
    fun drop(window: EGLSurface) { current(null); EGL14.eglDestroySurface(display, window) }
    fun texture(camera: Boolean): Int { val id = IntArray(1); GLES20.glGenTextures(1, id, 0); val kind = kind(camera); GLES20.glBindTexture(kind, id[0]); for ((name, value) in listOf(GLES20.GL_TEXTURE_MIN_FILTER to GLES20.GL_LINEAR, GLES20.GL_TEXTURE_MAG_FILTER to GLES20.GL_LINEAR, GLES20.GL_TEXTURE_WRAP_S to GLES20.GL_CLAMP_TO_EDGE, GLES20.GL_TEXTURE_WRAP_T to GLES20.GL_CLAMP_TO_EDGE)) GLES20.glTexParameteri(kind, name, value); return id[0] }
    fun fill(texture: Int, picture: Bitmap) { GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture); GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, picture, 0) }
    fun forget(texture: Int) = GLES20.glDeleteTextures(1, intArrayOf(texture), 0)
    private fun kind(camera: Boolean) = if (camera) GLES11Ext.GL_TEXTURE_EXTERNAL_OES else GLES20.GL_TEXTURE_2D
    private fun program(camera: Boolean) = programs.getOrPut(camera) {
        fun shader(type: Int, text: String): Int { val id = GLES20.glCreateShader(type); GLES20.glShaderSource(id, text); GLES20.glCompileShader(id); val good = IntArray(1); GLES20.glGetShaderiv(id, GLES20.GL_COMPILE_STATUS, good, 0); check(good[0] != 0) { GLES20.glGetShaderInfoLog(id) }; return id }
        val id = GLES20.glCreateProgram(); GLES20.glAttachShader(id, shader(GLES20.GL_VERTEX_SHADER, "attribute vec4 at; attribute vec4 from; uniform mat4 turn; varying vec2 spot; void main() { gl_Position = at; spot = (turn * from).xy; }"))
        GLES20.glAttachShader(id, shader(GLES20.GL_FRAGMENT_SHADER, (if (camera) "#extension GL_OES_EGL_image_external : require\n" else "") + "precision mediump float; varying vec2 spot; uniform ${if (camera) "samplerExternalOES" else "sampler2D"} picture; uniform mat4 look; uniform vec4 more; void main() { gl_FragColor = vec4(clamp((look * vec4(texture2D(picture, spot).rgb, 1.0) + more).rgb, 0.0, 1.0), 1.0); }"))
        GLES20.glLinkProgram(id); id
    }
    /** [time] in nanoseconds is when a video shows it. */
    fun draw(window: EGLSurface, w: Int, h: Int, texture: Int, camera: Boolean, turn: FloatArray, look: FloatArray, time: Long) {
        current(window); GLES20.glViewport(0, 0, w, h); val id = program(camera); GLES20.glUseProgram(id); GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glBindTexture(kind(camera), texture)
        for ((name, values) in listOf("at" to corners, "from" to picture)) { val at = GLES20.glGetAttribLocation(id, name); GLES20.glEnableVertexAttribArray(at); GLES20.glVertexAttribPointer(at, 2, GLES20.GL_FLOAT, false, 0, values) }
        // Android keeps a filter in rows, the graphics chip in columns.
        val m = FloatArray(16) { val column = it / 4; val row = it % 4; if (row < 3 && column < 3) look[row * 5 + column] else if (row == column) 1f else 0f }; GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(id, "turn"), 1, false, turn, 0); GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(id, "look"), 1, false, m, 0); GLES20.glUniform4f(GLES20.glGetUniformLocation(id, "more"), look[4] / 255, look[9] / 255, look[14] / 255, 0f)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4); EGLExt.eglPresentationTimeANDROID(display, window, time); EGL14.eglSwapBuffers(display, window)
    }
    fun close() { EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT); EGL14.eglDestroySurface(display, nowhere); EGL14.eglDestroyContext(display, context); EGL14.eglReleaseThread() }
}

/** Puts a filter on videos and on what is seen while they are recorded. */
class LookEffect(look: Look, painter: Painter = Painter(look), trouble: Consumer<Throwable>) : CameraEffect(PREVIEW or VIDEO_CAPTURE, painter.on, painter, trouble) {
    private val painter = painter
    fun close() = painter.close()
    class Painter(private val look: Look) : SurfaceProcessor {
        private val thread = HandlerThread("filter").apply { start() }; private val handler = Handler(thread.looper); val on = Executor { if (!handler.post(it)) Unit }
        private var glass: Glass? = null; private val windows = HashMap<SurfaceOutput, EGLSurface>(); private val move = FloatArray(16); private val now = FloatArray(16); private var open = 0; private var ending = false
        private fun glass() = glass ?: Glass().also { glass = it }
        override fun onInputSurface(request: SurfaceRequest) {
            if (ending) { request.willNotProvideSurface(); return }
            val glass = glass(); glass.current(null); val texture = glass.texture(true); val film = SurfaceTexture(texture); film.setDefaultBufferSize(request.resolution.width, request.resolution.height); val surface = Surface(film); open++
            film.setOnFrameAvailableListener({ if (thread.isAlive) try { glass.current(null); film.updateTexImage(); film.getTransformMatrix(move); for ((output, window) in windows.toMap()) { output.updateTransformMatrix(now, move); glass.draw(window, output.size.width, output.size.height, texture, true, now, look.matrix, film.timestamp) } } catch (_: IllegalStateException) { } }, handler)
            request.provideSurface(surface, on) { film.setOnFrameAvailableListener(null); film.release(); surface.release(); glass.current(null); glass.forget(texture); open--; end() }
        }
        override fun onOutputSurface(output: SurfaceOutput) { if (ending) return output.close(); val surface = output.getSurface(on) { windows.remove(output)?.let { glass().drop(it) }; output.close(); end() }; windows[output] = glass().window(surface) }
        /** Only when nobody uses the pictures any more. */ private fun end() { if (ending && open == 0 && windows.isEmpty()) { glass?.close(); glass = null; thread.quitSafely() } }
        fun close() { handler.post { ending = true; end() } }
    }
}

/** For one bitmap that is upside down for the graphics chip. */ val UPRIGHT: FloatArray = FloatArray(16).also { Matrix.setIdentityM(it, 0); Matrix.translateM(it, 0, 0f, 1f, 0f); Matrix.scaleM(it, 0, 1f, -1f, 1f) }
