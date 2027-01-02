// Package ipdelay is a CUSTOM addition (not part of upstream), see CUSTOM.md #1 and #7.
//
//  1. Per-IP test: measures the delay of every IPv4 address behind a node's `server`
//     (taken from the profile's `hosts:` entry, or resolved from the domain when there is no
//     such entry) and, through the same temporary node, asks a "what is my country" service
//     where the traffic exits. The last result per proxy is kept for the UI.
//  2. Current IP: tells the home page which node IP is in use. The node is the one that carries
//     the active connections (their chains); its IP is the one the core dialed most recently
//     (observed through the socket hook), or its only address.
//
// Power: nothing here runs on its own. Tests only start when the user taps the URL-test
// button (TestGroup, called from the exported healthCheck); the socket hook only does a map
// lookup when the core opens a socket anyway; the country of the current IP is looked up at
// most once per IP (and retried at most every few minutes) when the home page asks.
package ipdelay

import (
	"cfa/native/issues"

	"context"
	"encoding/json"
	"fmt"
	"math/rand"
	"net"
	"net/http"
	"net/netip"
	"sort"
	"strings"
	"sync"
	"sync/atomic"
	"syscall"
	"time"

	"github.com/metacubex/mihomo/adapter"
	"github.com/metacubex/mihomo/adapter/outboundgroup"
	"github.com/metacubex/mihomo/component/dialer"
	"github.com/metacubex/mihomo/component/resolver"
	C "github.com/metacubex/mihomo/constant"
	"github.com/metacubex/mihomo/log"
	"github.com/metacubex/mihomo/tunnel"
	"github.com/metacubex/mihomo/tunnel/statistic"
)

// IPDelay is one tested address. Delay > 0: milliseconds, 0: failed / timeout.
// Country is the exit country code (e.g. "US") seen through that address, "" if unknown.
type IPDelay struct {
	IP      string `json:"ip"`
	Delay   int    `json:"delay"`
	Country string `json:"country,omitempty"`
	At      int64  `json:"at,omitempty"` // CUSTOM (CUSTOM.md #12): when the test finished, unix milliseconds

	// CUSTOM (CUSTOM.md #1, r41): how many addresses the node has in all (found now, plus the ones in use) and
	// whether this one is an address requests went through lately. InUse is filled in by Get, not stored.
	Total int  `json:"total,omitempty"`
	InUse bool `json:"inUse,omitempty"`

	Port string `json:"port,omitempty"` // CUSTOM (CUSTOM.md #55): the node's port, set for display only

	Skipped bool `json:"skipped,omitempty"` // CUSTOM #1: the country was not asked (not the selected node)
}

const (
	maxHostsIPs    = 8               // CUSTOM.md #1 (r44): most `hosts:` addresses tested per node
	maxResolvedIPs = 2               // CUSTOM.md #1 (r44): most addresses tested that were found by resolving the domain (the one in use comes on top)
	gapMin         = 1 * time.Second // CUSTOM.md #1 (r44): the tests of one node go one after the other, with a random pause of gapMin to gapMax between two
	gapMax         = 3 * time.Second
	testTimeout    = 5 * time.Second
	displayResolveTimeout = 3 * time.Second // CUSTOM.md #55: how long the proxy page waits for the domains it resolves
	geoTimeout     = 4 * time.Second
	retryAfter     = 5 * time.Minute
	defaultTestURL = "https://www.gstatic.com/generate_204"
)

type used struct {
	node string
	ip   string
}

// CUSTOM.md #55 / #178: address families resolved for proxy cards, cached per profile load.
var (
	displayIPs    = map[string][]string{}
	displayIPv6   = map[string][]string{}
	displayFailed = map[string]time.Time{}
)

var (
	lock       sync.RWMutex
	proxies    = map[string]map[string]any{} // proxy name -> raw proxy mapping
	hosts      = map[string]any{}            // raw `hosts:` of the profile
	results    = map[string][]IPDelay{}      // proxy name -> last result
	tracked    = map[string]string{}         // server ip -> proxy name (for the socket hook)
	nodeIPs    = map[string][]string{}       // proxy name -> every address its server may use
	ambiguous  = map[string]bool{}           // ips that other `hosts:` entries (e.g. DoH) also map to
	lastByNode = map[string]string{}         // proxy name -> ip dialed most recently
	lastPort   = map[string]string{}         // proxy name -> port of that dial (CUSTOM.md #8)
	countries  = map[string]string{}         // node + "|" + ip -> country code
	countryAt  = map[string]time.Time{}       // when the country was last verified
	probing    = map[string]bool{}           // node + "|" + ip -> lookup running
	failedAt   = map[string]time.Time{}      // node + "|" + ip -> last failed lookup
	lastUsed   used

	// exit countries learned by a running test, written to disk once the test is over (CUSTOM.md #11)
	pending = map[string]string{}

	// > 0 while our own temporary nodes dial, so that those sockets are not mistaken for
	// real traffic by the socket hook.
	selfDialing int32

	hookOnce sync.Once

	// change notification (see SetOnChange); guarded by notifyLock, never held together with `lock`
	notifyLock  sync.Mutex
	onChange    func()
	notifyTimer *time.Timer
	notified    string // node|ip|country that the listener was last told about

	// CUSTOM.md #7, #10: the set the listener was last told about, and the last address put in the history
	notifiedNode string
	notifiedIPs  map[string]bool
	histLast     string
)

