package com.drdisagree.teledrive.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/** Files and folders carry the owning chatId, so several drives share one database. */
@Entity(tableName = "storage_channels")
data class StorageChannelEntity(
    @PrimaryKey val chatId: Long,
    val title: String,
    val backupFolders: String = "",
    val pausedBackupFolders: String = "",
    @ColumnInfo(defaultValue = "")
    val replacingBackupFolders: String = "",
    @ColumnInfo(defaultValue = "0")
    val backupPaused: Boolean = false,
    @ColumnInfo(defaultValue = "0")
    val ownKey: Boolean = false,
    @ColumnInfo(defaultValue = "0")
    val sharedKey: Boolean = false,
    @ColumnInfo(defaultValue = "NULL")
    val encryptUploads: Boolean? = null,
    val photoPath: String? = null,
    /** Set once the starting exclusions were added, so removals stay removed. */
    val defaultsSeeded: Boolean = false,
    val remoteFileCount: Int = 0,
    val addedAt: Long,
    val lastOpenedAt: Long
)
