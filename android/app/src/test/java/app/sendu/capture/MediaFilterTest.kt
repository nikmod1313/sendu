package app.sendu.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaFilterTest {
    private val start = 1_800_000_000L
    private val cameras = setOf("com.google.android.GoogleCamera", "com.sec.android.app.camera", "com.android.camera2")

    private fun photo(
        id: Long = 1,
        path: String? = "DCIM/Camera/",
        added: Long = start + 10,
        size: Long = 3_000_000,
        owner: String? = "com.google.android.GoogleCamera",
        mime: String = "image/jpeg",
        pending: Boolean = false,
        trashed: Boolean = false,
    ) = MediaRow(id, false, path, mime, size, added, added * 1000, pending, trashed, owner, null, 4000, 3000, 0)

    private fun video(durationMs: Long, path: String = "DCIM/Camera/", owner: String? = "com.sec.android.app.camera") =
        MediaRow(9, true, path, "video/mp4", 40_000_000, start + 5, null, false, false, owner, durationMs, 1920, 1080, 0)

    private fun decide(row: MediaRow, known: Set<Long> = emptySet()) = MediaFilter.decide(row, start, cameras, known)
    private fun assertIgnored(row: MediaRow) = assertTrue("expected ignore: $row", decide(row) is Decision.Ignore)

    @Test fun acceptsNewCameraPhoto() = assertEquals(Decision.Accept, decide(photo()))
    @Test fun acceptsWithinStartTolerance() = assertEquals(Decision.Accept, decide(photo(added = start - 2)))
    @Test fun acceptsMediaScannedFileWithNoOwner() = assertEquals(Decision.Accept, decide(photo(owner = null)))
    @Test fun acceptsOemCameraFolders() {
        for (p in listOf("DCIM/100ANDRO/", "DCIM/100MEDIA/", "DCIM/Camera/Burst/", "dcim/camera")) {
            assertEquals(p, Decision.Accept, decide(photo(path = p, owner = null)))
        }
    }

    @Test fun acceptsCameraOwnedCaptureOutsideDcim() {
        // AOSP camera (e.g. the emulator) saves to Pictures/ at ~30 KB.
        assertEquals(Decision.Accept, decide(photo(path = "Pictures/", owner = "com.android.camera2", size = 30_000)))
    }
    @Test fun requiresRealPhotoSizeWhenOwnerUnknown() = assertIgnored(photo(owner = null, size = 30_000))
    @Test fun ignoresTinyCameraArtefacts() = assertIgnored(photo(owner = "com.android.camera2", size = 5_000))
    @Test fun neverPicksUpCameraAppScreenRecordings() =
        assertIgnored(photo(path = "DCIM/Screen recordings/", owner = "com.sec.android.app.camera"))

    @Test fun neverPicksUpPreSessionPhotos() = assertIgnored(photo(added = start - 3))
    @Test fun neverPicksUpScreenshots() {
        assertIgnored(photo(path = "Pictures/Screenshots/", owner = "com.android.systemui"))
        assertIgnored(photo(path = "DCIM/Screenshots/", owner = null)) // Samsung
        assertIgnored(photo(path = "DCIM/Screenshots/", owner = "com.sec.android.app.camera"))
    }
    @Test fun neverPicksUpWhatsAppImages() {
        assertIgnored(photo(path = "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/", owner = "com.whatsapp"))
        assertIgnored(photo(path = "Pictures/WhatsApp/", owner = "com.whatsapp"))
        assertIgnored(photo(path = "DCIM/Camera/", owner = "com.whatsapp")) // even if it writes into the camera folder
    }
    @Test fun neverPicksUpDownloads() {
        assertIgnored(photo(path = "Download/", owner = "com.android.chrome"))
        assertIgnored(photo(path = "Download/", owner = null))
    }
    @Test fun neverPicksUpEditsSavedByOtherApps() =
        assertIgnored(photo(path = "DCIM/Camera/", owner = "com.google.android.apps.photos"))
    @Test fun neverPicksUpOtherAppFolders() {
        assertIgnored(photo(path = "DCIM/Snapchat/", owner = null))
        assertIgnored(photo(path = "Pictures/", owner = null))
        assertIgnored(photo(path = "Pictures/Instagram/", owner = null))
        assertIgnored(photo(path = "DCIM/", owner = null))
        assertIgnored(photo(path = null, owner = null))
    }
    @Test fun ignoresPendingTrashedSmallAndDuplicates() {
        assertIgnored(photo(pending = true))
        assertIgnored(photo(trashed = true))
        assertIgnored(photo(size = 200_000, owner = null))
        assertTrue(decide(photo(id = 7), known = setOf(7)) is Decision.Ignore)
    }
    @Test fun ignoresMismatchedMime() = assertIgnored(photo(mime = "application/pdf"))

    @Test fun acceptsShortVideoAndSixtySecondClip() {
        assertEquals(Decision.Accept, decide(video(12_000)))
        assertEquals(Decision.Accept, decide(video(60_400)))
    }
    @Test fun skipsLongVideoWithAReason() = assertTrue(decide(video(61_500)) is Decision.Skip)
    @Test fun ignoresVideoInOtherFoldersWithoutCameraOwner() = assertIgnored(video(30_000, path = "Movies/", owner = null))
    @Test fun ignoresVideoFromOtherApps() = assertIgnored(video(30_000, owner = "com.whatsapp"))
}
