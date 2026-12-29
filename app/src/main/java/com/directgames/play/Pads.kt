package com.directgames.play

import android.content.Context
import android.os.CombinedVibration
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import com.directgames.core.Paths
import com.directgames.core.Handling
import com.directgames.core.Settings
import com.winlator.star.inputcontrols.BannerinWriter
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.concurrent.thread
import kotlin.math.abs

/**
 * Controllers. To a game they go through our Direct controller: each pad's state lies in a file the game's
 * XInput and DirectInput read straight from memory; vibration comes back as small local messages. To a game
 * that is streamed they go another [Way]. With [keys] their buttons can be keys and the mouse instead (PadMap.kt).
 */
class Pads(private val context: Context, private val way: Way = Direct, private val trace: PadTrace? = null, keys: PadKeys.Out? = null) {
    /** Where the controllers' states go. Directions: 1 up, 2 right, 4 down, 8 left; a stick goes to the right and down. */
    interface Way {
        fun open(n: Int)
        fun tell(n: Int, buttons: Int, lx: Float, ly: Float, rx: Float, ry: Float, l2: Float, r2: Float, directions: Int)
        fun close(n: Int, opened: Boolean)
    }

    private object Direct : Way {
        override fun open(n: Int) { BannerinWriter.nativeOpen(n, folder.path) }
        override fun tell(n: Int, buttons: Int, lx: Float, ly: Float, rx: Float, ry: Float, l2: Float, r2: Float, directions: Int) { BannerinWriter.nativePublish(n, buttons, lx, ly, rx, ry, l2, r2, directions) }
        override fun close(n: Int, opened: Boolean) { if (opened) BannerinWriter.nativeUnplug(n); BannerinWriter.nativeRelease(n) }
    }

    companion object {
        const val PLACES = 4
        private const val PORT = 7957
        private val folder get() = File(Paths.run, "pads").apply { if (isFile) delete(); mkdirs() }

        /** Sets up the four places and says how a game finds them. Before the game starts. */
        fun environment(): Map<String, String> {
            val at = folder.path
            val ready = (0 until PLACES).filter { BannerinWriter.nativePrepare(at, it) }
            for (p in ready) BannerinWriter.nativeSetSlotIdentity(p, 3, 0x045e, 0x028e, 0x0114, "xbox360", "Controller (XBOX 360 For Windows)")
            BannerinWriter.nativeSetSessionControl(1, 0, 0, 1, 0)
            BannerinWriter.nativeSetDInputMode(1, 1)
            BannerinWriter.nativeSetFfMode(1)
            return mapOf("FAKE_EVDEV_MEMFD_PATHS" to ready.joinToString(";") { "$it=$at/pad$it" }, "BANNERIN_XINPUT_RUMBLE_PORT" to "$PORT")
        }

        fun isPad(d: InputDevice?) = d != null && !d.isVirtual &&
            (d.sources and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD || d.sources and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK) &&
            d.motionRanges.any { it.axis == MotionEvent.AXIS_X && abs(it.min) > 0 }
    }

    private class State {
        var device: Int? = null
        var buttons = 0
        var keys = 0
        var hat = 0
        val axes = FloatArray(6)
        val triggers = Triggers()
        var vibrating = false
    }

    private val places = Array(PLACES) { State() }
    private val opened = BooleanArray(PLACES)
    /** The buttons on the screen; they play together with the first controller. */
    private var screen: PadState? = null

    private val mapped = keys?.let(::PadKeys)
    /** What a real controller does, less what is mapped; used again each time. */
    private val real = PadState()

    private fun open(n: Int) { if (!opened[n]) { opened[n] = true; way.open(n) } }
    private val socket = if (way !== Direct) null else runCatching { DatagramSocket(PORT, InetAddress.getByName("127.0.0.1")) }.getOrNull()

    init { if (socket != null) thread(name = "vibration", isDaemon = true) { listen(socket) } }

