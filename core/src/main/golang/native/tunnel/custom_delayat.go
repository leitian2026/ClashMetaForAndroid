package tunnel

// CUSTOM (changes.md #21, not upstream): the time of a timed out speed test, for the errors page.

import (
	"math"

	C "github.com/metacubex/mihomo/constant"
)

// timeoutAt is when the latest test of url ran (unix milliseconds), 0 unless the node shows as timed out.
// The histories are only copied for a timed out node.
func timeoutAt(p C.Proxy, url string) int64 {
	if p.LastDelayForTestUrl(url) <= math.MaxInt16 {
		return 0
	}

	history := p.ExtraDelayHistories()[url].History
	if len(history) == 0 {
		return 0
	}

	return history[len(history)-1].Time.UnixMilli()
}
