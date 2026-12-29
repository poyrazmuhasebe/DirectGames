package com.directgames

import com.K1rAQu.Machlator.SteamRuntimePackage
import com.directgames.core.GameFinder
import com.directgames.core.Mac
import com.directgames.core.Saves
import com.directgames.play.MacInput
import com.directgames.play.MacPad
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Games made for a Mac. */
class MacTest {
    @get:Rule val temp = TemporaryFolder()

    private fun program(vararg cpus: Int): ByteArray =
        if (cpus.size == 1) ByteBuffer.allocate(5000).order(ByteOrder.LITTLE_ENDIAN).putInt(0xFEEDFACF.toInt()).putInt(cpus[0]).putInt(0).putInt(2).array()
        else ByteBuffer.allocate(5000).putInt(0xCAFEBABE.toInt()).putInt(cpus.size).apply { for (c in cpus) putInt(c).putInt(0).putInt(4096).putInt(64).putInt(12) }.array()
    private val arm = 0x0100000C
    private val intel = 0x01000007

    private fun app(at: String, name: String, id: String, program: ByteArray): File = File(temp.root, at).apply {
        File(this, "Contents/MacOS").mkdirs()
        File(this, "Contents/MacOS/$name").writeBytes(program)
        File(this, "Contents/Info.plist").writeText("""<?xml version="1.0" encoding="UTF-8"?><plist version="1.0"><dict><key>CFBundleExecutable</key><string>$name</string><key>CFBundleIdentifier</key><string>$id</string><key>CFBundleName</key><string>${File(at).nameWithoutExtension}</string></dict></plist>""")
    }

    @Test fun `a Mac game is found and told from one that cannot run`() {
        val good = app("Games/Star Trail/Star Trail.app", "trail", "com.a.trail", program(arm, intel))
        app("Games/Star Trail/Crash Reporter.app", "crash", "com.a.crash", program(arm))
        app("Games/Old/Old.app", "old", "com.a.old", program(intel))
        File(temp.root, "Games/Pc").mkdirs(); File(temp.root, "Games/Pc/pc.exe").writeText("MZ")
        val all = Mac.find(File(temp.root, "Games")).associate { it.name to Mac.problem(it) }
        assertEquals(setOf("Star Trail", "Old"), all.keys)
        assertEquals("Made for Intel Macs only", all["Old"])
        // One picked by itself is that one alone, whatever lies beside it; also from a folder inside it.
        val older = app("Games/Star Trail/1.0/Star Trail.app", "trail", "com.a.trail", program(arm))
        assertEquals(2, Mac.find(File(temp.root, "Games/Star Trail")).size)
        for (f in listOf(good, File(good, "Contents"), File(good, "Contents/MacOS"))) assertEquals(listOf(File(good, "Contents/MacOS/trail")), Mac.find(f).map { it.executable })
        older.deleteRecursively()
        val b = Mac.main(File(temp.root, "Games/Star Trail"))!!
        assertEquals("com.a.trail", b.bundleId)
        assertEquals(good.path, Mac.bundle(b.executable!!)!!.path)
        assertTrue(Mac.runs(program(arm, intel)) && Mac.runs(program(arm)) && !Mac.runs(program(intel)) && !Mac.runs("MZ".toByteArray()))
        // What lies in an .app is never taken for a Windows game.
        File(good, "Contents/Resources").mkdirs(); File(good, "Contents/Resources/setup game.exe").writeText("MZ")
        assertEquals(listOf("pc.exe"), GameFinder.find(File(temp.root, "Games")).filter { !it.mac }.map { it.exe.name })
    }

    @Test fun `saves of a Mac game go out and come back`() {
        val home = temp.newFolder("home")
        fun put(path: String, text: String) = File(home, path).apply { parentFile!!.mkdirs(); writeText(text) }
        put("Library/Application Support/A/save.dat", "one"); put("Library/Preferences/com.a.plist", "p"); put("Library/Caches/A/big", "no"); put("Library/Logs/x.log", "no")
        val files = Saves.mac(home)
        assertEquals(setOf("mac/Library/Application Support/A/save.dat", "mac/Library/Preferences/com.a.plist"), files.keys)
        val zip = temp.newFile("b.zip")
        Saves.write(files, "mark", zip)
        put("Library/Application Support/A/save.dat", "changed"); put("Library/Application Support/A/later", "later")
        Saves.restore(zip, temp.newFolder("none"), null, home = home)
        assertEquals("one", File(home, "Library/Application Support/A/save.dat").readText())
        assertFalse(File(home, "Library/Application Support/A/later").exists())
        assertEquals("no", File(home, "Library/Caches/A/big").readText())
        // In a Windows game's place it has nothing to offer, and nothing is touched.
        val c = temp.newFolder("c"); File(c, "users/x/Documents").mkdirs(); File(c, "users/x/Documents/s").writeText("mine")
        Saves.restore(zip, c, null)
        assertEquals("mine", File(c, "users/x/Documents/s").readText())
    }

    @Test fun `keys and buttons are the Mac's`() {
        assertEquals(listOf(13, 0, 1, 2, 53, 49, 36, 56, 126, 124, 122, 111), listOf(0x11, 0x1e, 0x1f, 0x20, 0x01, 0x39, 0x1c, 0x2a, 0x148, 0x14d, 0x3b, 0x58).map(MacInput::code))
        assertNull(MacInput.code(0x7f))
        // A, Select, Start, L3 and up with left.
        assertEquals((1 shl 0) or (1 shl 13) or (1 shl 12) or (1 shl 6) or (1 shl 8) or (1 shl 10), MacPad.buttons((1 shl 0) or (1 shl 6) or (1 shl 7) or (1 shl 8), 1 or 8))
    }

    @Test fun `Valve's client is taken only when it is what Valve says`() {
        val sum = "a".repeat(64)
        fun list(file: String, sha: String) = """"linuxarm64" { "version" "1794536281" "bins_androidarm64_linuxarm64" { "file" "$file" "size" "18000000" "sha2" "$sha" } }"""
        assertEquals("https://client-update.steamstatic.com/bins.zip.1", SteamRuntimePackage.parse(list("bins.zip.1", sum))!!.url)
        assertNull(SteamRuntimePackage.parse(list("../x", sum)))
        assertNull(SteamRuntimePackage.parse(list("x.zip", "12")))
    }
}
