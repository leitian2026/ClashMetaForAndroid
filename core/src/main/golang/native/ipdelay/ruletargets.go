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

const (
	ruleTargetTimeout = 5 * time.Second // the same as the core's own health check
	heldTargetTimeout = 3 * time.Second // the first of the tests of a node an auto group holds (mihomo patch 0016)
)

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

			if url == "" {
				url = testURLOf(node)
			}

			// held before the test: a failed node would be left at the next pick
			timeout := ruleTargetTimeout
			var holds []func(bool)
			for _, user := range groupsUsing(node.Name()) {
				if done := user.HoldNode(node.Name()); done != nil {
					holds = append(holds, done)
					timeout = heldTargetTimeout
				}
			}

			failed := false
			defer func() {
				for _, done := range holds {
					done(failed)
				}
			}()

			ctx, cancel := context.WithTimeout(context.Background(), timeout)
			defer cancel()

			_, err := node.URLTest(ctx, url, nil)
			failed = err != nil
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
	starts := ruleStarts()

	all := tunnel.Proxies()
	visited := map[string]bool{}
	found := map[string]bool{}

	var out []ruleTarget

	for i := 0; i < len(starts); i++ { // grows: groups under a load-balance group
		start := starts[i]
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

			// a load-balance group uses all of its members: the groups among them are followed too
			if current.Type() == C.LoadBalance {
				for _, member := range group.Proxies() {
					if _, isGroup := member.Adapter().(outboundgroup.ProxyGroup); isGroup {
						starts = append(starts, member.Name())
					}
				}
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
