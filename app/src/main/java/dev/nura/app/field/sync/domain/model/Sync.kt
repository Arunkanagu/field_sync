package dev.nura.app.field.sync.domain.model

/** Record streams sent over the link, in this order (the menu before the orders that use it). */
enum class SyncEntityType(val displayName: String) {
    MENU("Menu"),
    ORDER("Orders"),
}

enum class TrustStatus { TRUSTED, REVOKED }

enum class SyncStatus { IDLE, IN_PROGRESS, SYNCED, FAILED }

/**
 * Which data may flow between two phones.
 *
 * - Menu: authored by the Admin. Every other phone accepts and relays it, so a waiter that only
 *   ever links with the kitchen still gets the latest menu. The Admin never accepts menu changes.
 * - Orders: authored by waiters, advanced by the kitchen, collected by the Admin. Everyone
 *   accepts them; the Admin only collects and never sends them back out.
 */
object SyncPolicy {

    fun canSend(localRole: Role, peerRole: Role, type: SyncEntityType): Boolean = when (type) {
        SyncEntityType.MENU -> peerRole != Role.ADMIN
        SyncEntityType.ORDER -> localRole != Role.ADMIN
    }

    fun canReceive(localRole: Role, type: SyncEntityType): Boolean = when (type) {
        SyncEntityType.MENU -> localRole != Role.ADMIN
        SyncEntityType.ORDER -> true
    }
}

data class TrustedDevice(
    val deviceId: String,
    val displayName: String,
    val role: Role,
    val status: TrustStatus,
    val pairedAt: Long,
    val lastSyncAt: Long?,
)
