package com.appshare

import com.appshare.util.FileCategory
import com.appshare.util.fileCategory
import com.appshare.util.fileExtension
import com.appshare.util.formatEta
import com.appshare.util.formatSize
import com.appshare.util.formatSpeed
import com.appshare.util.guessMime
import com.appshare.util.isInstallableFile
import com.appshare.util.sanitizeFileName
import com.appshare.util.textPreview
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.util.Locale

class FormatTest {
    private lateinit var original: Locale

    @Before
    fun setUp() {
        original = Locale.getDefault()
        I18n.refresh(Locale.SIMPLIFIED_CHINESE)
    }

    @After
    fun tearDown() {
        I18n.refresh(original)
    }

    @Test
    fun formatSize_units() {
        assertEquals("0 B", formatSize(0))
        assertEquals("512 B", formatSize(512))
        assertEquals("1 KB", formatSize(1024))
        assertEquals("1.0 MB", formatSize(1024L * 1024))
        assertEquals("1.00 GB", formatSize(1024L * 1024 * 1024))
    }

    @Test
    fun formatSpeed_units() {
        assertEquals("0 B/s", formatSpeed(0))
        assertEquals("100 B/s", formatSpeed(100))
        assertEquals("1.0 KB/s", formatSpeed(1024))
        assertEquals("1.0 MB/s", formatSpeed(1024L * 1024))
    }

    @Test
    fun formatEta_chinese() {
        assertEquals("", formatEta(0, 100))
        assertEquals("", formatEta(100, 0))
        assertEquals("剩 10 秒", formatEta(1000, 100))
        assertEquals("剩 8 分 20 秒", formatEta(1000, 2))
        assertEquals("剩 2 小时 0 分", formatEta(7200, 1))
    }

    @Test
    fun formatEta_english() {
        I18n.refresh(Locale.ENGLISH)
        assertEquals("10 s left", formatEta(1000, 100))
        assertEquals("8 min 20 s left", formatEta(1000, 2))
        assertEquals("2 h 0 min left", formatEta(7200, 1))
    }

    @Test
    fun i18n_fallback_and_format() {
        assertEquals("已取消", I18n.t("已取消"))
        assertEquals("剩余 5 秒", I18n.t("剩余 %s 秒", 5))
        I18n.refresh(Locale.ENGLISH)
        assertEquals("Cancelled", I18n.t("已取消"))
        assertEquals("5 s left", I18n.t("剩余 %s 秒", 5))
        assertEquals("Unknown fallback", I18n.t("Unknown fallback"))
        I18n.refresh(Locale.SIMPLIFIED_CHINESE)
        assertEquals("、", I18n.listSep())
        I18n.refresh(Locale.ENGLISH)
        assertEquals(", ", I18n.listSep())
    }

    @Test
    fun sanitizeFileName_strips_illegal_chars() {
        assertEquals("a_b_c_d_.txt", sanitizeFileName("a/b\\c*d?.txt"))
        assertEquals("file", sanitizeFileName("   "))
        assertEquals("中文 文件.txt", sanitizeFileName("中文 文件.txt"))
    }

    @Test
    fun mime_and_extension() {
        assertEquals("application/vnd.android.package-archive", guessMime("demo.apk"))
        assertEquals("application/octet-stream", guessMime("demo.apks"))
        assertEquals("application/octet-stream", guessMime("demo.xapk"))
        assertEquals("pdf", fileExtension("a.b.PDF"))
        assertEquals("", fileExtension("noext"))
        assertEquals(true, isInstallableFile("a.apk"))
        assertEquals(true, isInstallableFile("a.APKM"))
        assertEquals(false, isInstallableFile("a.txt"))
    }

    @Test
    fun textPreview_collapses_and_truncates() {
        assertEquals("hello wo…", textPreview("  hello \n world  ", 8))
        assertEquals("short", textPreview("short", 40))
    }

    @Test
    fun fileCategory_by_extension_and_kind() {
        assertEquals(FileCategory.PACKAGE, fileCategory("a.apk"))
        assertEquals(FileCategory.IMAGE, fileCategory("a.png"))
        assertEquals(FileCategory.AUDIO, fileCategory("a.flac"))
        assertEquals(FileCategory.VIDEO, fileCategory("a.mp4"))
        assertEquals(FileCategory.ARCHIVE, fileCategory("a.zip"))
        assertEquals(FileCategory.DOCUMENT, fileCategory("a.pdf"))
        assertEquals(FileCategory.OTHER, fileCategory("a.xyz"))
        assertEquals(FileCategory.TEXT, fileCategory("a.xyz", "text"))
    }

    @Test
    fun fileCategory_labels_localized() {
        assertEquals("全部", FileCategory.ALL.label)
        I18n.refresh(Locale.ENGLISH)
        assertEquals("All", FileCategory.ALL.label)
        assertEquals("Packages", FileCategory.PACKAGE.label)
        assertEquals("Text", FileCategory.TEXT.label)
    }
}
