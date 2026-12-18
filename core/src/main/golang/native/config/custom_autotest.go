package config

// CUSTOM (CUSTOM.md #184, not upstream): applies the auto test interval of the override page to the profile.
// The processor is appended to the upstream list from init(), so process.go stays untouched (see
// docs/v2/details/184.md); it runs after the upstream processors.
//
// Power: runs once per profile load, nothing in the background.

import (
	"cfa/native/autotest"

	"github.com/metacubex/mihomo/config"
)

func init() {
	processors = append(processors, patchAutoTest)
}

func patchAutoTest(cfg *config.RawConfig, _ string) error {
	seconds, ok := autotest.ReadInterval(ReadOverride(OverrideSlotPersist))
	if !ok {
		return nil
	}

	autotest.Apply(cfg.ProxyGroup, cfg.ProxyProvider, seconds)

	return nil
}