// notifyDelay lets the new connection register itself (so that Current sees it) and merges bursts
// of dials into one notification.
const notifyDelay = 800 * time.Millisecond

// SetOnChange registers the listener that is told when what Current() returns has changed
// (another node IP in use, or its exit country became known). It is event driven: a single
// delayed call is scheduled only when a dial to a different node IP is observed; nothing runs
// while the node IP stays the same.
func SetOnChange(f func()) {
	notifyLock.Lock()
	onChange = f
	notified = ""
	notifiedNode, notifiedIPs, histLast = "", nil, ""
	notifyLock.Unlock()
}

func scheduleNotify() {
	notifyLock.Lock()
	defer notifyLock.Unlock()

	if onChange == nil || notifyTimer != nil {
		return
	}

	notifyTimer = time.AfterFunc(notifyDelay, fireNotify)
}

func fireNotify() {
	notifyLock.Lock()
	notifyTimer = nil
	f := onChange
	notifyLock.Unlock()

	if f == nil {
		return
	}

	node, ips, more := CurrentSet() // also starts the country lookups that are still missing

	key := setKey(node, ips, more)

	notifyLock.Lock()
	same := key == notified
	notified = key
	prevNode, prevIPs := notifiedNode, notifiedIPs
	notifiedNode, notifiedIPs = node, make(map[string]bool, len(ips))

	for _, e := range ips {
		notifiedIPs[e.IP] = true
	}

	last := histLast
	notifyLock.Unlock()

	if same {
		return
	}

	// CUSTOM.md #10: the history gets an address when it first shows up in the set (or the node changed),
	// not every time the addresses take turns as the most recent one.
	for i := len(ips) - 1; i >= 0; i-- {
		e := ips[i]

		if node != prevNode || !prevIPs[e.IP] || node+"|"+e.IP == last {
			recordHistory(node, e.IP, e.Country)

			notifyLock.Lock()
			histLast = node + "|" + e.IP
			notifyLock.Unlock()
		}
	}

	if deferNotifyIfScreenOff() {
		return
	}

	f()
}

// RawProxies returns a copy of the raw `proxies:` mappings of the loaded profile, keyed by name
// (CUSTOM.md #22: the config check reads the fields the user wrote).
func RawProxies() map[string]map[string]any {
	lock.RLock()
	defer lock.RUnlock()

	out := make(map[string]map[string]any, len(proxies))
	for k, v := range proxies {
		out[k] = v
	}

	return out
}

// NodeAddresses returns every address the core may dial for a node (its literal server IP, or the
// `hosts:` entry of its server name); empty when the server is a plain domain.
func NodeAddresses(name string) []string {
	lock.RLock()
	defer lock.RUnlock()

	return append([]string(nil), nodeIPs[name]...)
}

var dohServers []string // DoH addresses written in the profile's `dns:` section

// CaptureDNS remembers the `https://` DNS servers of the profile's `dns:` section (CUSTOM.md #22: the
// config check asks them for ECH configs). The argument is `any` and is walked through JSON, so this does
// not depend on the field names of the core's RawDNS.
func CaptureDNS(rawDNS any) {
	var found []string
	var parsed any
	var policy []PolicyEntry // CUSTOM.md #26

	if data, err := json.Marshal(rawDNS); err == nil {
		var tree any

		if json.Unmarshal(data, &tree) == nil {
			collectHTTPS(tree, &found)
			parsed = tree // CUSTOM.md #25: the DNS check reads the whole section
			policy = parsePolicy(data)
		}
	}

	setPolicy(policy) // CUSTOM.md #26: nameserver-policy with its order

	lock.Lock()
	dohServers = found
	dnsTree = parsed
	lock.Unlock()
}

// DoHServers returns the DoH servers captured by CaptureDNS, `#options` suffixes removed.
func DoHServers() []string {
	lock.RLock()
	defer lock.RUnlock()

	return append([]string(nil), dohServers...)
}

func collectHTTPS(v any, out *[]string) {
	switch t := v.(type) {
	case string:
		if strings.HasPrefix(t, "https://") {
			if i := strings.IndexByte(t, '#'); i >= 0 {
				t = t[:i]
			}

			for _, e := range *out {
				if e == t {
					return
				}
			}

			*out = append(*out, t)
		}
	case []any:
		for _, e := range t {
			collectHTTPS(e, out)
		}
	case map[string]any:
		keys := make([]string, 0, len(t))
		for k := range t {
			keys = append(keys, k)
		}

		sort.Strings(keys) // same order every time

		for _, k := range keys {
			collectHTTPS(t[k], out)
		}
	}
}

