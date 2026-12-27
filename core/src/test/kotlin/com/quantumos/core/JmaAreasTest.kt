package com.quantumos.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/*
 * Position to JMA warning area, checked against real places.
 *
 * THIS TEST IS THE POINT, NOT A FORMALITY. A wrong area doesn't fail loudly: it shows a neighbour's
 * warnings, which look exactly as authoritative as the right ones. So the rule is tested as a rule. For
 * every place below, the true area must be among the answers. When it is the only answer the unit may
 * name it plainly, and when it isn't the panel says NEAR A BORDER and shows them all.
 *
 * The list has every prefecture's capital, every one of the 58 offices, the towns that the hand-drawn
 * boxes got wrong, and as many border towns as fit. Each place also names its own JMA town, which
 * checks the row of the table and not only the office.
 */
class JmaAreasTest {

    private class Place(
        val name: String,
        val latitude: Double,
        val longitude: Double,
        val office: String,
        val town: String? = null,
    )

    private val places = listOf(
        Place("Sapporo", 43.0618, 141.3545, "016000", "0110000"),
        Place("Otaru", 43.1907, 140.9947, "016000", "0120300"),
        Place("Niseko", 42.8048, 140.6874, "016000", "0139500"),
        Place("Hakodate", 41.7687, 140.7288, "017000", "0120200"),
        Place("Esashi", 41.8693, 140.1275, "017000", "0136100"),
        Place("Asahikawa", 43.7706, 142.365, "012000", "0120400"),
        Place("Rumoi", 43.941, 141.637, "012000", "0121200"),
        Place("Wakkanai", 45.4157, 141.6731, "011000", "0121400"),
        Place("Abashiri", 44.0206, 144.2734, "013000", "0121100"),
        Place("Kitami", 43.803, 143.8909, "013000", "0120801"),
        Place("Mombetsu", 44.3565, 143.3543, "013000", "0121900"),
        Place("Obihiro", 42.924, 143.196, "014030", "0120700"),
        Place("Kushiro", 42.9849, 144.382, "014100", "0120601"),
        Place("Nemuro", 43.3301, 145.5828, "014100", "0122300"),
        Place("Muroran", 42.3152, 140.9738, "015000", "0120500"),
        Place("Tomakomai", 42.634, 141.6055, "015000", "0121300"),
        Place("NewChitose", 42.7752, 141.6923, "016000", "0122400"),
        Place("Urakawa", 42.1686, 142.7682, "015000", "0160700"),
        Place("Aomori", 40.8244, 140.74, "020000", "0220100"),
        Place("Hirosaki", 40.6031, 140.4638, "020000", "0220200"),
        Place("Hachinohe", 40.5123, 141.4884, "020000", "0220300"),
        Place("Morioka", 39.7036, 141.1527, "030000", "0320100"),
        Place("Miyako", 39.6413, 141.9571, "030000", "0320200"),
        Place("Ichinoseki", 38.9347, 141.1266, "030000", "0320900"),
        Place("Sendai", 38.2682, 140.8694, "040000", "0410001"),
        Place("Kesennuma", 38.908, 141.57, "040000", "0420500"),
        Place("Akita", 39.7186, 140.1024, "050000", "0520100"),
        Place("Yamagata", 38.2404, 140.3633, "060000", "0620100"),
        Place("Sakata", 38.9144, 139.8364, "060000", "0620400"),
        Place("Yonezawa", 37.9222, 140.1168, "060000", "0620200"),
        Place("Fukushima", 37.7503, 140.4676, "070000", "0720100"),
        Place("Iwaki", 37.0505, 140.8877, "070000", "0720400"),
        Place("Aizu", 37.4948, 139.9298, "070000", "0720200"),
        Place("Mito", 36.3418, 140.4468, "080000", "0820100"),
        Place("Tsukuba", 36.0835, 140.0764, "080000", "0822000"),
        Place("Koga", 36.178, 139.755, "080000", "0820400"),
        Place("Toride", 35.9114, 140.05, "080000", "0821700"),
        Place("Utsunomiya", 36.5658, 139.8836, "090000", "0920100"),
        Place("Ashikaga", 36.3402, 139.4497, "090000", "0920200"),
        Place("Nikko", 36.7199, 139.6982, "090000", "0920601"),
        Place("Maebashi", 36.3895, 139.0634, "100000", "1020100"),
        Place("Takasaki", 36.3219, 139.0033, "100000", "1020200"),
        Place("Kusatsu", 36.6206, 138.5961, "100000", "1042600"),
        Place("Saitama", 35.8617, 139.6455, "110000", "1110000"),
        Place("Kawaguchi", 35.8078, 139.7241, "110000", "1120300"),
        Place("Chichibu", 35.9917, 139.0855, "110000", "1120700"),
        Place("Wako", 35.7812, 139.6057, "110000", "1122900"),
        Place("Chiba", 35.6074, 140.1065, "120000", "1210000"),
        Place("Funabashi", 35.6947, 139.9825, "120000", "1220400"),
        Place("Kashiwa", 35.8676, 139.9758, "120000", "1221700"),
        Place("Matsudo", 35.7876, 139.9032, "120000", "1220700"),
        Place("Urayasu", 35.653, 139.9019, "120000", "1222700"),
        Place("Narita", 35.772, 140.3929, "120000", "1221100"),
        Place("Choshi", 35.7346, 140.8267, "120000", "1220200"),
        Place("TokyoStation", 35.6812, 139.7671, "130000", "1310100"),
        Place("Shinjuku", 35.6896, 139.7006, "130000", "1310400"),
        Place("Haneda", 35.5494, 139.7798, "130000", "1311100"),
        Place("Hachioji", 35.6664, 139.316, "130000", "1320100"),
        Place("Machida", 35.5463, 139.4386, "130000", "1320900"),
        Place("Okutama", 35.8095, 139.0967, "130000", "1330800"),
        Place("Oshima", 34.75, 139.3556, "130000", "1336100"),
        Place("Hachijo", 33.113, 139.789, "130000", "1340100"),
        Place("Chichijima", 27.0944, 142.1919, "130000", "1342100"),
        Place("Yokohama", 35.4437, 139.638, "140000", "1410011"),
        Place("Kawasaki", 35.5308, 139.7029, "140000", "1413000"),
        Place("Sagamihara", 35.5713, 139.3731, "140000", "1415012"),
        Place("Hakone", 35.2324, 139.1069, "140000", "1438200"),
        Place("Odawara", 35.2646, 139.1522, "140000", "1420600"),
        Place("Niigata", 37.9161, 139.0364, "150000", "1510000"),
        Place("Joetsu", 37.1479, 138.236, "150000", "1522200"),
        Place("Sado", 38.0184, 138.3681, "150000", "1522400"),
        Place("Yuzawa", 36.934, 138.8174, "150000", "1546100"),
        Place("Toyama", 36.6953, 137.2113, "160000", "1620111"),
        Place("Takaoka", 36.7541, 137.0257, "160000", "1620200"),
        Place("Kanazawa", 36.5613, 136.6562, "170000", "1720100"),
        Place("Wajima", 37.3906, 136.8992, "170000", "1720400"),
        Place("Fukui", 36.0652, 136.2216, "180000", "1820100"),
        Place("Tsuruga", 35.6452, 136.0555, "180000", "1820200"),
        Place("Kofu", 35.6642, 138.5684, "190000", "1920100"),
        Place("Otsuki", 35.6107, 138.94, "190000", "1920600"),
        Place("Fujiyoshida", 35.4875, 138.8078, "190000", "1920200"),
        Place("Nagano", 36.6485, 138.195, "200000", "2020111"),
        Place("Matsumoto", 36.238, 137.972, "200000", "2020201"),
        Place("Karuizawa", 36.3488, 138.597, "200000", "2032100"),
        Place("Iida", 35.5147, 137.8219, "200000", "2020500"),
        Place("Gifu", 35.4233, 136.7606, "210000", "2120100"),
        Place("Takayama", 36.1461, 137.2522, "210000", "2120300"),
        Place("Tajimi", 35.3328, 137.1321, "210000", "2120400"),
        Place("Shizuoka", 34.9756, 138.3828, "220000", "2210001"),
        Place("Hamamatsu", 34.7108, 137.7261, "220000", "2213001"),
        Place("Atami", 35.0961, 139.0717, "220000", "2220500"),
        Place("Numazu", 35.0956, 138.8635, "220000", "2220300"),
        Place("Nagoya", 35.1815, 136.9066, "230000", "2310000"),
        Place("Toyohashi", 34.7692, 137.3915, "230000", "2320100"),
        Place("Toyota", 35.0824, 137.1563, "230000", "2321101"),
        Place("Tsu", 34.7303, 136.5086, "240000", "2420111"),
        Place("Yokkaichi", 34.965, 136.6244, "240000", "2420200"),
        Place("Kuwana", 35.0623, 136.6838, "240000", "2420500"),
        Place("Owase", 34.0707, 136.191, "240000", "2420900"),
        Place("Otsu", 35.0045, 135.8686, "250000", "2520101"),
        Place("Hikone", 35.2745, 136.2597, "250000", "2520200"),
        Place("Maibara", 35.3147, 136.2908, "250000", "2521400"),
        Place("Kyoto", 35.0116, 135.7681, "260000", "2610000"),
        Place("Maizuru", 35.4748, 135.386, "260000", "2620200"),
        Place("Kyotango", 35.624, 135.061, "260000", "2621200"),
        Place("Osaka", 34.6937, 135.5023, "270000", "2710000"),
        Place("Sakai", 34.5733, 135.483, "270000", "2714000"),
        Place("KansaiAirport", 34.432, 135.2304, "270000", "2721300"),
        Place("Toyonaka", 34.7815, 135.4697, "270000", "2720300"),
        Place("Hirakata", 34.8143, 135.6508, "270000", "2721000"),
        Place("Kobe", 34.6901, 135.1955, "280000", "2811000"),
        Place("Amagasaki", 34.7333, 135.4064, "280000", "2820200"),
        Place("Nishinomiya", 34.7376, 135.3416, "280000", "2820400"),
        Place("Himeji", 34.8154, 134.6855, "280000", "2820100"),
        Place("Toyooka", 35.5446, 134.8202, "280000", "2820900"),
        Place("Awaji", 34.3424, 134.8958, "280000", "2820500"),
        Place("Nara", 34.6851, 135.8048, "290000", "2920101"),
        Place("Ikoma", 34.692, 135.7006, "290000", "2920900"),
        Place("Wakayama", 34.2261, 135.1675, "300000", "3020100"),
        Place("Shingu", 33.724, 135.992, "300000", "3020700"),
        Place("Koyasan", 34.2131, 135.586, "300000", "3034400"),
        Place("Tottori", 35.5011, 134.235, "310000", "3120101"),
        Place("Yonago", 35.4281, 133.3309, "310000", "3120200"),
        Place("Matsue", 35.4723, 133.0505, "320000", "3220100"),
        Place("Hamada", 34.8993, 132.08, "320000", "3220200"),
        Place("OkiIsland", 36.2089, 133.3215, "320000", "3252800"),
        Place("Okayama", 34.6551, 133.9195, "330000", "3310000"),
        Place("Kurashiki", 34.585, 133.772, "330000", "3320200"),
        Place("Tsuyama", 35.0692, 134.0045, "330000", "3320300"),
        Place("Hiroshima", 34.3853, 132.4553, "340000", "3410100"),
        Place("Fukuyama", 34.4859, 133.3623, "340000", "3420700"),
        Place("Miyoshi", 34.8057, 132.8516, "340000", "3420900"),
        Place("Yamaguchi", 34.1859, 131.4706, "350000", "3520300"),
        Place("Shimonoseki", 33.9578, 130.941, "350000", "3520100"),
        Place("Iwakuni", 34.1664, 132.219, "350000", "3520800"),
        Place("Tokushima", 34.0658, 134.5593, "360000", "3620100"),
        Place("Takamatsu", 34.3401, 134.0434, "370000", "3720100"),
        Place("Kanonji", 34.127, 133.6614, "370000", "3720500"),
        Place("Shodoshima", 34.487, 134.233, "370000", "3732400"),
        Place("Matsuyama", 33.8416, 132.7657, "380000", "3820100"),
        Place("Imabari", 34.066, 132.9978, "380000", "3820200"),
        Place("Uwajima", 33.223, 132.56, "380000", "3820300"),
        Place("Kochi", 33.5597, 133.5311, "390000", "3920100"),
        Place("Shimanto", 32.9913, 132.9338, "390000", "3921000"),
        Place("Fukuoka", 33.5904, 130.4017, "400000", "4013000"),
        Place("Kitakyushu", 33.8834, 130.8752, "400000", "4010000"),
        Place("Kurume", 33.3193, 130.5084, "400000", "4020300"),
        Place("Omuta", 33.0301, 130.446, "400000", "4020200"),
        Place("Saga", 33.2494, 130.2988, "410000", "4120100"),
        Place("Karatsu", 33.45, 129.968, "410000", "4120200"),
        Place("Tosu", 33.3778, 130.5062, "410000", "4120300"),
        Place("Nagasaki", 32.7503, 129.8779, "420000", "4220100"),
        Place("Sasebo", 33.1799, 129.7151, "420000", "4220201"),
        Place("Tsushima", 34.2026, 129.2874, "420000", "4220901"),
        Place("Goto", 32.6956, 128.841, "420000", "4221100"),
        Place("Iki", 33.75, 129.691, "420000", "4221000"),
        Place("Kumamoto", 32.8032, 130.7079, "430000", "4310000"),
        Place("Amakusa", 32.4587, 130.1931, "430000", "4321500"),
        Place("Hitoyoshi", 32.21, 130.762, "430000", "4320300"),
        Place("Oita", 33.2382, 131.6126, "440000", "4420100"),
        Place("Beppu", 33.2795, 131.5, "440000", "4420200"),
        Place("Hita", 33.3213, 130.941, "440000", "4420400"),
        Place("Nakatsu", 33.5982, 131.1883, "440000", "4420300"),
        Place("Miyazaki", 31.9077, 131.4202, "450000", "4520100"),
        Place("Nobeoka", 32.5822, 131.665, "450000", "4520300"),
        Place("Miyakonojo", 31.7196, 131.0616, "450000", "4520200"),
        Place("Kagoshima", 31.5966, 130.5571, "460100", "4620100"),
        Place("Kirishima", 31.7411, 130.7631, "460100", "4621800"),
        Place("Yakushima", 30.39, 130.651, "460100", "4650500"),
        Place("Tanegashima", 30.7325, 130.9975, "460100", "4621300"),
        Place("Amami", 28.3775, 129.4936, "460040", "4622200"),
        Place("Tokunoshima", 27.7268, 129.0186, "460040", "4653000"),
        Place("Yoron", 27.0486, 128.4144, "460040", "4653500"),
        Place("Tokara", 29.85, 129.87, "460040", "4630400"),
        Place("Naha", 26.2124, 127.6809, "471000", "4720100"),
        Place("Nago", 26.5915, 127.9774, "471000", "4720900"),
        Place("Kumejima", 26.3407, 126.805, "471000", "4736100"),
        Place("Ishigaki", 24.3448, 124.1572, "474000", "4720700"),
        Place("Yonaguni", 24.468, 123.0045, "474000", "4738200"),
        Place("Iriomote", 24.388, 123.75, "474000", "4738100"),
        Place("Miyakojima", 24.8055, 125.2811, "473000", "4721400"),
        Place("Tarama", 24.669, 124.702, "473000", "4737500"),
        Place("MinamiDaito", 25.829, 131.232, "472000", "4735700"),
        Place("KitaDaito", 25.945, 131.299, "472000", "4735800"),
        Place("MtFuji", 35.3606, 138.7274, "220000"),
        Place("NagoyaPort", 35.05, 136.85, "230000", "2310000"),
        Place("Kashima", 35.9657, 140.6447, "080000", "0822200"),
    )

