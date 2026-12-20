#include "ui_window.h"
#include "protocol.h"
#include "resource.h"
#include "logger.h"
#include <windowsx.h>
#include <commctrl.h>
#include <uxtheme.h>
#include <dwmapi.h>
#include <sstream>
#include <iomanip>
#include <algorithm>

static const wchar_t* WINDOW_CLASS_NAME = L"Lapdroid_Class";

MainWindow::MainWindow(HINSTANCE hInstance, BluetoothManager* btManager, InputCapture* inputCapture)
    : m_hInstance(hInstance)
    , m_hWnd(NULL)
    , m_btManager(btManager)
    , m_inputCapture(inputCapture)
    , m_selectedTab(0)
    , m_hRadioServer(NULL)
    , m_hRadioClient(NULL)
    , m_hComboDevices(NULL)
    , m_hBtnRefresh(NULL)
    , m_hBtnConnect(NULL)
    , m_hBtnToggleCapture(NULL)
    , m_hSliderSensitivity(NULL)
    , m_hLabelSensitivity(NULL)
    , m_hStatusText(NULL)
    , m_hBtnMinimizeTray(NULL)
    , m_hBtnBack(NULL)
    , m_hBtnHome(NULL)
    , m_hBtnRecents(NULL)
    , m_hBtnNotif(NULL)
    , m_hBtnVolUp(NULL)
    , m_hBtnVolDown(NULL)
    , m_hBtnMute(NULL)
    , m_hBtnPlay(NULL)
    , m_hBtnLock(NULL)
    , m_hBtnScreenshot(NULL)
    , m_hEditLogs(NULL)
    , m_hBtnCopyLogs(NULL)
    , m_hBtnClearLogs(NULL)
    , m_hCheckEnableLogging(NULL)
    , m_hFontTitle(NULL)
    , m_hFontNormal(NULL)
    , m_hFontBold(NULL)
    , m_hFontStatus(NULL)
    , m_hFontLog(NULL)
    , m_hBgBrush(NULL)
    , m_hCardBrush(NULL)
    , m_hInputBrush(NULL)
    , m_hLogBgBrush(NULL)
    , m_hCardBorderPen(NULL)
    , m_hAppIcon(NULL)
    , m_hTrayIcon(NULL)
    , m_isDark(false)
    , m_trayAdded(false)
    , m_reallyClosing(false)
    , m_uTaskbarRestartMsg(0)
{
    ZeroMemory(&m_nid, sizeof(m_nid));
    ZeroMemory(&m_theme, sizeof(m_theme));
    m_isDark = DetectWindowsDarkMode();
    ApplyTheme(m_isDark);
}

MainWindow::~MainWindow() {
    RemoveTrayIcon();
    if (m_hBgBrush) DeleteObject(m_hBgBrush);
    if (m_hCardBrush) DeleteObject(m_hCardBrush);
    if (m_hInputBrush) DeleteObject(m_hInputBrush);
    if (m_hLogBgBrush) DeleteObject(m_hLogBgBrush);
    if (m_hCardBorderPen) DeleteObject(m_hCardBorderPen);
    if (m_hFontTitle) DeleteObject(m_hFontTitle);
    if (m_hFontNormal) DeleteObject(m_hFontNormal);
    if (m_hFontBold) DeleteObject(m_hFontBold);
    if (m_hFontStatus) DeleteObject(m_hFontStatus);
    if (m_hFontLog) DeleteObject(m_hFontLog);
    if (m_hAppIcon) DestroyIcon(m_hAppIcon);
    if (m_hTrayIcon) DestroyIcon(m_hTrayIcon);
}

bool MainWindow::DetectWindowsDarkMode() {
    DWORD value = 1; // Default: Light Mode (1 = Light, 0 = Dark)
    DWORD size = sizeof(value);
    HKEY hKey;
    if (RegOpenKeyExW(HKEY_CURRENT_USER,
        L"Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize",
        0, KEY_READ, &hKey) == ERROR_SUCCESS) {
        if (RegQueryValueExW(hKey, L"AppsUseLightTheme", NULL, NULL, (LPBYTE)&value, &size) != ERROR_SUCCESS) {
            size = sizeof(value);
            RegQueryValueExW(hKey, L"SystemUsesLightTheme", NULL, NULL, (LPBYTE)&value, &size);
        }
        RegCloseKey(hKey);
    }
    return (value == 0);
}

void MainWindow::ApplyDwmDarkMode(bool isDark) {
    if (!m_hWnd) return;
    BOOL useDark = isDark ? TRUE : FALSE;
    // DWMWA_USE_IMMERSIVE_DARK_MODE (20 on Win10 2004+ and Win11; 19 on older Win10)
    DwmSetWindowAttribute(m_hWnd, 20, &useDark, sizeof(useDark));
    DwmSetWindowAttribute(m_hWnd, 19, &useDark, sizeof(useDark));

    // Windows 11 DWM rounded corners
    DWORD cornerPref = 2; // DWMWCP_ROUND
    DwmSetWindowAttribute(m_hWnd, 33, &cornerPref, sizeof(cornerPref));

    // Modern titlebar caption matching theme
    COLORREF captionColor = isDark ? RGB(32, 32, 32) : RGB(243, 243, 243);
    DwmSetWindowAttribute(m_hWnd, 35, &captionColor, sizeof(captionColor));
    COLORREF captionText = isDark ? RGB(255, 255, 255) : RGB(24, 24, 24);
    DwmSetWindowAttribute(m_hWnd, 36, &captionText, sizeof(captionText));
}