    private fun place(device: Int): Int {
        places.indexOfFirst { it.device == device }.let { if (it >= 0) return it }
        val free = places.indexOfFirst { p -> p.device.let { it == null || InputDevice.getDevice(it) == null } }
        if (free < 0) return -1
        places[free] = State().apply { this.device = device }
        open(free)
        publish(free)
        return free
    }

    // ---- aiming by moving the phone (Gyro.kt)

    private var gyro: Gyro? = null
    private val aim = AimButton()
    private var aiming = false
    /** The first controller's buttons and triggers as the game last got them. */
    private var pressed = 0
    private val squeezed = FloatArray(2)
    private var closed = false
    private var aimedFor = 0f
    private var fastest = 0f
    private val owed = FloatArray(2)

    /**
     * Asked again and again while a game is played: [on] when it gets input right now. [mouse] moves the
     * game's pointer by whole steps; without it, a game that is streamed, the right stick has to do.
     */
    @Synchronized fun gyro(on: Boolean, rotation: Int, mouse: ((Int, Int) -> Unit)? = null) {
        if (closed) return
        lost()
        val how = Handling.now
        this.mouse = mouse.takeIf { how.gyro == "mouse" }
        if (!on || how.gyro == "off") { still(); return }
        val g = gyro ?: Gyro(context) { t, dt -> moved(t, dt) }.also { new -> gyro = new; trace?.last = { summary(new) } }
        g.rotation = rotation
        g.tilt.smooth = how.gyroSmooth / 1000f
        val was = g.running
        if (!g.start(places[0].device)) return
        if (!was) { if (g.source != told) { told = g.source; trace?.note("gyro: ${g.source}; ${Gyro.said()}") }; if (!opened[0]) { open(0); publish(0) } }
    }
    private var mouse: ((Int, Int) -> Unit)? = null

    /** A controller that is gone cannot let go of what it held any more. */
    private fun lost() { for ((n, p) in places.withIndex()) if (p.device?.let { InputDevice.getDevice(it) == null } == true) { places[n] = State(); publish(n) } }

    private var told: String? = null

    private var forced: Float? = null
    /** While a game is measured: the right stick stands at [x] and the button for aiming is held. Null lets go. */
    @Synchronized fun force(x: Float?) { if (closed || x == forced) return; forced = x; open(0); publish(0) }

    private fun still() {
        val g = gyro ?: return
        if (!g.running) return
        g.stop(); g.tilt.stop(); owed.fill(0f)
        if (aiming) { aiming = false; publish(0) }
    }

    @Synchronized private fun moved(t: Tilt, dt: Float) {
        // One that was on its way when it was stopped.
        if (closed || gyro?.running != true) return
        val held = aim.read(Handling.now.gyroButton, pressed, squeezed[0], squeezed[1])
        if (held) { aimedFor += dt; fastest = maxOf(fastest, kotlin.math.hypot(t.right, t.up)) }
        val send = mouse
        if (send != null) {
            if (!held) { owed.fill(0f); return }
            val how = Handling.now
            val steps = if (how.gyroSteps > 0) how.gyroSteps / 100f else Tilt.STEPS
            owed[0] += Tilt.steps(t.right, dt, how.gyroSpeed / 100f, steps)
            owed[1] -= Tilt.steps(if (how.gyroReversed) -t.up else t.up, dt, how.gyroSpeed / 100f, steps)
            val x = owed[0].toInt(); val y = owed[1].toInt()
            if (x != 0 || y != 0) { owed[0] -= x; owed[1] -= y; send(x, y) }
        } else if (held || aiming) { aiming = held; publish(0) }
    }

    private fun summary(g: Gyro) = String.format(java.util.Locale.US, "gyro: %d readings, aimed for %.0f s, fastest %.0f degrees a second, at rest %.3f %.3f %.3f; ", g.readings, aimedFor, Math.toDegrees(fastest.toDouble()), g.tilt.rest[0], g.tilt.rest[1], g.tilt.rest[2]) + Gyro.said()

