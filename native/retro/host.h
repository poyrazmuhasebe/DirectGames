// Runs one engine (a libretro core) in this process: files, settings, controllers, sound, picture, saves.
#pragma once
#include <android/native_window.h>
#include <string>

namespace host {
struct Start {
    std::string core, game, system, saves, name, options, driver;
    /** 0 = as the engine likes, 1 = OpenGL ES, 2 = Vulkan. */
    int draws = 0;
    int language = 0;
    int latency = 64;
    /** What is plugged in first; 0 = a plain pad. */
    unsigned pad = 0;
    void* (*open)(const char*) = nullptr;
};
/** Returns when the game is over: empty, or what went wrong. */
std::string run(const Start& s);
void stop();
/** Null takes it away; returns when nothing draws into the old one any more. */
void window(ANativeWindow* w);
/** Where the lower half of the picture goes while SPLIT is on; the first window then gets the upper one. */
void other(ANativeWindow* w);
void pad(int port, int buttons, float lx, float ly, float rx, float ry, float l2, float r2);
/** A finger on the picture, both from 0 to 1. */
void pointer(float x, float y, bool down);
void mouse(float dx, float dy, int buttons);
void key(int code, int letter, bool down);
void set(const std::string& key, const std::string& value);
enum Order { PAUSE = 1, RESUME, RESET, SPEED, SAVE, LOAD, DISC, LOOK, VOLUME, SHOT, DEVICE, CHEATS, KEEP, LATENCY, /** Only pictures that are new, for who makes others in between. */ ONCE, SPLIT };
/** Done between two pictures; [done] of `order` counts up afterwards. */
int order(int what, float number, const std::string& text);
/** 1 = done, -1 = failed, 0 = still to come. */
int outcome(int ticket);
/** The engine's settings, controllers and discs as JSON. */
std::string about();
/** What the engine wants the player to know; empty when nothing is new. */
std::string message();
void stats(float out[16]);
/** Strong in the upper, weak in the lower 16 bits. */
int rumble(int port);
}
