// The picture. Whatever an engine draws with ends as a texture here and goes onto the window in one step, turned
// and with the look the user has chosen. Engines that draw with OpenGL have a context of their own.
#pragma once
#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <GLES3/gl32.h>
#include <GLES2/gl2ext.h>
#include <android/hardware_buffer.h>
#include <android/native_window.h>
#include <string>
#include <unistd.h>
#include <algorithm>
#include <vector>
#include <cstdio>
#include <cstring>
#include <cmath>
#include "log.h"

static const char* const VERTEX = R"(#version 300 es
uniform vec4 part; uniform int turn; uniform vec4 box;
out highp vec2 at;
void main() {
    vec2 p = vec2(float((gl_VertexID << 1) & 2), float(gl_VertexID & 2));
    vec2 q = p;
    if (turn == 1) q = vec2(p.y, 1.0 - p.x); else if (turn == 2) q = 1.0 - p; else if (turn == 3) q = vec2(1.0 - p.y, p.x);
    at = part.xy + q * part.zw;
    gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0);
})";

// Looks: 0 sharp pixels with soft edges, 1 smooth, 2 plain pixels, 3 tube, 4 handheld display, 5 old TV cable.
static const char* const FRAGMENT = R"(#version 300 es
precision highp float; precision highp int;
uniform sampler2D picture; uniform int look; uniform vec2 size; uniform vec2 shown; uniform vec4 part;
in highp vec2 at; out vec4 colour;
vec3 px(vec2 uv) { return texture(picture, uv).rgb; }
vec2 edges(vec2 uv) {
    // Pixels stay square and even at any size: only the last bit between two of them is mixed.
    vec2 whole = vec2(textureSize(picture, 0)); vec2 t = uv * whole; vec2 k = max(floor(shown / size), 1.0);
    vec2 f = fract(t) - 0.5; vec2 r = 0.5 - 0.5 / k;
    return (floor(t) + 0.5 + clamp((f - clamp(f, -r, r)) * k, -0.5, 0.5)) / whole;
}
void main() {
    vec2 whole = vec2(textureSize(picture, 0));
    vec3 c;
    // Lines and points as wide as the console's own, also when the engine draws finer than that.
    bool fine = shown.y / size.y < 3.0; vec2 grid = fine ? size / size.y * floor(shown.y / 4.0) : size;
    if (look == 0) c = px(edges(at));
    else if (look == 2) c = texelFetch(picture, ivec2(clamp(at * whole, vec2(0.0), whole - 1.0)), 0).rgb;
    else if (look == 3) {
        vec2 q = (at - part.xy) / part.zw * 2.0 - 1.0; vec2 bent = q * (1.0 + q.yx * q.yx * vec2(0.018, 0.026));
        if (any(greaterThan(abs(bent), vec2(1.0)))) { colour = vec4(0.0, 0.0, 0.0, 1.0); return; }
        vec2 uv = part.xy + (bent * 0.5 + 0.5) * part.zw; vec2 t = uv * whole;
        float line = fine ? fract((bent.y * 0.5 + 0.5) * grid.y) - 0.5 : fract(t.y) - 0.5; vec2 mid = fine ? uv : vec2(uv.x, (floor(t.y) + 0.5) / whole.y); vec2 one = vec2(0.45 / whole.x, 0.0);
        c = px(mid) * 0.6 + px(mid - one) * 0.2 + px(mid + one) * 0.2; c = c * c;
        float light = dot(c, vec3(0.3, 0.6, 0.1)); float lines = clamp(shown.y / grid.y / 3.0, 0.0, 1.0);
        c *= mix(1.0, exp(-line * line * mix(16.0, 6.0, light)) * 1.35, lines);
        float x = mod(gl_FragCoord.x, 3.0); vec3 mask = x < 1.0 ? vec3(1.12, 0.92, 0.92) : x < 2.0 ? vec3(0.92, 1.12, 0.92) : vec3(0.92, 0.92, 1.12);
        c = sqrt(clamp(c * mix(vec3(1.0), mask, lines) * 1.08, 0.0, 1.0)); c *= 1.0 - 0.14 * dot(q, q) * 0.5;
    } else if (look == 4) {
        c = px(edges(at)); vec2 f = abs(fract(fine ? (at - part.xy) / part.zw * grid : at * whole) - 0.5); float k = clamp(min(shown.x / grid.x, shown.y / grid.y) / 4.0, 0.0, 1.0);
        c *= 1.0 - 0.28 * k * smoothstep(0.38, 0.5, max(f.x, f.y));
    } else if (look == 5) {
        vec2 one = vec2(1.0 / whole.x, 0.0); vec3 a = px(at); vec3 wide = (px(at - one * 1.5) + px(at + one * 1.5) + px(at - one * 0.6) + px(at + one * 0.6)) * 0.25;
        float y = dot(mix(a, wide, 0.35), vec3(0.299, 0.587, 0.114)); vec3 h = wide - dot(wide, vec3(0.299, 0.587, 0.114)); c = y + h;
        c *= 0.94 + 0.06 * cos(6.2832 * (fine ? (at.y - part.y) / part.w * grid.y : at.y * whole.y));
    } else c = px(at);
    colour = vec4(c, 1.0);
})";

