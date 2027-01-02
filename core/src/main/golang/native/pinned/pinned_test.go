package pinned

import (
	"os"
	"testing"
)

func awg(name, server string) map[string]any {
	return map[string]any{"name": name, "type": "wireguard", "server": server, "port": 2408,
		"private-key": "new", "amnezia-wg-option": map[string]any{}}
}

func TestToggleAndApply(t *testing.T) {
	file := File(t.TempDir()+"/sub", "p")
	Capture(file, []map[string]any{awg("a", "1.1.1.1"), {"name": "v", "type": "vless"}}, nil)

	if r := Toggle("v"); r != Unsupported {
		t.Fatal(r)
	}
	if r := Toggle("a"); r != Added {
		t.Fatal(r)
	}

	groups := []map[string]any{{"proxies": []any{"b", "DIRECT"}}, {"proxies": []any{"DIRECT"}}}
	proxies := Apply([]map[string]any{awg("b", "2.2.2.2")}, groups, Read(file))

	want := "📌 AmneziaWG 1.1.1.1:2408"
	if len(proxies) != 2 || proxies[1]["name"] != want || proxies[1]["server"] != "1.1.1.1" || proxies[1]["private-key"] != "new" {
		t.Fatal(proxies)
	}
	if proxies[0]["server"] != "2.2.2.2" {
		t.Fatal("template changed")
	}
	if list := groups[0]["proxies"].([]any); len(list) != 3 || list[2] != want {
		t.Fatal(list)
	}
	if len(groups[1]["proxies"].([]any)) != 1 {
		t.Fatal("unrelated group changed")
	}

	Capture(file, proxies, nil)
	if r := Toggle(want); r != Removed {
		t.Fatal(r)
	}
	if len(Read(file)) != 0 {
		t.Fatal("not removed")
	}
}

func TestKinds(t *testing.T) {
	h2, _ := Of(map[string]any{"type": "masque", "network": "h2", "server": "a", "port": "443"})
	h3, _ := Of(map[string]any{"type": "masque", "server": "a", "port": 443})
	if h2.Kind != "MASQUE_H2" || h3.Kind != "MASQUE_H3" || h2.Port != 443 {
		t.Fatal(h2, h3)
	}
	if got := Apply(nil, nil, []Node{h3}); len(got) != 0 {
		t.Fatal("no template, no node")
	}
}

// The subscription in use puts the endpoint of its WireGuard nodes under "peers".
func TestPeers(t *testing.T) {
	peer := func(name, server string) map[string]any {
		return map[string]any{"name": name, "type": "wireguard", "private-key": "k",
			"amnezia-wg-option": map[string]any{},
			"peers":             []any{map[string]any{"server": server, "port": 500, "public-key": "pub"}}}
	}

	node, ok := Of(peer("a", "8.39.204.78"))
	if !ok || node != (Node{Kind: "AmneziaWG", Server: "8.39.204.78", Port: 500}) {
		t.Fatal(node, ok)
	}

	template := peer("b", "2.2.2.2")
	proxies := Apply([]map[string]any{template}, nil, []Node{node})
	if len(proxies) != 2 {
		t.Fatal(proxies)
	}

	got, _ := Of(proxies[1])
	if got != node || proxies[1]["peers"].([]any)[0].(map[string]any)["public-key"] != "pub" {
		t.Fatal(got)
	}
	if _, top := proxies[1]["server"]; top {
		t.Fatal("top level server added")
	}
	if old, _ := Of(template); old.Server != "2.2.2.2" {
		t.Fatal("template changed")
	}
}

func TestProviderNodes(t *testing.T) {
	dir := t.TempDir()
	path := dir + "/sub.yaml"
	text := "proxies:\n  - {name: MASQUE_H3-1, type: masque, server: 1.1.1.1, port: 443}\n"
	if err := os.WriteFile(path, []byte(text), 0600); err != nil {
		t.Fatal(err)
	}

	sources := Sources(map[string]map[string]any{"warp": {"path": path, "exclude-filter": "住宅"}})
	file := File(dir, "p")
	Capture(file, nil, sources)

	if r := Toggle("MASQUE_H3-1"); r != Added {
		t.Fatal(r)
	}
	if names := Names(); len(names) != 1 || names[0] != "MASQUE_H3-1" {
		t.Fatal(names)
	}
	if got := Apply(nil, nil, Read(file), sources...); len(got) != 0 {
		t.Fatal("node still exists, no copy wanted")
	}

	groups := []map[string]any{{"use": []any{"warp"}}}
	gone := []Node{{Kind: "MASQUE_H3", Server: "9.9.9.9", Port: 500}}
	if got := Apply(nil, groups, gone, sources...); len(got) != 1 || len(groups[0]["proxies"].([]any)) != 1 {
		t.Fatal(got, groups)
	}
}
