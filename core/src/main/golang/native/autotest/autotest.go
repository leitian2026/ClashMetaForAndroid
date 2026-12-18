// Package autotest applies the auto test interval of the override page (CUSTOM.md #184) to a raw profile.
//
// Power: Apply walks the proxy groups and proxy providers once per profile load; nothing runs in the background.
package autotest

import (
	"encoding/json"
	"strconv"
	"strings"
)

// isTestGroup tells the group types that run a periodic health check of their own.
func isTestGroup(kind string) bool {
	switch kind {
	case "url-test", "fallback", "load-balance":
		return true
	}

	return false
}

// ReadInterval reads the setting from the text of override.json. ok is false when the setting is absent
// (or the text is not valid), which means the profile stays as it is.
func ReadInterval(overrideJSON string) (seconds int, ok bool) {
	var holder struct {
		Seconds *int `json:"custom-auto-test-interval"`
	}

	if err := json.Unmarshal([]byte(overrideJSON), &holder); err != nil || holder.Seconds == nil {
		return 0, false
	}

	return *holder.Seconds, true
}

// Apply rewrites the profile in place.
//
// seconds > 0: url-test / fallback / load-balance groups that already test (they have an interval, or list their
// proxies, for which the core defaults to 300 seconds) get this interval; proxy providers whose health check is
// enabled get it too.
//
// seconds <= 0 (off): those groups become "select" groups and lose their interval (the core turns an interval of 0
// back into 300 seconds for them, so 0 cannot switch the test off), and every enabled provider health check is
// switched off.
func Apply(groups []map[string]any, providers map[string]map[string]any, seconds int) {
	for _, group := range groups {
		kind, _ := group["type"].(string)
		if !isTestGroup(kind) {
			continue
		}

		if seconds <= 0 {
			group["type"] = "select"
			delete(group, "interval")
		} else if runsTests(group) {
			group["interval"] = seconds
		}
	}

	for _, provider := range providers {
		health, ok := provider["health-check"].(map[string]any)
		if !ok || !isTrue(health["enable"]) {
			continue
		}

		if seconds <= 0 {
			health["enable"] = false
		} else {
			health["interval"] = seconds
		}
	}
}

func runsTests(group map[string]any) bool {
	if isPositive(group["interval"]) {
		return true
	}

	proxies, _ := group["proxies"].([]any)

	return len(proxies) > 0
}

func isPositive(value any) bool {
	switch n := value.(type) {
	case int:
		return n > 0
	case int64:
		return n > 0
	case uint64:
		return n > 0
	case float64:
		return n > 0
	case string:
		parsed, err := strconv.Atoi(strings.TrimSpace(n))
		return err == nil && parsed > 0
	}

	return false
}

func isTrue(value any) bool {
	switch v := value.(type) {
	case bool:
		return v
	case string:
		return strings.EqualFold(strings.TrimSpace(v), "true")
	}

	return false
}
