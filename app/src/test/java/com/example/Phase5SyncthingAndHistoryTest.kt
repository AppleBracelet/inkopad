package com.example

import com.example.codec.InkopadDocument
import com.example.codec.SvgDocumentCodec
import com.example.data.SyncthingFolderManager
import com.example.data.VersionHistoryManager
import com.example.model.DocumentPage
import com.example.model.InkStroke
import com.example.model.StrokePoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class Phase5SyncthingAndHistoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun syncthingFileClassifier_detectsTempConflictAndPortableFilesCorrectly() {
        assertTrue(SyncthingFolderManager.isIncompleteSyncthingTempFile(".syncthing.Nota__1234abcd.inkopad.svg.tmp"))
        assertTrue(SyncthingFolderManager.isIncompleteSyncthingTempFile("~syncthing~Nota.inkopad.svg.tmp"))
        assertFalse(SyncthingFolderManager.isInkopadSourceFile(".syncthing.Nota__1234abcd.inkopad.svg.tmp"))

        val conflictName = "Esquema__a1b2c3d4.sync-conflict-20261212-030000-ABC1234.inkopad.svg"
        assertTrue(SyncthingFolderManager.isSyncthingConflictFile(conflictName))
        assertTrue(SyncthingFolderManager.isInkopadSourceFile(conflictName))

        val normalName = SyncthingFolderManager.buildPortableFileName("Mi Esquema: Fase 5?", "a1b2c3d4-9999-4444")
        assertTrue(normalName.endsWith(".inkopad.svg"))
        assertFalse(normalName.contains(":"))
        assertFalse(normalName.contains("?"))
        assertTrue(SyncthingFolderManager.isInkopadSourceFile(normalName))
        assertFalse(SyncthingFolderManager.isSyncthingConflictFile(normalName))

        assertTrue(SyncthingFolderManager.isUnsafeNoteAppInternalUri("content://com.android.externalstorage/tree/primary:Android/data/net.cozic.joplin"))
        assertTrue(SyncthingFolderManager.isUnsafeNoteAppInternalUri("content://com.android.externalstorage/tree/primary:Android/data/com.getupnote.android"))
        assertFalse(SyncthingFolderManager.isUnsafeNoteAppInternalUri("content://com.android.externalstorage/tree/primary:Documents/SyncthingInkopad"))
    }

    @Test
    fun versionHistoryManager_savesDeduplicatesPrunesAndRestoresOlderVersions() {
        val manager = VersionHistoryManager(tempFolder.root)
        val docId = "doc-hist-001"

        fun makeDoc(strokeCount: Int): InkopadDocument {
            val strokes = (1..strokeCount).map { idx ->
                InkStroke(
                    id = "s-$idx",
                    points = listOf(StrokePoint(idx * 10f, 10f), StrokePoint(idx * 10f + 20f, 30f)),
                    colorArgb = 0xFF111111L,
                    widthDp = 4f
                )
            }
            return InkopadDocument(
                documentId = docId,
                title = "Diagrama Historia",
                createdAtMs = 1700000000000L,
                updatedAtMs = 1700000000000L,
                pages = listOf(DocumentPage(id = "page-1", strokes = strokes))
            )
        }

        val v1 = manager.saveBackupVersionSync(makeDoc(1), reason = "guardado", maxVersionsPerDoc = 2)
        assertNotNull(v1)
        // Identical content must be deduplicated cleanly
        manager.saveBackupVersionSync(makeDoc(1), reason = "guardado", maxVersionsPerDoc = 2)
        assertEquals(1, manager.listVersionsSync(docId).size)

        Thread.sleep(15)
        val v2 = manager.saveBackupVersionSync(makeDoc(2), reason = "guardado", maxVersionsPerDoc = 2)
        assertNotNull(v2)
        assertEquals(2, manager.listVersionsSync(docId).size)

        Thread.sleep(15)
        val v3 = manager.saveBackupVersionSync(makeDoc(3), reason = "remoto", maxVersionsPerDoc = 2)
        assertNotNull(v3)
        // Pruned to maxVersionsPerDoc = 2 (keeps v3 and v2)
        val versions = manager.listVersionsSync(docId)
        assertEquals(2, versions.size)
        assertEquals(3, versions[0].strokeCount)
        assertEquals(2, versions[1].strokeCount)

        // Restore v2 and verify exact editable strokes
        val restored = manager.loadVersionSync(docId, versions[1].fileName)
        assertNotNull(restored)
        assertEquals(2, restored!!.totalStrokeCount)
        assertEquals("s-2", restored.activePage.strokes[1].id)
    }

    @Test
    fun sha256Hash_detectsExternalModification() {
        val baseDoc = InkopadDocument(
            documentId = "doc-hash-1",
            title = "Sync Test",
            createdAtMs = 1700000000000L,
            updatedAtMs = 1700000000000L,
            pages = listOf(
                DocumentPage(
                    strokes = listOf(
                        InkStroke("s1", listOf(StrokePoint(10f, 10f), StrokePoint(50f, 50f)), 0xFF111111L, 4f)
                    )
                )
            )
        )
        val editedOnOtherDevice = baseDoc.copy(
            pages = listOf(
                DocumentPage(
                    strokes = listOf(
                        InkStroke("s1", listOf(StrokePoint(10f, 10f), StrokePoint(51f, 50f)), 0xFF111111L, 4f)
                    )
                )
            )
        )
        val h1 = VersionHistoryManager.sha256Hex(SvgDocumentCodec.encodeToSvg(baseDoc).toByteArray(Charsets.UTF_8))
        val h2 = VersionHistoryManager.sha256Hex(SvgDocumentCodec.encodeToSvg(editedOnOtherDevice).toByteArray(Charsets.UTF_8))
        assertNotEquals("External 1px change must produce a different SHA-256 hash", h1, h2)
    }
}
