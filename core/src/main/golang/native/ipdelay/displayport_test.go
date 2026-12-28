package ipdelay

import "testing"

func TestWithDisplayPort(t *testing.T) {
	for _, c := range []struct {
		raw  map[string]any
		want string
	}{
		{map[string]any{"port": 8443}, "8443"},
		{map[string]any{"port": "500"}, "500"},
		{map[string]any{"ports": "20000-30000"}, "20000-30000"},
		{map[string]any{"port": 0, "ports": "1-2"}, "1-2"},
		{map[string]any{}, ""},
	} {
		out := withDisplayPort([]IPDelay{{IP: "1.2.3.4"}, {IP: "5.6.7.8"}}, c.raw)
		if out[0].Port != c.want || out[1].Port != c.want {
			t.Fatalf("%v: want %q, got %q %q", c.raw, c.want, out[0].Port, out[1].Port)
		}
	}
}
