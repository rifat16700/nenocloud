package com.drdisagree.teledrive.domain.model

import org.junit.Assert.assertEquals
import org.junit.Test

class FileCategoryTest {

    @Test
    fun `apk files are apps`() {
        assertEquals(FileCategory.APPS, FileCategory.fromMimeType("application/vnd.android.package-archive"))
    }

    @Test
    fun `ebook formats are books`() {
        assertEquals(FileCategory.BOOKS, FileCategory.fromMimeType("application/epub+zip"))
        assertEquals(FileCategory.BOOKS, FileCategory.fromMimeType("application/x-mobipocket-ebook"))
        assertEquals(FileCategory.BOOKS, FileCategory.fromMimeType("application/vnd.amazon.ebook"))
        assertEquals(FileCategory.BOOKS, FileCategory.fromMimeType("application/x-fictionbook+xml"))
    }

    @Test
    fun `existing categories are unchanged`() {
        assertEquals(FileCategory.IMAGE, FileCategory.fromMimeType("image/jpeg"))
        assertEquals(FileCategory.VIDEO, FileCategory.fromMimeType("video/mp4"))
        assertEquals(FileCategory.AUDIO, FileCategory.fromMimeType("audio/mpeg"))
        assertEquals(FileCategory.DOCUMENT, FileCategory.fromMimeType("application/pdf"))
        assertEquals(FileCategory.ARCHIVE, FileCategory.fromMimeType("application/zip"))
        assertEquals(FileCategory.OTHER, FileCategory.fromMimeType("application/octet-stream"))
    }
}
