package ipdelay

// CUSTOM (CUSTOM.md #7, not upstream): the home card and the notification also name nodes of proxy providers,
// reached through any number of nested groups.
//
// Power: nothing runs by itself. These are only called from CurrentSet, i.e. when the app asks for the state.

import (
	"net/netip"

	"github.com/metacubex/mihomo/adapter/outboundgroup"
	C "github.com/metacubex/mihomo/constant"
	"github.com/metacubex/mihomo/tunnel"
)

// knownNodeNames is the names of the nodes of the profile and of its providers. A provider file is only
// read again when it changed (see ensureProviderNodes).
func knownNodeNames() map[string]bool {
	ensureProviderNodes()

	lock.RLock()
	defer lock.RUnlock()

	names := make(map[string]bool, len(proxies)+len(provNodes))
	for name := range proxies {
		names[name] = true
	}

	for name := range provNodes {
		names[name] = true
	}

	return names
}

// selectedNode follows what is selected in the group of the MATCH rule (GLOBAL in global mode), group by
// group, down to a node. "" when that ends in no known node (DIRECT, load balance, ...).
func selectedNode() string {
	start := ""

	switch tunnel.Mode() {
	case tunnel.Global:
		start = "GLOBAL"
	case tunnel.Rule:
		for _, rule := range tunnel.Rules() {
			if rule.RuleType() == C.MATCH {
				start = rule.Adapter()
			}
		}
	}

	current := tunnel.Proxies()[start]
	if current == nil {
		return ""
	}

	name := followSelection(start, func(string) (string, bool) {
		group, ok := current.Adapter().(outboundgroup.ProxyGroup)
		if !ok {
			return "", false
		}

		now := group.Now()

		for _, member := range group.Proxies() {
			if member.Name() == now {
				current = member

				return now, true
			}
		}

		return "", true // a group with nothing selected: no node to show
	})

	ensureProviderNodes()

	lock.RLock()
	defer lock.RUnlock()

	if rawNodeLocked(name) == nil {
		return ""
	}

	return name
}

// followSelection walks from `start` through next (name -> selected member, false when name is not a group)
// and returns the node it ends at; "" for a cycle or an empty group.
func followSelection(start string, next func(string) (string, bool)) string {
	name := start
	seen := map[string]bool{}

	for name != "" && !seen[name] {
		seen[name] = true

		member, isGroup := next(name)
		if !isGroup {
			return name
		}

		name = member
	}

	return ""
}

// currentIPLocked is the address to show for node when no request has told one. The caller holds lock.
func currentIPLocked(node string) string {
	if list := nodeIPs[node]; len(list) == 1 {
		return list[0] // a single address: nothing to choose from
	}

	if last, ok := lastByNode[node]; ok {
		return last
	}

	if list := nodeIPs[node]; len(list) > 0 {
		return list[0]
	}

	server, _ := rawNodeLocked(node)["server"].(string)
	if a, err := netip.ParseAddr(server); err == nil {
		return a.Unmap().String()
	}

	if list := onlyIPv4(toStrings(hosts[server])); len(list) > 0 {
		return list[0]
	}

	if list := displayIPs[server]; len(list) > 0 {
		return list[0]
	}

	return ""
}
