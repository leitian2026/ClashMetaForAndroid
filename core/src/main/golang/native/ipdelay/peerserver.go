package ipdelay

// CUSTOM (CUSTOM.md #1, not upstream): a WireGuard / AmneziaWG node may write its address only under
// `peers:`, without a top-level `server`. The node cards read the top-level one, so those nodes showed no IP.

// withPeerServer gives a node without `server` the `server` and `port` of its first peer, which is the peer the
// cards show. `m` must be a copy made by normalize or by the yaml reader: the core never sees this change.
func withPeerServer(m map[string]any) map[string]any {
	if server, _ := m["server"].(string); server != "" {
		return m
	}

	peers, _ := m["peers"].([]any)
	if len(peers) == 0 {
		return m
	}

	peer, _ := peers[0].(map[string]any)

	server, _ := peer["server"].(string)
	if server == "" {
		return m
	}

	m["server"] = server

	if port, ok := peer["port"]; ok {
		m["port"] = port
	}

	return m
}
