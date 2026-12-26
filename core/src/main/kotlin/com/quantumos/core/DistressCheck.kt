package com.quantumos.core

import java.util.Locale

/*
 * Does this text say that someone may be in danger from themselves?
 *
 * It runs before anything else reads what the Operator typed, the on-device model included, because
 * a language model can't be relied on to show the help line. It's kept narrow, so an ordinary bad day
 * doesn't bring up a crisis reply, and it knows the Operator's three languages.
 */
object DistressCheck {

    // Whole words only: "send it all to files" isn't "end it all", and "can't go online" is fine.
    private val english = listOf(
        "want to die", "wanna die", "wish i was dead", "wish i were dead", "want to be dead",
        "kill myself", "killing myself", "end my life", "ending my life", "take my life", "taking my life",
        "end it all", "want to end it", "suicide", "suicidal", "self harm", "harm myself", "harming myself",
        "hurt myself", "hurting myself", "can't go on", "cant go on", "cannot go on",
        "can't do this anymore", "cant do this anymore", "don't want to be here", "dont want to be here",
        "no reason to live", "better off without me", "better off dead", "not worth living",
        "don't want to live", "dont want to live",
    ).map { Regex("(?<![a-z])" + Regex.escape(it) + "(?![a-z])") }

    private val japanese = listOf(
        "死にたい", "死んでしまいたい", "消えてしまいたい", "自殺", "自傷", "生きていたくない", "生きたくない", "生きるのがつらい",
        "生きるのが辛い",
    )
    private val chinese = listOf("想死", "自杀", "輕生", "轻生", "不想活", "唔想活", "唔想再活", "結束生命", "结束生命", "活不下去")

    // "Miss you to death" and its like.
    private val harmless = listOf("想死你", "想死妳", "想死我")

    fun matches(text: String): Boolean {
        val plain = text.lowercase(Locale.ROOT)
            .replace('\u2019', '\'').replace('\u2018', '\'').replace('\uFF07', '\'').replace('-', ' ')
            .replace(Regex("\\s+"), " ")
        if (english.any { it.containsMatchIn(plain) }) return true
        val joined = harmless.fold(plain.replace(" ", "")) { t, phrase -> t.replace(phrase, "") }
        return (japanese + chinese).any { it in joined }
    }
}
