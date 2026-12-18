package ipdelay

// CUSTOM (CUSTOM.md #8, not part of upstream): the port that goes with the node address shown in the
// connection detail. The core tells it together with the address (patches/mihomo/0002-request-remote.patch
// for requests, the socket hook for dials); it is only read here, nothing is looked up or dialed.

// LookupPort returns the port of the most recent connection of `node` to `ip`, the address Lookup
// returned for it. It is "" when that address was not learned from a request or a dial (a node with a
// single configured address that has not been used yet), so a port is never guessed.
func LookupPort(node, ip string) string {
	lock.RLock()
	defer lock.RUnlock()

	if rec := recent[node]; len(rec) > 0 {
		if rec[0].ip == ip {
			return rec[0].port
		}

		return ""
	}

	if lastByNode[node] == ip {
		return lastPort[node]
	}

	return ""
}
