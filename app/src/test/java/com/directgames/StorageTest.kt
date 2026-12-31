package com.directgames

import com.directgames.core.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipFile

/** What the app keeps, clears and moves on the phone's storage. */
class StorageTest {
    @get:Rule val temp = TemporaryFolder()

    private fun put(dir: File, path: String, text: String = path) = File(dir, path).apply { parentFile!!.mkdirs(); writeText(text) }
    private fun link(at: File, to: File) { at.parentFile!!.mkdirs(); Files.createSymbolicLink(at.toPath(), to.toPath()) }
    /** Something of the user's outside, which nothing here may touch. */
    private val dear by lazy { temp.newFolder("sdcard").also { put(it, "photos/dear.jpg", "dear") } }
    private fun safe() = assertEquals("dear", File(dear, "photos/dear.jpg").readText())

    // ---- backups of saves

    private val stay = listOf(
        // A folder called cache, logs or tools may hold saves; so may files called .log.
        "users/x/Documents/My Games/Game/Cache/slot1.sav", "users/x/AppData/Local/Game/Saved/SaveGames/slot.sav", "users/x/AppData/Local/Game/Saved/Logs/journey.log", "users/x/Saved Games/Diary/logs/day1.log",
        "users/x/Documents/My Games/Rocket League/TAGame/SaveData/DBE_Production/a.save", "users/x/Documents/My Games/Rocket League/TAGame/Cache/b.save", "users/x/Documents/My Games/Rocket League/TAGame/Config/TASystemSettings.ini",
        "users/x/Documents/Rockstar Games/GTA V/Profiles/F00/SGTA50000", "users/x/Documents/Rockstar Games/Social Club/Titles/GTA V/metadata.dat", "users/x/AppData/Local/Rockstar Games/Social Club/settings.dat", "users/x/AppData/Local/Rockstar Games/GTA V/Overlay/save.dat",
        "users/x/AppData/LocalLow/VRChat/VRChat/LocalPlayerModerations/a.vrcset", "users/x/AppData/LocalLow/VRChat/VRChat/config.json", "users/x/AppData/LocalLow/Studio/Game/Tools/tools.sav", "users/x/AppData/LocalLow/Studio/Game/Player.log.sav", "users/x/AppData/LocalLow/Studio/Game/WebCache/save.dat",
        "users/x/Pictures/VRChat/2026-12/shot.png", "ProgramData/Trackmania/config.json", "ProgramData/Game/Cache/save.dat", "users/x/Documents/Trackmania/Tracks/Cache/mine.Map.Gbx",
    )
    private val away = listOf(
        "users/x/AppData/LocalLow/VRChat/VRChat/Cache-WindowsPlayer/848B/data", "users/x/AppData/LocalLow/VRChat/VRChat/TextureDiskCache-WindowsPlayer/FB/data", "users/x/AppData/LocalLow/VRChat/VRChat/Tools/yt-dlp.exe", "users/x/AppData/LocalLow/Studio/Game/Player.log", "users/x/AppData/LocalLow/Studio/Game/Player-prev.log",
        "users/x/AppData/Local/Rockstar Games/Social Club/Overlay/Renderer/libcef.dll", "users/x/AppData/Local/Rockstar Games/Social Club/Instance 452/Overlay/a", "users/x/Documents/My Games/Rocket League/TAGame/Cache/WebCache/a.jpg", "users/x/Documents/My Games/Rocket League/TAGame/Logs/Launch.log",
        "users/x/AppData/Roaming/EasyAntiCheat/12/34/anticheatlauncher.log", "ProgramData/Trackmania/Cache/6C.jpg",
    )

    @Test fun `only what comes again by itself is left out of the saves`() {
        val c = temp.newFolder("drive_c")
        for (n in stay + away) put(c, n)
        // In the folder the user has named himself everything counts.
        val own = temp.newFolder("own"); put(own, "Logs/a.log"); put(own, "Player.log"); put(own, "WebCache/x")
        link(File(c, "users/x/Desktop/out"), dear)
        assertEquals((stay.map { "windows/$it" } + listOf("game/Logs/a.log", "game/Player.log", "game/WebCache/x")).toSortedSet(), Saves.files(c, own).keys.toSortedSet())
        for (n in away) assertTrue(n, Saves.comesAgain("windows/$n"))
        // They come along when a game changes its Wine.
        val (from, to) = temp.newFolder("g", "a") to temp.newFolder("g2", "b")
        for (n in stay) put(from, "drive_c/$n", n)
        Saves.move(from, to)
        for (n in stay) assertEquals(n, File(to, "drive_c/$n").readText())
        safe()
    }

