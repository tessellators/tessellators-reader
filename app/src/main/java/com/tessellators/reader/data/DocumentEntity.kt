package com.tessellators.reader.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import com.tessellators.reader.doc.cleanName

/**
 * One row per distinct document, keyed by content fingerprint (not URI), so the same file opened
 * from different apps shares its reading position.
 */
@Entity(tableName = "documents")
data class DocumentEntity(
    @PrimaryKey val fingerprint: String,
    @ColumnInfo(name = "display_name") val displayName: String,
    /** Last URI the file was readable from: a persisted content URI or a file in app cache. */
    val uri: String,
    @ColumnInfo(name = "size_bytes") val sizeBytes: Long,
    @ColumnInfo(name = "page_count") val pageCount: Int = 0,
    @ColumnInfo(name = "last_page") val lastPage: Int = 0,
    /**
     * PDF: the point of [lastPage] at the top left of the viewport, in PDF points, and zoom (0 = never saved).
     * Text: [lastPage] is a block, [pageX] how much has been read (0 to 1) and [pageY] the share of the block above the top.
     */
    @ColumnInfo(name = "page_x") val pageX: Float = 0f,
    @ColumnInfo(name = "page_y") val pageY: Float = 0f,
    val zoom: Float = 0f,
    /** Page mode override for this document (null = global default). */
    @ColumnInfo(name = "page_mode") val pageMode: String? = null,
    /** Path of a private copy when the source URI could not be persisted. */
    @ColumnInfo(name = "cached_path") val cachedPath: String? = null,
    @ColumnInfo(name = "last_opened_at") val lastOpenedAt: Long,
    /** Removed from the Recents list by the user. The file and position are kept. */
    val hidden: Boolean = false,
    /** Kept at the top of Recents, and its private copy is never removed to make room. */
    @ColumnInfo(defaultValue = "0") val pinned: Boolean = false,
    /** Name of a [DocumentKind]. */
    @ColumnInfo(defaultValue = "Pdf") val kind: String = DocumentKind.Pdf.name,
    /** The title that a book gives itself. */
    @ColumnInfo(name = "book_title") val bookTitle: String? = null,
) {
    val type: DocumentKind get() = DocumentKind.of(kind)

    /** As the other app calls the file, without anything that hides its real ending. */
    val fileName: String get() = type.fileNameOf(cleanName(displayName))

    val title: String get() = bookTitle?.let(::cleanName)?.ifEmpty { null } ?: type.titleOf(cleanName(displayName))

    /** Read beyond its beginning. */
    val started: Boolean get() = lastPage > 0 || pageY > 0f
}
