package br.com.assistentezap.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        ContactEntity::class, AliasEntity::class, PhraseEntity::class,
        CorrectionEntity::class, MessageCacheEntity::class, OperationLogEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun contacts(): ContactDao
    abstract fun aliases(): AliasDao
    abstract fun phrases(): PhraseDao
    abstract fun corrections(): CorrectionDao
    abstract fun messageCache(): MessageCacheDao
    abstract fun operationLog(): OperationLogDao

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "assistente.db").build()
    }
}
