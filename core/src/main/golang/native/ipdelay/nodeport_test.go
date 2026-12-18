package ipdelay

import "testing"

func TestPortText(t *testing.T) {
	cases := []struct {
		name string
		raw  map[string]any
		want string
	}{
		{"nil mapping", nil, ""},
		{"no port", map[string]any{"server": "a.example.com"}, ""},
		{"int", map[string]any{"port": 443}, "443"},
		{"int64", map[string]any{"port": int64(8443)}, "8443"},
		{"float from json", map[string]any{"port": float64(2053)}, "2053"},
		{"string", map[string]any{"port": " 443 "}, "443"},
		{"port hopping", map[string]any{"port": 443, "ports": "20000-30000"}, ""},
		{"empty ports ignored", map[string]any{"port": 443, "ports": ""}, "443"},
		{"other type", map[string]any{"port": true}, ""},
	}

	for _, c := range cases {
		if got := portText(c.raw); got != c.want {
			t.Errorf("%s: got %q, want %q", c.name, got, c.want)
		}
	}
}

func TestConfigPortUnknownNode(t *testing.T) {
	lock.Lock()
	proxies = map[string]map[string]any{"known": {"port": 8443}}
	lock.Unlock()

	if got := ConfigPort("known"); got != "8443" {
		t.Errorf("known node: got %q", got)
	}

	if got := ConfigPort("DIRECT"); got != "" {
		t.Errorf("unknown node: got %q", got)
	}
}
