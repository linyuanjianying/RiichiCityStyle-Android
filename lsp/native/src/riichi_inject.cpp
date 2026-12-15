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
#include <vector>
#include <pthread.h>
#include <unistd.h>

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
    typedef void* (*ThreadAttachFn)(void*);
    typedef void (*ThreadDetachFn)(void*);
    auto thread_attach = reinterpret_cast<ThreadAttachFn>(
        LookupIl2CppExport("il2cpp_thread_attach"));
    auto thread_detach = reinterpret_cast<ThreadDetachFn>(
        LookupIl2CppExport("il2cpp_thread_detach"));

    if (!domain_get || !get_assemblies || !get_image || !class_from_name ||
        !class_method || !g_il2cpp_string_new) {
        return false;
    }
    void* domain = domain_get();
    LOGI("ta: domain=%p", domain);
    if (!domain) return false;
    if (!thread_attach || !thread_detach) return false;
    void* attached = thread_attach(domain);
    LOGI("ta: attached=%p", attached);
    if (!attached) return false;
    std::size_t count = 0;
    void** assemblies = get_assemblies(domain, &count);
    LOGI("ta: assemblies=%p count=%zu", static_cast<void*>(assemblies), count);
    if (!assemblies || count == 0 || count > 1024) {
        if (attached && thread_detach) thread_detach(attached);
        return false;
    }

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
    LOGI("ta: textasset=%p byte=%p", textasset_klass, g_byte_class);
    if (!textasset_klass) {
        if (attached && thread_detach) thread_detach(attached);
        return false;
    }

    bool any = false;
    if (!g_orig_get_text) {
        LOGI("ta: lookup get_text");
        const void* m_text = class_method(textasset_klass, "get_text", 0);
        LOGI("ta: get_text method=%p", m_text);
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
        LOGI("ta: lookup get_bytes");
        const void* m_bytes = class_method(textasset_klass, "get_bytes", 0);
        LOGI("ta: get_bytes method=%p", m_bytes);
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
    if (attached && thread_detach) thread_detach(attached);
    return any;
}


// ------------------------------------------- BestHTTP WebSocket observer (read-only)
JavaVM* g_vm = nullptr;
jclass g_live_socket = nullptr;
jmethodID g_live_socket_cb = nullptr;
std::atomic<bool> g_capture_started{false};
std::atomic<bool> g_capture_ready{false};
std::atomic<int> g_capture_message_hooks{0};

bool BindLiveSocketCallback(JNIEnv* env) {
    if (g_live_socket && g_live_socket_cb) return true;
    if (!env) return false;
    jclass local = env->FindClass("dev/riichistyle/inject/LiveSocket");
    if (!local) { env->ExceptionClear(); return false; }
    jmethodID cb = env->GetStaticMethodID(local, "onSocketData", "(I[B)V");
    if (!cb) {
        env->ExceptionClear();
        env->DeleteLocalRef(local);
        return false;
    }
    g_live_socket = static_cast<jclass>(env->NewGlobalRef(local));
    env->DeleteLocalRef(local);
    g_live_socket_cb = cb;
    return g_live_socket != nullptr;
}

void DeliverSocketFrame(int direction, const std::uint8_t* data, std::size_t size) {
    if (g_vm == nullptr || g_live_socket == nullptr || g_live_socket_cb == nullptr) return;
    if (data == nullptr || size == 0 || size > 1024 * 1024 + 15) return;
    JNIEnv* env = nullptr;
    bool attached = false;
    if (g_vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK) {
        if (g_vm->AttachCurrentThread(&env, nullptr) != JNI_OK) return;
        attached = true;
    }
    if (env == nullptr) return;
    jbyteArray array = env->NewByteArray(static_cast<jsize>(size));
    if (array != nullptr) {
        env->SetByteArrayRegion(array, 0, static_cast<jsize>(size),
                                reinterpret_cast<const jbyte*>(data));
        env->CallStaticVoidMethod(g_live_socket, g_live_socket_cb, direction, array);
        if (env->ExceptionCheck()) env->ExceptionClear();
        env->DeleteLocalRef(array);
    }
    if (attached) g_vm->DetachCurrentThread();
}

