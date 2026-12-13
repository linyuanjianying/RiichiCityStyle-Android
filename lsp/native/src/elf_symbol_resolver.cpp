#include "elf_symbol_resolver.h"

#include <elf.h>
#include <link.h>

#include <cstddef>
#include <cstring>
#include <limits>

namespace riichi {
namespace {

bool EndsWithPathComponent(const char* path, const char* suffix) noexcept {
    if (!path || !suffix) return false;
    const std::size_t plen = std::strlen(path);
    const std::size_t slen = std::strlen(suffix);
    if (plen < slen) return false;
    if (std::memcmp(path + plen - slen, suffix, slen) != 0) return false;
    return plen == slen || path[plen - slen - 1] == '/';
}

const char* BaseName(const char* path) noexcept {
    if (!path) return "";
    const char* slash = std::strrchr(path, '/');
    return slash ? slash + 1 : path;
}

bool ContainsCaseInsensitive(const char* haystack, const char* needle) noexcept {
    if (!haystack || !needle) return false;
    const std::size_t n = std::strlen(needle);
    if (n == 0) return true;
    for (std::size_t i = 0; haystack[i] != '\0'; ++i) {
        std::size_t k = 0;
        while (k < n && haystack[i + k] != '\0') {
            char a = haystack[i + k];
            char b = needle[k];
            if (a >= 'A' && a <= 'Z') a = static_cast<char>(a - 'A' + 'a');
            if (b >= 'A' && b <= 'Z') b = static_cast<char>(b - 'A' + 'a');
            if (a != b) break;
            ++k;
        }
        if (k == n) return true;
    }
    return false;
}

std::uint32_t ElfSysvHash(const char* name) noexcept {
    std::uint32_t h = 0, g = 0;
    for (const unsigned char* p = reinterpret_cast<const unsigned char*>(name); *p; ++p) {
        h = (h << 4) + *p;
        g = h & 0xF0000000u;
        if (g) h ^= g >> 24;
        h &= ~g;
    }
    return h;
}

std::uint32_t ElfGnuHash(const char* name) noexcept {
    std::uint32_t h = 5381u;
    for (const unsigned char* p = reinterpret_cast<const unsigned char*>(name); *p; ++p) {
        h = (h << 5) + h + *p;
    }
    return h;
}

void* ResolveSymbolInPhdr(const dl_phdr_info& info, const char* symbol_name) noexcept {
    if (!symbol_name || !*symbol_name || !info.dlpi_phdr || !info.dlpi_phnum) return nullptr;
    const auto base = static_cast<std::uintptr_t>(info.dlpi_addr);
    const auto max = std::numeric_limits<std::uintptr_t>::max();

    auto covered = [&](std::uintptr_t addr, std::size_t size, unsigned flags) noexcept {
        if (addr < base || size > max - addr) return false;
        const auto rel = addr - base;
        for (std::size_t i = 0; i < info.dlpi_phnum; ++i) {
            const auto& ph = info.dlpi_phdr[i];
            if (ph.p_type != PT_LOAD || (ph.p_flags & flags) != flags) continue;
            if (rel < ph.p_vaddr) continue;
            const auto delta = rel - ph.p_vaddr;
            if (delta <= ph.p_memsz && size <= ph.p_memsz - delta) return true;
        }
        return false;
    };

    auto to_ptr = [&](std::uint64_t raw) noexcept -> std::uintptr_t {
        if (raw <= max && covered(static_cast<std::uintptr_t>(raw), 1, PF_R)) {
            return static_cast<std::uintptr_t>(raw);
        }
        if (raw <= max - base && covered(base + static_cast<std::uintptr_t>(raw), 1, PF_R)) {
            return base + static_cast<std::uintptr_t>(raw);
        }
        return 0;
    };

    std::uintptr_t dynamic_addr = 0;
    std::size_t dynamic_bytes = 0;
    for (std::size_t i = 0; i < info.dlpi_phnum; ++i) {
        const auto& ph = info.dlpi_phdr[i];
        if (ph.p_type == PT_DYNAMIC && ph.p_vaddr <= max - base &&
            ph.p_memsz >= sizeof(Elf64_Dyn)) {
            dynamic_addr = base + ph.p_vaddr;
            dynamic_bytes = static_cast<std::size_t>(ph.p_memsz);
            break;
        }
    }
    if (!dynamic_addr || !covered(dynamic_addr, dynamic_bytes, PF_R)) return nullptr;

    std::uintptr_t symtab = 0, strtab = 0, sysv_hash = 0, gnu_hash = 0;
    std::size_t strsz = 0, syment = sizeof(Elf64_Sym);
    for (std::size_t off = 0; off + sizeof(Elf64_Dyn) <= dynamic_bytes; off += sizeof(Elf64_Dyn)) {
        Elf64_Dyn d{};
        std::memcpy(&d, reinterpret_cast<const void*>(dynamic_addr + off), sizeof(d));
        if (d.d_tag == DT_NULL) break;
        switch (d.d_tag) {
            case DT_SYMTAB: symtab = to_ptr(d.d_un.d_ptr); break;
            case DT_STRTAB: strtab = to_ptr(d.d_un.d_ptr); break;
            case DT_HASH: sysv_hash = to_ptr(d.d_un.d_ptr); break;
            case DT_GNU_HASH: gnu_hash = to_ptr(d.d_un.d_ptr); break;
            case DT_STRSZ: strsz = static_cast<std::size_t>(d.d_un.d_val); break;
            case DT_SYMENT: syment = static_cast<std::size_t>(d.d_un.d_val); break;
            default: break;
        }
    }
    if (!symtab || !strtab || syment != sizeof(Elf64_Sym)) return nullptr;

    const std::size_t name_len = std::strlen(symbol_name) + 1;
    auto check_sym = [&](std::uint32_t idx) noexcept -> void* {
        const std::uintptr_t sym_addr = symtab + static_cast<std::size_t>(idx) * sizeof(Elf64_Sym);
        if (!covered(sym_addr, sizeof(Elf64_Sym), PF_R)) return nullptr;
        Elf64_Sym sym{};
        std::memcpy(&sym, reinterpret_cast<const void*>(sym_addr), sizeof(sym));
        if (sym.st_shndx == SHN_UNDEF || sym.st_value == 0) return nullptr;
        const unsigned type = ELF64_ST_TYPE(sym.st_info);
        if (type != STT_FUNC && type != STT_GNU_IFUNC && type != STT_NOTYPE) return nullptr;
        if (strsz && (sym.st_name >= strsz || name_len > strsz - sym.st_name)) return nullptr;
        const std::uintptr_t s_addr = strtab + sym.st_name;
        if (!covered(s_addr, name_len, PF_R)) return nullptr;
        if (std::memcmp(reinterpret_cast<const void*>(s_addr), symbol_name, name_len) != 0) {
            return nullptr;
        }
        const std::uintptr_t target = base + sym.st_value;
        if (!covered(target, 4, PF_R | PF_X)) return nullptr;
        return reinterpret_cast<void*>(target);
    };

    // 1. Try GNU hash table if present
    if (gnu_hash && covered(gnu_hash, 16, PF_R)) {
        const auto* header = reinterpret_cast<const std::uint32_t*>(gnu_hash);
        const std::uint32_t nbuckets = header[0];
        const std::uint32_t symoffset = header[1];
        const std::uint32_t bloom_size = header[2];
        if (nbuckets > 0 && nbuckets < (1u << 20) && bloom_size > 0 && bloom_size < (1u << 20)) {
            const std::uintptr_t buckets_addr =
                gnu_hash + 16 + static_cast<std::size_t>(bloom_size) * sizeof(std::uint64_t);
            const std::uintptr_t chains_addr =
                buckets_addr + static_cast<std::size_t>(nbuckets) * sizeof(std::uint32_t);
            if (covered(buckets_addr, static_cast<std::size_t>(nbuckets) * 4, PF_R)) {
                const std::uint32_t h1 = ElfGnuHash(symbol_name);
                const auto* buckets = reinterpret_cast<const std::uint32_t*>(buckets_addr);
                std::uint32_t idx = buckets[h1 % nbuckets];
                if (idx >= symoffset) {
                    const auto* chains = reinterpret_cast<const std::uint32_t*>(chains_addr);
                    for (std::size_t steps = 0; steps < 65536; ++steps) {
                        const std::uintptr_t chain_entry_addr =
                            chains_addr + static_cast<std::size_t>(idx - symoffset) * 4;
                        if (!covered(chain_entry_addr, 4, PF_R)) break;
                        const std::uint32_t h2 = chains[idx - symoffset];
                        if (((h1 ^ h2) & ~1u) == 0) {
                            if (void* p = check_sym(idx)) return p;
                        }
                        if (h2 & 1u) break;
                        ++idx;
                    }
                }
            }
        }
    }

    // 2. Try SysV hash table if present
    if (sysv_hash && covered(sysv_hash, 8, PF_R)) {
        const auto* header = reinterpret_cast<const std::uint32_t*>(sysv_hash);
        const std::uint32_t nbucket = header[0];
        const std::uint32_t nchain = header[1];
        if (nbucket > 0 && nbucket < (1u << 20) && nchain > 0 && nchain < (1u << 20)) {
            const std::uintptr_t buckets_addr = sysv_hash + 8;
            const std::uintptr_t chains_addr =
                buckets_addr + static_cast<std::size_t>(nbucket) * 4;
            if (covered(buckets_addr, static_cast<std::size_t>(nbucket + nchain) * 4, PF_R)) {
                const auto* buckets = reinterpret_cast<const std::uint32_t*>(buckets_addr);
                const auto* chains = reinterpret_cast<const std::uint32_t*>(chains_addr);
                const std::uint32_t h = ElfSysvHash(symbol_name);
                std::uint32_t idx = buckets[h % nbucket];
                for (std::size_t steps = 0; idx != 0 && idx < nchain && steps < nchain; ++steps) {
                    if (void* p = check_sym(idx)) return p;
                    idx = chains[idx];
                }
            }
        }
    }

    return nullptr;
}

}  // namespace

void* FindSymbolInLoadedLibrary(const char* soname_suffix, const char* symbol_name) noexcept {
    if (!soname_suffix || !symbol_name) return nullptr;
    struct Request {
        const char* suffix;
        const char* symbol;
        void* found = nullptr;
    } req{soname_suffix, symbol_name};

    dl_iterate_phdr(
        [](dl_phdr_info* info, std::size_t, void* data) -> int {
            auto* r = static_cast<Request*>(data);
            if (!info || !info->dlpi_name) return 0;
            if (!EndsWithPathComponent(info->dlpi_name, r->suffix)) return 0;
            r->found = ResolveSymbolInPhdr(*info, r->symbol);
            return r->found ? 1 : 0;
        },
        &req);
    return req.found;
}

void* FindLuaOrUnitySymbol(const char* symbol_name, const char** matched_lib) noexcept {
    if (!symbol_name) return nullptr;
    static const char* const kKnownLibs[] = {
        "libtolua.so",
        "libxlua.so",
        "libslua.so",
        "liblua.so",
        "libluajit.so",
        "libluajit-5.1.so",
        "libil2cpp.so",
    };
    for (const char* lib : kKnownLibs) {
        if (void* p = FindSymbolInLoadedLibrary(lib, symbol_name)) {
            if (matched_lib) *matched_lib = lib;
            return p;
        }
    }
    struct ScanReq {
        const char* symbol;
        void* found = nullptr;
        const char* lib_name = nullptr;
    } req{symbol_name};

    dl_iterate_phdr(
        [](dl_phdr_info* info, std::size_t, void* data) -> int {
            auto* r = static_cast<ScanReq*>(data);
            if (!info || !info->dlpi_name) return 0;
            const char* base = BaseName(info->dlpi_name);
            if (!ContainsCaseInsensitive(base, "lua") &&
                !ContainsCaseInsensitive(base, "il2cpp")) {
                return 0;
            }
            r->found = ResolveSymbolInPhdr(*info, r->symbol);
            if (r->found) {
                r->lib_name = info->dlpi_name;
                return 1;
            }
            return 0;
        },
        &req);
    if (req.found && matched_lib) *matched_lib = req.lib_name;
    return req.found;
}

}  // namespace riichi
