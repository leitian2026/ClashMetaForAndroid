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

        val uk = ProxyCountryMatcher.match("[Vless] UK London")
        check(uk.countryCode == "GB", "UK alias normalizes to GB")

        val conflict = ProxyCountryMatcher.match("🇺🇸 JP New York")
        check(conflict.countryCode == "US", "flag takes precedence over text country")
        check(conflict.mismatch, "flag and text disagreement is reported")

        val same = ProxyCountryMatcher.match("🇯🇵 JP Tokyo")
        check(!same.mismatch, "matching flag and text do not report disagreement")

        check(ProxyCountryMatcher.match("unknown node").countryCode == null, "unknown name remains unclassified")
    }
}