    private fun zip(dir: File, name: String, day: Long, vararg names: String, comment: String = "m"): File {
        val c = temp.newFolder()
        val f = File(dir.apply { mkdirs() }, "$name.zip")
        Saves.write(names.associate { "windows/$it" to put(c, it, it.repeat(3)).apply { setLastModified(1_600_000_000_000) } }, comment, f)
        f.setLastModified(1_700_000_000_000 + day * 86_400_000)
        return f
    }

    @Test fun `of the automatic backups the newest two stay, of those made by hand all`() {
        val dir = temp.newFolder("saves")
        for (i in 1L..5) zip(dir, "2026-01-0$i auto", i, stay[0])
        for (i in 1L..4) zip(dir, "2026-01-0$i", i, stay[0])
        put(dir, "note auto.txt"); File(dir, "folder auto.zip").mkdirs()
        val held = File(dir, "2026-01-01 auto.zip").path
        link(File(dir, "photos auto"), dear)
        Saves.thin(dir, 2, setOf(held))
        assertEquals(setOf("2026-01-05 auto.zip", "2026-01-04 auto.zip", "2026-01-01 auto.zip", "2026-01-01.zip", "2026-01-02.zip", "2026-01-03.zip", "2026-01-04.zip", "note auto.txt", "folder auto.zip", "photos auto"), dir.list()!!.toSet())
        safe()
    }

    @Test fun `a backup that cannot be read does not count`() {
        val dir = temp.newFolder("saves")
        for (i in 1L..3) zip(dir, "$i auto", i, stay[0])
        put(dir, "4 auto.zip", "half").setLastModified(1_800_000_000_000)
        Saves.thin(dir, 2, emptySet())
        assertEquals(setOf("2 auto.zip", "3 auto.zip", "4 auto.zip"), dir.list()!!.toSet())
        // With fewer good ones than are to stay nothing goes.
        File(dir, "3 auto.zip").writeText("broken"); File(dir, "3 auto.zip").setLastModified(1_790_000_000_000)
        Saves.thin(dir, 2, emptySet())
        assertEquals(3, dir.list()!!.size)
    }

    @Test fun `an old backup gets smaller and keeps every save`() {
        val dir = temp.newFolder("saves")
        val c = temp.newFolder()
        val big = put(c, away[0]).apply { writeBytes(java.util.Random(1).let { r -> ByteArray(3 shl 20).also(r::nextBytes) }) }
        val f = File(dir, "1 auto.zip")
        Saves.write(stay.associate { "windows/$it" to put(c, it) } + ("windows/" + away[0] to big), "mark", f)
        f.setLastModified(1_700_000_000_000)
        Saves.slim(f)
        assertTrue(f.length() < 100_000); assertEquals(1_700_000_000_000, f.lastModified()); assertEquals(1, dir.list()!!.size)
        ZipFile(f).use { z -> assertEquals("mark", z.comment); assertEquals(stay.size, z.size()); for (n in stay) assertEquals(n, z.getInputStream(z.getEntry("windows/$n")).reader().readText()) }
        // One with little to gain is not touched, nor one that is broken.
        val small = zip(dir, "2 auto", 2, stay[0], away[1]); val was = small.readBytes(); Saves.slim(small); assertArrayEquals(was, small.readBytes())
        val bad = put(dir, "3 auto.zip", "x"); assertTrue(runCatching { Saves.slim(bad) }.isFailure); assertEquals("x", bad.readText())
    }

    // ---- moving a game

    private class Trip(val from: File, val to: File) {
        var named = false; var says: String? = null; var bytes = 0L to 0L
        fun go(exe: String? = "bin/Game.exe", free: Long = Long.MAX_VALUE, on: Trip.() -> Boolean = { true }, enter: Trip.() -> Boolean = { named = true; true }) =
            runCatching { Move.carry(from, to, exe, { free }, 4096, { on() }, { d, all -> bytes = d to all }, { says = it }) { enter() } }
        /** The old copy is whole, and of the new one there is nothing. */
        fun nothing(files: Map<String, String>) { assertFalse(named); assertEquals(emptyList<String>(), to.parentFile!!.list()!!.toList()); assertEquals(files, all(from)) }
        companion object { fun all(d: File) = d.walkTopDown().onEnter { !Files.isSymbolicLink(it.toPath()) }.filter { it.isFile && !Files.isSymbolicLink(it.toPath()) }.associate { it.relativeTo(d).path to it.readText() } }
    }

    private fun trip(name: String = "Game: a story"): Trip {
        val from = File(temp.newFolder(), "DirectGames/Games/$name")
        put(from, "bin/Game.exe", "MZ" + "x".repeat(300_000)); put(from, ".directgames.json", "{}"); put(from, "data/pack.bin", "p".repeat(3_000_000)); put(from, "data/empty", ""); File(from, "saves/none").mkdirs()
        File(from, "data/pack.bin").setLastModified(1_600_000_000_000)
        return Trip(from, File(File(temp.newFolder(), "DirectGames/Games").apply { mkdirs() }, name))
    }