namespace ws_capture {

typedef void* (*DomainGet)();
typedef const void** (*Assemblies)(void*, std::size_t*);
typedef void* (*AssemblyImage)(void*);
typedef const char* (*ImageName)(void*);
typedef void* (*ClassFromName)(void*, const char*, const char*);
typedef const void* (*ClassMethods)(void*, void**);
typedef const char* (*MethodName)(const void*);
typedef std::uint32_t (*ParamCount)(const void*);
typedef const void* (*ParamType)(const void*, std::uint32_t);
typedef const void* (*ReturnType)(const void*);
typedef bool (*MethodIsInstance)(const void*);
typedef char* (*TypeName)(const void*);
typedef void (*FreeMemory)(void*);
typedef void* (*ThreadAttach)(void*);
typedef void (*ThreadDetach)(void*);
typedef std::uintptr_t (*ArrayLength)(void*);
typedef std::uint32_t (*ArrayHeaderSize)();

struct Api {
    DomainGet domainGet = nullptr;
    Assemblies assemblies = nullptr;
    AssemblyImage assemblyImage = nullptr;
    ImageName imageName = nullptr;
    ClassFromName classFromName = nullptr;
    ClassMethods classMethods = nullptr;
    MethodName methodName = nullptr;
    ParamCount paramCount = nullptr;
    ParamType paramType = nullptr;
    ReturnType returnType = nullptr;
    MethodIsInstance methodIsInstance = nullptr;
    TypeName typeName = nullptr;
    FreeMemory freeMemory = nullptr;
    ThreadAttach threadAttach = nullptr;
    ThreadDetach threadDetach = nullptr;
    ArrayLength arrayLength = nullptr;
    ArrayHeaderSize arrayHeaderSize = nullptr;
} api;

bool resolve() {
    if (api.domainGet) return true;
    Api next;
#define WS_RESOLVE(field, symbol) \
    next.field = reinterpret_cast<decltype(next.field)>(LookupIl2CppExport(symbol)); \
    if (!next.field) return false;
    WS_RESOLVE(domainGet, "il2cpp_domain_get")
    WS_RESOLVE(assemblies, "il2cpp_domain_get_assemblies")
    WS_RESOLVE(assemblyImage, "il2cpp_assembly_get_image")
    WS_RESOLVE(imageName, "il2cpp_image_get_name")
    WS_RESOLVE(classFromName, "il2cpp_class_from_name")
    WS_RESOLVE(classMethods, "il2cpp_class_get_methods")
    WS_RESOLVE(methodName, "il2cpp_method_get_name")
    WS_RESOLVE(paramCount, "il2cpp_method_get_param_count")
    WS_RESOLVE(paramType, "il2cpp_method_get_param")
    WS_RESOLVE(returnType, "il2cpp_method_get_return_type")
    WS_RESOLVE(methodIsInstance, "il2cpp_method_is_instance")
    WS_RESOLVE(typeName, "il2cpp_type_get_name")
    WS_RESOLVE(freeMemory, "il2cpp_free")
    WS_RESOLVE(threadAttach, "il2cpp_thread_attach")
    WS_RESOLVE(threadDetach, "il2cpp_thread_detach")
    WS_RESOLVE(arrayLength, "il2cpp_array_length")
    WS_RESOLVE(arrayHeaderSize, "il2cpp_array_object_header_size")
#undef WS_RESOLVE
    api = next;
    return true;
}

bool typeMatches(const void* type, const char* expected) {
    char* name = api.typeName(type);
    bool equal = name != nullptr && std::strcmp(name, expected) == 0;
    if (name) api.freeMemory(name);
    return equal;
}

bool methodAddress(const void* method, void** address) {
    if (!method || !address) return false;
    std::memcpy(address, method, sizeof(*address));
    Dl_info info{};
    return *address != nullptr && dladdr(*address, &info) != 0 && info.dli_fname != nullptr
            && std::strstr(info.dli_fname, "libil2cpp.so") != nullptr;
}

bool hookMethod(const void* method, void* replacement, void** original, const char* label) {
    void* address = nullptr;
    if (!methodAddress(method, &address)) {
        LOGE("ws hook rejected method address for %s", label);
        return false;
    }
    riichi::InlineHook hook{};
    const char* err = nullptr;
    if (!riichi::InstallInlineHook(address, replacement, &hook, &err)) {
        LOGE("ws hook %s failed: %s", label, err ? err : "unknown");
        return false;
    }
    *original = hook.trampoline;
    LOGI("ws hook installed: %s @ %p", label, address);
    return true;
}

bool readArray(void* array, const std::uint8_t** data, std::size_t* size) {
    if (!array || !data || !size) return false;
    std::uintptr_t length = api.arrayLength(array);
    std::uint32_t header = api.arrayHeaderSize();
    if (length == 0 || length > 16 * 1024 * 1024 || header < 16 || header > 128) return false;
    *size = static_cast<std::size_t>(length);
    *data = reinterpret_cast<const std::uint8_t*>(array) + header;
    return true;
}

using SendFn = void (*)(void*, void*, const void*);
using BinaryFn = void (*)(void*, void*, void*, const void*);
using CloseFn = void (*)(void*, const void*);
SendFn originalSend = nullptr;
BinaryFn originalBinary = nullptr;
CloseFn originalClose = nullptr;

void hookedSend(void* socket, void* data, const void* method) {
    const std::uint8_t* bytes = nullptr;
    std::size_t size = 0;
    if (readArray(data, &bytes, &size)) DeliverSocketFrame(1, bytes, size);
    originalSend(socket, data, method);
}

void hookedBinary(void* socket, void* response, void* data, const void* method) {
    const std::uint8_t* bytes = nullptr;
    std::size_t size = 0;
    if (readArray(data, &bytes, &size)) DeliverSocketFrame(0, bytes, size);
    originalBinary(socket, response, data, method);
}

void hookedClose(void* socket, const void* method) {
    const std::uint8_t closeByte = 0;
    DeliverSocketFrame(2, &closeByte, 1);
    originalClose(socket, method);
}

bool tryInstall() {
    if (!resolve()) return false;
    void* domain = api.domainGet();
    if (!domain) return false;
    void* thread = api.threadAttach(domain);
    if (!thread) return false;
    std::size_t count = 0;
    const void** assemblies = api.assemblies(domain, &count);
    if (!assemblies || count == 0 || count > 4096) {
        if (thread) api.threadDetach(thread);
        return false;
    }
    void* image = nullptr;
    void* webSocket = nullptr;
    for (std::size_t i = 0; i < count && !webSocket; ++i) {
        if (!assemblies[i]) continue;
        void* candidate = api.assemblyImage(const_cast<void*>(assemblies[i]));
        if (!candidate) continue;
        void* klass = api.classFromName(candidate, "BestHTTP.WebSocket", "WebSocket");
        if (klass) { image = candidate; webSocket = klass; }
    }
    if (!webSocket) {
        if (thread) api.threadDetach(thread);
        return false;
    }
    (void)image;
    int messageHooks = 0;
    void* iterator = nullptr;
    while (const void* method = api.classMethods(webSocket, &iterator)) {
        const char* name = api.methodName(method);
        if (!name || !api.methodIsInstance(method)
                || !typeMatches(api.returnType(method), "System.Void")) continue;
        std::uint32_t params = api.paramCount(method);
        if (std::strcmp(name, "Send") == 0 && params == 1
                && typeMatches(api.paramType(method, 0), "System.Byte[]")) {
            if (originalSend || hookMethod(method, reinterpret_cast<void*>(hookedSend),
                           reinterpret_cast<void**>(&originalSend),
                           "BestHTTP.WebSocket.Send(byte[])")) messageHooks++;
        } else if (std::strstr(name, "<OnInternalRequestUpgraded>b__") != nullptr
                && params == 2
                && typeMatches(api.paramType(method, 0), "BestHTTP.WebSocket.WebSocketResponse")
                && typeMatches(api.paramType(method, 1), "System.Byte[]")) {
            if (originalBinary || hookMethod(method, reinterpret_cast<void*>(hookedBinary),
                           reinterpret_cast<void**>(&originalBinary),
                           "BestHTTP.WebSocket binary callback")) messageHooks++;
        } else if (std::strcmp(name, "Close") == 0 && params == 0 && !originalClose) {
            hookMethod(method, reinterpret_cast<void*>(hookedClose),
                       reinterpret_cast<void**>(&originalClose), "BestHTTP.WebSocket.Close()");
        }
    }
    if (thread) api.threadDetach(thread);
    g_capture_message_hooks.store(messageHooks, std::memory_order_release);
    if (messageHooks == 2) {
        LOGI("ws capture ready (BestHTTP send+recv)");
        return true;
    }
    LOGE("ws capture signature mismatch: installed %d/2", messageHooks);
    return false;
}

void* bootstrap(void*) {
    for (int attempt = 0; attempt < 240 && !g_capture_ready.load(); ++attempt) {
        if (tryInstall()) {
            g_capture_ready.store(true);
            break;
        }
        usleep(500000);
    }
    if (!g_capture_ready.load()) LOGE("ws capture timed out");
    return nullptr;
}

void start() {
    if (g_capture_started.exchange(true)) return;
    pthread_t thread;
    if (pthread_create(&thread, nullptr, bootstrap, nullptr) == 0) {
        pthread_detach(thread);
    }
}

}  // namespace ws_capture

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

extern "C" JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM* vm, void*) {
    g_vm = vm;
    return JNI_VERSION_1_6;
}

extern "C" JNIEXPORT jint JNICALL
Java_dev_riichistyle_inject_ModuleEntry_nativeInstall(JNIEnv* env, jclass, jstring payload) {
    if (!payload) return 4;
    if (g_vm == nullptr && env) env->GetJavaVM(&g_vm);
    BindLiveSocketCallback(env);
    ws_capture::start();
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
    std::snprintf(buf, sizeof(buf), "%s|hooks=%s|patched=%llu|ws=%s/%d",
                  ok ? "ok" : "patch-logic-failed",
                  g_hook_summary.c_str(),
                  static_cast<unsigned long long>(g_patched_chunks.load(std::memory_order_relaxed)),
                  g_capture_ready.load() ? "ready" : "pending",
                  g_capture_message_hooks.load());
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
