package tunnel

import "github.com/metacubex/mihomo/tunnel"

// Repick CUSTOM #185: called once after a group's latency test; only url-test groups have the method (patch 0006).
func Repick(name string) {
	p := tunnel.Proxies()[name]
	if p == nil {
		return
	}

	if g, ok := p.Adapter().(interface{ Repick() }); ok {
		g.Repick()
	}
}

// Unpin CUSTOM #185: called before a group's manual latency test.
func Unpin(name string) {
	p := tunnel.Proxies()[name]
	if p == nil {
		return
	}

	if g, ok := p.Adapter().(interface{ Unpin() }); ok {
		g.Unpin()
	}
}
