package com.tessellators.reader.text

/** The few properties that carry meaning. Null means that the rule says nothing about it. */
data class Look(
    val bold: Boolean? = null,
    val italic: Boolean? = null,
    val hidden: Boolean? = null,
    val align: Alignment? = null,
    val script: SpanStyle? = null,
) {
    fun then(other: Look?) = if (other == null) this else Look(
        other.bold ?: bold, other.italic ?: italic, other.hidden ?: hidden, other.align ?: align, other.script ?: script,
    )
}

/**
 * Reads from the style sheets of a book only what italic, bold, centred and hidden text needs, because many books mark
 * these with classes alone. Fonts, colours, sizes and addresses are ignored, so a style sheet can load nothing.
 */
class Css {
    private val rules = HashMap<String, Look>()

    fun add(sheet: String) {
        val css = withoutComments(sheet)
        var at = 0
        while (at < css.length && rules.size < MAX_RULES) {
            val open = css.indexOf('{', at)
            if (open < 0) return
            // A statement such as @import ends with a semicolon and has no block.
            val selector = css.substring(at, open).substringAfterLast(';').trim()
            if (selector.startsWith("@")) {
                at = endOfBlock(css, open)
                continue
            }
            val close = css.indexOf('}', open).let { if (it < 0) css.length else it }
            val look = declarations(css.substring(open + 1, close))
            if (look != NOTHING) selector.split(',').map { it.trim().lowercase() }.filter(SIMPLE::matches).forEach { s ->
                rules[s] = (rules[s] ?: NOTHING).then(look)
            }
            at = minOf(css.length, close + 1)
        }
    }

    private fun withoutComments(css: String) = buildString {
        var at = 0
        while (at < css.length) {
            val open = css.indexOf("/*", at).let { if (it < 0) css.length else it }
            append(css, at, open)
            val close = css.indexOf("*/", open + 2)
            at = if (close < 0) css.length else close + 2
        }
    }

    private fun endOfBlock(css: String, open: Int): Int {
        var depth = 0
        for (i in open until css.length) {
            if (css[i] == '{') depth++
            if (css[i] == '}' && --depth == 0) return i + 1
        }
        return css.length
    }

    fun of(tag: String, attributes: Map<String, String>): Look {
        var look = rules[tag] ?: NOTHING
        val classes = attributes["class"].orEmpty().lowercase().split(' ', '\n', '\t').filter { it.isNotEmpty() }.take(20)
        classes.forEach { look = look.then(rules[".$it"]) }
        classes.forEach { look = look.then(rules["$tag.$it"]) }
        return look.then(attributes["style"]?.let(::declarations))
    }

    private fun declarations(text: String): Look {
        var look = NOTHING
        for (part in text.split(';')) {
            val value = part.substringAfter(':', "").substringBefore('!').trim().lowercase()
            when (part.substringBefore(':').trim().lowercase()) {
                "font-weight" -> look = look.copy(bold = value == "bold" || value == "bolder" || (value.toIntOrNull() ?: 0) >= 600)
                "font-style" -> look = look.copy(italic = value == "italic" || value == "oblique")
                "display" -> look = look.copy(hidden = value == "none")
                "text-align" -> look = look.copy(align = alignment(value))
                "vertical-align" -> look = look.copy(
                    script = when (value) { "super" -> SpanStyle.Super; "sub" -> SpanStyle.Sub; else -> null }
                )
            }
        }
        return look
    }

    companion object {
        private const val MAX_RULES = 20_000
        private val NOTHING = Look()
        private val SIMPLE = Regex("[a-z0-9]*(\\.[\\w-]+)?")

        fun alignment(value: String?): Alignment? = when (value?.lowercase()) {
            "center" -> Alignment.Center
            "right", "end" -> Alignment.End
            "left", "start", "justify" -> Alignment.Start
            else -> null
        }
    }
}