void MainWindow::ApplyTheme(bool isDark) {
    m_isDark = isDark;
    if (m_isDark) {
        m_theme.isDark = true;
        m_theme.bg = RGB(32, 32, 32);            // #202020 Modern Windows 11 Dark
        m_theme.cardBg = RGB(44, 44, 44);        // #2C2C2C Fluent Card Surface
        m_theme.cardBorder = RGB(64, 64, 64);    // #404040 Subtle Border
        m_theme.inputBg = RGB(22, 24, 28);       // Deep Dark Terminal #16181C
        m_theme.text = RGB(255, 255, 255);       // #FFFFFF Crisp Off-white
        m_theme.textMuted = RGB(170, 170, 170);  // #AAAAAA
        m_theme.textTitle = RGB(255, 255, 255);  // #FFFFFF
        m_theme.accent = RGB(96, 205, 255);      // #60CDFF Fluent Light Blue
        m_theme.statusSuccess = RGB(108, 203, 95); // #6CCB5F
        m_theme.statusError = RGB(255, 120, 130);  // #FF7882
    } else {
        m_theme.isDark = false;
        m_theme.bg = RGB(243, 243, 243);          // #F3F3F3 Modern Windows 11 Light
        m_theme.cardBg = RGB(255, 255, 255);      // #FFFFFF
        m_theme.cardBorder = RGB(229, 229, 229);  // #E5E5E5 Subtle Card Border
        m_theme.inputBg = RGB(250, 250, 250);     // Light terminal bg #FAFAFA
        m_theme.text = RGB(24, 24, 24);           // #181818 Charcoal dark text
        m_theme.textMuted = RGB(95, 95, 95);      // #5F5F5F
        m_theme.textTitle = RGB(0, 0, 0);         // #000000
        m_theme.accent = RGB(0, 103, 192);        // #0067C0 Windows Fluent Blue
        m_theme.statusSuccess = RGB(16, 124, 16); // #107C10 Crisp Green
        m_theme.statusError = RGB(196, 43, 28);   // #C42B1C
    }

    if (m_hBgBrush) DeleteObject(m_hBgBrush);
    if (m_hCardBrush) DeleteObject(m_hCardBrush);
    if (m_hInputBrush) DeleteObject(m_hInputBrush);
    if (m_hLogBgBrush) DeleteObject(m_hLogBgBrush);
    if (m_hCardBorderPen) DeleteObject(m_hCardBorderPen);

    m_hBgBrush = CreateSolidBrush(m_theme.bg);
    m_hCardBrush = CreateSolidBrush(m_theme.cardBg);
    m_hInputBrush = CreateSolidBrush(m_theme.inputBg);
    m_hLogBgBrush = CreateSolidBrush(m_theme.inputBg);
    m_hCardBorderPen = CreatePen(PS_SOLID, 1, m_theme.cardBorder);

    if (m_hWnd) {
        SetClassLongPtrW(m_hWnd, GCLP_HBRBACKGROUND, (LONG_PTR)m_hBgBrush);
        ApplyDwmDarkMode(m_isDark);

        HMODULE hUx = GetModuleHandleW(L"uxtheme.dll");
        if (!hUx) hUx = LoadLibraryW(L"uxtheme.dll");
        if (hUx) {
            typedef INT (WINAPI *fnSetPreferredAppMode)(INT);
            typedef BOOL (WINAPI *fnAllowDarkModeForWindow)(HWND, BOOL);
            typedef VOID (WINAPI *fnRefreshImmersiveColorPolicyState)();
            typedef VOID (WINAPI *fnFlushMenuThemes)();

            fnSetPreferredAppMode pfnSetPreferredAppMode = (fnSetPreferredAppMode)GetProcAddress(hUx, MAKEINTRESOURCEA(135));
            fnAllowDarkModeForWindow pfnAllowDarkModeForWindow = (fnAllowDarkModeForWindow)GetProcAddress(hUx, MAKEINTRESOURCEA(133));
            fnRefreshImmersiveColorPolicyState pfnRefreshPolicy = (fnRefreshImmersiveColorPolicyState)GetProcAddress(hUx, MAKEINTRESOURCEA(104));
            fnFlushMenuThemes pfnFlushMenu = (fnFlushMenuThemes)GetProcAddress(hUx, MAKEINTRESOURCEA(136));

            if (pfnSetPreferredAppMode) pfnSetPreferredAppMode(m_isDark ? 2 : 3);
            if (pfnRefreshPolicy) pfnRefreshPolicy();
            if (pfnAllowDarkModeForWindow) {
                pfnAllowDarkModeForWindow(m_hWnd, m_isDark);
                HWND hChild = GetWindow(m_hWnd, GW_CHILD);
                while (hChild) {
                    pfnAllowDarkModeForWindow(hChild, m_isDark);
                    hChild = GetWindow(hChild, GW_HWNDNEXT);
                }
            }
            if (pfnFlushMenu) pfnFlushMenu();
        }

        const wchar_t* themeName = m_isDark ? L"DarkMode_Explorer" : L"Explorer";
        const wchar_t* cfdTheme = m_isDark ? L"DarkMode_CFD" : L"Explorer";

        if (m_hRadioServer) SetWindowTheme(m_hRadioServer, themeName, NULL);
        if (m_hRadioClient) SetWindowTheme(m_hRadioClient, themeName, NULL);
        if (m_hComboDevices) SetWindowTheme(m_hComboDevices, cfdTheme, NULL);
        if (m_hBtnRefresh) SetWindowTheme(m_hBtnRefresh, themeName, NULL);
        if (m_hBtnConnect) SetWindowTheme(m_hBtnConnect, themeName, NULL);
        if (m_hBtnToggleCapture) SetWindowTheme(m_hBtnToggleCapture, themeName, NULL);
        if (m_hSliderSensitivity) SetWindowTheme(m_hSliderSensitivity, themeName, NULL);
        if (m_hBtnMinimizeTray) SetWindowTheme(m_hBtnMinimizeTray, themeName, NULL);

        if (m_hBtnBack) SetWindowTheme(m_hBtnBack, themeName, NULL);
        if (m_hBtnHome) SetWindowTheme(m_hBtnHome, themeName, NULL);
        if (m_hBtnRecents) SetWindowTheme(m_hBtnRecents, themeName, NULL);
        if (m_hBtnNotif) SetWindowTheme(m_hBtnNotif, themeName, NULL);
        if (m_hBtnVolDown) SetWindowTheme(m_hBtnVolDown, themeName, NULL);
        if (m_hBtnVolUp) SetWindowTheme(m_hBtnVolUp, themeName, NULL);
        if (m_hBtnMute) SetWindowTheme(m_hBtnMute, themeName, NULL);
        if (m_hBtnPlay) SetWindowTheme(m_hBtnPlay, themeName, NULL);
        if (m_hBtnLock) SetWindowTheme(m_hBtnLock, themeName, NULL);
        if (m_hBtnScreenshot) SetWindowTheme(m_hBtnScreenshot, themeName, NULL);

        if (m_allowPc) SetWindowTheme(m_allowPc, themeName, NULL);
        if (m_hCheckEnableLogging) SetWindowTheme(m_hCheckEnableLogging, themeName, NULL);
        if (m_hBtnCopyLogs) SetWindowTheme(m_hBtnCopyLogs, themeName, NULL);
        if (m_hBtnClearLogs) SetWindowTheme(m_hBtnClearLogs, themeName, NULL);
        if (m_hEditLogs) SetWindowTheme(m_hEditLogs, themeName, NULL);

        RedrawWindow(m_hWnd, NULL, NULL, RDW_INVALIDATE | RDW_ERASE | RDW_ALLCHILDREN | RDW_UPDATENOW);
    }
}

