package com.studybuddy.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        AllowedContactEntity::class,
        AllowedAppEntity::class,
        BlockedAppEntity::class,
        ForwardedLogEntity::class,
        CallAttemptEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class StudyBuddyDatabase : RoomDatabase() {
    abstract fun allowedContactDao(): AllowedContactDao
    abstract fun allowedAppDao(): AllowedAppDao
    abstract fun blockedAppDao(): BlockedAppDao
    abstract fun forwardedLogDao(): ForwardedLogDao
    abstract fun callAttemptDao(): CallAttemptDao

    companion object {
        @Volatile
        private var INSTANCE: StudyBuddyDatabase? = null

        fun getInstance(context: Context): StudyBuddyDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    StudyBuddyDatabase::class.java,
                    "studybuddy_local.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
