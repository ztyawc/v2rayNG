package com.v2ray.ang.handler

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.IOException
import java.io.InputStream

class SettingsManagerAssetTest {
    @TempDir lateinit var directory: File

    @Test fun firstInstallAndZeroLengthRecoveryPublishCompleteAssets() {
        val target = File(directory, "geosite.dat")
        SettingsManager.installBundledAsset(target) { "complete".byteInputStream() }
        assertEquals("complete", target.readText())
        target.writeText("")
        SettingsManager.installBundledAsset(target) { "repaired".byteInputStream() }
        assertEquals("repaired", target.readText())
        assertEquals(listOf(target), directory.listFiles()!!.toList())
    }

    @Test fun preservesUserProvidedAssetAndCleansInterruptedCopies() {
        val existing = File(directory, "geoip.dat").apply { createNewFile() }.apply { writeText("user-data") }
        SettingsManager.installBundledAsset(existing) { throw AssertionError("Must not replace user assets") }
        assertEquals("user-data", existing.readText())
        val target = File(directory, "geosite.dat")
        var reads = 0
        assertThrows(IOException::class.java) {
            SettingsManager.installBundledAsset(target) {
                object : InputStream() {
                    override fun read(): Int {
                        if (reads++ < 3) return 65
                        assertFalse(target.exists(), "Partial asset must never become visible")
                        throw IOException("Interrupted copy")
                    }
                }
            }
        }
        assertFalse(target.exists())
        assertEquals(listOf(existing), directory.listFiles()!!.toList())
        assertThrows(IllegalStateException::class.java) {
            SettingsManager.installBundledAsset(target) { byteArrayOf().inputStream() }
        }
        assertFalse(target.exists())
    }

    @Test fun failedBatchRestoresEveryPreviousFile() {
        val existing = File(directory, "user.dat").apply { createNewFile() }.apply { writeText("user-data") }
        val empty = File(directory, "empty.dat").apply { createNewFile() }
        val first = File(directory, "first.dat")
        val last = File(directory, "last.dat")
        assertThrows(IOException::class.java) {
            SettingsManager.installBundledAssets(listOf(existing, empty, first, last)) { target ->
                if (target == last) throw IOException("Missing bundle")
                "complete".byteInputStream()
            }
        }
        assertEquals("user-data", existing.readText())
        assertEquals(0L, empty.length())
        assertFalse(first.exists())
        assertFalse(last.exists())
        SettingsManager.installBundledAssets(listOf(existing, empty, first, last)) { "complete".byteInputStream() }
        assertEquals("user-data", existing.readText())
        listOf(empty, first, last).forEach { assertEquals("complete", it.readText()) }
    }
}
