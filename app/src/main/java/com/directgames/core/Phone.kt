package com.directgames.core

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.GLES20

/** What the phone's graphics chip is, and which parts suit it. */
data class Phone(val gpu: String) {
    enum class Family { ADRENO, MALI, OTHER }

    val family = when {
        gpu.contains("adreno", true) -> Family.ADRENO
        gpu.contains("mali", true) || gpu.contains("immortalis", true) -> Family.MALI
        else -> Family.OTHER
    }

    /** 830 for "Adreno (TM) 830", 57 for "Mali-G57 MC2". */
    val model = Regex("""(?:Adreno \(TM\) |Adreno |Mali-G|Immortalis-G)(\d+)""", RegexOption.IGNORE_CASE).find(gpu)?.groupValues?.get(1)?.toIntOrNull() ?: 0

    val shortName = gpu.replace("(TM) ", "")

    /** Our own driver works on Adreno 600 and newer. Elsewhere the phone's driver is the safe choice. */
    val wantsTurnip get() = family == Family.ADRENO && model >= 600

    /** Draws old consoles' games at the display's own size with ease. */
    val strong get() = family == Family.ADRENO && model in 730..999 || family == Family.MALI && model in 715..999

    companion object {
        private val own: Phone by lazy { Phone(readRenderer()) }
        /** For tests. */
        internal var pretend: Phone? = null
        val current: Phone get() = pretend ?: own

        /** The display is about as high as wide, as on handhelds with the buttons below it. */
        var square = false; internal set
        internal fun square(w: Int, h: Int) = w > 0 && h > 0 && maxOf(w, h) < minOf(w, h) * 1.42f
        fun look(c: android.content.Context) {
            val m = c.getSystemService(android.hardware.display.DisplayManager::class.java).getDisplay(android.view.Display.DEFAULT_DISPLAY)?.mode ?: return
            square = square(m.physicalWidth, m.physicalHeight)
        }

        private fun readRenderer(): String = runCatching {
            val d = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            EGL14.eglInitialize(d, IntArray(1), 0, IntArray(1), 0)
            val configs = arrayOfNulls<EGLConfig>(1)
            EGL14.eglChooseConfig(d, intArrayOf(EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT, EGL14.EGL_NONE), 0, configs, 0, 1, IntArray(1), 0)
            val c = EGL14.eglCreateContext(d, configs[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
            val s = EGL14.eglCreatePbufferSurface(d, configs[0], intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
            EGL14.eglMakeCurrent(d, s, s, c)
            val name = GLES20.glGetString(GLES20.GL_RENDERER)
            EGL14.eglMakeCurrent(d, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(d, s)
            EGL14.eglDestroyContext(d, c)
            name
        }.getOrNull() ?: "Unknown graphics chip"
    }
}
