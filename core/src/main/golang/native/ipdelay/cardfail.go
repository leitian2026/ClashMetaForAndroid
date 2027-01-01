package ipdelay

// CUSTOM (CUSTOM.md #24, not upstream): a test outside the groups found a node not answering: the groups that are
// using it take over (a card test, the home page probe, the test after a network change).

import "github.com/metacubex/mihomo/adapter/outboundgroup"

type nodeChecker interface {
	Now() string
	CheckNode(string) // tests the node again, then the group
	// HoldNode keeps the group on the node while it is tested; call the result once. nil: nothing to hold
	HoldNode(string) func(failed bool)
}

// groupsUsing are the auto groups the rules go through whose node in use is this one.
func groupsUsing(name string) []nodeChecker {
	var out []nodeChecker

	for _, group := range autoGroupsInUse() {
		if checker, ok := group.autoPicker.(nodeChecker); ok && checker.Now() == name {
			out = append(out, checker)
		}
	}

	return out
}

// checkUsedNode returns at once; the tests run on.
func checkUsedNode(name string) {
	for _, group := range groupsUsing(name) {
		go group.CheckNode(name)
	}
}

// CheckFailedCard is called after TestNode: the node did not answer, or only above the limit.
func CheckFailedCard(name string) {
	lock.RLock()
	list := results[name]
	lock.RUnlock()

	for _, item := range list {
		if item.Delay > 0 && !outboundgroup.TooSlow(int(item.Delay)) {
			return
		}
	}

	checkUsedNode(name)
}
