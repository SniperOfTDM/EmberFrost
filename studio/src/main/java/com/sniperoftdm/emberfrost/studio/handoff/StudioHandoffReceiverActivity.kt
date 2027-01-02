package com.sniperoftdm.emberfrost.studio.handoff

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import com.sniperoftdm.emberfrost.storage.handoff.EmberfrostHandoffContract
import com.sniperoftdm.emberfrost.studio.StudioMainActivity

/**
 * Signature-protected entry point receiving ScenePacket / RAW / Video handoffs from EmberFrost Camera.
 * Android enforces com.sniperoftdm.emberfrost.permission.HANDOFF before delivering the Intent here.
 */
class StudioHandoffReceiverActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val forward = Intent(this, StudioMainActivity::class.java).apply {
            action = intent?.action ?: EmberfrostHandoffContract.ACTION_OPEN_IN_STUDIO
            putExtra(
                EmberfrostHandoffContract.EXTRA_PAYLOAD_JSON,
                intent?.getStringExtra(EmberfrostHandoffContract.EXTRA_PAYLOAD_JSON)
            )
            data = intent?.data
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            if (intent?.data != null) {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        startActivity(forward)
        finish()
    }
}
