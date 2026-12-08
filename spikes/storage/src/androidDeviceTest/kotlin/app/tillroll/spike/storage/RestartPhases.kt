package app.tillroll.spike.storage

import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.time.measureTimedValue

/**
 * Restart and reboot proof, driven by scripts/spike-1c-device.sh: `-e phase write` once, then `-e phase verify`
 * after a force-stop (new process) and again after a reboot. Each `am instrument` run is a fresh process.
 * Skipped in a normal test run.
 */
@RunWith(AndroidJUnit4::class)
class RestartPhases {
    private val args = InstrumentationRegistry.getArguments()
    private val bootFile get() = File(context.noBackupFilesDir, "spike-boot-count")
    private val strongBoxFile get() = File(context.noBackupFilesDir, "spike-strongbox")
    private val bootCount get() = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT)

    @Test
    fun write(): Unit =
        runBlocking {
            assumeTrue(args.getString("phase") == "write")
            DataKey.destroy(context)
            deleteDatabases()
            File(context.noBackupFilesDir, "images").deleteRecursively()
            val set = syntheticReceipts(500)
            val key = DataKey.loadOrCreate(context)
            candidates(key).forEach { s -> s.use { it.insertAll(set.map { r -> r.receipt }) } }
            val v = vault(key)
            set.forEach { if (it.image != null) v.put(it.receipt.id, it.image) }
            bootFile.writeText(bootCount.toString())
            strongBoxFile.writeText(key.strongBox.toString())
            Log.i(TAG, "phase write: boot $bootCount, StrongBox ${key.strongBox}")
        }

    @Test
    fun verify(): Unit =
        runBlocking {
            assumeTrue(args.getString("phase") == "verify")
            val (key, unwrap) = measureTimedValue { DataKey.loadOrCreate(context) }
            val v = vault(key)
            loadSqlCipher() // so the first candidate is not charged for loading the native library
            for (store in candidates(key)) {
                val (rows, read) = measureTimedValue { store.use { it.snapshot(v) } }
                assertEquals(emptyList(), diff(syntheticReceipts(500), rows), store.name)
                Log.i(TAG, "phase verify: ${store.name} 500 rows match, cold read $read")
            }
            // A reloaded key must report the same backing as when it was created (API 31+ can read it back).
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                assertEquals(strongBoxFile.readText().toBoolean(), key.strongBox, "StrongBox after reload")
            }
            val written = bootFile.readText().toInt()
            if (args.getString("expectReboot") == "true") assertNotEquals(written, bootCount, "no reboot happened")
            Log.i(
                TAG,
                "phase verify: StrongBox ${key.strongBox} after reload, key unwrap $unwrap, boot $written -> $bootCount",
            )
        }
}
