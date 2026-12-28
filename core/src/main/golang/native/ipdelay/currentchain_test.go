package ipdelay

import "testing"

func TestFollowSelection(t *testing.T) {
	groups := map[string]string{"match": "landing", "landing": "main", "main": "auto", "auto": "node", "a": "b", "b": "a", "empty": ""}
	next := func(name string) (string, bool) {
		member, ok := groups[name]

		return member, ok
	}

	for start, want := range map[string]string{"match": "node", "node": "node", "a": "", "empty": "", "": ""} {
		if got := followSelection(start, next); got != want {
			t.Fatalf("%q: want %q, got %q", start, want, got)
		}
	}
}
