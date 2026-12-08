package com.example.pdfreader.data.repo

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.example.pdfreader.data.db.AppDatabase
import com.example.pdfreader.data.db.BookmarkEntity
import com.example.pdfreader.data.db.DocumentEntity
import com.example.pdfreader.parser.DocumentContent
import com.example.pdfreader.parser.DocumentException
import com.example.pdfreader.parser.DocumentLoader
import com.example.pdfreader.parser.DocumentType
import com.example.pdfreader.parser.ReadingPosition
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

sealed interface LoadStatus {
    data object Loading : LoadStatus
    data object Ready : LoadStatus
    data class Failed(val error: DocumentException) : LoadStatus
}

/** A document whose text is loaded (or loading) in memory. */
class OpenDocument(
    val id: Long,
    val content: DocumentContent,
    val status: StateFlow<LoadStatus>,
    internal val job: Job,
)

class DocumentRepository(
    private val context: Context,
    private val db: AppDatabase,
    private val appScope: CoroutineScope,
) {
    private val documents = db.documentDao()
    private val bookmarks = db.bookmarkDao()
    private val loader = DocumentLoader(context)
    private val importDir = File(context.filesDir, "imported").apply { mkdirs() }

    /** Small in-memory cache of opened documents, shared by the reader screen and the player. */
    private val openDocs = LinkedHashMap<Long, OpenDocument>()

    fun observeAll(): Flow<List<DocumentEntity>> = documents.observeAll()
    fun observeRecent(limit: Int = 8): Flow<List<DocumentEntity>> = documents.observeRecent(limit)
    fun observe(id: Long): Flow<DocumentEntity?> = documents.observe(id)
    suspend fun get(id: Long): DocumentEntity? = documents.get(id)

    // ---- import -------------------------------------------------------------------------------

    /**
     * Adds a document picked with the Storage Access Framework (or shared from another app)
     * and returns its id. Persistable permission is taken when available; otherwise the file is
     * copied into private app storage so it can be reopened later. No network access is involved.
     */
    suspend fun import(uri: Uri): Result<Long> = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver
            val (name, size) = queryNameAndSize(uri)
            val mime = resolver.getType(uri)
            val modified = queryLastModified(uri)
            val type = DocumentType.guess(mime, name)

            documents.findByUri(uri.toString())?.let { existing ->
                documents.touch(existing.id)
                return@runCatching existing.id
            }

            val persisted = uri.scheme == ContentResolver.SCHEME_CONTENT && runCatching {
                resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }.isSuccess

            val storedUri: Uri
            val isCopy: Boolean
            if (persisted) {
                storedUri = uri; isCopy = false
            } else {
                documents.findByNameAndSize(name, size)?.takeIf { it.isLocalCopy }?.let { existing ->
                    documents.touch(existing.id)
                    return@runCatching existing.id
                }
                val target = File(importDir, "${System.currentTimeMillis()}_${name.replace(Regex("[^\\w.\\- ]"), "_")}")
                try {
                    resolver.openInputStream(uri).use { input ->
                        requireNotNull(input) { "Cannot open file" }
                        target.outputStream().use { input.copyTo(it) }
                    }
                } catch (e: Exception) {
                    target.delete()
                    throw DocumentException.NotAccessible(e)
                }
                storedUri = Uri.fromFile(target); isCopy = true
            }

            documents.insert(
                DocumentEntity(
                    uri = storedUri.toString(),
                    name = name,
                    type = type.name,
                    mimeType = mime,
                    sizeBytes = size,
                    lastModified = modified,
                    isLocalCopy = isCopy,
                )
            )
        }
    }

    private fun queryNameAndSize(uri: Uri): Pair<String, Long> {
        var name: String? = null
        var size = -1L
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                ?.use { c ->
                    if (c.moveToFirst()) {
                        val ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val si = c.getColumnIndex(OpenableColumns.SIZE)
                        if (ni >= 0) name = c.getString(ni)
                        if (si >= 0 && !c.isNull(si)) size = c.getLong(si)
                    }
                }
        }
        if (name == null) name = uri.lastPathSegment?.substringAfterLast('/') ?: "Document"
        if (size < 0 && uri.scheme == ContentResolver.SCHEME_FILE) size = uri.path?.let { File(it).length() } ?: -1
        return name!! to size
    }

    private fun queryLastModified(uri: Uri): Long = runCatching {
        if (uri.scheme == ContentResolver.SCHEME_FILE) return@runCatching File(uri.path!!).lastModified()
        context.contentResolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_LAST_MODIFIED), null, null, null)
            ?.use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else -1L } ?: -1L
    }.getOrDefault(-1L)

    // ---- loading ------------------------------------------------------------------------------

    /** Returns the in-memory document, starting text extraction if needed. */
    @Synchronized
    fun open(doc: DocumentEntity, password: String? = null): OpenDocument {
        openDocs[doc.id]?.let { existing ->
            val failed = existing.status.value is LoadStatus.Failed
            if (!failed && password == null) {
                openDocs.remove(doc.id); openDocs[doc.id] = existing // LRU bump
                return existing
            }
            existing.job.cancel()
            openDocs.remove(doc.id)
        }
        val content = DocumentContent(doc.id, doc.documentType, doc.pageCount)
        val status = MutableStateFlow<LoadStatus>(LoadStatus.Loading)
        val job = appScope.launch(Dispatchers.IO) {
            try {
                val uri = Uri.parse(doc.uri)
                val fingerprint = currentFingerprint(uri, doc)
                val type = loader.load(uri, doc.documentType, fingerprint, password, content)
                documents.updateInfo(doc.id, content.totalPages, type.name)
                status.value = LoadStatus.Ready
            } catch (e: CancellationException) {
                throw e
            } catch (e: DocumentException) {
                content.markComplete() // release anyone waiting for pages
                status.value = LoadStatus.Failed(e)
            } catch (e: Exception) {
                content.markComplete()
                status.value = LoadStatus.Failed(DocumentException.Corrupted(e.message, e))
            }
        }
        openDocs[doc.id] = OpenDocument(doc.id, content, status, job)
        while (openDocs.size > MAX_OPEN) {
            val eldest = openDocs.entries.first()
            eldest.value.job.cancel()
            openDocs.remove(eldest.key)
        }
        return openDocs[doc.id]!!
    }

    private fun currentFingerprint(uri: Uri, doc: DocumentEntity): DocumentLoader.Fingerprint? {
        if (doc.isLocalCopy) return null // private copy never changes
        val (_, size) = runCatching { queryNameAndSize(uri) }.getOrNull() ?: return null
        if (size < 0) return null
        return DocumentLoader.Fingerprint(size, queryLastModified(uri))
    }

    suspend fun markOpened(id: Long) = documents.touch(id)

    suspend fun savePosition(id: Long, pos: ReadingPosition, totalPages: Int, paragraphsOnPage: Int) {
        val pageFraction = if (paragraphsOnPage > 0) pos.paragraph.toFloat() / paragraphsOnPage else 0f
        val progress = if (totalPages > 0) ((pos.page + pageFraction) / totalPages).coerceIn(0f, 1f) else 0f
        documents.updatePosition(id, pos.page, pos.paragraph, pos.sentence, progress)
    }

    suspend fun delete(doc: DocumentEntity) = withContext(Dispatchers.IO) {
        synchronized(this@DocumentRepository) { openDocs.remove(doc.id)?.job?.cancel() }
        documents.delete(doc)
        loader.deleteCache(doc.id)
        val uri = Uri.parse(doc.uri)
        if (doc.isLocalCopy) {
            uri.path?.let { File(it).delete() }
        } else {
            runCatching {
                context.contentResolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
    }

    /** Writes the extracted text of a document to [target] (a SAF-created file). */
    suspend fun exportText(doc: DocumentEntity, target: Uri): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val open = open(doc)
            val status = open.status.first { it !is LoadStatus.Loading }
            if (status is LoadStatus.Failed) throw status.error
            context.contentResolver.openOutputStream(target, "wt")?.bufferedWriter()?.use { w ->
                open.content.pages.forEachIndexed { i, page ->
                    if (open.content.type == DocumentType.PDF) w.write("--- Page ${i + 1} ---\n\n")
                    page.paragraphs.forEach { w.write(it.text); w.write("\n\n") }
                }
            } ?: error("Cannot write to the selected file")
        }
    }

    // ---- bookmarks ----------------------------------------------------------------------------

    fun observeAllBookmarks() = bookmarks.observeAll()
    fun observeBookmarks(documentId: Long) = bookmarks.observeForDocument(documentId)
    suspend fun addBookmark(documentId: Long, pos: ReadingPosition, snippet: String, note: String? = null) =
        bookmarks.insert(BookmarkEntity(documentId = documentId, page = pos.page, paragraph = pos.paragraph, sentence = pos.sentence, snippet = snippet.take(240), note = note))
    suspend fun deleteBookmark(id: Long) = bookmarks.delete(id)
    suspend fun deleteBookmarkAt(documentId: Long, page: Int, paragraph: Int) = bookmarks.deleteAt(documentId, page, paragraph)

    private companion object {
        const val MAX_OPEN = 3
    }
}
