#include "patch_core.h"

#include <cstring>

namespace riichi {

const char* const kPatchMarker = "[AkagiPlus LocalCosmetics]";

namespace {

const char* const kHttpMarker = "function this.MjGamePost(";
const char* const kBroadcastMarker = "local function BroadcastHandle(data)";
const char* const kRecvMarker = "local function OnRecvMsg(wpacket)";
const char* const kDecodeLine = "data = Json.decode(bodyStr)";
const char* const kAlreadyHttp = "__ap.install(this)";
const char* const kAlreadyMessage = "AkagiPlusLocalCosmetics.onMessage";
const char* const kUpdateCall = "self:UpdateComponents()";
const char* const kAutoTickMarker = "AkagiPlusLocalCosmetics.autoTick";
const char* const kAutoTickInject =
    "if AkagiPlusLocalCosmetics and AkagiPlusLocalCosmetics.autoTick then "
    "pcall(AkagiPlusLocalCosmetics.autoTick) end; ";

bool BufferContains(const char* haystack, std::size_t size, const char* needle) noexcept {
    if (!haystack || !needle) return false;
    std::size_t n = std::strlen(needle);
    if (n == 0 || size < n) return false;
    const char first = needle[0];
    const std::size_t limit = size - n;
    for (std::size_t i = 0; i <= limit; ++i) {
        const void* p = std::memchr(haystack + i, first, limit - i + 1);
        if (!p) return false;
        i = static_cast<const char*>(p) - haystack;
        if (std::memcmp(haystack + i, needle, n) == 0) return true;
    }
    return false;
}

std::size_t CountOccurrences(const std::string& haystack, const std::string& needle) {
    std::size_t count = 0, pos = 0;
    while ((pos = haystack.find(needle, pos)) != std::string::npos) {
        ++count;
        pos += needle.size();
    }
    return count;
}

bool IsHorizontalSpace(char c) noexcept {
    return c == ' ' || c == '\t' || c == '\r';
}

bool IsIdentChar(char c) noexcept {
    return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') ||
           (c >= '0' && c <= '9') || c == '_';
}

// Equivalent to Python's `re.search(r'\breturn\s*$', source)` on the tail of
// the HTTP Lua module: finds the final `return` keyword followed only by
// optional trailing whitespace/newlines.
std::size_t FindTrailingReturn(const std::string& source) noexcept {
    std::size_t end = source.size();
    while (end > 0 && (IsHorizontalSpace(source[end - 1]) || source[end - 1] == '\n')) {
        --end;
    }
    const std::size_t kw_len = 6;  // "return"
    if (end < kw_len) return std::string::npos;
    std::size_t pos = end - kw_len;
    if (source.compare(pos, kw_len, "return") != 0) return std::string::npos;
    if (pos > 0 && IsIdentChar(source[pos - 1])) return std::string::npos;
    return pos;
}

std::string StripUtf8Bom(const std::string& s) {
    if (s.size() >= 3 &&
        static_cast<unsigned char>(s[0]) == 0xEF &&
        static_cast<unsigned char>(s[1]) == 0xBB &&
        static_cast<unsigned char>(s[2]) == 0xBF) {
        return s.substr(3);
    }
    return s;
}

std::string InjectHttpModule(const std::string& source, const std::string& payload) {
    std::size_t pos = FindTrailingReturn(source);
    if (pos == std::string::npos) {
        // Fallback: last line starting with `return` (handles trailing comments
        // or return <expr> at EOF if the module returns a table identifier).
        std::size_t rpos = source.rfind("\nreturn");
        if (rpos == std::string::npos) return source;
        pos = rpos + 1;
    }
    std::string clean_payload = StripUtf8Bom(payload);
    std::string insertion = "\nlocal __ap = (function()\n";
    insertion += clean_payload;
    insertion += "\nend)()\n__ap.install(this)\n";
    std::string out = source.substr(0, pos);
    out += insertion;
    out += source.substr(pos);
    return out;
}

std::string InjectMessageHook(const std::string& source) {
    if (CountOccurrences(source, kDecodeLine) != 1) {
        return source;
    }
    std::size_t pos = source.find(kDecodeLine);
    std::string replacement = kDecodeLine;
    replacement +=
        "\n            if AkagiPlusLocalCosmetics then "
        "pcall(AkagiPlusLocalCosmetics.onMessage,data) end";
    std::string out = source;
    out.replace(pos, std::strlen(kDecodeLine), replacement);
    return out;
}

}  // namespace

PatchKind ClassifyScript(const char* data, std::size_t size) noexcept {
    if (!data || size < 32) return PatchKind::kNone;
    // Lua bytecode starts with "\x1bLua"; never attempt text patching on it.
    if (size >= 4 && data[0] == '\x1b' && data[1] == 'L' && data[2] == 'u' && data[3] == 'a') {
        return PatchKind::kNone;
    }
    if (BufferContains(data, size, kHttpMarker)) {
        return PatchKind::kHttpModule;
    }
    if (BufferContains(data, size, kBroadcastMarker) ||
        BufferContains(data, size, kRecvMarker)) {
        return PatchKind::kMessageIngress;
    }
    return PatchKind::kNone;
}

std::string PatchScript(const std::string& source, const std::string& payload) {
    if (payload.empty() || source.empty()) {
        return source;
    }
    if (source.find(kPatchMarker) != std::string::npos ||
        source.find(kAlreadyHttp) != std::string::npos ||
        source.find(kAlreadyMessage) != std::string::npos) {
        return source;  // already patched
    }
    switch (ClassifyScript(source)) {
        case PatchKind::kHttpModule:
            return InjectHttpModule(source, payload);
        case PatchKind::kMessageIngress:
            return InjectMessageHook(source);
        case PatchKind::kNone:
        default:
            break;
    }
    // Per-frame game state Update: gives the Lua adapter a tick even when the
    // game registry's Timer is unavailable. Only a plain text method is touched.
    if (source.find(kAutoTickMarker) == std::string::npos &&
        source.find("function M:Update()") != std::string::npos) {
        std::size_t pos = source.find(kUpdateCall);
        if (pos != std::string::npos) {
            std::string out = source;
            out.insert(pos, kAutoTickInject);
            return out;
        }
    }
    return source;
}

}  // namespace riichi
