package com.coblax.examlock

import android.os.Build
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.io.RandomAccessFile
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNotNull
import org.junit.Test

class PlayApkIntegrityTest {
    // Supply a Play Console distribution APK in the target app's cache for this integration test.
    @Test
    fun verifiesDistributedApkAndRejectsWrongSignerAndChangedContents() {
        val fixtureName = InstrumentationRegistry.getArguments().getString("playApkFixture")
        assumeNotNull(fixtureName)
        val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        val official = File(cache, requireNotNull(fixtureName))
        val pin = SecureStrings.signingFingerprintRelease
        val sdk = Build.VERSION.SDK_INT
        assertTrue(PlayApkIntegrity.verify(official, "fixture", pin, sdk))
        assertFalse(PlayApkIntegrity.verify(official, "fixture", "00".repeat(32), sdk))

        val damaged = File.createTempFile("damaged", ".apk", cache)
        try {
            official.copyTo(damaged, overwrite = true)
            RandomAccessFile(damaged, "rw").use { file ->
                file.seek(10)
                val timestampByte = file.readUnsignedByte()
                file.seek(10)
                file.write(timestampByte xor 1)
            }
            assertFalse(PlayApkIntegrity.verify(damaged, "fixture", pin, sdk))
        } finally {
            damaged.delete()
        }
    }
}
