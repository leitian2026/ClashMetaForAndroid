package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.common.custom.ProxyCountryMatcher

object ProxyCountryMatcherTests {
    fun run() {
        val flag = ProxyCountryMatcher.match("🇯🇵 东京 01")
        check(flag.countryCode == "JP", "regional-indicator surrogate pair resolves JP")
        check(flag.flagCountryCode == "JP", "flag country code is retained")

        val tagged = ProxyCountryMatcher.match("[Vless] JP TG:@MiaChatChannel")
        check(tagged.countryCode == "JP", "first valid ISO code wins over later TG token")

        val invisible = ProxyCountryMatcher.match("[Vless] H\u200BK \u200BT\u200BG:@MiaChatChannel")
        check(invisible.countryCode == "HK", "zero-width format characters inside country code are ignored")

        val invisibleJapan = ProxyCountryMatcher.match("[Vless] J\u200BP TG:@MiaChatChannel")
        check(invisibleJapan.countryCode == "JP", "zero-width format character inside JP is ignored")

        val invisibleKorea = ProxyCountryMatcher.match("[Vless] K\u2060R TG:@MiaChatChannel")
        check(invisibleKorea.countryCode == "KR", "word joiner inside country code is ignored")

        val fullWidth = ProxyCountryMatcher.match("[节点] ＪＰ 东京")
        check(fullWidth.countryCode == "JP", "full-width ISO country code is normalized")

        val alpha3 = ProxyCountryMatcher.match("VLESS-JPN-Tokyo")
        check(alpha3.countryCode == "JP", "ISO alpha-3 country code is recognized")

        val englishName = ProxyCountryMatcher.match("VLESS United States Los Angeles")
        check(englishName.countryCode == "US", "English country name is recognized")

        val simplifiedChinese = ProxyCountryMatcher.match("美国中转节点")
        check(simplifiedChinese.countryCode == "US", "Simplified Chinese country name is recognized")

        val traditionalChinese = ProxyCountryMatcher.match("日本東京節點")
        check(traditionalChinese.countryCode == "JP", "Traditional Chinese/Japanese country name is recognized")

        val russianName = ProxyCountryMatcher.match("Япония Tokyo")
        check(russianName.countryCode == "JP", "Russian country name is recognized")

        val frenchName = ProxyCountryMatcher.match("Allemagne Frankfurt")
        check(frenchName.countryCode == "DE", "French country name is recognized")

        val spanishName = ProxyCountryMatcher.match("Japón Tokio")
        check(spanishName.countryCode == "JP", "Spanish country name is recognized")

        val alias = ProxyCountryMatcher.match("USA Premium")
        check(alias.countryCode == "US", "common three-letter country alias is recognized")

        check(ProxyCountryMatcher.match("TG:@MiaChatChannel").countryCode == null, "Telegram TG label is not treated as Togo")

        val uk = ProxyCountryMatcher.match("[Vless] UK London")
        check(uk.countryCode == "GB", "UK alias normalizes to GB")

        val conflict = ProxyCountryMatcher.match("🇺🇸 JP New York")
        check(conflict.countryCode == "US", "flag takes precedence over text country")
        check(conflict.mismatch, "flag and text disagreement is reported")

        val same = ProxyCountryMatcher.match("🇯🇵 JP Tokyo")
        check(!same.mismatch, "matching flag and text do not report disagreement")

        check(ProxyCountryMatcher.match("unknown node").countryCode == null, "unknown name remains unclassified")
        check(ProxyCountryMatcher.match("jp unknown").countryCode == null, "lowercase country code rejected")
        check(ProxyCountryMatcher.match("JP HK Tokyo").countryCode == "JP", "first code by position wins")
        check(ProxyCountryMatcher.match("香港 01 中国联通").countryCode == "HK", "Hong Kong name recognized")
        check(ProxyCountryMatcher.match("香港特别行政区节点").countryCode == "HK", "Chinese Hong Kong region name recognized")
        check(ProxyCountryMatcher.match("|||||||| JP 香港").countryCode == "JP", "code and name positions use the same coordinates")
        check(ProxyCountryMatcher.match("香港 |||||||| JP").countryCode == "HK", "leftmost name beats a later code")
        check(ProxyCountryMatcher.match("Premium in Tokyo").countryCode == null, "ordinary lowercase words are not countries")
        check(ProxyCountryMatcher.match("[Vless] Hong Kong 01").countryCode == "HK", "multi-word ASCII name recognized")
        check(ProxyCountryMatcher.match("South Korea 02").countryCode == "KR", "longest multi-word name wins at the same start")
    }
}
