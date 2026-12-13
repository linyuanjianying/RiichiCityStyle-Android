#pragma once
#include <cstddef>
#include <string>

namespace riichi {

// Insert marker present in patched scripts; used to stay idempotent.
extern const char* const kPatchMarker;

enum class PatchKind {
    kNone = 0,
    kHttpModule,
    kMessageIngress,
};

// Classifies whether `source` is one of the Lua modules we patch.
PatchKind ClassifyScript(const char* data, std::size_t size) noexcept;
inline PatchKind ClassifyScript(const std::string& source) noexcept {
    return ClassifyScript(source.data(), source.size());
}

// True when the script is one of the modules the payload must attach to.
inline bool IsRecognisedScript(const std::string& source) noexcept {
    return ClassifyScript(source) != PatchKind::kNone;
}

// Returns the script with the local-cosmetics payload inserted, or the input
// unchanged when the script is not a recognised network module or is already
// patched. `payload` is the Lua source shipped in the module APK.
std::string PatchScript(const std::string& source, const std::string& payload);

}  // namespace riichi
