package by.kbp.schedule

internal data class PairEntry(
    val subject: String,
    val details: String,
    val room: String,
    val added: Boolean,
    val before: String
)

internal data class PairRow(val number: Int, val entry: PairEntry, val first: Boolean)

internal fun pairRows(slots: Map<Int, List<PairEntry>>): List<PairRow> =
    slots.toSortedMap().flatMap { (number, entries) ->
        entries.mapIndexed { i, entry -> PairRow(number, entry, i == 0) }
    }

private val removedLesson = Regex(
    """(?<![\p{L}\d])урок[\s\u00A0]+снят(?![\p{L}\d])""", RegexOption.IGNORE_CASE
)

internal fun String.pairWording(): String = removedLesson.replace(this, "Пара снята")

// Some KBP rows omit the space between the surname and dotted initials.
private val attachedInitial = Regex("""(?<=\p{Ll})(?=\p{Lu}\.)""")
internal fun String.spaceInitials() = attachedInitial.replace(this, " ")

internal fun String.comparisonKey() = lowercase().replace('ё','е')
    .filterNot { it.isWhitespace() || it == '.' }
