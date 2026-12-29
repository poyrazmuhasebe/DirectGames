package com.directgames

import com.directgames.retro.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Games for old consoles: how they are found, named and handed to their engines. */
class RetroTest {
    @get:Rule val temp = TemporaryFolder()
    private val text = File("src/main/text")

    @Test fun `every console has engines, a drawing and settings that exist`() {
        assertEquals(Consoles.all.size, Consoles.all.map { it.id }.toSet().size)
        for (c in Consoles.all) {
            assertTrue(c.id, c.cores.isNotEmpty()); for (k in c.cores) assertTrue("${c.id}: $k", k in Consoles.cores)
            assertTrue(c.id, File(text, "consoles/${c.id}.webp").length() > 200)
            assertTrue(c.id, c.pad.keys.all { it in c.cores })
        }
        for (k in Consoles.cores.values) {
            assertTrue(k.id, Consoles.all.any { k.id in it.cores })
            val (all, groups) = Setting.all(org.json.JSONObject(File(text, "engines/${k.id}.json").readText()))
            val by = all.associateBy { it.key }
            for (m in k.main) assertTrue("${k.id}: $m", m in by)
            for ((s, v) in k.start + k.strong) assertTrue("${k.id}: $s = $v", by[s]?.values?.any { it.first == v } == true)
            assertTrue(k.id, all.all { it.group.isEmpty() || it.group in groups })
        }
        // No folder name belongs to two consoles.
        val names = Consoles.all.flatMap { it.folders }; assertEquals(names.size, names.toSet().size)
    }

    @Test fun `folders are known by many names`() {
        for ((n, id) in listOf("ps2" to "ps2", "PlayStation 2" to "ps2", "Sony - PlayStation" to "psx", "SNES" to "snes", "Super Nintendo" to "snes", "Mega Drive" to "genesis", "Sega - Mega Drive - Genesis" to "genesis", "GBA roms" to "gba", "TurboGrafx-CD" to "pcenginecd", "wonderswancolor" to "wonderswan"))
            assertEquals(n, id, Consoles.named(n)?.id)
        assertNull(Consoles.named("Holiday pictures")); assertNull(Consoles.named("sega"))
    }

    @Test fun `names read as people write them`() {
        assertEquals("The Legend of Zelda: Link's Awakening", Titles.tidy("Legend of Zelda, The - Link's Awakening (USA, Europe) (Rev B)"))
        assertEquals("The Simpsons: Hit & Run", Titles.tidy("Simpsons, The - Hit & Run (USA)"))
        assertEquals("Mike Tyson's Punch-Out!!", Titles.tidy("Mike Tyson's Punch-Out!! (Japan, USA)"))
        assertEquals("Donkey Kong Country", Titles.tidy("Donkey Kong Country (U) (V1.2) [!]"))
        Titles.names = { File(text, "arcade.txt").readText() }
        assertEquals("Street Fighter II': Champion Edition", Titles.arcade("sf2ce")); assertEquals("nobody", Titles.arcade("nobody"))
    }

    @Test fun `discs and their parts become one game each`() {
        val d = temp.newFolder("psx")
        fun put(vararg n: String) = n.forEach { File(d, it).apply { parentFile!!.mkdirs(); writeText("x") } }
        put("Final Fantasy VII (USA) (Disc 1).chd", "Final Fantasy VII (USA) (Disc 2).chd", "Crash Bandicoot (USA).chd", "Tekken 3/Tekken 3 (Track 1).bin", "Tekken 3/Tekken 3 (Track 2).bin", "bios/scph5501.bin", "Half.chd.part", "readme.txt")
        File(d, "Tekken 3/Tekken 3.cue").writeText("FILE \"Tekken 3 (Track 1).bin\" BINARY\n  TRACK 01 MODE2/2352\nFILE \"Tekken 3 (Track 2).bin\" BINARY\n")
        val g = RetroGames.inOne(d, Consoles.of("psx")!!).associateBy { it.name }
        assertEquals(setOf("Final Fantasy VII", "Crash Bandicoot", "Tekken 3"), g.keys)
        assertEquals(2, g.getValue("Final Fantasy VII").discs.size); assertTrue(g.getValue("Tekken 3").file.endsWith(".cue"))
        val a = temp.newFolder("neogeo"); for (n in listOf("neogeo.zip", "mslug.zip")) File(a, n).writeText("x")
        assertEquals(1, RetroGames.inOne(a, Consoles.of("neogeo")!!).size)
        // The same game for two regions stays two.
        val n = temp.newFolder("nes"); for (x in listOf("Contra (USA).zip", "Contra (Japan).nes")) File(n, x).writeText("x")
        assertEquals(2, RetroGames.inOne(n, Consoles.of("nes")!!).size)
    }

