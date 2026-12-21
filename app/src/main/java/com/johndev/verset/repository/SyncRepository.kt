package com.johndev.verset.repository

/**
 * Legacy Firestore sync is deliberately disabled for the v2 local schema.
 * A versioned sync DTO protocol, stable cross-device IDs, tombstones and
 * conflict tests must exist before cloud sync is re-enabled.
 */
class SyncRepository {
    suspend fun syncNow(): Result<Unit> =
        Result.failure(UnsupportedOperationException("Cloud sync is disabled during the database v2 transition."))
}
