// Package pinned keeps WARP nodes the user pinned on the proxy page across subscription updates (CUSTOM.md #188).
//
// Only kind, server and port are saved. At every profile load a pinned node is rebuilt from a node of the same
// kind in the current subscription, so keys are always the subscription's latest ones.
//
// Power: Apply, Capture and Prune run once per profile load, Names once per proxy page, Toggle on a long press.
// Provider files are read only then, and parsed again only when they changed. Nothing in the background.
// Without pins Apply does nothing.
package pinned

import (
	"encoding/json"
	"net"
	"os"
	"path/filepath"
	"strconv"
	"strings"
	"sync"
)

// Prefix marks the names of the rebuilt nodes.
const Prefix = "📌 "

// Results of Toggle.
const (
	Added       = "pinned"
	Removed     = "unpinned"
	Unsupported = "unsupported"
	Failed      = "error"
)

// Node is one saved pin.
type Node struct {
	Kind   string `json:"kind"`
	Server string `json:"server"`
	Port   int    `json:"port"`
}

// Name is the proxy name of the rebuilt node; it stays the same across updates, so a selection of it does too.
func (n Node) Name() string {
	return Prefix + n.Kind + " " + net.JoinHostPort(n.Server, strconv.Itoa(n.Port))
}

// firstPeer returns the first entry of a WireGuard "peers" list, which then holds the endpoint instead of the
// proxy itself.
func firstPeer(proxy map[string]any) (map[string]any, bool) {
	if proxy["type"] != "wireguard" {
		return nil, false
	}

	list, ok := proxy["peers"].([]any)
	if !ok || len(list) == 0 {
		return nil, false
	}

	peer, ok := list[0].(map[string]any)

	return peer, ok
}

// setEndpoint points a copied proxy at the pinned address, leaving the template untouched.
func setEndpoint(proxy map[string]any, node Node) {
	peer, ok := firstPeer(proxy)
	if !ok {
		proxy["server"] = node.Server
		proxy["port"] = node.Port

		return
	}

	copied := make(map[string]any, len(peer))
	for key, value := range peer {
		copied[key] = value
	}

	copied["server"] = node.Server
	copied["port"] = node.Port

	list := append([]any(nil), proxy["peers"].([]any)...)
	list[0] = copied
	proxy["peers"] = list
}

// Of reads the pin of a raw proxy; only WARP style protocols (WireGuard, MASQUE) can be pinned.
func Of(proxy map[string]any) (Node, bool) {
	kind := ""

	switch proxy["type"] {
	case "wireguard":
		kind = "WireGuard"

		if _, ok := proxy["amnezia-wg-option"]; ok {
			kind = "AmneziaWG"
		}
	case "masque":
		kind = "MASQUE_H3"

		if proxy["network"] == "h2" {
			kind = "MASQUE_H2"
		}
	default:
		return Node{}, false
	}

	endpoint := proxy
	if peer, ok := firstPeer(proxy); ok {
		endpoint = peer
	}

	server, _ := endpoint["server"].(string)
	port := toPort(endpoint["port"])

	if server == "" || port <= 0 || port > 65535 {
		return Node{}, false
	}

	return Node{Kind: kind, Server: server, Port: port}, true
}

func toPort(value any) int {
	switch v := value.(type) {
	case int:
		return v
	case int64:
		return int(v)
	case uint64:
		return int(v)
	case float64:
		return int(v)
	case string:
		port, _ := strconv.Atoi(v)

		return port
	}

	return 0
}

// Apply appends the pinned nodes to proxies and adds each one to the groups that list its template node.
// A pin without a node of its kind in this profile is skipped.
// A pin whose node still exists is not rebuilt. Nodes of proxy providers serve as templates too.
func Apply(proxies []map[string]any, groups []map[string]any, nodes []Node, sources ...Source) []map[string]any {
	if len(nodes) == 0 {
		return proxies
	}

	names := make(map[string]bool, len(proxies))
	templates := make(map[string]map[string]any)

	for _, proxy := range proxies {
		name, _ := proxy["name"].(string)
		names[name] = true

		if node, ok := Of(proxy); ok && !strings.HasPrefix(name, Prefix) {
			if _, exists := templates[node.Kind]; !exists {
				templates[node.Kind] = proxy
			}
		}
	}

	added := make(map[string][]string)    // template name -> pinned names
	provided := make(map[string][]string) // provider name -> pinned names
	present := make(map[Node]bool)
	from := make(map[string]string) // node kind -> provider of its template

	for _, proxy := range proxies {
		name, _ := proxy["name"].(string)
		if node, ok := Of(proxy); ok && !strings.HasPrefix(name, Prefix) {
			present[node] = true
		}
	}

	for _, source := range sources {
		for _, proxy := range source.nodes() {
			node, ok := Of(proxy)
			if !ok {
				continue
			}

			present[node] = true

			if _, exists := templates[node.Kind]; !exists {
				templates[node.Kind] = proxy
				from[node.Kind] = source.Name
			}
		}
	}

	for _, node := range nodes {
		template, ok := templates[node.Kind]
		name := node.Name()

		if !ok || names[name] || present[node] {
			continue
		}

		proxy := make(map[string]any, len(template))
		for key, value := range template {
			proxy[key] = value
		}

		proxy["name"] = name
		setEndpoint(proxy, node)

		proxies = append(proxies, proxy)
		names[name] = true

		if provider, ok := from[node.Kind]; ok {
			provided[provider] = append(provided[provider], name)
		} else {
			templateName, _ := template["name"].(string)
			added[templateName] = append(added[templateName], name)
		}
	}

	for _, group := range groups {
		addToGroup(group, added, provided)
	}

	return proxies
}

