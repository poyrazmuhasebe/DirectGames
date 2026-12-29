// Runs an engine without the app: for trying games on a phone from a shell.
//   bench CORE GAME SYSTEM SAVES OUT SECONDS [draws=1|2] [driver=FILE] [speed=N] [size=WxH] [look=N] [state=1] [press=SECOND:BUTTON:HOLD,...] [KEY=VALUE ...]
#include "host.h"
#include <atomic>
#include <chrono>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <media/NdkImageReader.h>
#include <sstream>
#include <thread>
#include <unistd.h>
#include <vector>

int main(int n, char** a) {
    if (n < 7) return 2;
    host::Start s; s.core = a[1]; s.game = a[2]; s.system = a[3]; s.saves = a[4]; const std::string out = a[5]; const double seconds = atof(a[6]); s.name = "bench";
    float speed = 1; int w = 1280, h = 960, look = 1; bool state = false, split = false; struct Press { double at; int button; double hold; }; std::vector<Press> press;
    for (int i = 7; i < n; i++) {
        std::string x = a[i]; const size_t e = x.find('='); if (e == std::string::npos) continue; std::string k = x.substr(0, e), v = x.substr(e + 1);
        if (k == "draws") s.draws = atoi(v.c_str()); else if (k == "driver") s.driver = v; else if (k == "speed") speed = float(atof(v.c_str())); else if (k == "size") sscanf(v.c_str(), "%dx%d", &w, &h); else if (k == "look") look = atoi(v.c_str()); else if (k == "state") state = true; else if (k == "split") split = true; else if (k == "pad") s.pad = atoi(v.c_str());
        else if (k == "press") { std::stringstream r(v); std::string one; while (std::getline(r, one, ',')) { Press p{0, 0, 0.15}; sscanf(one.c_str(), "%lf:%d:%lf", &p.at, &p.button, &p.hold); press.push_back(p); } }
        else s.options += k + "\t" + v + "\n";
    }
    std::string end; std::atomic<bool> over{false};
    AImageReader* reader = nullptr; ANativeWindow* window = nullptr; std::atomic<int> pictures{0};
    AImageReader_newWithUsage(w, h, AIMAGE_FORMAT_PRIVATE, AHARDWAREBUFFER_USAGE_GPU_SAMPLED_IMAGE, 4, &reader); AImageReader_getWindow(reader, &window); ANativeWindow_acquire(window);
    std::thread eater([&] { while (!over) { AImage* i = nullptr; if (AImageReader_acquireLatestImage(reader, &i) == AMEDIA_OK) { AImage_delete(i); pictures++; } else usleep(1000); } });
    std::thread game([&] { end = host::run(s); over = true; });
    usleep(200000); host::window(window);
    const auto t0 = std::chrono::steady_clock::now(); auto now = [&] { return std::chrono::duration<double>(std::chrono::steady_clock::now() - t0).count(); };
    float st[16]; bool started = false; double from = 0; int shot = 0; double low = 1e9, sum = 0; int count = 0; double worst = 0;
    host::order(host::LOOK, float(look), ""); host::order(host::VOLUME, 0, ""); if (getenv("ONCE")) host::order(host::ONCE, 1, "");
    double nextShot = 0, nextStat = 0;
    while (!over && (!started || now() - from < seconds) && now() < seconds + 60) {
        usleep(20000); host::stats(st);
        if (!started && st[0]) { started = true; from = now(); printf("loaded in %.1f s\n", from); nextShot = seconds / 4; nextStat = 3; if (speed != 1) host::order(host::SPEED, speed, ""); }
        if (!started) continue;
        const double t = now() - from; int b = 0; for (auto& p : press) if (t >= p.at && t < p.at + p.hold) b |= 1 << p.button;
        host::pad(0, b, 0, 0, 0, 0, b >> 12 & 1, b >> 13 & 1);
        // SWEEP=from,to,step with LOADF: again and again a restart, then the state after a longer time.
        if (const char* w = getenv("SWEEP")) {
            float a = 5, z = 20, k = 1; sscanf(w, "%f,%f,%f", &a, &z, &k);
            for (float x = a; x <= z && !over; x += k) {
                host::order(host::RESET, 0, ""); usleep(useconds_t(x * 1e6));
                host::order(host::SHOT, 0, out + "-at" + std::to_string(int(x * 10)) + ".ppm"); usleep(60000);
                host::order(host::PAUSE, 0, ""); usleep(700000); host::order(host::RESUME, 0, ""); const int q = host::order(host::LOAD, 0, getenv("LOADF"));
                usleep(1500000); host::stats(st); const float was = st[3]; usleep(1000000); host::stats(st);
                printf("SWEEP %.1f: outcome %d, %.0f pictures in 1 s\n", x, host::outcome(q), st[3] - was); fflush(stdout); if (st[3] == was) { printf("HANGS\n"); fflush(stdout); if (getenv("STAY")) sleep(600); _exit(4); }
            }
            break;
        }
        // LOADF=file LOADT=seconds: a saved state from elsewhere, and whether the game goes on after it.
        static const char* const from2 = getenv("LOADF"); static int asked = 0; static float had = 0; static double when = 0;
        if (from2 && !asked && t >= atof(getenv("LOADT") ? getenv("LOADT") : "5")) { if (getenv("LOADP")) { host::order(host::PAUSE, 0, ""); usleep(1000000); host::order(host::RESUME, 0, ""); } asked = host::order(host::LOAD, 0, from2); when = t; had = st[3]; }
        if (when && t > when + 4) { printf("AFTER LOAD: outcome %d, %.0f pictures in 4 s\n", host::outcome(asked), st[3] - had); when = 0; }
        if (t > nextStat) { nextStat += 1; low = std::min<double>(low, st[1]); worst = std::max<double>(worst, st[2]); sum += st[1]; count++; }
        if (t > nextShot && shot < 4) { nextShot += seconds / 4 - 0.3; host::order(host::SHOT, 0, out + "-" + std::to_string(++shot) + ".ppm"); }
        for (std::string m = host::message(); !m.empty(); m = host::message()) printf("message: %s\n", m.c_str());
    }
    if (state && !over) { int k = host::order(host::SAVE, 0, out + ".state"); for (int i = 0; i < 200 && !host::outcome(k); i++) usleep(20000); int r = host::outcome(k), l = 0; if (r == 1) { int q = host::order(host::LOAD, 0, out + ".state"); for (int i = 0; i < 200 && !host::outcome(q); i++) usleep(20000); l = host::outcome(q); } printf("state: saved %d loaded %d\n", r, l); usleep(300000); }
    host::stats(st);
    printf("RESULT %s fps avg %.1f low %.1f of %.2f, worst %.0f ms, busy %.0f %%, %.0fx%.0f shape %.3f, draws %.0f, frames %.0f, shown %d, silent %.0f, sound %.0f\n", over ? "ENDED" : "ok", count ? sum / count : 0, count ? low : 0, st[7], worst, st[9], st[4], st[5], st[6], st[10], st[3], pictures.load(), st[11], st[14]);
    if (FILE* f = fopen((out + ".json").c_str(), "w")) { fputs(host::about().c_str(), f); fclose(f); }
    fflush(stdout);
    if (!over) { host::window(nullptr); host::stop(); for (int i = 0; i < 300 && !over; i++) usleep(20000); }
    printf("end: %s%s\n", over ? "clean" : "HANGS", end.empty() ? "" : (" (" + end + ")").c_str()); fflush(stdout);
    _exit(over ? 0 : 3);
}