    @Test fun `a game goes to another storage with all its files`() {
        val t = trip()
        val was = Trip.all(t.from)
        // While it is copied it has another name, and the old one stays until the library has been told.
        var seen = false
        assertTrue(t.go(on = { if (to.parentFile!!.list()!!.toList() == listOf(to.name + ".moving")) seen = true; true }) { assertEquals(was, Trip.all(from)); assertTrue(File(to, "bin/Game.exe").isFile); named = true; true }.isSuccess)
        assertTrue(seen && t.named)
        assertEquals(was, Trip.all(t.to)); assertEquals(was, Trip.all(t.from))
        assertTrue(File(t.to, "saves/none").isDirectory); assertEquals(1_600_000_000_000, File(t.to, "data/pack.bin").lastModified())
        assertEquals("Checking files", t.says); assertEquals(t.bytes.second, t.bytes.first); assertEquals(3_300_004L, t.bytes.second)
        assertEquals(listOf(t.to.name), t.to.parentFile!!.list()!!.toList())
    }

    @Test fun `a move that is stopped or fails leaves the game where it was`() {
        for (at in listOf(1, 2, 4, 6, 8)) { var n = 0; val t = trip(); val was = Trip.all(t.from); assertTrue("$at", t.go(on = { ++n < at }).exceptionOrNull() is com.directgames.stores.Stopped); t.nothing(was) }
        trip().let { t -> val was = Trip.all(t.from); assertEquals("Not enough space", t.go(free = 3_400_000).exceptionOrNull()!!.message); t.nothing(was) }
        // The library does not take it.
        trip().let { t -> val was = Trip.all(t.from); assertTrue(t.go { false }.isFailure); t.nothing(was) }
        // A file that changes meanwhile.
        trip().let { t -> var n = 0; assertTrue(t.go(on = { if (++n == 6) File(from, "late.txt").writeText("x"); true }).isFailure); t.nothing(Trip.all(t.from)) }
        // What is already there is somebody's.
        trip().let { t -> put(t.to, "mine.txt", "mine"); assertTrue(t.go().isFailure); assertEquals("mine", File(t.to, "mine.txt").readText()); assertEquals(1, t.to.parentFile!!.list()!!.size) }
    }

    @Test fun `a copy that differs is found`() {
        val t = trip(); val tree = Move.look(t.from)
        val copy = temp.newFolder("copy"); t.from.copyRecursively(copy, overwrite = true)
        fun same() = runCatching { Move.compare(t.from, copy, tree, "bin/Game.exe") { true } }.isSuccess
        assertTrue(same())
        fun with(name: String, at: Int, ok: Boolean) { val f = File(copy, name); val b = f.readBytes(); f.writeBytes(b.copyOf().also { it[at] = 1 }); assertEquals("$name $at", ok, same()); f.writeBytes(b) }
        // The program throughout, the others at three places.
        for (at in listOf(0, 100_000, 300_001)) with("bin/Game.exe", at, false)
        for (at in listOf(0, 1_500_000, 2_999_999)) with("data/pack.bin", at, false)
        with("data/pack.bin", 700_000, true)
        File(copy, "more").writeText(""); assertFalse(same()); File(copy, "more").delete(); File(copy, "data/empty").delete(); assertFalse(same())
    }

    @Test fun `a move never follows a link`() {
        val t = trip()
        link(File(t.from, "out"), dear); link(File(t.from, "data/gone"), File("/nowhere"))
        Files.createSymbolicLink(File(t.from, "own").toPath(), File("data/pack.bin").toPath())
        assertTrue(t.go().isSuccess)
        assertEquals(dear.path, Files.readSymbolicLink(File(t.to, "out").toPath()).toString()); assertEquals("data/pack.bin", Files.readSymbolicLink(File(t.to, "own").toPath()).toString())
        assertFalse("only the game's own", t.bytes.second > 3_300_004)
        // The old copy goes, with its links and not with what they lead to.
        Wipe.folder(t.from, t.from.parentFile!!); assertFalse(t.from.exists()); safe()
        // Stopped, the new one goes the same way.
        val s = trip(); link(File(s.from, "out"), dear); var n = 0
        assertTrue(s.go(on = { ++n < 5 }).isFailure); assertEquals(0, s.to.parentFile!!.list()!!.size); safe()
        // A link to the game's own old place would lead nowhere afterwards.
        val o = trip(); link(File(o.from, "self"), File(o.from, "data")); val was = Trip.all(o.from)
        assertTrue(o.go().isFailure); o.nothing(was)
    }

