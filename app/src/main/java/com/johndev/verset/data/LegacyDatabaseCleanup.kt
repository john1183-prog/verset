package com.johndev.verset.data

import android.content.Context

/**
 * Removes the pre-redesign Room database.
 *
 * The v2 database is intentionally a clean start: legacy rows are not imported
 * because their integer verse IDs and sync model are not stable identities.
 * Android's deleteDatabase() also removes the database's journal sidecars.
 */
internal object LegacyDatabaseCleanup {
    private const val LEGACY_DATABASE_NAME = "verset.db"

    fun deleteLegacyDatabase(context: Context): Boolean =
        context.deleteDatabase(LEGACY_DATABASE_NAME)
}
