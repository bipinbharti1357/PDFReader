package com.example.pdfreader.data.db

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.pdfreader.parser.DocumentType
import com.example.pdfreader.parser.ReadingPosition

@Entity(tableName = "documents", indices = [Index(value = ["uri"], unique = true)])
data class DocumentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uri: String,
    val name: String,
    val type: String,
    val mimeType: String?,
    val sizeBytes: Long,
    val lastModified: Long,
    /** True when the file was copied into private app storage (e.g. opened from another app). */
    val isLocalCopy: Boolean,
    val pageCount: Int = 0,
    val lastPage: Int = 0,
    val lastParagraph: Int = 0,
    val lastSentence: Int = 0,
    val progress: Float = 0f,
    val addedAt: Long = System.currentTimeMillis(),
    val lastOpenedAt: Long = System.currentTimeMillis(),
) {
    val documentType: DocumentType get() = DocumentType.fromName(type) ?: DocumentType.TXT
    val lastPosition: ReadingPosition get() = ReadingPosition(lastPage, lastParagraph, lastSentence)
}

@Entity(
    tableName = "bookmarks",
    foreignKeys = [ForeignKey(
        entity = DocumentEntity::class,
        parentColumns = ["id"],
        childColumns = ["documentId"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("documentId")],
)
data class BookmarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val documentId: Long,
    val page: Int,
    val paragraph: Int,
    val sentence: Int,
    val snippet: String,
    val note: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
) {
    val position: ReadingPosition get() = ReadingPosition(page, paragraph, sentence)
}

data class BookmarkWithDocument(
    @Embedded val bookmark: BookmarkEntity,
    val documentName: String,
    val documentType: String,
)
