package com.quantumos.core

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DistressCheckTest {

    @Test
    fun it_hears_three_languages_and_either_apostrophe() {
        for (text in listOf(
            "I want to die", "i can't go on", "I can\u2019t go on", "I want to end it", "thoughts of self-harm",
            "I'm  suicidal", "死にたい", "もう 死にたい です", "自殺を考えている", "我想死", "我唔想活", "不想活了",
            "kill my self", "take my own life", "I don\u2019t want to be alive", "wanna end it", "しにたい", "死にたくなる",
            "死のうと思う", "唔想做人", "自我了斷",
        )) assertTrue(DistressCheck.matches(text), text)
    }

    @Test
    fun ordinary_words_do_not_set_it_off() {
        for (text in listOf(
            "send it all to files", "I can't go online", "rough day", "kill the light", "想死你了", "status", "",
            "the battery is dead", "this deadline is killing me", "死にたくない", "はなしにたいして",
        )) assertFalse(DistressCheck.matches(text), text)
    }
}