bool MainWindow::Create() {
    INITCOMMONCONTROLSEX icex;
    icex.dwSize = sizeof(INITCOMMONCONTROLSEX);
    icex.dwICC = ICC_STANDARD_CLASSES | ICC_BAR_CLASSES | ICC_TAB_CLASSES | ICC_WIN95_CLASSES;
    InitCommonControlsEx(&icex);

    // Register taskbar restart notification to recover tray icon if Explorer restarts
    m_uTaskbarRestartMsg = RegisterWindowMessageW(L"TaskbarCreated");

    // Load application and tray icons
    m_hAppIcon = (HICON)LoadImageW(m_hInstance, MAKEINTRESOURCEW(IDI_APP_ICON),
        IMAGE_ICON, GetSystemMetrics(SM_CXICON), GetSystemMetrics(SM_CYICON), LR_DEFAULTCOLOR);
    m_hTrayIcon = (HICON)LoadImageW(m_hInstance, MAKEINTRESOURCEW(IDI_APP_ICON),
        IMAGE_ICON, GetSystemMetrics(SM_CXSMICON), GetSystemMetrics(SM_CYSMICON), LR_DEFAULTCOLOR);

    WNDCLASSEXW wc;
    ZeroMemory(&wc, sizeof(wc));
    wc.cbSize = sizeof(WNDCLASSEXW);
    wc.style = CS_HREDRAW | CS_VREDRAW;
    wc.lpfnWndProc = MainWindow::WndProc;
    wc.hInstance = m_hInstance;
    wc.hIcon = m_hAppIcon ? m_hAppIcon : LoadIcon(NULL, IDI_APPLICATION);
    wc.hIconSm = m_hTrayIcon ? m_hTrayIcon : LoadIcon(NULL, IDI_APPLICATION);
    wc.hCursor = LoadCursor(NULL, IDC_ARROW);
    wc.hbrBackground = m_hBgBrush;
    wc.lpszClassName = WINDOW_CLASS_NAME;

    RegisterClassExW(&wc);

    int winW = 710;
    int winH = 710;

    m_hWnd = CreateWindowExW(
        WS_EX_APPWINDOW,
        WINDOW_CLASS_NAME,
        L"Lapdroid - Bluetooth Input Bridge",
        WS_OVERLAPPEDWINDOW | WS_CLIPCHILDREN,
        CW_USEDEFAULT, CW_USEDEFAULT, winW, winH,
        NULL, NULL, m_hInstance, this
    );

    if (!m_hWnd) return false;

    // Set large and small window icons
    if (m_hAppIcon) SendMessageW(m_hWnd, WM_SETICON, ICON_BIG, (LPARAM)m_hAppIcon);
    if (m_hTrayIcon) SendMessageW(m_hWnd, WM_SETICON, ICON_SMALL, (LPARAM)m_hTrayIcon);

    // Register logger target window
    Logger::Instance().SetHwnd(m_hWnd);
    LOG_INFO(L"App", L"Lapdroid Windows v0.4.0 initialized");

    ApplyModernFonts();
    CreateControls();
    ApplyTheme(m_isDark);
    SetupTrayIcon();
    RefreshDeviceList();

    // Setup callbacks
    m_btManager->SetStatusCallback([this](ConnectionStatus status, const std::wstring& msg) {
        Revoke();
        m_phoneAllowed = false;
        PostMessageW(m_hWnd, WM_APP + 20, (WPARAM)status, 0);
    });

    m_inputCapture->SetToggleCallback([this](bool isCapturing) {
        PostMessageW(m_hWnd, WM_APP + 21, (WPARAM)isCapturing, 0);
    });

    // Initialize Stylus / Windows Ink injection
    m_stylusInjector.Initialize();
    m_btManager->SetPacketCallback([this](uint8_t type, const uint8_t* payload, uint8_t len) {
        if (type == MSG_PONG && len == 9) {
            ULONGLONG stamp;
            memcpy(&stamp, payload, 8);
            PostMessageW(m_hWnd, WM_APP + 22, payload[8], (LPARAM)stamp);
        } else if (type == MSG_DEVICE_INFO && len == 1) {
            m_phoneAllowed = payload[0] == 1;
            PostMessageW(m_hWnd, WM_APP + 23, 0, 0);
        } else {
            std::lock_guard<std::mutex> lock(m_gate);
            if (m_grant == 2 && type == MSG_STYLUS_INPUT && len == sizeof(StylusInputPayload)) {
                StylusInputPayload pen;
                memcpy(&pen, payload, len);
                if (pen.action <= STYLUS_UP) m_stylusInjector.ProcessStylusPacket(pen);
            } else if (m_grant == 1) m_pcInput.receive(type, payload, len);
        }
    });
    SetTimer(m_hWnd, 1, 5000, NULL);

    return true;
}

void MainWindow::Show(int nCmdShow) {
    ShowWindow(m_hWnd, nCmdShow);
    UpdateWindow(m_hWnd);
}

void MainWindow::ApplyModernFonts() {
    m_hFontTitle = CreateFontW(-22, 0, 0, 0, FW_SEMIBOLD, FALSE, FALSE, FALSE,
        DEFAULT_CHARSET, OUT_DEFAULT_PRECIS, CLIP_DEFAULT_PRECIS, CLEARTYPE_QUALITY,
        DEFAULT_PITCH | FF_SWISS, L"Segoe UI Variable Display");

    m_hFontBold = CreateFontW(-14, 0, 0, 0, FW_SEMIBOLD, FALSE, FALSE, FALSE,
        DEFAULT_CHARSET, OUT_DEFAULT_PRECIS, CLIP_DEFAULT_PRECIS, CLEARTYPE_QUALITY,
        DEFAULT_PITCH | FF_SWISS, L"Segoe UI Variable Text");

    m_hFontNormal = CreateFontW(-13, 0, 0, 0, FW_NORMAL, FALSE, FALSE, FALSE,
        DEFAULT_CHARSET, OUT_DEFAULT_PRECIS, CLIP_DEFAULT_PRECIS, CLEARTYPE_QUALITY,
        DEFAULT_PITCH | FF_SWISS, L"Segoe UI Variable Text");

    m_hFontStatus = CreateFontW(-13, 0, 0, 0, FW_SEMIBOLD, FALSE, FALSE, FALSE,
        DEFAULT_CHARSET, OUT_DEFAULT_PRECIS, CLIP_DEFAULT_PRECIS, CLEARTYPE_QUALITY,
        DEFAULT_PITCH | FF_SWISS, L"Segoe UI Variable Text");

    m_hFontLog = CreateFontW(-12, 0, 0, 0, FW_NORMAL, FALSE, FALSE, FALSE,
        DEFAULT_CHARSET, OUT_DEFAULT_PRECIS, CLIP_DEFAULT_PRECIS, CLEARTYPE_QUALITY,
        FIXED_PITCH | FF_MODERN, L"Cascadia Code");
}

static const wchar_t* prefsKey = L"Software\\Lapdroid";

static ULONGLONG Preference(const wchar_t* key, ULONGLONG fallback) {
    ULONGLONG value;
    DWORD size = sizeof(value);
    return RegGetValueW(HKEY_CURRENT_USER, prefsKey, key, RRF_RT_REG_QWORD,
        nullptr, &value, &size) == ERROR_SUCCESS ? value : fallback;
}

static void Remember(const wchar_t* key, ULONGLONG value) {
    RegSetKeyValueW(HKEY_CURRENT_USER, prefsKey, key, REG_QWORD, &value, sizeof(value));
}

void MainWindow::DrawCards(HDC dc) {
    auto pen = SelectObject(dc, m_hCardBorderPen);
    auto brush = SelectObject(dc, m_hCardBrush);
    auto card = [&](int top, int bottom) {
        RoundRect(dc, 20, top, m_width - 20, bottom, 18, 18);
    };
    if (m_selectedTab == 0) {
        card(82, 224);
        card(238, 400);
        card(414, m_height - 18);
    } else card(82, m_height - 18);
    SelectObject(dc, pen);
    SelectObject(dc, brush);
}

