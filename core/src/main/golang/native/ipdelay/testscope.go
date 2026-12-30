package ipdelay

// CUSTOM (CUSTOM.md #185, not upstream): tells the core which auto groups the rules are going through, so that
// the automatic group tests leave the others alone (mihomo patch 0015).
//
// Power: nothing runs by itself; the core asks when it is about to test. It only walks the current selections.

import (
	"github.com/metacubex/mihomo/adapter/outboundgroup"
	"github.com/metacubex/mihomo/adapter/provider"
	C "github.com/metacubex/mihomo/constant"
	"github.com/metacubex/mihomo/log"
	"github.com/metacubex/mihomo/tunnel"
)

func init() {
	provider.InUse = groupsInUse
}

// groupsInUse follows the selections from every rule, sub-rules and dialer-proxy included. A selector only leads
// on to the selected member; a load-balance group uses all of its members.
func groupsInUse() (out []provider.Scope) {
	defer func() {
		if r := recover(); r != nil {
			log.Warnln("Groups in use: %v", r)
		}
	}()

	var starts []string

	switch tunnel.Mode() {
	case tunnel.Global:
		starts = []string{"GLOBAL"}
	case tunnel.Rule:
		for _, rule := range tunnel.Rules() {
			starts = append(starts, rule.Adapter())
		}
		for _, rules := range tunnel.SubRules() {
			for _, rule := range rules {
				starts = append(starts, rule.Adapter())
			}
		}
	}

	all := tunnel.Proxies()
	seen := map[string]bool{}

	var walk func(proxy C.Proxy)

	walk = func(proxy C.Proxy) {
		if proxy == nil || seen[proxy.Name()] {
			return
		}

		seen[proxy.Name()] = true

		group, ok := proxy.Adapter().(outboundgroup.ProxyGroup)
		if !ok {
			if dialer := proxy.ProxyInfo().DialerProxy; dialer != "" {
				walk(all[dialer])
			}

			return
		}

		members := group.Proxies()

		switch proxy.Type() {
		case C.URLTest, C.Fallback, C.LoadBalance:
			out = append(out, provider.Scope{Group: proxy.Name(), Members: members})
		}

		now := group.Now()

		for _, member := range members {
			if proxy.Type() == C.LoadBalance || member.Name() == now {
				walk(member)
			}
		}
	}

	for _, start := range starts {
		walk(all[start])
	}

	return out
}
