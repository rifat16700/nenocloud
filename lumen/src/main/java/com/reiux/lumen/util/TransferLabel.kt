package com.reiux.lumen.util

/**
 * A copy in progress is one operation even though it downloads from G-photos and uploads to
 * TeleDrive (or the other way round). While [active] is set, the transfer and upload
 * notifications show this label instead of "Uploading" / "Downloading".
 */
object TransferLabel {
    @Volatile
    var active: String? = null
}