void MainWindow::CreateControls() {
    auto make = [&](LPCWSTR type, LPCWSTR text, int id, DWORD style, HFONT font,
                    std::vector<HWND>* group) {
        HWND h = CreateWindowExW(0, type, text, WS_CHILD | style,
            0, 0, 0, 0, m_hWnd, (HMENU)(INT_PTR)id, m_hInstance, nullptr);
        SendMessageW(h, WM_SETFONT, (WPARAM)font, TRUE);
        if (group) group->push_back(h);
        else ShowWindow(h, SW_SHOW);
        return h;
    };
    auto home = &m_controlsTabHwnds;
    auto advanced = &m_advanced;
    auto logs = &m_logsTabHwnds;
    auto button = [&](LPCWSTR text, int id, std::vector<HWND>* group, DWORD style = BS_PUSHBUTTON) {
        return make(L"BUTTON", text, id, WS_TABSTOP | style, m_hFontNormal, group);
    };
    auto label = [&](LPCWSTR text, std::vector<HWND>* group, HFONT font) {
        return make(L"STATIC", text, 0, SS_LEFT | SS_NOPREFIX, font, group);
    };
    m_heading = label(L"Lapdroid", nullptr, m_hFontTitle);
    m_tabs[0] = button(L"Home", IDC_TAB_HOME, nullptr, BS_OWNERDRAW);
    m_tabs[1] = button(L"Advanced", IDC_TAB_SETTINGS, nullptr, BS_OWNERDRAW);
    m_tabs[2] = button(L"Logs", IDC_TAB_LOGS, nullptr, BS_OWNERDRAW);
    m_connectionTitle = label(L"Bluetooth", home, m_hFontBold);
    m_hStatusText = label(L"Pair your phone, then choose Connect.", home, m_hFontStatus);
    m_metrics = label(L"", home, m_hFontNormal);
    m_hBtnConnect = button(L"Connect", IDC_BTN_CONNECT, home, BS_OWNERDRAW);
    m_pair = button(L"Pair device", IDC_PAIR, home);
    m_hComboDevices = make(L"COMBOBOX", L"", IDC_COMBO_DEVICES,
        CBS_DROPDOWNLIST | WS_VSCROLL | WS_TABSTOP, m_hFontNormal, home);
    m_hBtnRefresh = button(L"Refresh", IDC_BTN_REFRESH, home);
    m_hLabelStylusStatus = label(L"Control direction", home, m_hFontBold);
    m_hBtnToggleCapture = button(L"Control phone", IDC_BTN_TOGGLE_CAPTURE, home, BS_OWNERDRAW);
    m_allowPc = button(L"Control PC", IDC_ALLOW_PC_INPUT, home, BS_OWNERDRAW);
    m_tablet = button(L"Graphics tablet", IDC_TABLET, home, BS_OWNERDRAW);
    m_stop = button(L"Stop control", IDC_STOP_INPUT, home);
    m_help = label(L"", home, m_hFontNormal);
    m_actionsTitle = label(L"Phone actions", home, m_hFontBold);
    m_hBtnBack = button(L"Back", IDC_BTN_ACT_BACK, home);
    m_hBtnHome = button(L"Home", IDC_BTN_ACT_HOME, home);
    m_hBtnRecents = button(L"Recents", IDC_BTN_ACT_RECENTS, home);
    m_hBtnNotif = button(L"Alerts", IDC_BTN_ACT_NOTIF, home);
    m_hBtnLock = button(L"Lock", IDC_BTN_ACT_LOCK, home);
    m_hBtnVolDown = button(L"Volume −", IDC_BTN_ACT_VOLDOWN, home);
    m_hBtnVolUp = button(L"Volume +", IDC_BTN_ACT_VOLUP, home);
    m_hBtnMute = button(L"Mute", IDC_BTN_ACT_MUTE, home);
    m_hBtnPlay = button(L"Play / pause", IDC_BTN_ACT_PLAY, home);
    m_hBtnScreenshot = button(L"Screenshot", IDC_BTN_ACT_SCREENSHOT, home);
    m_hBtnMinimizeTray = button(L"Hide in tray", IDC_BTN_MINIMIZE_TRAY, home);

    m_roleTitle = label(L"Connection role  ·  Disconnect before changing roles", advanced, m_hFontBold);
    m_hRadioServer = button(L"Server (recommended)   ·   Wait for Android to connect", IDC_RADIO_SERVER, advanced, BS_AUTORADIOBUTTON | WS_GROUP);
    m_hRadioClient = button(L"Client   ·   Connect to a phone running in server mode", IDC_RADIO_CLIENT, advanced, BS_AUTORADIOBUTTON);
    Button_SetCheck(Preference(L"Client", 0) ? m_hRadioClient : m_hRadioServer, BST_CHECKED);
    m_hLabelSensitivity = label(L"", advanced, m_hFontBold);
    m_hSliderSensitivity = make(TRACKBAR_CLASSW, L"", IDC_SLIDER_SENSITIVITY,
        TBS_AUTOTICKS | WS_TABSTOP | WS_GROUP, m_hFontNormal, advanced);
    SendMessageW(m_hSliderSensitivity, TBM_SETRANGE, TRUE, MAKELPARAM(10, 50));
    SendMessageW(m_hSliderSensitivity, TBM_SETPOS, TRUE, Preference(L"Sensitivity", 30));
    SendMessageW(m_hWnd, WM_HSCROLL, 0, (LPARAM)m_hSliderSensitivity);

    m_hCheckEnableLogging = button(L"Diagnostic logging", IDC_CHECK_ENABLE_LOGGING, logs, BS_AUTOCHECKBOX);
    m_hBtnCopyLogs = button(L"Copy", IDC_BTN_COPY_LOGS, logs);
    m_hBtnClearLogs = button(L"Clear", IDC_BTN_CLEAR_LOGS, logs);
    m_hEditLogs = make(L"EDIT", L"", IDC_EDIT_LOGS,
        ES_MULTILINE | ES_AUTOVSCROLL | ES_READONLY | WS_VSCROLL | WS_HSCROLL | WS_TABSTOP, m_hFontLog, logs);
    SwitchTab(0);
    OnModeChanged();
}

void MainWindow::Layout() {
    if (!m_hEditLogs) return;
    RECT rc;
    GetClientRect(m_hWnd, &rc);
    m_width = rc.right;
    m_height = rc.bottom;
    int width = m_width - 80;
    int right = m_width - 40;
    auto place = [](HWND h, int x, int y, int w, int height = 34) {
        MoveWindow(h, x, y, w, height, TRUE);
    };
    place(m_heading, 26, 23, 160);
    for (int i=0; i<3; ++i) place(m_tabs[i], right-290+i*102, 20, 98, 40);
    place(m_connectionTitle, 40, 100, 145, 22);
    place(m_metrics, 185, 100, width-145, 22);
    place(m_hStatusText, 40, 128, width, 22);
    bool client = !Button_GetCheck(m_hRadioServer);
    place(m_hComboDevices, 40, 166, width-338, 220);
    place(m_hBtnRefresh, right-330, 164, 84, 38);
    place(m_pair, client ? right-238 : 40, 164, 106, 38);
    place(m_hBtnConnect, right-124, 164, 124, 38);
    place(m_hLabelStylusStatus, 40, 256, width-132, 26);
    place(m_stop, right-120, 249, 120);
    int third = (width-20)/3;
    int x = 40;
    for (HWND h : {m_hBtnToggleCapture, m_allowPc, m_tablet}) {
        place(h, x, 292, third, 46);
        x += third + 10;
    }
    place(m_help, 40, 350, width, 42);
    place(m_actionsTitle, 40, 436, width-140, 24);
    place(m_hBtnMinimizeTray, right-120, 426, 120);
    int n = 0, cols = width > 1060 ? 10 : 5;
    int step = (width+8)/cols;
    int height = std::clamp((m_height-522)/2, 32, 54);
    for (HWND h : {m_hBtnBack, m_hBtnHome, m_hBtnRecents, m_hBtnNotif, m_hBtnLock,
                   m_hBtnVolDown, m_hBtnVolUp, m_hBtnMute, m_hBtnPlay, m_hBtnScreenshot}) {
        place(h, 40+(n%cols)*step, 474+(n/cols)*(height+10), step-8, height);
        ++n;
    }
    place(m_roleTitle, 40, 114, width);
    place(m_hRadioServer, 40, 154, width);
    place(m_hRadioClient, 40, 198, width);
    place(m_hLabelSensitivity, 40, 278, width);
    place(m_hSliderSensitivity, 40, 318, width, 44);
    place(m_hCheckEnableLogging, 40, 104, width-236);
    place(m_hBtnCopyLogs, right-218, 104, 104);
    place(m_hBtnClearLogs, right-104, 104, 104);
    place(m_hEditLogs, 40, 156, width, m_height-198);
    InvalidateRect(m_hWnd, NULL, TRUE);
}

void MainWindow::OnToggleLogging() {
    bool isChecked = (Button_GetCheck(m_hCheckEnableLogging) == BST_CHECKED);
    Logger::Instance().SetLoggingEnabled(isChecked);
}

