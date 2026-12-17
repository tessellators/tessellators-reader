package com.tessellators.reader.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * One row per distinct PDF, keyed by content fingerprint (not URI), so the same file opened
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
    /** Position inside [lastPage] in PDF points, and zoom. Used from milestone 2. */
    @ColumnInfo(name = "page_x") val pageX: Float = 0f,
    @ColumnInfo(name = "page_y") val pageY: Float = 0f,
    val zoom: Float = 0f,
    /** Page mode override for this document (null = global default). Used from milestone 4. */
    @ColumnInfo(name = "page_mode") val pageMode: String? = null,
    /** Path of a private copy when the source URI could not be persisted. Used from milestone 2. */
    @ColumnInfo(name = "cached_path") val cachedPath: String? = null,
    @ColumnInfo(name = "last_opened_at") val lastOpenedAt: Long,
    /** Removed from the Recents list by the user. The file and position are kept. */
    val hidden: Boolean = false,
)
