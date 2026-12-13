#pragma once
#include <cstdint>

namespace riichi {

// Finds an exported function symbol (`STT_FUNC`) inside any currently mapped
// shared library whose path ends with `soname_suffix` (e.g. "libtolua.so" or
// "libil2cpp.so"), using `dl_iterate_phdr` directly. Works across Android
// linker namespaces where `dlopen(..., RTLD_NOLOAD)` or `dlsym(RTLD_DEFAULT)`
// may not see the app's classloader namespace.
void* FindSymbolInLoadedLibrary(const char* soname_suffix, const char* symbol_name) noexcept;

// Finds an exported function symbol across any loaded shared library whose
// basename starts with `lib` and contains one of the common Lua/Unity runtime
// substrings ("lua", "tolua", "xlua", "slua", "il2cpp").
void* FindLuaOrUnitySymbol(const char* symbol_name, const char** matched_lib = nullptr) noexcept;

}  // namespace riichi
