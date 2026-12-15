#include "../src/patch_core.h"
#include <cassert>
#include <fstream>
#include <iostream>
#include <sstream>

int main() {
    const std::string payload = "\xEF\xBB\xBF-- [AkagiPlus LocalCosmetics]\nlocal A={}\nreturn A";

    // 1. Bare `return` at EOF (upstream `re.search(r'\breturn\s*$', source)` shape)
    const std::string http_bare =
        "local this = {}\n"
        "function this.MjGamePost(url, data, cb, params)\n"
        "    return url\n"
        "end\n"
        "return\n";
    std::string out_bare = riichi::PatchScript(http_bare, payload);
    assert(out_bare.find("__ap.install(this)") != std::string::npos);
    assert(out_bare.find("[AkagiPlus LocalCosmetics]") != std::string::npos);
    assert(out_bare.find("\xEF\xBB\xBF") == std::string::npos);  // BOM stripped
    assert(out_bare.rfind("return\n") > out_bare.find("__ap.install(this)"));
    assert(riichi::PatchScript(out_bare, payload) == out_bare);

    // 2. `return M` at EOF (table-returning module shape)
    const std::string http_table =
        "local M={}\nlocal this=M\n"
        "function this.MjGamePost(url,data,cb)\n  return url\nend\n"
        "return M\n";
    std::string out_table = riichi::PatchScript(http_table, payload);
    assert(out_table.find("__ap.install(this)") != std::string::npos);
    assert(out_table.rfind("return M") > out_table.find("__ap.install(this)"));
    assert(riichi::PatchScript(out_table, payload) == out_table);

    // 3. Broadcast / OnRecvMsg ingress module
    const std::string broadcast =
        "local function OnRecvMsg(wpacket)\n"
        "    local data = Json.decode(bodyStr)\n"
        "    Dispatch(data)\n"
        "end\n"
        "local function BroadcastHandle(data)\n"
        "end\n";
    std::string b = riichi::PatchScript(broadcast, payload);
    assert(b.find("AkagiPlusLocalCosmetics.onMessage,data") != std::string::npos);
    assert(b.find("data = Json.decode(bodyStr)\n            if AkagiPlus") != std::string::npos);
    assert(riichi::PatchScript(b, payload) == b);

    // 4. Two decode lines must be rejected untouched (ambiguous ingress).
    const std::string ambiguous =
        "local function BroadcastHandle(data)\n"
        "  data = Json.decode(bodyStr)\n  data = Json.decode(bodyStr)\nend\n";
    assert(riichi::PatchScript(ambiguous, payload) == ambiguous);

    // 5. Lua bytecode must never be modified.
    const std::string bytecode("\x1bLuaQ\x00\x01\x04\x08function this.MjGamePost(\nreturn\n", 44);
    assert(riichi::ClassifyScript(bytecode) == riichi::PatchKind::kNone);
    assert(riichi::PatchScript(bytecode, payload) == bytecode);

    // 6. Unrelated scripts stay byte-identical.
    const std::string other = "return { hello = 1 }\n";
    assert(riichi::PatchScript(other, payload) == other);

    // 7. Game state Update gets the per-frame tick hook once.
    const std::string update =
        "function M:Update()\n"
        "    if self.isStopUpdate then return end\n"
        "    self:UpdateComponents()\n"
        "end\n"
        "return M\n";
    std::string ticked = riichi::PatchScript(update, payload);
    assert(ticked.find("AkagiPlusLocalCosmetics.autoTick") != std::string::npos);
    assert(ticked.find("self:UpdateComponents()") != std::string::npos);
    assert(riichi::PatchScript(ticked, payload) == ticked);
    const std::string updateWithReturn = "local M = {}\n" + update;
    std::string tickedReturn = riichi::PatchScript(updateWithReturn, payload);
    assert(tickedReturn.find("AkagiPlusLocalCosmetics.autoTick") != std::string::npos);

    std::cout << "patch core tests passed\n";
    return 0;
}
