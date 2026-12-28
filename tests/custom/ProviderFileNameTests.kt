package com.github.kr328.clash.design.custom.editor

import com.github.kr328.clash.custom.ProviderFileName

object ProviderFileNameTests {
    fun run() {
        check(ProviderFileName.of("ads", "0f3a", "") == "ads.yaml", "provider file: hash name becomes yaml")
        check(ProviderFileName.of("ads", "0f3a", "text") == "ads.txt", "provider file: text format")
        check(ProviderFileName.of("ads", "a.list", "text") == "ads.list", "provider file: own extension kept")
        check(ProviderFileName.of("sub.yaml", "x.yaml", "yaml") == "sub.yaml", "provider file: no doubled extension")
        check(ProviderFileName.of("geo", "0f3a", "mrs") == null, "provider file: mrs format is binary")
        check(ProviderFileName.of("geo", "cn.MRS", "") == null, "provider file: mrs extension is binary")
    }
}
