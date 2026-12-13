#include "arm64_inline_hook.h"

#include <sys/mman.h>
#include <unistd.h>

#include <cerrno>
#include <cstdio>
#include <cstring>
#include <limits>

namespace riichi {
namespace {

constexpr std::uint32_t kAdrMask = 0x9F000000u;
constexpr std::uint32_t kAdrOpcode = 0x10000000u;
constexpr std::uint32_t kAdrpOpcode = 0x90000000u;
constexpr std::uint32_t kBtiC = 0xD503245Fu;  // BTI c (HINT on pre-BTI CPUs)

std::int64_t SignExtend(std::uint64_t value, unsigned bits) noexcept {
    const auto n = static_cast<std::int64_t>(value);
    return (value & (std::uint64_t{1} << (bits - 1))) != 0
               ? n - (std::int64_t{1} << bits)
               : n;
}

bool AddOffset(std::uintptr_t pc, std::int64_t offset, std::int64_t* out) noexcept {
    const auto max = std::numeric_limits<std::int64_t>::max();
    if (pc > static_cast<std::uintptr_t>(max)) return false;
    const auto value = static_cast<std::int64_t>(pc);
    if ((offset > 0 && value > max - offset) || (offset < 0 && value < -offset)) return false;
    *out = value + offset;
    return true;
}

std::uintptr_t NearGapHint(std::uintptr_t target, std::size_t page) noexcept {
    if (!target || !page || (page & (page - 1))) return 0;
    const auto max = std::numeric_limits<std::uintptr_t>::max();
    const auto low = target > 0x7800000u ? target - 0x7800000u : page;
    std::FILE* file = std::fopen("/proc/self/maps", "r");
    if (!file) return 0;
    std::uintptr_t previous = 0, found = 0;
    char line[512];
    for (unsigned lines = 0; lines < 32768 && std::fgets(line, sizeof(line), file); ++lines) {
        unsigned long long a = 0, b = 0;
        if (std::sscanf(line, "%llx-%llx", &a, &b) != 2 || a >= b || b > max) continue;
        const auto begin = static_cast<std::uintptr_t>(a);
        const auto end = static_cast<std::uintptr_t>(b);
        if (previous && begin > previous) {
            const auto start = previous > low ? previous : low;
            if (start <= max - (page - 1)) {
                const auto aligned = (start + page - 1) & ~static_cast<std::uintptr_t>(page - 1);
                std::uint32_t branch = 0, back = 0;
                if (aligned < begin && page <= begin - aligned &&
                    BuildDirectBranch(target, aligned, &branch) &&
                    BuildDirectBranch(aligned + 24, target + 4, &back)) {
                    found = aligned;
                    break;
                }
            }
        }
        if (end > previous) previous = end;
        if (begin > target && begin - target > 0x7800000u) break;
    }
    std::fclose(file);
    return found;
}

void* AllocateNearPage(std::uintptr_t target, std::size_t page) noexcept {
    const std::uintptr_t gap = NearGapHint(target, page);
    if (gap) {
        void* p = mmap(reinterpret_cast<void*>(gap), page, PROT_READ | PROT_WRITE,
                       MAP_PRIVATE | MAP_ANONYMOUS, -1, 0);
        if (p != MAP_FAILED) {
            const auto addr = reinterpret_cast<std::uintptr_t>(p);
            std::uint32_t b1 = 0, b2 = 0;
            if (BuildDirectBranch(target, addr, &b1) &&
                BuildDirectBranch(addr + 24, target + 4, &b2)) {
                return p;
            }
            munmap(p, page);
        }
    }
    const std::uintptr_t base_page = target & ~static_cast<std::uintptr_t>(page - 1);
    const std::uintptr_t step = 512 * 1024;
    for (unsigned i = 1; i <= 240; ++i) {
        const std::uintptr_t delta = static_cast<std::uintptr_t>(i) * step;
        for (int dir = 0; dir < 2; ++dir) {
            if (dir == 1 && base_page < delta) continue;
            const std::uintptr_t hint = dir == 0 ? base_page + delta : base_page - delta;
            void* p = mmap(reinterpret_cast<void*>(hint), page, PROT_READ | PROT_WRITE,
                           MAP_PRIVATE | MAP_ANONYMOUS, -1, 0);
            if (p == MAP_FAILED) continue;
            const auto addr = reinterpret_cast<std::uintptr_t>(p);
            std::uint32_t b1 = 0, b2 = 0;
            if (BuildDirectBranch(target, addr, &b1) &&
                BuildDirectBranch(addr + 24, target + 4, &b2)) {
                return p;
            }
            munmap(p, page);
        }
    }
    return nullptr;
}

bool ProtectAddressRange(void* addr, std::size_t len, std::size_t page, int prot) noexcept {
    const auto begin = reinterpret_cast<std::uintptr_t>(addr) & ~static_cast<std::uintptr_t>(page - 1);
    const auto end = (reinterpret_cast<std::uintptr_t>(addr) + len + page - 1) &
                     ~static_cast<std::uintptr_t>(page - 1);
    return mprotect(reinterpret_cast<void*>(begin), end - begin, prot) == 0;
}

}  // namespace

bool IsRelocatableInstruction(std::uint32_t insn) noexcept {
    // Skip BTI / PACIASP / HINT at entry if needed? No: HINT/BTI/PACIASP are
    // non-PC-relative system instructions (0xD5032xxx) and execute identically
    // in the trampoline.
    if ((insn & kAdrMask) == kAdrOpcode || (insn & kAdrMask) == kAdrpOpcode) {
        return true;
    }
    if ((insn & 0x3B000000u) == 0x18000000u) return false;  // LDR literal
    if ((insn & 0x7C000000u) == 0x14000000u) return false;  // B / BL
    if ((insn & 0xFF000010u) == 0x54000000u) return false;  // B.cond
    if ((insn & 0x7E000000u) == 0x34000000u) return false;  // CBZ / CBNZ
    if ((insn & 0x7E000000u) == 0x36000000u) return false;  // TBZ / TBNZ
    return true;
}

bool RelocateInstruction(std::uint32_t insn, std::uintptr_t from_pc,
                         std::uintptr_t to_pc, std::uint32_t* out) noexcept {
    if (!out) return false;
    const bool adrp = (insn & kAdrMask) == kAdrpOpcode;
    if (adrp || (insn & kAdrMask) == kAdrOpcode) {
        const auto encoded = (((insn >> 5) & 0x7FFFFu) << 2) | ((insn >> 29) & 3u);
        const auto offset = SignExtend(encoded, 21) * (adrp ? 4096 : 1);
        const auto from = adrp ? (from_pc & ~std::uintptr_t{0xFFF}) : from_pc;
        const auto to = adrp ? (to_pc & ~std::uintptr_t{0xFFF}) : to_pc;
        std::int64_t target = 0;
        if (!AddOffset(from, offset, &target) ||
            to > static_cast<std::uintptr_t>(std::numeric_limits<std::int64_t>::max())) {
            return false;
        }
        const auto delta = (target - static_cast<std::int64_t>(to)) / (adrp ? 4096 : 1);
        if (delta < -(std::int64_t{1} << 20) || delta >= (std::int64_t{1} << 20)) {
            return false;
        }
        const auto imm = static_cast<std::uint32_t>(delta & ((1 << 21) - 1));
        *out = (insn & ~((3u << 29) | (0x7FFFFu << 5))) |
               ((imm & 3u) << 29) | ((imm >> 2) << 5);
        return true;
    }
    if (!IsRelocatableInstruction(insn)) return false;
    *out = insn;
    return true;
}

bool BuildDirectBranch(std::uintptr_t from_pc, std::uintptr_t to_pc,
                       std::uint32_t* out) noexcept {
    if (!from_pc || !to_pc || !out || ((from_pc | to_pc) & 3u) != 0) return false;
    std::uint32_t words = 0;
    if (to_pc >= from_pc) {
        const auto delta = to_pc - from_pc;
        if (delta >= 0x8000000ULL) return false;
        words = static_cast<std::uint32_t>(delta / 4);
    } else {
        const auto delta = from_pc - to_pc;
        if (delta > 0x8000000ULL) return false;
        words = 0u - static_cast<std::uint32_t>(delta / 4);
    }
    *out = 0x14000000u | (words & 0x03FFFFFFu);
    return true;
}

bool InstallInlineHook(void* target, void* detour, InlineHook* out,
                       const char** error) noexcept {
    auto fail = [&](const char* msg) {
        if (error) *error = msg;
        return false;
    };
    if (!target || !detour || !out) return fail("null target/detour/out");
    const auto addr = reinterpret_cast<std::uintptr_t>(target);
    if ((addr & 3u) != 0) return fail("target not 4-byte aligned");

    long sys_page = sysconf(_SC_PAGESIZE);
    const std::size_t page_size = sys_page > 0 ? static_cast<std::size_t>(sys_page) : 4096;

    std::uint32_t saved = 0;
    std::memcpy(&saved, target, sizeof(saved));
    // If the first instruction is BTI c / PACIASP (0xD503245F / 0xD503233F) or
    // another relocatable instruction, verify it can be relocated before mmap.
    std::uint32_t dummy = 0;
    if (!RelocateInstruction(saved, addr, addr, &dummy)) {
        return fail("first instruction is PC-relative and not relocatable");
    }

    void* page = AllocateNearPage(addr, page_size);
    if (!page) return fail("unable to allocate near executable island within +/-128MiB");

    const auto island_addr = reinterpret_cast<std::uintptr_t>(page);
    // Island layout (32 bytes):
    //   +00: LDR X16, #8        (0x58000050) -> loads detour from +08
    //   +04: BR  X16            (0xD61F0200)
    //   +08: .quad detour       (8 bytes)
    //   +16: BTI c              (0xD503245F) <- trampoline entry
    //   +20: relocated saved    (4 bytes)
    //   +24: B (target + 4)     (4 bytes)
    std::uint32_t relocated = 0;
    std::uint32_t branch_to_island = 0;
    std::uint32_t branch_back = 0;
    if (!RelocateInstruction(saved, addr, island_addr + 20, &relocated) ||
        !BuildDirectBranch(addr, island_addr, &branch_to_island) ||
        !BuildDirectBranch(island_addr + 24, addr + 4, &branch_back)) {
        munmap(page, page_size);
        return fail("trampoline relocation out of range");
    }

    std::uint32_t code[7]{};
    code[0] = 0x58000050u;  // LDR X16, #8
    code[1] = 0xD61F0200u;  // BR X16
    const auto detour_bits = reinterpret_cast<std::uint64_t>(detour);
    std::memcpy(&code[2], &detour_bits, sizeof(detour_bits));
    code[4] = kBtiC;
    code[5] = relocated;
    code[6] = branch_back;

    std::memcpy(page, code, sizeof(code));
    __builtin___clear_cache(static_cast<char*>(page), static_cast<char*>(page) + sizeof(code));
    if (mprotect(page, page_size, PROT_READ | PROT_EXEC) != 0) {
        munmap(page, page_size);
        return fail("mprotect RX on island failed");
    }

    if (!ProtectAddressRange(target, 4, page_size, PROT_READ | PROT_WRITE | PROT_EXEC)) {
        munmap(page, page_size);
        return fail("mprotect RWX on target failed");
    }

    std::uint32_t expected = saved;
    const bool swapped = __atomic_compare_exchange_n(
        reinterpret_cast<std::uint32_t*>(target), &expected, branch_to_island,
        false, __ATOMIC_RELEASE, __ATOMIC_RELAXED);
    __builtin___clear_cache(static_cast<char*>(target), static_cast<char*>(target) + 4);
    ProtectAddressRange(target, 4, page_size, PROT_READ | PROT_EXEC);

    if (!swapped) {
        munmap(page, page_size);
        return fail("concurrent modification at target entry");
    }

    out->target = target;
    out->detour = detour;
    out->island = page;
    out->trampoline = static_cast<char*>(page) + 16;
    out->saved_insn = saved;
    out->branch_insn = branch_to_island;
    out->installed = true;
    return true;
}

}  // namespace riichi
