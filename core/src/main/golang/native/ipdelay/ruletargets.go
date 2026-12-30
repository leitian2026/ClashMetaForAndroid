package ipdelay

// CUSTOM (CUSTOM.md #24, not upstream): after a network change only the nodes the rules are really using are
// tested: from every group a rule points to (MATCH included), follow the selection down to one node.
//
// Power: nothing runs by itself; one call per network change, one request per node found.

import (
	"context"
	"time"

	"github.com/metacubex/mihomo/adapter/outboundgroup"
	"github.com/metacubex/mihomo/component/testingstate"
	C "github.com/metacubex/mihomo/constant"
	"github.com/metacubex/mihomo/log"
	"github.com/metacubex/mihomo/tunnel"
)

const ruleTargetTimeout = 5 * time.Second // the same as the core's own health check

// TestRuleTargets starts one latency test per node found and returns at once. It does not call MarkTested:
// the other nodes keep their old results.
func TestRuleTargets() {
	for _, target := range ruleTargets() {
		go func(node C.Proxy, url, group string) {
			defer func() {
				if r := recover(); r != nil {
					log.Warnln("Network retest `%s`: %v", node.Name(), r)
				}
			}()

			defer testingstate.Begin(group)() // CUSTOM #185: shown under the group, or the node without one

			ctx, cancel := context.WithTimeout(context.Background(), ruleTargetTimeout)
			defer cancel()

			if url == "" {
				url = testURLOf(node)
			}

			users := groupsUsing(node.Name()) // read before the test: a failed node is left at the next pick

			if _, err := node.URLTest(ctx, url, nil); err != nil {
				for _, user := range users {
					go user.RecoverAll()
				}
			}
		}(target.node, target.url, target.group)
	}
}

type ruleTarget struct {
	node C.Proxy
	url  string // of the deepest auto group on the way; "" when there is none
	// group is the deepest group on the way, the node's own name when a rule points straight at it
	group string
}

// ruleTargets is the distinct nodes (per test URL) in use. A chain ending in DIRECT, REJECT, ... or in a group with nothing
// selected gives none.
func ruleTargets() []ruleTarget {
	var starts []string

	switch tunnel.Mode() {
	case tunnel.Global:
		starts = []string{"GLOBAL"}
	case tunnel.Rule:
		for _, rule := range tunnel.Rules() {
			starts = append(starts, rule.Adapter())
		}
	}

	all := tunnel.Proxies()
	visited := map[string]bool{}
	found := map[string]bool{}

	var out []ruleTarget

	for _, start := range starts {
		current := all[start]
		if current == nil || visited[start] {
			continue
		}

		visited[start] = true

		url := ""
		shown := current.Name()

		name := followSelection(start, func(string) (string, bool) {
			group, ok := current.Adapter().(outboundgroup.ProxyGroup)
			if !ok {
				return "", false
			}

			shown = current.Name()

			// url-test, fallback and load-balance groups (mihomo patch 0007)
			if auto, ok := current.Adapter().(interface{ TestURL() string }); ok {
				url = auto.TestURL()
			}

			now := group.Now()

			for _, member := range group.Proxies() {
				if member.Name() == now {
					current = member

					return now, true
				}
			}

			return "", true
		})

		key := name + "\x00" + url
		if name == "" || found[key] || isBuiltinTarget(current.Type()) {
			continue
		}

		found[key] = true
		out = append(out, ruleTarget{current, url, shown})
	}

	return out
}

func isBuiltinTarget(t C.AdapterType) bool {
	switch t {
	case C.Direct, C.Reject, C.RejectDrop, C.Compatible, C.Pass, C.PassRule, C.Rematch, C.Dns:
		return true
	}

	return false
}