    @Test
    fun `the true area is always among the answers`() {
        val wrong = places.filter { p ->
            JmaAreas.near(p.latitude, p.longitude).none { it.area.code == p.office }
        }
        assertEquals(emptyList(), wrong.map { it.name })
    }

    @Test
    fun `the list of places reaches every office`() {
        assertEquals(JmaAreas.ALL.map { it.code }.toSet(), places.map { it.office }.toSet())
    }

    @Test
    fun `an area is only named as the one answer when it is the right one`() {
        val wrong = places.filter { p ->
            JmaAreas.resolve(p.latitude, p.longitude).let { it != null && it.code != p.office }
        }
        assertEquals(emptyList(), wrong.map { it.name })
    }

    @Test
    fun `most places have one answer, and no place has more than three`() {
        // Saying NEAR A BORDER everywhere would be safe and useless.
        val sizes = places.map { JmaAreas.near(it.latitude, it.longitude).size }
        assertTrue(sizes.count { it == 1 } > places.size * 8 / 10, "$sizes")
        assertTrue(sizes.max() <= 3, "$sizes")
    }

    @Test
    fun `the town the place is in is among the towns asked about`() {
        val wrong = places.filter { p ->
            p.town != null &&
                JmaAreas.near(p.latitude, p.longitude).none { p.town in it.towns }
        }
        assertEquals(emptyList(), wrong.map { it.name })
    }