// Marks the points that are not as before.
static const char* const CHANGED = R"(#version 300 es
precision highp float; precision highp int;
uniform sampler2D now, before; out vec4 colour;
void main() {
    ivec2 p = ivec2(gl_FragCoord.xy);
    if (all(lessThan(abs(texelFetch(now, p, 0).rgb - texelFetch(before, p, 0).rgb), vec3(0.012)))) discard;
    colour = vec4(1.0);
})";

class Gl {
    EGLDisplay display = EGL_NO_DISPLAY;
    EGLConfig config = nullptr;
    EGLContext own = EGL_NO_CONTEXT, theirs = EGL_NO_CONTEXT;
    EGLSurface tiny = EGL_NO_SURFACE, theirTiny = EGL_NO_SURFACE, window = EGL_NO_SURFACE, other = EGL_NO_SURFACE;
    GLuint program = 0, vao = 0, soft = 0, softFrame = 0;
    GLint uPart = 0, uTurn = 0, uLook = 0, uSize = 0, uShown = 0;
    int softW = 0, softH = 0; GLenum softKind = 0;
    GLuint compare = 0, last = 0, mark = 0, lastFrame = 0, markFrame = 0, asked = 0; int lastW = 0, lastH = 0;
    PFNEGLGETNATIVECLIENTBUFFERANDROIDPROC clientBuffer = nullptr;
    PFNEGLCREATEIMAGEKHRPROC createImage = nullptr;
    PFNEGLDESTROYIMAGEKHRPROC destroyImage = nullptr;
    PFNGLEGLIMAGETARGETTEXTURE2DOESPROC intoTexture = nullptr;
    PFNEGLCREATESYNCKHRPROC createSync = nullptr;
    PFNEGLDESTROYSYNCKHRPROC destroySync = nullptr;
    PFNEGLWAITSYNCKHRPROC waitSync = nullptr;

    static GLuint shader(GLenum kind, const char* text) {
        GLuint s = glCreateShader(kind); glShaderSource(s, 1, &text, nullptr); glCompileShader(s);
        GLint ok = 0; glGetShaderiv(s, GL_COMPILE_STATUS, &ok);
        if (!ok) { char e[2000]; glGetShaderInfoLog(s, sizeof e, nullptr, e); say("shader: %s", e); }
        return s;
    }

    GLuint tinyPicture = 0, tinyFrame = 0;

public:
    // The engine's own frame buffer.
    GLuint frame = 0, colour = 0, depth = 0;
    int frameW = 0, frameH = 0;
    int winW = 0, winH = 0, otherW = 0, otherH = 0;
    bool ready() const { return own != EGL_NO_CONTEXT; }
    bool shows() const { return window != EGL_NO_SURFACE; }
    /** The second window: a console with two screens on a device with two. */
    bool showsOther() const { return other != EGL_NO_SURFACE; }

