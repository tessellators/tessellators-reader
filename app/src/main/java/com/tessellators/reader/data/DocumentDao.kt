package com.tessellators.reader.data

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface DocumentDao {
    @Query("SELECT * FROM documents WHERE hidden = 0 ORDER BY last_opened_at DESC")
    fun recents(): Flow<List<DocumentEntity>>

    @Query("SELECT * FROM documents WHERE fingerprint = :fingerprint")
    suspend fun get(fingerprint: String): DocumentEntity?

    @Query("SELECT * FROM documents WHERE hidden = 0 ORDER BY last_opened_at DESC LIMIT 1")
    suspend fun mostRecent(): DocumentEntity?

    @Upsert
    suspend fun upsert(doc: DocumentEntity)

    @Query("UPDATE documents SET page_count = :pageCount WHERE fingerprint = :fingerprint")
    suspend fun setPageCount(fingerprint: String, pageCount: Int)

    @Query("UPDATE documents SET hidden = :hidden WHERE fingerprint = :fingerprint")
    suspend fun setHidden(fingerprint: String, hidden: Boolean)
}
