package ipdelay

import (
	"testing"
	"time"
)

func TestLookupPort(t *testing.T) {
	lock.Lock()
	recent = map[string][]useRec{
		"by-request": {{ip: "1.1.1.1", port: "8443", at: time.Now()}, {ip: "2.2.2.2", port: "443", at: time.Now()}},
	}
	lastByNode = map[string]string{"by-dial": "3.3.3.3", "by-request": "9.9.9.9"}
	lastPort = map[string]string{"by-dial": "2053", "by-request": "1"}
	lock.Unlock()

	cases := []struct {
		name, node, ip, want string
	}{
		{"newest request", "by-request", "1.1.1.1", "8443"},
		{"older request address is not the shown one", "by-request", "2.2.2.2", ""},
		{"requests win over the last dial", "by-request", "9.9.9.9", ""},
		{"dial only", "by-dial", "3.3.3.3", "2053"},
		{"dial of another address", "by-dial", "4.4.4.4", ""},
		{"unknown node", "none", "1.1.1.1", ""},
	}

	for _, c := range cases {
		if got := LookupPort(c.node, c.ip); got != c.want {
			t.Errorf("%s: got %q, want %q", c.name, got, c.want)
		}
	}
}

func TestNoteUseKeepsPort(t *testing.T) {
	lock.Lock()
	proxies = map[string]map[string]any{"n": {"server": "1.1.1.1"}}
	recent = map[string][]useRec{}
	shown = map[string]string{}
	lock.Unlock()

	noteUse("n", "1.1.1.1", "8443")

	if got := LookupPort("n", "1.1.1.1"); got != "8443" {
		t.Fatalf("first request: got %q", got)
	}

	// the same address with another port, right after: the new port must replace the old one
	noteUse("n", "1.1.1.1", "443")

	if got := LookupPort("n", "1.1.1.1"); got != "443" {
		t.Fatalf("same ip, new port: got %q", got)
	}
}
