package com.tessellators.reader.text

import org.commonmark.internal.util.Html5Entities

/** A tag or a run of text. Names are lower case and without a namespace prefix. */
sealed interface Token {
    class Start(val name: String, val attributes: Map<String, String>, val closed: Boolean) : Token
    class End(val name: String) : Token
    class Text(val text: String) : Token
}

/**
 * Splits HTML, XHTML or XML into tags and text. It never fails on broken markup. Document types, comments and
 * processing instructions are skipped, and own entities are not supported, so none of the attacks through them are.
 */
class Tokens(private val source: String) : Iterator<Token> {
    private var at = 0
    private var next: Token? = null

    override fun hasNext(): Boolean {
        while (next == null && at < source.length) next = read()
        return next != null
    }

    override fun next(): Token {
        if (!hasNext()) throw NoSuchElementException()
        return next!!.also { next = null }
    }

    private fun read(): Token? {
        if (source[at] != '<') return text()
        val c = source.getOrElse(at + 1) { ' ' }
        return when {
            source.startsWith("<!--", at) -> skipPast("-->", from = at + 4)
            source.startsWith("<![CDATA[", at) -> {
                val end = source.indexOf("]]>", at).let { if (it < 0) source.length else it }
                Token.Text(source.substring(at + 9, maxOf(at + 9, end).coerceAtMost(source.length))).also { at = minOf(source.length, end + 3) }
            }
            c == '!' -> skipDeclaration()
            c == '?' -> skipPast(">", from = at + 2)
            c == '/' && source.getOrElse(at + 2) { ' ' }.isLetter() -> {
                at += 2
                val name = name()
                skipPast(">", from = at)
                Token.End(name)
            }
            c.isLetter() -> tag()
            else -> { at++; Token.Text("<") }
        }
    }

    private fun skipPast(what: String, from: Int): Token? {
        val end = source.indexOf(what, from)
        at = if (end < 0) source.length else end + what.length
        return null
    }

    /** Document types can hold a list of entities in brackets, with ">" in it. */
    private fun skipDeclaration(): Token? {
        var depth = 0
        while (at < source.length) {
            when (source[at++]) {
                '[' -> depth++
                ']' -> depth--
                '>' -> if (depth <= 0) return null
            }
        }
        return null
    }

    private fun text(): Token {
        val end = source.indexOf('<', at).let { if (it < 0) source.length else it }
        return Token.Text(unescape(source.substring(at, end))).also { at = end }
    }

    private fun name(): String {
        val start = at
        while (at < source.length && !source[at].isWhitespace() && source[at] != '>' && source[at] != '/' && source[at] != '=') at++
        return source.substring(start, at).substringAfterLast(':').lowercase()
    }

    private fun tag(): Token {
        at++
        val name = name()
        val attributes = HashMap<String, String>()
        var closed = false
        while (at < source.length) {
            val c = source[at]
            when {
                c == '>' -> { at++; break }
                c == '/' -> { closed = source.getOrNull(at + 1) == '>'; at++ }
                c.isWhitespace() || c == '=' -> at++
                else -> {
                    val key = name()
                    while (at < source.length && source[at].isWhitespace()) at++
                    val value = if (source.getOrNull(at) == '=') value() else ""
                    if (attributes.size < 100) attributes.putIfAbsent(key, value)
                }
            }
        }
        if (name == "script" && !closed) {
            // Their content is not markup, and nothing here has a use for it.
            val end = source.indexOf("</$name", at, ignoreCase = true)
            at = if (end < 0) source.length else end
        }
        return Token.Start(name, attributes, closed)
    }

    private fun value(): String {
        at++
        while (at < source.length && source[at].isWhitespace()) at++
        val quote = source.getOrNull(at) ?: return ""
        val start: Int
        val end: Int
        if (quote == '"' || quote == '\'') {
            start = at + 1
            end = source.indexOf(quote, start).let { if (it < 0) source.length else it }
            at = minOf(source.length, end + 1)
        } else {
            start = at
            while (at < source.length && !source[at].isWhitespace() && source[at] != '>') at++
            end = at
        }
        return unescape(source.substring(minOf(start, end), end))
    }
}

private val ENTITY = Regex("&(#[0-9]{1,7}|#[xX][0-9a-fA-F]{1,6}|[A-Za-z][A-Za-z0-9]{1,31});")

private fun unescape(s: String): String =
    if ('&' !in s) s else ENTITY.replace(s) { Html5Entities.entityToString(it.value) }
