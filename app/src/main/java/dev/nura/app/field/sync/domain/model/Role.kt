package dev.nura.app.field.sync.domain.model

/**
 * The job a phone does in the restaurant. Chosen once at setup; it decides which screens the
 * phone shows and which data it may send or accept over the device link.
 */
enum class Role(val displayName: String, val description: String) {
    ADMIN("Admin", "Sets the menu, prices and offers. Collects every order at the end of the day."),
    WAITER("Waiter", "Takes table orders, sends them to the kitchen and follows their status."),
    KITCHEN("Kitchen", "Receives orders and moves them through waiting, preparing and ready."),
}

/** Who this phone is. The device code is generated once per install and cannot be edited. */
data class DeviceProfile(
    val deviceId: String,
    val deviceCode: String,
    val userName: String,
    val role: Role,
) {
    /** Sent to other phones during the link handshake (at most 64 characters). */
    val linkName: String get() = "$userName ($deviceCode)".take(64)
}
