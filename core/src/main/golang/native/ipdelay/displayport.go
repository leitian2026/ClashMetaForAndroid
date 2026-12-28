package ipdelay

import "fmt"

// CUSTOM (CUSTOM.md #55, not upstream): the node cards show the port behind each address.

// withDisplayPort writes the node's `port` (or, without one, its `ports` range) into every listed address.
// `out` is the fresh slice built by GetForDisplay, so the stored test results are not changed.
func withDisplayPort(out []IPDelay, raw map[string]any) []IPDelay {
	port := rawPort(raw["port"])
	if port == "" {
		port = rawPort(raw["ports"])
	}

	for i := range out {
		out[i].Port = port
	}

	return out
}

func rawPort(v any) string {
	if v == nil {
		return ""
	}

	s := fmt.Sprint(v)
	if s == "0" {
		return ""
	}

	return s
}
