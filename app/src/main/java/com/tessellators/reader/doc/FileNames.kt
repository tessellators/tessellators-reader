package com.tessellators.reader.doc

/** Marks that turn the direction of text around. In a name they can make its ending look like another one. */
private val DIRECTION = setOf('\u061C', '\u200E', '\u200F') + ('\u202A'..'\u202E') + ('\u2066'..'\u2069')

/** A name from outside, safe to show: what it looks like is what it is. */
fun cleanName(name: String): String = name.filterNot { it.isISOControl() || it in DIRECTION }.trim()
