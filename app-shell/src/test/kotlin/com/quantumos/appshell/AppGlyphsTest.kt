package com.quantumos.appshell

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/*
 * The APPS-grid icon pack's package matching.
 *
 * WHY THIS EXISTS NOW AND NOT BEFORE. `appGlyphFor` is substring matching over an ORDERED list, and
 * that ordering is load-bearing: the first rule that matches wins, so a broad keyword sitting above
 * a narrow one silently steals its packages. Nothing about a wrong result looks wrong -- the grid
 * just shows a music note next to TikTok -- so it is exactly the class of failure this project keeps
 * finding the hard way. The rules were doubled this round, which is when the ordering stopped being
 * something one person could hold in their head.
 */
class AppGlyphsTest {

    @Test
    fun `stock samsung and google packages are recognised`() {
        val expected = mapOf(
            "com.samsung.android.dialer" to AppGlyph.Calls,
            "com.samsung.android.messaging" to AppGlyph.Messages,
            "com.sec.android.app.camera" to AppGlyph.Camera,
            "com.sec.android.gallery3d" to AppGlyph.Gallery,
            "com.sec.android.app.myfiles" to AppGlyph.Files,
            "com.sec.android.app.clockpackage" to AppGlyph.Clock,
            "com.sec.android.app.sbrowser" to AppGlyph.Browser,
            "com.sec.android.app.popupcalculator" to AppGlyph.Calculator,
            "com.samsung.android.calendar" to AppGlyph.Calendar,
            "com.samsung.android.app.notes" to AppGlyph.Notes,
            "com.samsung.android.game.gamehome" to AppGlyph.Game,
            "com.android.settings" to AppGlyph.Settings,
            "com.google.android.gm" to AppGlyph.Mail,
            "com.google.android.youtube" to AppGlyph.Video,
            "com.google.android.apps.maps" to AppGlyph.MapPin,
            "com.google.android.deskclock" to AppGlyph.Clock,
            "com.google.android.apps.photos" to AppGlyph.Gallery,
            "com.google.android.apps.translate" to AppGlyph.Translate,
            "com.android.chrome" to AppGlyph.Browser,
            "com.android.vending" to AppGlyph.Store,
        )
        expected.forEach { (pkg, glyph) -> assertEquals(pkg, glyph, appGlyphFor(pkg)) }
    }

    @Test
    fun `the regional apps this unit actually carries are recognised`() {
        // Not long-tail: the OS ships weather regions for Hong Kong, Macao, Japan and mainland
        // China, so these are ordinary apps on the unit. Every one of them fell through to a
        // phosphor-filtered real icon before this round.
        val expected = mapOf(
            "com.tencent.mm" to AppGlyph.Messages,              // WeChat
            "com.tencent.mobileqq" to AppGlyph.Messages,        // QQ
            "jp.naver.line.android" to AppGlyph.Messages,       // LINE
            "com.kakao.talk" to AppGlyph.Messages,              // KakaoTalk
            "com.eg.android.AlipayGphone" to AppGlyph.Wallet,   // Alipay, via the "pay" fragment
            "com.octopuscards.nfc_reader" to AppGlyph.Wallet,   // Octopus (Hong Kong transit)
            "tv.danmaku.bili" to null,                          // bilibili's real id: NOT matched
            "com.bilibili.app.in" to AppGlyph.Video,
        )
        expected.forEach { (pkg, glyph) -> assertEquals(pkg, glyph, appGlyphFor(pkg)) }
    }

    @Test
    fun `TikTok gets the video mark and not the music one`() {
        // The reason the rule order is asserted at all. `com.zhiliaoapp.musically` CONTAINS the
        // substring "music", so with the rules in their natural grouping it took the music note.
        assertEquals(AppGlyph.Video, appGlyphFor("com.zhiliaoapp.musically"))
        // And the fix must not have broken the thing it jumped over.
        assertEquals(AppGlyph.Music, appGlyphFor("com.spotify.music"))
        assertEquals(AppGlyph.Music, appGlyphFor("com.samsung.android.app.music"))
    }

    @Test
    fun `the octopus card is a wallet, not a news reader`() {
        // Its real package id ends in `nfc_reader`, and the News rule matches "reader". Wallet is
        // ordered first, and this asserts that it stays that way.
        assertEquals(AppGlyph.Wallet, appGlyphFor("com.octopuscards.nfc_reader"))
    }

    @Test
    fun `password managers are security, not wallets`() {
        // "lastpass" and "1password" both look wallet-adjacent and both contain "pass", which is one
        // letter away from the Wallet rule's "pay". Worth pinning.
        assertEquals(AppGlyph.Security, appGlyphFor("com.lastpass.lpandroid"))
        assertEquals(AppGlyph.Security, appGlyphFor("com.agilebits.onepassword"))
        assertEquals(AppGlyph.Security, appGlyphFor("com.x8bit.bitwarden"))
    }

    @Test
    fun `an unknown package is not given a generic mark`() {
        // The fallback is deliberate: `AppCell` puts the app's REAL icon through a phosphor
        // luminance map, so an unrecognised app keeps its own silhouette. Returning some default
        // glyph would make every unknown app look identical, which is worse than not matching.
        assertNull(appGlyphFor("com.example.somethingnobodylisted"))
        assertNull(appGlyphFor(""))
    }

    @Test
    fun `matching is case-insensitive on the package id`() {
        // Package ids are conventionally lowercase but not required to be, and Alipay's real id has
        // capitals in it.
        assertEquals(AppGlyph.Wallet, appGlyphFor("com.eg.android.AlipayGphone"))
        assertEquals(AppGlyph.Camera, appGlyphFor("COM.SEC.ANDROID.APP.CAMERA"))
    }

    @Test
    fun `every drawn glyph is reachable from at least one rule`() {
        // The pack and the rules drifting apart is a real failure mode: a mark that nothing can ever
        // match is dead art, and a rule pointing at a mark that was never drawn will not compile.
        // This catches the first of those.
        val reachable = AppGlyph.entries.filter { glyph ->
            SAMPLE_IDS.any { appGlyphFor(it) == glyph }
        }
        assertEquals(
            "every AppGlyph should be reachable; unreachable: " +
                AppGlyph.entries.filterNot { it in reachable },
            AppGlyph.entries.size,
            reachable.size,
        )
    }

    private companion object {
        /** One representative package per drawn mark, used by the reachability check. */
        val SAMPLE_IDS = listOf(
            "com.samsung.android.messaging", "com.google.android.gm", "com.android.contacts",
            "com.samsung.android.dialer", "com.sec.android.app.camera", "com.google.android.apps.photos",
            "com.spotify.music", "com.google.android.youtube", "com.sec.android.app.voicenote",
            "com.samsung.android.app.notes", "com.samsung.android.calendar", "com.google.android.deskclock",
            "com.samsung.android.weather", "com.google.android.apps.maps", "com.android.chrome",
            "com.android.vending", "com.sec.android.app.popupcalculator", "com.android.settings",
            "com.google.android.apps.walletnfcrel", "com.google.android.apps.translate",
            "com.samsung.android.app.shealth", "com.google.android.play.games",
            "com.google.android.apps.magazines.news", "com.sec.android.app.myfiles",
            "com.x8bit.bitwarden",
        )
    }
}
