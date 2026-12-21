package com.drdisagree.teledrive.core.files

import java.io.File

interface AppStoragePaths {

    val filesDir: File

    val cacheDir: File

    val externalCacheDir: File?

    val externalStorageRoot: File?

    fun workspaceExtraCacheBytes(): Long = 0L

    suspend fun clearWorkspaceExtraCaches() {}
}
