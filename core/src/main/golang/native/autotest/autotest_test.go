package autotest

import "testing"

func TestReadInterval(t *testing.T) {
	cases := []struct {
		name    string
		input   string
		seconds int
		ok      bool
	}{
		{"absent", `{}`, 0, false},
		{"other keys only", `{"port":7890}`, 0, false},
		{"null", `{"custom-auto-test-interval":null}`, 0, false},
		{"off", `{"custom-auto-test-interval":0}`, 0, true},
		{"seconds", `{"port":1,"custom-auto-test-interval":600}`, 600, true},
		{"not a number", `{"custom-auto-test-interval":"x"}`, 0, false},
		{"broken text", `{`, 0, false},
		{"empty text", ``, 0, false},
	}

	for _, c := range cases {
		seconds, ok := ReadInterval(c.input)
		if seconds != c.seconds || ok != c.ok {
			t.Fatalf("%s: got (%d, %v), want (%d, %v)", c.name, seconds, ok, c.seconds, c.ok)
		}
	}
}

func sampleGroups() []map[string]any {
	return []map[string]any{
		{"name": "auto", "type": "url-test", "interval": 150, "proxies": []any{"a", "b"}},
		{"name": "auto-default", "type": "url-test", "proxies": []any{"a"}},
		{"name": "use-only", "type": "fallback", "use": []any{"p"}},
		{"name": "use-timed", "type": "load-balance", "interval": 60, "use": []any{"p"}},
		{"name": "manual", "type": "select", "interval": 99, "proxies": []any{"a"}},
		{"name": "chain", "type": "relay", "proxies": []any{"a"}},
	}
}

func sampleProviders() map[string]map[string]any {
	return map[string]map[string]any{
		"on":     {"health-check": map[string]any{"enable": true, "interval": 300}},
		"off":    {"health-check": map[string]any{"enable": false}},
		"none":   {"type": "http"},
		"string": {"health-check": map[string]any{"enable": "true"}},
	}
}

func groupByName(groups []map[string]any, name string) map[string]any {
	for _, g := range groups {
		if g["name"] == name {
			return g
		}
	}

	return nil
}

func TestApplySeconds(t *testing.T) {
	groups, providers := sampleGroups(), sampleProviders()
	Apply(groups, providers, 900)

	for _, name := range []string{"auto", "auto-default", "use-timed"} {
		if got := groupByName(groups, name)["interval"]; got != 900 {
			t.Fatalf("%s: interval %v, want 900", name, got)
		}
	}

	if _, has := groupByName(groups, "use-only")["interval"]; has {
		t.Fatal("use-only: a group that did not test must stay without interval")
	}

	if got := groupByName(groups, "manual"); got["type"] != "select" || got["interval"] != 99 {
		t.Fatalf("manual group changed: %v", got)
	}

	if got := groupByName(groups, "chain"); got["type"] != "relay" {
		t.Fatalf("relay group changed: %v", got)
	}

	if got := providers["on"]["health-check"].(map[string]any)["interval"]; got != 900 {
		t.Fatalf("provider on: interval %v, want 900", got)
	}

	if got := providers["string"]["health-check"].(map[string]any)["interval"]; got != 900 {
		t.Fatalf("provider string: interval %v, want 900", got)
	}

	if _, has := providers["off"]["health-check"].(map[string]any)["interval"]; has {
		t.Fatal("provider off: a disabled health check must stay untouched")
	}

	if _, has := providers["none"]["health-check"]; has {
		t.Fatal("provider none: must not get a health check")
	}
}

func TestApplyOff(t *testing.T) {
	for _, seconds := range []int{0, -5} {
		groups, providers := sampleGroups(), sampleProviders()
		Apply(groups, providers, seconds)

		for _, name := range []string{"auto", "auto-default", "use-only", "use-timed"} {
			g := groupByName(groups, name)
			if g["type"] != "select" {
				t.Fatalf("%s: type %v, want select", name, g["type"])
			}

			if _, has := g["interval"]; has {
				t.Fatalf("%s: interval must be removed", name)
			}
		}

		if got := groupByName(groups, "manual"); got["type"] != "select" || got["interval"] != 99 {
			t.Fatalf("manual group changed: %v", got)
		}

		if got := groupByName(groups, "chain"); got["type"] != "relay" {
			t.Fatalf("relay group changed: %v", got)
		}

		for _, name := range []string{"on", "string"} {
			if providers[name]["health-check"].(map[string]any)["enable"] != false {
				t.Fatalf("provider %s: health check must be switched off", name)
			}
		}
	}
}
