package com.securevault.ui

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.securevault.data.EventLogger
import com.securevault.data.EventType
import com.securevault.data.AppDatabase
import com.securevault.databinding.ActivityMainBinding
import com.securevault.security.SecureStorageManager
import com.securevault.security.VerificationResult
import com.securevault.sync.SyncManager
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var storage: SecureStorageManager
    private lateinit var eventLogger: EventLogger

    private val dateFormat = SimpleDateFormat("HH:mm:ss", Locale.US)

    /** A dummy access-token / book-license payload - stand-in for a real book file. */
    private val samplePayload =
        """{"bookId":"kw-9931","userId":"rodney","license":"active","exp":1893456000}"""
            .toByteArray()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        storage = SecureStorageManager(applicationContext)
        eventLogger = EventLogger(applicationContext)

        wireButtons()
        observeEventLog()
        observeUnsyncedCount()
        refreshStatus()

        // Opportunistically request a sync on launch; WorkManager will just
        // hold the request until connectivity constraints are satisfied.
        SyncManager.requestSync(applicationContext)
    }

    private fun wireButtons() {
        binding.btnStore.setOnClickListener {
            storage.store(samplePayload)
            lifecycleScope.launch {
                eventLogger.log(EventType.PAYLOAD_STORED, "Payload encrypted and stored locally")
            }
            refreshStatus()
        }

        binding.btnVerify.setOnClickListener {
            when (val result = storage.verifyAndDecrypt()) {
                is VerificationResult.Valid -> {
                    val text = String(result.payload)
                    binding.statusText.text = "VALID — access granted\n$text"
                    lifecycleScope.launch {
                        eventLogger.log(EventType.ACCESS_GRANTED, "Payload verified and decrypted")
                    }
                }
                VerificationResult.TamperDetected -> {
                    binding.statusText.text = "🔒 LOCKED — tamper detected"
                    lifecycleScope.launch {
                        eventLogger.log(
                            EventType.TAMPER_DETECTED,
                            "Integrity check failed: stored HMAC did not match payload"
                        )
                    }
                }
                VerificationResult.NotProvisioned -> {
                    binding.statusText.text = "No payload stored yet"
                }
                is VerificationResult.DecryptionFailed -> {
                    binding.statusText.text = "🔒 LOCKED — decryption error"
                    lifecycleScope.launch {
                        eventLogger.log(EventType.DECRYPTION_ERROR, result.reason)
                    }
                }
            }
        }

        binding.btnTamper.setOnClickListener {
            storage.simulateExternalTamper()
            binding.statusText.text = "Payload externally modified (simulated). Tap Verify."
        }

        binding.btnSync.setOnClickListener {
            SyncManager.requestSync(applicationContext)
        }
    }

    private fun refreshStatus() {
        binding.statusText.text = if (storage.isProvisioned()) {
            "Payload stored (encrypted). Tap Verify & Decrypt."
        } else {
            getString(com.securevault.R.string.status_not_provisioned)
        }
    }

    private fun observeEventLog() {
        lifecycleScope.launch {
            AppDatabase.get(applicationContext).securityEventDao().observeAll()
                .collect { events ->
                    binding.logText.text = events.joinToString("\n") { e ->
                        val time = dateFormat.format(e.timestampEpochMs)
                        val syncMark = if (e.synced) "✓synced" else "…queued"
                        "[$time] ${e.type} ($syncMark) — ${e.message}"
                    }
                }
        }
    }

    private fun observeUnsyncedCount() {
        lifecycleScope.launch {
            AppDatabase.get(applicationContext).securityEventDao().observeUnsyncedCount()
                .collect { count ->
                    binding.queueText.text = "Unsynced events: $count"
                }
        }
    }
}
