#pragma once
#include <windows.h>
#include <mutex>
#include <cstring>
#include "protocol.h"

// Only the Windows user can grant control. Serialize revocation with incoming
// packets so a late drag cannot leave a mouse button down on disconnect.
class PcInput {
    std::mutex mutex;
    bool enabled = false;
    BYTE held = 0;

    static INPUT key(WORD code, bool up, bool unicode = false) {
        INPUT i{};
        i.type = INPUT_KEYBOARD;
        if (unicode) {
            i.ki.wScan = code;
            i.ki.dwFlags = KEYEVENTF_UNICODE;
        } else {
            i.ki.wVk = code;
            if ((code >= VK_PRIOR && code <= VK_DELETE) || code == VK_LWIN)
                i.ki.dwFlags = KEYEVENTF_EXTENDEDKEY;
        }
        if (up) i.ki.dwFlags |= KEYEVENTF_KEYUP;
        return i;
    }

    static void chord(BYTE vk, BYTE mask) {
        if (!vk || vk == 255 || mask > 15) return;
        const WORD mods[] = {VK_SHIFT, VK_CONTROL, VK_MENU, VK_LWIN};
        INPUT events[10];
        UINT n = 0;
        for (int i = 0; i < 4; ++i)
            if (mask & (1 << i)) events[n++] = key(mods[i], false);
        events[n++] = key(vk, false);
        events[n++] = key(vk, true);
        for (int i = 3; i >= 0; --i)
            if (mask & (1 << i)) events[n++] = key(mods[i], true);
        SendInput(n, events, sizeof(INPUT));
    }

    static void text(const BYTE* data, int length) {
        WCHAR chars[255];
        int count = MultiByteToWideChar(CP_UTF8, MB_ERR_INVALID_CHARS,
            reinterpret_cast<const char*>(data), length, chars, 255);
        INPUT events[510];
        for (int i = 0; i < count; ++i) {
            events[2*i] = key(chars[i], false, true);
            events[2*i+1] = key(chars[i], true, true);
        }
        if (count) SendInput(2*count, events, sizeof(INPUT));
    }

    static bool mouse(DWORD flags, LONG dx = 0, LONG dy = 0, LONG wheel = 0) {
        INPUT i{};
        i.type = INPUT_MOUSE;
        i.mi.dwFlags = flags;
        i.mi.dx = dx;
        i.mi.dy = dy;
        i.mi.mouseData = wheel;
        return SendInput(1, &i, sizeof(i)) == 1;
    }

    void button(BYTE id, bool down) {
        if (down == !!(held & id)) return;
        DWORD flags;
        switch (id) {
            case BTN_LEFT: flags = down ? MOUSEEVENTF_LEFTDOWN : MOUSEEVENTF_LEFTUP; break;
            case BTN_RIGHT: flags = down ? MOUSEEVENTF_RIGHTDOWN : MOUSEEVENTF_RIGHTUP; break;
            case BTN_MIDDLE: flags = down ? MOUSEEVENTF_MIDDLEDOWN : MOUSEEVENTF_MIDDLEUP; break;
            default: return;
        }
        if (mouse(flags)) held ^= id;
    }

public:
    void enable(bool allow) {
        std::lock_guard<std::mutex> lock(mutex);
        enabled = allow;
        if (!allow) {
            button(BTN_LEFT, false);
            button(BTN_RIGHT, false);
            button(BTN_MIDDLE, false);
        }
    }

    void receive(BYTE type, const BYTE* data, BYTE len) {
        std::lock_guard<std::mutex> lock(mutex);
        if (!enabled) return;
        if (type == MSG_PC_CHORD && len == 2) chord(data[0], data[1]);
        if (type == MSG_PC_TEXT && len) text(data, len);
        if (type == MSG_MOUSE_BUTTON && len == 2 && data[1] <= 1)
            button(data[0], data[1] == BTN_STATE_DOWN);
        if (type == MSG_MOUSE_MOVE && len == sizeof(MouseMovePayload)) {
            MouseMovePayload move;
            memcpy(&move, data, len);
            mouse(MOUSEEVENTF_MOVE, move.dx, move.dy);
        }
        if (type == MSG_MOUSE_WHEEL && len == sizeof(MouseWheelPayload)) {
            MouseWheelPayload wheel;
            memcpy(&wheel, data, len);
            if (wheel.delta_y) mouse(MOUSEEVENTF_WHEEL, 0, 0, wheel.delta_y);
            if (wheel.delta_x) mouse(MOUSEEVENTF_HWHEEL, 0, 0, wheel.delta_x);
        }
    }
};
