package ipdelay

// CUSTOM (CUSTOM.md #185, not upstream): a url-test group that the rules are using and whose saved node is gone
// (or was never saved) is tested once and picks. Groups are recognised by type, not by name.
//
// Power: nothing runs by itself; called after a load, a network change, a tapped node or a provider update.
// Without a group in need it only walks the current selections.

import (
	"context"
	"sync"
	"sync/atomic"
	"time"

	"github.com/metacubex/mihomo/adapter/outboundgroup"
	C "github.com/metacubex/mihomo/constant"
	"github.com/metacubex/mihomo/log"
	"github.com/metacubex/mihomo/tunnel"
)

type autoPicker interface {
	NeedsPick() bool
	PickStoppable(context.Context)
}

type namedPicker struct {
	autoPicker
	name string
}

var pickMux sync.Mutex

// SortAutoPick is the query that answers with Picking().
const SortAutoPick = 12

type PickState struct {
	Group string `json:"group"` // "" when nothing is being tested
	Since int64  `json:"since"` // unix milliseconds
}

var picking atomic.Pointer[PickState]

func Picking() PickState {
	if state := picking.Load(); state != nil {
		return *state
	}

	return PickState{}
}

// setPicking tells the app at once when a test starts or ends.
func setPicking(state *PickState) {
	if picking.Swap(state) != state {
		notifyNow()
	}
}

// PickMissing blocks until the tests are done; a failed one is not repeated.
func PickMissing() {
	pickMux.Lock()
	defer pickMux.Unlock()
	defer func() {
		if r := recover(); r != nil {
			log.Warnln("Auto pick: %v", r)
		}
	}()

	defer setPicking(nil)

	for _, group := range autoGroupsInUse() {
		// the selections may have moved on while an earlier group was tested
		if !inUseNow(group.name) || !group.NeedsPick() {
			continue
		}

		ctx, cancel := context.WithCancel(context.Background())
		active.Store(&activePick{name: group.name, cancel: cancel})
		setPicking(&PickState{Group: group.name, Since: time.Now().UnixMilli()})
		group.PickStoppable(ctx)
		active.Store(nil)
		cancel()
	}
}

type activePick struct {
	name   string
	cancel context.CancelFunc
}

var active atomic.Pointer[activePick]

func inUseNow(name string) bool {
	for _, group := range autoGroupsInUse() {
		if group.name == name {
			return true
		}
	}

	return false
}

// StopUnusedPick stops the running test when its group is no longer used. Called after a tapped node.
func StopUnusedPick() {
	defer func() {
		if r := recover(); r != nil {
			log.Warnln("Auto pick stop: %v", r)
		}
	}()

	if running := active.Load(); running != nil && !inUseNow(running.name) {
		running.cancel()
	}
}

// autoGroupsInUse follows the selections from every rule, dialer-proxy included. A group comes after the
// groups it goes through, so those pick first.
func autoGroupsInUse() []namedPicker {
	var starts []string

	switch tunnel.Mode() {
	case tunnel.Global:
		starts = []string{"GLOBAL"}
	case tunnel.Rule:
		for _, rule := range tunnel.Rules() {
			starts = append(starts, rule.Adapter())
		}
	}

	all := tunnel.Proxies()
	seen := map[string]bool{}

	var out []namedPicker
	var walk func(proxy C.Proxy)

	walk = func(proxy C.Proxy) {
		if proxy == nil || seen[proxy.Name()] {
			return
		}

		seen[proxy.Name()] = true

		group, ok := proxy.Adapter().(outboundgroup.ProxyGroup)
		if !ok {
			if dialer := proxy.ProxyInfo().DialerProxy; dialer != "" {
				walk(all[dialer])
			}

			return
		}

		now := group.Now()

		for _, member := range group.Proxies() {
			if member.Name() == now {
				walk(member)

				break
			}
		}

		if auto, ok := proxy.Adapter().(autoPicker); ok {
			out = append(out, namedPicker{auto, proxy.Name()})
		}
	}

	for _, start := range starts {
		walk(all[start])
	}

	return out
}