    @Test fun `after an interruption one whole game is left`() {
        fun games(): Pair<File, File> = trip().let { t -> link(File(t.from, "out"), dear); put(t.to, "bin/Game.exe"); link(File(t.to, "out"), dear); put(File(t.to.path + ".moving"), "half"); link(File(t.to.path + ".moving/out"), dear); t.from to t.to }
        val wiped = ArrayList<File>()
        fun tidy(from: File, to: File, old: Boolean, new: Boolean) = Move.tidy(from, to, old, new) { wiped += it }
        // Before the library was told: the new one goes, if it is one of a move.
        games().let { (a, b) -> File(b, Move.MARK).writeText(""); assertTrue(tidy(a, b, true, false)); assertTrue(File(a, "bin/Game.exe").isFile); assertEquals(0, b.parentFile!!.list()!!.size) }
        games().let { (a, b) -> assertTrue(tidy(a, b, true, false)); assertTrue(File(a, "bin/Game.exe").isFile); assertEquals(listOf(b.name), b.parentFile!!.list()!!.toList()) }
        assertEquals(emptyList<File>(), wiped)
        // After it: the old one goes.
        games().let { (a, b) -> File(b, Move.MARK).writeText(""); assertTrue(tidy(a, b, false, true)); assertEquals(listOf(a), wiped); assertTrue(File(b, "bin/Game.exe").isFile && !File(b, Move.MARK).exists()) }
        // Nothing known: both stay.
        wiped.clear()
        games().let { (a, b) -> File(b, Move.MARK).writeText(""); assertFalse(tidy(a, b, false, false)); assertTrue(File(a, "bin/Game.exe").isFile && File(b, "bin/Game.exe").isFile) }
        assertEquals(emptyList<File>(), wiped); safe()
    }

    @Test fun `the library names the new place everywhere`() {
        val from = File("/storage/emulated/0/DirectGames/Games/DOOM"); val to = File("/storage/AAAA-BBBB/DirectGames/Games/DOOM")
        val g = GameEntry("g", "DOOM", "$from/bin/doom.exe", """-mod "Z:\storage\emulated\0\DirectGames\Games\DOOM\mods" -x $from Eternal/a""", saveFolder = "$from/base/savegame", variables = "A=$from\nB=$from/x\nC=${from}2", clip = "https://x.y/z",
            origin = com.directgames.stores.Origin(com.directgames.stores.StoreId.STEAM, "1", options = mapOf("place" to from.path, "start" to "lite")))
        val m = Move.moved(g, from, to)
        assertEquals("$to/bin/doom.exe", m.exe); assertEquals("$to/base/savegame", m.saveFolder); assertEquals(mapOf("place" to to.path, "start" to "lite"), m.origin!!.options)
        assertEquals("""-mod "Z:\storage\AAAA-BBBB\DirectGames\Games\DOOM\mods" -x $from Eternal/a""", m.arguments)
        assertEquals("A=$to\nB=$to/x\nC=${from}2", m.variables); assertEquals("https://x.y/z", m.clip)
        // Saves elsewhere stay there, and a game of a longer name is another one.
        assertEquals("$from Eternal/s", Move.moved(g.copy(saveFolder = "$from Eternal/s"), from, to).saveFolder)
        assertEquals("a name of the drive", "G:\\DOOM\\bin\\doom.exe", Drives.path(File(m.exe), listOf(Drives.Drive('g', "", to.parentFile!!))))
        assertEquals(Drives.path(File(g.exe), listOf(Drives.Drive('g', "", from.parentFile!!))), Drives.path(File(m.exe), listOf(Drives.Drive('g', "", to.parentFile!!))))
    }

    // ---- what takes how much

    @Test fun `sizes are counted and code is cleared without leaving the folder`() {
        val home = temp.newFolder("files"); val g = File(home, "games/g1")
        put(g, "cache/code-FEX/a", "12345"); put(g, "cache/driver-x/b", "123"); link(File(g, "cache/out"), dear); put(g, "windows/user.reg", "1234"); link(File(g, "windows/dosdevices/z:"), dear)
        assertEquals(8, Details.bytes(File(g, "cache"))); assertEquals(12, Details.bytes(g))
        Space.clear(File(g, "cache"), home)
        assertFalse(File(g, "cache").exists()); assertEquals(4, Details.bytes(g)); assertTrue(File(g, "windows/user.reg").isFile); safe()
        val places = listOf(File("/storage/emulated/0"), File("/storage/AAAA-BBBB"))
        assertEquals(places[1], Space.on("/storage/AAAA-BBBB/a/b.exe", places) { it }); assertEquals(null, Space.on("/storage/AAAA-BBBB2/b.exe", places) { it })
    }
}