// CaptureConfig stores the raw `proxies:` and `hosts:` of the loaded profile and
// clears old results. Arguments are `any` on purpose so it does not depend on
// the exact field types of the core's RawConfig.
func CaptureConfig(rawProxies any, rawHosts any) {
	newProxies := map[string]map[string]any{}

	if list, ok := normalize(rawProxies).([]any); ok {
		for _, item := range list {
			m, ok := item.(map[string]any)
			if !ok {
				continue
			}

			if name, _ := m["name"].(string); name != "" {
				newProxies[name] = withPeerServer(m) // CUSTOM (CUSTOM.md #1)
			}
		}
	}

	newHosts := map[string]any{}

	if m, ok := normalize(rawHosts).(map[string]any); ok {
		newHosts = m
	}

	// every address the core may dial for a node: literal server IPs and `hosts:` entries
	newNodeIPs := map[string][]string{}
	servers := map[string]bool{}

	for name, raw := range newProxies {
		server, _ := raw["server"].(string)
		if server == "" {
			continue
		}

		servers[server] = true

		var values []string

		if _, err := netip.ParseAddr(server); err == nil {
			values = []string{server}
		} else if entry, found := newHosts[server]; found {
			values = toStrings(entry)
		}

		for _, v := range values {
			if a, err := netip.ParseAddr(v); err == nil {
				newNodeIPs[name] = append(newNodeIPs[name], a.Unmap().String())
			}
		}
	}

	// `hosts:` entries that are not a node's server (e.g. the DoH domain of the dns section) make
	// the core open sockets to their addresses itself. Those sockets say nothing about which node
	// IP is in use, so such addresses are not watched by the socket hook.
	newAmbiguous := map[string]bool{}

	for key, entry := range newHosts {
		if servers[key] {
			continue
		}

		for _, v := range toStrings(entry) {
			if a, err := netip.ParseAddr(v); err == nil {
				newAmbiguous[a.Unmap().String()] = true
			}
		}
	}

	newTracked := map[string]string{}

	for name, list := range newNodeIPs {
		for _, ip := range list {
			if _, exists := newTracked[ip]; !exists && !newAmbiguous[ip] {
				newTracked[ip] = name
			}
		}
	}

	// CUSTOM.md #11: exit countries remembered from earlier runs, so no probe is needed for them
	names := make(map[string]bool, len(newProxies))
	for name := range newProxies {
		names[name] = true
	}

	saved := savedCountries(names)
	savedNames := make(map[string]string, len(saved))
	savedAt := make(map[string]time.Time, len(saved))
	for key, entry := range saved {
		savedNames[key] = entry.Country
		savedAt[key] = time.Unix(entry.At, 0)
	}

	lock.Lock()
	proxies = newProxies
	hosts = newHosts
	results = map[string][]IPDelay{}
	displayIPs = map[string][]string{} // CUSTOM.md #55
	displayIPv6 = map[string][]string{} // CUSTOM.md #178
	displayFailed = map[string]time.Time{}
	tracked = newTracked
	nodeIPs = newNodeIPs
	ambiguous = newAmbiguous
	lastByNode = map[string]string{}
	lastPort = map[string]string{} // CUSTOM (CUSTOM.md #8)
	recent = map[string][]useRec{} // CUSTOM (CUSTOM.md #7)
	shown = map[string]string{}
	countries = savedNames
	countryAt = savedAt
	pending = map[string]string{}
	probing = map[string]bool{}
	failedAt = map[string]time.Time{}
	lastUsed = used{}
	lock.Unlock()

	resetReach() // CUSTOM.md #37
}

// InstallSocketHook wraps the core's socket hook (set in delegate.Init) so that the node IP
// of the most recent connection is remembered. The original hook is always called first.
// `home` is the core's home directory; it only tells where the persistent files go.
func InstallSocketHook(home string) {
	setDataDir(home) // CUSTOM.md #10, #11: where the small persistent files live

	installUseHook() // CUSTOM.md #7: which address each request really goes through

	hookOnce.Do(func() {
		prev := dialer.DefaultSocketHook

		dialer.DefaultSocketHook = func(network, address string, conn syscall.RawConn) error {
			if prev != nil {
				if err := prev(network, address, conn); err != nil {
					return err
				}
			}

			record(address)

			return nil
		}
	})
}

func record(address string) {
	if atomic.LoadInt32(&selfDialing) > 0 {
		return
	}

	host, port, err := net.SplitHostPort(address)
	if err != nil {
		return
	}

	a, err := netip.ParseAddr(host)
	if err != nil {
		return
	}

	ip := a.Unmap().String()

	lock.RLock()
	node, ok := tracked[ip]
	lock.RUnlock()

	if !ok {
		return
	}

	lock.Lock()
	changed := lastUsed.node != node || lastUsed.ip != ip
	lastUsed = used{node: node, ip: ip}
	lastByNode[node] = ip
	lastPort[node] = port // CUSTOM (CUSTOM.md #8)
	lock.Unlock()

	if changed {
		scheduleNotify()
	}
}

