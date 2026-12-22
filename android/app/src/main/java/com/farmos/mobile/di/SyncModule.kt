package com.farmos.mobile.di

import com.farmos.mobile.data.sync.KeystoreTokenStore
import com.farmos.mobile.data.sync.TokenStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object SyncModule {
    @Provides
    @Singleton
    fun provideTokenStore(impl: KeystoreTokenStore): TokenStore = impl
}