    /** The state of the on-screen buttons; null when they are put away. */
    @Synchronized fun screen(s: PadState?) {
        if (s == null && screen == null) return
        screen = s
        open(0)
        publish(0)
    }

    /**
     * [first]: the first place counts as plugged in from the start, whoever plays on it later. Steam's client gives
     * a game its controller layout once, before the game is there; a controller that comes after that gets none.
     * Other games look for controllers only when they start (Ys X: Proud Nordics).
     */
    @Synchronized fun connect(first: Boolean = false) {
        for (id in InputDevice.getDeviceIds()) if (isPad(InputDevice.getDevice(id))) place(id)
        if (first) { open(0); publish(0) }
    }

    private fun publish(n: Int) {
        val p = places[n]
        val a = p.axes
        val t = screen.takeIf { n == 0 }
        for (at in 0..2 step 2) calm(a[at], a[at + 1]).let { real.axes[at] = it.first; real.axes[at + 1] = it.second }
        real.axes[4] = a[4]; real.axes[5] = a[5]
        real.buttons = p.buttons; real.cross = p.keys or p.hat
        // Aiming goes by what is held, whatever that does in the game.
        if (n == 0) { pressed = ordered(p.buttons or (t?.buttons ?: 0)); for (i in 0..1) squeezed[i] = maxOf(a[4 + i], t?.axes?.get(4 + i) ?: 0f) }
        // Measuring holds the button for aiming, and that may be a key.
        if (n == 0 && forced != null) when (Handling.now.gyroButton) { "l2" -> real.axes[4] = 1f; "r2" -> real.axes[5] = 1f; "l1" -> real.buttons = real.buttons or (1 shl 4); "r1" -> real.buttons = real.buttons or (1 shl 5) }
        val added = mapped?.apply(n, real) ?: 0
        // Of two sticks the one that is moved further counts.
        fun stick(at: Int) = (real.axes[at] to real.axes[at + 1]).let { own -> t?.let { it.axes[at] to it.axes[at + 1] }?.takeIf { kotlin.math.hypot(it.first, it.second) > kotlin.math.hypot(own.first, own.second) } ?: own }
        val (lx, ly) = stick(0)
        var (rx, ry) = stick(2)
        val given = ordered(real.buttons or (t?.buttons ?: 0)) or added
        val l2 = maxOf(real.axes[4], t?.axes?.get(4) ?: 0f)
        val r2 = maxOf(real.axes[5], t?.axes?.get(5) ?: 0f)
        val directions = real.cross or (t?.cross ?: 0)
        if (n == 0) gyro?.let { g ->
            val how = Handling.now
            if (aim.read(how.gyroButton, pressed, squeezed[0], squeezed[1]) && g.running && mouse == null) Tilt.stick(rx, ry, g.tilt.right, if (how.gyroReversed) -g.tilt.up else g.tilt.up, how.gyroSpeed / 100f, how.gyroSkip / 100f, (if (how.gyroTop > 0) how.gyroTop else Tilt.TOP).toFloat(), how.gyroCurve / 100f).let { rx = it.first; ry = it.second }
        }
        forced?.takeIf { n == 0 }?.let { x -> rx = x; ry = 0f }
        way.tell(n, given, lx, ly, rx, ry, l2, r2, directions)
        trace?.tell(n, android.os.SystemClock.elapsedRealtime(), given, lx, ly, rx, ry, l2, r2, directions)
    }

    /** A stick near its middle counts as let go; beyond that it still reaches everything. */
    private fun calm(x: Float, y: Float): Pair<Float, Float> {
        val zone = Handling.now.deadZone / 100f
        val far = kotlin.math.hypot(x, y)
        if (zone <= 0f) return x to y
        if (far <= zone) return 0f to 0f
        val k = ((far - zone) / (1f - zone)).coerceAtMost(1f) / far
        return x * k to y * k
    }

