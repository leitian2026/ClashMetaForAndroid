package ipdelay

import "testing"

func TestWithPeerServer(t *testing.T) {
	peers := []any{
		map[string]any{"server": "8.6.112.230", "port": 2408},
		map[string]any{"server": "1.1.1.1", "port": 500},
	}

	m := withPeerServer(map[string]any{"type": "wireguard", "peers": peers})
	if m["server"] != "8.6.112.230" || m["port"] != 2408 {
		t.Fatalf("first peer expected, got %v:%v", m["server"], m["port"])
	}

	m = withPeerServer(map[string]any{"server": "9.9.9.9", "port": 443, "peers": peers})
	if m["server"] != "9.9.9.9" || m["port"] != 443 {
		t.Fatalf("top-level server must be kept, got %v:%v", m["server"], m["port"])
	}

	for _, bad := range []map[string]any{
		{},
		{"peers": []any{}},
		{"peers": []any{"not-a-mapping"}},
		{"peers": []any{map[string]any{"port": 500}}},
	} {
		if got := withPeerServer(bad); got["server"] != nil || got["port"] != nil {
			t.Fatalf("nothing may be added: %v", got)
		}
	}
}
