package com.example.pdfreader.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface DocumentDao {
    @Query("SELECT * FROM documents ORDER BY lastOpenedAt DESC")
    fun observeAll(): Flow<List<DocumentEntity>>

    @Query("SELECT * FROM documents ORDER BY lastOpenedAt DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<DocumentEntity>>

    @Query("SELECT * FROM documents WHERE id = :id")
    fun observe(id: Long): Flow<DocumentEntity?>

    @Query("SELECT * FROM documents WHERE id = :id")
    suspend fun get(id: Long): DocumentEntity?

    @Query("SELECT * FROM documents WHERE uri = :uri LIMIT 1")
    suspend fun findByUri(uri: String): DocumentEntity?

    @Query("SELECT * FROM documents WHERE name = :name AND sizeBytes = :size LIMIT 1")
    suspend fun findByNameAndSize(name: String, size: Long): DocumentEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(doc: DocumentEntity): Long

    @Update
    suspend fun update(doc: DocumentEntity)

    @Query("UPDATE documents SET lastPage = :page, lastParagraph = :paragraph, lastSentence = :sentence, progress = :progress WHERE id = :id")
    suspend fun updatePosition(id: Long, page: Int, paragraph: Int, sentence: Int, progress: Float)

    @Query("UPDATE documents SET lastOpenedAt = :time WHERE id = :id")
    suspend fun touch(id: Long, time: Long = System.currentTimeMillis())

    @Query("UPDATE documents SET pageCount = :pages, type = :type WHERE id = :id")
    suspend fun updateInfo(id: Long, pages: Int, type: String)

    @Delete
    suspend fun delete(doc: DocumentEntity)
}

@Dao
interface BookmarkDao {
    @Query(
        "SELECT b.*, d.name AS documentName, d.type AS documentType FROM bookmarks b " +
            "JOIN documents d ON d.id = b.documentId ORDER BY b.createdAt DESC"
    )
    fun observeAll(): Flow<List<BookmarkWithDocument>>

    @Query("SELECT * FROM bookmarks WHERE documentId = :documentId ORDER BY page, paragraph, sentence")
    fun observeForDocument(documentId: Long): Flow<List<BookmarkEntity>>

    @Insert
    suspend fun insert(bookmark: BookmarkEntity): Long

    @Query("DELETE FROM bookmarks WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM bookmarks WHERE documentId = :documentId AND page = :page AND paragraph = :paragraph")
    suspend fun deleteAt(documentId: Long, page: Int, paragraph: Int)
}
