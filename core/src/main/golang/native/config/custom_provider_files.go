package config

// CUSTOM (CUSTOM.md #46, not upstream): where the files of a profile's providers are. The paths come from the same
// steps the core runs when it loads the profile (patchProviders), so a provider without a `path` is found too (its
// file is named by a hash). Nothing is loaded and nothing is downloaded.
//
// Power: runs once per call, nothing in the background.

import (
	"fmt"
	"strings"
)

// SortProviderFiles is the `sort` value of queryCustomConnections that asks for this; the filter is the profile
// folder (the one that holds config.yaml).
const SortProviderFiles = 11

// ProviderFile is one provider that keeps a file. Path is relative to the profile's "providers" folder.
type ProviderFile struct {
	Type   string `json:"type"`
	Name   string `json:"name"`
	Path   string `json:"path"`
	Format string `json:"format"`
}

// ProviderFilesResult is the answer. When OK is false only Error is set.
type ProviderFilesResult struct {
	OK    bool           `json:"ok"`
	Error string         `json:"error,omitempty"`
	Files []ProviderFile `json:"files"`
}

// ProviderFiles lists the provider files of the profile in profileDir. It never panics.
func ProviderFiles(profileDir string) (res ProviderFilesResult) {
	defer func() {
		if r := recover(); r != nil {
			res = ProviderFilesResult{Error: fmt.Sprint(r)}
		}
	}()

	rawCfg, err := UnmarshalAndPatch(profileDir)
	if err != nil {
		return ProviderFilesResult{Error: err.Error()}
	}

	root := profileDir + "/providers/"
	files := []ProviderFile{}

	forEachProviders(rawCfg, func(index int, total int, name string, provider map[string]any, prefix string) {
		path, _ := provider["path"].(string)
		if !strings.HasPrefix(path, root) {
			return // no file (inline)
		}

		kind := "Proxy"
		if prefix == RULES {
			kind = "Rule"
		}

		format, _ := provider["format"].(string)

		files = append(files, ProviderFile{Type: kind, Name: name, Path: strings.TrimPrefix(path, root), Format: format})
	})

	return ProviderFilesResult{OK: true, Files: files}
}