    @Test
    fun `a rough fix widens the answer and never loses the true area`() {
        for (km in listOf(1.0, 5.0, 25.0)) {
            val wrong = places.filter { p ->
                JmaAreas.near(p.latitude, p.longitude, km).none { it.area.code == p.office }
            }
            assertEquals(emptyList(), wrong.map { it.name }, "at $km km")
        }
        assertEquals(1, JmaAreas.near(35.7400, 139.7100).size)
        assertTrue(JmaAreas.near(35.7400, 139.7100, 10.0).size > 1, "10 km off, Ikebukuro could be Saitama")
    }

    @Test
    fun `the places the old boxes got wrong`() {
        fun codes(lat: Double, lon: Double) = JmaAreas.near(lat, lon).map { it.area.code }
        assertEquals(listOf("016000"), codes(43.0618, 141.3545))            // Sapporo, read Kamikawa's
        assertEquals(listOf("016000"), codes(43.1907, 140.9947))            // Otaru, read Hakodate's
        assertEquals(listOf("200000"), codes(36.3488, 138.5970))            // Karuizawa, read Gunma's
        assertEquals(listOf("270000"), codes(34.4320, 135.2304))            // Kansai Airport, Hyogo's
        assertEquals(listOf("474000"), codes(24.3448, 124.1572))            // Ishigaki, the main island's
        assertEquals(listOf("473000"), codes(24.8055, 125.2811))            // Miyakojima, likewise
        assertEquals(listOf("240000"), codes(34.9650, 136.6244))            // Yokkaichi, read Aichi's
        assertTrue("280000" in codes(34.7333, 135.4064))                    // Amagasaki, read Kyoto's
        assertTrue("140000" in codes(35.5713, 139.3731))                    // Sagamihara, read Tokyo's
    }

