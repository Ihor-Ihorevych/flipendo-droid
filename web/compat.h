// Force-included into every C++ file of the browser build: the engine's headers lean on what the desktop standard library pulls in
// by itself (<vector> through <string>, malloc through <cmath>...); libc++ under Emscripten doesn't.
#pragma once
#include <cstdint>
#include <cstdlib>
#include <cstring>
#include <cmath>
#include <string>
#include <vector>
#include <memory>
#include <map>
#include <algorithm>
#include <functional>
