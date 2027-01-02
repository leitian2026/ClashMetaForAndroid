package ipdelay

// CUSTOM (CUSTOM.md #1, not upstream): the exit country of a manual group's selected node, asked when it is
// tapped or when the page of its group is shown. The request travels through healthCheck with a marked name.
//
// Power: nothing runs by itself. At most one address of one node is asked per call, nothing when a country
// verified within countryTTL is known, a failed one not again within retryAfter, never while the screen is off.

import (
	"net/netip"
	"strings"
	"time"

	"cfa/native/screenstate"

	"github.com/metacubex/mihomo/log"
	"github.com/metacubex/mihomo/tunnel"
)

// selectedPrefix must match ProxySelectedCountry.REQUEST_PREFIX of the app.
const selectedPrefix = "\x01country\x01"

// LookupSelected returns false when request is not such a lookup. It blocks until the lookup is over.
func LookupSelected(request string) bool {
	name, ok := strings.CutPrefix(request, selectedPrefix)
	if !ok {
		return false
	}

	defer func() {
		if r := recover(); r != nil {
			log.Warnln("Selected node country `%s`: %v", name, r)
		}
	}()

	lookupSelected(name)

	return true
}

// lookupSelected follows name down its selections to a node and asks about the IPv4 address that node uses.
func lookupSelected(name string) {
	if !screenstate.Interactive() {
		return
	}

	proxy := tunnel.Proxies()[name]
	if proxy == nil {
		ensureProviderNodesFor([]string{name})
		proxy = providerProxy(name)
	}

	_, leaf := selectedChain(proxy)
	if leaf == "" {
		return
	}

	ensureProviderNodesFor([]string{leaf})

	lock.Lock()

	raw := rawNodeLocked(leaf)
	if raw == nil { // DIRECT, REJECT, ...
		lock.Unlock()

		return
	}

	ip := ""
	if used := inUseV4(inUseLocked(leaf)); len(used) > 0 {
		ip = used[0]
	} else {
		ip = currentIPLocked(leaf)
	}

	if a, err := netip.ParseAddr(ip); err != nil || !a.Is4() {
		lock.Unlock()

		return
	}

	key := leaf + "|" + ip
	known := countryValueLocked(key)
	due := known == "" && !probing[key] && time.Since(failedAt[key]) > retryAfter

	if due {
		probing[key] = true
	}

	lock.Unlock()

	if known != "" {
		setResultCountry(leaf, ip, known)
	} else if due {
		probeCountry(key, raw, ip)
	}
}