    @Test
    fun `the towns outside the rule of the prefecture number`() {
        assertEquals("460040", JmaAreas.officeOf("4622200"))    // Amami city
        assertEquals("460040", JmaAreas.officeOf("4630400"))    // Toshima village, Amami's by JMA's list
        assertEquals("460100", JmaAreas.officeOf("4630300"))    // Mishima village, not
        assertEquals("014030", JmaAreas.officeOf("0120700"))    // Obihiro
        assertEquals("013000", JmaAreas.officeOf("0120802"))    // a town in parts: Tokoro in Kitami
        assertEquals("472000", JmaAreas.officeOf("4735800"))    // Kitadaito
    }

    // ---------- the tables ----------

    @Test
    fun `every town belongs to an office this unit knows, and every office has towns`() {
        assertEquals(1805, JmaTowns.ALL.size)
        assertEquals(1805, JmaTowns.ALL.map { it.code }.toSet().size, "a town is listed twice")
        assertEquals(58, JmaAreas.ALL.size)
        assertEquals(
            JmaAreas.ALL.map { it.code }.toSet(),
            JmaTowns.ALL.map { JmaAreas.officeOf(it.code) }.toSet(),
        )
        JmaTowns.ALL.forEach {
            assertEquals(7, it.code.length, it.code)
            assertTrue(it.south < it.north && it.west < it.east, "${it.code} is inside out")
        }
    }