// activeNodes counts the active connections per node, by looking for node names in the chains.
func activeNodes() map[string]int {
	names := knownNodeNames() // CUSTOM (CUSTOM.md #7): provider nodes too

	counts := map[string]int{}

	statistic.DefaultManager.Range(func(c statistic.Tracker) bool {
		for _, name := range c.Chains() {
			if names[name] {
				counts[name]++
			}
		}

		return true
	})

	return counts
}

func probeCountry(key string, raw map[string]any, ip string) {
	defer func() {
		if r := recover(); r != nil {
			log.Warnln("IP country probe %s: %v", ip, r)
		}
	}()

	atomic.AddInt32(&selfDialing, 1)
	defer atomic.AddInt32(&selfDialing, -1)

	// CUSTOM #1: a node written with this IP is asked through the core's own proxy (OpenVPN needs that)
	country := countryThrough(strings.TrimSuffix(key, "|"+ip), raw, ip)

	lock.Lock()

	delete(probing, key)

	if country != "" {
		countries[key] = country
		countryAt[key] = time.Now()
		delete(failedAt, key)
	} else {
		failedAt[key] = time.Now()
	}

	lock.Unlock()

	if country != "" {
		setResultCountry(strings.TrimSuffix(key, "|"+ip), ip, country) // CUSTOM #7: a tested card gets the flag too
		rememberCountries(map[string]string{key: country})             // CUSTOM.md #11
		scheduleNotify()                                               // the flag can now be shown
	}
}

// Get returns the last result of a proxy (nil if none).
func Get(name string) []IPDelay {
	lock.RLock()
	defer lock.RUnlock()

	src := results[name]
	if len(src) == 0 {
		return nil
	}

	out := make([]IPDelay, len(src))
	copy(out, src)

	// CUSTOM.md #1 (r41): mark the addresses requests went through lately
	usedNow := map[string]bool{}
	for _, ip := range inUseLocked(name) {
		usedNow[ip] = true
	}

	for i := range out {
		out[i].InUse = usedNow[out[i].IP]
		if countryValueLocked(name + "|" + out[i].IP) == "" {
			out[i].Country = ""
		}
	}

	return out
}

// GetForDisplay returns the existing IPv4 test results plus up to four IPv6 addresses.
// IPv6 is display-only (Delay -1); this function never starts a lookup.
func GetForDisplay(name string) []IPDelay {
	lock.RLock()
	defer lock.RUnlock()

	raw := rawNodeLocked(name) // CUSTOM (CUSTOM.md #1, #55): also the nodes of a proxy provider
	if raw == nil {
		return nil
	}

	server, _ := raw["server"].(string)
	if server == "" {
		return nil
	}

	version, _ := raw["ip-version"].(string)
	inUse := inUseLocked(name)
	usedNow := make(map[string]bool, len(inUse))
	for _, ip := range inUse {
		usedNow[ip] = true
	}

	var out []IPDelay
	if version != "ipv6" {
		if tested := results[name]; len(tested) > 0 {
			out = make([]IPDelay, len(tested))
			copy(out, tested)
			for i := range out {
				out[i].InUse = usedNow[out[i].IP]
				if countryValueLocked(name + "|" + out[i].IP) == "" {
					out[i].Country = ""
				}
			}
		} else {
			var all []string
			if lit, err := netip.ParseAddr(server); err == nil {
				lit = lit.Unmap()
				if lit.Is4() {
					all = []string{lit.String()}
				}
			} else if entry, found := hosts[server]; found {
				all = onlyIPv4(toStrings(entry))
			} else {
				all = displayIPs[server]
			}

			ips, _ := pickIPs(all, inUse, maxHostsIPs, false)
			for _, ip := range ips {
				out = append(out, IPDelay{IP: ip, Delay: -1, Country: countryValueLocked(name + "|" + ip), InUse: usedNow[ip]})
			}
		}
	}

	if version != "ipv4" {
		var all []string
		if lit, err := netip.ParseAddr(server); err == nil {
			if lit.Is6() && !lit.Is4In6() {
				all = []string{lit.String()}
			}
		} else if entry, found := hosts[server]; found {
			all = onlyIPv6(toStrings(entry))
		} else {
			all = displayIPv6[server]
		}

		for _, ip := range pickDisplayIPv6(all, inUse) {
			out = append(out, IPDelay{IP: ip, Delay: -1, Country: countryValueLocked(name + "|" + ip), InUse: usedNow[ip]})
		}
	}

	return withDisplayPort(out, raw)
}

