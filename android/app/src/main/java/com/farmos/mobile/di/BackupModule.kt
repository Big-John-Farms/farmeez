package com.farmos.mobile.di

import com.farmos.mobile.data.backup.BackupFolderIo
import com.farmos.mobile.data.backup.SafBackupFolderIo
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** A2.7 (G31) — the farmer's backup folder is a SAF document tree. */
@Module
@InstallIn(SingletonComponent::class)
object BackupModule {
    @Provides
    @Singleton
    fun provideBackupFolderIo(impl: SafBackupFolderIo): BackupFolderIo = impl
}
