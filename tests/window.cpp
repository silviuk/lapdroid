// Exercise the real controls without connecting, granting access or installing hooks.
#include "../windows/src/ui_window.h"
#include "../windows/src/resource.h"
#include <cstdio>

#define CHECK(expr) do { if (!(expr)) { std::fprintf(stderr, "failed line %d: %s\n", __LINE__, #expr); return 1; } } while (0)
int main() {
    BluetoothManager bt;
    CHECK(bt.Initialize());
    InputCapture capture(&bt);
    MainWindow window(GetModuleHandleW(nullptr), &bt, &capture);
    CHECK(window.Create());
    HWND root = window.GetHwnd();
    auto visible = [&](int id) { return GetWindowLongW(GetDlgItem(root,id), GWL_STYLE) & WS_VISIBLE; };
    for (int width : {620, 710, 1280}) {
        SetWindowPos(root, nullptr, 0, 0, width, 646, SWP_NOMOVE | SWP_NOZORDER);
        for (int tab : {IDC_TAB_HOME, IDC_TAB_SETTINGS, IDC_TAB_LOGS}) {
            SendMessageW(root, WM_COMMAND, tab, 0);
            CHECK(!!visible(IDC_RADIO_SERVER) == (tab == IDC_TAB_SETTINGS));
            CHECK(!!visible(IDC_RADIO_CLIENT) == (tab == IDC_TAB_SETTINGS));
            CHECK(!!visible(IDC_EDIT_LOGS) == (tab == IDC_TAB_LOGS));
            for (int id : {IDC_ALLOW_PC_INPUT, IDC_TABLET, IDC_BTN_TOGGLE_CAPTURE}) {
                CHECK(!!visible(id) == (tab == IDC_TAB_HOME));
                CHECK(!IsWindowEnabled(GetDlgItem(root,id)));
            }
            RECT client;
            GetClientRect(root, &client);
            std::vector<RECT> boxes;
            for (HWND h=GetWindow(root,GW_CHILD); h; h=GetWindow(h,GW_HWNDNEXT)) {
                if (!(GetWindowLongW(h,GWL_STYLE) & WS_VISIBLE)) continue;
                RECT r;
                GetWindowRect(h,&r);
                MapWindowPoints(nullptr,root,(POINT*)&r,2);
                CHECK(r.left >= 0 && r.top >= 0 && r.right <= client.right && r.bottom <= client.bottom);
                for (auto& box : boxes) {
                    RECT overlap;
                    CHECK(!IntersectRect(&overlap,&box,&r));
                }
                boxes.push_back(r);
            }
        }
    }
    DestroyWindow(root);
    bt.Cleanup();
    std::puts("Windows layout and disconnected permissions passed");
}
