package conftest

// CUSTOM #180 (not part of upstream): mode "reach" of the IP test request. The country IP auto-apply page asks it before
// it writes an address: does the node work with its server replaced by this address? It is a light check: at most
// reachTries tries (it stops at the first that works), each with a short limit, and nothing is looked up afterwards.
// Unlike the other per-address modes it does not take the shared "one run at a time" slot, so it neither cancels a
// test the config check page is running nor is cancelled by it.

import (
	"time"

	"cfa/native/ipdelay"
)

const (
	reachTries   = 2
	reachTimeout = 3 * time.Second
)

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

	row := IPRow{IP: t.Text}

	for try := 0; try < reachTries; try++ {
		ms, failure := ipdelay.TryReach(rep.Node, t.Text, reachTimeout)
		if failure == "" {
			row.OK, row.Ms, row.Reason = true, ms, ""

			break
		}

		if failure == "node not found" {
			rep.Error = failure

			return rep
		}

		row.Reason = failure
	}

	rep.Rows = []IPRow{row}

	return rep
}
