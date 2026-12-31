package com.directgames.core

import com.directgames.stores.StoreId

/** What single games need, by itself: the list is text/fixes.txt, from the start script of Valve's Proton. */
object Fixes {
    /** Gives the list; set by the app (and by tests). */
    var read: () -> String = { "" }
    private val table by lazy { parse(read()) }

    /** The kinds by Steam's number and by plain name. */
    internal class Table(val numbers: Map<String, List<String>>, val names: Map<String, List<String>>)

    internal fun parse(text: String): Table {
        val numbers = HashMap<String, List<String>>()
        val names = HashMap<String, List<String>>()
        var what = ""
        for (l in text.lines()) when {
            l.isBlank() || l.startsWith("#") -> {}
            l.startsWith("= ") -> what = l.drop(2).trim()
            else -> {
                val (number, name) = l.substringBefore(' ') to l.substringAfter(' ', "")
                numbers[number] = (numbers[number].orEmpty() + what).distinct()
                plain(name).takeIf { it.isNotEmpty() }?.let { names[it] = names[it].orEmpty() + what }
            }
        }
        return Table(numbers, names)
    }

    /** Copies from other stores write the name a little differently. */
    internal fun plain(name: String) = name.lowercase().replace("™", "").replace("®", "").replace("&", " and ").filter { it.isLetterOrDigit() }

    fun of(game: GameEntry): List<String> = of(game, table)
    internal fun of(game: GameEntry, t: Table): List<String> =
        game.origin?.takeIf { it.store == StoreId.STEAM }?.app?.let { t.numbers[it].orEmpty() }
            ?: t.names[plain(game.title ?: game.name)] ?: t.names[plain(game.name)]
            // Another store may add to the name (Arcanum: Of Steamworks and Magick Obscura); the art finder knows the number.
            ?: game.steam?.let { t.numbers["$it"] }.orEmpty()

    fun variables(fixes: List<String>): Map<String, String> = fixes.filter { it.matches(Regex("[A-Za-z0-9_]+=.*")) }.associate { it.substringBefore('=') to it.substringAfter('=') }
    /** The number of cores a game can take: null = any, 0 = no slow ones. */
    fun cores(fixes: List<String>): Int? = fixes.firstOrNull { it.startsWith("cores ") }?.substringAfter(' ')?.let { it.toIntOrNull() ?: 0 }
    /** The smallest picture a game fits in: its window is larger than that of a smaller screen. */
    fun size(fixes: List<String>): String? = fixes.firstOrNull { it.startsWith("size ") }?.substringAfter(' ')
    /** The graphics card a game has to see (GraphicsCard.id). */
    fun card(fixes: List<String>): String? = fixes.firstOrNull { it.startsWith("card ") }?.substringAfter(' ')
    /** Its first start is black for minutes. */
    fun long(fixes: List<String>) = "long start" in fixes
    fun sync(fixes: List<String>): Sync? = fixes.firstOrNull { it.startsWith("sync ") }?.let { if (it == Sync.MANY) Sync.SERVER else Sync.byId(it.substringAfter(' ')) }
}
