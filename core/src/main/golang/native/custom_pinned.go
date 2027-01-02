package main

//#include "bridge.h"
import "C"

import (
	"strings"

	"cfa/native/pinned"
)

// CUSTOM (CUSTOM.md #188): long press on a proxy card.
//
//export toggleCustomPin
func toggleCustomPin(name C.c_string) *C.char {
	return C.CString(pinned.Toggle(C.GoString(name)))
}

// CUSTOM (CUSTOM.md #188): the pinned proxy names, one per line.
//
//export queryCustomPins
func queryCustomPins() *C.char {
	return C.CString(strings.Join(pinned.Names(), "\n"))
}
