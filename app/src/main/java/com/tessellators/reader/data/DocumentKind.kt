package com.tessellators.reader.data

/** What a file is. The names are stored, so they must not change. */
enum class DocumentKind(val extensions: List<String>, val mimeType: String) {
    Pdf(listOf("pdf"), "application/pdf"),
    Epub(listOf("epub"), "application/epub+zip"),
    Markdown(listOf("md", "markdown", "mdown", "mkd"), "text/markdown");

    fun matches(fileName: String) = fileName.substringAfterLast('.', "").lowercase() in extensions

    /** The name without its ending, for showing. */
    fun titleOf(fileName: String) = if (matches(fileName)) fileName.substringBeforeLast('.').ifEmpty { fileName } else fileName

    fun fileNameOf(name: String) = if (matches(name)) name else "$name.${extensions[0]}"

    companion object {
        fun of(name: String?) = entries.firstOrNull { it.name == name } ?: Pdf

        /**
         * Goes by the content where it is clear, and otherwise by what the other app says. Null is a text or
         * something else that is not for this app; a damaged PDF still counts as one. A Markdown file can write about
         * PDFs, so there only the very start counts.
         */
        fun detect(start: ByteArray, fileName: String, mimeType: String?): DocumentKind? {
            val text = String(start, Charsets.ISO_8859_1)
            val type = mimeType?.lowercase()?.substringBefore(';')?.trim()
            val markdown = Markdown.matches(fileName) || type == Markdown.mimeType || type == "text/x-markdown"
            return when {
                text.startsWith("%PDF-") || !markdown && "%PDF-" in text -> Pdf
                text.startsWith("PK\u0003\u0004") -> Epub.takeIf {
                    Epub.matches(fileName) || type == Epub.mimeType || "mimetypeapplication/epub+zip" in text
                }
                markdown -> Markdown
                Pdf.matches(fileName) || type == Pdf.mimeType || type == "application/x-pdf" -> Pdf
                else -> null
            }
        }
    }
}
