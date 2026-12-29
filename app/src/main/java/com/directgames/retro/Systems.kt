package com.directgames.retro

import com.directgames.core.Phone

/** A file from the console itself. [name]: what the engine looks for; [sums]: MD5 of the copies known to be good. */
class Bios(val name: String, vararg val sums: String, val needed: Boolean = true, val size: Long = 0)

/**
 * A program that plays a console's games, made by others in the libretro form. [draws]: 1 = OpenGL ES, 2 = Vulkan,
 * 0 = as it likes. [parts]: files it brings along, as an archive. [start]: settings that differ from its own standard.
 * [main]: the settings most people want, the others are one step further.
 */
class Core(val id: String, val title: String, val main: List<String>, val draws: Int = 0, val parts: String? = null, start: Map<String, String> = emptyMap(), val licence: String = "GPL-2.0", /** On top of the others with a strong graphics chip: a sharper picture. */ internal val strong: Map<String, String> = emptyMap(), /** It can draw with Vulkan, so that a graphics driver can be chosen for it; on Qualcomm's chips ours is recommended (native/retro/vk.h). */ val vulkan: Boolean = false) {
    /** What we start with where that is not the engine's own choice. */
    val start: Map<String, String> by lazy { if (Phone.current.strong) start + strong else start }
}

enum class Maker(val title: String) { NINTENDO("Nintendo"), SEGA("Sega"), SONY("Sony"), OTHER("Other") }

/**
 * A console. [folders]: how its folder may be called; [files]: endings of its games; [art]: its name at the libretro
 * pictures; [cores]: the engines for it, the recommended one first.  [touch]: a finger points at the picture.
 */
class Console(
    val id: String, val title: String, val maker: Maker, val colour: Long, val art: String, val folders: List<String>, val files: Set<String>, val cores: List<String>,
    val bios: List<Bios> = emptyList(), val touch: Boolean = false, val zipped: Boolean = true, val short: String = title, val names: Map<Int, String> = emptyMap(), /** What is plugged in, by libretro's numbers; 1 = a plain pad. */ val pad: Map<String, Int> = emptyMap(),
) {
    val core get() = cores.first()
}

object Consoles {
    // Numbers of a libretro pad.
    const val B = 0; const val Y = 1; const val SELECT = 2; const val START = 3; const val UP = 4; const val DOWN = 5; const val LEFT = 6; const val RIGHT = 7
    const val A = 8; const val X = 9; const val L = 10; const val R = 11; const val L2 = 12; const val R2 = 13; const val L3 = 14; const val R3 = 15

    private val disc = setOf("chd", "cue", "iso", "m3u", "ccd", "toc")
    private val dc = listOf(Bios("dc/dc_boot.bin", "e10c53c2f8b90bab96ead2d368858623", "d407fcf70b56acb84b8c77c93b0e5327", "93a9766f14159b403178ac77417c6b68", needed = false), Bios("dc/dc_flash.bin", "0a93f7940c455905bea6e392dfde92a4", "d6e11a23f1fa01cddb5dfccf7e4cc8d7", needed = false))
    private val segaCd = listOf(Bios("bios_CD_U.bin", "2efd74e3232ff260e371b99f84024f7f", "854b9150240a198070150e4566ae1290"), Bios("bios_CD_E.bin", "e66fa1dc5820d254611fdcdba0662372", needed = false), Bios("bios_CD_J.bin", "278a9397d192149e84e820ac621a8edd", "bdeb4c47da613946d422d97d98b21cda", needed = false))

    /** When each came out, in the country that had it first. */
    val years = mapOf("ps2" to 2000, "psx" to 1994, "psp" to 2004, "gamecube" to 2001, "wii" to 2006, "n64" to 1996, "snes" to 1990, "nes" to 1983, "fds" to 1986, "gb" to 1989, "gbc" to 1998, "gba" to 2001, "nds" to 2004, "virtualboy" to 1995,
        "dreamcast" to 1998, "saturn" to 1994, "genesis" to 1988, "mastersystem" to 1985, "gamegear" to 1990, "segacd" to 1991, "sega32x" to 1994, "sg1000" to 1983, "neogeo" to 1990, "ngpc" to 1999, "pcengine" to 1987, "pcenginecd" to 1988,
        "atari2600" to 1977, "atari7800" to 1986, "lynx" to 1989, "jaguar" to 1993, "colecovision" to 1982, "3do" to 1993, "wonderswan" to 1999)

