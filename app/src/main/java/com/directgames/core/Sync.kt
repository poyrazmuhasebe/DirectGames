package com.directgames.core

/** How a game's threads wait for each other. */
enum class Sync(val title: String, val id: String, val environment: Map<String, String>) {
    ESYNC("esync", "esync", mapOf("WINEESYNC" to "1")),
    NTSYNC("ntsync", "ntsync", mapOf("WINENTSYNC" to "1", "WINEESYNC" to "1")),
    SERVER("Wine server", "server", mapOf("WINEESYNC" to "0"));

    companion object {
        val names = setOf("WINEESYNC", "WINENTSYNC", "WINEFSYNC")
        fun byId(id: String?) = entries.firstOrNull { it.id == id }
        /** In the list of what games need: more waiting than esync and ntsync can take, each of theirs is an open file, and Android allows 32768. */
        const val MANY = "sync many"

        /**
         * The Linux Wine takes the fastest it finds by itself, which is one of those two. For a game with too many it is told:
         * fsync, which needs no files, where Android lets apps make its system call ([futexes]), else all by Wine's server.
         */
        fun linux(game: GameEntry, fixes: List<String>, futexes: Boolean = futexes()): Pair<String, Map<String, String>> = when {
            byId(game.sync) == SERVER || MANY in fixes && !futexes -> SERVER.title to mapOf("PROTON_NO_NTSYNC" to "1", "WINEESYNC" to "0", "WINEFSYNC" to "0")
            MANY in fixes -> "fsync" to mapOf("PROTON_NO_NTSYNC" to "1", "WINEESYNC" to "0", "WINEFSYNC" to "1")
            else -> "Wine's choice" to emptyMap()
        }

        /** futex_waitv came with Linux 5.16; Android's filter for apps does not know it, but some devices run without that filter. */
        internal fun futexes(status: String = runCatching { java.io.File("/proc/self/status").readText() }.getOrDefault(""), kernel: String = System.getProperty("os.version").orEmpty()): Boolean {
            val (a, b) = kernel.split('.', '-').map { it.toIntOrNull() ?: 0 }.let { (it.getOrNull(0) ?: 0) to (it.getOrNull(1) ?: 0) }
            return (a > 5 || a == 5 && b >= 16) && Regex("(?m)^Seccomp:\\s*0$").containsMatchIn(status)
        }

        fun of(game: GameEntry) = byId(game.sync) ?: byId(Settings.sync) ?: Fixes.sync(Fixes.of(game)) ?: ESYNC
    }
}