void MainWindow::SwitchTab(int tabIndex) {
    m_selectedTab = tabIndex;
    bool showControls = (tabIndex == 0);
    for (HWND h : m_controlsTabHwnds) {
        if (h && IsWindow(h)) ShowWindow(h, showControls ? SW_SHOW : SW_HIDE);
    }

    for (HWND h : m_advanced) ShowWindow(h, tabIndex == 1 ? SW_SHOW : SW_HIDE);
    for (HWND h : m_logsTabHwnds) ShowWindow(h, tabIndex == 2 ? SW_SHOW : SW_HIDE);
    if (tabIndex == 2) UpdateLogView();
    for (HWND h : m_tabs) InvalidateRect(h, NULL, TRUE);
    OnModeChanged();
    InvalidateRect(m_hWnd, NULL, TRUE);
}

void MainWindow::OnCopyLogs() {
    std::wstring logs = Logger::Instance().GetAllLogs();
    if (logs.empty()) {
        MessageBoxW(m_hWnd, L"Log buffer is currently empty.", L"Lapdroid Logs", MB_OK | MB_ICONINFORMATION);
        return;
    }
    if (OpenClipboard(m_hWnd)) {
        EmptyClipboard();
        size_t bytes = (logs.size() + 1) * sizeof(wchar_t);
        HGLOBAL hMem = GlobalAlloc(GMEM_MOVEABLE, bytes);
        if (hMem) {
            memcpy(GlobalLock(hMem), logs.c_str(), bytes);
            GlobalUnlock(hMem);
            SetClipboardData(CF_UNICODETEXT, hMem);
        }
        CloseClipboard();
        MessageBoxW(m_hWnd, L"Logs copied to clipboard!", L"Lapdroid", MB_OK | MB_ICONINFORMATION);
    }
}

void MainWindow::OnClearLogs() {
    Logger::Instance().Clear();
    if (m_hEditLogs && IsWindow(m_hEditLogs)) {
        SetWindowTextW(m_hEditLogs, L"");
    }
}

void MainWindow::UpdateLogView() {
    if (m_hEditLogs && IsWindow(m_hEditLogs)) {
        std::wstring logs = Logger::Instance().GetAllLogs();
        SetWindowTextW(m_hEditLogs, logs.c_str());
        SendMessageW(m_hEditLogs, EM_SETSEL, (WPARAM)-1, (LPARAM)-1);
        SendMessageW(m_hEditLogs, EM_SCROLLCARET, 0, 0);
    }
}

void MainWindow::RefreshDeviceList() {
    ComboBox_ResetContent(m_hComboDevices);
    m_cachedDevices = m_btManager->GetPairedDevices();

    auto preferred = Preference(L"Phone", 0);
    int defaultIndex = -1;
    for (size_t i = 0; i < m_cachedDevices.size(); ++i) {
        std::wstring displayName = m_cachedDevices[i].name;
        if (displayName.empty()) {
            displayName = L"Unknown Device (" + m_cachedDevices[i].addressStr + L")";
        } else {
            displayName += L" [" + m_cachedDevices[i].addressStr + L"]";
        }

        ComboBox_AddString(m_hComboDevices, displayName.c_str());
        if (m_cachedDevices[i].address == preferred) defaultIndex = (int)i;

        // Prefer paired device that looks like an Android phone / mobile device
        std::wstring lowerName = displayName;
        for (auto& c : lowerName) c = towlower(c);
        if (lowerName.find(L"phone") != std::wstring::npos ||
            lowerName.find(L"android") != std::wstring::npos ||
            lowerName.find(L"pixel") != std::wstring::npos ||
            lowerName.find(L"galaxy") != std::wstring::npos ||
            lowerName.find(L"samsung") != std::wstring::npos ||
            lowerName.find(L"oneplus") != std::wstring::npos ||
            lowerName.find(L"xiaomi") != std::wstring::npos) {
            if (defaultIndex < 0) defaultIndex = (int)i;
        }
    }

    if (m_cachedDevices.empty()) {
        ComboBox_AddString(m_hComboDevices, L"No paired devices found (pair Android phone in Windows Settings)");
        ComboBox_SetCurSel(m_hComboDevices, 0);
    } else {
        ComboBox_SetCurSel(m_hComboDevices, (defaultIndex >= 0) ? defaultIndex : 0);
    }
}

void MainWindow::SetupTrayIcon() {
    if (!m_hWnd) return;

    Shell_NotifyIconW(NIM_DELETE, &m_nid);

    ZeroMemory(&m_nid, sizeof(m_nid));
    m_nid.cbSize = sizeof(NOTIFYICONDATAW);
    m_nid.hWnd = m_hWnd;
    m_nid.uID = 1;
    m_nid.uFlags = NIF_MESSAGE | NIF_ICON | NIF_TIP;
    m_nid.uCallbackMessage = WM_TRAYNOTIFY;

    if (!m_hTrayIcon) {
        m_hTrayIcon = (HICON)LoadImageW(m_hInstance, MAKEINTRESOURCEW(IDI_APP_ICON),
            IMAGE_ICON, GetSystemMetrics(SM_CXSMICON), GetSystemMetrics(SM_CYSMICON), LR_DEFAULTCOLOR);
    }
    m_nid.hIcon = m_hTrayIcon ? m_hTrayIcon : LoadIcon(NULL, IDI_APPLICATION);
    wcsncpy(m_nid.szTip, L"Lapdroid - Bluetooth Input Bridge", sizeof(m_nid.szTip) / sizeof(wchar_t) - 1);

    if (Shell_NotifyIconW(NIM_ADD, &m_nid)) {
        m_trayAdded = true;
        m_nid.uVersion = NOTIFYICON_VERSION_4;
        Shell_NotifyIconW(NIM_SETVERSION, &m_nid);
    }
}

void MainWindow::RemoveTrayIcon() {
    if (m_trayAdded) {
        Shell_NotifyIconW(NIM_DELETE, &m_nid);
        m_trayAdded = false;
    }
}

void MainWindow::UpdateTrayTooltip() {
    if (!m_trayAdded) return;

    std::wstring tip = L"Lapdroid - ";
    if (m_btManager->IsConnected()) {
        tip += std::wstring(m_grant == 1 ? L"Phone → PC (" : m_grant == 2 ? L"Tablet (" : m_inputCapture->IsCapturing() ? L"PC → Phone (" : L"Connected (") + m_btManager->GetConnectedDeviceName() + L")";
    } else if (m_btManager->GetStatus() == ConnectionStatus::Listening) {
        tip += L"Listening for Android Phone...";
    } else if (m_btManager->GetStatus() == ConnectionStatus::Connecting) {
        tip += L"Connecting...";
    } else {
        tip += L"Ready";
    }

    wcsncpy(m_nid.szTip, tip.c_str(), sizeof(m_nid.szTip) / sizeof(wchar_t) - 1);
    Shell_NotifyIconW(NIM_MODIFY, &m_nid);
}

void MainWindow::ShowTrayNotification(const std::wstring& title, const std::wstring& msg) {
    if (!m_trayAdded) return;

    m_nid.uFlags |= NIF_INFO;
    wcsncpy(m_nid.szInfoTitle, title.c_str(), sizeof(m_nid.szInfoTitle) / sizeof(wchar_t) - 1);
    wcsncpy(m_nid.szInfo, msg.c_str(), sizeof(m_nid.szInfo) / sizeof(wchar_t) - 1);
    m_nid.dwInfoFlags = NIIF_INFO;

    Shell_NotifyIconW(NIM_MODIFY, &m_nid);
    m_nid.uFlags &= ~NIF_INFO;
}

