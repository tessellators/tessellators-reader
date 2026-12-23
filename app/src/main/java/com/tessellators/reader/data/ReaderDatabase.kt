package com.tessellators.reader.data

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(entities = [DocumentEntity::class], version = 2, autoMigrations = [AutoMigration(from = 1, to = 2)])
abstract class ReaderDatabase : RoomDatabase() {
    abstract fun documents(): DocumentDao

    companion object {
        fun create(context: Context): ReaderDatabase =
            Room.databaseBuilder(context, ReaderDatabase::class.java, "reader.db").build()
    }
}
