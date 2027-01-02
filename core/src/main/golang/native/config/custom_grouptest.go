package config

// CUSTOM (CUSTOM.md #185, not upstream): hands the two group test values of the override page to the core
// (mihomo patch 0017). Power: runs once per profile load.

import (
	"encoding/json"

	"cfa/native/ipdelay"

	"github.com/metacubex/mihomo/adapter/outboundgroup"
	"github.com/metacubex/mihomo/config"
)

func init() {
	processors = append(processors, patchGroupTest)
}

func patchGroupTest(_ *config.RawConfig, _ string) error {
	var values struct {
		Stop int `json:"custom-group-test-stop"`
		Warn int `json:"custom-group-test-warn"`
	}
	_ = json.Unmarshal([]byte(ReadOverride(OverrideSlotPersist)), &values) // absent or invalid: not set

	outboundgroup.SetGroupTestLimits(values.Stop, values.Warn)

	return nil
}

// cleanGroupRecords runs after a load: what was kept for deleted groups and profiles goes.
func cleanGroupRecords(path string, cfg *config.RawConfig) {
	names := make([]string, 0, len(cfg.ProxyGroup))
	for _, group := range cfg.ProxyGroup {
		if name, ok := group["name"].(string); ok {
			names = append(names, name)
		}
	}

	outboundgroup.CleanGroupRecords(path, names)
	ipdelay.AlertsChanged() // the notices of the previous load are gone
}