    @Test fun `memory cards move out of the app once and stay`() {
        val inside = File(temp.newFolder("system"), "pcsx2/memcards").apply { mkdirs() }; val to = File(temp.newFolder("saves"), "memcards")
        File(inside, "Mcd001.ps2").writeText("mine")
        repeat(2) { RetroEngines.outside(inside, to) }
        assertTrue(java.nio.file.Files.isSymbolicLink(inside.toPath())); assertEquals("mine", File(to, "Mcd001.ps2").readText())
        File(inside, "Mcd001.ps2").writeText("newer"); assertEquals("newer", File(to, "Mcd001.ps2").readText())
        // A card that is outside already counts more than one inside.
        val again = File(temp.newFolder("again"), "memcards").apply { mkdirs() }; File(again, "Mcd001.ps2").writeText("empty")
        RetroEngines.outside(again, to); assertEquals("newer", File(again, "Mcd001.ps2").readText())
        assertEquals("empty", File(again.path + ".old", "Mcd001.ps2").readText())
    }

    @Test fun `the cover is the one of the same title and region`() {
        val all = listOf("Burnout 3 - Takedown (Japan).png", "Burnout 3 - Takedown (USA, Canada).png", "Burnout 3 - Takedown (USA) (Demo).png", "Burnout Legends (USA).png")
        assertEquals("Burnout 3 - Takedown (USA, Canada).png", RetroArt.best("Burnout 3 - Takedown (USA)", all))
        assertNull(RetroArt.best("Burnout 4 (USA)", all))
        assertEquals("SoulCalibur (USA).png", RetroArt.best("Soul Calibur (USA)", listOf("SoulCalibur (USA).png", "SoulCalibur II (USA).png")))
        assertEquals("Simpsons, The - Hit _ Run (USA)", RetroArt.safe("Simpsons, The - Hit & Run (USA)"))
    }

    @Test fun `buttons keep their place, and a GameCube's large A is the lower one`() {
        val usual = IntArray(RetroPad.OURS.size) { RetroPad.usual("snes", it) }
        assertEquals(1 shl Consoles.B or (1 shl Consoles.UP) or (1 shl Consoles.R2), RetroPad.mask(usual, 1, 1, false, true))
        assertEquals(Consoles.A, RetroPad.usual("gamecube", 0))
        assertEquals(usual.size, usual.toSet().size)
    }

    @Test fun `saves are kept, put back and deleted by game`() {
        val home = temp.newFolder("home"); RetroSaves.root = home
        try {
            fun put(at: String, text: String) = File(home, "Retro/$at").apply { parentFile!!.mkdirs(); writeText(text) }
            put("saves/ps2/memcards/Mcd001.ps2", "card"); put("states/ps2/Burnout 3 - Takedown (USA).1", "state"); put("states/ps2/Burnout 3 - Takedown (USA).1.jpg", "picture"); put("states/ps2/Burnout 3 - Takedown (USA).auto", "last")
            put("saves/arcade/fbneo/sf2ce.nv", "coins"); put("saves/gamecube/User/GC/SRAM.raw", "x"); put("saves/gamecube/User/Logs/dolphin.log", "x"); put("saves/3do/opera/per_game/Gex (USA, Europe).0.srm", "gex")
            assertEquals(listOf("ps2" to 1, "arcade" to 1, "3do" to 1), RetroSaves.consoles().map { it.first.id to it.second })
            val (card, game) = RetroSaves.all(Consoles.of("ps2")!!)
            assertTrue(card.shared); assertEquals("Burnout 3: Takedown", game.title); assertEquals(listOf("1", "auto"), game.slots.map { it.name }); assertEquals("Gex", RetroSaves.all(Consoles.of("3do")!!).single().title)
            // A backup, a change, and back again.
            val b = RetroSaves.backUp(card, automatic = true)!!
            assertNull(RetroSaves.backUp(card, automatic = true)); assertNull("states are not part of those", RetroSaves.backUp(game, automatic = true))
            val mcd = put("saves/ps2/memcards/Mcd001.ps2", "spoiled"); RetroSaves.restore(card, b.file)
            assertEquals("card", mcd.readText()); assertEquals("what was there is kept, too", 2, RetroSaves.list(card).size)
            // Deleting leaves a last backup, which stays listed and can come back.
            RetroSaves.delete(game); assertFalse(File(home, "Retro/states/ps2/Burnout 3 - Takedown (USA).1").exists()); assertEquals("card", mcd.readText())
            val gone = RetroSaves.listed(Consoles.of("ps2")!!).single { !it.shared }; assertEquals("Burnout 3: Takedown", gone.title)
            RetroSaves.restore(gone, RetroSaves.list(gone).single().file); assertEquals(setOf("1", "auto"), RetroSaves.again(gone).slots.map { it.name }.toSet()); assertTrue(RetroSaves.again(gone).slots[0].picture.isFile)
            // Nothing outside is written.
            val bad = temp.newFile("bad.zip"); java.util.zip.ZipOutputStream(bad.outputStream()).use { it.putNextEntry(java.util.zip.ZipEntry("saves/../../evil")); it.write(1) }
            assertThrows(Exception::class.java) { RetroSaves.restore(card, bad) }; assertEquals("card", mcd.readText()); assertFalse(File(home, "Retro/evil").exists())
        } finally { RetroSaves.root = null }
    }
}
