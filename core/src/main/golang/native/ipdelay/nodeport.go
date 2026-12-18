package ipdelay

// CUSTOM (CUSTOM.md #8, not part of upstream): the port a node is configured with, for the connection
// detail ("node address ip:port"). It is read from the raw proxy mapping kept since the profile was
// loaded; nothing is dialed, parsed again or stored here.

import (
	"fmt"
	"strconv"
	"strings"
)

// ConfigPort returns the `port` of the node as written in the loaded profile, or "" when the node is
// unknown, has no single port (port hopping: `ports` is set) or the value is not a port.
func ConfigPort(node string) string {
	lock.RLock()
	raw := proxies[node]
	lock.RUnlock()

	return portText(raw)
}

func portText(raw map[string]any) string {
	if raw == nil {
		return ""
	}

	if v, ok := raw["ports"]; ok && v != nil && strings.TrimSpace(fmt.Sprint(v)) != "" {
		return ""
	}

	switch p := raw["port"].(type) {
	case int:
		return strconv.Itoa(p)
	case int64:
		return strconv.FormatInt(p, 10)
	case uint64:
		return strconv.FormatUint(p, 10)
	case float64:
		return strconv.FormatInt(int64(p), 10)
	case string:
		return strings.TrimSpace(p)
	}

	return ""
}
