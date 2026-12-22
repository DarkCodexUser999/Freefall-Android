package freefall.core

/**
 * Some phone makers close apps in the background, which turns Freefall's floating button off.
 * The steps name the settings as each maker does; the wording moves a little between versions.
 */
object MakerHelp {
    fun steps(manufacturer: String): List<String> = when (manufacturer.trim().lowercase()) {
        "oneplus", "oppo", "realme" -> listOf(
            "Open Freefall's app info with the button below, then Battery usage.",
            "Turn on Allow background activity, and Allow auto launch if it is there.",
            "In the recent apps screen, open Freefall's menu and choose Lock.",
        )
        "xiaomi", "redmi", "poco" -> listOf(
            "Open Freefall's app info with the button below and turn on Autostart (called Background autostart on newer phones).",
            "Under Battery saver, choose No restrictions.",
            "Under Other permissions, allow Open new windows while running in the background. Without it, Freefall can't open other apps.",
        )
        "samsung" -> listOf(
            "Open Freefall's app info with the button below, then Battery, and choose Unrestricted.",
        )
        "vivo", "iqoo", "huawei", "honor" -> listOf(
            "Open Freefall's app info with the button below, then its battery settings.",
            "Allow background use and auto launch.",
        )
        else -> listOf("If the floating button disappears, open Freefall's app info and set Battery to Unrestricted.")
    }
}
