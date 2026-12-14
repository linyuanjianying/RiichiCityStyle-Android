// Native bridge: patches the client's Lua network modules in memory so the
// local-cosmetics payload runs after the client's own HTTP/message decoding.
// Nothing on disk or on the wire is modified; the game server never sees it.
#include <jni.h>
#include <dlfcn.h>

#include <atomic>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <mutex>
#include <string>

#if defined(__ANDROID__)
#include <android/log.h>
#define LOG_TAG "RiichiInject"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)
#else
#define LOGI(...) ((void)0)
#define LOGE(...) ((void)0)
#endif

#include "arm64_inline_hook.h"
#include "elf_symbol_resolver.h"
#include "patch_core.h"

namespace {

std::string g_payload;
std::mutex g_mutex;
std::atomic<bool> g_lua_hooked{false};
std::atomic<bool> g_textasset_hooked{false};
std::atomic<std::uint64_t> g_patched_chunks{0};
std::string g_hook_summary = "pending";

// ------------------------------------------------------------- Lua C API hook
typedef int (*luaL_loadbufferx_fn)(void*, const char*, std::size_t, const char*, const char*);
typedef int (*luaL_loadbuffer_fn)(void*, const char*, std::size_t, const char*);
typedef int (*luaL_loadstring_fn)(void*, const char*);
typedef int (*tolua_loadbuffer_fn)(void*, const char*, int, const char*);

luaL_loadbufferx_fn g_orig_loadbufferx = nullptr;
luaL_loadbuffer_fn g_orig_loadbuffer = nullptr;
luaL_loadstring_fn g_orig_loadstring = nullptr;
tolua_loadbuffer_fn g_orig_tolua_loadbuffer = nullptr;

bool TryPatchBuffer(const char* buff, std::size_t sz, const char* tag, std::string* out) {
    if (!buff || sz < 32 || !out) return false;
    if (riichi::ClassifyScript(buff, sz) == riichi::PatchKind::kNone) {
        return false;
    }
    std::string source(buff, sz);
    std::string patched = riichi::PatchScript(source, g_payload);
    if (patched == source) return false;
    const auto count = g_patched_chunks.fetch_add(1, std::memory_order_relaxed) + 1;
    LOGI("patched Lua chunk #%llu (%s): %zu -> %zu bytes",
         static_cast<unsigned long long>(count), tag ? tag : "chunk",
         source.size(), patched.size());
    *out = std::move(patched);
    return true;
}

int DetourLoadbufferx(void* L, const char* buff, std::size_t sz,
                      const char* name, const char* mode) {
    std::string patched;
    if (TryPatchBuffer(buff, sz, name, &patched)) {
        return g_orig_loadbufferx(L, patched.data(), patched.size(), name, mode);
    }
    return g_orig_loadbufferx(L, buff, sz, name, mode);
}

int DetourLoadbuffer(void* L, const char* buff, std::size_t sz, const char* name) {
    std::string patched;
    if (TryPatchBuffer(buff, sz, name, &patched)) {
        return g_orig_loadbuffer(L, patched.data(), patched.size(), name);
    }
    return g_orig_loadbuffer(L, buff, sz, name);
}

int DetourLoadstring(void* L, const char* str) {
    if (str) {
        std::string patched;
        if (TryPatchBuffer(str, std::strlen(str), "luaL_loadstring", &patched)) {
            return g_orig_loadstring(L, patched.c_str());
        }
    }
    return g_orig_loadstring(L, str);
}

int DetourToluaLoadbuffer(void* L, const char* buff, int sz, const char* name) {
    if (buff && sz > 0) {
        std::string patched;
        if (TryPatchBuffer(buff, static_cast<std::size_t>(sz), name, &patched)) {
            return g_orig_tolua_loadbuffer(L, patched.data(),
                                           static_cast<int>(patched.size()), name);
        }
    }
    return g_orig_tolua_loadbuffer(L, buff, sz, name);
}

void* LookupLuaSymbol(const char* sym, const char** matched_lib) {
    if (void* p = riichi::FindLuaOrUnitySymbol(sym, matched_lib)) {
        return p;
    }
    if (void* p = dlsym(RTLD_DEFAULT, sym)) {
        if (matched_lib) *matched_lib = "RTLD_DEFAULT";
        return p;
    }
    return nullptr;
}

bool TryInstallLuaCapiHooks() {
    struct Target {
        const char* symbol;
        void* detour;
        void** orig_slot;
    };
    Target targets[] = {
        {"luaL_loadbufferx", reinterpret_cast<void*>(&DetourLoadbufferx),
         reinterpret_cast<void**>(&g_orig_loadbufferx)},
        {"luaL_loadbuffer", reinterpret_cast<void*>(&DetourLoadbuffer),
         reinterpret_cast<void**>(&g_orig_loadbuffer)},
        {"toluaL_loadbuffer", reinterpret_cast<void*>(&DetourToluaLoadbuffer),
         reinterpret_cast<void**>(&g_orig_tolua_loadbuffer)},
        {"xluaL_loadbuffer", reinterpret_cast<void*>(&DetourToluaLoadbuffer),
         reinterpret_cast<void**>(&g_orig_tolua_loadbuffer)},
        {"luaL_loadstring", reinterpret_cast<void*>(&DetourLoadstring),
         reinterpret_cast<void**>(&g_orig_loadstring)},
    };

    int installed_count = 0;
    std::string summary;
    for (auto& t : targets) {
        if (*t.orig_slot != nullptr) {
            ++installed_count;
            continue;
        }
        const char* lib_name = nullptr;
        void* addr = LookupLuaSymbol(t.symbol, &lib_name);
        if (!addr) continue;
        // Avoid hooking the exact same target address twice when two symbols
        // alias the same implementation (e.g. luaL_loadbuffer & toluaL_loadbuffer).
        std::uint32_t first_word = 0;
        std::memcpy(&first_word, addr, sizeof(first_word));
        if ((first_word & 0xFC000000u) == 0x14000000u) {
            LOGI("skipping %s at %p (already starts with unconditional B)", t.symbol, addr);
            continue;
        }
        riichi::InlineHook hook{};
        const char* err = nullptr;
        if (!riichi::InstallInlineHook(addr, t.detour, &hook, &err)) {
            LOGE("hook %s (%s @ %p) failed: %s",
                 t.symbol, lib_name ? lib_name : "?", addr, err ? err : "unknown");
            continue;
        }
        *t.orig_slot = hook.trampoline;
        ++installed_count;
        if (!summary.empty()) summary += ",";
        summary += t.symbol;
        if (lib_name) {
            summary += "@";
            summary += lib_name;
        }
        LOGI("installed Lua hook: %s (%s @ %p)", t.symbol, lib_name ? lib_name : "?", addr);
    }
    if (installed_count > 0) {
        if (!summary.empty()) g_hook_summary = summary;
        return true;
    }
    return false;
}

// ------------------------------------------------------- il2cpp TextAsset hook
struct Il2CppString {
    void* klass;
    void* monitor;
    std::int32_t length;
    std::uint16_t chars[1];
};

struct Il2CppArray {
    void* klass;
    void* monitor;
    void* bounds;
    std::uintptr_t max_length;
    std::uint8_t data[1];
};

typedef void* (*il2cpp_domain_get_fn)();
typedef void** (*il2cpp_domain_get_assemblies_fn)(void*, std::size_t*);
typedef void* (*il2cpp_assembly_get_image_fn)(void*);
typedef void* (*il2cpp_class_from_name_fn)(const void*, const char*, const char*);
typedef const void* (*il2cpp_class_get_method_from_name_fn)(void*, const char*, int);
typedef Il2CppString* (*il2cpp_string_new_fn)(const char*);
typedef void* (*il2cpp_array_class_get_fn)(void*, std::uint32_t);
typedef Il2CppArray* (*il2cpp_array_new_fn)(void*, std::uintptr_t);

il2cpp_string_new_fn g_il2cpp_string_new = nullptr;
il2cpp_array_new_fn g_il2cpp_array_new = nullptr;
void* g_byte_class = nullptr;

typedef Il2CppString* (*get_text_fn)(void*, const void*);
typedef Il2CppArray* (*get_bytes_fn)(void*, const void*);

get_text_fn g_orig_get_text = nullptr;
get_bytes_fn g_orig_get_bytes = nullptr;

bool Utf16ContainsAscii(const Il2CppString* s, const char* needle) noexcept {
    if (!s || s->length <= 0 || !needle) return false;
    const std::size_t n = std::strlen(needle);
    if (s->length < static_cast<std::int32_t>(n)) return false;
    const std::int32_t limit = s->length - static_cast<std::int32_t>(n);
    for (std::int32_t i = 0; i <= limit; ++i) {
        std::size_t k = 0;
        while (k < n && s->chars[i + k] == static_cast<std::uint16_t>(needle[k])) ++k;
        if (k == n) return true;
    }
    return false;
}

std::string Utf16ToUtf8(const Il2CppString* s) {
    std::string out;
    if (!s || s->length <= 0) return out;
    out.reserve(static_cast<std::size_t>(s->length));
    for (std::int32_t i = 0; i < s->length; ++i) {
        std::uint32_t c = s->chars[i];
        if (c >= 0xD800 && c <= 0xDBFF && i + 1 < s->length) {
            std::uint32_t low = s->chars[i + 1];
            if (low >= 0xDC00 && low <= 0xDFFF) {
                c = 0x10000 + ((c - 0xD800) << 10) + (low - 0xDC00);
                ++i;
            }
        }
        if (c < 0x80) {
            out.push_back(static_cast<char>(c));
        } else if (c < 0x800) {
            out.push_back(static_cast<char>(0xC0 | (c >> 6)));
            out.push_back(static_cast<char>(0x80 | (c & 0x3F)));
        } else if (c < 0x10000) {
            out.push_back(static_cast<char>(0xE0 | (c >> 12)));
            out.push_back(static_cast<char>(0x80 | ((c >> 6) & 0x3F)));
            out.push_back(static_cast<char>(0x80 | (c & 0x3F)));
        } else {
            out.push_back(static_cast<char>(0xF0 | (c >> 18)));
            out.push_back(static_cast<char>(0x80 | ((c >> 12) & 0x3F)));
            out.push_back(static_cast<char>(0x80 | ((c >> 6) & 0x3F)));
            out.push_back(static_cast<char>(0x80 | (c & 0x3F)));
        }
    }
    return out;
}

Il2CppString* DetourGetText(void* self, const void* method) {
    Il2CppString* text = g_orig_get_text(self, method);
    if (!text || !g_il2cpp_string_new) return text;
    if (!Utf16ContainsAscii(text, "MjGamePost(") &&
        !Utf16ContainsAscii(text, "BroadcastHandle(") &&
        !Utf16ContainsAscii(text, "OnRecvMsg(")) {
        return text;
    }
    std::string src = Utf16ToUtf8(text);
    std::string patched = riichi::PatchScript(src, g_payload);
    if (patched == src) return text;
    const auto count = g_patched_chunks.fetch_add(1, std::memory_order_relaxed) + 1;
    LOGI("patched TextAsset.text #%llu: %zu -> %zu bytes",
         static_cast<unsigned long long>(count), src.size(), patched.size());
    return g_il2cpp_string_new(patched.c_str());
}

Il2CppArray* DetourGetBytes(void* self, const void* method) {
    Il2CppArray* arr = g_orig_get_bytes(self, method);
    if (!arr || arr->max_length < 32 || !g_il2cpp_array_new || !g_byte_class) return arr;
    const char* raw = reinterpret_cast<const char*>(arr->data);
    std::string patched;
    if (!TryPatchBuffer(raw, static_cast<std::size_t>(arr->max_length),
                        "TextAsset.bytes", &patched)) {
        return arr;
    }
    Il2CppArray* replacement = g_il2cpp_array_new(g_byte_class, patched.size());
    if (!replacement) return arr;
    std::memcpy(replacement->data, patched.data(), patched.size());
    return replacement;
}

void* LookupIl2CppExport(const char* name) {
    if (void* p = riichi::FindSymbolInLoadedLibrary("libil2cpp.so", name)) {
        return p;
    }
    return dlsym(RTLD_DEFAULT, name);
}

bool TryInstallTextAssetHooks() {
    auto domain_get = reinterpret_cast<il2cpp_domain_get_fn>(LookupIl2CppExport("il2cpp_domain_get"));
    auto get_assemblies = reinterpret_cast<il2cpp_domain_get_assemblies_fn>(
        LookupIl2CppExport("il2cpp_domain_get_assemblies"));
    auto get_image = reinterpret_cast<il2cpp_assembly_get_image_fn>(
        LookupIl2CppExport("il2cpp_assembly_get_image"));
    auto class_from_name = reinterpret_cast<il2cpp_class_from_name_fn>(
        LookupIl2CppExport("il2cpp_class_from_name"));
    auto class_method = reinterpret_cast<il2cpp_class_get_method_from_name_fn>(
        LookupIl2CppExport("il2cpp_class_get_method_from_name"));
    g_il2cpp_string_new = reinterpret_cast<il2cpp_string_new_fn>(
        LookupIl2CppExport("il2cpp_string_new"));
    g_il2cpp_array_new = reinterpret_cast<il2cpp_array_new_fn>(
        LookupIl2CppExport("il2cpp_array_new"));

    if (!domain_get || !get_assemblies || !get_image || !class_from_name ||
        !class_method || !g_il2cpp_string_new) {
        return false;
    }
    void* domain = domain_get();
    if (!domain) return false;
    std::size_t count = 0;
    void** assemblies = get_assemblies(domain, &count);
    if (!assemblies || count == 0 || count > 1024) return false;

    void* textasset_klass = nullptr;
    for (std::size_t i = 0; i < count; ++i) {
        if (!assemblies[i]) continue;
        void* image = get_image(assemblies[i]);
        if (!image) continue;
        if (!g_byte_class) {
            if (void* b = class_from_name(image, "System", "Byte")) {
                g_byte_class = b;
            }
        }
        if (!textasset_klass) {
            if (void* c = class_from_name(image, "UnityEngine", "TextAsset")) {
                textasset_klass = c;
            }
        }
    }
    if (!textasset_klass) return false;

    bool any = false;
    if (!g_orig_get_text) {
        const void* m_text = class_method(textasset_klass, "get_text", 0);
        void* fn_text = m_text ? *reinterpret_cast<void* const*>(m_text) : nullptr;
        if (fn_text) {
            riichi::InlineHook hook{};
            const char* err = nullptr;
            if (riichi::InstallInlineHook(fn_text, reinterpret_cast<void*>(&DetourGetText),
                                          &hook, &err)) {
                g_orig_get_text = reinterpret_cast<get_text_fn>(hook.trampoline);
                any = true;
                g_hook_summary += (g_hook_summary == "pending" ? "TextAsset.get_text"
                                                               : ",TextAsset.get_text");
                LOGI("TextAsset.get_text hook ready at %p", fn_text);
            } else {
                LOGE("TextAsset.get_text hook failed: %s", err ? err : "unknown");
            }
        }
    }
    if (!g_orig_get_bytes && g_il2cpp_array_new && g_byte_class) {
        const void* m_bytes = class_method(textasset_klass, "get_bytes", 0);
        void* fn_bytes = m_bytes ? *reinterpret_cast<void* const*>(m_bytes) : nullptr;
        if (fn_bytes) {
            riichi::InlineHook hook{};
            const char* err = nullptr;
            if (riichi::InstallInlineHook(fn_bytes, reinterpret_cast<void*>(&DetourGetBytes),
                                          &hook, &err)) {
                g_orig_get_bytes = reinterpret_cast<get_bytes_fn>(hook.trampoline);
                any = true;
                g_hook_summary += (g_hook_summary == "pending" ? "TextAsset.get_bytes"
                                                               : ",TextAsset.get_bytes");
                LOGI("TextAsset.get_bytes hook ready at %p", fn_bytes);
            }
        }
    }
    return any;
}

// ------------------------------------------------------------------- entry
int InstallInternal() {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (g_payload.empty()) return 3;
    if (!g_lua_hooked.load(std::memory_order_relaxed)) {
        if (TryInstallLuaCapiHooks()) {
            g_lua_hooked.store(true, std::memory_order_release);
        }
    }
    if (!g_textasset_hooked.load(std::memory_order_relaxed)) {
        if (TryInstallTextAssetHooks()) {
            g_textasset_hooked.store(true, std::memory_order_release);
        }
    }
    if (g_lua_hooked.load(std::memory_order_relaxed) ||
        g_textasset_hooked.load(std::memory_order_relaxed)) {
        return 0;
    }
    return 2;  // runtime not ready yet; Java caller will retry
}

}  // namespace

