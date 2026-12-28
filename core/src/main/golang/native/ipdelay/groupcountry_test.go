package ipdelay

import (
	"reflect"
	"testing"
)

func TestCountryOnlyIPs(t *testing.T) {
	proxies = map[string]map[string]any{"mine": {}}
	hosts = map[string]any{"h.example": []any{"1.1.1.1", "2606:4700::1"}}
	displayIPs = map[string][]string{"r.example": {"3.3.3.3", "4.4.4.4", "5.5.5.5"}}
	defer func() {
		proxies, hosts, displayIPs = map[string]map[string]any{}, map[string]any{}, map[string][]string{}
	}()

	cases := []struct {
		name, server string
		want         []string
	}{
		{"mine", "162.159.199.2", []string{"162.159.199.2"}},
		{"mine", "::ffff:1.2.3.4", []string{"1.2.3.4"}},
		{"mine", "h.example", nil},
		{"sub", "h.example", []string{"1.1.1.1"}},
		{"sub", "r.example", []string{"3.3.3.3", "4.4.4.4"}},
		{"sub", "unknown.example", nil},
	}
	for _, c := range cases {
		got := countryOnlyIPs(c.name, map[string]any{"server": c.server})
		if len(got) == 0 && len(c.want) == 0 {
			continue
		}
		if !reflect.DeepEqual(got, c.want) {
			t.Errorf("%s %s: got %v, want %v", c.name, c.server, got, c.want)
		}
	}
}

func TestIsOwnServer(t *testing.T) {
	cases := []struct {
		server, ip string
		want       bool
	}{
		{"1.2.3.4", "1.2.3.4", true},
		{"::ffff:1.2.3.4", "1.2.3.4", true},
		{"1.2.3.4", "1.2.3.5", false},
		{"h.example", "1.2.3.4", false},
		{"", "1.2.3.4", false},
	}
	for _, c := range cases {
		if got := isOwnServer(map[string]any{"server": c.server}, c.ip); got != c.want {
			t.Errorf("%q %s: got %v, want %v", c.server, c.ip, got, c.want)
		}
	}
}