// PrepareDisplay resolves, once, the server domains of the given nodes that have no `hosts:` entry, so that
// GetForDisplay can list their addresses (CUSTOM.md #55). Called when the proxy page loads a group: the domains are
// resolved side by side and the call waits for them at most displayResolveTimeout; what is already known (or failed
// lately) is not asked again, so reopening the page costs nothing. Nothing runs by itself.
func PrepareDisplay(names []string) {
	ensureProviderNodesFor(names) // CUSTOM (CUSTOM.md #1, #55): read the provider files first (changed ones only)

	lock.RLock()

	todo := map[string]bool{}
	providerTodo := 0 // CUSTOM: domains of provider nodes taken so far, at most providerResolveMax

	for _, name := range names {
		raw := proxies[name]
		fromProvider := false

		if raw == nil {
			raw = provNodes[name] // CUSTOM (CUSTOM.md #1, #55)
			fromProvider = true
		}

		if raw == nil {
			continue
		}

		server, _ := raw["server"].(string)
		if server == "" {
			continue
		}

		if _, err := netip.ParseAddr(server); err == nil {
			continue
		}

		if _, found := hosts[server]; found {
			continue
		}

		if _, done4 := displayIPs[server]; done4 {
			continue
		}
		if _, done6 := displayIPv6[server]; done6 {
			continue
		}

		if at, failed := displayFailed[server]; failed && time.Since(at) < retryAfter {
			continue
		}

		if fromProvider && !todo[server] { // CUSTOM (CUSTOM.md #1, #55): a big subscription is resolved in batches
			if providerTodo >= providerResolveMax {
				continue
			}

			providerTodo++
		}

		todo[server] = true
	}

	lock.RUnlock()

	if len(todo) == 0 {
		return
	}

	wg := &sync.WaitGroup{}

	for server := range todo {
		wg.Add(1)

		go func(server string) {
			defer wg.Done()

			defer func() {
				if r := recover(); r != nil {
					log.Warnln("IP display resolve %s: %v", server, r)
				}
			}()

			ctx, cancel := context.WithTimeout(context.Background(), displayResolveTimeout)
			defer cancel()

			addrs, err := resolver.LookupIP(ctx, server)

			list := make([]string, 0, len(addrs))
			for _, a := range addrs {
				list = append(list, fmt.Sprint(a))
			}

			list4 := onlyIPv4(list)
			list6 := onlyIPv6(list)

			sort.Slice(list4, func(i, j int) bool {
				return netip.MustParseAddr(list4[i]).Less(netip.MustParseAddr(list4[j]))
			})
			sort.Slice(list6, func(i, j int) bool {
				return netip.MustParseAddr(list6[i]).Less(netip.MustParseAddr(list6[j]))
			})

			lock.Lock()
			if err != nil || len(list4)+len(list6) == 0 {
				displayFailed[server] = time.Now()
			} else {
				displayIPs[server] = list4
				displayIPv6[server] = list6
			}
			lock.Unlock()
		}(server)
	}

	wg.Wait()
}

// TestGroup tests every IPv4 address of every node in the group. It blocks until
// all tests finished (or timed out), like the core's own health check.
func TestGroup(groupName string) {
	defer func() {
		if r := recover(); r != nil {
			log.Warnln("IP delay test `%s`: %v", groupName, r)
		}
	}()

	defer flushPending() // CUSTOM.md #11: write the countries learned by this test once

	MarkTested() // CUSTOM.md #24: the core's own latency test of this group has just finished (the caller ran it first)

	p := tunnel.Proxies()[groupName]
	if p == nil {
		return
	}

	g, ok := p.Adapter().(outboundgroup.ProxyGroup)
	if !ok {
		return
	}

	atomic.AddInt32(&selfDialing, 1)
	defer atomic.AddInt32(&selfDialing, -1)

	members := g.Proxies()
	memberNames := make([]string, 0, len(members))
	for _, px := range members {
		memberNames = append(memberNames, px.Name())
	}
	ensureProviderNodesFor(memberNames) // CUSTOM (CUSTOM.md #1): provider nodes get their country too

	top, selected := selectedChain(p) // CUSTOM #1: only the selected node is asked for its country
	tested := false

	wg := &sync.WaitGroup{}

	for _, px := range members {
		if _, isGroup := px.Adapter().(outboundgroup.ProxyGroup); isGroup {
			continue
		}

		name := px.Name()

		lock.RLock()
		raw := rawNodeLocked(name)
		inProfile := proxies[name] != nil
		lock.RUnlock()

		if raw == nil {
			continue
		}

		testURL := testURLOf(px)
		passed := px.LastDelayForTestUrl(testURL) < 0xffff // the core's own latency test has just run

		if !inProfile && !passed {
			continue
		}

		tested = tested || name == selected

		wg.Add(1)

		go func(name string, raw map[string]any, testURL string) {
			defer wg.Done()

			if inProfile {
				testProxy(name, raw, testURL, true, name == selected)
			}

			if passed && name == selected { // CUSTOM (CUSTOM.md #1): the addresses testProxy does not test
				lookupOnly(name, raw, countryOnlyIPs(name, raw), true)
			}
		}(name, raw, testURL)
	}

	wg.Wait()

	if !tested { // the selected node sits behind a nested group
		lookupNested(top, selected)
	}
}

