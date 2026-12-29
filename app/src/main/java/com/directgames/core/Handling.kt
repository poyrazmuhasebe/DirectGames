package com.directgames.core

/**
 * How a game is played: buttons on the screen, touch, controller. A game follows the app in all it
 * has no choice of its own for ([own]; null = these are the app's).
 */
class Handling private constructor(own: Map<String, Any>?, private val keep: (Map<String, Any>) -> Unit) {
    private val own = own?.toMutableMap()

    @Suppress("UNCHECKED_CAST")
    private fun <T : Any> get(key: String, app: T): T = own.also { Settings.changes }?.get(key)?.takeIf { it::class == app::class } as T? ?: app
    /** What is the same as in the app is not kept, so that it follows. */
    private fun <T : Any> set(key: String, v: T, app: T, general: () -> Unit) {
        val own = own ?: return general()
        if (v == app) own -= key else own[key] = v
        keep(own.toMap())
        Settings.changes++
    }

    var touchButtons: String
        get() = get("touchButtons", Settings.touchButtons)
        set(v) = set("touchButtons", v, Settings.touchButtons) { Settings.touchButtons = v }
    var touchSize: Int
        get() = get("touchSize", Settings.touchSize)
        set(v) = set("touchSize", v, Settings.touchSize) { Settings.touchSize = v }
    var touchOpacity: Int
        get() = get("touchOpacity", Settings.touchOpacity)
        set(v) = set("touchOpacity", v, Settings.touchOpacity) { Settings.touchOpacity = v }
    var touchpad: Boolean
        get() = get("touchpad", Settings.touchpad)
        set(v) = set("touchpad", v, Settings.touchpad) { Settings.touchpad = v }
    var secondScreen: String
        get() = get("secondScreen", Settings.secondScreen)
        set(v) = set("secondScreen", v, Settings.secondScreen) { Settings.secondScreen = v }
    var autoKeyboard: Boolean
        get() = get("autoKeyboard", Settings.autoKeyboard)
        set(v) = set("autoKeyboard", v, Settings.autoKeyboard) { Settings.autoKeyboard = v }
    var pointerSpeed: Int
        get() = get("pointerSpeed", Settings.pointerSpeed)
        set(v) = set("pointerSpeed", v, Settings.pointerSpeed) { Settings.pointerSpeed = v }
    /** A Mac game that knows no controllers gets a mouse and keys from one: "auto", "on", "off". */
    var padAsKeys: String
        get() = get("padAsKeys", Settings.padAsKeys)
        set(v) = set("padAsKeys", v, Settings.padAsKeys) { Settings.padAsKeys = v }
    /** What a controller's buttons do instead (play/PadMap.kt). A game's own empty one switches the app's off. */
    var padKeys: String
        get() = get("padKeys", Settings.padKeys)
        set(v) = set("padKeys", v, Settings.padKeys) { Settings.padKeys = v }
    var vibration: Int
        get() = get("vibration", Settings.vibration)
        set(v) = set("vibration", v, Settings.vibration) { Settings.vibration = v }
    var deadZone: Int
        get() = get("deadZone", Settings.deadZone)
        set(v) = set("deadZone", v, Settings.deadZone) { Settings.deadZone = v }
    var gyro: String
        get() = get("gyro", Settings.gyro)
        set(v) = set("gyro", v, Settings.gyro) { Settings.gyro = v }
    var gyroButton: String
        get() = get("gyroButton", Settings.gyroButton)
        set(v) = set("gyroButton", v, Settings.gyroButton) { Settings.gyroButton = v }
    var gyroSpeed: Int
        get() = get("gyroSpeed", Settings.gyroSpeed)
        set(v) = set("gyroSpeed", v, Settings.gyroSpeed) { Settings.gyroSpeed = v }
    var gyroSkip: Int
        get() = get("gyroSkip", Settings.gyroSkip)
        set(v) = set("gyroSkip", v, Settings.gyroSkip) { Settings.gyroSkip = v }
    var gyroTop: Int
        get() = get("gyroTop", Settings.gyroTop)
        set(v) = set("gyroTop", v, Settings.gyroTop) { Settings.gyroTop = v }
    var gyroCurve: Int
        get() = get("gyroCurve", Settings.gyroCurve)
        set(v) = set("gyroCurve", v, Settings.gyroCurve) { Settings.gyroCurve = v }
    var gyroSteps: Int
        get() = get("gyroSteps", Settings.gyroSteps)
        set(v) = set("gyroSteps", v, Settings.gyroSteps) { Settings.gyroSteps = v }
    var gyroSmooth: Int
        get() = get("gyroSmooth", Settings.gyroSmooth)
        set(v) = set("gyroSmooth", v, Settings.gyroSmooth) { Settings.gyroSmooth = v }
    var gyroReversed: Boolean
        get() = get("gyroReversed", Settings.gyroReversed)
        set(v) = set("gyroReversed", v, Settings.gyroReversed) { Settings.gyroReversed = v }
    var swapButtons: Boolean
        get() = get("swapButtons", Settings.swapButtons)
        set(v) = set("swapButtons", v, Settings.swapButtons) { Settings.swapButtons = v }

    companion object {
        val app = Handling(null) {}
        /** What counts in the game that runs, or whose buttons are being arranged. */
        @Volatile var now = app

        /** For a game whose choices are kept elsewhere than in the library. */
        fun kept(own: Map<String, Any>, keep: (Map<String, Any>) -> Unit) = Handling(own, keep)

        fun of(game: GameEntry?): Handling = if (game == null) app else Handling(game.controls) { m -> Library.change(game.id) { it.copy(controls = m) } }
    }
}