void MainWindow::ShowTrayMenu() {
    HMENU hMenu = CreatePopupMenu();
    if (!hMenu) return;

    InsertMenuW(hMenu, -1, MF_BYPOSITION | MF_STRING, IDM_TRAY_OPEN, L"Open Lapdroid (Show UI)");
    InsertMenuW(hMenu, -1, MF_BYPOSITION | MF_SEPARATOR, 0, NULL);

    if (m_btManager->IsConnected()) {
        InsertMenuW(hMenu, -1, MF_BYPOSITION | (m_phoneAllowed ? 0 : MF_GRAYED), IDC_BTN_TOGGLE_CAPTURE, L"Control phone");
        InsertMenuW(hMenu, -1, MF_BYPOSITION, IDC_ALLOW_PC_INPUT, L"Allow phone to control PC");
        InsertMenuW(hMenu, -1, MF_BYPOSITION, IDC_TABLET, L"Allow graphics tablet");
        InsertMenuW(hMenu, -1, MF_BYPOSITION, IDC_STOP_INPUT, L"Stop control");
        InsertMenuW(hMenu, -1, MF_BYPOSITION, IDM_TRAY_DISCONNECT, L"Disconnect");
    } else {
        InsertMenuW(hMenu, -1, MF_BYPOSITION, IDC_BTN_CONNECT,
                    m_btManager->GetStatus() == ConnectionStatus::Listening ||
                    m_btManager->GetStatus() == ConnectionStatus::Connecting ? L"Cancel connection" : L"Connect");
    }
    InsertMenuW(hMenu, -1, MF_BYPOSITION | MF_SEPARATOR, 0, NULL);
    if (m_phoneAllowed && !m_grant) {
    InsertMenuW(hMenu, -1, MF_BYPOSITION | MF_STRING, IDM_TRAY_HOME, L"Phone: Home");
    InsertMenuW(hMenu, -1, MF_BYPOSITION | MF_STRING, IDM_TRAY_BACK, L"Phone: Back");
    InsertMenuW(hMenu, -1, MF_BYPOSITION | MF_STRING, IDM_TRAY_RECENTS, L"Phone: Recent Apps");
    }

    InsertMenuW(hMenu, -1, MF_BYPOSITION | MF_SEPARATOR, 0, NULL);
    InsertMenuW(hMenu, -1, MF_BYPOSITION | MF_STRING, IDM_TRAY_EXIT, L"Exit Lapdroid");

    POINT pt;
    GetCursorPos(&pt);

    SetForegroundWindow(m_hWnd);
    TrackPopupMenu(hMenu, TPM_RIGHTBUTTON | TPM_BOTTOMALIGN, pt.x, pt.y, 0, m_hWnd, NULL);
    PostMessageW(m_hWnd, WM_NULL, 0, 0);

    DestroyMenu(hMenu);
}

void MainWindow::OnModeChanged() {
    bool isServer = (Button_GetCheck(m_hRadioServer) == BST_CHECKED);
    LOG_INFO(L"UI", isServer ? L"Mode changed to Server Mode (listening)" : L"Mode changed to Client Mode (connecting)");

    auto status = m_btManager->GetStatus();
    bool idle = status == ConnectionStatus::Disconnected || status == ConnectionStatus::Error;
    EnableWindow(m_hRadioServer, idle);
    EnableWindow(m_hRadioClient, idle);
    for (HWND h : {m_hComboDevices, m_hBtnRefresh}) {
        ShowWindow(h, !isServer && m_selectedTab == 0 ? SW_SHOW : SW_HIDE);
        EnableWindow(h, idle);
    }
    Button_SetText(m_hBtnConnect, idle ? L"Connect" : m_btManager->IsConnected() ? L"Disconnect" : L"Cancel");
    Layout();
    RefreshDirection();
}

void MainWindow::OnConnectButtonClicked() {
    if (m_btManager->IsConnected() ||
        m_btManager->GetStatus() == ConnectionStatus::Listening ||
        m_btManager->GetStatus() == ConnectionStatus::Connecting) {
        LOG_INFO(L"UI", L"User requested Disconnect / Cancel");
        m_btManager->Disconnect();
        OnModeChanged();
        return;
    }

    bool isServer = (Button_GetCheck(m_hRadioServer) == BST_CHECKED);
    if (isServer) {
        LOG_INFO(L"UI", L"User requested Start Server");
        m_btManager->StartServer();
        OnModeChanged();
    } else {
        int sel = ComboBox_GetCurSel(m_hComboDevices);
        if (sel >= 0 && sel < (int)m_cachedDevices.size()) {
            BTH_ADDR addr = m_cachedDevices[sel].address;
            LOG_INFO(L"UI", L"User requested Connect to " + m_cachedDevices[sel].name + L" [" + m_cachedDevices[sel].addressStr + L"]");
            Remember(L"Phone", addr);
            m_btManager->ConnectToDevice(addr);
            Button_SetText(m_hBtnConnect, L"Cancel / Disconnect");
        } else {
            MessageBoxW(m_hWnd, L"Please select a paired Bluetooth device first.", L"No Device Selected", MB_OK | MB_ICONWARNING);
        }
    }
}

void MainWindow::Revoke() {
    std::lock_guard<std::mutex> lock(m_gate);
    m_grant = 0;
    m_pcInput.enable(false);
    m_stylusInjector.Release();
}

void MainWindow::SelectDirection(int mode) {
    if (!m_btManager->IsConnected()) return;
    if (m_inputCapture->IsCapturing()) m_inputCapture->StopCapture();
    Revoke();
    if (mode == 3 && !m_phoneAllowed) {
        ShowTrayNotification(L"Phone permission needed", L"Select Control phone on Android and allow this PC.");
        mode = 0;
    }
    BYTE grant = mode == 3 ? 0 : mode;
    if (mode == 1 || mode == 2) {
        std::lock_guard<std::mutex> lock(m_gate);
        m_pcInput.enable(mode == 1);
        m_grant = mode;
    }
    if (!m_btManager->SendPacket(MSG_PC_ENABLED, &grant, 1)) Revoke();
    else if (mode == 3 && m_phoneAllowed) m_inputCapture->StartCapture();
    RefreshDirection();
}

void MainWindow::RefreshDirection() {
    bool linked = m_btManager->IsConnected();
    bool capture = m_inputCapture->IsCapturing();
    int mode = m_grant;
    EnableWindow(m_allowPc, linked);
    EnableWindow(m_tablet, linked);
    EnableWindow(m_hBtnToggleCapture, linked && m_phoneAllowed);
    EnableWindow(m_stop, linked && (mode || capture));
    for (HWND h : {m_hBtnBack, m_hBtnHome, m_hBtnRecents, m_hBtnNotif, m_hBtnLock,
                   m_hBtnVolDown, m_hBtnVolUp, m_hBtnMute, m_hBtnPlay, m_hBtnScreenshot})
        EnableWindow(h, linked && m_phoneAllowed && !mode);
    Static_SetText(m_help, !linked ? (Button_GetCheck(m_hRadioServer)
        ? L"Choose Connect here. Then open Lapdroid on Android, select this PC and connect."
        : L"Choose Server in Android Advanced settings. Select your paired phone here and connect.")
        : capture ? L"PC → Phone    ·    Press F12 to return control to Windows."
        : mode == 1 ? L"Phone → PC    ·    Open Control PC on Android. Stop control revokes access."
        : mode == 2 ? (m_stylusInjector.IsPenDeviceActive() ? L"Windows Ink    ·    Open Graphics tablet on Android to draw." : L"Mouse fallback    ·    Open Graphics tablet on Android to draw.")
        : m_phoneAllowed ? L"Ready. Choose Control phone or press F12 here. PC and tablet access last for this connection."
        : L"Choose Control phone on Android to enable capture. Control PC or Graphics tablet grants this phone access to Windows.");
    for (HWND h : {m_allowPc, m_tablet, m_hBtnToggleCapture}) InvalidateRect(h, NULL, TRUE);
    UpdateTrayTooltip();
}