func testURLOf(px C.Proxy) string {
	// same rule the core bridge uses to pick the URL shown as delay
	for k := range px.ExtraDelayHistories() {
		if len(k) > 0 {
			return k
		}
	}

	return defaultTestURL
}

// testProxy tests the addresses of a node. reuse (the group button, CUSTOM.md #11): a country verified within
// countryTTL is not asked again; the card button passes false and always asks. ask: false tests the delay only.
func testProxy(name string, raw map[string]any, testURL string, reuse, ask bool) {
	all, fromHosts := candidateIPs(raw)
	if len(all) == 0 {
		all, fromHosts = providerLiteralIP(name, raw) // CUSTOM (CUSTOM.md #1): a provider node written with one IPv4 is tested too
	}

	if len(all) == 0 {
		lock.Lock()
		delete(results, name)
		lock.Unlock()

		return
	}

	// addresses found by resolving the domain are tracked too, so the home page can show them
	lock.Lock()
	if len(nodeIPs[name]) == 0 {
		nodeIPs[name] = append(nodeIPs[name], all...)
	}

	for _, ip := range all {
		if _, exists := tracked[ip]; !exists && !ambiguous[ip] {
			tracked[ip] = name
		}
	}

	// CUSTOM.md #1 (r44): the addresses the user wrote in `hosts:` are all tested (up to maxHostsIPs, the ones in
	// use among them); of the addresses found by resolving the domain only the first maxResolvedIPs are tested,
	// and the one in use on top of them.
	inUse := inUseLocked(name)

	var ips []string

	total := 0 // only a domain without a `hosts:` entry says "N in all, M tested"

	if fromHosts {
		ips, _ = pickIPs(all, inUse, maxHostsIPs, false)
	} else {
		ips, total = pickIPs(all, inUse, maxResolvedIPs, true)
	}

	lock.Unlock()

	list := make([]IPDelay, len(ips))
	asked := make([]bool, len(ips)) // CUSTOM.md #11: countries looked up now, not taken from the cache

	// CUSTOM.md #1 (r44): one after the other, a random 1 to 3 seconds between two (the pause is not part of the
	// measured delay). Different nodes still run side by side.
	for i, ip := range ips {
		list[i].IP = ip
		list[i].Total = total

		if i > 0 {
			time.Sleep(gapMin + time.Duration(rand.Int63n(int64(gapMax-gapMin))))
		}

		func() {
			defer func() {
				if r := recover(); r != nil {
					log.Warnln("IP delay test `%s` %s: %v", name, ip, r)
				}
			}()

			known := ""
			if reuse {
				known = cachedCountry(name, ip)
			}

			list[i].Delay, list[i].Country, asked[i] = testIP(raw, ip, testURL, known, ask)
			list[i].Skipped = !ask && list[i].Country == ""
		}()
	}

	testedAt := time.Now()
	now := testedAt.UnixMilli()

	lock.Lock()

	for i := range list {
		list[i].At = now // CUSTOM.md #12
	}

	results[name] = list

	// CUSTOM: a successful result from the existing per-IP latency test proves this node is reachable.
	for _, item := range list {
		if item.Delay > 0 {
			issues.ResolveByExtra(issues.KindIP, name)
			break
		}
	}

	for i, item := range list {
		if asked[i] && item.Country != "" { // a cached answer keeps its old time
			key := name + "|" + item.IP

			// the same answer verified again must refresh its time on disk too; rememberCountries
			// skips the write when it was learned within the last hour
			pending[key] = item.Country

			countries[key] = item.Country
			countryAt[key] = testedAt
		}
	}
	lock.Unlock()
}

// inUseLocked returns the addresses requests of the node went through lately (CUSTOM.md #7), or the one the core
// dialed last. The caller holds lock.
func inUseLocked(node string) []string {
	var out []string

	for _, r := range recent[node] {
		out = append(out, r.ip)
	}

	if len(out) == 0 {
		if last, ok := lastByNode[node]; ok {
			out = []string{last}
		}
	}

	return out
}

// inUseV4 returns the IPv4 addresses of `inUse` (as written by netip, without duplicates), in the same order.
func inUseV4(inUse []string) []string {
	var out []string

	seen := map[string]bool{}

	for _, s := range inUse {
		a, err := netip.ParseAddr(s)
		if err != nil {
			continue
		}

		a = a.Unmap()

		ip := a.String()
		if !a.Is4() || seen[ip] {
			continue
		}

		seen[ip] = true

		out = append(out, ip)
	}

	return out
}

