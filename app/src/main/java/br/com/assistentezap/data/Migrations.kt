package br.com.assistentezap.data

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * v1 → v2: memória fonética individual e uso de contatos. Só CRIA tabelas; contatos, apelidos e correções existentes
 * não são tocados. O SQL é o de `schemas/.../2.json` (o Room confere o resultado contra o schema ao abrir o banco).
 */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `phonetic_variant` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `contactId` INTEGER NOT NULL, " +
                "`registeredName` TEXT NOT NULL, `registeredKey` TEXT NOT NULL, `heardKey` TEXT NOT NULL, `compactKey` TEXT NOT NULL, " +
                "`rawHeard` TEXT NOT NULL, `status` TEXT NOT NULL, `origin` TEXT NOT NULL, `confirmations` INTEGER NOT NULL, " +
                "`corrections` INTEGER NOT NULL, `retries` INTEGER NOT NULL, `episodes` INTEGER NOT NULL, `rejections` INTEGER NOT NULL, " +
                "`uses` INTEGER NOT NULL, `firstSeenAt` INTEGER NOT NULL, `lastEvidenceAt` INTEGER NOT NULL, `lastUsedAt` INTEGER, " +
                "`validatedAt` INTEGER, `suspendedAt` INTEGER, `suspendReason` TEXT)",
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_phonetic_variant_contactId_compactKey` ON `phonetic_variant` (`contactId`, `compactKey`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `phonetic_event` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `variantId` INTEGER NOT NULL, " +
                "`kind` TEXT NOT NULL, `intent` TEXT, `at` INTEGER NOT NULL)",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_phonetic_event_variantId` ON `phonetic_event` (`variantId`)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `contact_usage` (`contactId` INTEGER NOT NULL, `weight` REAL NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`contactId`))")
    }
}
