package ipdelay

// CUSTOM (CUSTOM.md #24, not upstream): a card test without one answering address hands the node to the groups that
// are using it; each tests it the way its own test does and only then the whole group.

type nodeChecker interface{ CheckNode(string) }

// CheckFailedCard is called after TestNode. It returns at once; the group tests run on.
func CheckFailedCard(name string) {
	lock.RLock()
	list := results[name]
	lock.RUnlock()

	for _, item := range list {
		if item.Delay > 0 {
			return
		}
	}

	for _, group := range autoGroupsInUse() {
		if checker, ok := group.autoPicker.(nodeChecker); ok {
			go checker.CheckNode(name)
		}
	}
}
