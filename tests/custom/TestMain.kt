package com.github.kr328.clash.design.custom.editor

private var testPassed = 0
private var testFailed = 0

fun check(condition: Boolean, name: String) {
    if (condition) {
        testPassed++
        println("PASS: $name")
    } else {
        testFailed++
        System.err.println("FAIL: $name")
    }
}

fun main() {
    YamlHighlighterTests.run()
    YamlPairsTests.run()
    TextSearchTests.run()
    YamlLintTests.run()
    RestoreCarrierSwitchTests.run()
    BackupExtrasRestoreTests.run()
    CarrierSwitchMatcherTests.run()
    ProxyCountryMatcherTests.run()
    ProxyIpSelectionTests.run()
    ProxyIpBackupTests.run()
    ProxyIpPortPlanTests.run()
    ProxyIpSourceRecordPolicyTests.run()
    ProxyIpSourceRuleSelectionTests.run()
    ProxyIpNodeCountriesTests.run()
    ProxyIpRerunMarkTests.run()
    ProxyIpResultTextTests.run()
    ProxyIpHistoryTests.run()
    ProxyIpResolveGuardTests.run()
    ProxyServerScannerTests.run()
    ProxyIpTextRewriteTests.run()
    ProxyIpSourcePlanTests.run()
    ProxyIpResolveCacheTests.run()
    ProxyIpScanCacheTests.run()
    ProxyIpSelectionGateTests.run()
    ProxyIpSelectionHealTests.run()
    ProxyIpCountryTextTests.run()
    ProxyIpPreResolveTests.run()
    ProxyIpSourcePlannerTests.run()
    ProxyIpStagedResolveTests.run()
    ProxyIpReachLoopTests.run()
    ProxyIpManualHandoffTests.run()
    ProxyIpResolveKeepTests.run()
    ProxyIpSelectionWorkerTests.run()
    custom.proxyIpSourceAutoTargetTests()
    custom.proxyIpSourceTargetFollowTests()
    ProxyHostsKeyScannerTests.run()
    CarrierOperatorConsensusTests.run()
    CarrierSwitchTargetCheckTests.run()
    YamlRenameTests.run()
    YamlFixTests.run()
    CarrierSwitchRenameTests.run()
    ProxyIpSourceRenameTests.run()
    UpdateRetryPolicyTests.run()
    ConfigProxyCountTests.run()
    ConnectionFormatTests.run()
    SavedIpSortVisibilityTests.run()
    CloneAppKeyTests.run()
    CountryFlagTests.run()
    ProxyIpCardCountryTests.run()
    YamlLinkTests.run()
    YamlUuidSyncTests.run()
    UptimeFormatTests.run()
    StampedCacheTests.run()
    NotificationDisplayPolicyTests.run()
    IpTextFitTests.run()
    IpAddressTextTests.run()
    IpTestIpv6Tests.run()
    EditorWrapStyleTests.run()
    ProviderFileNameTests.run()
    NetworkFailureReasonTests.run()
    println("Custom logic tests: $testPassed passed, $testFailed failed")
    if (testFailed > 0) kotlin.system.exitProcess(1)
}
