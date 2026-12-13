package ipdelay

import (
	"path/filepath"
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

func TestRememberCountriesRefreshesSameAnswerAfterAnHour(t *testing.T) {
	dir := t.TempDir()
	setDataDir(filepath.Join(dir, "clash"))
	defer func() {
		persistLock.Lock()
		stored, storedLoaded = nil, false
		persistLock.Unlock()
		setDataDir("")
	}()

	rememberCountries(map[string]string{"n|1.1.1.1": "JP"})

	persistLock.Lock()
	old := time.Now().Add(-2 * time.Hour).Unix()
	stored["n|1.1.1.1"] = storedCountry{Country: "JP", At: old}
	persistLock.Unlock()

	rememberCountries(map[string]string{"n|1.1.1.1": "JP"})

	persistLock.Lock()
	got := stored["n|1.1.1.1"].At
	persistLock.Unlock()

	if got <= old {
		t.Fatalf("same answer after 2h kept time %d, want refreshed", got)
	}
}