    bool start() {
        display = eglGetDisplay(EGL_DEFAULT_DISPLAY);
        if (!eglInitialize(display, nullptr, nullptr)) return false;
        const EGLint want[] = {EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT_KHR, EGL_SURFACE_TYPE, EGL_WINDOW_BIT | EGL_PBUFFER_BIT, EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 8, EGL_NONE};
        EGLint n = 0;
        if (!eglChooseConfig(display, want, &config, 1, &n) || n < 1) return false;
        own = context(EGL_NO_CONTEXT);
        const EGLint small[] = {EGL_WIDTH, 16, EGL_HEIGHT, 16, EGL_NONE};
        tiny = eglCreatePbufferSurface(display, config, small);
        theirTiny = eglCreatePbufferSurface(display, config, small);
        if (own == EGL_NO_CONTEXT || !eglMakeCurrent(display, tiny, tiny, own)) return false;
        clientBuffer = reinterpret_cast<PFNEGLGETNATIVECLIENTBUFFERANDROIDPROC>(eglGetProcAddress("eglGetNativeClientBufferANDROID"));
        createImage = reinterpret_cast<PFNEGLCREATEIMAGEKHRPROC>(eglGetProcAddress("eglCreateImageKHR"));
        destroyImage = reinterpret_cast<PFNEGLDESTROYIMAGEKHRPROC>(eglGetProcAddress("eglDestroyImageKHR"));
        intoTexture = reinterpret_cast<PFNGLEGLIMAGETARGETTEXTURE2DOESPROC>(eglGetProcAddress("glEGLImageTargetTexture2DOES"));
        createSync = reinterpret_cast<PFNEGLCREATESYNCKHRPROC>(eglGetProcAddress("eglCreateSyncKHR"));
        destroySync = reinterpret_cast<PFNEGLDESTROYSYNCKHRPROC>(eglGetProcAddress("eglDestroySyncKHR"));
        waitSync = reinterpret_cast<PFNEGLWAITSYNCKHRPROC>(eglGetProcAddress("eglWaitSyncKHR"));
        program = glCreateProgram();
        glAttachShader(program, shader(GL_VERTEX_SHADER, VERTEX)); glAttachShader(program, shader(GL_FRAGMENT_SHADER, FRAGMENT));
        glLinkProgram(program); glUseProgram(program);
        uPart = glGetUniformLocation(program, "part"); uTurn = glGetUniformLocation(program, "turn"); uLook = glGetUniformLocation(program, "look");
        uSize = glGetUniformLocation(program, "size"); uShown = glGetUniformLocation(program, "shown");
        glGenVertexArrays(1, &vao); glBindVertexArray(vao);
        glGenTextures(1, &soft);
        say("picture: %s, %s", reinterpret_cast<const char*>(glGetString(GL_RENDERER)), reinterpret_cast<const char*>(glGetString(GL_VERSION)));
        return true;
    }

    EGLContext context(EGLContext share, int major = 3, int minor = 2) {
        for (int m = minor; m >= 0; m--) {
            const EGLint a[] = {EGL_CONTEXT_MAJOR_VERSION_KHR, major, EGL_CONTEXT_MINOR_VERSION_KHR, m, EGL_NONE};
            EGLContext c = eglCreateContext(display, config, share, a);
            if (c != EGL_NO_CONTEXT) return c;
        }
        return EGL_NO_CONTEXT;
    }

    void mine() { eglMakeCurrent(display, window != EGL_NO_SURFACE ? window : tiny, window != EGL_NO_SURFACE ? window : tiny, own); }
    void engines() { if (theirs != EGL_NO_CONTEXT) eglMakeCurrent(display, theirTiny, theirTiny, theirs); }

    /** The engine draws with OpenGL ES. */
    bool lend(int w, int h, bool depthToo, bool stencil) {
        if (theirs == EGL_NO_CONTEXT) theirs = context(own);
        if (theirs == EGL_NO_CONTEXT) return false;
        engines();
        size(w, h, depthToo, stencil);
        return glGetError() == GL_NO_ERROR;
    }
    void size(int w, int h, bool depthToo, bool stencil) {
        if (w <= frameW && h <= frameH && frame) return;
        frameW = std::max(w, frameW); frameH = std::max(h, frameH);
        GLint was = 0, wasT = 0, wasR = 0; glGetIntegerv(GL_FRAMEBUFFER_BINDING, &was); glGetIntegerv(GL_TEXTURE_BINDING_2D, &wasT); glGetIntegerv(GL_RENDERBUFFER_BINDING, &wasR);
        if (!frame) glGenFramebuffers(1, &frame);
        if (colour) glDeleteTextures(1, &colour);
        glGenTextures(1, &colour);
        glBindTexture(GL_TEXTURE_2D, colour); glTexStorage2D(GL_TEXTURE_2D, 1, GL_RGBA8, frameW, frameH);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        glBindFramebuffer(GL_FRAMEBUFFER, frame); glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, colour, 0);
        if (depthToo) {
            if (!depth) glGenRenderbuffers(1, &depth);
            glBindRenderbuffer(GL_RENDERBUFFER, depth); glRenderbufferStorage(GL_RENDERBUFFER, stencil ? GL_DEPTH24_STENCIL8 : GL_DEPTH_COMPONENT24, frameW, frameH);
            glFramebufferRenderbuffer(GL_FRAMEBUFFER, stencil ? GL_DEPTH_STENCIL_ATTACHMENT : GL_DEPTH_ATTACHMENT, GL_RENDERBUFFER, depth);
        }
        if (glCheckFramebufferStatus(GL_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE) say("frame buffer %dx%d is not whole", frameW, frameH);
        glClearColor(0, 0, 0, 1); glClear(GL_COLOR_BUFFER_BIT);
        glBindTexture(GL_TEXTURE_2D, wasT); glBindRenderbuffer(GL_RENDERBUFFER, wasR); glBindFramebuffer(GL_FRAMEBUFFER, was);
        say("frame buffer %dx%d", frameW, frameH);
    }