    private fun ordered(buttons: Int) = if (Handling.now.swapButtons) swapped(buttons) else buttons

    /** A with B and X with Y. */
    private fun swapped(b: Int) = (b and 0xf.inv()) or ((b and 0x5) shl 1) or ((b and 0xa) shr 1)

    @Synchronized fun key(e: KeyEvent): Boolean {
        val down = e.action == KeyEvent.ACTION_DOWN
        val bit = when (e.keyCode) {
            KeyEvent.KEYCODE_BUTTON_A -> 0
            KeyEvent.KEYCODE_BUTTON_B -> 1
            KeyEvent.KEYCODE_BUTTON_X -> 2
            KeyEvent.KEYCODE_BUTTON_Y -> 3
            KeyEvent.KEYCODE_BUTTON_L1 -> 4
            KeyEvent.KEYCODE_BUTTON_R1 -> 5
            KeyEvent.KEYCODE_BUTTON_SELECT -> 6
            KeyEvent.KEYCODE_BUTTON_START -> 7
            KeyEvent.KEYCODE_BUTTON_THUMBL -> 8
            KeyEvent.KEYCODE_BUTTON_THUMBR -> 9
            KeyEvent.KEYCODE_BUTTON_MODE -> 12
            else -> -1
        }
        val direction = when (e.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> 1
            KeyEvent.KEYCODE_DPAD_RIGHT -> 2
            KeyEvent.KEYCODE_DPAD_DOWN -> 4
            KeyEvent.KEYCODE_DPAD_LEFT -> 8
            else -> 0
        }
        val trigger = when (e.keyCode) { KeyEvent.KEYCODE_BUTTON_L2 -> 4; KeyEvent.KEYCODE_BUTTON_R2 -> 5; else -> -1 }
        if (bit < 0 && direction == 0 && trigger < 0) return false
        // Android says again and again that a button is held. The game knows; as a key a direction would stay pressed.
        if (e.repeatCount > 0) return true
        val n = place(e.deviceId)
        if (n < 0) return true
        val p = places[n]
        when {
            bit >= 0 -> p.buttons = if (down) p.buttons or (1 shl bit) else p.buttons and (1 shl bit).inv()
            direction != 0 -> p.keys = if (down) p.keys or direction else p.keys and direction.inv()
            else -> { p.triggers.key(trigger - 4, down); p.triggers.put(p.axes) }
        }
        publish(n)
        return true
    }

    @Synchronized fun motion(e: MotionEvent): Boolean {
        val n = place(e.deviceId)
        if (n < 0) return true
        val p = places[n]
        val device = e.device
        fun has(axis: Int) = device?.getMotionRange(axis) != null
        p.axes[0] = e.getAxisValue(MotionEvent.AXIS_X)
        p.axes[1] = e.getAxisValue(MotionEvent.AXIS_Y)
        p.axes[2] = e.getAxisValue(if (has(MotionEvent.AXIS_Z)) MotionEvent.AXIS_Z else MotionEvent.AXIS_RX)
        p.axes[3] = e.getAxisValue(if (has(MotionEvent.AXIS_RZ)) MotionEvent.AXIS_RZ else MotionEvent.AXIS_RY)
        p.triggers.axes(maxOf(e.getAxisValue(MotionEvent.AXIS_LTRIGGER), e.getAxisValue(MotionEvent.AXIS_BRAKE)), maxOf(e.getAxisValue(MotionEvent.AXIS_RTRIGGER), e.getAxisValue(MotionEvent.AXIS_GAS)))
        p.triggers.put(p.axes)
        val x = e.getAxisValue(MotionEvent.AXIS_HAT_X)
        val y = e.getAxisValue(MotionEvent.AXIS_HAT_Y)
        p.hat = (if (y < -0.5f) 1 else 0) or (if (x > 0.5f) 2 else 0) or (if (y > 0.5f) 4 else 0) or (if (x < -0.5f) 8 else 0)
        publish(n)
        return true
    }

