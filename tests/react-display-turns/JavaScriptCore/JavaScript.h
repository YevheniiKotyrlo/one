#pragma once

// what PeachHostLoop.h names of javascript's values, for a host that runs none
using JSContextRef = const struct OpaqueJSContext*;
using JSGlobalContextRef = struct OpaqueJSContext*;
using JSStringRef = struct OpaqueJSString*;
using JSValueRef = const struct OpaqueJSValue*;
using JSObjectRef = struct OpaqueJSValue*;
