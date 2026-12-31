package com.directgames.core

import com.K1rAQu.Machlator.MachlatorJni
import java.io.File

/**
 * How fast translated code of Intel Macs is on a phone, against the phone's own (Machlator's speed test), for whoever works on it:
 * CLASSPATH=app.apk app_process / com.directgames.core.MacSpeed FOLDER_OF_THE_ENGINE ORDER     (0 = compatibility, 1 = speed)
 * Each line: task, nanoseconds of the phone's own code, of translated code, and 1 when both came to the same.
 */
object MacSpeed {
    @JvmStatic fun main(a: Array<String>) {
        val engine = File(a[0])
        MachlatorJni.load(engine, true)
        println(MachlatorJni.nativeSpeedTest(File(engine, "x86/speed_intel").path, a[1].toInt()))
        System.out.flush()
        Runtime.getRuntime().halt(0)
    }
}
