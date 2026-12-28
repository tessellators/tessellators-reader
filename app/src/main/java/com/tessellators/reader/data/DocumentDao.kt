package com.tessellators.reader.data

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface DocumentDao {
    @Query("SELECT * FROM documents WHERE hidden = 0 ORDER BY pinned DESC, last_opened_at DESC")
    fun recents(): Flow<List<DocumentEntity>>

    /** Also true for removed PDFs, whose position is still kept. */
    @Query("SELECT EXISTS(SELECT 1 FROM documents)")
    fun hasHistory(): Flow<Boolean>

    @Query("SELECT * FROM documents WHERE fingerprint = :fingerprint")
    suspend fun get(fingerprint: String): DocumentEntity?

    @Query("SELECT * FROM documents WHERE hidden = 0 ORDER BY last_opened_at DESC LIMIT 1")
    suspend fun mostRecent(): DocumentEntity?

    @Query("SELECT * FROM documents WHERE cached_path IS NOT NULL")
    suspend fun cached(): List<DocumentEntity>

    @Query("SELECT fingerprint FROM documents WHERE hidden = 1")
    suspend fun hidden(): List<String>

    /** Known and not removed: only then may something about the document be written to storage. */
    @Query("SELECT EXISTS(SELECT 1 FROM documents WHERE fingerprint = :fingerprint AND hidden = 0)")
    suspend fun isListed(fingerprint: String): Boolean

    @Upsert
    suspend fun upsert(doc: DocumentEntity)

    @Query("UPDATE documents SET last_opened_at = :now, hidden = 0 WHERE fingerprint = :fingerprint")
    suspend fun touch(fingerprint: String, now: Long)

    @Query("UPDATE documents SET page_count = :pageCount WHERE fingerprint = :fingerprint")
    suspend fun setPageCount(fingerprint: String, pageCount: Int)

    @Query(
        "UPDATE documents SET last_page = :page, page_x = :x, page_y = :y, zoom = :zoom " +
            "WHERE fingerprint = :fingerprint"
    )
    suspend fun setPosition(fingerprint: String, page: Int, x: Float, y: Float, zoom: Float)

    @Query("UPDATE documents SET book_title = :title WHERE fingerprint = :fingerprint")
    suspend fun setBookTitle(fingerprint: String, title: String?)

    @Query("UPDATE documents SET page_mode = :mode WHERE fingerprint = :fingerprint")
    suspend fun setPageMode(fingerprint: String, mode: String)

    @Query("UPDATE documents SET uri = :uri, cached_path = :path WHERE fingerprint = :fingerprint")
    suspend fun setCachedCopy(fingerprint: String, uri: String, path: String)

    /** The private copy is gone, so the entry can no longer be opened. Position and mode stay. */
    @Query("UPDATE documents SET cached_path = NULL, hidden = 1 WHERE fingerprint = :fingerprint")
    suspend fun forgetCachedCopy(fingerprint: String)

    @Query("UPDATE documents SET hidden = :hidden WHERE fingerprint = :fingerprint")
    suspend fun setHidden(fingerprint: String, hidden: Boolean)

    @Query("UPDATE documents SET pinned = :pinned WHERE fingerprint = :fingerprint")
    suspend fun setPinned(fingerprint: String, pinned: Boolean)

    @Query("DELETE FROM documents WHERE fingerprint = :fingerprint")
    suspend fun delete(fingerprint: String)

    @Query("DELETE FROM documents")
    suspend fun deleteAll()
}
