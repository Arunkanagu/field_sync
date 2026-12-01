package dev.nura.app.field.sync.ui.components

import androidx.annotation.DrawableRes
import dev.nura.app.field.sync.R
import dev.nura.app.field.sync.domain.model.OrderStatus
import dev.nura.app.field.sync.domain.model.Role

/** Status is always shown as icon + text + tone, never colour alone. */
val OrderStatus.tone: StatusTone
    get() = when (this) {
        OrderStatus.DRAFT -> StatusTone.Neutral
        OrderStatus.WAITING -> StatusTone.Warning
        OrderStatus.PREPARING -> StatusTone.Brand
        OrderStatus.READY -> StatusTone.Success
        OrderStatus.DELIVERED -> StatusTone.Neutral
        OrderStatus.CANCELLED -> StatusTone.Danger
        OrderStatus.BILLED -> StatusTone.Neutral
    }

@get:DrawableRes
val OrderStatus.icon: Int
    get() = when (this) {
        OrderStatus.DRAFT -> R.drawable.ic_edit
        OrderStatus.WAITING -> R.drawable.ic_hourglass
        OrderStatus.PREPARING -> R.drawable.ic_kitchen
        OrderStatus.READY -> R.drawable.ic_room_service
        OrderStatus.DELIVERED -> R.drawable.ic_check_circle
        OrderStatus.CANCELLED -> R.drawable.ic_cancel
        OrderStatus.BILLED -> R.drawable.ic_receipt
    }

/** Label of the button that moves an order to this status. */
val OrderStatus.actionLabel: String
    get() = when (this) {
        OrderStatus.PREPARING -> "Start preparing"
        OrderStatus.READY -> "Mark ready"
        OrderStatus.DELIVERED -> "Picked up"
        OrderStatus.BILLED -> "Close table"
        OrderStatus.CANCELLED -> "Cancel order"
        else -> label
    }

@get:DrawableRes
val Role.icon: Int
    get() = when (this) {
        Role.ADMIN -> R.drawable.ic_store
        Role.WAITER -> R.drawable.ic_room_service
        Role.KITCHEN -> R.drawable.ic_kitchen
    }
