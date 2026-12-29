package main

//#include "bridge.h"
import "C"

import (
	"strings"

	"cfa/native/config"
	"cfa/native/conftest"
	"cfa/native/connlist"
	"cfa/native/errlog"
	"cfa/native/ipdelay"
	"cfa/native/issues"
	"cfa/native/issuecheck"
)

// CUSTOM (CUSTOM.md #8): active connections for the app's connections page.

//export queryCustomConnections
func queryCustomConnections(sortMode C.int, filter C.c_string) *C.char {
	if int(sortMode) == connlist.SortMux { // CUSTOM.md #20: the per-node socket summary, not the list
		return marshalJson(connlist.QueryMux())
	}

	if int(sortMode) == errlog.SortErrors { // CUSTOM.md #21: recent warnings and errors, not connections
		return marshalJson(errlog.Query())
	}

	if int(sortMode) == conftest.SortCheck { // CUSTOM.md #22 #25: runs the config check (ECH or DNS), the filter is its request
		return marshalJson(conftest.RunAny(C.GoString(filter)))
	}

	if int(sortMode) == config.SortValidate { // CUSTOM.md #27: check a profile folder (the filter), nothing is loaded
		return marshalJson(config.Validate(C.GoString(filter)))
	}

	if int(sortMode) == config.SortEffective { // CUSTOM.md #30: the config the core really runs, over the user's (the filter is the profile folder)
		return marshalJson(config.Effective(C.GoString(filter)))
	}

	if int(sortMode) == config.SortProviderFiles { // CUSTOM.md #46: where the provider files of a profile are (the filter)
		return marshalJson(config.ProviderFiles(C.GoString(filter)))
	}

	if int(sortMode) == config.SortLogLevel { // CUSTOM.md #31: change the core's log level now (the filter is the level)
		return marshalJson(config.SetLogLevel(C.GoString(filter)))
	}

	if int(sortMode) == issues.SortIssues { // CUSTOM.md #53: problems of the running config (the filter is a command)
		command := C.GoString(filter)
		switch command {
		case "screen|1":
			issuecheck.SetScreenInteractive(true)
			return marshalJson(issues.Query())
		case "screen|0":
			issuecheck.SetScreenInteractive(false)
			return marshalJson(issues.Query())
		}
		return marshalJson(issues.Command(command))
	}

	if int(sortMode) == ipdelay.SortAutoPick { // CUSTOM.md #185: the url-test group being tested
		return marshalJson(ipdelay.Picking())
	}

	if int(sortMode) == ipdelay.SortNodeInfo { // CUSTOM.md #23 #24: IPv6-only nodes, last test time, last network change
		return marshalJson(ipdelay.NodeInfo())
	}

	if int(sortMode) == ipdelay.SortRetest { // CUSTOM.md #24: the network changed / run a latency test
		return marshalJson(retest(C.GoString(filter)))
	}

	return marshalJson(connlist.Query(int(sortMode), C.GoString(filter)))
}

//export closeCustomConnection
func closeCustomConnection(id C.c_string) C.int {
	if C.GoString(id) == errlog.ClearID { // CUSTOM.md #21: forget the recorded errors
		errlog.Clear()
		return 1
	}

	if sid := C.GoString(id); strings.HasPrefix(sid, issues.IgnorePrefix) || strings.HasPrefix(sid, issues.UnignorePrefix) || sid == issues.ClearID {
		switch { // CUSTOM.md #53
		case sid == issues.ClearID:
			issues.Clear()
		case strings.HasPrefix(sid, issues.IgnorePrefix):
			issues.SetIgnored(strings.TrimPrefix(sid, issues.IgnorePrefix), true)
		default:
			issues.SetIgnored(strings.TrimPrefix(sid, issues.UnignorePrefix), false)
		}

		return 1
	}

	if C.GoString(id) == conftest.CancelCheckID { // CUSTOM.md #101: cancel ECH and DNS checks
		if conftest.CancelCheck() {
			return 1
		}
		return 0
	}

	if C.GoString(id) == conftest.CancelIPTestID { // CUSTOM.md #43: stop the running "test other IPs"
		if conftest.CancelIPTest() {
			return 1
		}

		return 0
	}

	if C.GoString(id) == conftest.FlushDNSID { // CUSTOM.md #26: clear the core's DNS cache
		if conftest.FlushDNS() {
			return 1
		}

		return 0
	}

	if C.GoString(id) == conftest.FlushFakeIPID { // CUSTOM.md #26: forget the fake-ip map and close every connection
		if conftest.FlushFakeIP() {
			connlist.Close(connlist.CloseAll)

			return 1
		}

		return 0
	}

	if connlist.Close(C.GoString(id)) {
		return 1
	}

	return 0
}
