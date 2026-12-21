package com.drdisagree.teledrive.presentation.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/** Crisp vector icon representing TeleDrive (cloud + paper-plane silhouette). */
val TeleDriveWorkspaceIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "TeleDriveWorkspace",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        path(
            fill = SolidColor(Color.Black),
            pathFillType = PathFillType.EvenOdd
        ) {
            // Outer sculpted cloud
            moveTo(6.8f, 18.5f)
            lineTo(17.5f, 18.5f)
            arcTo(4.2f, 4.2f, 0f, false, false, 18.1f, 10.16f)
            arcTo(6.0f, 6.0f, 0f, false, false, 6.55f, 8.6f)
            arcTo(4.8f, 4.8f, 0f, false, false, 3.0f, 13.2f)
            arcTo(4.0f, 4.0f, 0f, false, false, 6.8f, 18.5f)
            close()
            // Carved upward paper-plane cutout inside cloud
            moveTo(7.8f, 13.4f)
            lineTo(16.6f, 10.1f)
            lineTo(13.4f, 16.5f)
            lineTo(11.6f, 14.7f)
            lineTo(10.2f, 15.8f)
            lineTo(9.9f, 14.0f)
            close()
        }
    }.build()
}

/** Crisp vector icon representing Lumen (4-petal radiant optical prism orb). */
val LumenWorkspaceIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "LumenWorkspace",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        // Top petal
        path(fill = SolidColor(Color.Black)) {
            moveTo(12f, 3.2f)
            curveTo(15.2f, 3.2f, 18.4f, 6.1f, 18.4f, 9.4f)
            curveTo(18.4f, 10.9f, 16.6f, 11.5f, 14.5f, 11.5f)
            curveTo(13.4f, 8.6f, 12f, 5.9f, 12f, 3.2f)
            close()
        }
        // Right petal
        path(fill = SolidColor(Color.Black)) {
            moveTo(20.8f, 12f)
            curveTo(20.8f, 15.2f, 17.9f, 18.4f, 14.6f, 18.4f)
            curveTo(13.1f, 18.4f, 12.5f, 16.6f, 12.5f, 14.5f)
            curveTo(15.4f, 13.4f, 18.1f, 12f, 20.8f, 12f)
            close()
        }
        // Bottom petal
        path(fill = SolidColor(Color.Black)) {
            moveTo(12f, 20.8f)
            curveTo(8.8f, 20.8f, 5.6f, 17.9f, 5.6f, 14.6f)
            curveTo(5.6f, 13.1f, 7.4f, 12.5f, 9.5f, 12.5f)
            curveTo(10.6f, 15.4f, 12f, 18.1f, 12f, 20.8f)
            close()
        }
        // Left petal
        path(fill = SolidColor(Color.Black)) {
            moveTo(3.2f, 12f)
            curveTo(3.2f, 8.8f, 6.1f, 5.6f, 9.4f, 5.6f)
            curveTo(10.9f, 5.6f, 11.5f, 7.4f, 11.5f, 9.5f)
            curveTo(8.6f, 10.6f, 5.9f, 12f, 3.2f, 12f)
            close()
        }
        // Core aperture dot
        path(fill = SolidColor(Color.Black)) {
            moveTo(12f, 12f)
            moveToRelative(-1.9f, 0f)
            arcToRelative(1.9f, 1.9f, 0f, true, false, 3.8f, 0f)
            arcToRelative(1.9f, 1.9f, 0f, true, false, -3.8f, 0f)
        }
    }.build()
}
