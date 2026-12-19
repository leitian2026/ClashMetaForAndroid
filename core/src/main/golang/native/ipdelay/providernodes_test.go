package ipdelay

import (
	"os"
	"path/filepath"
	"testing"
)

func TestReadProviderFile(t *testing.T) {
	dir := t.TempDir()

	file := filepath.Join(dir, "sub.yaml")
	text := "proxies:\n" +
		"  - {name: node-a, type: ss, server: a.example.com, port: 443}\n" +
		"  - name: node-b\n    type: vmess\n    server: 1.2.3.4\n    port: 8443\n" +
		"  - not-a-mapping\n"

	if err := os.WriteFile(file, []byte(text), 0o600); err != nil {
		t.Fatal(err)
	}

	nodes := readProviderFile(file)
	if len(nodes) != 2 {
		t.Fatalf("want 2 nodes, got %d", len(nodes))
	}

	if nodes[0]["name"] != "node-a" || nodes[0]["server"] != "a.example.com" {
		t.Fatalf("unexpected first node: %v", nodes[0])
	}

	if nodes[1]["name"] != "node-b" || nodes[1]["server"] != "1.2.3.4" {
		t.Fatalf("unexpected second node: %v", nodes[1])
	}
}

func TestReadProviderFileOtherFormats(t *testing.T) {
	dir := t.TempDir()

	file := filepath.Join(dir, "links.txt")

	if err := os.WriteFile(file, []byte("c3M6Ly9hYmM=\n"), 0o600); err != nil {
		t.Fatal(err)
	}

	if nodes := readProviderFile(file); len(nodes) != 0 {
		t.Fatalf("want no nodes from a base64 file, got %d", len(nodes))
	}

	if nodes := readProviderFile(filepath.Join(dir, "missing.yaml")); nodes != nil {
		t.Fatalf("want nil for a missing file, got %v", nodes)
	}
}

func TestProviderNodesFoundAfterRefresh(t *testing.T) {
	dir := t.TempDir()

	file := filepath.Join(dir, "sub.yaml")

	if err := os.WriteFile(file, []byte("proxies:\n  - {name: node-a, type: ss, server: 5.6.7.8, port: 443}\n"), 0o600); err != nil {
		t.Fatal(err)
	}

	CaptureProviders(map[string]map[string]any{
		"sub":    {"path": file},
		"inline": {"type": "inline"}, // no path: ignored
	})

	lock.RLock()
	before := rawNodeLocked("node-a")
	lock.RUnlock()

	if before != nil {
		t.Fatal("nothing may be read before the first refresh")
	}

	ensureProviderNodesFor([]string{"node-a"})

	lock.RLock()
	after := rawNodeLocked("node-a")
	lock.RUnlock()

	if after == nil || after["server"] != "5.6.7.8" {
		t.Fatalf("node-a not found after refresh: %v", after)
	}

	CaptureProviders(nil) // a new profile load forgets the nodes

	lock.RLock()
	gone := rawNodeLocked("node-a")
	lock.RUnlock()

	if gone != nil {
		t.Fatal("nodes must be cleared by CaptureProviders")
	}
}