// pickIPs chooses the addresses to test. The result keeps the order of `all`, in-use addresses that are not in it
// come last. `total` is how many addresses there are: all of `all` and the in-use ones that are not in it.
//
//   - withInUseOnTop false (`hosts:` addresses): the IPv4 addresses in use first (they are what the node really
//     uses), then the first ones of `all`, at most `limit` in all.
//   - withInUseOnTop true (addresses found by resolving the domain, CUSTOM.md #1 r44): the first `limit` of `all`,
//     and on top of them the one address in use that was used last (the first of `inUse`), when it is not among them.
func pickIPs(all, inUse []string, limit int, withInUseOnTop bool) (picked []string, total int) {
	inAll := make(map[string]bool, len(all))
	for _, ip := range all {
		inAll[ip] = true
	}

	total = len(all)

	usedList := inUseV4(inUse)

	for _, ip := range usedList {
		if !inAll[ip] {
			total++
		}
	}

	chosen := map[string]bool{}

	if withInUseOnTop {
		for _, ip := range all {
			if len(chosen) >= limit {
				break
			}

			chosen[ip] = true
		}

		if len(usedList) > 0 {
			chosen[usedList[0]] = true
		}
	} else {
		for _, ip := range usedList {
			if len(chosen) < limit {
				chosen[ip] = true
			}
		}

		for _, ip := range all {
			if len(chosen) >= limit {
				break
			}

			chosen[ip] = true
		}
	}

	for _, ip := range all {
		if chosen[ip] {
			picked = append(picked, ip)
			delete(chosen, ip)
		}
	}

	for _, ip := range usedList {
		if chosen[ip] {
			picked = append(picked, ip)
			delete(chosen, ip)
		}
	}

	return picked, total
}

// flushPending writes the exit countries learned during a test (CUSTOM.md #11).
func flushPending() {
	lock.Lock()
	found := pending
	pending = map[string]string{}
	lock.Unlock()

	rememberCountries(found)
}

// Lookup returns the address the core most recently dialed for `node` (or its only address) and,
// when already known, the exit country behind it. It never starts a probe (CUSTOM.md #8).
func Lookup(node string) (ip, country string) {
	lock.RLock()
	defer lock.RUnlock()

	if rec := recent[node]; len(rec) > 0 { // CUSTOM.md #7: the address a request went through last
		ip = rec[0].ip
	} else if last, ok := lastByNode[node]; ok {
		ip = last
	} else if list := nodeIPs[node]; len(list) == 1 {
		ip = list[0]
	}

	if ip == "" {
		return "", ""
	}

	return ip, countryValueLocked(node+"|"+ip)
}

// CountryOf returns the exit country already known for that node and address, "" when it is not.
// It never starts a probe (CUSTOM.md #20).
func CountryOf(node, ip string) string {
	lock.RLock()
	defer lock.RUnlock()

	return countryValueLocked(node+"|"+ip)
}

// candidateIPs returns the IPv4 addresses behind the node's server, or nil when
// there is nothing to compare (server is already an IP, node is ipv6 only, ...).
// fromHosts is true when they are the ones the user wrote in `hosts:` (CUSTOM.md #1 r44), false when they were
// found by resolving the domain.
func candidateIPs(raw map[string]any) (ips []string, fromHosts bool) {
	server, _ := raw["server"].(string)
	if server == "" {
		return nil, false
	}

	if v, _ := raw["ip-version"].(string); v == "ipv6" {
		return nil, false
	}

	if _, err := netip.ParseAddr(server); err == nil {
		return nil, false // literal IP: a single address, nothing to compare
	}

	lock.RLock()
	entry, found := hosts[server]
	lock.RUnlock()

	if found {
		return onlyIPv4(toStrings(entry)), true // the order the user wrote
	}

	// CUSTOM.md #1 (r41): sorted, so that the same addresses come first every time (the DNS answer comes in any order)
	out := onlyIPv4(lookup(server))

	sort.Slice(out, func(i, j int) bool {
		return netip.MustParseAddr(out[i]).Less(netip.MustParseAddr(out[j]))
	})

	return out, false
}

func lookup(host string) []string {
	ctx, cancel := context.WithTimeout(context.Background(), testTimeout)
	defer cancel()

	addrs, err := resolver.LookupIP(ctx, host)
	if err != nil {
		log.Warnln("IP delay resolve %s: %s", host, err.Error())

		return nil
	}

	out := make([]string, 0, len(addrs))

	for _, a := range addrs {
		out = append(out, fmt.Sprint(a))
	}

	return out
}

func onlyIPv4(values []string) []string {
	out := make([]string, 0, len(values))
	seen := map[string]bool{}

	for _, s := range values {
		a, err := netip.ParseAddr(s)
		if err != nil {
			continue
		}

		a = a.Unmap()
		if !a.Is4() || seen[a.String()] {
			continue
		}

		seen[a.String()] = true

		out = append(out, a.String())
	}

	return out
}

