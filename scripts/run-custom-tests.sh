#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
TEMP_ROOT="${RUNNER_TEMP:-/tmp}"
CACHE_DIR="$TEMP_ROOT/kotlin-compiler-2.1.0"
ARCHIVE="$TEMP_ROOT/kotlin-compiler-2.1.0.zip"
OUT_DIR="$TEMP_ROOT/cmfa-custom-tests"
mkdir -p "$OUT_DIR"

if [ -n "${KOTLINC:-}" ]; then
  compiler="$KOTLINC"
else
  compiler="$CACHE_DIR/kotlinc/bin/kotlinc"
  if [ ! -x "$compiler" ]; then
    mkdir -p "$CACHE_DIR"
    curl -fL --retry 5 -o "$ARCHIVE" "https://github.com/JetBrains/kotlin/releases/download/v2.1.0/kotlin-compiler-2.1.0.zip"
    unzip -q -o "$ARCHIVE" -d "$CACHE_DIR"
  fi
fi

# 源文件列表和触发路径要保持一致
"$compiler" \
  "$ROOT/design/src/main/java/com/github/kr328/clash/design/custom/editor/YamlHighlighter.kt" \
  "$ROOT/design/src/main/java/com/github/kr328/clash/design/custom/editor/YamlLines.kt" \
  "$ROOT/design/src/main/java/com/github/kr328/clash/design/custom/editor/YamlLint.kt" \
  "$ROOT/design/src/main/java/com/github/kr328/clash/design/custom/editor/YamlRename.kt" \
  "$ROOT/design/src/main/java/com/github/kr328/clash/design/custom/editor/YamlFix.kt" \
  "$ROOT/design/src/main/java/com/github/kr328/clash/design/custom/editor/YamlFixIndent.kt" \
  "$ROOT/design/src/main/java/com/github/kr328/clash/design/custom/editor/YamlFixName.kt" \
  "$ROOT/design/src/main/java/com/github/kr328/clash/design/custom/editor/YamlNameMatch.kt" \
  "$ROOT/design/src/main/java/com/github/kr328/clash/design/custom/editor/YamlLintLink.kt" \
  "$ROOT/design/src/main/java/com/github/kr328/clash/design/custom/editor/YamlFixLinked.kt" \
  "$ROOT/design/src/main/java/com/github/kr328/clash/design/custom/editor/YamlProblemGroups.kt" \
  "$ROOT/design/src/main/java/com/github/kr328/clash/design/custom/editor/YamlUuidSync.kt" \
  "$ROOT/design/src/main/java/com/github/kr328/clash/design/custom/editor/YamlPairs.kt" \
  "$ROOT/design/src/main/java/com/github/kr328/clash/design/custom/editor/TextSearch.kt" \
  "$ROOT/app/src/main/java/com/github/kr328/clash/custom/RestoreCarrierSwitchPolicy.kt" \
  "$ROOT/app/src/main/java/com/github/kr328/clash/custom/BackupExtrasRestorePolicy.kt" \
  "$ROOT/common/src/main/java/com/github/kr328/clash/common/custom/CarrierSwitchTogglePolicy.kt" \
  "$ROOT/common/src/main/java/com/github/kr328/clash/common/custom/CarrierSwitchModel.kt" \
  "$ROOT/common/src/main/java/com/github/kr328/clash/common/custom/CarrierSwitchRename.kt" \
  "$ROOT/common/src/main/java/com/github/kr328/clash/common/custom/ProxyIpSourceRename.kt" \
  "$ROOT/common/src/main/java/com/github/kr328/clash/common/custom/ConfigProxyCount.kt" \
  "$ROOT/common/src/main/java/com/github/kr328/clash/common/custom/UpdateRetryPolicy.kt" \
  "$ROOT/common/src/main/java/com/github/kr328/clash/common/custom/NetworkIdentitySnapshot.kt" \
  "$ROOT/common/src/main/java/com/github/kr328/clash/common/custom/CarrierOperatorConsensus.kt" \
  "$ROOT/common/src/main/java/com/github/kr328/clash/common/custom/CarrierSwitchTargetCheck.kt" \
  "$ROOT/design/src/main/java/com/github/kr328/clash/design/custom/SavedIpSortVisibility.kt" \
  "$ROOT/common/src/main/java/com/github/kr328/clash/common/custom/CarrierSwitchMatcher.kt" \
  "$ROOT/common/src/main/java/com/github/kr328/clash/common/custom/ProxyCountryMatcher.kt" \
  "$ROOT/common/src/main/java/com/github/kr328/clash/common/custom/ProxyIpSelection.kt" \
  "$ROOT/service/src/main/java/com/github/kr328/clash/service/custom/ProxyIpPortPlan.kt" \
  "$ROOT/service/src/main/java/com/github/kr328/clash/service/custom/ProxyIpHealPath.kt" \
  "$ROOT/service/src/main/java/com/github/kr328/clash/service/custom/ProxyIpSourceRecordPolicy.kt" \
  "$ROOT/service/src/main/java/com/github/kr328/clash/service/custom/ProxyIpRerunMark.kt" \
  "$ROOT/service/src/main/java/com/github/kr328/clash/service/custom/ProxyIpResolveGuard.kt" \
  "$ROOT/common/src/main/java/com/github/kr328/clash/common/custom/ProxyIpResultText.kt" \
  "$ROOT/common/src/main/java/com/github/kr328/clash/common/custom/ProxyIpHistory.kt" \
  "$ROOT/common/src/main/java/com/github/kr328/clash/common/custom/ProxyIpHistoryView.kt" \
  "$ROOT/common/src/main/java/com/github/kr328/clash/common/custom/ProxyIpHomeState.kt" \
  "$ROOT/service/src/main/java/com/github/kr328/clash/service/custom/ProxyIpPortRewrite.kt" \
  "$ROOT/common/src/main/java/com/github/kr328/clash/common/custom/ProxyServerScanner.kt" \
  "$ROOT/common/src/main/java/com/github/kr328/clash/common/custom/ProxyIpSourceAutoTarget.kt" \
  "$ROOT/common/src/main/java/com/github/kr328/clash/common/custom/ProxyIpSourceTargetFollow.kt" \
  "$ROOT/common/src/main/java/com/github/kr328/clash/common/custom/ProxyIpNodeCountries.kt" \
  "$ROOT/common/src/main/java/com/github/kr328/clash/common/custom/ProxyIpBackup.kt" \
  "$ROOT/common/src/main/java/com/github/kr328/clash/common/custom/ProxyIpCountryText.kt" \
  "$ROOT/common/src/main/java/com/github/kr328/clash/common/custom/ProxyHostsKeyScanner.kt" \
  "$ROOT/common/src/main/java/com/github/kr328/clash/common/custom/ProxyIpTextRewrite.kt" \
  "$ROOT/common/src/main/java/com/github/kr328/clash/common/custom/ProxyIpSourceRule.kt" \
  "$ROOT/common/src/main/java/com/github/kr328/clash/common/custom/ProxyIpSourceRuleSelection.kt" \
  "$ROOT/service/src/main/java/com/github/kr328/clash/service/custom/ProxyIpSourcePlan.kt" \
  "$ROOT/service/src/main/java/com/github/kr328/clash/service/custom/ProxyIpResolveCache.kt" \
  "$ROOT/service/src/main/java/com/github/kr328/clash/service/custom/ProxyIpScanCache.kt" \
  "$ROOT/service/src/main/java/com/github/kr328/clash/service/custom/ProxyIpSelectionGate.kt" \
  "$ROOT/service/src/main/java/com/github/kr328/clash/service/custom/ProxyIpSourceDomains.kt" \
  "$ROOT/service/src/main/java/com/github/kr328/clash/service/custom/ProxyIpPreResolved.kt" \
  "$ROOT/service/src/main/java/com/github/kr328/clash/service/custom/ProxyIpStagedResolve.kt" \
  "$ROOT/service/src/main/java/com/github/kr328/clash/service/custom/ProxyIpReachLoop.kt" \
  "$ROOT/service/src/main/java/com/github/kr328/clash/service/custom/ProxyIpReachMemory.kt" \
  "$ROOT/service/src/main/java/com/github/kr328/clash/service/custom/ProxyIpManualHandoff.kt" \
  "$ROOT/service/src/main/java/com/github/kr328/clash/service/custom/ProxyIpResolveSnapshot.kt" \
  "$ROOT/service/src/main/java/com/github/kr328/clash/service/custom/ProxyIpSourceFingerprint.kt" \
  "$ROOT/service/src/main/java/com/github/kr328/clash/service/custom/ProxyIpNetworkState.kt" \
  "$ROOT/service/src/main/java/com/github/kr328/clash/service/custom/ProxyIpSelectionWorker.kt" \
  "$ROOT/service/src/main/java/com/github/kr328/clash/service/custom/ProxyIpSourcePlanner.kt" \
  "$ROOT/common/src/main/java/com/github/kr328/clash/common/custom/UptimeFormat.kt" \
  "$ROOT/common/src/main/java/com/github/kr328/clash/common/custom/CloneAppKey.kt" \
  "$ROOT/common/src/main/java/com/github/kr328/clash/common/custom/StampedCache.kt" \
  "$ROOT/service/src/main/java/com/github/kr328/clash/service/custom/NotificationDisplayPolicy.kt" \
  "$ROOT/design/src/main/java/com/github/kr328/clash/design/custom/IpTextFit.kt" \
  "$ROOT/design/src/main/java/com/github/kr328/clash/design/custom/IpTestIpv6.kt" \
  "$ROOT/design/src/main/java/com/github/kr328/clash/design/custom/IpAddressText.kt" \
  "$ROOT/tests/custom/IpAddressTextTests.kt" \
  "$ROOT/design/src/main/java/com/github/kr328/clash/design/custom/editor/EditorWrapStyle.kt" \
  "$ROOT/tests/custom/CarrierOperatorConsensusTests.kt" \
  "$ROOT/tests/custom/CarrierSwitchRenameTests.kt" \
  "$ROOT/tests/custom/ProxyIpSourceRenameTests.kt" \
  "$ROOT/tests/custom/UpdateRetryPolicyTests.kt" \
  "$ROOT/tests/custom/ConfigProxyCountTests.kt" \
  "$ROOT/tests/custom/SavedIpSortVisibilityTests.kt" \
  "$ROOT/tests/custom/CarrierSwitchMatcherTests.kt" \
  "$ROOT/tests/custom/ProxyCountryMatcherTests.kt" \
  "$ROOT/tests/custom/ProxyIpSelectionTests.kt" \
  "$ROOT/tests/custom/ProxyIpBackupTests.kt" \
  "$ROOT/tests/custom/ProxyIpPortPlanTests.kt" \
  "$ROOT/tests/custom/ProxyIpSourceRecordPolicyTests.kt" \
  "$ROOT/tests/custom/ProxyIpRerunMarkTests.kt" \
  "$ROOT/tests/custom/ProxyIpResultTextTests.kt" \
  "$ROOT/tests/custom/ProxyIpHistoryTests.kt" \
  "$ROOT/tests/custom/ProxyIpResolveGuardTests.kt" \
  "$ROOT/tests/custom/ProxyServerScannerTests.kt" \
  "$ROOT/tests/custom/ProxyHostsKeyScannerTests.kt" \
  "$ROOT/tests/custom/ProxyIpTextRewriteTests.kt" \
  "$ROOT/tests/custom/ProxyIpSourcePlanTests.kt" \
  "$ROOT/tests/custom/ProxyIpSourceRuleSelectionTests.kt" \
  "$ROOT/tests/custom/ProxyIpResolveCacheTests.kt" \
  "$ROOT/tests/custom/ProxyIpScanCacheTests.kt" \
  "$ROOT/tests/custom/ProxyIpSelectionGateTests.kt" \
  "$ROOT/tests/custom/ProxyIpSelectionHealTests.kt" \
  "$ROOT/tests/custom/ProxyIpCountryTextTests.kt" \
  "$ROOT/tests/custom/ProxyIpPreResolveTests.kt" \
  "$ROOT/tests/custom/ProxyIpSourcePlannerTests.kt" \
  "$ROOT/tests/custom/ProxyIpStagedResolveTests.kt" \
  "$ROOT/tests/custom/ProxyIpReachLoopTests.kt" \
  "$ROOT/tests/custom/ProxyIpManualHandoffTests.kt" \
  "$ROOT/tests/custom/ProxyIpResolveKeepTests.kt" \
  "$ROOT/tests/custom/ProxyIpSelectionWorkerTests.kt" \
  "$ROOT/tests/custom/ProxyIpSourceAutoTargetTests.kt" \
  "$ROOT/tests/custom/ProxyIpSourceTargetFollowTests.kt" \
  "$ROOT/tests/custom/ProxyIpNodeCountriesTests.kt" \
  "$ROOT/tests/custom/CarrierSwitchTargetCheckTests.kt" \
  "$ROOT/tests/custom/RestoreCarrierSwitchTests.kt" \
  "$ROOT/tests/custom/BackupExtrasRestoreTests.kt" \
  "$ROOT/tests/custom/TestMain.kt" \
  "$ROOT/tests/custom/UptimeFormatTests.kt" \
  "$ROOT/design/src/main/java/com/github/kr328/clash/design/custom/CountryFlag.kt" \
  "$ROOT/tests/custom/CloneAppKeyTests.kt" \
  "$ROOT/tests/custom/CountryFlagTests.kt" \
  "$ROOT/design/src/main/java/com/github/kr328/clash/design/custom/CountryName.kt" \
  "$ROOT/design/src/main/java/com/github/kr328/clash/design/custom/ProxyIpCardCountry.kt" \
  "$ROOT/tests/custom/ProxyIpCardCountryTests.kt" \
  "$ROOT/design/src/main/java/com/github/kr328/clash/design/custom/ConnectionFormat.kt" \
  "$ROOT/tests/custom/ConnectionFormatTests.kt" \
  "$ROOT/tests/custom/StampedCacheTests.kt" \
  "$ROOT/tests/custom/NotificationDisplayPolicyTests.kt" \
  "$ROOT/tests/custom/IpTextFitTests.kt" \
  "$ROOT/tests/custom/IpTestIpv6Tests.kt" \
  "$ROOT/tests/custom/EditorWrapStyleTests.kt" \
  "$ROOT/tests/custom/TextSearchTests.kt" \
  "$ROOT/tests/custom/YamlHighlighterTests.kt" \
  "$ROOT/tests/custom/YamlLintTests.kt" \
  "$ROOT/tests/custom/YamlRenameTests.kt" \
  "$ROOT/tests/custom/YamlFixTests.kt" \
  "$ROOT/tests/custom/YamlLinkTests.kt" \
  "$ROOT/tests/custom/YamlUuidSyncTests.kt" \
  "$ROOT/tests/custom/YamlPairsTests.kt" \
  "$ROOT/app/src/main/java/com/github/kr328/clash/custom/ProviderFileName.kt" \
  "$ROOT/tests/custom/ProviderFileNameTests.kt" \
  "$ROOT/service/src/main/java/com/github/kr328/clash/service/custom/NetworkFailureReason.kt" \
  "$ROOT/tests/custom/NetworkFailureReasonTests.kt" \
  "$ROOT/design/src/main/java/com/github/kr328/clash/design/custom/TestTime.kt" \
  "$ROOT/tests/custom/TestTimeTests.kt" \
  "$ROOT/design/src/main/java/com/github/kr328/clash/design/custom/TimeoutRecord.kt" \
  "$ROOT/tests/custom/TimeoutRecordTests.kt" \
  "$ROOT/app/src/main/java/com/github/kr328/clash/custom/SelectedCountryRule.kt" \
  "$ROOT/tests/custom/SelectedCountryRuleTests.kt" \
  "$ROOT/service/src/main/java/com/github/kr328/clash/service/custom/GroupAlertKeys.kt" \
  "$ROOT/tests/custom/GroupAlertKeysTests.kt" \
  "$ROOT/design/src/main/java/com/github/kr328/clash/design/custom/CoreUpdateRules.kt" \
  "$ROOT/tests/custom/CoreUpdateRulesTests.kt" \
  -include-runtime -d "$OUT_DIR/custom-logic-tests.jar"

java -jar "$OUT_DIR/custom-logic-tests.jar"
