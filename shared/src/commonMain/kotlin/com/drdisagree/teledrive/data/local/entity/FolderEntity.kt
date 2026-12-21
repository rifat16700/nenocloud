package com.drdisagree.teledrive.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.drdisagree.teledrive.core.files.NaturalOrder

@Entity(
    tableName = "folders",
    foreignKeys = [
        ForeignKey(
            entity = FolderEntity::class,
            parentColumns = ["id"],
            childColumns = ["parentId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("parentId"), Index("name"), Index("chatId"), Index("nameKey")]
)
data class FolderEntity(
    @PrimaryKey val id: String,
    val chatId: Long?,
    val parentId: String?,
    val name: String,
    val isHidden: Boolean = false,
    val isArchived: Boolean = false,
    val isFavorite: Boolean = false,
    @ColumnInfo(defaultValue = "0")
    val isPinned: Boolean = false,
    val isAvailableOffline: Boolean = false,
    val icon: String? = null,
    val trashedAt: Long? = null,
    val preTrashParentId: String? = null,
    val pendingPublish: Boolean = false,
    val createdAt: Long,
    val modifiedAt: Long,
    val changedAt: Long = 0,
    val extra: String? = null,
    /** [name] folded for natural sort order; keep it in step whenever the name changes. */
    @ColumnInfo(defaultValue = "")
    val nameKey: String = NaturalOrder.key(name)
)
