package com.curlewlabs.sqlite

/*
 * The pinned identity of the engine this library packages, and the check a caller runs
 * against it on every open before touching its own tables: a version floor plus an exact
 * source-ID match. A mismatch is a hard failure; there is no retry through the platform's
 * SQLite and no lower-capability mode.
 *
 * Validation needs no native code. The caller reads
 * `SELECT sqlite_version()` and `SELECT sqlite_source_id()` on its own connection and
 * passes the strings in.
 */

data class SQLiteEngineVersion(
    val major: Int,
    val minor: Int,
    val patch: Int,
) : Comparable<SQLiteEngineVersion> {
    override fun compareTo(other: SQLiteEngineVersion): Int =
        compareValuesBy(this, other, SQLiteEngineVersion::major, SQLiteEngineVersion::minor, SQLiteEngineVersion::patch)

    override fun toString(): String = "$major.$minor.$patch"
}

object CurlewSQLiteIdentity {
    private val versionPattern = Regex("([0-9]+)\\.([0-9]+)\\.([0-9]+)")

    // Versions through 3.51.2 can contain SQLite's WAL-reset corruption bug;
    // rejecting them keeps a future journal-mode change from exposing it.
    val minimumVersion = SQLiteEngineVersion(3, 54, 1)
    const val expectedSourceId =
        "2026-10-16 14:45:20 555e07ef33f69a0957d24d8e555b702464a131d6f1607f4c3c1e4551e8e6ca76"

    fun validateRuntimeVersion(version: String): SQLiteEngineVersion {
        val parsed = parse(version)
        if (parsed < minimumVersion) {
            throw CurlewSQLiteIdentityError(
                CurlewSQLiteIdentityError.Reason.VERSION_TOO_OLD,
                version,
                minimumVersion.toString(),
            )
        }
        return parsed
    }

    // The floor can accept a newer version, but only an exact source ID
    // identifies the pinned engine.
    fun validateRuntimeIdentity(version: String, sourceId: String): SQLiteEngineVersion {
        val parsed = validateRuntimeVersion(version)
        if (sourceId != expectedSourceId) {
            throw CurlewSQLiteIdentityError(
                CurlewSQLiteIdentityError.Reason.SOURCE_ID_MISMATCH,
                sourceId,
                expectedSourceId,
            )
        }
        return parsed
    }

    private fun parse(version: String): SQLiteEngineVersion {
        val match = versionPattern.matchEntire(version)
        val components = match?.groupValues?.drop(1)?.map { it.toIntOrNull() }
        if (components == null || components.size != 3 || components.any { it == null }) {
            throw CurlewSQLiteIdentityError(
                CurlewSQLiteIdentityError.Reason.MALFORMED_VERSION,
                version,
                minimumVersion.toString(),
            )
        }
        return SQLiteEngineVersion(
            major = checkNotNull(components[0]),
            minor = checkNotNull(components[1]),
            patch = checkNotNull(components[2]),
        )
    }
}

class CurlewSQLiteIdentityError internal constructor(
    val reason: Reason,
    val reported: String,
    val expected: String,
) : IllegalStateException(
        when (reason) {
            Reason.MALFORMED_VERSION ->
                "Unsupported SQLite version '$reported'; expected major.minor.patch and at least $expected"
            Reason.VERSION_TOO_OLD ->
                "Unsupported SQLite version '$reported'; require at least $expected"
            Reason.SOURCE_ID_MISMATCH ->
                "Unsupported SQLite source id '$reported'; expected '$expected'"
        },
    ) {
    enum class Reason {
        MALFORMED_VERSION,
        VERSION_TOO_OLD,
        SOURCE_ID_MISMATCH,
    }
}
