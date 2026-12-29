package com.directgames.play

/** Where touches, the mouse and keys go: to Windows, or to the Mac game that is played. */
object Inputs {
    interface Taker {
        fun pointer(flags: Int, x: Float, y: Float, wheel: Int)
        fun key(scan: Int, flags: Int)
        fun text(unit: Int)
    }

    @Volatile var taker: Taker? = null

    fun pointer(flags: Int, x: Float, y: Float, wheel: Int) { taker?.pointer(flags, x, y, wheel) ?: Screen.pointer(flags, x, y, wheel) }
    fun key(scan: Int, flags: Int) { taker?.key(scan, flags) ?: Screen.key(scan, flags) }
    /** Presses or lets go of a key or a mouse button; [act] as in [Act]. The wheel turns one notch when pressed. */
    fun press(act: Int, on: Boolean) {
        fun mouse(down: Int, up: Int) = pointer(if (on) down else up, 0f, 0f, 0)
        when (act) {
            Act.LEFT -> mouse(Screen.LEFT_DOWN, Screen.LEFT_UP)
            Act.RIGHT -> mouse(Screen.RIGHT_DOWN, Screen.RIGHT_UP)
            Act.MIDDLE -> mouse(Screen.MIDDLE_DOWN, Screen.MIDDLE_UP)
            Act.WHEEL_UP, Act.WHEEL_DOWN -> if (on) pointer(Screen.WHEEL, 0f, 0f, if (act == Act.WHEEL_UP) 120 else -120)
            else -> key(act and 0xff, (if (act and 0x100 != 0) Screen.KEY_EXTENDED else 0) or if (on) 0 else Screen.KEY_UP)
        }
    }
    fun text(unit: Int) { taker?.text(unit) ?: Screen.text(unit) }
}
