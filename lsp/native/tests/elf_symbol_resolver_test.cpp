#include "../src/elf_symbol_resolver.h"

#include <dlfcn.h>
#include <cassert>
#include <iostream>

int main() {
    // Resolve `puts` or `malloc` from loaded libc.so.6 via dl_iterate_phdr
    void* sym = riichi::FindSymbolInLoadedLibrary("libc.so.6", "malloc");
    assert(sym != nullptr);
    void* dlsym_ptr = dlsym(RTLD_DEFAULT, "malloc");
    assert(sym == dlsym_ptr);

    std::cout << "elf symbol resolver tests passed\n";
    return 0;
}