func addToGroup(group map[string]any, added, provided map[string][]string) {
	// such a group collects the new nodes by itself
	if group["include-all"] == true || group["include-all-proxies"] == true {
		return
	}

	var members []any

	switch list := group["proxies"].(type) {
	case []any:
		members = list
	case []string:
		for _, item := range list {
			members = append(members, item)
		}
	}

	var extra []any

	if group["include-all-providers"] == true {
		for _, pinnedNames := range provided {
			for _, pinnedName := range pinnedNames {
				extra = append(extra, pinnedName)
			}
		}
	} else {
		for _, provider := range stringList(group["use"]) {
			for _, pinnedName := range provided[provider] {
				extra = append(extra, pinnedName)
			}
		}
	}

	for _, member := range members {
		name, _ := member.(string)

		for _, pinnedName := range added[name] {
			extra = append(extra, pinnedName)
		}
	}

	if len(extra) > 0 {
		group["proxies"] = append(append(make([]any, 0, len(members)+len(extra)), members...), extra...)
	}
}

var (
	lock     sync.Mutex
	loaded   map[string]Node // pinnable nodes of the "proxies" list of the running profile, by name
	loadedAt string          // pin file of the running profile
	provided []Source        // proxy providers of the running profile
)

// File is the pin file of one profile inside dir.
func File(dir, profile string) string {
	return filepath.Join(dir, profile+".json")
}

// Read returns the saved pins; a missing or broken file means none.
func Read(file string) []Node {
	data, err := os.ReadFile(file)
	if err != nil {
		return nil
	}

	var nodes []Node

	if json.Unmarshal(data, &nodes) != nil {
		return nil
	}

	return nodes
}

func write(file string, nodes []Node) error {
	if len(nodes) == 0 {
		if err := os.Remove(file); err != nil && !os.IsNotExist(err) {
			return err
		}

		return nil
	}

	data, err := json.Marshal(nodes)
	if err != nil {
		return err
	}

	if err := os.MkdirAll(filepath.Dir(file), 0700); err != nil {
		return err
	}

	temp := file + ".tmp"

	if err := os.WriteFile(temp, data, 0600); err != nil {
		return err
	}

	return os.Rename(temp, file)
}

// Capture remembers what the profile that is now running can pin; provider files are read only when needed.
func Capture(file string, proxies []map[string]any, sources []Source) {
	nodes := make(map[string]Node)

	for _, proxy := range proxies {
		if node, ok := Of(proxy); ok {
			name, _ := proxy["name"].(string)
			nodes[name] = node
		}
	}

	lock.Lock()
	defer lock.Unlock()

	loaded, loadedAt, provided = nodes, file, sources
}

func lookup(name string) (Node, bool) {
	if node, ok := loaded[name]; ok {
		return node, true
	}

	for _, source := range provided {
		for _, proxy := range source.nodes() {
			if proxy["name"] == name {
				return Of(proxy)
			}
		}
	}

	return Node{}, false
}

// Names lists the proxies whose address is pinned.
func Names() []string {
	lock.Lock()
	defer lock.Unlock()

	saved := Read(loadedAt)
	if len(saved) == 0 {
		return nil
	}

	pins := make(map[Node]bool, len(saved))
	for _, node := range saved {
		pins[node] = true
	}

	var names []string

	for name, node := range loaded {
		if pins[node] {
			names = append(names, name)
		}
	}

	for _, source := range provided {
		for _, proxy := range source.nodes() {
			if node, ok := Of(proxy); ok && pins[node] {
				name, _ := proxy["name"].(string)
				names = append(names, name)
			}
		}
	}

	return names
}

// Prune drops pins that can never come back: no node of their kind is left. Nothing is dropped unless every
// provider file could be read, so a subscription that is not downloaded yet removes nothing.
func Prune() {
	lock.Lock()
	defer lock.Unlock()

	saved := Read(loadedAt)
	if len(saved) == 0 {
		return
	}

	kinds := make(map[string]bool)

	for name, node := range loaded {
		if !strings.HasPrefix(name, Prefix) {
			kinds[node.Kind] = true
		}
	}

	for _, source := range provided {
		if len(source.raw()) == 0 {
			return
		}

		for _, proxy := range source.nodes() {
			if node, ok := Of(proxy); ok {
				kinds[node.Kind] = true
			}
		}
	}

	kept := make([]Node, 0, len(saved))

	for _, node := range saved {
		if kinds[node.Kind] {
			kept = append(kept, node)
		}
	}

	if len(kept) != len(saved) {
		_ = write(loadedAt, kept) // a failed write is tried again at the next load
	}
}

// Toggle pins the named node, or removes the pin with the same kind, server and port. It takes effect at the
// next profile load.
func Toggle(name string) string {
	lock.Lock()
	defer lock.Unlock()

	node, ok := lookup(name)
	if !ok {
		return Unsupported
	}

	saved := Read(loadedAt)
	kept := make([]Node, 0, len(saved)+1)

	for _, item := range saved {
		if item != node {
			kept = append(kept, item)
		}
	}

	result := Removed

	if len(kept) == len(saved) {
		kept = append(kept, node)
		result = Added
	}

	if write(loadedAt, kept) != nil {
		return Failed
	}

	return result
}
