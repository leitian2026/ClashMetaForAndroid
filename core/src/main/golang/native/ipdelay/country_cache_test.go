package ipdelay

import (
	"testing"
	"time"
)

func TestCountryValueLockedHonors24HourTTL(t *testing.T) {
	now := time.Now()
	countries = map[string]string{"fresh": "JP", "expired": "US", "future": "CA"}
	countryAt = map[string]time.Time{
		"fresh": now.Add(-countryTTL + time.Minute),
		"expired": now.Add(-countryTTL - time.Minute),
		"future": now.Add(time.Minute),
	}

	if got := countryValueLocked("fresh"); got != "JP" {
		t.Fatalf("fresh country = %q, want JP", got)
	}
	for _, key := range []string{"expired", "future", "missing"} {
		if got := countryValueLocked(key); got != "" {
			t.Errorf("%s country = %q, want empty", key, got)
		}
	}
}
