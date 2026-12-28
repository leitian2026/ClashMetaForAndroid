package ipdelay

// CUSTOM (CUSTOM.md #1, #55, not upstream): nodes that come from proxy providers (subscriptions).
//
// CaptureConfig only knows the `proxies:` written in the profile itself, so the node cards of a provider
// never got addresses and their lightning button did nothing. This file reads the raw `proxies:` list out
// of the provider files on disk (the same files the core keeps for its providers) and keeps it in provNodes,
// so that GetForDisplay, PrepareDisplay and TestNode can treat those nodes like the ones in `proxies`.
//
// Power: nothing runs by itself. The files are only looked at when the proxy page loads a group that has a
// node unknown to `proxies`, or when a card's lightning button is tapped. A look is one os.Stat per
// provider file; a file is parsed again only when its modification time or size changed.
//
// Names: a node is found by the name it has in the provider file. A provider whose `override:` renames the
// nodes (prefix, suffix, regex) shows other names on the cards, so those nodes are not found.

import (
	"net/netip"
	"os"
	"sort"
	"sync"
	"time"

	C "github.com/metacubex/mihomo/constant"
	"github.com/metacubex/mihomo/tunnel"
	yamlv3 "go.yaml.in/yaml/v3"
)

// providerResolveMax is the most server domains of provider nodes that one PrepareDisplay call resolves.
// A subscription can have hundreds of nodes; the domains still missing are resolved by the next call.
const providerResolveMax = 20

type provStamp struct {
	mod  int64
	size int64
}

type provFileData struct {
	stamp provStamp
	nodes []map[string]any
}

var (
	provFiles []string                         // provider files of the loaded profile (guarded by lock)
	provGen   int                              // bumped by every CaptureProviders (guarded by lock)
	provData  = map[string]provFileData{}      // file -> what was read from it (guarded by lock)
	provNodes = map[string]map[string]any{}    // node name -> raw proxy mapping (guarded by lock)
	provMu    sync.Mutex                       // one refresh at a time; never taken while holding lock
)

// CaptureProviders remembers where the provider files of the loaded profile are. `path` of every provider
// has been made absolute by the profile processor before this is called. It reads nothing.
func CaptureProviders(rawProviders map[string]map[string]any) {
	seen := map[string]bool{}
	files := make([]string, 0, len(rawProviders))

	for _, p := range rawProviders {
		path, _ := p["path"].(string)
		if path == "" || seen[path] {
			continue
		}

		seen[path] = true

		files = append(files, path)
	}

	sort.Strings(files)

	lock.Lock()
	provFiles = files
	provGen++
	provData = map[string]provFileData{}
	provNodes = map[string]map[string]any{}
	lock.Unlock()
}

// rawNodeLocked returns the raw mapping of a node of the profile or of a provider, nil when unknown.
// The caller holds lock.
func rawNodeLocked(name string) map[string]any {
	if raw := proxies[name]; raw != nil {
		return raw
	}

	return provNodes[name]
}

// ensureProviderNodesFor refreshes the provider nodes when one of `names` is not a node of the profile.
// Group names and DIRECT also land here, which costs only the os.Stat calls of ensureProviderNodes.
func ensureProviderNodesFor(names []string) {
	lock.RLock()

	need := false

	if len(provFiles) > 0 {
		for _, name := range names {
			if proxies[name] == nil {
				need = true

				break
			}
		}
	}

	lock.RUnlock()

	if need {
		ensureProviderNodes()
	}
}

// ensureProviderNodes makes provNodes match the provider files as they are now. Files whose stamp did not
// change are not read again.
func ensureProviderNodes() {
	provMu.Lock()
	defer provMu.Unlock()

	lock.RLock()
	files := provFiles
	old := provData
	gen := provGen
	lock.RUnlock()

	next := make(map[string]provFileData, len(files))
	changed := false

	for _, file := range files {
		info, err := os.Stat(file)
		if err != nil || info.IsDir() {
			continue // not downloaded yet
		}

		stamp := provStamp{mod: info.ModTime().UnixNano(), size: info.Size()}

		if d, ok := old[file]; ok && d.stamp == stamp {
			next[file] = d

			continue
		}

		next[file] = provFileData{stamp: stamp, nodes: readProviderFile(file)}
		changed = true
	}

	if !changed && len(next) == len(old) {
		return
	}

	nodes := map[string]map[string]any{}
	names := map[string]bool{}

	for _, file := range files {
		for _, m := range next[file].nodes {
			name, _ := m["name"].(string)
			if name == "" {
				continue
			}

			if _, dup := nodes[name]; !dup { // the first provider (in file order) wins
				nodes[name] = m
				names[name] = true
			}
		}
	}

	saved := savedCountries(names) // exit countries remembered from earlier runs, like CaptureConfig does (#11)

	lock.Lock()
	defer lock.Unlock()

	if gen != provGen {
		return // the profile was loaded again meanwhile
	}

	provData = next
	provNodes = nodes

	for key, entry := range saved {
		if _, have := countries[key]; !have {
			countries[key] = entry.Country
			countryAt[key] = time.Unix(entry.At, 0)
		}
	}
}

// readProviderFile returns the `proxies:` list of a provider file. A file in another format (a list of share
// links, base64) gives nothing.
func readProviderFile(path string) []map[string]any {
	data, err := os.ReadFile(path)
	if err != nil {
		return nil
	}

	var doc struct {
		Proxies []any `yaml:"proxies"`
	}

	if err := yamlv3.Unmarshal(data, &doc); err != nil {
		return nil
	}

	out := make([]map[string]any, 0, len(doc.Proxies))

	for _, item := range doc.Proxies {
		if m, ok := normalize(item).(map[string]any); ok {
			out = append(out, withPeerServer(m))
		}
	}

	return out
}

// providerProxy finds the runtime node of a provider by name. The core keeps provider nodes out of
// tunnel.Proxies(), but the card's test needs the node to pick the same test URL as the group test.
func providerProxy(name string) C.Proxy {
	for _, p := range tunnel.Providers() {
		for _, px := range p.Proxies() {
			if px.Name() == name {
				return px
			}
		}
	}

	return nil
}

// providerLiteralIP returns the server of a provider node whose server is a single IPv4 address. candidateIPs
// gives nothing for it (nothing to compare), so the card's lightning button did nothing; for a provider node the
// one address is tested and its exit country is asked (true = like the addresses written in `hosts:`).
func providerLiteralIP(name string, raw map[string]any) ([]string, bool) {
	lock.RLock()
	fromProvider := proxies[name] == nil && provNodes[name] != nil
	lock.RUnlock()

	if !fromProvider {
		return nil, false
	}

	if v, _ := raw["ip-version"].(string); v == "ipv6" {
		return nil, false
	}

	server, _ := raw["server"].(string)

	a, err := netip.ParseAddr(server)
	if err != nil {
		return nil, false
	}

	a = a.Unmap()
	if !a.Is4() {
		return nil, false
	}

	return []string{a.String()}, true
}
