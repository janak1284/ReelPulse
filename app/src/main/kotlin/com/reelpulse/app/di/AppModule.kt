package com.reelpulse.app.di

import android.content.Context
import androidx.room.Room
import com.reelpulse.app.data.local.ReelDao
import com.reelpulse.app.data.local.ReelPulseDatabase
import com.reelpulse.app.data.repository.DefaultReelRepository
import com.reelpulse.app.domain.repository.ReelRepository
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {
    @Binds
    @Singleton
    abstract fun bindReelRepository(impl: DefaultReelRepository): ReelRepository
}

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): ReelPulseDatabase =
        Room.databaseBuilder(
            context,
            ReelPulseDatabase::class.java,
            "reelpulse.db",
        ).build()

    @Provides
    fun provideReelDao(db: ReelPulseDatabase): ReelDao = db.reelDao()
}