    val all: List<Console> = listOf(
        Console("ps2", "PlayStation 2", Maker.SONY, 0xFF1B3FA0, "Sony - PlayStation 2", listOf("ps2", "playstation2", "sonyplaystation2"), disc + setOf("cso", "gz", "zso"), listOf("pcsx2", "armsx2"), listOf(Bios("pcsx2/bios/*", needed = true, size = 4194304)), zipped = false, short = "PS2"),
        Console("psx", "PlayStation", Maker.SONY, 0xFF5B6472, "Sony - PlayStation", listOf("psx", "ps1", "playstation", "playstation1", "sonyplaystation"), disc + setOf("pbp", "img"), listOf("swanstation", "pcsx_rearmed"),
            listOf(Bios("scph5501.bin", "490f666e1afb15b7362b406ed1cea246", "924e392ed05558ffdb115408c263dccf"), Bios("scph5500.bin", "8dd7d5296a650fac7319bce665a6a53c", needed = false), Bios("scph5502.bin", "32736f17079d0b2b7024407c39bd3050", needed = false)), zipped = false, short = "PS1", pad = mapOf("swanstation" to 261, "pcsx_rearmed" to 517)),
        Console("psp", "PSP", Maker.SONY, 0xFF2A5D8F, "Sony - PlayStation Portable", listOf("psp", "playstationportable", "sonyplaystationportable", "pspminis"), setOf("iso", "cso", "pbp", "chd", "prx"), listOf("ppsspp"), zipped = false),
        Console("gamecube", "GameCube", Maker.NINTENDO, 0xFF5146B8, "Nintendo - GameCube", listOf("gamecube", "gc", "ngc", "nintendogamecube"), setOf("rvz", "iso", "gcm", "gcz", "ciso", "wia", "m3u"), listOf("dolphin"), zipped = false),
        Console("wii", "Wii", Maker.NINTENDO, 0xFF3A8FB0, "Nintendo - Wii", listOf("wii", "nintendowii", "wiiware"), setOf("rvz", "wbfs", "iso", "wad", "gcz", "ciso", "wia", "m3u"), listOf("dolphin"), touch = true, zipped = false, pad = mapOf("dolphin" to 769)),
        Console("n64", "Nintendo 64", Maker.NINTENDO, 0xFF1F7A3C, "Nintendo - Nintendo 64", listOf("n64", "nintendo64", "nintendonintendo64"), setOf("z64", "n64", "v64", "ndd"), listOf("mupen64plus_next_gles3", "parallel_n64"), short = "N64"),
        Console("snes", "Super Nintendo", Maker.NINTENDO, 0xFF6D4AA8, "Nintendo - Super Nintendo Entertainment System", listOf("snes", "sfc", "supernintendo", "superfamicom", "nintendosupernintendoentertainmentsystem"), setOf("sfc", "smc", "fig", "swc", "bs", "st"), listOf("snes9x"), short = "SNES"),
        Console("nes", "NES", Maker.NINTENDO, 0xFFA62626, "Nintendo - Nintendo Entertainment System", listOf("nes", "famicom", "nintendoentertainmentsystem", "nintendonintendoentertainmentsystem"), setOf("nes", "unf", "unif"), listOf("fceumm", "nestopia")),
        Console("fds", "Famicom Disk System", Maker.NINTENDO, 0xFFB04A3A, "Nintendo - Family Computer Disk System", listOf("fds", "famicomdisksystem", "familycomputerdisksystem"), setOf("fds"), listOf("fceumm", "nestopia"), listOf(Bios("disksys.rom", "ca30b50f880eb660a320674ed365ef7a")), short = "FDS"),
        Console("gb", "Game Boy", Maker.NINTENDO, 0xFF5E7A1F, "Nintendo - Game Boy", listOf("gb", "gameboy", "nintendogameboy", "sgb"), setOf("gb", "sgb", "dmg"), listOf("gambatte", "mgba")),
        Console("gbc", "Game Boy Color", Maker.NINTENDO, 0xFF7A3FA8, "Nintendo - Game Boy Color", listOf("gbc", "gameboycolor", "nintendogameboycolor"), setOf("gbc", "cgb"), listOf("gambatte", "mgba")),
        Console("gba", "Game Boy Advance", Maker.NINTENDO, 0xFF4338A8, "Nintendo - Game Boy Advance", listOf("gba", "gameboyadvance", "nintendogameboyadvance"), setOf("gba", "agb"), listOf("mgba"), listOf(Bios("gba_bios.bin", "a860e8c0b6d573d191e4ec7db1b1e4f6", needed = false)), short = "GBA"),
        Console("nds", "Nintendo DS", Maker.NINTENDO, 0xFF3D6F8F, "Nintendo - Nintendo DS", listOf("nds", "ds", "nintendods", "nintendonintendods"), setOf("nds", "ids"), listOf("melondsds", "desmume"),
            listOf(Bios("bios7.bin", "df692a80a5b1bc90728bc3dfc76cd948", needed = false), Bios("bios9.bin", "a392174eb3e572fed6447e956bde4b25", needed = false), Bios("firmware.bin", needed = false, size = 262144)), touch = true, short = "DS"),
        Console("virtualboy", "Virtual Boy", Maker.NINTENDO, 0xFF8F1D1D, "Nintendo - Virtual Boy", listOf("virtualboy", "vb", "nintendovirtualboy"), setOf("vb", "vboy"), listOf("mednafen_vb")),
        Console("dreamcast", "Dreamcast", Maker.SEGA, 0xFFC7631A, "Sega - Dreamcast", listOf("dreamcast", "dc", "segadreamcast"), setOf("chd", "gdi", "cdi", "cue", "m3u"), listOf("flycast"), dc, zipped = false),
        Console("saturn", "Saturn", Maker.SEGA, 0xFF374A9E, "Sega - Saturn", listOf("saturn", "segasaturn"), disc, listOf("mednafen_saturn", "yabasanshiro"), listOf(Bios("mpr-17933.bin", "3240872c70984b6cbfda1586cab68dbe", needed = true), Bios("sega_101.bin", "85ec9ca47d8f6807718151cbcca8b964", needed = false)), zipped = false, pad = mapOf("mednafen_saturn" to 261, "yabasanshiro" to 5)),
        Console("genesis", "Genesis", Maker.SEGA, 0xFF962033, "Sega - Mega Drive - Genesis", listOf("genesis", "megadrive", "md", "segagenesis", "segamegadrive", "segamegadrivegenesis"), setOf("md", "gen", "smd", "bin", "68k", "sgd"), listOf("genesis_plus_gx", "picodrive")),
        Console("mastersystem", "Master System", Maker.SEGA, 0xFF2F5FB0, "Sega - Master System - Mark III", listOf("mastersystem", "sms", "segamastersystem", "segamastersystemmarkiii"), setOf("sms"), listOf("genesis_plus_gx", "picodrive")),
        Console("gamegear", "Game Gear", Maker.SEGA, 0xFF2B7F8C, "Sega - Game Gear", listOf("gamegear", "gg", "segagamegear"), setOf("gg"), listOf("genesis_plus_gx")),
        Console("segacd", "Sega CD", Maker.SEGA, 0xFF454B63, "Sega - Mega-CD - Sega CD", listOf("segacd", "megacd", "segamegacdsegacd", "scd"), disc, listOf("genesis_plus_gx", "picodrive"), segaCd, zipped = false),
        Console("sega32x", "Sega 32X", Maker.SEGA, 0xFF7A5A1C, "Sega - 32X", listOf("sega32x", "32x"), setOf("32x"), listOf("picodrive")),
        Console("sg1000", "SG-1000", Maker.SEGA, 0xFF52607A, "Sega - SG-1000", listOf("sg1000", "segasg1000"), setOf("sg"), listOf("genesis_plus_gx")),
        Console("arcade", "Arcade", Maker.OTHER, 0xFF8A6A12, "FBNeo - Arcade Games", listOf("arcade", "fbneo", "fba", "fbneoarcadegames", "cps1", "cps2", "cps3", "mame"), setOf("zip", "7z"), listOf("fbneo", "mame2003_plus"), zipped = false, pad = mapOf("fbneo" to 5)),
        Console("neogeo", "Neo Geo", Maker.OTHER, 0xFF9C7A1E, "FBNeo - Arcade Games", listOf("neogeo", "snkneogeo"), setOf("zip", "7z"), listOf("fbneo"), zipped = false, pad = mapOf("fbneo" to 5)),
        Console("ngpc", "Neo Geo Pocket", Maker.OTHER, 0xFF4F7F7A, "SNK - Neo Geo Pocket Color", listOf("ngpc", "ngp", "neogeopocket", "neogeopocketcolor", "snkneogeopocketcolor"), setOf("ngp", "ngc", "ngpc"), listOf("mednafen_ngp")),
        Console("pcengine", "TurboGrafx-16", Maker.OTHER, 0xFFA8531E, "NEC - PC Engine - TurboGrafx 16", listOf("pcengine", "pce", "turbografx16", "tg16", "turbografx", "necpcengineturbografx16"), setOf("pce", "sgx"), listOf("mednafen_pce_fast", "mednafen_pce")),
        Console("pcenginecd", "TurboGrafx-CD", Maker.OTHER, 0xFF7F4A2A, "NEC - PC Engine CD - TurboGrafx-CD", listOf("pcenginecd", "pcecd", "turbografxcd", "tgcd", "tg16cd"), disc, listOf("mednafen_pce_fast", "mednafen_pce"), listOf(Bios("syscard3.pce", "38179df8f4ac870017db21ebcbf53114", "0754f903b52e3b3342202bdafb13efa5")), zipped = false),
        Console("atari2600", "Atari 2600", Maker.OTHER, 0xFF7A4B1F, "Atari - 2600", listOf("atari2600", "a2600", "2600", "ataristella"), setOf("a26", "bin"), listOf("stella")),
        Console("atari7800", "Atari 7800", Maker.OTHER, 0xFF6B3A3A, "Atari - 7800", listOf("atari7800", "a7800", "7800"), setOf("a78", "bin", "cdf"), listOf("prosystem"), listOf(Bios("7800 BIOS (U).rom", "0763f1ffb006ddbe32e52d497ee848ae", needed = false))),
        Console("lynx", "Atari Lynx", Maker.OTHER, 0xFF8F6A1C, "Atari - Lynx", listOf("lynx", "atarilynx"), setOf("lnx", "lyx", "o"), listOf("handy", "mednafen_lynx"), listOf(Bios("lynxboot.img", "fcd403db69f54290b51035d82f835e7b", needed = false)), short = "Lynx"),
        Console("jaguar", "Atari Jaguar", Maker.OTHER, 0xFF7F1F1F, "Atari - Jaguar", listOf("jaguar", "atarijaguar"), setOf("j64", "jag", "rom", "abs", "cof", "prg"), listOf("virtualjaguar"), short = "Jaguar"),
        Console("colecovision", "ColecoVision", Maker.OTHER, 0xFF2D4F7F, "Coleco - ColecoVision", listOf("colecovision", "coleco", "colecocolecovision"), setOf("col", "cv", "rom", "bin"), listOf("gearcoleco"), listOf(Bios("colecovision.rom", "2c66f5911e5b42b8ebe113403548eee7"))),
        Console("3do", "3DO", Maker.OTHER, 0xFF8C6A3A, "The 3DO Company - 3DO", listOf("3do", "the3docompany3do", "panasonic3do"), disc, listOf("opera"), listOf(Bios("panafz10.bin", "51f2f43ae2f3508a14d9f56597e2d3ce", "f47264dd47fe30f73ab3c010015c155b", "8639fd5e549bd6238cfee79e3e749114", needed = false)), zipped = false),
        Console("wonderswan", "WonderSwan", Maker.OTHER, 0xFF4B5E8C, "Bandai - WonderSwan Color", listOf("wonderswan", "wonderswancolor", "ws", "wsc", "wswan", "wswanc", "bandaiwonderswan", "bandaiwonderswancolor"), setOf("ws", "wsc", "pc2"), listOf("mednafen_wswan")),
    )