    @Test
    fun `office codes are JMA's own`() {
        // The prefectures that make one office each, then the three that don't.
        val whole = (2..45).map { "%02d0000".format(it) }
        val split = listOf(
            "011000", "012000", "013000", "014030", "014100", "015000", "016000", "017000",
            "460040", "460100", "471000", "472000", "473000", "474000",
        )
        assertEquals((whole + split).toSet(), JmaAreas.ALL.map { it.code }.toSet())
        assertEquals("ISHIKARI \u00b7 SORACHI \u00b7 SHIRIBESHI", JmaAreas.byCode("016000")?.label)
        assertEquals("OSHIMA \u00b7 HIYAMA", JmaAreas.byCode("017000")?.label)
    }

    // ---------- outside, and at the edge ----------

    @Test
    fun `a position outside Japan resolves to nothing`() {
        // The resolver must not be asked to guess.
        listOf(
            22.3193 to 114.1694,     // Hong Kong
            37.5665 to 126.9780,     // Seoul
            35.1796 to 129.0756,     // Busan, 50 km from Tsushima
            43.1155 to 131.8855,     // Vladivostok
            25.0330 to 121.5654,     // Taipei
            0.0 to 0.0,
        ).forEach { (lat, lon) ->
            assertEquals(emptyList(), JmaAreas.near(lat, lon), "$lat $lon")
        }
        assertEquals(WxRegion.ELSEWHERE, WxRegions.classify(37.5665, 126.9780))
        assertFalse(WxRegions.classify(43.1155, 131.8855) == WxRegion.JAPAN)
    }