    void show(ANativeWindow* w) {
        eglMakeCurrent(display, tiny, tiny, own);
        if (window != EGL_NO_SURFACE) { eglDestroySurface(display, window); window = EGL_NO_SURFACE; }
        if (!w) return;
        window = eglCreateWindowSurface(display, config, w, nullptr);
        if (window == EGL_NO_SURFACE) { say("window: %x", eglGetError()); return; }
        EGLint a = 0, b = 0; eglQuerySurface(display, window, EGL_WIDTH, &a); eglQuerySurface(display, window, EGL_HEIGHT, &b); winW = a; winH = b;
        mine();
    }
    void showOther(ANativeWindow* w) {
        eglMakeCurrent(display, tiny, tiny, own);
        if (other != EGL_NO_SURFACE) { eglDestroySurface(display, other); other = EGL_NO_SURFACE; }
        if (w) {
            other = eglCreateWindowSurface(display, config, w, nullptr);
            if (other == EGL_NO_SURFACE) say("second window: %x", eglGetError());
            else {
                EGLint a = 0, b = 0; eglQuerySurface(display, other, EGL_WIDTH, &a); eglQuerySurface(display, other, EGL_HEIGHT, &b); otherW = a; otherH = b;
                // Only the first window keeps the time; waiting for two displays would halve it.
                eglMakeCurrent(display, other, other, own); eglSwapInterval(display, 0);
            }
        }
        mine();
    }
    void mineOther() { eglMakeCurrent(display, other, other, own); }
    bool swapOther() { return other != EGL_NO_SURFACE && eglSwapBuffers(display, other); }
    void interval(int n) { if (window != EGL_NO_SURFACE) eglSwapInterval(display, n); }

