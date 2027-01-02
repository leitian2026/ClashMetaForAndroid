package config

import (
	"os"
	P "path"
	"runtime"
	"strings"

	"cfa/native/app"
	"cfa/native/ipdelay"
	"cfa/native/pinned"

	"github.com/metacubex/mihomo/common/yaml"
	"github.com/metacubex/mihomo/component/profile/cachefile"
	"github.com/metacubex/mihomo/config"
	"github.com/metacubex/mihomo/hub"
	"github.com/metacubex/mihomo/log"
)

func logDns(cfg *config.RawConfig) {
	bytes, err := yaml.Marshal(&cfg.DNS)
	if err != nil {
		log.Warnln("Marshal dns: %s", err.Error())

		return
	}

	log.Infoln("dns:")

	for _, line := range strings.Split(string(bytes), "\n") {
		log.Infoln("  %s", line)
	}
}

func UnmarshalAndPatch(profilePath string) (*config.RawConfig, error) {
	configPath := P.Join(profilePath, "config.yaml")

	configData, err := os.ReadFile(configPath)
	if err != nil {
		return nil, err
	}

	rawConfig, err := config.UnmarshalRawConfig(configData)
	if err != nil {
		return nil, err
	}

	if err := process(rawConfig, profilePath); err != nil {
		return nil, err
	}

	return rawConfig, nil
}

func Parse(rawConfig *config.RawConfig) (*config.Config, error) {
	cfg, err := config.ParseRawConfig(rawConfig)
	if err != nil {
		return nil, err
	}

	return cfg, nil
}

func Load(path string) error {
	rawCfg, err := UnmarshalAndPatch(path)
	if err != nil {
		log.Errorln("Load %s: %s", path, err.Error())

		return err
	}

	logDns(rawCfg)

	// CUSTOM #185: before Parse, the groups take it when they are built. The folder is named by the profile UUID.
	cachefile.SetLastFastScope(P.Base(path))

	cfg, err := Parse(rawCfg)
	if err != nil {
		log.Errorln("Load %s: %s", path, err.Error())

		return err
	}

	// like hub.Parse()
	hub.ApplyConfig(cfg)

	cleanGroupRecords(path, rawCfg) // CUSTOM #185

	pinned.Capture(PinnedFile(path), rawCfg.Proxy, pinned.Sources(rawCfg.ProxyProvider)) // CUSTOM #188
	pinned.Prune()                                                                        // CUSTOM #188

	ipdelay.CaptureConfig(rawCfg.Proxy, rawCfg.Hosts) // CUSTOM
	ipdelay.CaptureProviders(rawCfg.ProxyProvider)    // CUSTOM (CUSTOM.md #1, #55): provider files, read later
	ipdelay.CaptureDNS(rawCfg.DNS)                    // CUSTOM (CUSTOM.md #22)

	app.ApplySubtitlePattern(rawCfg.ClashForAndroid.UiSubtitlePattern)

	runtime.GC()

	return nil
}

func LoadDefault() {
	cfg, err := config.Parse([]byte{})
	if err != nil {
		panic(err.Error())
	}

	hub.ApplyConfig(cfg)
}
