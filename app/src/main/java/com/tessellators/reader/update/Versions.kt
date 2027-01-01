package com.tessellators.reader.update

/** MAJOR.MINOR.PATCH, optionally "-beta". A beta sorts before the final release of the same number. */
data class Version(val major: Int, val minor: Int, val patch: Int, val beta: Boolean) : Comparable<Version> {
    override fun compareTo(other: Version): Int =
        compareValuesBy(this, other, Version::major, Version::minor, Version::patch, { !it.beta })

    override fun toString() = "$major.$minor.$patch" + if (beta) "-beta" else ""

    companion object {
        private val FORMAT = Regex("""v?(\d{1,6})\.(\d{1,6})\.(\d{1,6})(-beta)?""")

        fun parse(text: String): Version? = FORMAT.matchEntire(text)?.destructured?.let { (a, b, c, beta) ->
            Version(a.toInt(), b.toInt(), c.toInt(), beta.isNotEmpty())
        }

        /**
         * The highest version in [tags] that is newer than [installed], or null when up to date.
         * Betas count only while a beta is installed.
         */
        fun newest(installed: String, tags: List<String>): Version? {
            val current = parse(installed.removeSuffix("-debug")) ?: return null
            return tags.mapNotNull(::parse).filter { current.beta || !it.beta }.maxOrNull()?.takeIf { it > current }
        }
    }
}