    private val byId = all.associateBy { it.id }
    fun of(id: String?): Console? = byId[id]

    fun plain(name: String) = name.lowercase().filter { it.isLetterOrDigit() }
    private val byFolder = all.flatMap { c -> c.folders.map { it to c } }.toMap()
    /** The console a folder is named after. */
    fun named(folder: String): Console? = plain(folder).let { p -> byFolder[p] ?: byFolder[p.removeSuffix("roms").removeSuffix("games").removePrefix("roms")] }

    val cores: Map<String, Core> = listOf(
        Core("pcsx2", "LRPS2", listOf("pcsx2_upscale_multiplier", "pcsx2_widescreen_hint", "pcsx2_uncapped_framerate_hint", "pcsx2_renderer", "pcsx2_blending_accuracy", "pcsx2_texture_filtering", "pcsx2_anisotropic_filtering", "pcsx2_deinterlace_mode", "pcsx2_ee_cycle_rate", "pcsx2_ee_cycle_skip", "pcsx2_fastboot", "pcsx2_fastcdvd", "pcsx2_enable_cheats"), 2, "LRPS2", mapOf("pcsx2_renderer" to "Vulkan", "pcsx2_analog_mode1" to "enabled"), "GPL-3.0", vulkan = true, strong = mapOf("pcsx2_upscale_multiplier" to "2x")),
        Core("armsx2", "ARMSX2", listOf("armsx2_upscale", "armsx2_renderer", "armsx2_widescreen_patches", "armsx2_no_interlacing_patches", "armsx2_blending_accuracy", "armsx2_texture_filtering", "armsx2_ee_cycle_rate", "armsx2_ee_cycle_skip", "armsx2_fast_boot"), 2, "LRPS2", licence = "GPL-3.0", vulkan = true),
        Core("swanstation", "SwanStation", listOf("swanstation_GPU_ResolutionScale", "swanstation_GPU_PGXPEnable", "swanstation_GPU_WidescreenHack", "swanstation_GPU_TextureFilter", "swanstation_GPU_TrueColor", "swanstation_GPU_MSAA", "swanstation_Display_AspectRatio", "swanstation_CPU_Overclock", "swanstation_CDROM_ReadSpeedup", "swanstation_BIOS_PatchFastBoot", "swanstation_Controller1_ForceAnalog", "swanstation_GPU_Renderer"), 0, null, mapOf("swanstation_Controller1_ForceAnalog" to "false"), "GPL-3.0", vulkan = true, strong = mapOf("swanstation_GPU_ResolutionScale" to "4")),
        Core("pcsx_rearmed", "PCSX ReARMed", listOf("pcsx_rearmed_neon_enhancement_enable", "pcsx_rearmed_gpu_thread_rendering", "pcsx_rearmed_psxclock", "pcsx_rearmed_dithering", "pcsx_rearmed_frameskip_type")),
        Core("ppsspp", "PPSSPP", listOf("ppsspp_internal_resolution", "ppsspp_backend", "ppsspp_auto_frameskip", "ppsspp_frameskip", "ppsspp_skip_buffer_effects", "ppsspp_texture_scaling_level", "ppsspp_texture_anisotropic_filtering", "ppsspp_locked_cpu_speed", "ppsspp_language", "ppsspp_button_preference"), 1, "PPSSPP", mapOf("ppsspp_internal_resolution" to "1440x816"), vulkan = true, strong = mapOf("ppsspp_internal_resolution" to "1920x1088")),
        Core("dolphin", "Dolphin", listOf("dolphin_efb_scale", "dolphin_widescreen", "dolphin_widescreen_hack", "dolphin_shader_compilation_mode", "dolphin_max_anisotropy", "dolphin_anti_aliasing", "dolphin_cpu_clock_rate", "dolphin_wiimote_default_device", "dolphin_ir_mode", "dolphin_ir_offset", "dolphin_language", "dolphin_cheats_enabled"), 1, "Dolphin", mapOf("dolphin_shader_compilation_mode" to "3", "dolphin_ir_offset" to "27"), vulkan = true, strong = mapOf("dolphin_efb_scale" to "3")),
        Core("mupen64plus_next_gles3", "Mupen64Plus-Next", listOf("mupen64plus-43screensize", "mupen64plus-aspect", "mupen64plus-169screensize", "mupen64plus-BilinearMode", "mupen64plus-MultiSampling", "mupen64plus-FXAA", "mupen64plus-cpucore", "mupen64plus-pak1", "mupen64plus-CountPerOp", "mupen64plus-txHiresEnable"), 1, start = mapOf("mupen64plus-43screensize" to "960x720", "mupen64plus-pak1" to "memory"), strong = mapOf("mupen64plus-43screensize" to "1440x1080")),
        Core("parallel_n64", "ParaLLEl N64", listOf("parallel-n64-screensize", "parallel-n64-aspectratiohint", "parallel-n64-gfxplugin", "parallel-n64-gfxplugin-accuracy", "parallel-n64-cpucore", "parallel-n64-pak1"), 1),
        Core("snes9x", "Snes9x", listOf("snes9x_overscan", "snes9x_aspect", "snes9x_blargg", "snes9x_hires_blend", "snes9x_overclock_superfx", "snes9x_overclock_cycles", "snes9x_reduce_sprite_flicker", "snes9x_region"), licence = "Non-commercial"),
        Core("fceumm", "FCEUmm", listOf("fceumm_palette", "fceumm_overscan_v_top", "fceumm_overscan_v_bottom", "fceumm_aspect", "fceumm_ntsc_filter", "fceumm_nospritelimit", "fceumm_overclocking", "fceumm_region", "fceumm_sndquality")),
        Core("nestopia", "Nestopia", listOf("nestopia_palette", "nestopia_aspect", "nestopia_blargg_ntsc_filter", "nestopia_nospritelimit", "nestopia_overscan_v_top", "nestopia_favored_system")),
        Core("gambatte", "Gambatte", listOf("gambatte_gb_colorization", "gambatte_gb_internal_palette", "gambatte_gbc_color_correction", "gambatte_mix_frames", "gambatte_dark_filter_level", "gambatte_gb_hwmode", "gambatte_rumble_level")),
        Core("mgba", "mGBA", listOf("mgba_color_correction", "mgba_interframe_blending", "mgba_frameskip", "mgba_skip_bios", "mgba_gb_colors", "mgba_sgb_borders", "mgba_audio_low_pass_filter", "mgba_solar_sensor_level"), licence = "MPL-2.0"),
        Core("melondsds", "melonDS DS", listOf("melonds_screen_layout1", "melonds_screen_layout2", "melonds_number_of_screen_layouts", "melonds_threaded_renderer", "melonds_hybrid_ratio", "melonds_screen_gap", "melonds_touch_mode", "melonds_console_mode", "melonds_jit_enable", "melonds_mic_input"), licence = "GPL-3.0"),
        Core("desmume", "DeSmuME", listOf("desmume_screens_layout", "desmume_internal_resolution", "desmume_screens_gap", "desmume_pointer_mouse", "desmume_num_cores", "desmume_frameskip", "desmume_firmware_language"), start = mapOf("desmume_num_cores" to "2")),
        Core("mednafen_vb", "Beetle VB", listOf("vb_color_mode", "vb_3dmode", "vb_anaglyph_preset", "vb_right_analog_to_digital", "vb_cpu_emulation")),
        Core("flycast", "Flycast", listOf("reicast_internal_resolution", "reicast_widescreen_hack", "reicast_widescreen_cheats", "reicast_alpha_sorting", "reicast_anisotropic_filtering", "reicast_auto_skip_frame", "reicast_sh4clock", "reicast_region", "reicast_language", "reicast_hle_bios", "reicast_gdrom_fast_loading"), 1, start = mapOf("reicast_per_content_vmus" to "All VMUs", "reicast_internal_resolution" to "1280x960"), vulkan = true, strong = mapOf("reicast_internal_resolution" to "1440x1080")),
        Core("mednafen_saturn", "Beetle Saturn", listOf("beetle_saturn_region", "beetle_saturn_cart", "beetle_saturn_sh2_interleave", "beetle_saturn_sh2_jit", "beetle_saturn_deinterlacer", "beetle_saturn_mesh_transparency", "beetle_saturn_horizontal_blend", "beetle_saturn_horizontal_overscan", "beetle_saturn_autortc_lang")),
        Core("yabasanshiro", "YabaSanshiro", listOf("yabasanshiro_resolution_mode", "yabasanshiro_addon_cart", "yabasanshiro_sh2coretype", "yabasanshiro_frameskip", "yabasanshiro_polygon_mode", "yabasanshiro_system_language"), 1),
        Core("genesis_plus_gx", "Genesis Plus GX", listOf("genesis_plus_gx_region_detect", "genesis_plus_gx_aspect_ratio", "genesis_plus_gx_overscan", "genesis_plus_gx_blargg_ntsc_filter", "genesis_plus_gx_lcd_filter", "genesis_plus_gx_no_sprite_limit", "genesis_plus_gx_overclock", "genesis_plus_gx_ym2612", "genesis_plus_gx_gg_extra", "genesis_plus_gx_audio_filter"), licence = "Non-commercial"),
        Core("picodrive", "PicoDrive", listOf("picodrive_region", "picodrive_aspect", "picodrive_renderer", "picodrive_sprlim", "picodrive_overclk68k", "picodrive_input1", "picodrive_ggghost", "picodrive_audio_filter"), start = mapOf("picodrive_input1" to "6 button pad"), licence = "Non-commercial"),
        Core("fbneo", "FinalBurn Neo", listOf("fbneo-cpu-speed-adjust", "fbneo-frameskip-type", "fbneo-vertical-mode", "fbneo-resolution", "fbneo-allow-patched-romsets", "fbneo-hiscores", "fbneo-force-60hz", "fbneo-lightgun-crosshair-emulation"), licence = "Non-commercial"),
        Core("mame2003_plus", "MAME 2003-Plus", listOf("mame2003-plus_skip_disclaimer", "mame2003-plus_skip_warnings", "mame2003-plus_display_setup", "mame2003-plus_frameskip", "mame2003-plus_display_artwork", "mame2003-plus_tate_mode"), start = mapOf("mame2003-plus_skip_disclaimer" to "enabled", "mame2003-plus_skip_warnings" to "enabled"), licence = "Non-commercial"),
        Core("mednafen_ngp", "Beetle NeoPop", listOf("ngp_language")),
        Core("mednafen_wswan", "Beetle WonderSwan", listOf("wswan_rotate_display", "wswan_rotate_keymap", "wswan_mono_palette", "wswan_60hz_mode", "wswan_frameskip", "wswan_language")),
        Core("mednafen_pce_fast", "Beetle PCE Fast", listOf("pce_fast_palette", "pce_fast_nospritelimit", "pce_fast_ocmultiplier", "pce_fast_cdspeed", "pce_fast_default_joypad_type_p1", "pce_fast_cdimagecache", "pce_fast_frameskip", "pce_fast_hoverscan")),
        Core("mednafen_pce", "Beetle PCE", listOf("pce_palette", "pce_nospritelimit", "pce_ocmultiplier", "pce_cdspeed", "pce_default_joypad_type_p1", "pce_aspect_ratio")),
        Core("stella", "Stella", listOf("stella_filter", "stella_palette", "stella_phosphor", "stella_crop_hoverscan", "stella_paddle_analog_sensitivity", "stella_console")),
        Core("prosystem", "ProSystem", listOf("prosystem_color_depth", "prosystem_low_pass_filter", "prosystem_gamepad_dual_stick_hack")),
        Core("handy", "Handy", listOf("handy_rot", "handy_lcd_ghosting", "handy_overclock", "handy_refresh_rate", "handy_frameskip"), licence = "Zlib"),
        Core("mednafen_lynx", "Beetle Lynx", listOf("lynx_rot_screen", "lynx_force_60hz")),
        Core("virtualjaguar", "Virtual Jaguar", listOf("virtualjaguar_internal_resolution", "virtualjaguar_true_color", "virtualjaguar_usefastblitter", "virtualjaguar_m68k_clock_scale", "virtualjaguar_risc_clock_scale", "virtualjaguar_pal"), licence = "GPL-3.0"),
        Core("gearcoleco", "Gearcoleco", listOf("gearcoleco_timing", "gearcoleco_aspect_ratio", "gearcoleco_overscan", "gearcoleco_no_sprite_limit", "gearcoleco_up_down_allowed"), licence = "GPL-3.0"),
        Core("opera", "Opera", listOf("opera_cpu_overclock", "opera_high_resolution", "opera_cel_speed", "opera_cd_speed", "opera_region", "opera_nvram_storage", "opera_dsp_threaded"), licence = "Non-commercial"),
    ).associateBy { it.id }
}
