package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.common.custom.ProxyIpCountryText
import com.github.kr328.clash.common.custom.ProxyIpNodeCountries

object ProxyIpCountryTextTests { // #180
    fun run() {
        check(ProxyIpCountryText.label("US") == "US 美国", "a country code gets its Chinese name")
        check(ProxyIpCountryText.label("JP") == "JP 日本", "JP is shown with 日本")
        check(ProxyIpCountryText.label("HK") == "HK 香港" && ProxyIpCountryText.label("TW") == "TW 台湾", "short names for HK and TW")
        check(ProxyIpCountryText.label("ZZ") == "ZZ", "an unknown code stays as it is")
        check(ProxyIpCountryText.label("node-1") == "node-1" && ProxyIpCountryText.keyLabel("example.org") == "example.org", "a key that is not a code stays as it is")
        check(ProxyIpCountryText.keyLabel("US") == "US 美国", "a written key that is a code gets the name")
        check(!ProxyIpCountryText.isCode("us") && !ProxyIpCountryText.isCode("USA") && !ProxyIpCountryText.isCode("IP"), "only upper-case known codes count")

        check(ProxyIpCountryText.decorate("US：只有 1 个候选") == "US 美国：只有 1 个候选", "a code in a note gets the name")
        check(ProxyIpCountryText.decorate("JP、KR 已跳过") == "JP 日本、KR 韩国 已跳过", "several codes in one text")
        check(ProxyIpCountryText.decorate("IPv4 测试 JP-01 TG:@x a.US b") == "IPv4 测试 JP-01 TG:@x a.US b", "words, node names and dotted names are not touched")
        check(ProxyIpCountryText.decorate("应用完成") == "应用完成" && ProxyIpCountryText.decorate("") == "", "text without codes is unchanged")

        val set = setOf("US", "JP")
        check(ProxyIpNodeCountries.summary(set) == "JP、US", "the summary without labels keeps the codes")
        check(ProxyIpNodeCountries.summary(set, ProxyIpCountryText::label) == "JP 日本、US 美国", "the summary with labels names every country")
        check(ProxyIpNodeCountries.summary(setOf("US"), ProxyIpCountryText::label) == "US 美国", "one country with its name")
        check(ProxyIpNodeCountries.summary(emptySet(), ProxyIpCountryText::label) == "不选择国家", "no country keeps its text")
    }
}
