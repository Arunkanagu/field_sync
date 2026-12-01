package dev.nura.app.field.sync.navigation

import androidx.annotation.DrawableRes
import dev.nura.app.field.sync.R
import dev.nura.app.field.sync.domain.model.Role

object Routes {
    const val TABLES = "tables"
    const val TABLE = "table/{table}"
    const val ORDERS = "orders"
    const val BOARD = "board"
    const val MENU = "menu"
    const val MENU_EDIT = "menu/edit?id={id}"
    const val REPORT = "report"
    const val DAY_END = "day_end"
    const val LINK = "link"
    const val SETTINGS = "settings"

    const val ARG_ID = "id"
    const val ARG_TABLE = "table"

    /** One-shot message handed back to the previous screen, shown as a snackbar. */
    const val RESULT_MESSAGE = "result_message"

    fun table(number: Int) = "table/$number"

    /** Edit a dish, or add one when [id] is null. */
    fun menuEdit(id: String? = null) = if (id == null) "menu/edit" else "menu/edit?id=$id"
}

/** Bottom-bar destinations. Each role sees four, starting with its home. */
enum class Tab(val route: String, val label: String, @DrawableRes val icon: Int) {
    TABLES(Routes.TABLES, "Tables", R.drawable.ic_tables),
    BOARD(Routes.BOARD, "Board", R.drawable.ic_kitchen),
    MENU(Routes.MENU, "Menu", R.drawable.ic_menu_book),
    ORDERS(Routes.ORDERS, "Orders", R.drawable.ic_receipt),
    REPORT(Routes.REPORT, "Day end", R.drawable.ic_bar_chart),
    DAY_END(Routes.DAY_END, "Day end", R.drawable.ic_bar_chart),
    LINK(Routes.LINK, "Link", R.drawable.ic_phone_link),
    ;

    companion object {
        fun forRole(role: Role): List<Tab> = when (role) {
            Role.WAITER -> listOf(TABLES, ORDERS, DAY_END, LINK)
            Role.KITCHEN -> listOf(BOARD, MENU, DAY_END, LINK)
            Role.ADMIN -> listOf(MENU, ORDERS, REPORT, LINK)
        }
    }
}
