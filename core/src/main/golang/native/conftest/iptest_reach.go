package conftest

// CUSTOM #180 (not part of upstream): mode "reach" of the IP test request. The country IP auto-apply page asks it before
// it writes an address: does the node work with its server replaced by this address (and, when the page writes a port
// too, with that port: request field "ports" holds the one port)? It is a light check: at most reachTries tries (it
// stops at the first that works, and does not repeat a failure that a second try cannot change), each with a short
// limit, and nothing is looked up afterwards. Unlike the other per-address modes it does not take the shared "one run
// at a time" slot, so it neither cancels a test the config check page is running nor is cancelled by it.

import (
	"strconv"
	"strings"
	"time"

	"cfa/native/ipdelay"
)

const (
	reachTries   = 2
	reachTimeout = 3 * time.Second
)

// reachPort reads the one port of the request; 0 (keep the node's port) for anything that is not a port.
func reachPort(text string) int {
	port, err := strconv.Atoi(strings.TrimSpace(text))
	if err != nil || port < 1 || port > 65535 {
		return 0
	}

	return port
}

// reachRetryable is false for a failure that a second try would not change: the other side answered (an HTTP status)
// or the way there is refused or missing. A timeout or a reset may be a lost packet, so those are tried again.
func reachRetryable(failure string) bool {
	if strings.HasPrefix(failure, "HTTP ") {
		return false
	}

	lower := strings.ToLower(failure)
	for _, definite := range []string{"connection refused", "no route to host", "network is unreachable"} {
		if strings.Contains(lower, definite) {
			return false
		}
	}

	return true
}

// runReach answers one address. rep.Error is set when the check could not be made (no node name, no address, or the
// node is not in the loaded config); a dead address is a row with OK false.
func runReach(req IPRequest, rep IPReport) IPReport {
	rep.At = time.Now().UnixMilli()

	if rep.Node == "" {
		rep.Error = "no node"

		return rep
	}

	t, ok := firstTarget(req.IPs, false)
	if !ok {
		rep.Error = "no address"

		return rep
	}

	port := reachPort(req.Ports)
	row := IPRow{IP: t.Text}

	for try := 0; try < reachTries; try++ {
		ms, failure := ipdelay.TryReach(rep.Node, t.Text, port, reachTimeout)
		if failure == "" {
			row.OK, row.Ms, row.Reason = true, ms, ""

			break
		}

		if failure == "node not found" {
			rep.Error = failure

			return rep
		}

		row.Reason = failure

		if !reachRetryable(failure) {
			break
		}
	}

	rep.Rows = []IPRow{row}

	return rep
}
