package ipdelay

// CUSTOM #180 (not part of upstream): the light "does this address work through the node" check of the country IP
// auto-apply page. One try, one request to the node's own test URL through a copy of the node whose `server` is the
// address (and whose `port` is the given one, when the page writes a port too), with a short time limit of the
// caller's choice. Nothing is looked up afterwards (no exit country, no owner).

import (
	"fmt"
	"sync/atomic"
	"time"

	"github.com/metacubex/mihomo/tunnel"
)

// TryReach returns the delay in milliseconds, or the failure in the core's own words. port 0 keeps the node's own
// port. "node not found" means the loaded config has no node of that name (the caller must not read that as a dead
// address).
func TryReach(name, server string, port int, timeout time.Duration) (int, string) {
	lock.RLock()
	raw := proxies[name]
	lock.RUnlock()

	if raw == nil {
		return 0, "node not found"
	}

	if port > 0 {
		withPort := make(map[string]any, len(raw))
		for key, value := range raw {
			withPort[key] = value
		}

		withPort["port"] = port
		raw = withPort
	}

	testURL := defaultTestURL
	if p := tunnel.Proxies()[name]; p != nil {
		testURL = testURLOf(p)
	}

	atomic.AddInt32(&selfDialing, 1) // our own sockets are not real traffic
	defer atomic.AddInt32(&selfDialing, -1)

	px := newVariant(raw, server)
	if px == nil {
		return 0, "cannot build the node with this server"
	}
	defer closeProxy(px)

	status, elapsed, _, err := requestPhased(px, testURL, timeout)
	if err != nil {
		return 0, err.Error()
	}

	if status < 200 || status >= 400 {
		return 0, fmt.Sprintf("HTTP %d", status)
	}

	delay := int(elapsed.Milliseconds())
	if delay <= 0 {
		delay = 1
	}

	return delay, ""
}
