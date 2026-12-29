// The host's door to the app (com.directgames.retro.Retro).
#include "host.h"
#include <android/native_window_jni.h>
#include <dlfcn.h>
#include <jni.h>
#include <string>

extern void logTo(const char* file);

namespace {
std::string text(JNIEnv* e, jstring s) { if (!s) return ""; const char* c = e->GetStringUTFChars(s, nullptr); std::string r = c ? c : ""; if (c) e->ReleaseStringUTFChars(s, c); return r; }
// Engines hand out names in whatever writing they have; Java takes only proper UTF-8.
jstring proper(JNIEnv* e, const std::string& s) {
    std::u16string o; const auto* p = reinterpret_cast<const unsigned char*>(s.data()); const auto* end = p + s.size();
    while (p < end) {
        unsigned c = *p++; int more = c < 0x80 ? 0 : c >= 0xf0 && c < 0xf8 ? 3 : c >= 0xe0 ? 2 : c >= 0xc2 ? 1 : -1;
        if (more < 0) { o += u'?'; continue; }
        if (more) c &= 0x3f >> more; bool ok = true;
        for (int i = 0; i < more; i++) { if (p >= end || (*p & 0xc0) != 0x80) { ok = false; break; } c = c << 6 | (*p++ & 0x3f); }
        if (!ok || c > 0x10ffff) { o += u'?'; continue; }
        if (c > 0xffff) { c -= 0x10000; o += static_cast<char16_t>(0xd800 + (c >> 10)); o += static_cast<char16_t>(0xdc00 + (c & 0x3ff)); } else o += static_cast<char16_t>(c);
    }
    return e->NewString(reinterpret_cast<const jchar*>(o.data()), static_cast<jsize>(o.size()));
}
void* openDriver(const char* path) {
    // libdgextra opens a driver file inside an app, which Android allows only for its own libraries.
    static auto f = reinterpret_cast<void* (*)(const char*)>(dlsym(dlopen("libdgextra.so", RTLD_NOW), "dg_open_driver"));
    return f ? f(path) : nullptr;
}
}
#define DOOR(ret, name) extern "C" JNIEXPORT ret JNICALL Java_com_directgames_retro_Retro_##name

DOOR(jstring, run)(JNIEnv* e, jclass, jstring core, jstring game, jstring system, jstring saves, jstring name, jstring options, jstring driver, jint draws, jint language, jint latency, jint pad) {
    host::Start s; s.core = text(e, core); s.game = text(e, game); s.system = text(e, system); s.saves = text(e, saves); s.name = text(e, name); s.options = text(e, options); s.driver = text(e, driver);
    s.draws = draws; s.language = language; s.latency = latency; s.pad = unsigned(pad); s.open = openDriver;
    const std::string why = host::run(s);
    return why.empty() ? nullptr : proper(e, why);
}
DOOR(void, stop)(JNIEnv*, jclass) { host::stop(); }
DOOR(void, surface)(JNIEnv* e, jclass, jobject s) { host::window(s ? ANativeWindow_fromSurface(e, s) : nullptr); }
DOOR(void, other)(JNIEnv* e, jclass, jobject s) { host::other(s ? ANativeWindow_fromSurface(e, s) : nullptr); }
DOOR(void, pad)(JNIEnv*, jclass, jint p, jint b, jfloat a, jfloat c, jfloat d, jfloat f, jfloat l, jfloat r) { host::pad(p, b, a, c, d, f, l, r); }
DOOR(void, pointer)(JNIEnv*, jclass, jfloat x, jfloat y, jboolean d) { host::pointer(x, y, d); }
DOOR(void, mouse)(JNIEnv*, jclass, jfloat x, jfloat y, jint b) { host::mouse(x, y, b); }
DOOR(void, key)(JNIEnv*, jclass, jint c, jint l, jboolean d) { host::key(c, l, d); }
DOOR(void, set)(JNIEnv* e, jclass, jstring k, jstring v) { host::set(text(e, k), text(e, v)); }
DOOR(jint, order)(JNIEnv* e, jclass, jint w, jfloat n, jstring t) { return host::order(w, n, text(e, t)); }
DOOR(jint, outcome)(JNIEnv*, jclass, jint t) { return host::outcome(t); }
DOOR(jstring, about)(JNIEnv* e, jclass) { return proper(e, host::about()); }
DOOR(jstring, message)(JNIEnv* e, jclass) { const std::string m = host::message(); return m.empty() ? nullptr : proper(e, m); }
DOOR(void, stats)(JNIEnv* e, jclass, jfloatArray o) { float v[16]; host::stats(v); e->SetFloatArrayRegion(o, 0, 16, v); }
DOOR(jint, rumble)(JNIEnv*, jclass, jint p) { return host::rumble(p); }
DOOR(void, log)(JNIEnv* e, jclass, jstring f) { logTo(text(e, f).c_str()); }
