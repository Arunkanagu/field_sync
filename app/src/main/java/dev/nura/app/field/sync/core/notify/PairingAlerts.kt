package dev.nura.app.field.sync.core.notify

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.nura.app.field.sync.R
import dev.nura.app.field.sync.core.sync.SyncManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/**
 * When a new phone's pairing code needs checking and TableSync is not on screen, posts a
 * notification so the code prompt is not missed (it waits two minutes, then the other phone is
 * turned away). Removed as soon as the prompt is answered or closes.
 */
@Singleton
class PairingAlerts @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val syncManager: SyncManager,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val started = AtomicBoolean(false)

    fun start() {
        if (!started.compareAndSet(false, true)) return
        scope.launch {
            syncManager.approvalRequest.collect { request ->
                if (request == null) {
                    HeadsUpNotifier.cancel(context, TAG, ID)
                } else if (!HeadsUpNotifier.isAppVisible()) {
                    HeadsUpNotifier.post(
                        context,
                        AlertChannel.PAIRING,
                        TAG,
                        ID,
                        title = "Link with ${request.peer.name}?",
                        text = "Open TableSync and check that both phones show the same code.",
                        icon = R.drawable.ic_lock,
                    )
                }
            }
        }
    }

    private companion object {
        const val TAG = "pairing"
        const val ID = 1
    }
}