    @Test
    fun `just off the coast the nearest area is offered and said to be the nearest`() {
        val at = WxRegions.alertSourceAt(34.95, 140.05)     // 5 km off Chiba's southern shore
        assertEquals(listOf("CHIBA"), at.targets.map { it.label })

        val source = WxRegions.alertSourceAt(38.60, 138.45)     // 30 km north of Sado
        assertEquals(emptyList(), source.targets)
        val nearer = WxRegions.alertSourceAt(38.45, 138.50)     // 12 km
        assertEquals(listOf("NIIGATA"), nearer.targets.map { it.label })
        assertTrue(nearer.placeInDoubt)
        assertTrue(nearer.place.contains("OFFSHORE"), nearer.place)
    }

    @Test
    fun `an unmapped Japanese position reports NONE rather than a default prefecture`() {
        // Open ocean. Warnings for the wrong end of the country would look exactly as authoritative as
        // the right ones.
        val src = WxRegions.alertSourceAt(30.0, 138.0)
        assertEquals(WxRegion.JAPAN, src.region)
        assertEquals(AlertCoverage.NONE, src.coverage)
        assertEquals(emptyList(), src.targets)
    }

    // ---------- the source for a position ----------

    @Test
    fun `the alert source for a Japanese position reads JMA's current feed`() {
        val src = WxRegions.alertSourceAt(35.6895, 139.6917)     // Tokyo
        assertEquals(WxRegion.JAPAN, src.region)
        assertEquals(AlertCoverage.BEST_EFFORT, src.coverage)
        // The address without r8 still answers, with the warnings of 28 May 2026.
        assertEquals(
            listOf("https://www.jma.go.jp/bosai/warning/data/r8/130000.json"),
            src.targets.map { it.endpoint },
        )
        assertTrue(src.place.contains("TOKYO"), src.place)
        assertFalse(src.placeInDoubt)
    }

