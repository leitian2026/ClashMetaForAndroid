package conftest

import "testing"

func TestReachErrors(t *testing.T) {
	if rep := RunIP(`{"kind":"ip","mode":"reach","ips":"127.0.0.1"}`); rep.Error != "no node" {
		t.Errorf("%+v", rep)
	}

	if rep := RunIP(`{"kind":"ip","mode":"reach","node":"x","ips":"foo.example.org"}`); rep.Error != "no address" {
		t.Errorf("%+v", rep)
	}

	// no config is loaded in the test: the node is unknown, which is not the same as a dead address
	if rep := RunIP(`{"kind":"ip","mode":"reach","node":"x","ips":"127.0.0.1"}`); rep.Error != "node not found" || len(rep.Rows) != 0 {
		t.Errorf("%+v", rep)
	}
}

func TestReachDoesNotTakeTheRunSlot(t *testing.T) {
	cancelled := false

	ipRunLock.Lock()
	previous := ipRunCancel
	ipRunCancel = func() { cancelled = true }
	ipRunLock.Unlock()

	t.Cleanup(func() {
		ipRunLock.Lock()
		ipRunCancel = previous
		ipRunLock.Unlock()
	})

	RunIP(`{"kind":"ip","mode":"reach","node":"x","ips":"127.0.0.1"}`)

	if cancelled {
		t.Error("a reach check cancelled the run in progress")
	}
}

func TestReachPort(t *testing.T) {
	for text, want := range map[string]int{"443": 443, " 8443 ": 8443, "": 0, "0": 0, "70000": 0, "abc": 0, "-1": 0} {
		if got := reachPort(text); got != want {
			t.Errorf("reachPort(%q) = %d, want %d", text, got, want)
		}
	}
}

func TestReachRetryable(t *testing.T) {
	for failure, want := range map[string]bool{
		"HTTP 403":                                  false,
		"HTTP 502":                                  false,
		"dial tcp 1.2.3.4:443: connection refused":  false,
		"dial tcp: no route to host":                false,
		"connect: network is unreachable":           false,
		"context deadline exceeded":                 true,
		"i/o timeout":                               true,
		"read tcp: connection reset by peer":        true,
		"EOF":                                       true,
	} {
		if got := reachRetryable(failure); got != want {
			t.Errorf("reachRetryable(%q) = %v, want %v", failure, got, want)
		}
	}
}
