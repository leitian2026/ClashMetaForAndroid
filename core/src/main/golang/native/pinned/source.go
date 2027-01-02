package pinned

import (
	"os"
	"sort"
	"strings"
	"sync"
	"time"

	"github.com/dlclark/regexp2"
	yaml "go.yaml.in/yaml/v3"
)

// Source is one proxy provider of a profile (CUSTOM.md #188).
type Source struct {
	Name     string
	Path     string
	Filter   string
	Exclude  string
	Prefix   string
	Suffix   string
	Override map[string]any // the override keys a rebuilt node must keep
}

// Sources reads the raw "proxy-providers" mapping, in a stable order.
func Sources(providers map[string]map[string]any) []Source {
	keys := make([]string, 0, len(providers))
	for key := range providers {
		keys = append(keys, key)
	}

	sort.Strings(keys)

	sources := make([]Source, 0, len(keys))

	for _, key := range keys {
		provider := providers[key]
		source := Source{Name: key, Override: map[string]any{}}
		source.Path, _ = provider["path"].(string)
		source.Filter, _ = provider["filter"].(string)
		source.Exclude, _ = provider["exclude-filter"].(string)

		if override, ok := provider["override"].(map[string]any); ok {
			source.Prefix, _ = override["additional-prefix"].(string)
			source.Suffix, _ = override["additional-suffix"].(string)

			for _, field := range []string{"dialer-proxy", "interface-name", "routing-mark", "udp", "ip-version", "skip-cert-verify"} {
				if value, ok := override[field]; ok {
					source.Override[field] = value
				}
			}
		}

		sources = append(sources, source)
	}

	return sources
}

type parsed struct {
	modified time.Time
	size     int64
	proxies  []map[string]any
}

var (
	cacheLock sync.Mutex
	cache     = map[string]parsed{} // by path, replaced when the file changes
)

// raw returns every node of the provider file; nil when it is missing or not readable yaml.
func (s Source) raw() []map[string]any {
	info, err := os.Stat(s.Path)
	if err != nil {
		return nil
	}

	cacheLock.Lock()
	defer cacheLock.Unlock()

	if old, ok := cache[s.Path]; ok && old.size == info.Size() && old.modified.Equal(info.ModTime()) {
		return old.proxies
	}

	data, err := os.ReadFile(s.Path)
	if err != nil {
		return nil
	}

	var doc struct {
		Proxies []map[string]any `yaml:"proxies"`
	}

	if yaml.Unmarshal(data, &doc) != nil {
		return nil
	}

	cache[s.Path] = parsed{modified: info.ModTime(), size: info.Size(), proxies: doc.Proxies}

	return doc.Proxies
}

// nodes returns copies of the nodes the provider really offers, with their runtime names.
func (s Source) nodes() []map[string]any {
	include, exclude := compile(s.Filter), compile(s.Exclude)

	var result []map[string]any

	for _, proxy := range s.raw() {
		name, _ := proxy["name"].(string)

		if (len(include) > 0 && !matches(include, name)) || matches(exclude, name) {
			continue
		}

		copied := make(map[string]any, len(proxy)+len(s.Override))
		for key, value := range proxy {
			copied[key] = value
		}

		for key, value := range s.Override {
			copied[key] = value
		}

		copied["name"] = s.Prefix + name + s.Suffix
		result = append(result, copied)
	}

	return result
}

// compile splits a provider filter the way the core does (several patterns separated by a backtick).
func compile(filter string) []*regexp2.Regexp {
	var result []*regexp2.Regexp

	for _, pattern := range strings.Split(filter, "`") {
		if pattern == "" {
			continue
		}

		if re, err := regexp2.Compile(pattern, regexp2.None); err == nil {
			result = append(result, re)
		}
	}

	return result
}

func matches(patterns []*regexp2.Regexp, name string) bool {
	for _, re := range patterns {
		if ok, _ := re.MatchString(name); ok {
			return true
		}
	}

	return false
}

func stringList(value any) []string {
	var result []string

	switch list := value.(type) {
	case []string:
		result = list
	case []any:
		for _, item := range list {
			if text, ok := item.(string); ok {
				result = append(result, text)
			}
		}
	}

	return result
}
