package com.directgames.play

import com.directgames.core.Settings
import com.directgames.core.Words
import java.util.Locale

/**
 * The letters of the keyboard on the other screen (ui/DeckPages.kt). A Windows game knows an American keyboard: the
 * letters from A to Z are keys there, all others go to it as text. Languages that need more than one key for a sign
 * are left to the phone's own keyboard.
 */
object Board {
    val english = listOf("QWERTYUIOP", "ASDFGHJKL", "ZXCVBNM")

    /** By the names of [Words.languages]. */
    val others = linkedMapOf(
        "ar" to listOf("ضصثقفغعهخحجد", "شسيبلاتنمكط", "ئءؤرىةوزظذأإآ"),
        "bg" to listOf("ЯВЕРТЪУИОПШЩ", "АСДФГХЙКЛЧЮ", "ЗЬЦЖБНМ"),
        "cs" to listOf("QWERTZUIOPÚŮÓĎ", "ASDFGHJKLÁÉÍŇŤ", "YXCVBNMĚŠČŘŽÝ"),
        "da" to listOf("QWERTYUIOPÅ", "ASDFGHJKLÆØ", "ZXCVBNM"),
        "de" to listOf("QWERTZUIOPÜ", "ASDFGHJKLÖÄ", "YXCVBNMß"),
        "el" to listOf("ςΕΡΤΥΘΙΟΠΆΈ", "ΑΣΔΦΓΗΞΚΛΉΊ", "ΖΧΨΩΒΝΜΌΎΏ"),
        "es" to listOf("QWERTYUIOPÜ", "ASDFGHJKLÑÁ", "ZXCVBNMÉÍÓÚ"),
        "fi" to listOf("QWERTYUIOPÅ", "ASDFGHJKLÖÄ", "ZXCVBNM"),
        "fr" to listOf("AZERTYUIOPÉÈ", "QSDFGHJKLMÙ", "WXCVBNÇÀÊÂÔ"),
        "hu" to listOf("QWERTZUIOPŐÚ", "ASDFGHJKLÉÁŰ", "YXCVBNMÍÖÜÓ"),
        "it" to listOf("QWERTYUIOPÈÉ", "ASDFGHJKLÒÀ", "ZXCVBNMÙÌ"),
        "nb" to listOf("QWERTYUIOPÅ", "ASDFGHJKLØÆ", "ZXCVBNM"),
        "pl" to listOf("QWERTYUIOPÓ", "ASDFGHJKLŁĄĘ", "ZXCVBNMŻŹĆŃŚ"),
        "pt-BR" to listOf("QWERTYUIOPÃÕÔ", "ASDFGHJKLÇÁÂÀ", "ZXCVBNMÉÊÍÓÚ"),
        "ro" to listOf("QWERTYUIOPĂÎ", "ASDFGHJKLȘȚ", "ZXCVBNMÂ"),
        "ru" to listOf("ЙЦУКЕНГШЩЗХЪ", "ФЫВАПРОЛДЖЭ", "ЯЧСМИТЬБЮЁ"),
        "sv" to listOf("QWERTYUIOPÅ", "ASDFGHJKLÖÄ", "ZXCVBNM"),
        "tr" to listOf("QWERTYUIOPĞÜ", "ASDFGHJKLŞİ", "ZXCVBNMÖÇ"),
        "uk" to listOf("ЙЦУКЕНГШЩЗХЇ", "ФІВАПРОЛДЖЄ", "ЯЧСМИТЬБЮҐ"),
    )

    /** One name for the languages that differ only by country. */
    internal fun of(language: String): String? = when (language) { "es-419" -> "es"; "pt-PT" -> "pt-BR"; else -> language.takeIf { it in others } }

    fun name(id: String) = Words.languages[id].orEmpty().substringBefore(" (")

    /** The language beside English: the user's choice, else the one the app or the phone speaks, if there are letters for it. */
    val other: String? get() = Settings.boardLanguage.takeIf { it in others } ?: of(Words.language) ?: of(Words.nearest(Locale.getDefault()))

    /** What a key writes in a game; null: it is a key there. */
    fun text(c: Char, language: String, big: Boolean): String? {
        // The Turkish I has no dot, and that is no key an American keyboard has.
        if (c in 'A'..'Z' && !(language == "tr" && c == 'I')) return null
        val at = Locale.forLanguageTag(language)
        return if (big) (if (c == 'ß') "ẞ" else "$c".uppercase(at)) else "$c".lowercase(at)
    }
}
