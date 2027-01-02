package main

//#include "bridge.h"
import "C"

import "cfa/native/pinned"

// CUSTOM (CUSTOM.md #188): long press on a proxy card.
//
//export toggleCustomPin
func toggleCustomPin(name C.c_string) *C.char {
	return C.CString(pinned.Toggle(C.GoString(name)))
}
