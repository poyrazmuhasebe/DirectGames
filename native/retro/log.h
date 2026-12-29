#pragma once
// Messages of the host and of the engines, for the game's log.
void say(const char* format, ...) __attribute__((format(printf, 1, 2)));
