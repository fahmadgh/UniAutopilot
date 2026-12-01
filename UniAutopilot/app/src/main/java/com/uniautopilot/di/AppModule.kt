package com.uniautopilot.di

import android.content.Context
import androidx.room.Room
import com.uniautopilot.data.AppDao
import com.uniautopilot.data.AppDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides @Singleton
    fun database(@ApplicationContext c: Context): AppDatabase =
        Room.databaseBuilder(c, AppDatabase::class.java, "uni_autopilot.db").fallbackToDestructiveMigration().build()

    @Provides
    fun dao(db: AppDatabase): AppDao = db.dao()
}
