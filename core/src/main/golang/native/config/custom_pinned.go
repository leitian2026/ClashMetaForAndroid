package config

// CUSTOM (CUSTOM.md #188, not upstream): adds the pinned nodes of a profile to it at load time. The processor is
// appended from init(), so process.go stays untouched.
//
// Power: one small file read per profile load; nothing in the background.

import (
	P "path"
	"path/filepath"

	"cfa/native/pinned"

	"github.com/metacubex/mihomo/config"
	"github.com/metacubex/mihomo/constant"
)

func init() {
	processors = append(processors, patchPinned)
}

// PinnedFile is the pin file of the profile in profileDir (the folder is named by the profile UUID).
func PinnedFile(profileDir string) string {
	dir := filepath.Join(filepath.Dir(constant.Path.HomeDir()), "custom", "pinned_nodes")

	return pinned.File(dir, P.Base(profileDir))
}

func patchPinned(cfg *config.RawConfig, profileDir string) error {
	cfg.Proxy = pinned.Apply(cfg.Proxy, cfg.ProxyGroup, pinned.Read(PinnedFile(profileDir)),
		pinned.Sources(cfg.ProxyProvider)...)

	return nil
}