    @Test
    fun `near a border every area in question is read and named`() {
        val src = WxRegions.alertSourceAt(35.0045, 135.8686)     // Otsu, between Shiga and Kyoto
        assertEquals(setOf("250000", "260000"), src.targets.map { it.office }.toSet())
        assertTrue(src.place.contains("NEAR A BORDER"), src.place)
        assertTrue(src.place.contains("SHIGA") && src.place.contains("KYOTO"), src.place)
        assertTrue(src.placeInDoubt)
    }

    @Test
    fun `an area set by hand settles a border`() {
        val src = WxRegions.alertSourceAt(35.0045, 135.8686, handSet = "250000")
        assertEquals(listOf("250000"), src.targets.map { it.office })
        assertTrue(src.targets[0].towns.isNotEmpty(), "the towns are still known")
        assertTrue(src.place.contains("SET BY HAND"), src.place)
        assertFalse(src.placeInDoubt)
    }

    @Test
    fun `an area set by hand never hides the one the position is in`() {
        val src = WxRegions.alertSourceAt(33.5904, 130.4017, handSet = "130000")     // Fukuoka
        assertEquals(listOf("130000", "400000"), src.targets.map { it.office })
        assertTrue(src.placeInDoubt)
        assertTrue(src.place.contains("NOT IN TOKYO"), src.place)
    }

    @Test
    fun `an area set by hand in a country the position isn't in is said to be unused`() {
        val src = WxRegions.alertSourceAt(22.3193, 114.1694, handSet = "130000")     // Hong Kong
        assertEquals(WxRegion.HONG_KONG, src.region)
        assertEquals(listOf("HONG KONG"), src.targets.map { it.label })
        assertTrue(src.placeInDoubt)
        assertTrue(src.place.contains("TOKYO"), src.place)
    }

    @Test
    fun `an unknown code set by hand is ignored`() {
        assertNull(WxRegions.alertSourceByHand("017500"))
        assertNull(WxRegions.alertSourceByHand(null))
        assertEquals(
            WxRegions.alertSourceAt(35.6895, 139.6917),
            WxRegions.alertSourceAt(35.6895, 139.6917, handSet = "nonsense"),
        )
    }

    @Test
    fun `alertSourceAt agrees with alertSource everywhere except Japan`() {
        val positions = listOf(
            22.3193 to 114.1694,     // Hong Kong
            22.1667 to 113.5500,     // Macao
            39.9042 to 116.4074,     // Beijing
            51.5074 to -0.1278,      // London
        )
        positions.forEach { (lat, lon) ->
            val region = WxRegions.classify(lat, lon)
            assertEquals(WxRegions.alertSource(region), WxRegions.alertSourceAt(lat, lon))
        }
    }

    // ---------- the override's reference positions ----------

    @Test
    fun `every forceable region has a position to be forced to`() {
        // The override shipped unable to do its job: the fetch bailed on a missing GPS fix before
        // the override was read, so forcing a region did nothing. It now falls back to the region's
        // reference position, which only works if every offered region actually has one.
        listOf(WxRegion.HONG_KONG, WxRegion.JAPAN, WxRegion.MACAO, WxRegion.MAINLAND_CHINA).forEach {
            assertNotNull(WxRegions.referencePosition(it), "$it has no reference position")
        }
        // ELSEWHERE is deliberately not forceable: "unsurveyed" is what AUTO already reports.
        assertNull(WxRegions.referencePosition(WxRegion.ELSEWHERE))
    }

    @Test
    fun `each reference position classifies back to its own region`() {
        // A reference position that lands in the wrong region would make the override silently
        // select something other than what the Operator picked -- and Japan's has to resolve to a
        // real prefecture rather than the sea between two.
        listOf(WxRegion.HONG_KONG, WxRegion.JAPAN, WxRegion.MACAO, WxRegion.MAINLAND_CHINA).forEach { r ->
            val (lat, lon) = WxRegions.referencePosition(r)!!
            assertEquals(r, WxRegions.classify(lat, lon), "$r reference position misclassifies")
        }
        val (jlat, jlon) = WxRegions.referencePosition(WxRegion.JAPAN)!!
        assertNotNull(JmaAreas.resolve(jlat, jlon), "the Japan reference must land in a real area")
    }
}
