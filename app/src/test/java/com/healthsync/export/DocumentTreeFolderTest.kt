package com.healthsync.export

import android.app.Application
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.DocumentsProvider
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33])
class DocumentTreeFolderTest {

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val root = File(context.filesDir, "tree").apply { mkdirs() }

    @Before
    fun startProvider() {
        TestDocuments.root = root
        Robolectric.buildContentProvider(TestDocuments::class.java).create(ProviderInfo().apply {
            authority = AUTHORITY
            exported = true
            grantUriPermissions = true
            readPermission = android.Manifest.permission.MANAGE_DOCUMENTS
            writePermission = android.Manifest.permission.MANAGE_DOCUMENTS
        })
    }

    private fun folder() = DocumentTreeFolder(
        context.contentResolver, DocumentsContract.buildTreeDocumentUri(AUTHORITY, "root")
    )

    @Test
    fun `files keep their exact name and are replaced, not duplicated`() {
        folder().apply {
            write("records/2026-12.jsonl", "a long first version")
            write("records/2026-11.jsonl", "november")
        }
        folder().write("records/2026-12.jsonl", "短")

        assertEquals(listOf("2026-11.jsonl", "2026-12.jsonl"), File(root, "records").list()!!.sorted())
        assertEquals("短", File(root, "records/2026-12.jsonl").readText())
    }

    @Test
    fun `deleting works and ignores files that are not there`() {
        folder().write("summary/2026-12-27.md", "x")
        folder().delete("summary/2026-12-27.md")
        folder().delete("summary/2026-12-27.md")
        folder().delete("routes/none.gpx")
        assertFalse(File(root, "summary/2026-12-27.md").exists())
    }

    /** A documents provider over a plain directory. Ids are paths, starting with "root". */
    class TestDocuments : DocumentsProvider() {
        override fun onCreate() = true
        private fun file(id: String) = File(root, id.removePrefix("root").removePrefix("/"))

        override fun isChildDocument(parentDocumentId: String, documentId: String) =
            documentId.startsWith(parentDocumentId)

        override fun createDocument(parentDocumentId: String, mimeType: String, displayName: String): String {
            val file = File(file(parentDocumentId), displayName)
            check(if (mimeType == Document.MIME_TYPE_DIR) file.mkdir() else file.createNewFile())
            return "$parentDocumentId/$displayName"
        }

        override fun deleteDocument(documentId: String) = check(file(documentId).delete())

        override fun queryChildDocuments(parentDocumentId: String, projection: Array<String>, sortOrder: String?): Cursor =
            MatrixCursor(arrayOf(Document.COLUMN_DISPLAY_NAME, Document.COLUMN_DOCUMENT_ID)).apply {
                file(parentDocumentId).list().orEmpty().forEach { addRow(arrayOf(it, "$parentDocumentId/$it")) }
            }

        override fun openDocument(documentId: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor =
            ParcelFileDescriptor.open(file(documentId), ParcelFileDescriptor.parseMode(mode))

        override fun queryRoots(projection: Array<String>?): Cursor = MatrixCursor(emptyArray())
        override fun queryDocument(documentId: String, projection: Array<String>?): Cursor = MatrixCursor(emptyArray())

        companion object {
            lateinit var root: File
        }
    }

    private companion object {
        const val AUTHORITY = "com.healthsync.test.documents"
    }
}
