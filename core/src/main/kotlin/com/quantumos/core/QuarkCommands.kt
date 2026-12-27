package com.quantumos.core

/**
 * Tells a plain order ("light the beacon", "stealth off") from talk that happens to hold the same
 * words ("what is the speed of light?"). Orders go to the unit even with the on-device model loaded,
 * because the model can only talk about them. When in doubt it's talk.
 */
object QuarkCommands {

    private val courtesy = setOf(
        "please", "quark", "hey", "ok", "okay", "now", "the", "my", "to", "it", "us", "can", "could", "you", "just"
    )

    private class Order(val names: Set<String>, val verbs: Set<String>)

    private val switching = setOf(
        "on", "off", "out", "up", "turn", "switch", "put", "toggle", "start", "stop", "kill", "activate", "deactivate"
    )
    private val colours = setOf("amber", "cyan", "green")

    private val orders = mapOf(
        QuarkIntent.BEACON to Order(setOf("beacon", "torch", "flashlight", "lamp"), switching + setOf("light", "lit", "douse")),
        QuarkIntent.STEALTH to Order(setOf("stealth"), switching + setOf("go", "engage", "release", "enter", "leave", "exit", "mode")),
        QuarkIntent.PHOSPHOR to Order(
            colours + setOf("phosphor", "hue"), colours + setOf("go", "change", "switch", "set", "cycle", "shift", "turn")
        ),
        QuarkIntent.LOCK to Order(setOf("lock"), setOf("down", "up", "screen", "unit", "device")),
        QuarkIntent.STATUS to Order(setOf("status", "sitrep", "readiness"), setOf("report", "check", "give", "me", "show")),
    )

    /** The order in this text, or null when it isn't one. */
    fun intentOf(text: String): String? {
        if (text.trimEnd().endsWith("?")) return null
        val words = words(text).filter { it !in courtesy }
        if (words == listOf("go", "dark")) return QuarkIntent.STEALTH
        return orders.entries.firstOrNull { (_, order) ->
            words.any { it in order.names } && words.all { it in order.names || it in order.verbs }
        }?.key
    }

    private val off = setOf("off", "out", "stop", "kill", "douse", "deactivate", "release", "leave", "exit")
    private val on = setOf("on", "up", "light", "lit", "start", "activate", "engage", "enter", "go")

    /** On, off, or null for "the other way round". Off wins, as in "put the light out". */
    fun direction(text: String): Boolean? {
        val words = words(text)
        return when {
            words.any { it in off } -> false
            words.any { it in on } -> true
            else -> null
        }
    }

    // Letters of any script count, so "点ける the beacon" isn't mistaken for the two words it holds.
    private fun words(text: String): List<String> =
        text.lowercase(java.util.Locale.ROOT).split(Regex("[^\\p{L}\\p{N}']+")).filter { it.isNotEmpty() }
}
