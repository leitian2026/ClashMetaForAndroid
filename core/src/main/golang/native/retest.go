package main

import "cfa/native/ipdelay"

// CUSTOM (CUSTOM.md #24): what the service process tells the core about the network.
//
//	"changed": record the network-change time and expire the reachability answer. A lit screen probes
//	           immediately; a dark screen defers the probe until the screen turns on.
//	"run":     latency test of the nodes in use only (ipdelay.TestRuleTargets), once each. None of the extra
//	           per-IP requests of a manual test (CUSTOM.md #1). The call returns at once; the test runs on.
//
// Nothing here runs on its own: the service process calls it once after the network settled (and, when the
// screen was off at that moment, once when the screen turns on).
func retest(mode string) map[string]any {
	switch mode {
	case "changed":
		ipdelay.MarkNetworkChanged()
	case "run":
		runRetest()
	}

	return map[string]any{"ok": true}
}

func runRetest() {
	// no profile loaded yet (or the core is stopping): there is nothing to test
	defer func() { _ = recover() }()

	ipdelay.TestRuleTargets()
}