void MainWindow::Ping() {
    if (!m_btManager->IsConnected()) return;
    if (m_ping) Static_SetText(m_metrics, L"Waiting for phone…");
    m_ping = GetTickCount64();
    m_btManager->SendPacket(MSG_PING, &m_ping, sizeof(m_ping));
}

void MainWindow::OnToggleCaptureClicked() {
    if (m_phoneAllowed || m_inputCapture->IsCapturing())
        SelectDirection(m_inputCapture->IsCapturing() ? 0 : 3);
}

void MainWindow::OnSendAction(uint8_t action) {
    if (!m_phoneAllowed || m_grant) return;
    if (!m_btManager->IsConnected()) {
        MessageBoxW(m_hWnd, L"Bluetooth is not connected to Android phone.", L"Not Connected", MB_OK | MB_ICONINFORMATION);
        return;
    }

    SystemActionPayload payload;
    payload.action = action;
    LOG_INFO(L"Action", L"Dispatched remote system action code " + std::to_wstring(action));
    m_btManager->SendPacket(MSG_SYSTEM_ACTION, &payload, sizeof(payload));
}

void MainWindow::UpdateStatusUI(ConnectionStatus status, const std::wstring& msg) {
    if (status != ConnectionStatus::Connected || !m_phoneAllowed) m_inputCapture->StopCapture();
    Static_SetText(m_hStatusText, msg.c_str());
    Static_SetText(m_metrics, L"");
    m_ping = 0;
    if (status == ConnectionStatus::Connected) Ping();
    OnModeChanged();
}

void MainWindow::UpdateCaptureUI(bool isCapturing) {
    if (isCapturing) ShowTrayNotification(L"Controlling phone", L"Press F12 to release control.");
    RefreshDirection();
}

LRESULT CALLBACK MainWindow::WndProc(HWND hWnd, UINT msg, WPARAM wParam, LPARAM lParam) {
    MainWindow* pThis = nullptr;
    if (msg == WM_NCCREATE) {
        CREATESTRUCT* pCreate = (CREATESTRUCT*)lParam;
        pThis = (MainWindow*)pCreate->lpCreateParams;
        SetWindowLongPtr(hWnd, GWLP_USERDATA, (LONG_PTR)pThis);
        pThis->m_hWnd = hWnd;
    } else {
        pThis = (MainWindow*)GetWindowLongPtr(hWnd, GWLP_USERDATA);
    }

    if (pThis) {
        return pThis->HandleMessage(hWnd, msg, wParam, lParam);
    }
    return DefWindowProcW(hWnd, msg, wParam, lParam);
}

