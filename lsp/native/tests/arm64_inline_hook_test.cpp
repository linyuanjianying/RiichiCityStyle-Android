#include "../src/arm64_inline_hook.h"

#include <sys/mman.h>
#include <unistd.h>

#include <cassert>
#include <cstring>
#include <iostream>

namespace {

typedef int (*add_fn)(int, int);
add_fn g_orig_add = nullptr;

int DetourAdd(int a, int b) {
    return g_orig_add(a, b) + 1000;
}

}  // namespace

int main() {
    // 1. Test instruction classification & relocation
    // STP X29, X30, [SP, #-32]! -> 0xA9BE7BFD
    std::uint32_t out = 0;
    assert(riichi::IsRelocatableInstruction(0xA9BE7BFDu));
    assert(riichi::RelocateInstruction(0xA9BE7BFDu, 0x10000, 0x20000, &out));
    assert(out == 0xA9BE7BFDu);

    // SUB SP, SP, #0x40 -> 0xD10103FF
    assert(riichi::IsRelocatableInstruction(0xD10103FFu));
    assert(riichi::RelocateInstruction(0xD10103FFu, 0x10000, 0x20000, &out));
    assert(out == 0xD10103FFu);

    // ADRP X0, #0x10000 from 0x100000 (target page 0x110000) relocated to 0x104000 (delta +0xC000 = 12 pages)
    // imm = 12 -> immlo = 0 (bits 30:29), immhi = 3 (bits 23:5)
    std::uint32_t adrp_orig = 0x90000000u | (0u << 29) | (4u << 5);  // +16 pages (0x10000)
    assert(riichi::IsRelocatableInstruction(adrp_orig));
    assert(riichi::RelocateInstruction(adrp_orig, 0x100000, 0x104000, &out));
    std::uint32_t adrp_expected = 0x90000000u | (0u << 29) | (3u << 5);  // +12 pages (0xC000)
    assert(out == adrp_expected);

    // B.cond / CBZ / BL are rejected as first instructions
    assert(!riichi::IsRelocatableInstruction(0x54000040u));  // B.EQ
    assert(!riichi::IsRelocatableInstruction(0x34000040u));  // CBZ

    // 2. Test live AArch64 inline hook on an RX-mapped function buffer
    const std::size_t page = static_cast<std::size_t>(sysconf(_SC_PAGESIZE));
    void* target_page = mmap(nullptr, page, PROT_READ | PROT_WRITE,
                             MAP_PRIVATE | MAP_ANONYMOUS, -1, 0);
    assert(target_page != MAP_FAILED);
    // Function:
    //   ADD W0, W0, W1   (0x0B010000)
    //   RET              (0xD65F03C0)
    std::uint32_t fn_code[2] = {0x0B010000u, 0xD65F03C0u};
    std::memcpy(target_page, fn_code, sizeof(fn_code));
    __builtin___clear_cache(static_cast<char*>(target_page),
                            static_cast<char*>(target_page) + sizeof(fn_code));
    assert(mprotect(target_page, page, PROT_READ | PROT_EXEC) == 0);

    auto fn = reinterpret_cast<add_fn>(target_page);
    assert(fn(10, 20) == 30);

    riichi::InlineHook hook{};
    const char* err = nullptr;
    bool ok = riichi::InstallInlineHook(target_page, reinterpret_cast<void*>(&DetourAdd), &hook, &err);
    assert(ok && err == nullptr);
    g_orig_add = reinterpret_cast<add_fn>(hook.trampoline);

    assert(fn(10, 20) == 1030);
    assert(g_orig_add(5, 7) == 12);

    std::cout << "arm64 inline hook tests passed\n";
    return 0;
}