func toStrings(v any) []string {
	switch t := v.(type) {
	case string:
		return []string{t}
	case []any:
		out := make([]string, 0, len(t))

		for _, e := range t {
			if s, ok := e.(string); ok {
				out = append(out, s)
			}
		}

		return out
	}

	return nil
}

// newVariant builds a temporary copy of the node pointing at `ip`. It is never registered
// anywhere; call closeProxy when done.
func newVariant(raw map[string]any, ip string) C.Proxy {
	m := make(map[string]any, len(raw))
	for k, v := range raw {
		m[k] = v
	}

	m["server"] = ip

	// Pass the active tunnel just as mihomo does in config/config.go:903. The by-name
	// dialer requires the proxydialer.Tunnel interface (component/proxydialer/byname.go:22-33).
	px, err := adapter.ParseProxy(m, adapter.WithTunnelForAPI(tunnel.Tunnel))
	if err != nil {
		log.Warnln("IP delay %s: %s", ip, err.Error())

		return nil
	}

	return px
}

// release pooled connections of the temporary node (e.g. xhttp reuse)
func closeProxy(px C.Proxy) {
	if c, ok := any(px).(interface{ Close() error }); ok {
		_ = c.Close()
	}
}

// testIP measures the delay through the node at `ip` and, when that works, returns its exit country:
// `known` when the caller already has it, else it is looked up (asked = true) (CUSTOM.md #1, #11).
func testIP(raw map[string]any, ip, rawURL, known string, ask bool) (delay int, country string, asked bool) {
	px := newVariant(raw, ip)
	if px == nil {
		return 0, "", false
	}
	defer closeProxy(px)

	status, _, elapsed, err := requestVia(px, rawURL, testTimeout, false)
	if err != nil || status < 200 || status >= 400 {
		return 0, "", false
	}

	delay = int(elapsed.Milliseconds())
	if delay <= 0 {
		delay = 1
	}

	if known != "" || !ask {
		return delay, known, false
	}

	return delay, limitedCountry(px), true
}

// geo services that answer with the country of the requester
var geoServices = []struct {
	url   string
	parse func(body []byte) (country, ip string)
}{
	{"https://api.country.is/", func(body []byte) (string, string) {
		var v struct {
			Country string `json:"country"`
			IP      string `json:"ip"`
		}

		if json.Unmarshal(body, &v) != nil {
			return "", ""
		}

		ip := ""
		if addr, err := netip.ParseAddr(strings.TrimSpace(v.IP)); err == nil {
			ip = addr.String()
		}
		return v.Country, ip
	}},
	{"https://ipinfo.io/country", func(body []byte) (string, string) {
		return strings.TrimSpace(string(body)), ""
	}},
}

// lookupCountry asks the geo services, through px, where the traffic exits. The IP is available only
// when api.country.is returns it; the ipinfo.io/country fallback contains only the country code.
func lookupCountry(px C.Proxy) (country, exitIP string) {
	for _, svc := range geoServices {
		status, body, _, err := requestVia(px, svc.url, geoTimeout, true)
		if err != nil || status != http.StatusOK {
			continue
		}

		rawCountry, ip := svc.parse(body)
		if code := strings.ToUpper(strings.TrimSpace(rawCountry)); validCountry(code) {
			return code, ip
		}
	}

	return "", ""
}

func validCountry(code string) bool {
	return len(code) == 2 && code[0] >= 'A' && code[0] <= 'Z' && code[1] >= 'A' && code[1] <= 'Z'
}

// requestVia keeps the country / reachability caller's result shape. The actual HTTP/TLS transport is shared
// with TryIP and TryTarget; these service requests retain HTTP/1.1 behavior and the 4096-byte body limit.
func requestVia(px C.Proxy, rawURL string, timeout time.Duration, wantBody bool) (int, []byte, time.Duration, error) {
	bodyLimit := int64(0)
	if wantBody {
		bodyLimit = 4096
	}
	result, err := requestSnapshotVia(px, rawURL, timeout, bodyLimit, false)
	if err != nil {
		return 0, nil, 0, err
	}
	return result.Status, result.Body, result.Elapsed, nil
}

// normalize converts whatever the yaml decoder produced into plain
// map[string]any / []any trees.
func normalize(v any) any {
	switch t := v.(type) {
	case map[string]any:
		m := make(map[string]any, len(t))
		for k, e := range t {
			m[k] = normalize(e)
		}

		return m
	case map[any]any:
		m := make(map[string]any, len(t))
		for k, e := range t {
			m[fmt.Sprint(k)] = normalize(e)
		}

		return m
	case map[string]string:
		m := make(map[string]any, len(t))
		for k, e := range t {
			m[k] = e
		}

		return m
	case []any:
		s := make([]any, len(t))
		for i, e := range t {
			s[i] = normalize(e)
		}

		return s
	case []map[string]any:
		s := make([]any, len(t))
		for i, e := range t {
			s[i] = normalize(e)
		}

		return s
	default:
		return v
	}
}
