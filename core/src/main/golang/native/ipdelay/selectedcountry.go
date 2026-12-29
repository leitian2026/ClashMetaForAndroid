package ipdelay

// CUSTOM (CUSTOM.md #1, not upstream): a group test asks the exit country of one node only, the one the group
// really uses after the test.

import (
	"github.com/metacubex/mihomo/adapter/outboundgroup"
	C "github.com/metacubex/mihomo/constant"
	"github.com/metacubex/mihomo/tunnel"
)

// selectedChain follows the current selections down from a group. top is the group's own selected member, leaf the
// node at the end; both "" when nothing is selected (load-balance) or the selections go in a circle.
func selectedChain(proxy C.Proxy) (top, leaf string) {
	seen := map[string]bool{}

	for proxy != nil && !seen[proxy.Name()] {
		seen[proxy.Name()] = true

		group, ok := proxy.Adapter().(outboundgroup.ProxyGroup)
		if !ok {
			return top, proxy.Name()
		}

		now := group.Now()
		proxy = nil

		for _, member := range group.Proxies() {
			if member.Name() == now {
				proxy = member

				break
			}
		}

		if top == "" && proxy != nil {
			top = proxy.Name()
		}
	}

	return "", ""
}

// lookupNested asks for the node behind a nested group, which the tested group's own members do not include. It is
// skipped when the member leading to it did not pass the test.
func lookupNested(top, leaf string) {
	if leaf == "" || top == leaf {
		return
	}

	member := tunnel.Proxies()[top]
	if member == nil {
		member = providerProxy(top)
	}

	if member == nil || member.LastDelayForTestUrl(testURLOf(member)) >= 0xffff {
		return
	}

	ensureProviderNodesFor([]string{leaf})

	lock.RLock()
	raw := rawNodeLocked(leaf)
	inUse := inUseV4(inUseLocked(leaf))
	lock.RUnlock()

	if raw == nil {
		return
	}

	ips := countryOnlyIPs(leaf, raw)
	if len(ips) == 0 && len(inUse) > 0 {
		ips = inUse[:1] // a domain node of the profile: the address it is using
	}

	lookupOnly(leaf, raw, ips, true)
}
