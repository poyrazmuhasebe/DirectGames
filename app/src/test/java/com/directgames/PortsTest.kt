// From DroidDeck (GPL-3.0, https://github.com/Droid-Deck/DroidDeck), as the code they test; at the end tests of our own.
package com.directgames

import com.directgames.ports.*
import com.directgames.stores.StoreId
import com.directgames.ui.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.io.StringReader
import java.util.zip.ZipFile

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class PortsTest {
    @get:Rule val tmp = TemporaryFolder()

    private val recompa = """
    {"schema_version":1,"ports":[
      {"id":"sonic-cd","name":"Sonic CD RSDKv3","game":"Sonic CD","original_platform":"pc","type":"decomp",
       "forks":[{"repo":"Rubberduckycooly/Sonic-CD-11-Decompilation","asset_pattern":"(?i)\\.apk$","downloads":900,
         "release":{"tag":"1.3.3","published_at":"2026-10-01T00:00:00Z","prerelease":false,
           "asset":{"name":"SonicCD.apk","url":"https://example.invalid/SonicCD.apk","size":10,"sha256":"AB"}},
         "package":"org.rems.soniccd","signer_sha256":"CC",
         "signers":[{"sha256":"DD","decision":"accept"},{"sha256":"EE","decision":"reject"}]}],
       "requirements":{"abi":["arm64-v8a"],"min_sdk":24},
       "assets":[{"id":"data","label":"Sonic CD Data.rsdk","accepted":[],"manual":true,
         "delivery":{"mode":"shared_folder","path":"RSDK/v3/","filename":"Data.rsdk"},
         "instructions_md":"Put `Data.rsdk` from **Steam** (store.steampowered.com/app/200940) in RSDK/v3."}],
       "art":{"cover":"https://example.invalid/c.png","screenshots":["https://example.invalid/s.jpg"]},
       "description":"Decomp.","downloads":900,"added_at":"2026-01-01T00:00:00Z"},
      {"id":"balatro","name":"Balatro Dual Screen","game":"Balatro","original_platform":"pc","type":"recomp",
       "forks":[{"repo":"a/balatro","asset_pattern":"(?i)\\.apk$","downloads":5,
         "release":{"tag":"v1","published_at":"2026-11-01T00:00:00Z","asset":{"name":"b.zip","url":"https://example.invalid/b.zip","size":1,"sha256":"aa"}},
         "package":"a.balatro","signer_sha256":"ff","zip_entry":"balatro.*\\.apk"},
         {"repo":"b/unreleased","asset_pattern":"x","downloads":0,"release":null}],
       "requirements":{"abi":["arm64-v8a"],"min_sdk":29,"vulkan":true},
       "assets":[{"id":"exe","label":"Balatro.exe","accepted":[],"zip_ok":true,"delivery":{"mode":"in_app_picker"},"instructions_md":""}],
       "description":"","downloads":5,"added_at":""},
      {"id":"zelda","name":"Zelda64","game":"Majora","original_platform":"n64","type":"recomp","forks":[],"requirements":{},"description":"","added_at":""}
    ]}
    """.trimIndent()

    private val buddyCatalog = """
    {"games":[
      {"id":"github:x/devilutionx","slug":"devx","title":"Diablo (DevilutionX)","console":"PC (Windows)","repo":"x/devilutionX",
       "repoUrl":"https://github.com/x/devilutionX","boxartUrl":"https://example.invalid/d.png","downloads":50,"listedAt":"2026-02-02",
       "latestVersion":"1.5","aka":null},
      {"id":"github:rubberduckycooly/sonic-cd-11-decompilation","slug":"scd","title":"Sonic CD","console":"PC (Windows)",
       "repo":"Rubberduckycooly/Sonic-CD-11-Decompilation","downloads":2000},
      {"id":"github:y/n64","slug":"n64","title":"N64 thing","console":"Nintendo 64","repo":"y/n64"}
    ]}
    """.trimIndent()

    private val buddyPlans = """
    {"plans":{
      "github:x/devilutionx":{"tag":"1.5","targets":{
        "linux":{"games":[{"game_title":"Diablo","build":{"method":"release","release_asset":"devx.tar.gz"},"game_files":[]}]},
        "android":{"games":[{"game_title":"Diablo","build":{"method":"release","release_asset":"devilutionx.apk","release_tag":"1.5.0",
          "package_id":"org.diasurgical.devilutionx","scanned":{"sha256":"BEEF"}},
          "game_files":[{"label":"DIABDAT.MPQ","description":"From GOG.","expected_filename":"DIABDAT.MPQ","how_provided":"folder",
            "push_to":"Android/data/org.diasurgical.devilutionx/files","expected_hashes":[{"algo":"md5","value":"x"}]}]}]}}},
      "github:rubberduckycooly/sonic-cd-11-decompilation":{"targets":{"android":{"games":[{"build":{"method":"release","release_asset":"s.apk"},"game_files":[]}]}}},
      "github:z/source":{"targets":{"android":{"games":[{"build":{"method":"source","release_asset":null},"game_files":[]}]}}}
    },"updatedAt":"x"}
    """.trimIndent()

    private fun ports(): List<PortCatalog.Port> {
        val plans = PortCatalog.androidPlans(StringReader(buddyPlans))
        return PortCatalog.merge(PortCatalog.fromRecompa(JSONObject(recompa), listOf("arm64-v8a")), PortCatalog.fromDecompBuddy(JSONObject(buddyCatalog), plans))
    }

    @Test fun recompaKeepsOnlyPcPortsWithAReleasedApk() {
        val list = PortCatalog.fromRecompa(JSONObject(recompa), listOf("arm64-v8a"))
        assertEquals(listOf("sonic-cd", "balatro"), list.map { it.id })
        val sonic = list[0]
        val apk = sonic.apks.single()
        assertEquals("org.rems.soniccd", apk.pkg)
        assertEquals(setOf("cc", "dd"), apk.signers)
        assertEquals("ab", apk.sha256)
        val need = sonic.needs.single()
        assertEquals(PortCatalog.Delivery.SHARED_FOLDER, need.delivery)
        assertEquals("RSDK/v3", need.path)
        assertEquals("Data.rsdk", need.fileName)
        assertEquals(setOf("200940"), sonic.steamAppIds)
        val balatro = list[1]
        assertEquals(1, balatro.apks.size)
        assertTrue(balatro.apks[0].zipEntry!!.containsMatchIn("balatro-1.apk"))
        assertTrue(balatro.vulkan)
        assertEquals(PortCatalog.Delivery.IN_APP_PICKER, balatro.needs.single().delivery)
        assertTrue(balatro.needs.single().zipOk)
    }

    @Test fun decompBuddyAddsAndroidReleasesRecompaLacks() {
        val all = ports()
        assertEquals(listOf("sonic-cd", "balatro", "db:devx"), all.map { it.id })
        val sonic = all[0]
        assertEquals(listOf("recompa", "decomp-buddy"), sonic.sources)
        assertEquals(2000, sonic.downloads)
        val diablo = all[2]
        val apk = diablo.apks.single()
        assertEquals("https://github.com/x/devilutionX/releases/download/1.5.0/devilutionx.apk", apk.url)
        assertEquals("org.diasurgical.devilutionx", apk.pkg)
        assertEquals("beef", apk.sha256)
        assertEquals("Diablo", diablo.game)
        val need = diablo.needs.single()
        assertEquals(PortCatalog.Delivery.SHARED_FOLDER, need.delivery)
        assertEquals("Android/data/org.diasurgical.devilutionx/files", need.path)
        assertEquals("DIABDAT.MPQ", need.fileName)
    }

    private val updates = """
    {"ports":[{"id":"ac2","name":"AC2","game":"Assassin's Creed II","original_platform":"pc","type":"recomp",
      "forks":[{"repo":"z/ac2","package":"ch.plum.ac2","signer_sha256":"NEW",
        "release":{"tag":"v0.7.0","published_at":"x",
          "asset":{"name":"ac2-x86_64.apk","url":"https://e.invalid/x86.apk","sha256":"x86sha","abis":["x86_64"]},
          "variants":[{"name":"ac2-arm64.apk","url":"https://e.invalid/arm.apk","sha256":"ARMSHA","abis":["arm64-v8a"]}]},
        "history":[{"tag":"v0.6.0","asset":{"name":"old.apk","url":"u","sha256":"OLDSHA"}}],
        "former_lines":[{"signer_sha256":"OLDKEY","package":"ch.plum.ac2","release":{"tag":"v0.1.8","asset":{"name":"a","url":"u","sha256":"FORMERSHA"}}}]},
        {"repo":"j/zipped","package":"j.z","signer_sha256":"aa","release":{"tag":"3.9","asset":{"name":"j.zip","url":"https://e.invalid/j.zip","sha256":"zipsha",
          "entry":{"path":"inner/j.apk","sha256":"ENTRYSHA"}}}}],
      "assets":[
        {"id":"a","label":"Game folder","delivery":{"mode":"in_app_picker"},
         "instructions_md":"Copy `main.pak` and the `properties` folder to `Android/data/io.x.pvz/files/`. Never `../bad`."},
        {"id":"b","label":"ZIP of REPO_Data","zip_ok":true,"delivery":{"mode":"in_app_picker"},"instructions_md":"Compress it into a `.zip` and pick it."}],
      "requirements":{"abi":["arm64-v8a"],"min_sdk":29},"description":"","added_at":""}]}
    """.trimIndent()

    @Test fun picksTheApkForThisCpuAndKnowsEveryReleasesHash() {
        val port = PortCatalog.fromRecompa(JSONObject(updates), listOf("arm64-v8a", "armeabi-v7a")).single()
        val apk = port.apks[0]
        assertEquals("https://e.invalid/arm.apk", apk.url)
        assertEquals("armsha", apk.sha256)
        assertEquals(mapOf("x86sha" to "v0.7.0", "armsha" to "v0.7.0", "oldsha" to "v0.6.0", "formersha" to "v0.1.8"), apk.knownTags)
        assertEquals("v0.6.0", PortApk.tagFor(apk, "OLDSHA", null))
        assertEquals("v0.6.0", PortApk.tagFor(apk, null, "0.6.0"))
        assertNull(PortApk.tagFor(apk, "nope", "9.9"))
        val zipped = port.apks[1]
        assertEquals("inner/j.apk", zipped.entryPath)
        assertEquals("entrysha", zipped.entrySha256)
    }

    @Test fun signersDecideWhetherAnInstallIsUpdated() {
        val port = PortCatalog.fromRecompa(JSONObject(updates), listOf("arm64-v8a")).single()
        val apk = port.apks[0]
        assertEquals(PortApk.Trust.OK, PortApk.trust(apk, port.apks, "ch.plum.ac2", listOf("new")))
        assertEquals(PortApk.Trust.OLD_KEY, PortApk.trust(null, port.apks, "ch.plum.ac2", listOf("oldkey")))
        assertEquals(PortApk.Trust.UNKNOWN_SIGNER, PortApk.trust(null, port.apks, "ch.plum.ac2", listOf("someone")))
        val unsigned = listOf(apk.copyAs("a/one", emptySet()), apk.copyAs("b/two", emptySet()))
        assertEquals(PortApk.Trust.UNVERIFIED, PortApk.trust(PortApk.owner(unsigned, listOf("x"), null, false), unsigned, "ch.plum.ac2", listOf("x")))
        assertEquals("b/two", PortApk.owner(unsigned, listOf("x"), "b/two", true)?.repo)
        val shared = listOf(apk.copyAs("a/one", setOf("k")), apk.copyAs("b/two", setOf("k")))
        assertEquals("b/two", PortApk.owner(shared, listOf("k"), "b/two", true)?.repo)
        assertEquals("a/one", PortApk.owner(shared, listOf("k"), null, false)?.repo)
    }

    private fun PortCatalog.Apk.copyAs(repo: String, signers: Set<String>) = PortCatalog.Apk(repo, label, url, fileName, size, sha256, tag, published, pkg, signers)

    @Test fun catalogPathsCannotLeaveTheStorageRoot() {
        assertNull(PortCatalog.safePath("../../data/data/com.droiddeck.launcher"))
        assertNull(PortCatalog.safePath("a/./b"))
        assertEquals("RSDK/v3", PortCatalog.safePath("RSDK/v3/"))
        assertNull(PortCatalog.safePath("/RSDK/v3/"))
        val root = tmp.newFolder("sd")
        val port = ports()[0]
        val bad = PortCatalog.DataNeed("x", "x", "", PortCatalog.Delivery.SHARED_FOLDER, "../escape", null, true)
        assertEquals(File(root, "Download/DirectGames/Sonic CD"), PortData.defaultTarget(port, bad, root))
        val src = tmp.newFolder("src2")
        File(tmp.root, "secret.txt").writeText("s")
        assertNull(PortMatch.locate(src, "../secret.txt"))
    }

    @Test fun aCopyReplacesOnlyFilesItDidNotAlreadyCopy() {
        val src = tmp.newFolder("ed1")
        File(src, "a.bin").writeText("AAAA")
        val target = File(tmp.newFolder("dst"), "game")
        val record = File(tmp.root, "record.json")
        PortData.copy(PortData.Plan(src, target, PortData.Shape.FOLDER, record = record))
        // Another edition: same name, size and modified time, different bytes, from another folder.
        val other = tmp.newFolder("ed2")
        File(other, "a.bin").writeText("BBBB")
        File(other, "a.bin").setLastModified(File(src, "a.bin").lastModified())
        PortData.copy(PortData.Plan(other, target, PortData.Shape.FOLDER, record = record))
        assertEquals("BBBB", File(target, "a.bin").readText())
        // The same source again is reused, not copied: its output is left as it is.
        File(target, "a.bin").setLastModified(1000)
        PortData.copy(PortData.Plan(other, target, PortData.Shape.FOLDER, record = record))
        assertEquals(1000L, File(target, "a.bin").lastModified())
        assertTrue(target.listFiles()!!.none { it.name.endsWith(".part") })
        File(target.parentFile, "keep.zip").writeText("old")
        File(target.parentFile, "keep.zip.part").writeText("mine")
        PortData.copy(PortData.Plan(src, File(target.parentFile, "keep.zip"), PortData.Shape.ZIP))
        assertEquals("mine", File(target.parentFile, "keep.zip.part").readText())
    }

    @Test fun aMoveEmptiesTheSourceButWhatItKeeps() {
        val src = tmp.newFolder("install")
        File(src, "Data/sub").mkdirs()
        File(src, "Data/sub/b.pak").writeText("BB")
        File(src, "a.bin").writeText("AAAA")
        File(src, ".droiddeck-store.json").writeText("{}")
        val target = File(tmp.newFolder("port"), "game")
        val plan = PortData.Plan(src, target, PortData.Shape.FOLDER, record = File(tmp.root, "mv.json"), move = true, keep = setOf(".droiddeck-store.json"))
        assertEquals(target, PortData.copy(plan))
        assertEquals("AAAA", File(target, "a.bin").readText())
        assertEquals("BB", File(target, "Data/sub/b.pak").readText())
        // The kept record stays for the store's uninstall; emptied folders go.
        assertEquals(listOf(".droiddeck-store.json"), src.list()!!.toList())
    }

    @Test fun aStoppedMoveFinishesWhenStartedAgain() {
        val src = tmp.newFolder("half")
        (1..3).forEach { File(src, "f$it.bin").writeText("x".repeat(it)) }
        val target = File(tmp.newFolder("to"), "game")
        val plan = PortData.Plan(src, target, PortData.Shape.FOLDER, record = File(tmp.root, "half.json"), move = true)
        var stop = false
        assertThrows(InterruptedException::class.java) { PortData.copy(plan, { stop }) { stop = true } }
        assertTrue(File(target, "f1.bin").isFile)
        assertFalse(File(src, "f1.bin").exists())
        PortData.copy(plan)
        assertEquals(listOf("f1.bin", "f2.bin", "f3.bin"), target.list()!!.sorted())
        assertFalse(src.exists())
        // Nothing left to take: the moved folder is the answer, not an error.
        assertEquals(target, PortData.copy(plan))
    }

    @Test fun movingAfterACopyTakesOnlyWhatWasCopied() {
        val src = tmp.newFolder("copied")
        File(src, "a.bin").writeText("AAAA")
        val target = File(tmp.newFolder("dest"), "game")
        val record = File(tmp.root, "c.json")
        PortData.copy(PortData.Plan(src, target, PortData.Shape.FOLDER, record = record))
        File(src, "b.bin").writeText("B")
        PortData.copy(PortData.Plan(src, target, PortData.Shape.FOLDER, record = record, move = true))
        assertEquals(listOf("a.bin", "b.bin"), target.list()!!.sorted())
        assertFalse(src.exists())
    }

    @Test fun aMoveIntoAZipTakesTheFilesOnlyOnceTheArchiveIsWhole() {
        val src = tmp.newFolder("zipme")
        File(src, "d").mkdirs()
        File(src, "d/x.txt").writeText("X")
        val zip = PortData.copy(PortData.Plan(src, File(tmp.newFolder("z"), "game"), PortData.Shape.ZIP, move = true))
        ZipFile(zip).use { assertEquals("X", it.getInputStream(it.getEntry("d/x.txt")).bufferedReader().readText()) }
        assertFalse(src.exists())
    }

    @Test fun aStoppedMoveOfNamedFilesFinishesWhenPlannedAgain() {
        val src = tmp.newFolder("pvzmove")
        File(src, "properties").mkdirs()
        File(src, "properties/a.xml").writeText("a")
        File(src, "main.pak").writeText("pak")
        File(src, "PlantsVsZombies.exe").writeText("exe")
        val port = PortCatalog.fromRecompa(JSONObject(updates), listOf("arm64-v8a")).single()
        val need = port.needs[0]
        val target = File(tmp.newFolder("pvzout"), "t")
        val names = listOf("main.pak", "properties")
        var stop = false
        assertThrows(InterruptedException::class.java) {
            PortData.copy(PortData.plan(port, need, src, target, PortData.Shape.FOLDER, names, move = true), { stop }) { stop = true }
        }
        assertFalse(File(src, "main.pak").exists())
        // main.pak is only in the target now; planning again still takes the rest, not the whole folder.
        PortData.copy(PortData.plan(port, need, src, target, PortData.Shape.FOLDER, names, move = true))
        assertEquals("a", File(target, "properties/a.xml").readText())
        assertFalse(File(target, "PlantsVsZombies.exe").exists())
        assertEquals(listOf("PlantsVsZombies.exe"), src.list()!!.toList())
    }

    @Test fun aMovedFileStaysTheResultWhenMovedAgain() {
        val src = tmp.newFolder("rsdk")
        File(src, "RSDK").mkdirs()
        File(src, "RSDK/Data.rsdk").writeText("data")
        val sonic = ports()[0]
        val target = File(tmp.newFolder("v3"), "RSDK/v3")
        assertEquals(File(target, "Data.rsdk"), PortData.copy(PortData.plan(sonic, sonic.needs[0], src, target, PortData.Shape.FOLDER, move = true)))
        assertEquals(File(target, "Data.rsdk"), PortData.copy(PortData.plan(sonic, sonic.needs[0], src, target, PortData.Shape.FOLDER, move = true)))
        assertEquals("data", File(target, "Data.rsdk").readText())
    }

    @Test fun aZipMoveRetriedKeepsTheArchiveItAlreadyMade() {
        val src = tmp.newFolder("zipretry")
        File(src, "a.txt").writeText("A")
        File(src, "b.txt").writeText("B")
        val out = File(tmp.newFolder("zr"), "game")
        val zip = PortData.copy(PortData.Plan(src, out, PortData.Shape.ZIP))
        // The archive was published and a.txt taken, then the clean-up stopped before b.txt.
        File(src, "a.txt").delete()
        PortData.copy(PortData.Plan(src, out, PortData.Shape.ZIP, move = true))
        ZipFile(zip).use { z -> assertEquals(setOf("a.txt", "b.txt"), z.entries().asSequence().map { it.name }.toSet()) }
        assertFalse(src.exists())
        // Moving again with nothing left keeps it too.
        PortData.copy(PortData.Plan(src, out, PortData.Shape.ZIP, move = true))
        ZipFile(zip).use { z -> assertEquals(2, z.size()) }
    }

    @Test fun aMoveNeverDeletesASourceWhoseOutputWasChanged() {
        val src = tmp.newFolder("guard")
        File(src, "a.bin").writeText("AAAA")
        val target = File(tmp.newFolder("guardout"), "game")
        val record = File(tmp.root, "guard.json")
        PortData.copy(PortData.Plan(src, target, PortData.Shape.FOLDER, record = record))
        File(target, "a.bin").writeText("BBBB")
        File(target, "a.bin").setLastModified(File(src, "a.bin").lastModified())
        PortData.copy(PortData.Plan(src, target, PortData.Shape.FOLDER, record = record, move = true))
        assertEquals("AAAA", File(target, "a.bin").readText())
        assertTrue(PortData.sameBytes(File(target, "a.bin"), File(target, "a.bin")))
    }

    @Test fun theStagingFolderNeverResolvesThroughALinkOutOfIt() {
        val root = tmp.newFolder("sd")
        val download = File(root, "Download").apply { mkdirs() }
        File(download, "notes.txt").writeText("keep")
        val ports = File(download, "DirectGames").apply { mkdirs() }
        val port = PortCatalog.fromRecompa(JSONObject(updates), listOf("arm64-v8a")).single()
        val name = PortData.safeName(port.game.ifBlank { port.name })
        java.nio.file.Files.createSymbolicLink(File(ports, name).toPath(), download.toPath())
        java.nio.file.Files.createSymbolicLink(File(ports, "$name (DirectGames)").toPath(), download.toPath())
        val target = PortData.defaultTarget(port, null, root)
        assertEquals(File(ports, "$name (DirectGames 2)"), target)
        assertTrue(PortData.inside(target, ports))
    }

    @Test fun aSourceThatChangesWhileItIsReadLeavesTheOldCopy() {
        val src = tmp.newFolder("moving")
        File(src, "a.bin").writeText("NEW!")
        val target = File(tmp.newFolder("out"), "game").apply { mkdirs() }
        File(target, "a.bin").writeText("old")
        val record = File(tmp.root, "moving.json")
        val plan = PortData.Plan(src, target, PortData.Shape.FOLDER, record = record)
        val touched = java.util.concurrent.atomic.AtomicBoolean(false)
        assertThrows(java.io.IOException::class.java) {
            PortData.copy(plan) { if (touched.compareAndSet(false, true)) File(src, "a.bin").setLastModified(5_000) }
        }
        assertEquals("old", File(target, "a.bin").readText())
        assertTrue(target.listFiles()!!.none { it.name.endsWith(".part") })
        PortData.copy(plan)
        assertEquals("NEW!", File(target, "a.bin").readText())
    }

    @Test fun foldersZipsAndFileNamesComeFromTheInstructions() {
        val port = PortCatalog.fromRecompa(JSONObject(updates), listOf("arm64-v8a")).single()
        val (a, b) = port.needs
        assertEquals("Android/data/io.x.pvz/files", a.path)
        assertEquals(PortCatalog.PathSource.INSTRUCTIONS, a.pathSource)
        assertEquals(listOf("main.pak", "properties"), a.names)
        assertFalse(a.wantsZip)
        assertNull(b.path)
        assertTrue(b.wantsZip)
        assertTrue(b.zipOk)
        assertEquals("thor/x", PortCatalog.pathInText("Copy it to `/sdcard/thor/x` and `/sdcard/thor/x/`."))
        assertNull(PortCatalog.pathInText("Copy it to `/sdcard/a` or `/sdcard/b`."))
    }

    @Test fun decompBuddysFolderFillsARecompaNeedWithoutOne() {
        val recompa = PortCatalog.fromRecompa(JSONObject(recompa), listOf("arm64-v8a"))
        val balatro = recompa[1]
        val buddy = balatro.copy(id = "db:bal", sources = listOf("decomp-buddy"),
            needs = listOf(PortCatalog.DataNeed("db0", "x", "", PortCatalog.Delivery.SHARED_FOLDER, "Balatro/game", null, true, PortCatalog.PathSource.DECOMP_BUDDY)))
        val merged = PortCatalog.merge(recompa, listOf(buddy)).first { it.id == "balatro" }
        assertEquals("Balatro/game", merged.needs.single().path)
        assertEquals(PortCatalog.PathSource.DECOMP_BUDDY, merged.needs.single().pathSource)
        // Buddy's Steam app id fills in when Recompa names none; Recompa's own stays when it does.
        val withId = PortCatalog.merge(recompa.map { if (it.id == "balatro") it.copy(steamAppIds = emptySet()) else it },
            listOf(buddy.copy(steamAppIds = setOf("2379780")))).first { it.id == "balatro" }
        assertEquals(setOf("2379780"), withId.steamAppIds)
        val own = PortCatalog.merge(recompa.map { if (it.id == "balatro") it.copy(steamAppIds = setOf("1")) else it },
            listOf(buddy.copy(steamAppIds = setOf("2379780")))).first { it.id == "balatro" }
        assertEquals(setOf("1"), own.steamAppIds)
    }

    @Test fun copiesOnlyWhatTheInstructionsName() {
        val src = tmp.newFolder("pvz")
        File(src, "properties").mkdirs()
        File(src, "properties/a.xml").writeText("a")
        File(src, "main.pak").writeText("pak")
        File(src, "PlantsVsZombies.exe").writeText("exe")
        val port = PortCatalog.fromRecompa(JSONObject(updates), listOf("arm64-v8a")).single()
        val need = port.needs[0]
        assertEquals(listOf("main.pak", "properties"), PortData.present(src, need.names))
        val target = File(tmp.newFolder("out"), "t")
        PortData.copy(PortData.plan(port, need, src, target, PortData.Shape.FOLDER, listOf("main.pak", "properties")))
        assertEquals("pak", File(target, "main.pak").readText())
        assertEquals("a", File(target, "properties/a.xml").readText())
        assertFalse(File(target, "PlantsVsZombies.exe").exists())
    }

    @Test fun theBuildAPortNeedsComesFromItsInstructions() {
        assertEquals("macos", PortCatalog.osIn("You need the files from your own copy of Cyberpunk 2077 **for macOS**."))
        assertEquals("linux", PortCatalog.osIn("Hollow Knight: Silksong from Steam (Linux version)"))
        assertEquals("linux", PortCatalog.osIn("RimWorld for Linux (Steam or GOG)"))
        assertNull(PortCatalog.osIn("Copy your PC installation to the nfsu1 folder."))
        // This catalog's own "Windows version" stands; the other catalog's "macOS version" fills in only when it's silent.
        fun need(text: String) = PortCatalog.DataNeed("d", "Game files", text, PortCatalog.Delivery.SHARED_FOLDER, null, null, true)
        assertNull(need("Use the Windows version of the game.").withHint("macOS version (2.5)").os)
        assertEquals("macos", need("Copy the game folder.").withHint("macOS version (2.5)").os)
    }

    @Test fun theVersionAPortNamesPicksItsBranch() {
        val b = listOf(
            Ports.Branch("public", ""), Ports.Branch("1_5_12459", ""),
            Ports.Branch("1_5_12620", ""), Ports.Branch("2_5_old", "Patch 2.5"), Ports.Branch("2_51_old", ""),
        )
        assertEquals("1_5_12620", Ports.branchFor("version 1.5.12620 (\"Voidheart\")", b))
        // A longer version that starts the same is another build.
        assertEquals("1_5_12620", Ports.branchFor("version 1.5.12620", listOf(Ports.Branch("1_5_12620_1", "")) + b))
        assertEquals("2_5_old", Ports.branchFor("version 2.5", listOf(Ports.Branch("1_2_5", "")) + b))
        assertEquals("beta_2_5", Ports.branchFor("version 2.5", listOf(Ports.Branch("beta_2_5", ""))))
        assertEquals("2_5_old", Ports.branchFor("macOS game folder (version 2.5)", b))
        assertNull(Ports.branchFor("version 3.1", b))
        assertEquals("1_5_12620", Ports.branchFor("Requires version 1.5.12620.", b))
        assertNull(Ports.branchFor("Cyberpunk 2077", b))
    }

    @Test fun aPlansDocumentWithTrailingDataIsRejected() {
        try {
            PortCatalog.androidPlans(StringReader(buddyPlans + "{\"bad\":"))
            throw AssertionError("expected an error")
        } catch (_: Exception) {
        }
    }

    @Test fun steamIdsComeFromStoreLinksAndAppNumbers() {
        assertEquals(setOf("10150"), PortCatalog.steamIdsIn("You need PC Prototype (Steam, app 10150, build 19788432)."))
        assertEquals(setOf("480490"), PortCatalog.steamIdsIn("Your own PC copy of the base game (Steam App ID 480490), Danielle build."))
        assertEquals(setOf("382900"), PortCatalog.steamIdsIn("FINAL FANTASY VI (PC, Steam 2015, app 382900)"))
        assertEquals(setOf("517790"), PortCatalog.steamIdsIn("see https://store.steampowered.com/app/517790/Caesar_3/"))
        assertTrue(PortCatalog.steamIdsIn("Copy the app folder 1234 times").isEmpty())
    }

    @Test fun recompSteamMatchesUseTheCatalogAppIdInsteadOfSameTitle() {
        val feed = JSONObject("""
            {"ports":[{"id":"pc-decomp-pr-2k17","name":"Prey","game":"Prey","original_platform":"pc","type":"recomp",
              "steam":{"appid":480490,"installdir":"Prey"},
              "forks":[{"repo":"phys-winner/pc_decomp_pr_2k17","release":{"tag":"v0.2-dev","asset":{"url":"https://example.invalid/prey.apk"}}}]}]}
        """.trimIndent())
        val prey = PortCatalog.fromRecompa(feed, listOf("arm64-v8a")).single()
        val wrongInstalled = PortMatch.Copy(StoreId.STEAM, "3970", "Prey", tmp.newFolder(), null, null)
        val rightOwned = PortMatch.Copy(StoreId.STEAM, "480490", "Prey", null, null, null)
        assertEquals(setOf("480490"), prey.steamAppIds)
        assertTrue(PortMatch.find(prey, listOf(wrongInstalled)).isEmpty())
        val match = PortMatch.find(prey, listOf(wrongInstalled, rightOwned)).single()
        assertEquals(rightOwned, match.copy)
        assertEquals(PortMatch.How.EXACT, match.how)
    }

    @Test fun invalidStructuredSteamIdStillLetsInstructionsSupplyAnId() {
        val feed = JSONObject(recompa)
        feed.getJSONArray("ports").getJSONObject(0).put("steam", JSONObject().put("appid", "0"))
        val sonic = PortCatalog.fromRecompa(feed, listOf("arm64-v8a")).first()
        assertEquals(setOf("200940"), sonic.steamAppIds)
    }

    @Test fun titlesFollowDecompBuddysRules() {
        assertTrue(PortMatch.sameGame("Fallout 2", "Fallout 2: A Post Nuclear Role Playing Game"))
        assertFalse(PortMatch.sameGame("Fallout", "Fallout 2"))
        assertTrue(PortMatch.sameGame("Civilization II", "Sid Meier's Civilization II"))
        assertTrue(PortMatch.sameGame("Diablo", "Diablo + Hellfire".substringBefore(" +")))
        assertTrue(PortMatch.sameGame("Batman: Arkham City", "Batman™: Arkham City - Game of the Year Edition"))
        assertFalse(PortMatch.sameGame("Doom", "Doom Eternal"))
        // Another subtitle is another game; an edition's name or a tagline is not.
        assertFalse(PortMatch.sameGame("Fallout", "Fallout: New Vegas"))
        assertFalse(PortMatch.sameGame("Half-Life", "Half-Life: Alyx"))
        assertFalse(PortMatch.sameGame("Deus Ex", "Deus Ex: Mankind Divided™"))
        assertFalse(PortMatch.sameGame("Call of Duty", "Call of Duty: Infinite Warfare"))
        assertTrue(PortMatch.sameGame("Deus Ex", "Deus Ex: Game of the Year Edition"))
        assertTrue(PortMatch.sameGame("Fallout", "Fallout: A Post Nuclear Role Playing Game"))
        assertTrue(PortMatch.sameGame("Mafia II", "Mafia II: Definitive Edition"))
        assertFalse(PortMatch.sameGame("The Elder Scrolls IV: Oblivion", "The Elder Scrolls IV: Oblivion Remastered"))
        assertTrue(PortMatch.sameGame("The Elder Scrolls IV: Oblivion", "The Elder Scrolls IV: Oblivion Game of the Year Edition (2009)"))
        // Punctuation doesn't matter.
        assertTrue(PortMatch.sameGame("The Sims: Legacy Collection", "The Sims™ Legacy Collection"))
    }

    @Test fun aSteamIdInTheCatalogDecidesSteamMatches() {
        val sonic = ports()[0]
        fun copy(store: StoreId, id: String, title: String) = PortMatch.Copy(store, id, title, null, null, null)
        assertEquals(PortMatch.How.EXACT, PortMatch.how(sonic, copy(StoreId.STEAM, "200940", "Sonic CD")))
        assertNull(PortMatch.how(sonic, copy(StoreId.STEAM, "1", "Sonic CD")))
        assertEquals(PortMatch.How.TITLE, PortMatch.how(sonic, copy(StoreId.GOG, "5", "Sonic CD")))
        // Steam's DOOM (2016) shares the classic's name; a port of the classic names no id, so the title alone can't place it.
        val doom = sonic.copy(name = "DOOM", game = "DOOM", aliases = emptyList(), steamAppIds = emptySet())
        assertNull(PortMatch.how(doom, copy(StoreId.STEAM, "379720", "DOOM")))
        assertEquals(PortMatch.How.TITLE, PortMatch.how(doom, copy(StoreId.STEAM, "2280", "DOOM")))
    }

    @Test fun aPortThatRunsOneStoresBuildSaysWhich() {
        val sonic = ports()[0]
        fun need(text: String) = PortCatalog.DataNeed("d", "Game files", text, PortCatalog.Delivery.SHARED_FOLDER, null, null, true)
        // CyPort's fork build runs both stores (PortCatalog.withForkOverrides), so its page offers either.
        assertNull(PortCatalog.storeOnly(sonic.copy(id = "cyport"), null))
        assertNull(PortCatalog.storeOnly(sonic.copy(id = "cyport"), need("Cyberpunk 2077 for Mac, GOG version 2.3.1.")))
        val cyport = PortCatalog.withForkOverrides(listOf(sonic.copy(id = "cyport"), sonic)).first()
        assertEquals(listOf("xXJSONDeruloXx/cyport-android"), cyport.apks.map { it.repo })
        assertEquals("com.cyport.android", cyport.apks.single().pkg)
        // Upstream's CyPort on the same package reads as the old key: uninstall first.
        assertEquals(PortApk.Trust.OLD_KEY, PortApk.trust(null, cyport.apks, "com.cyport.android",
            listOf("e78570dbbb2ea64edaf784d258ea8ae52072dbe53e64f53d13229b7df271f3bd")))
        assertEquals(sonic.apks, PortCatalog.withForkOverrides(listOf(sonic)).single().apks)
        assertEquals(StoreId.GOG, PortCatalog.storeOnly(sonic, need("Cyberpunk 2077 for macOS, version 2.5 (GOG).")))
        assertEquals(StoreId.STEAM, PortCatalog.storeOnly(sonic, need("Use the Steam version of the game.")))
        assertNull(PortCatalog.storeOnly(sonic, need("Your copy from GOG or Steam works.")))
        assertNull(PortCatalog.storeOnly(sonic, need("Use the Steam or GOG version of the game.")))
        assertEquals(StoreId.GOG, PortCatalog.storeOnly(sonic, need("Use the GOG version, not Steam.")))
        assertNull(PortCatalog.storeOnly(sonic, need("Use the Steam version or GOG.")))
        assertNull(PortCatalog.storeOnly(sonic, need("Use the GOG release or the Steam one.")))
        assertNull(PortCatalog.storeOnly(sonic, need("Copy the game folder.")))
        assertNull(PortCatalog.storeOnly(sonic, need("GOG version 2.3.1; the Steam Mac version 2.5.0 also works.")))
        assertEquals(StoreId.STEAM, PortCatalog.storeOnly(sonic, need("Use the Steam Linux build.")))
    }

    @Test fun installedCopiesRankBeforeOwnedOnes() {
        val diablo = ports()[2]
        val folder = tmp.newFolder("diablo")
        val found = PortMatch.find(diablo, listOf(
            PortMatch.Copy(StoreId.GOG, "1", "Diablo", null, null, null),
            PortMatch.Copy(StoreId.GOG, "1", "Diablo", folder, null, null),
            PortMatch.Copy(StoreId.STEAM, "2", "Diablo IV", null, null, null),
        ))
        assertEquals(2, found.size)
        assertTrue(found[0].installed)
        assertFalse(found[1].installed)
    }

    @Test fun matchingAThousandOwnedGamesIsQuick() {
        val all = ports()
        val many = (0 until 3000).map { PortMatch.Copy(StoreId.GOG, "$it", "Some Game $it: The Sequel", null, null, null) } +
            PortMatch.Copy(StoreId.GOG, "x", "Diablo + Hellfire", null, null, null) + PortMatch.Copy(StoreId.STEAM, "200940", "Sonic CD", null, null, null)
        val bigCatalog = (0 until 400).map { i -> all[i % all.size].copy(id = "p$i", game = "Port $i", name = "Port $i", aliases = emptyList(), steamAppIds = emptySet()) } + all
        val start = System.nanoTime()
        val index = PortMatch.Index(many)
        val found = bigCatalog.associate { it.id to PortMatch.find(it, index) }.filterValues { it.isNotEmpty() }
        assertTrue("took ${(System.nanoTime() - start) / 1_000_000} ms", System.nanoTime() - start < 5_000_000_000L)
        assertEquals(setOf("sonic-cd"), found.keys)
        assertEquals(PortMatch.How.EXACT, found.getValue("sonic-cd").single().how)
    }

    @Test fun locateFindsANamedFileWithoutCase() {
        val root = tmp.newFolder("game")
        File(root, "Data/Sub").mkdirs()
        File(root, "Data/Sub/diabdat.mpq").writeText("x")
        assertEquals(File(root, "Data/Sub/diabdat.mpq"), PortMatch.locate(root, "DIABDAT.MPQ"))
        assertNull(PortMatch.locate(root, "missing.bin"))
    }

    @Test fun copiesTheWholeFolderOrJustTheFileItNeeds() {
        val src = tmp.newFolder("src")
        File(src, "RSDK").mkdirs()
        File(src, "RSDK/Data.rsdk").writeText("data")
        File(src, "readme.txt").writeText("hi")
        val sonic = ports()[0]
        val root = tmp.newFolder("sdcard")
        val target = PortData.defaultTarget(sonic, sonic.needs[0], root)
        assertEquals(File(root, "RSDK/v3"), target)
        val only = PortData.plan(sonic, sonic.needs[0], src, target, PortData.Shape.FOLDER)
        assertEquals(File(target, "Data.rsdk"), PortData.copy(only))
        assertEquals("data", File(target, "Data.rsdk").readText())
        assertFalse(File(target, "readme.txt").exists())

        val diablo = ports()[2]
        val whole = PortData.plan(diablo, null, src, File(root, "whole"), PortData.Shape.FOLDER)
        PortData.copy(whole)
        assertEquals("hi", File(root, "whole/readme.txt").readText())
        assertEquals("data", File(root, "whole/RSDK/Data.rsdk").readText())
    }

    @Test fun zipsTheGameForPortsThatImportArchives() {
        val src = tmp.newFolder("bal")
        File(src, "Balatro.exe").writeText("exe")
        File(src, "sub").mkdirs()
        File(src, "sub/a.txt").writeText("a")
        val balatro = ports()[1]
        val root = tmp.newFolder("out")
        val target = PortData.defaultTarget(balatro, balatro.needs[0], root)
        assertEquals(File(root, "Download/DirectGames/Balatro"), target)
        val out = PortData.copy(PortData.plan(balatro, balatro.needs[0], src, target, PortData.Shape.ZIP))
        assertEquals(File(root, "Download/DirectGames/Balatro.zip"), out)
        ZipFile(out).use { z -> assertEquals(listOf("Balatro.exe", "sub/a.txt"), z.entries().asSequence().map { it.name }.toList()) }
    }

    @Test fun otherAppsPrivateFoldersAreRecognised() {
        assertTrue(PortData.isPrivateAppFolder("Android/data/org.x/files"))
        assertTrue(PortData.isPrivateAppFolder("/android/obb/org.x"))
        assertFalse(PortData.isPrivateAppFolder("Android/media/org.x"))
        assertFalse(PortData.isPrivateAppFolder("RSDK/v3"))
        assertEquals("org.x", PortData.packageOfPrivateFolder("Android/data/org.x/files"))
        assertEquals("Bad Name", PortData.safeName("Bad: Name?"))
    }

    @Test fun privateMediaAndPublicFoldersFollowAndroidsRules() {
        val root = tmp.newFolder("storage")
        File(root, "Android/data/org.x").mkdirs()
        File(root, "Games").mkdirs()
        val data = File(root, "Android/data/org.x/files")
        assertFalse(PortData.canWrite(data, root, 34, ownerInstalled = true))
        assertFalse(PortData.canWrite(data, root, 29, ownerInstalled = false))
        assertTrue(PortData.canWrite(data, root, 29, ownerInstalled = true))
        assertTrue(PortData.canWrite(File(root, "Android/media/org.x/mw2"), root, 34))
        assertTrue(PortData.canWrite(File(root, "Games/New/Folder"), root, 34))
        assertEquals(PortData.Kind.APP_MEDIA, PortData.kindOf("Android/media/dev.iw4j.iw4l/mw2/"))
        assertEquals(PortData.Kind.APP_PRIVATE, PortData.kindOf("Android/obb/com.x/base"))
        assertEquals(PortData.Kind.PUBLIC, PortData.kindOf("RSDK/v3"))
        assertEquals("dev.iw4j.iw4l", PortData.packageOfFolder("Android/media/dev.iw4j.iw4l/mw2"))
        assertNull(PortData.packageOfFolder("Games/Android/x"))
    }

    @Test fun aMissingRequestedFileStopsTheCopy() {
        val src = tmp.newFolder("nodata")
        File(src, "readme.txt").writeText("x")
        val sonic = ports()[0]
        try {
            PortData.plan(sonic, sonic.needs[0], src, tmp.newFolder("t1"), PortData.Shape.FOLDER)
            throw AssertionError("expected MissingFile")
        } catch (e: PortData.MissingFile) {
            assertEquals("Data.rsdk", e.name)
        }
    }

    @Test fun overlappingFoldersAreRefused() {
        val game = tmp.newFolder("Game")
        File(game, "A").mkdirs()
        File(game, "A/a.bin").writeText("12345")
        assertTrue(PortData.overlaps(File(game, "A"), game))
        assertTrue(PortData.overlaps(game, File(game, "A/out")))
        assertFalse(PortData.overlaps(File(game, "A"), File(game, "B")))
        assertFalse(PortData.overlaps(File(tmp.root, "Gam"), game))
        try {
            PortData.copy(PortData.Plan(File(game, "A"), game, PortData.Shape.FOLDER))
            throw AssertionError("expected Overlap")
        } catch (_: PortData.Overlap) {
        }
        assertEquals("12345", File(game, "A/a.bin").readText())
    }

    @Test fun aLinkInTheTargetCannotCarryACopyOutside() {
        val src = tmp.newFolder("lsrc")
        File(src, "sub").mkdirs()
        File(src, "sub/a.bin").writeText("x")
        val outside = tmp.newFolder("outside")
        val target = tmp.newFolder("ltarget")
        java.nio.file.Files.createSymbolicLink(File(target, "sub").toPath(), outside.toPath())
        try {
            PortData.copy(PortData.Plan(src, target, PortData.Shape.FOLDER))
            throw AssertionError("expected IOException")
        } catch (_: java.io.IOException) {
        }
        assertFalse(File(outside, "a.bin").exists())
        // A missing folder beneath the link must not be created outside either.
        val deeper = tmp.newFolder("lsrc2")
        File(deeper, "sub/new").mkdirs()
        File(deeper, "sub/new/b.bin").writeText("y")
        try {
            PortData.copy(PortData.Plan(deeper, target, PortData.Shape.FOLDER))
            throw AssertionError("expected IOException")
        } catch (_: java.io.IOException) {
        }
        assertFalse(File(outside, "new").exists())
        assertNull(PortCatalog.safePath("/sdcard/elsewhere"))
    }

    @Test fun locateDoesNotSearchLinkedFoldersOutside() {
        val src = tmp.newFolder("game2")
        val outside = tmp.newFolder("elsewhere")
        File(outside, "DIABDAT.MPQ").writeText("x")
        java.nio.file.Files.createSymbolicLink(File(src, "link").toPath(), outside.toPath())
        assertNull(PortMatch.locate(src, "DIABDAT.MPQ"))
        assertNull(PortMatch.locate(src, "link/DIABDAT.MPQ"))
    }

    @Test fun aZipSelectorThatMatchesNothingFails() {
        val zip = File(tmp.root, "r.zip")
        java.util.zip.ZipOutputStream(zip.outputStream()).use { z ->
            listOf("x86/a-x86.apk", "arm/a-arm.apk").forEach { z.putNextEntry(java.util.zip.ZipEntry(it)); z.write(it.toByteArray()); z.closeEntry() }
        }
        assertEquals("arm/a-arm.apk", PortApk.unzip(zip, Regex("arm"), File(tmp.root, "o1.apk")).readText())
        assertEquals("x86/a-x86.apk", PortApk.unzip(zip, null, File(tmp.root, "o2.apk")).readText())
        try {
            PortApk.unzip(zip, Regex("riscv"), File(tmp.root, "o3.apk"))
            throw AssertionError("expected IOException")
        } catch (_: java.io.IOException) {
        }
    }

    @Test fun cpuCheck() {
        assertTrue(PortApk.fits(emptySet(), listOf("arm64-v8a")))
        assertTrue(PortApk.fits(setOf("arm64-v8a", "x86_64"), listOf("arm64-v8a")))
        assertFalse(PortApk.fits(setOf("armeabi-v7a"), listOf("arm64-v8a")))
    }

    @Test fun markdownBecomesPlainText() {
        assertEquals("Copy Balatro.exe from Steam (see link)", plainText("Copy `Balatro.exe` from **Steam** (see [link](https://x))"))
    }

    // ---- our own

    @Test fun `what a port can do is read from what its makers write`() {
        val said = PortSupport.read("""
            # Game for Android
            **Steam and GOG integration (optional)**: Sign in to Steam or GOG and the app downloads the game files and syncs your cloud saves for you.
            - [ ] Achievements
            | Multiplayer | not yet |
            Works with controllers. Controllers without rumble are fine, too.
        """)
        assertEquals(mapOf(PortSupport.Thing.STEAM to true, PortSupport.Thing.CLOUD to true, PortSupport.Thing.ACHIEVEMENTS to false, PortSupport.Thing.ONLINE to false, PortSupport.Thing.CONTROLLER to true), said)
        // Words that only sound alike.
        assertEquals(emptyMap<PortSupport.Thing, Boolean>(), PortSupport.read("An emulator, cloud gaming, or streaming.\nRequires your Steam copy.\nAndroid's cloud backup is off, saves are lost.\nCopy it by USB, SD card or cloud."))
        // Said once clearly, a no elsewhere does not take it back.
        assertEquals(true, PortSupport.read("Achievements work offline.\nNo achievements for DLC.")[PortSupport.Thing.ACHIEVEMENTS])
        assertEquals(false, PortSupport.read("Steam Cloud is not supported.")[PortSupport.Thing.CLOUD])
        assertEquals(mapOf(PortSupport.Thing.CLOUD to false, PortSupport.Thing.ONLINE to true), PortSupport.read("## What it does not do\n- Syncing saved games with cloud storage\n- Controllers\n## Features\n- Multiplayer"))
    }

    @Test fun `the users own ports come first and can be looked for`() {
        val port = ports().first { it.id == "sonic-cd" }
        fun line(id: String, name: String, downloads: Long, found: Boolean = false, here: Boolean = false, app: Boolean = false) = PortLine(port.copy(id = id, name = name, game = name, aliases = emptyList(), downloads = downloads),
            if (found) listOf(PortMatch.Found(PortMatch.Copy(StoreId.GOG, "1", name, if (here) File("/x") else null, null, null), PortMatch.How.TITLE)) else emptyList(), if (app) PortApk.Installed("a.b", "1", "1.3.3", port.apks[0].repo) else null)
        val all = listOf(line("a", "Alpha", 900), line("b", "Beta", 1, found = true), line("c", "Gamma", 1, found = true, here = true), line("d", "Delta", 1, app = true), line("e", "Epsilon", 5))
        fun ids(search: String = "", only: Set<String>? = null, f: PortFilter = PortFilter.ALL, s: PortSort = PortSort.SUGGESTED) = portLines(all, search, only, f, s).joinToString("") { it.port.id }
        assertEquals("dcbae", ids())
        assertEquals("aebdc".toSet(), ids(s = PortSort.POPULAR).toSet()); assertEquals("ae", ids(s = PortSort.POPULAR).take(2))
        assertEquals("cb", ids(f = PortFilter.YOURS)); assertEquals("d", ids(f = PortFilter.INSTALLED)); assertEquals("b", ids("bet")); assertEquals("a", ids("anything", only = setOf("a")))
    }

    @Test fun `a folder for saves holds nothing else`() {
        val inside = File("/storage/emulated/0")
        val all = listOf(inside, File("/storage/AAAA-BBBB"))
        for (bad in listOf("", "/Android", "/Download", "/DirectGames")) assertFalse(bad, PortSaves.fits(File(inside.path + bad), all))
        for (good in listOf("/RSDK/v3/save", "/Download/Game/saves", "/Game")) assertTrue(good, PortSaves.fits(File(inside.path + good), all))
    }

    @Test fun `what our stores note in a folder does not go along`() {
        val from = tmp.newFolder("installed"); val to = File(tmp.root, "port")
        File(from, "data").mkdirs(); File(from, "data/a.pak").writeText("a"); File(from, ".directgames.json").writeText("{}"); File(from, ".directgames").mkdirs(); File(from, ".directgames/1.files").writeText("x")
        PortData.copy(PortData.Plan(from, to, PortData.Shape.FOLDER))
        assertEquals(listOf("data/a.pak"), to.walk().filter { it.isFile }.map { it.relativeTo(to).path }.toList())
        assertTrue(PortMatch.holdsGame(to, null) { false })
        // Nothing but a note is no game.
        assertFalse(PortMatch.holdsGame(tmp.newFolder("bare").apply { File(this, ".directgames.json").writeText("{}") }, null) { false })
    }

    @Test fun `copies are the library's folders and what the accounts own`() {
        val dir = tmp.newFolder("Diablo"); File(dir, "Diablo.exe").writeText("")
        fun owned(s: StoreId, app: String, title: String, data: String = "null") = com.directgames.stores.Owned(s, JSONObject("""{"app":"$app","title":"$title","data":$data}"""))
        val all = PortMatch.copies(listOf(com.directgames.core.GameEntry("g", "Diablo", File(dir, "Diablo.exe").path), com.directgames.core.GameEntry("a", "Some app", "", app = "x.y")), listOf(owned(StoreId.STEAM, "480490", "Prey"), owned(StoreId.XBOX, "X", "Console only", """{"content":null}""")))
        assertEquals(listOf(dir to null, null to StoreId.STEAM), all.map { it.folder to it.store })
        assertEquals(listOf(null, "480490"), all.map { it.steam })
    }

    @Test fun `a port gets the folder it asks for and not the game around it`() {
        val game = tmp.newFolder("Half-Life"); File(game, "Valve").mkdirs()
        assertEquals(File(game, "Valve"), PortData.part(game, File("/sdcard/xash/valve")))
        assertEquals(game, PortData.part(game, File("/sdcard/RSDK/v3")))
        assertEquals(game, PortData.part(game, File("/sdcard/half-life")))
    }

    @Test fun `the short list says the same as the long one`() {
        val long = PortCatalog.androidPlans(StringReader(buddyPlans)); val short = PortCatalog.androidPlans(StringReader(PortCatalog.plansText(long)))
        fun all(m: Map<String, PortCatalog.AndroidPlan>) = m.mapValues { (_, p) -> listOf(p.title, p.asset, p.tag, p.sha256, p.pkg) + p.files.map { listOf(it.label, it.description, it.fileName, it.how, it.pushTo) } }
        assertEquals(all(long), all(short)); assertEquals(2, long.size)
    }

    @Test fun `a game under another's name does not count`() {
        val port = ports().first().copy(game = "Need for Speed: Most Wanted", name = "NFS Most Wanted", aliases = emptyList(), steamAppIds = setOf("1262560"))
        assertNull(PortMatch.how(port, PortMatch.Copy(StoreId.STEAM, "1262560", "Need for Speed™ Most Wanted", null, null, null)))
    }

    @Test fun `an empty save stays behind and other empty files go along`() {
        val from = tmp.newFolder("sorr"); val to = File(tmp.root, "sorr-port")
        fun file(name: String, text: String) = File(from, name).apply { parentFile!!.mkdirs(); writeText(text) }
        file("SorR.dat", "game"); file("savegame/savegame.sor", ""); file("savegame/two.sor", "played"); file("portable.txt", ""); file("data/slot1.SAV", ""); file("mod/empty.txt", "")
        // The port has laid down one of its own.
        File(to, "savegame").mkdirs(); File(to, "savegame/savegame.sor").writeText("its own")
        PortData.copy(PortData.Plan(from, to, PortData.Shape.FOLDER))
        assertEquals("its own", File(to, "savegame/savegame.sor").readText())
        assertEquals(listOf("SorR.dat", "mod/empty.txt", "portable.txt", "savegame/savegame.sor", "savegame/two.sor"), to.walk().filter { it.isFile }.map { it.relativeTo(to).path }.sorted().toList())
        assertEquals(setOf("SorR.dat", "mod/empty.txt", "portable.txt", "savegame/two.sor"), PortData.files(PortData.Plan(from, to, PortData.Shape.ZIP)).map { it.rel }.toSet())
    }

    private fun paths() = RuntimeEnvironment.getApplication().let { it.applicationInfo.nativeLibraryDir = "/tmp"; com.directgames.core.Paths.init(it) }

    @Test fun `the cloud's saves are kept before a port's go up`() {
        paths()
        val dir = com.directgames.core.Saves.folder(com.directgames.core.GameEntry("port", "Half-Life - Android", ""))
        val temp = File(com.directgames.core.Paths.files, "ports/cloud")
        PortSaves.keepCloud("Half-Life", game = true, own = false) { folder, saves -> assertNull(saves); assertTrue(File(folder).isDirectory); File(folder, "save").mkdirs(); File(folder, "save/one.sav").writeText("from the PC") }
        val zip = dir.listFiles()!!.single { it.name.endsWith(" cloud.zip") }
        ZipFile(zip).use { z -> assertEquals("from the PC", z.getInputStream(z.entries().nextElement()).reader().readText()) }
        assertFalse(temp.exists())
        // An empty cloud has nothing to keep.
        PortSaves.keepCloud("Half-Life", game = false, own = true) { folder, saves -> assertEquals("", folder); assertTrue(File(saves!!).isDirectory) }
        assertEquals(1, dir.listFiles()!!.size)
        // What cannot be had stops everything, and leaves nothing behind.
        assertThrows(IOException::class.java) { PortSaves.keepCloud("Half-Life", game = true, own = false) { folder, _ -> File(folder, "half").writeText("x"); throw IOException("no connection") } }
        assertFalse(temp.exists()); assertEquals(1, dir.listFiles()!!.size)
        // The first ones stay for good, of the later ones the last five.
        for (i in 1..9) File(dir, "2027-01-0$i 00-00-00 cloud.zip").writeText("x")
        val first = zip.apply { renameTo(File(dir, "2026-01-01 00-00-00 cloud.zip")) }.let { "2026-01-01 00-00-00 cloud.zip" }
        PortSaves.keepCloud("Half-Life", game = true, own = false) { folder, _ -> File(folder, "a.sav").writeText("later") }
        val left = dir.list()!!.filter { it.endsWith(" cloud.zip") }.sorted()
        assertEquals(6, left.size); assertEquals(first, left.first())
    }

    @Test fun `nothing goes up before the cloud's saves are safe`() {
        paths()
        File(com.directgames.core.Paths.files, "ports/saves").mkdirs()
        File(com.directgames.core.Paths.files, "ports/saves/p.json").writeText("""{"id":"p","on":true,"app":"70","name":"Up Test","folder":"/storage/emulated/0/Saves of it"}""")
        val (steam, signedIn) = PortSaves.steam to PortSaves.signedIn
        val asked = ArrayList<String>()
        var there = true
        var verdict = "up"
        PortSaves.signedIn = { true }
        PortSaves.steam = { what, args ->
            asked += what
            val saves = args.getJSONObject("options").getString("saves")
            if (what == "cloud_down") {
                // Never into the user's own folder.
                assertTrue(saves, "ports/cloud" in saves)
                if (!there) throw com.directgames.stores.StoreProblem("A save did not arrive whole. Try again")
                File(saves, "pc.sav").writeText("pc")
            } else assertEquals("/storage/emulated/0/Saves of it", saves)
            JSONObject().put("verdict", if (what == "cloud_look") verdict else "same").put("seen", JSONObject()).put("paths", JSONArray())
        }
        try {
            there = false
            PortSaves.sync("p")
            assertEquals(listOf("cloud_look", "cloud_down"), asked)
            assertEquals("A save did not arrive whole. Try again", PortSaves.state("p").problem)
            // The same when the user says that his are the ones to keep.
            asked.clear(); verdict = "ask"
            PortSaves.sync("p") { _, _ -> com.directgames.stores.CloudSaves.Side.HERE }
            assertEquals(listOf("cloud_look", "cloud_down"), asked)
            there = true; asked.clear()
            PortSaves.sync("p") { _, _ -> com.directgames.stores.CloudSaves.Side.HERE }
            assertEquals(listOf("cloud_look", "cloud_down", "cloud_up"), asked)
            assertNull(PortSaves.state("p").problem)
            assertEquals(1, com.directgames.core.Saves.folder(com.directgames.core.GameEntry("port", "Up Test - Android", "")).listFiles()!!.count { it.name.endsWith(" cloud.zip") })
        } finally { PortSaves.steam = steam; PortSaves.signedIn = signedIn }
    }

    @Test fun `a word between two marked paths is no file`() {
        assertEquals(listOf("SorR.dat"), PortCatalog.namesIn("Put `xash/valve` or `xash/gearbox` there, with `SorR.dat`"))
        assertEquals(emptyList<String>(), PortCatalog.namesIn("`Data/x` and `Data/y`"))
    }

    @Test fun `an archive's size is guessed close to what it becomes`() {
        val noise = java.util.Random(7)
        fun fill(f: File, bytes: Int, mixed: Boolean) = f.outputStream().buffered().use { o ->
            val b = ByteArray(1 shl 16)
            for (n in 0 until bytes step b.size) { if (mixed && n / b.size % 3 != 0) b.fill((n / b.size).toByte()) else noise.nextBytes(b); o.write(b, 0, minOf(b.size, bytes - n)) }
        }
        fun check(name: String, near: Double, make: (File) -> Unit) {
            val src = tmp.newFolder(name).also(make)
            val plan = PortData.Plan(src, File(tmp.newFolder("$name-to"), "game"), PortData.Shape.ZIP)
            val list = PortData.files(plan)
            val guess = PortData.zipped(list)
            val real = PortData.copy(plan).length()
            assertEquals("$name: $guess for $real", 1.0, guess.toDouble() / real, near)
        }
        // Small: packed once as a whole.
        check("small", 0.001) { fill(File(it, "a.pak"), 3_000_000, true); File(it, "b.txt").writeText("hello"); File(it, "empty").createNewFile() }
        // Large: from pieces.
        check("large", 0.1) { d -> fill(File(d, "a.pak"), 40_000_000, true); fill(File(d, "film.bik"), 20_000_000, false); for (i in 0 until 300) fill(File(d, "s$i.wav"), 30_000, false) }
        assertThrows(InterruptedException::class.java) { PortData.zipped(PortData.files(PortData.Plan(File(tmp.root, "large"), tmp.root, PortData.Shape.ZIP))) { false } }
    }

    @Test fun `only what is written anew needs room`() {
        val src = tmp.newFolder("room").also { File(it, "a").writeBytes(ByteArray(5000)) }
        val to = File(tmp.root, "roomy/game")
        fun needs(shape: PortData.Shape, move: Boolean) = PortData.Plan(src, to, shape, move = move).let { PortData.needs(it, PortData.files(it)) }
        assertTrue(PortData.oneVolume(src, to))
        assertEquals(5000L, needs(PortData.Shape.FOLDER, false)); assertEquals(0L, needs(PortData.Shape.FOLDER, true))
        // The game goes only once the archive is whole.
        assertTrue(needs(PortData.Shape.ZIP, true) in 1..1000)
        assertTrue(PortData.oneRoom(src, to))
        assertEquals(115L, PortData.spare(100, 1000)); assertEquals(1001L, PortData.spare(990, 1000)); assertEquals(1010L, PortData.spare(1010, 1000))
        // An archive that is there spares the room only when it holds just these files.
        val zip = PortData.Plan(src, to, PortData.Shape.ZIP, move = true)
        zip.zipFile.parentFile!!.mkdirs(); zip.zipFile.writeText("another"); assertTrue(PortData.needs(zip, PortData.files(zip)) > 0)
        zip.zipFile.delete(); PortData.copy(PortData.Plan(src, to, PortData.Shape.ZIP)); assertEquals(0L, PortData.needs(zip, PortData.files(zip))); assertEquals(0L, PortData.needs(zip, PortData.files(zip), 100))
        // Changed since, at the same size: the page must not promise what the copy then refuses.
        val f = PortData.files(zip).first().file; val then = f.lastModified()
        f.setLastModified(then + 60_000); assertTrue(PortData.needs(zip, PortData.files(zip), 100) > 0); f.setLastModified(then)
        assertEquals("a guess instead of packing", 115L, PortData.needs(PortData.Plan(src, to, PortData.Shape.ZIP), PortData.files(zip), 100))
        // What was copied before is not written again, a file that changed is.
        val again = PortData.Plan(src, to, PortData.Shape.FOLDER, record = File(tmp.root, "copied.json"))
        File(src, "b").writeBytes(ByteArray(300)); PortData.copy(again); assertEquals(0L, PortData.needs(again, PortData.files(again)))
        File(src, "b").writeBytes(ByteArray(400)); assertEquals(400L, PortData.needs(again, PortData.files(again)))
        val far = File("/dev/shm")
        if (far.isDirectory && !PortData.oneVolume(src, far)) {
            val (one, two) = java.util.UUID(0, 1) to java.util.UUID(0, 2)
            assertTrue(PortData.oneRoom(src, far) { one }); assertFalse(PortData.oneRoom(src, far) { if (it == far) two else one })
            assertFalse("two cards, however alike", PortData.oneRoom(src, far) { null })
        }
        // The page: 60 of which 40 are there already, with 30 free. A copy that is done, or a move that needs nothing, asks for no room.
        val gb = 1L shl 30
        assertEquals("On disk: 60 GB · 10 GB free afterwards", room(null, 60 * gb, 30 * gb, need = 20 * gb, back = 40 * gb))
        assertEquals("On disk: 60 GB · 1 MB free afterwards", room(null, 60 * gb, 0, need = 0, back = 60 * gb))
        assertEquals("On disk: 60 GB · Not enough space", room(null, 60 * gb, 30 * gb))
        val both = com.directgames.stores.Offer("1", 100, 40, emptyList(), listOf(com.directgames.stores.Part("a", "A", 10, true, 5), com.directgames.stores.Part("b", "B", 20, true, 9)), listOf(com.directgames.stores.Shared(setOf("a", "b"), 6, 4)))
        assertEquals(124L to 50L, both.disk() to both.net()); assertEquals(110L to 45L, both.disk(setOf("a")) to both.net(setOf("a")))
        val offer = com.directgames.stores.Offer("1", 100, 40, emptyList(), listOf(com.directgames.stores.Part("a", "A", 10, true, 5), com.directgames.stores.Part("b", "B", 20, false, 9)))
        assertEquals(110L to 45L, offer.disk() to offer.net()); assertEquals(130L to 54L, offer.disk(setOf("a", "b")) to offer.net(setOf("a", "b")))
        assertNull(com.directgames.stores.Offer("1", 100, 100, emptyList(), emptyList()).net())
    }

    @Test fun `why Android refused is said in words`() {
        assertEquals("This app does not run on this phone", PortApk.why(1, "INSTALL_FAILED_NO_MATCHING_ABIS: x"))
        assertEquals("Another maker's copy of this app is installed. Uninstall it first", PortApk.why(1, "INSTALL_FAILED_UPDATE_INCOMPATIBLE"))
        assertEquals("Android did not install it", PortApk.why(1, null))
    }
}
