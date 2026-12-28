package com.directgames.core

/**
 * What can be tried on phones with a Mali graphics chip; on others nothing of it is shown or used.
 * The first three our own Vulkan part does for any driver, the rest only PanVK drivers know, and not
 * all of them. After Bannerlator and the read-me of FristOneRR's driver.
 */
enum class Mali(val title: String, private val variable: String, val usual: String, vararg val choices: Pair<String, String>, val panvk: Boolean = false) {
    /** How textures packed for a PC get to a chip that cannot read them (native/dgvk/src/textures.rs). */
    TEXTURES("Textures", "DG_TEXTURES", "", "" to "Automatic", "small" to "Small", "plain" to "Best picture", "cpu" to "By the processor", "none" to "None (by the driver)"),
    MEMORY("Graphics memory", "DG_MEMORY", "", "" to "Automatic", "512" to "512 MB", "1024" to "1 GB", "2048" to "2 GB", "3072" to "3 GB", "4096" to "4 GB", "6144" to "6 GB"),
    HIDDEN("Hidden driver features", "DG_HIDE", ""),
    STENCIL("Fix black triangles", "PANVK_STENCIL_LATE", "off", panvk = true),
    GEOMETRY("Geometry memory", "PANVK_POLY_HEAP_MB", "", "" to "Automatic", "32" to "32 MB", "64" to "64 MB", "128" to "128 MB", "256" to "256 MB", panvk = true),
    TILES("Tile memory", "PANVK_TILER_HEAP_MB", "", "" to "Automatic", "64" to "64 MB", "128" to "128 MB", "256" to "256 MB", "1024" to "1 GB", panvk = true),
    JOBS("Job size", "PANVK_ATOM_STRIDE", "", "" to "Automatic", "56" to "56", "64" to "64", panvk = true);

    val isSwitch get() = usual == "off"
    /** What counts for [game]; without one, the general choice. */
    fun of(game: GameEntry?) = game?.mali?.get(this) ?: Settings.mali(this) ?: usual

    companion object {
        val here get() = Phone.current.family == Phone.Family.MALI
        /** By its name or its file's: FristOneRR's calls itself only that. */
        fun isPanvk(driver: Part?) = driver != null && (driver.name.contains("panvk", true) || Components.driverFile(driver.dir)?.name?.contains(Regex("(?i)panfrost|panvk")) == true)
        /** Those that do something with [driver]. */
        fun with(driver: Part?) = entries.filter { !it.panvk || isPanvk(driver) }

        /** Leaving textures to the driver is for those that convert them themselves; with others games would not start. */
        private fun fits(m: Mali, v: String, driver: Part?) = m != TEXTURES || v != "none" || isPanvk(driver)
        fun choices(m: Mali, driver: Part?) = m.choices.filter { fits(m, it.first, driver) }

        /** Driver features games can do without, by the names of their extensions. */
        val features = listOf(
            "Pipeline libraries" to "VK_EXT_graphics_pipeline_library", "Dynamic state 3" to "VK_EXT_extended_dynamic_state3", "Descriptor buffers" to "VK_EXT_descriptor_buffer",
            "Dynamic rendering" to "VK_KHR_dynamic_rendering", "Host image copy" to "VK_EXT_host_image_copy",
        )

        /** What counts for [game] with this driver. */
        private fun now(m: Mali, game: GameEntry?, driver: Part?) = m.of(game).takeIf { fits(m, it, driver) } ?: m.usual
        fun changed(game: GameEntry?, driver: Part?) = with(driver).count { now(it, game, driver) != it.usual }

        fun environment(game: GameEntry?, driver: Part?) = if (here) environment(with(driver)) { now(it, game, driver) } else emptyMap()

        internal fun environment(all: List<Mali>, of: (Mali) -> String) = buildMap {
            for (m in all) of(m).takeIf { it != m.usual }?.let { put(m.variable, if (m.isSwitch) "1" else it) }
        }
    }
}