    /** A picture from the processor. [kind]: 0 = 1555, 1 = 8888, 2 = 565. */
    GLuint upload(const void* data, int w, int h, size_t pitch, int kind) {
        glBindTexture(GL_TEXTURE_2D, soft);
        const GLenum want = kind == 1 ? GL_RGBA8 : GL_RGB565;
        if (w != softW || h != softH || want != softKind) {
            glDeleteTextures(1, &soft); glGenTextures(1, &soft); glBindTexture(GL_TEXTURE_2D, soft);
            glTexStorage2D(GL_TEXTURE_2D, 1, want, w, h); softW = w; softH = h; softKind = want;
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
            if (kind == 1) { glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_SWIZZLE_R, GL_BLUE); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_SWIZZLE_B, GL_RED); }
        }
        const int size = kind == 1 ? 4 : 2;
        std::vector<uint16_t> made;
        if (kind == 0) {
            made.resize(static_cast<size_t>(w) * h);
            for (int y = 0; y < h; y++) { auto s = reinterpret_cast<const uint16_t*>(static_cast<const char*>(data) + y * pitch); for (int x = 0; x < w; x++) { const uint16_t p = s[x]; made[y * w + x] = static_cast<uint16_t>((p & 0x7fe0) << 1 | (p >> 4 & 0x20) | (p & 0x1f)); } }
            data = made.data(); pitch = w * 2;
        }
        glPixelStorei(GL_UNPACK_ALIGNMENT, size); glPixelStorei(GL_UNPACK_ROW_LENGTH, static_cast<GLint>(pitch / size));
        glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, w, h, kind == 1 ? GL_RGBA : GL_RGB, kind == 1 ? GL_UNSIGNED_BYTE : GL_UNSIGNED_SHORT_5_6_5, data);
        glPixelStorei(GL_UNPACK_ROW_LENGTH, 0);
        return soft;
    }

    struct Shared { EGLImageKHR image = EGL_NO_IMAGE_KHR; GLuint texture = 0; GLsync used = nullptr; };
    Shared import(AHardwareBuffer* b) {
        Shared s; const EGLint a[] = {EGL_IMAGE_PRESERVED_KHR, EGL_TRUE, EGL_NONE};
        s.image = createImage(display, EGL_NO_CONTEXT, EGL_NATIVE_BUFFER_ANDROID, clientBuffer(b), a);
        glGenTextures(1, &s.texture); glBindTexture(GL_TEXTURE_2D, s.texture); intoTexture(GL_TEXTURE_2D, s.image);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        return s;
    }
    void drop(Shared& s) { if (s.used) glDeleteSync(s.used); if (s.texture) glDeleteTextures(1, &s.texture); if (s.image != EGL_NO_IMAGE_KHR) destroyImage(display, s.image); s = {}; }
    /** The graphics chip waits for [fence]; the processor does not. */
    void after(int fence) {
        if (fence < 0) return;
        const EGLint a[] = {EGL_SYNC_NATIVE_FENCE_FD_ANDROID, fence, EGL_NONE};
        EGLSyncKHR s = createSync(display, EGL_SYNC_NATIVE_FENCE_ANDROID, a);
        if (s == EGL_NO_SYNC_KHR) { close(fence); return; }
        waitSync(display, s, 0); destroySync(display, s);
    }

    /** Draws [w] x [h] of [t], which is [tw] x [th], onto what is bound; [half]: only its upper (1) or lower (2) half. */
    void draw(GLuint t, int w, int h, int tw, int th, bool upsideDown, int turn, int look, int toW, int toH, int half = 0) {
        glDisable(GL_BLEND); glDisable(GL_SCISSOR_TEST); glDisable(GL_DEPTH_TEST); glDisable(GL_CULL_FACE);
        glViewport(0, 0, toW, toH);
        glUseProgram(program); glBindVertexArray(vao); glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, t);
        const float a = float(w) / tw, b = float(h) / th;
        // Windows count from below, pictures from above.
        const float from = half == 2 ? 0.5f : 0.f, to = half == 1 ? 0.5f : 1.f;
        if (upsideDown) glUniform4f(uPart, 0, (1 - to) * b, a, (to - from) * b); else glUniform4f(uPart, 0, to * b, a, (from - to) * b);
        if (half) h /= 2;
        glUniform1i(uTurn, turn); glUniform1i(uLook, look);
        glUniform2f(uSize, turn & 1 ? h : w, turn & 1 ? w : h); glUniform2f(uShown, toW, toH);
        glDrawArrays(GL_TRIANGLES, 0, 3);
    }
    /** Whether the picture differs from the last one asked about. Consoles show most games' pictures two or three times. */
    bool fresh(GLuint t, int w, int h, int tw, int th) {
        if (!compare) {
            compare = glCreateProgram(); glAttachShader(compare, shader(GL_VERTEX_SHADER, VERTEX)); glAttachShader(compare, shader(GL_FRAGMENT_SHADER, CHANGED)); glLinkProgram(compare);
            glUseProgram(compare); glUniform1i(glGetUniformLocation(compare, "now"), 0); glUniform1i(glGetUniformLocation(compare, "before"), 1);
            glGenQueries(1, &asked); glGenFramebuffers(1, &lastFrame); glGenFramebuffers(1, &markFrame);
        }
        bool is = true;
        if (w == lastW && h == lastH) {
            glBindFramebuffer(GL_FRAMEBUFFER, markFrame); glDisable(GL_BLEND); glDisable(GL_SCISSOR_TEST); glDisable(GL_DEPTH_TEST); glDisable(GL_CULL_FACE); glViewport(0, 0, w, h);
            glUseProgram(compare); glBindVertexArray(vao); glActiveTexture(GL_TEXTURE1); glBindTexture(GL_TEXTURE_2D, last); glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, t);
            glBeginQuery(GL_ANY_SAMPLES_PASSED, asked); glDrawArrays(GL_TRIANGLES, 0, 3); glEndQuery(GL_ANY_SAMPLES_PASSED);
            GLuint any = 1; glGetQueryObjectuiv(asked, GL_QUERY_RESULT, &any); is = any != 0;
        } else {
            GLuint* const both[] = {&last, &mark}; const GLuint frames[] = {lastFrame, markFrame};
            for (int i = 0; i < 2; i++) {
                if (*both[i]) glDeleteTextures(1, both[i]);
                glGenTextures(1, both[i]); glBindTexture(GL_TEXTURE_2D, *both[i]); glTexStorage2D(GL_TEXTURE_2D, 1, i ? GL_R8 : GL_RGBA8, w, h);
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST); glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
                glBindFramebuffer(GL_FRAMEBUFFER, frames[i]); glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, *both[i], 0);
            }
            lastW = w; lastH = h;
        }
        if (is) { glBindFramebuffer(GL_FRAMEBUFFER, lastFrame); draw(t, w, h, tw, th, true, 0, 2, w, h); }
        glBindFramebuffer(GL_FRAMEBUFFER, 0);
        return is;
    }
    void forget() { lastW = lastH = 0; }
    bool swap() { return window != EGL_NO_SURFACE && eglSwapBuffers(display, window); }
    void bindWindow() { glBindFramebuffer(GL_FRAMEBUFFER, 0); }

    /** How light the picture is on average (0 to 255), and how much of it is not black (percent): for the log of a game that stays black. */
    std::pair<int, int> light(GLuint t, int w, int h, int tw, int th) {
        constexpr int A = 64, B = 36;
        if (!tinyFrame) {
            glGenTextures(1, &tinyPicture); glBindTexture(GL_TEXTURE_2D, tinyPicture); glTexStorage2D(GL_TEXTURE_2D, 1, GL_RGBA8, A, B);
            glGenFramebuffers(1, &tinyFrame); glBindFramebuffer(GL_FRAMEBUFFER, tinyFrame); glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, tinyPicture, 0);
        }
        glBindFramebuffer(GL_FRAMEBUFFER, tinyFrame); draw(t, w, h, tw, th, true, 0, 0, A, B);
        uint8_t px[A * B * 4]; glPixelStorei(GL_PACK_ALIGNMENT, 4); glReadPixels(0, 0, A, B, GL_RGBA, GL_UNSIGNED_BYTE, px); glBindFramebuffer(GL_FRAMEBUFFER, 0);
        long sum = 0; int seen = 0;
        for (int i = 0; i < A * B; i++) { const int l = std::max({px[i * 4], px[i * 4 + 1], px[i * 4 + 2]}); sum += l; seen += l > 12; }
        return {int(sum / (A * B)), seen * 100 / (A * B)};
    }

    /** The picture as a file (PPM), for saved states and for tests. */
    bool shot(GLuint t, int w, int h, int tw, int th, bool upsideDown, int turn, const char* file) {
        const int a = turn & 1 ? h : w, b = turn & 1 ? w : h; const float k = std::min(1.f, 640.f / std::max(a, 1)); const int ow = std::max(1, int(a * k)), oh = std::max(1, int(b * k));
        GLuint tex, f; glGenTextures(1, &tex); glBindTexture(GL_TEXTURE_2D, tex); glTexStorage2D(GL_TEXTURE_2D, 1, GL_RGBA8, ow, oh);
        glGenFramebuffers(1, &f); glBindFramebuffer(GL_FRAMEBUFFER, f); glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, tex, 0);
        draw(t, w, h, tw, th, upsideDown, turn, 1, ow, oh);
        std::vector<uint8_t> px(size_t(ow) * oh * 4), row(size_t(ow) * 3);
        glPixelStorei(GL_PACK_ALIGNMENT, 4); glReadPixels(0, 0, ow, oh, GL_RGBA, GL_UNSIGNED_BYTE, px.data());
        glBindFramebuffer(GL_FRAMEBUFFER, 0); glDeleteFramebuffers(1, &f); glDeleteTextures(1, &tex);
        FILE* o = fopen(file, "wb"); if (!o) return false;
        fprintf(o, "P6\n%d %d\n255\n", ow, oh);
        for (int y = oh - 1; y >= 0; y--) { for (int x = 0; x < ow; x++) memcpy(&row[x * 3], &px[(size_t(y) * ow + x) * 4], 3); fwrite(row.data(), 1, row.size(), o); }
        return fclose(o) == 0;
    }

    void stop() {
        if (display == EGL_NO_DISPLAY) return;
        eglMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
        for (EGLSurface* s : {&window, &other, &tiny, &theirTiny}) if (*s != EGL_NO_SURFACE) { eglDestroySurface(display, *s); *s = EGL_NO_SURFACE; }
        for (EGLContext* c : {&theirs, &own}) if (*c != EGL_NO_CONTEXT) { eglDestroyContext(display, *c); *c = EGL_NO_CONTEXT; }
    }
};
