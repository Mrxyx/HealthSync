package com.healthsync.export

import android.content.ContentResolver
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import java.io.IOException

/** A place to put exported files. Paths look like `summary/2026-12-27.md`. */
interface ExportFolder {
    fun write(path: String, text: String)
    fun delete(path: String)
}

/** The folder the user picked in Android's file picker. */
class DocumentTreeFolder(
    private val resolver: ContentResolver,
    private val tree: Uri
) : ExportFolder {

    /** Document ids by name, per directory. Listing a directory for every file would be slow. */
    private val listings = mutableMapOf<String, MutableMap<String, String>>()
    private val rootId = DocumentsContract.getTreeDocumentId(tree)

    override fun write(path: String, text: String) {
        val (directory, name) = split(path)
        val directoryId = children(rootId)[directory]
            ?: create(rootId, directory, Document.MIME_TYPE_DIR)
        // A generic type stops Android from adding its own extension to the name.
        val fileId = children(directoryId)[name] ?: create(directoryId, name, "application/octet-stream")

        val stream = resolver.openOutputStream(uri(fileId), "wt")
            ?: throw IOException("Cannot write $path")
        stream.use { it.write(text.toByteArray()) }
    }

    override fun delete(path: String) {
        val (directory, name) = split(path)
        val directoryId = children(rootId)[directory] ?: return
        val fileId = children(directoryId)[name] ?: return
        if (!DocumentsContract.deleteDocument(resolver, uri(fileId))) throw IOException("Cannot delete $path")
        children(directoryId).remove(name)
    }

    private fun split(path: String) = path.substringBefore('/') to path.substringAfter('/')

    private fun uri(documentId: String) = DocumentsContract.buildDocumentUriUsingTree(tree, documentId)

    private fun create(parentId: String, name: String, mimeType: String): String {
        val created = DocumentsContract.createDocument(resolver, uri(parentId), mimeType, name)
            ?: throw IOException("Cannot create $name")
        return DocumentsContract.getDocumentId(created).also { children(parentId)[name] = it }
    }

    private fun children(parentId: String) = listings.getOrPut(parentId) {
        val names = mutableMapOf<String, String>()
        val cursor = resolver.query(
            DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId),
            arrayOf(Document.COLUMN_DISPLAY_NAME, Document.COLUMN_DOCUMENT_ID),
            null as Bundle?,
            null
        ) ?: throw IOException("Cannot list the export folder")
        cursor.use { while (it.moveToNext()) names[it.getString(0)] = it.getString(1) }
        names
    }
}
