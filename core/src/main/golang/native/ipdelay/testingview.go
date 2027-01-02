package ipdelay

// CUSTOM (CUSTOM.md #185, not upstream): which groups are being latency tested, for the home page and the proxy
// page. Power: nothing runs by itself; a change is pushed once and the list is built only when the app asks.

import (
	"github.com/metacubex/mihomo/adapter/outboundgroup"
	"github.com/metacubex/mihomo/component/testingstate"
	"github.com/metacubex/mihomo/tunnel"
)

// SortAutoPick is the query that answers with Picking().
const SortAutoPick = 12

type TestingItem struct {
	Group string `json:"group"`
	Since int64  `json:"since"` // unix milliseconds
}

type PickState struct {
	Items   []TestingItem `json:"items"`   // empty when nothing is being tested, oldest first
	Over    int           `json:"over"`    // the warning value when a group's last test was above it, else 0
	Names   string        `json:"names"`   // those groups
	Stopped string        `json:"stopped"` // groups that no longer test after failures
	Stop    int           `json:"stop"`    // the stop value when a group's last test had no node below it, else 0
	Missed  string        `json:"missed"`  // those groups, each with its fastest delay
}

func init() {
	testingstate.OnChange = notifyNow
}

// AlertsChanged tells the app to read the group test notices again (set or dropped outside a running test). Held
// until the screen turns on.
func AlertsChanged() {
	notifyNow()
}

// Picking turns the names being tested into group names: a subscription stands for the groups that use it,
// a node tested outside a group keeps its own name.
func Picking() PickState {
	over, names := outboundgroup.OverLimit()
	state := PickState{Items: []TestingItem{}, Over: over, Names: names, Stopped: outboundgroup.Stopped()}

	state.Stop, state.Missed = outboundgroup.StopMissed() // mihomo patch 0023

	active := testingstate.Active()
	if len(active) == 0 {
		return state
	}

	all := tunnel.Proxies()
	seen := map[string]bool{}

	add := func(name string, since int64) {
		if !seen[name] {
			seen[name] = true
			state.Items = append(state.Items, TestingItem{name, since})
		}
	}

	for _, item := range active {
		if proxy := all[item.Name]; proxy != nil {
			if _, ok := proxy.Adapter().(outboundgroup.ProxyGroup); ok {
				add(item.Name, item.Since)

				continue
			}
		}

		used := false

		for name, proxy := range all {
			group, ok := proxy.Adapter().(outboundgroup.ProxyGroup)
			if !ok {
				continue
			}

			for _, provider := range group.Providers() {
				if provider.Name() == item.Name {
					add(name, item.Since)
					used = true

					break
				}
			}
		}

		if !used {
			add(item.Name, item.Since)
		}
	}

	return state
}
