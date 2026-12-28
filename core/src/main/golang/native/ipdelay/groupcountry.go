package ipdelay

// CUSTOM (CUSTOM.md #1, #11, not upstream): the exit country of the nodes testProxy asks nothing about: a server
// written as one IP, and the nodes of a proxy provider. Only a user-tapped test calls this; nothing runs by itself.

import (
	"net/netip"
	"time"

	C "github.com/metacubex/mihomo/constant"
	"github.com/metacubex/mihomo/tunnel"
)

// countryParallel is the most exit country lookups running at the same time, over all tests.
const countryParallel = 4

var countrySlots = make(chan struct{}, countryParallel)

// limitedCountry is lookupCountry with at most countryParallel lookups side by side.
func limitedCountry(px C.Proxy) string {
	countrySlots <- struct{}{}
	defer func() { <-countrySlots }()

	country, _ := lookupCountry(px)

	return country
}

// isOwnServer tells that ip is the very address written as the node's server: no copy of the node is needed to
// reach it.
func isOwnServer(raw map[string]any, ip string) bool {
	server, _ := raw["server"].(string)
	a, err := netip.ParseAddr(server)

	return err == nil && a.Unmap().String() == ip
}

// countryThrough asks the exit country of the node at ip. A node written with that IP is asked through the core's own
// proxy, whose connection the latency test has already opened: a fresh copy of an OpenVPN node had to shake hands
// again and ran out of geoTimeout. Any other address needs a copy bound to it, closed afterwards.
func countryThrough(name string, raw map[string]any, ip string) string {
	if isOwnServer(raw, ip) {
		px := tunnel.Proxies()[name]
		if px == nil {
			px = providerProxy(name)
		}

		if px != nil {
			return limitedCountry(px) // the core's proxy: never closed here
		}
	}

	px := newVariant(raw, ip)
	if px == nil {
		return ""
	}
	defer closeProxy(px)

	return limitedCountry(px)
}

// cachedCountry returns the country of node/ip verified within countryTTL, "" when there is none.
func cachedCountry(name, ip string) string {
	lock.RLock()
	defer lock.RUnlock()

	return countryValueLocked(name + "|" + ip)
}

// countryOnlyIPs lists the addresses of a node that need their own country lookup: the server written as an IP, or
// for a provider node with a domain the IPv4 addresses its card shows. Domains of the profile's own nodes give
// nothing (testProxy asks for them). Nothing is resolved here.
func countryOnlyIPs(name string, raw map[string]any) []string {
	server, _ := raw["server"].(string)
	if server == "" {
		return nil
	}

	if a, err := netip.ParseAddr(server); err == nil {
		return []string{a.Unmap().String()}
	}

	if v, _ := raw["ip-version"].(string); v == "ipv6" {
		return nil
	}

	lock.RLock()
	defer lock.RUnlock()

	if proxies[name] != nil {
		return nil
	}

	if entry, found := hosts[server]; found {
		ips, _ := pickIPs(onlyIPv4(toStrings(entry)), inUseLocked(name), maxHostsIPs, false)

		return ips
	}

	ips, _ := pickIPs(displayIPs[server], inUseLocked(name), maxResolvedIPs, true)

	return ips
}

// lookupOnly asks the exit country of the node at each address and keeps it for the card. reuse: an address
// with a country verified within countryTTL is not asked again. A failed fresh lookup drops the old answer.
func lookupOnly(name string, raw map[string]any, ips []string, reuse bool) {
	for _, ip := range ips {
		if reuse {
			if known := cachedCountry(name, ip); known != "" {
				setResultCountry(name, ip, known)

				continue
			}
		}

		country := countryThrough(name, raw, ip)

		key := name + "|" + ip

		lock.Lock()
		if country != "" {
			countries[key] = country
			countryAt[key] = time.Now()
			pending[key] = country // written to disk by the test's flushPending
			delete(failedAt, key)
		} else {
			delete(countries, key)
			delete(countryAt, key)
		}
		lock.Unlock()

		setResultCountry(name, ip, country)
	}
}

// setResultCountry puts the country into the address's last test result, which the card draws from.
func setResultCountry(name, ip, country string) {
	lock.Lock()
	defer lock.Unlock()

	for i := range results[name] {
		if results[name][i].IP == ip {
			results[name][i].Country = country
		}
	}
}
