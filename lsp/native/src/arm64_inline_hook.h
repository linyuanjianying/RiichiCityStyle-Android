#pragma once
#include <cstddef>
#include <cstdint>

namespace riichi {

struct InlineHook {
    void* target = nullptr;
    void* detour = nullptr;
    void* island = nullptr;      // allocated near page
    void* trampoline = nullptr;  // callable entry for the original function
    std::uint32_t saved_insn = 0;
    std::uint32_t branch_insn = 0;
    bool installed = false;
};

// Pure instruction helpers (exposed for unit tests).
bool IsRelocatableInstruction(std::uint32_t insn) noexcept;
bool RelocateInstruction(std::uint32_t insn, std::uintptr_t from_pc,
                         std::uintptr_t to_pc, std::uint32_t* out) noexcept;
bool BuildDirectBranch(std::uintptr_t from_pc, std::uintptr_t to_pc,
                       std::uint32_t* out) noexcept;

// Installs an inline hook at the first instruction of `target` on AArch64.
// Returns true on success and populates `out->trampoline` with a callable
// pointer that executes the displaced instruction and jumps to `target + 4`.
bool InstallInlineHook(void* target, void* detour, InlineHook* out,
                       const char** error = nullptr) noexcept;

}  // namespace riichi
