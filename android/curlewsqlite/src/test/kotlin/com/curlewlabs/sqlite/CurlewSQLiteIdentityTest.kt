package com.curlewlabs.sqlite

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class CurlewSQLiteIdentityTest {
    @Test
    fun acceptsMinimumAndNewerCanonicalVersions() {
        assertEquals(
            SQLiteEngineVersion(3, 54, 1),
            CurlewSQLiteIdentity.validateRuntimeVersion("3.54.1"),
        )
        assertEquals(
            SQLiteEngineVersion(4, 0, 1),
            CurlewSQLiteIdentity.validateRuntimeVersion("4.0.1"),
        )
    }

    // The combined check must enforce the floor even when the source ID matches.
    @Test
    fun rejectsVersionImmediatelyBelowTheFloor() {
        val failure =
            assertThrows(CurlewSQLiteIdentityError::class.java) {
                CurlewSQLiteIdentity.validateRuntimeIdentity("3.54.0", CurlewSQLiteIdentity.expectedSourceId)
            }

        assertEquals(CurlewSQLiteIdentityError.Reason.VERSION_TOO_OLD, failure.reason)
        assertEquals("3.54.0", failure.reported)
        assertEquals(CurlewSQLiteIdentity.minimumVersion.toString(), failure.expected)
    }

    // A malformed engine report is an unexpected engine, not a
    // version that can safely proceed to open a database.
    @Test
    fun rejectsMalformedVersionWithoutPartialParsing() {
        val failure =
            assertThrows(CurlewSQLiteIdentityError::class.java) {
                CurlewSQLiteIdentity.validateRuntimeVersion("3.37")
            }

        assertEquals(CurlewSQLiteIdentityError.Reason.MALFORMED_VERSION, failure.reason)
        assertEquals("3.37", failure.reported)
    }

    // The version string alone cannot distinguish an OS engine or a rebuilt
    // binary with different patches from the pinned sqlite.org artifact.
    @Test
    fun rejectsDifferentEngineIdentity() {
        val sourceId = "2026-06-26 20:14:12 different-source-id"
        val failure =
            assertThrows(CurlewSQLiteIdentityError::class.java) {
                CurlewSQLiteIdentity.validateRuntimeIdentity(CurlewSQLiteIdentity.minimumVersion.toString(), sourceId)
            }

        assertEquals(CurlewSQLiteIdentityError.Reason.SOURCE_ID_MISMATCH, failure.reason)
        assertEquals(sourceId, failure.reported)
        assertEquals(CurlewSQLiteIdentity.expectedSourceId, failure.expected)
    }
}