extern "C" JNIEXPORT jint JNICALL
Java_dev_riichistyle_inject_ModuleEntry_nativeInstall(JNIEnv* env, jclass, jstring payload) {
    if (!payload) return 4;
    const char* utf = env->GetStringUTFChars(payload, nullptr);
    if (!utf) return 4;
    const jsize utf_len = env->GetStringUTFLength(payload);
    {
        std::lock_guard<std::mutex> lock(g_mutex);
        if (g_payload.empty()) {
            g_payload.assign(utf, static_cast<std::size_t>(utf_len));
            LOGI("native payload registered (%zu bytes)", g_payload.size());
        }
    }
    env->ReleaseStringUTFChars(payload, utf);
    int r = InstallInternal();
    LOGI("nativeInstall result=%d summary=%s patched=%llu",
         r, g_hook_summary.c_str(),
         static_cast<unsigned long long>(g_patched_chunks.load(std::memory_order_relaxed)));
    return r;
}

extern "C" JNIEXPORT jstring JNICALL
Java_dev_riichistyle_inject_ModuleEntry_nativeSelfCheck(JNIEnv* env, jclass) {
    const std::string sample =
        "local this = {}\nfunction this.MjGamePost(u,d,c) return u end\nreturn\n";
    const std::string active_payload =
        g_payload.empty() ? "-- [AkagiPlus LocalCosmetics]\nlocal A={install=function()end}\nreturn A"
                          : g_payload;
    std::string out = riichi::PatchScript(sample, active_payload);
    bool ok = out.find("__ap.install(this)") != std::string::npos;
    char buf[256];
    std::snprintf(buf, sizeof(buf), "%s|hooks=%s|patched=%llu",
                  ok ? "ok" : "patch-logic-failed",
                  g_hook_summary.c_str(),
                  static_cast<unsigned long long>(g_patched_chunks.load(std::memory_order_relaxed)));
    return env->NewStringUTF(buf);
}

// The launcher process has no Xposed classes. Share only the local test routine.
extern "C" JNIEXPORT jstring JNICALL
Java_dev_riichistyle_inject_StatusActivity_nativeSelfCheck(JNIEnv* env, jclass type) {
    return Java_dev_riichistyle_inject_ModuleEntry_nativeSelfCheck(env, type);
}

// LSPosed native_init entry point (used when assets/native_init is declared).
extern "C" __attribute__((visibility("default"), used)) void* native_init(const void*) noexcept {
    return nullptr;
}
