package com.directgames

import com.directgames.core.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** The driver and the anti-cheat package we recommend, from the list online. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class RecommendedTest {
    private val ours = "https://github.com/The412Banner/Banners-Turnip/releases/download/"
    private val snapdragon = Phone("Adreno (TM) 830")

    @Before fun clean() {
        Paths.init(RuntimeEnvironment.getApplication().apply { applicationInfo.nativeLibraryDir = "/tmp" })
        Wipe.folder(Paths.components)
        part("Banners A", """{"name":"Banners A","ours":true}""")
    }

    private fun elf(mark: Int) = ByteArray(64).also { it[0] = 0x7f; it[1] = 'E'.code.toByte(); it[4] = 2; it[18] = 183.toByte(); it[40] = mark.toByte() }
    private fun part(name: String, info: String) = File(Paths.components, "driver/" + name.replace(' ', '-')).apply { mkdirs(); File(this, "part.json").writeText(info); File(this, "libvulkan_freedreno.so").writeBytes(elf(0)) }
    private fun zip(mark: Int) = ByteArrayOutputStream().also { o -> ZipOutputStream(o).use { z -> z.putNextEntry(ZipEntry("libvulkan_freedreno.so")); z.write(elf(mark)); z.closeEntry(); z.putNextEntry(ZipEntry("meta.json")); z.write("""{"name":"x","libraryName":"libvulkan_freedreno.so"}""".toByteArray()); z.closeEntry() } }.toByteArray()
    private fun sum(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    private fun entry(name: String, file: ByteArray, app: Int = 45, url: String = ours + "x/$name.zip") = JSONObject().put("name", name).put("app", app).put("url", url).put("bytes", file.size).put("sha256", sum(file))
    private fun take(o: JSONObject, file: ByteArray?, app: Int = 45) = Recommended.take(o.toString(), app) { (file ?: throw IOException("nothing is to be fetched")).inputStream() }
    private fun used() = Components.recommended(PartType.DRIVER, snapdragon)?.name

    @Test fun `a new driver comes by itself and goes again`() {
        assertEquals("Banners A", used())
        val b = zip(1); take(JSONObject().put("driver", entry("Banners B", b)), b)
        assertEquals("Banners B", used())
        // Known already: nothing is fetched.
        take(JSONObject().put("driver", entry("Banners B", b)), null); assertEquals("Banners B", used())
        // A later one; the one before stays as the way back, an older one does not.
        val c = zip(2); take(JSONObject().put("driver", entry("Banners C", c)), c); assertEquals("Banners C", used())
        val d = zip(3); take(JSONObject().put("driver", entry("Banners D", d)), d); assertEquals("Banners D", used())
        assertEquals(setOf("Banners A", "Banners C", "Banners D"), Components.list(PartType.DRIVER).map { it.name }.toSet())
        take(JSONObject().put("driver", entry("Banners C", c)), null); assertEquals("Banners C", used())
        // The list names the app's own again, or nothing.
        take(JSONObject().put("driver", entry("Banners A", c)), null); assertEquals("Banners A", used())
        take(JSONObject(), null); assertEquals("Banners A", used())
        // Another choice of the user counts more.
        take(JSONObject().put("driver", entry("Banners D", d)), d)
        assertEquals("Banners A", Components.chosen(PartType.DRIVER, "Banners A", phoneDriver = false)?.name)
    }

    @Test fun `only whole files of ours for this version of the app are taken`() {
        val b = zip(1)
        fun refused(o: JSONObject) { take(JSONObject().put("driver", o), null); assertEquals("Banners A", used()) }
        refused(entry("Banners B", b, app = 46)); refused(entry("Banners B", b, url = "https://example.com/b.zip")); refused(entry("Banners B", b, url = "http://github.com/The412Banner/b.zip"))
        refused(entry("Banners B", b, url = "https://github.com/The412Banner/../other/b.zip")); refused(entry("Banners B", b).put("sha256", "12")); refused(entry(" ", b))
        // Damaged on the way: the driver that was there stays.
        for (bad in listOf(b.copyOf(b.size - 1), b.copyOf().also { it[50] = 9 }, b + b)) {
            assertThrows(IOException::class.java) { take(JSONObject().put("driver", entry("Banners B", b)), bad) }
            assertEquals("Banners A", used())
        }
        assertFalse(File(Paths.files, "recommended.part").exists())
        // The files are gone although the list says otherwise.
        take(JSONObject().put("driver", entry("Banners B", b)), b); File(Paths.components, "driver/Banners-B/libvulkan_freedreno.so").delete(); assertEquals("Banners A", used())
        // A new version of the app begins with its own.
        Recommended.forget(); assertNull(Recommended.driver)
    }

    @Test fun `the Linux driver alone`() {
        val b = zip(1); val c = zip(2)
        fun list(name: String, file: ByteArray, app: Int = 45) = JSONObject().put("linuxDriver", entry(name, file, app))
        val own = EasyAntiCheat.driver; assertNull(Recommended.linuxFile())
        // The list alone fetches nothing; that happens before a game that needs it.
        take(list("L1", b), null); assertEquals("L1", Recommended.linuxDriver?.name); assertNull(Recommended.linuxFile()); assertEquals(own, EasyAntiCheat.driver)
        assertThrows(IOException::class.java) { Recommended.bringLinuxDriver { b.copyOf(b.size - 1).inputStream() } }; assertNull(Recommended.linuxFile())
        Recommended.bringLinuxDriver { b.inputStream() }
        assertArrayEquals(elf(1), Recommended.linuxFile()!!.readBytes()); assertEquals("L1", EasyAntiCheat.driver); assertFalse(File(Paths.components, "linux-driver/new").exists())
        Recommended.bringLinuxDriver { throw IOException("it is here") }
        // The next one, and back without fetching again.
        take(list("L2", c), null); Recommended.bringLinuxDriver { c.inputStream() }; assertArrayEquals(elf(2), Recommended.linuxFile()!!.readBytes())
        take(list("L1", b), null); Recommended.bringLinuxDriver { throw IOException("it is here") }; assertArrayEquals(elf(1), Recommended.linuxFile()!!.readBytes())
        // Not for this version, or none any more: that of the package.
        take(list("L3", c, 46), null); assertNull(Recommended.linuxDriver); assertEquals(own, EasyAntiCheat.driver)
        take(list("L1", b), null); take(JSONObject(), null); assertNull(Recommended.linuxFile())
        // The phone's own drivers are not touched by it.
        assertEquals("Banners A", used())
    }

    @Test fun `another anti-cheat package`() {
        val own = EasyAntiCheat.VERSION; val b = zip(1)
        assertEquals(own, EasyAntiCheat.version)
        fun list(v: String, app: Int = 45) = JSONObject().put("linux", entry(v, b, app))
        take(list("${own}9"), null); assertEquals("${own}9", EasyAntiCheat.version); assertEquals(sum(b), Recommended.linux?.sum)
        take(list("${own}9", 46), null); assertEquals(own, EasyAntiCheat.version)
        take(list(own), null); assertEquals(own, EasyAntiCheat.version); assertNull(Recommended.linux)
    }
}
