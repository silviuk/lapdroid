// Run on Windows. Replace SendInput at compile time so no real input is generated.
#include <windows.h>
#include <cassert>
#include <fstream>
#include <vector>
static std::vector<INPUT> events;
static UINT record(UINT n, INPUT* input, int) {
    events.insert(events.end(), input, input+n);
    return n;
}
#define SendInput record
#include "../windows/src/pc_input.h"
#undef SendInput

int main(int argc, char** argv) {
    assert(argc == 2);
    std::ifstream frames(argv[1], std::ios::binary);
    assert(frames);
    PcInput pc;
    BYTE data[255] = {'A', 0};
    pc.receive(MSG_PC_CHORD, data, 2);
    assert(events.empty());
    pc.enable(true);
    pc.receive(MSG_PC_CHORD, data, 1);
    pc.receive(MSG_MOUSE_MOVE, data, 2);
    data[0] = 0xff;
    pc.receive(MSG_PC_TEXT, data, 1);
    assert(events.empty());

    while (frames.peek() != EOF) {
        assert(frames.get() == PROTOCOL_MAGIC_0);
        assert(frames.get() == PROTOCOL_MAGIC_1);
        BYTE type = frames.get(), length = frames.get();
        frames.read(reinterpret_cast<char*>(data), length);
        assert(frames.get() == CalcChecksum(type, length, data));
        pc.receive(type, data, length);
    }
    assert(events.size() == 6 + 514 + 4 + 2 + 3);
    int i = 0;
    for (int vk : {VK_SHIFT, VK_CONTROL, int('Z'), int('Z'), VK_CONTROL, VK_SHIFT}) {
        assert(events[i].ki.wVk == vk);
        assert(bool(events[i].ki.dwFlags & KEYEVENTF_KEYUP) == (i >= 3));
        ++i;
    }
    for (WCHAR c : std::wstring(254, L'a') + L"\U0001F600\u0103") {
        assert(events[i].ki.wScan == c && events[i].ki.dwFlags == KEYEVENTF_UNICODE);
        assert(events[i+1].ki.dwFlags == (KEYEVENTF_UNICODE | KEYEVENTF_KEYUP));
        i += 2;
    }
    assert(events[i].ki.wVk == VK_CONTROL && events[i+1].ki.wVk == VK_RETURN);
    assert(events[i+4].ki.wVk == VK_TAB);
    i += 6;
    assert(events[i].mi.dx == -302 && events[i].mi.dy == 810);
    assert(LONG(events[i+1].mi.mouseData) == -120);
    assert(events.back().mi.dwFlags == MOUSEEVENTF_LEFTDOWN);
    pc.enable(false);
    assert(events.back().mi.dwFlags == MOUSEEVENTF_LEFTUP);
    pc.receive(MSG_MOUSE_BUTTON, data, 2);
    assert(events.back().mi.dwFlags == MOUSEEVENTF_LEFTUP);
}
