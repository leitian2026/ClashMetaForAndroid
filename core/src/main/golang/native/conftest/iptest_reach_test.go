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
