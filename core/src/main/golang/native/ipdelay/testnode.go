package ipdelay

import (
	"sync/atomic"

	"github.com/metacubex/mihomo/adapter/outboundgroup"
	"github.com/metacubex/mihomo/log"
	"github.com/metacubex/mihomo/tunnel"
)

// TestNode tests the addresses of one node: the lightning button on a node card of the proxy page (CUSTOM.md #1).
// It returns false when name is not a node of the profile (a group or an unknown name), so that the caller falls back
// to the group health check. Like TestGroup it blocks until the test is over. It does not call MarkTested: the
// group's own latency test was not run.
func TestNode(name string) (handled bool) {
	ensureProviderNodesFor([]string{name}) // CUSTOM (CUSTOM.md #1): a node of a proxy provider is found in its file

	lock.RLock()
	raw := rawNodeLocked(name)
	lock.RUnlock()

	if raw == nil {
		return false
	}

	testURL := defaultTestURL

	px := tunnel.Proxies()[name]
	if px == nil {
		px = providerProxy(name) // CUSTOM (CUSTOM.md #1): the core keeps provider nodes out of tunnel.Proxies()
	}

	if px != nil {
		if _, isGroup := px.Adapter().(outboundgroup.ProxyGroup); isGroup {
			return false
		}

		testURL = testURLOf(px)
	}

	handled = true

	defer func() {
		if r := recover(); r != nil {
			log.Warnln("IP delay test `%s`: %v", name, r)
		}
	}()

	defer flushPending() // write the countries learned by this test once

	atomic.AddInt32(&selfDialing, 1)
	defer atomic.AddInt32(&selfDialing, -1)

	testProxy(name, raw, testURL, false, true)

	// CUSTOM (CUSTOM.md #1): a node of the profile written with one IP has nothing to compare, only its country is asked
	lock.RLock()
	inProfile := proxies[name] != nil
	lock.RUnlock()

	if inProfile {
		lookupOnly(name, raw, countryOnlyIPs(name, raw), false)
	}

	return true
}
