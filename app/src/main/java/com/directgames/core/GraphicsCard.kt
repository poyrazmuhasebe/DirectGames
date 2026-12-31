package com.directgames.core

/**
 * Another graphics card for games to see: some end at once, or offer less, on a chip they do not know. The idea and
 * the way through DXVK are Bannerlator's (GpuSpoof). It is only a name: nothing gets faster, and a game may then ask
 * for things only that maker's driver has.
 */
data class GraphicsCard(val maker: Maker, val number: String, val title: String) {
    enum class Maker(val title: String, val number: String, val before: String, val gl: String) {
        NVIDIA("NVIDIA", "10de", "NVIDIA ", "NVIDIA Corporation"), AMD("AMD", "1002", "AMD ", "ATI Technologies Inc."), INTEL("Intel", "8086", "Intel(R) ", "Intel")
    }

    val id get() = "${maker.number}:$number"
    /** As Windows names it. */
    val name get() = maker.before + title

    /** DXVK answers for DirectX 8 to 11, and for 12 as well. */
    fun dxvk() = listOf("dxgi", "d3d9").flatMap { listOf("$it.customVendorId = ${maker.number}", "$it.customDeviceId = $number", "$it.customDeviceDesc = \"$name\"") }

    /** For games on Vulkan itself (native/dgvk/src/card.rs) and on OpenGL (Mesa). */
    fun environment() = mapOf("DG_CARD" to "$id:$name", "force_gl_vendor" to maker.gl, "force_gl_renderer" to if (maker == Maker.NVIDIA) "$name/PCIe/SSE2" else name)

    companion object {
        /** The chip as it is. */
        const val OWN = ""

        // Numbers from the PCI ID list.
        val all = """
            NVIDIA 2684 GeForce RTX 4090
            NVIDIA 2786 GeForce RTX 4070
            NVIDIA 2882 GeForce RTX 4060
            NVIDIA 2206 GeForce RTX 3080
            NVIDIA 2484 GeForce RTX 3070
            NVIDIA 2503 GeForce RTX 3060
            NVIDIA 1e87 GeForce RTX 2080
            NVIDIA 1f07 GeForce RTX 2070
            NVIDIA 1f08 GeForce RTX 2060
            NVIDIA 2182 GeForce GTX 1660 Ti
            NVIDIA 2187 GeForce GTX 1650 SUPER
            NVIDIA 1b06 GeForce GTX 1080 Ti
            NVIDIA 1b80 GeForce GTX 1080
            NVIDIA 1b81 GeForce GTX 1070
            NVIDIA 1c03 GeForce GTX 1060 6GB
            NVIDIA 1c82 GeForce GTX 1050 Ti
            NVIDIA 17c8 GeForce GTX 980 Ti
            NVIDIA 13c2 GeForce GTX 970
            NVIDIA 1401 GeForce GTX 960
            NVIDIA 1004 GeForce GTX 780
            NVIDIA 1380 GeForce GTX 750 Ti
            NVIDIA 1180 GeForce GTX 680
            NVIDIA 11c0 GeForce GTX 660
            NVIDIA 1080 GeForce GTX 580
            NVIDIA 06c0 GeForce GTX 480
            NVIDIA 0191 GeForce 8800 GTX
            NVIDIA 0092 GeForce 7800 GT
            NVIDIA 0041 GeForce 6800
            AMD 744c Radeon RX 7900 XTX
            AMD 747e Radeon RX 7800 XT
            AMD 7480 Radeon RX 7600
            AMD 73bf Radeon RX 6800 XT
            AMD 73df Radeon RX 6700 XT
            AMD 73ff Radeon RX 6600 XT
            AMD 731f Radeon RX 5700 XT
            AMD 687f Radeon RX Vega
            AMD 67df Radeon RX 580
            AMD 67ff Radeon RX 560
            AMD 67b1 Radeon R9 290
            AMD 6939 Radeon R9 285
            AMD 6798 Radeon HD 7970
            AMD 6898 Radeon HD 5870
            AMD 9440 Radeon HD 4870
            AMD 163f Custom GPU 0405
            INTEL e20b Arc(TM) B580 Graphics
            INTEL 56a0 Arc(TM) A770 Graphics
            INTEL 9a49 Iris(R) Xe Graphics
            INTEL 4680 UHD Graphics 770
            INTEL 3e91 UHD Graphics 630
            INTEL 5912 HD Graphics 630
            INTEL 1912 HD Graphics 530
            INTEL 0412 HD Graphics 4600
            INTEL 0162 HD Graphics 4000
            INTEL 0126 HD Graphics 3000
        """.trimIndent().lines().map { l -> l.split(' ', limit = 3).let { (m, n, t) -> GraphicsCard(Maker.valueOf(m), n, t) } }

        fun of(id: String?) = all.firstOrNull { it.id == id }
        /** What [game] sees; without one, all games. Null: the chip itself. */
        fun of(game: GameEntry?) = of(game?.card ?: Settings.card.ifEmpty { null } ?: game?.let { Fixes.card(Fixes.of(it)) })

        /**
         * All of it for DXVK as a file, which every version reads; the variable only those from 2.5 on. A file of the
         * game's own would not be read any more, so it comes with it, last, and counts more.
         */
        fun file(config: String?, card: GraphicsCard?, own: String?): String? =
            (config.orEmpty().split(';').map { it.trim() }.filter { it.isNotEmpty() } + card?.dxvk().orEmpty()).takeIf { it.isNotEmpty() }?.let { l -> (l + listOfNotNull(own)).joinToString("\n") + "\n" }
    }
}
