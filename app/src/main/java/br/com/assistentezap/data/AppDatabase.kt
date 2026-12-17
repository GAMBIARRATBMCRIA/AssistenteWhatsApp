package br.com.assistentezap.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        ContactEntity::class, AliasEntity::class, PhraseEntity::class,
        CorrectionEntity::class, MessageCacheEntity::class, OperationLogEntity::class,
        PhoneticVariantEntity::class, PhoneticEventEntity::class, ContactUsageEntity::class,
    ],
    version = 2,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun contacts(): ContactDao
    abstract fun aliases(): AliasDao
    abstract fun phrases(): PhraseDao
    abstract fun corrections(): CorrectionDao
    abstract fun messageCache(): MessageCacheDao
    abstract fun operationLog(): OperationLogDao
    abstract fun phonetics(): PhoneticDao

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "assistente.db").addMigrations(MIGRATION_1_2).build()
    }
}
