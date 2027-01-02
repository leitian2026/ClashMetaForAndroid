package main

import (
	"cfa/native/ipdelay"

	"github.com/metacubex/mihomo/adapter/outboundgroup"
)

// CUSTOM (CUSTOM.md #24): what the service process tells the core about the network.
//
//	"changed": record the network-change time and expire the reachability answer. A lit screen probes
//	           immediately; a dark screen defers the probe until the screen turns on.
//	"run":     url-test groups in use without their saved node pick first (CUSTOM.md #185), then latency test of
//	           the nodes in use only (ipdelay.TestRuleTargets), once each. None of the extra per-IP requests of
//	           a manual test (CUSTOM.md #1). The call returns at once; the test runs on.
//	"pick":    only the CUSTOM.md #185 part, after a node was tapped. Returns at once.
//
// Nothing here runs on its own: the service process calls it once after the network settled (and, when the
// screen was off at that moment, once when the screen turns on).
func retest(mode string) map[string]any {
	switch mode {
	case "changed":
		ipdelay.MarkNetworkChanged()
		outboundgroup.ClearOverLimit() // CUSTOM #185: measured on the old network
		outboundgroup.ReviveGroups()   // the new network may reach what the old one did not
		ipdelay.AlertsChanged()
	case "clearover": // CUSTOM #185: the reset button of the home page
		outboundgroup.ClearOverLimit()
		ipdelay.AlertsChanged()
	case "run":
		go runRetest()
	case "pick":
		go func() {
			ipdelay.StopUnusedPick()
			ipdelay.PickMissing()
		}()
	}

	return map[string]any{"ok": true}
}

func runRetest() {
	// no profile loaded yet (or the core is stopping): there is nothing to test
	defer func() { _ = recover() }()

	ipdelay.PickMissing()
	ipdelay.TestRuleTargets()
}
