package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.VaultManager
import com.example.model.MediaKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VaultManagerTest {

    private fun fakeMp4Bytes(): ByteArray = byteArrayOf(
        0x00, 0x00, 0x00, 0x18,
        'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(),
        'i'.code.toByte(), 's'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte(),
        0x00, 0x00, 0x02, 0x00
    )

    @Test
    fun sniffAndRepairMissingOrWeakExtensions() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vault = VaultManager.getInstance(context)
        vault.listItems().forEach { vault.deleteItem(it.name) }

        val mp4Header = fakeMp4Bytes()
        assertEquals("mp4", vault.sniffExtensionFromBytes(mp4Header, mp4Header.size))

        val staging = vault.createStagingFile()
        staging.writeBytes(mp4Header)
        val committed = vault.commitStagingFile(staging, "1000012345.bin", contentMimeType = "application/octet-stream")
        assertTrue(committed.isSuccess)
        val item = committed.getOrThrow()
        assertEquals("1000012345.mp4", item.name)
        assertEquals(MediaKind.VIDEO, item.mediaKind)
        assertEquals("video/mp4", item.mimeType)
    }

    @Test
    fun renameItemFixesBrokenFileAndBlocksTraversal() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vault = VaultManager.getInstance(context)
        vault.listItems().forEach { vault.deleteItem(it.name) }

        val broken = File(vault.vaultDir, "clip_sin_extension")
        broken.writeBytes(fakeMp4Bytes())

        assertEquals(1, vault.countRepairableItems())

        val renamed = vault.renameItem("clip_sin_extension", "clip_corregido.mp4")
        assertTrue(renamed.isSuccess)
        assertEquals("clip_corregido.mp4", renamed.getOrThrow().name)
        assertEquals(MediaKind.VIDEO, renamed.getOrThrow().mediaKind)
        assertEquals(0, vault.countRepairableItems())

        // Reject traversal
        val bad = vault.renameItem("clip_corregido.mp4", "../hack.mp4")
        assertFalse(bad.isSuccess)
    }

    @Test
    fun repairExtensionsFixesExistingMisnamedMp4() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vault = VaultManager.getInstance(context)
        vault.listItems().forEach { vault.deleteItem(it.name) }

        File(vault.vaultDir, "video_viejo.dat").writeBytes(fakeMp4Bytes())

        val fixedCount = vault.repairExtensions()
        assertEquals(1, fixedCount)
        val items = vault.listItems()
        assertEquals(1, items.size)
        assertEquals("video_viejo.mp4", items.first().name)
        assertEquals("video/mp4", items.first().mimeType)
    }
}