    /** Lets go of everything, so that no button stays pressed while the menu is open. */
    @Synchronized fun release() {
        still()
        forced = null
        for ((n, p) in places.withIndex()) if (p.device != null) { if (p.vibrating) vibrate(n, 0, 0, 0); p.buttons = 0; p.keys = 0; p.hat = 0; p.axes.fill(0f); p.triggers.release(); publish(n) }
        mapped?.letGo()
    }

    @Synchronized fun close() {
        still()
        closed = true
        mapped?.close()
        socket?.close()
        for ((n, p) in places.withIndex()) { if (p.vibrating) vibrate(n, 0, 0, 0); way.close(n, opened[n]) }
    }

    // ---- vibration

    private fun listen(s: DatagramSocket) {
        val packet = DatagramPacket(ByteArray(64), 64)
        while (!s.isClosed) {
            if (runCatching { s.receive(packet) }.isFailure) return
            // Kind 14, "BXR1", place, strong, weak, milliseconds.
            if (packet.length < 12) continue
            val b = ByteBuffer.wrap(packet.data, 0, packet.length).order(ByteOrder.LITTLE_ENDIAN)
            if (b.get().toInt() != 14 || b.int != 0x31525842) continue
            val n = b.get().toInt() and 0xff
            if (n < PLACES) vibrate(n, b.short.toInt() and 0xffff, b.short.toInt() and 0xffff, b.short.toInt() and 0xffff)
        }
    }

    private fun effect(power: Int, ms: Int) = VibrationEffect.createOneShot(ms.coerceIn(20, 10_000).toLong(), (power / 257).coerceIn(1, 255))

    /** Both motors from 0 to 65535. */
    fun vibrate(n: Int, fullStrong: Int, fullWeak: Int, ms: Int) {
        val strong = fullStrong * Handling.now.vibration / 100
        val weak = fullWeak * Handling.now.vibration / 100
        val p = places[n]
        val device = p.device?.let { InputDevice.getDevice(it) }
        val stop = strong < 512 && weak < 512
        p.vibrating = !stop
        if (android.os.Build.VERSION.SDK_INT >= 31 && device != null && device.vibratorManager.vibratorIds.isNotEmpty()) {
            val m = device.vibratorManager
            val ids = m.vibratorIds
            when {
                stop -> m.cancel()
                // Two motors: the left one is the strong one.
                ids.size >= 2 -> m.vibrate(CombinedVibration.startParallel().apply {
                    if (strong >= 512) addVibrator(ids[0], effect(strong, ms))
                    if (weak >= 512) addVibrator(ids[1], effect(weak, ms))
                }.combine())
                else -> m.vibrate(CombinedVibration.createParallel(effect(maxOf(strong, weak), ms)))
            }
        } else {
            @Suppress("DEPRECATION") val v = context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            if (stop) v.cancel() else v.vibrate(effect(maxOf(strong, weak), ms))
        }
    }
}

/**
 * The two triggers of a controller. Some send how far they are pressed, some only that they are, and
 * some say they do the first and then do the second (Retroid's, by a setting of the device). So what
 * counts is what arrives: the presses, until a trigger has shown that it can do more.
 */
internal class Triggers {
    private val now = FloatArray(2)
    private var fine = false

    fun axes(left: Float, right: Float) {
        if (!fine && maxOf(left, right) < 0.02f) return
        fine = true
        now[0] = left; now[1] = right
    }

    fun key(which: Int, down: Boolean) { if (!fine) now[which] = if (down) 1f else 0f }
    fun release() = now.fill(0f)
    fun put(into: FloatArray) { into[4] = now[0]; into[5] = now[1] }
}
