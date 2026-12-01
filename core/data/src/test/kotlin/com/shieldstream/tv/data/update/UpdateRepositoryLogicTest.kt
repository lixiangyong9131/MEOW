package com.shieldstream.tv.data.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UpdateRepositoryLogicTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `isNewer compares semantic versions and ignores suffixes`() {
        assertTrue(UpdateRepositoryImpl.isNewer("1.0.11", "1.0.10"))
        assertTrue(UpdateRepositoryImpl.isNewer("1.1.0", "1.0.99"))
        assertFalse(UpdateRepositoryImpl.isNewer("1.0.10", "1.0.10"))
        assertFalse(UpdateRepositoryImpl.isNewer("1.0.10-debug", "1.0.10"))
        assertFalse(UpdateRepositoryImpl.isNewer("1.0.9", "1.0.10"))
    }

    @Test
    fun `mirror url builders prioritize domestic proxies and keep direct fallback`() {
        val api = "https://api.github.com/repos/foo/bar/releases/latest"
        val apiMirrors = UpdateRepositoryImpl.buildApiMirrorUrls(api)
        assertTrue(apiMirrors.size >= 3)
        assertEquals(api, apiMirrors.last())

        val apk = "https://github.com/foo/bar/releases/download/v1.0.11/Bambi.apk"
        val downloadMirrors = UpdateRepositoryImpl.buildDownloadMirrorUrls(apk)
        assertTrue(downloadMirrors.size >= 4)
        assertEquals(apk, downloadMirrors.last())

        val nonGithub = "https://cdn.example.com/Bambi.apk"
        assertEquals(listOf(nonGithub), UpdateRepositoryImpl.buildDownloadMirrorUrls(nonGithub))
    }

    @Test
    fun `isConfirmedReleaseMissing only accepts GitHub JSON 404 and rejects HTML proxy 404`() {
        assertTrue(
            UpdateRepositoryImpl.isConfirmedReleaseMissing(
                404,
                "application/json; charset=utf-8",
                """{"message":"Not Found"}""",
            ),
        )
        assertFalse(
            UpdateRepositoryImpl.isConfirmedReleaseMissing(
                404,
                "text/html; charset=utf-8",
                "<html>Not Found</html>",
            ),
        )
        assertFalse(UpdateRepositoryImpl.isConfirmedReleaseMissing(502, "application/json", "Bad Gateway"))
    }

    @Test
    fun `isApkFileValid checks existence, minimum size, and expected byte length`() {
        val missing = tempFolder.root.resolve("missing.apk")
        assertFalse(UpdateRepositoryImpl.isApkFileValid(missing, 0L))

        val tooSmall = tempFolder.newFile("small.apk").apply { writeBytes(ByteArray(1024)) }
        assertFalse(UpdateRepositoryImpl.isApkFileValid(tooSmall, 0L))

        val valid = tempFolder.newFile("valid.apk").apply { writeBytes(ByteArray(1_200_000)) }
        assertTrue(UpdateRepositoryImpl.isApkFileValid(valid, 0L))
        assertTrue(UpdateRepositoryImpl.isApkFileValid(valid, 1_200_000L))
        assertFalse(UpdateRepositoryImpl.isApkFileValid(valid, 1_500_000L))
    }
}