LRESULT MainWindow::HandleMessage(HWND hWnd, UINT msg, WPARAM wParam, LPARAM lParam) {
    if (msg == m_uTaskbarRestartMsg && m_uTaskbarRestartMsg != 0) {
        SetupTrayIcon();
        UpdateTrayTooltip();
        return 0;
    }

    switch (msg) {
        case WM_SETTINGCHANGE:
        case WM_THEMECHANGED: {
            bool newDark = DetectWindowsDarkMode();
            if (newDark != m_isDark) {
                ApplyTheme(newDark);
            }
            break;
        }

        case WM_PAINT: {
            PAINTSTRUCT ps;
            HDC hdc = BeginPaint(hWnd, &ps);
            DrawCards(hdc);
            EndPaint(hWnd, &ps);
            return 0;
        }
        case WM_GETMINMAXINFO:
            ((MINMAXINFO*)lParam)->ptMinTrackSize = {620, 646};
            return 0;
        case WM_SIZE:
            if (wParam != SIZE_MINIMIZED) Layout();
            return 0;
        case WM_DRAWITEM: {
            auto d = (DRAWITEMSTRUCT*)lParam;
            if (d->CtlType != ODT_BUTTON) break;
            bool tab = d->CtlID >= IDC_TAB_HOME && d->CtlID <= IDC_TAB_LOGS;
            bool active = d->CtlID == IDC_BTN_CONNECT || (tab && d->CtlID == UINT(IDC_TAB_HOME+m_selectedTab))
                || (d->hwndItem == m_allowPc && m_grant == 1)
                || (d->hwndItem == m_tablet && m_grant == 2)
                || (d->hwndItem == m_hBtnToggleCapture && m_inputCapture->IsCapturing());
            HDC dc = d->hDC;
            int saved = SaveDC(dc);
            RECT r = d->rcItem;
            FillRect(dc, &r, tab ? m_hBgBrush : m_hCardBrush);
            SelectObject(dc, GetStockObject(DC_BRUSH));
            SelectObject(dc, GetStockObject(NULL_PEN));
            SetDCBrushColor(dc, active ? m_theme.accent : m_theme.inputBg);
            if (d->itemState & ODS_SELECTED) InflateRect(&r, -2, -2);
            RoundRect(dc, r.left, r.top, r.right, r.bottom, 12, 12);
            SetBkMode(dc, TRANSPARENT);
            SetTextColor(dc, active ? (m_isDark ? RGB(12,24,36) : RGB(255,255,255)) :
                (d->itemState & ODS_DISABLED) ? m_theme.textMuted : m_theme.text);
            SelectObject(dc, m_hFontBold);
            wchar_t name[96];
            GetWindowTextW(d->hwndItem, name, 96);
            DrawTextW(dc, name, -1, &r, DT_CENTER | DT_SINGLELINE | DT_VCENTER);
            if (d->itemState & ODS_FOCUS) { InflateRect(&r, -4, -4); DrawFocusRect(dc, &r); }
            RestoreDC(dc, saved);
            return TRUE;
        }
        case WM_TIMER:
            if (wParam == 1) Ping();
            return 0;
        case WM_APP + 22: {
            if (!m_ping || (ULONGLONG)lParam != m_ping || !m_btManager->IsConnected()) break;
            auto metrics = (wParam <= 100 ? L"Phone  " + std::to_wstring(wParam) + L"%     ·     " : L"")
                + std::to_wstring(GetTickCount64() - m_ping) + L" ms round trip";
            Static_SetText(m_metrics, metrics.c_str());
            m_ping = 0;
            break;
        }
        case WM_APP + 23:
            if (!m_phoneAllowed) m_inputCapture->StopCapture();
            RefreshDirection();
            break;

        case WM_COMMAND: {
            int wmId = LOWORD(wParam);
            int wmEvent = HIWORD(wParam);

            switch (wmId) {
                case IDC_TAB_HOME: case IDC_TAB_SETTINGS: case IDC_TAB_LOGS:
                    SwitchTab(wmId - IDC_TAB_HOME);
                    break;
                case IDC_PAIR:
                    ShellExecuteW(m_hWnd, L"open", L"ms-settings:bluetooth", NULL, NULL, SW_SHOWNORMAL);
                    break;
                case IDC_RADIO_SERVER: case IDC_RADIO_CLIENT:
                    if (wmEvent == BN_CLICKED) {
                        Remember(L"Client", wmId == IDC_RADIO_CLIENT);
                        OnModeChanged();
                    }
                    break;
                case IDC_BTN_REFRESH:
                    RefreshDeviceList();
                    break;

                case IDC_BTN_CONNECT:
                    OnConnectButtonClicked();
                    break;

                case IDC_ALLOW_PC_INPUT: SelectDirection(m_grant == 1 ? 0 : 1); break;
                case IDC_TABLET: SelectDirection(m_grant == 2 ? 0 : 2); break;
                case IDC_STOP_INPUT: SelectDirection(0); break;
                case IDC_BTN_TOGGLE_CAPTURE:
                    OnToggleCaptureClicked();
                    break;

                case IDC_BTN_COPY_LOGS:
                    OnCopyLogs();
                    break;

                case IDC_BTN_CLEAR_LOGS:
                    OnClearLogs();
                    break;

                case IDC_CHECK_ENABLE_LOGGING:
                    if (wmEvent == BN_CLICKED) {
                        OnToggleLogging();
                    }
                    break;

                case IDC_BTN_MINIMIZE_TRAY:
                    ShowWindow(m_hWnd, SW_HIDE);
                    ShowTrayNotification(L"Lapdroid", L"Running in system tray. Right-click icon for quick actions.");
                    break;

                case IDC_BTN_ACT_BACK:     OnSendAction(ACT_BACK); break;
                case IDC_BTN_ACT_HOME:     OnSendAction(ACT_HOME); break;
                case IDC_BTN_ACT_RECENTS:  OnSendAction(ACT_RECENTS); break;
                case IDC_BTN_ACT_NOTIF:    OnSendAction(ACT_NOTIFICATIONS); break;
                case IDC_BTN_ACT_VOLDOWN:    OnSendAction(ACT_VOLUME_DOWN); break;
                case IDC_BTN_ACT_VOLUP:      OnSendAction(ACT_VOLUME_UP); break;
                case IDC_BTN_ACT_MUTE:       OnSendAction(ACT_VOLUME_MUTE); break;
                case IDC_BTN_ACT_PLAY:       OnSendAction(ACT_MEDIA_PLAY_PAUSE); break;
                case IDC_BTN_ACT_LOCK:       OnSendAction(ACT_LOCK_SCREEN); break;
                case IDC_BTN_ACT_SCREENSHOT: OnSendAction(ACT_SCREENSHOT); break;

                // Tray Menu Items
                case IDM_TRAY_OPEN:
                    ShowWindow(m_hWnd, SW_RESTORE);
                    SetForegroundWindow(m_hWnd);
                    break;

                case IDM_TRAY_DISCONNECT:
                    m_btManager->Disconnect();
                    OnModeChanged();
                    break;

                case IDM_TRAY_HOME:    OnSendAction(ACT_HOME); break;
                case IDM_TRAY_BACK:    OnSendAction(ACT_BACK); break;
                case IDM_TRAY_RECENTS: OnSendAction(ACT_RECENTS); break;

                case IDM_TRAY_EXIT:
                    m_reallyClosing = true;
                    RemoveTrayIcon();
                    DestroyWindow(m_hWnd);
                    break;
            }
            break;
        }

        case WM_HSCROLL: {
            if ((HWND)lParam == m_hSliderSensitivity) {
                int pos = (int)SendMessageW(m_hSliderSensitivity, TBM_GETPOS, 0, 0);
                if (LOWORD(wParam) == TB_ENDTRACK) Remember(L"Sensitivity", pos);
                float sens = (float)pos / 10.0f;
                m_inputCapture->SetSensitivity(sens);

                std::wstringstream ss;
                ss << L"Touchpad Sensitivity: " << std::fixed << std::setprecision(1) << sens << L"x";
                Static_SetText(m_hLabelSensitivity, ss.str().c_str());
            }
            break;
        }

        case WM_CONTEXTMENU: {
            ShowTrayMenu();
            return 0;
        }

        case WM_TRAYNOTIFY: {
            UINT uMsg = LOWORD(lParam);
            if (lParam == WM_RBUTTONUP || lParam == WM_RBUTTONDOWN ||
                uMsg == WM_CONTEXTMENU || uMsg == WM_RBUTTONUP || uMsg == WM_RBUTTONDOWN) {
                ShowTrayMenu();
                return 0;
            } else if (lParam == WM_LBUTTONDBLCLK || lParam == WM_LBUTTONUP ||
                       uMsg == NIN_SELECT || uMsg == WM_LBUTTONUP || uMsg == WM_LBUTTONDBLCLK) {
                ShowWindow(m_hWnd, SW_RESTORE);
                SetForegroundWindow(m_hWnd);
                return 0;
            }
            break;
        }

        case WM_APP_LOG_MESSAGE: {
            if (m_selectedTab == 2) UpdateLogView();
            break;
        }

        case WM_APP + 20: { // Status update
            UpdateStatusUI(m_btManager->GetStatus(), m_btManager->GetStatusMessage());
            break;
        }

        case WM_APP + 21: { // Capture update
            UpdateCaptureUI((bool)wParam);
            break;
        }

        case WM_CTLCOLORSTATIC: {
            HDC hdcStatic = (HDC)wParam;
            HWND hCtrl = (HWND)lParam;
            SetBkMode(hdcStatic, TRANSPARENT);

            if (hCtrl == m_hStatusText) {
                if (m_btManager->IsConnected()) {
                    SetTextColor(hdcStatic, m_theme.statusSuccess);
                } else if (m_btManager->GetStatus() == ConnectionStatus::Connecting ||
                           m_btManager->GetStatus() == ConnectionStatus::Listening) {
                    SetTextColor(hdcStatic, m_theme.accent);
                } else {
                    SetTextColor(hdcStatic, m_theme.textMuted);
                }
            } else if (hCtrl == m_hLabelStylusStatus) {
                SetTextColor(hdcStatic, m_theme.text);
            } else if (hCtrl == m_hCheckEnableLogging) {
                SetTextColor(hdcStatic, m_theme.text);
                return (INT_PTR)m_hBgBrush;
            } else {
                SetTextColor(hdcStatic, m_theme.text);
            }

            RECT rc;
            GetWindowRect(hCtrl, &rc);
            POINT pt = { rc.left, rc.top };
            ScreenToClient(hWnd, &pt);

            if (pt.y >= 82) {
                return (INT_PTR)m_hCardBrush;
            }
            return (INT_PTR)m_hBgBrush;
        }

        case WM_CTLCOLORDLG:
            return (INT_PTR)m_hBgBrush;

        case WM_CTLCOLORBTN: {
            HDC hdc = (HDC)wParam;
            SetBkMode(hdc, TRANSPARENT);
            SetTextColor(hdc, m_theme.text);
            return (INT_PTR)m_hCardBrush;
        }

        case WM_CTLCOLOREDIT: {
            HDC hdc = (HDC)wParam;
            HWND hCtrl = (HWND)lParam;
            if (hCtrl == m_hEditLogs) {
                SetBkMode(hdc, OPAQUE);
                SetBkColor(hdc, m_theme.inputBg);
                SetTextColor(hdc, m_isDark ? RGB(140, 235, 150) : RGB(16, 120, 32));
                return (INT_PTR)m_hLogBgBrush;
            }
            SetBkMode(hdc, OPAQUE);
            SetBkColor(hdc, m_theme.inputBg);
            SetTextColor(hdc, m_theme.text);
            return (INT_PTR)m_hInputBrush;
        }

        case WM_CTLCOLORLISTBOX: {
            HDC hdc = (HDC)wParam;
            SetBkMode(hdc, OPAQUE);
            SetBkColor(hdc, m_theme.inputBg);
            SetTextColor(hdc, m_theme.text);
            return (INT_PTR)m_hInputBrush;
        }

        case WM_CLOSE: {
            if (!m_reallyClosing) {
                ShowWindow(m_hWnd, SW_HIDE);
                ShowTrayNotification(L"Lapdroid", L"App is still active in the system tray. Right-click the tray icon to exit.");
                return 0;
            }
            break;
        }

        case WM_DESTROY: {
            KillTimer(hWnd, 1);
            Revoke();
            RemoveTrayIcon();
            PostQuitMessage(0);
            return 0;
        }
    }

    return DefWindowProcW(hWnd, msg, wParam, lParam);
}
