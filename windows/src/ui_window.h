#ifndef UI_WINDOW_H
#define UI_WINDOW_H

#include <winsock2.h>
#include <windows.h>
#include <commctrl.h>
#include <string>
#include <vector>
#include "bluetooth_manager.h"
#include "input_capture.h"
#include "stylus_injector.h"
#include "pc_input.h"

struct ThemeColors {
    bool isDark;
    COLORREF bg;
    COLORREF cardBg;
    COLORREF cardBorder;
    COLORREF inputBg;
    COLORREF text;
    COLORREF textMuted;
    COLORREF textTitle;
    COLORREF accent;
    COLORREF statusSuccess;
    COLORREF statusError;
};

class MainWindow {
public:
    MainWindow(HINSTANCE hInstance, BluetoothManager* btManager, InputCapture* inputCapture);
    ~MainWindow();

    bool Create();
    void Show(int nCmdShow);
    HWND GetHwnd() const { return m_hWnd; }

    static LRESULT CALLBACK WndProc(HWND hWnd, UINT msg, WPARAM wParam, LPARAM lParam);

private:
    LRESULT HandleMessage(HWND hWnd, UINT msg, WPARAM wParam, LPARAM lParam);

    // Theme support
    bool DetectWindowsDarkMode();
    void ApplyTheme(bool isDark);
    void ApplyDwmDarkMode(bool isDark);

    // Initialization & UI creation
    void CreateControls();
    void ApplyModernFonts();
    void RefreshDeviceList();
    void SetupTrayIcon();
    void RemoveTrayIcon();
    void UpdateTrayTooltip();
    void ShowTrayMenu();
    void ShowTrayNotification(const std::wstring& title, const std::wstring& msg);

    // Tab & Log management
    void SwitchTab(int tabIndex);
    void OnCopyLogs();
    void OnClearLogs();
    void OnToggleLogging();
    void UpdateLogView();
    void DrawCards(HDC hdc);
    void Layout();
    void RefreshDirection();
    void SelectDirection(int mode);
    void Revoke();
    void Ping();
    HWND m_tabs[3]{}, m_heading{}, m_help{}, m_metrics{}, m_tablet{}, m_stop{}, m_pair{};
    HWND m_actionsTitle{}, m_connectionTitle{}, m_roleTitle{};
    std::mutex m_gate;
    std::atomic<int> m_grant{0};
    std::atomic<bool> m_phoneAllowed{false};
    ULONGLONG m_ping = 0;
    int m_height = 0;
    int m_width = 0;

    // Command handlers
    void OnConnectButtonClicked();
    void OnToggleCaptureClicked();
    void OnModeChanged();
    void OnSendAction(uint8_t action);
    void UpdateStatusUI(ConnectionStatus status, const std::wstring& msg);
    void UpdateCaptureUI(bool isCapturing);

    HINSTANCE m_hInstance;
    HWND m_hWnd;
    BluetoothManager* m_btManager;
    InputCapture* m_inputCapture;
    PcInput m_pcInput;
    HWND m_allowPc = NULL;

    StylusInjector m_stylusInjector;

    // Tabs
    int m_selectedTab;
    std::vector<HWND> m_controlsTabHwnds, m_advanced;
    std::vector<HWND> m_logsTabHwnds;

    // Controls tab elements
    HWND m_hRadioServer;
    HWND m_hRadioClient;

    HWND m_hComboDevices;
    HWND m_hBtnRefresh;
    HWND m_hBtnConnect;
    HWND m_hBtnToggleCapture;
    HWND m_hSliderSensitivity;
    HWND m_hLabelSensitivity;
    HWND m_hStatusText;
    HWND m_hLabelStylusStatus;
    HWND m_hBtnMinimizeTray;

    // Action buttons
    HWND m_hBtnBack;
    HWND m_hBtnHome;
    HWND m_hBtnRecents;
    HWND m_hBtnNotif;
    HWND m_hBtnVolUp;
    HWND m_hBtnVolDown;
    HWND m_hBtnMute;
    HWND m_hBtnPlay;
    HWND m_hBtnLock;
    HWND m_hBtnScreenshot;

    // Logs tab elements
    HWND m_hEditLogs;
    HWND m_hBtnCopyLogs;
    HWND m_hBtnClearLogs;
    HWND m_hCheckEnableLogging;

    // Fonts & Graphics
    HFONT m_hFontTitle;
    HFONT m_hFontNormal;
    HFONT m_hFontBold;
    HFONT m_hFontStatus;
    HFONT m_hFontLog;
    HBRUSH m_hBgBrush;
    HBRUSH m_hCardBrush;
    HBRUSH m_hInputBrush;
    HBRUSH m_hLogBgBrush;
    HPEN m_hCardBorderPen;
    HICON m_hAppIcon;
    HICON m_hTrayIcon;

    // Theme state
    ThemeColors m_theme;
    bool m_isDark;

    // Tray icon data
    NOTIFYICONDATAW m_nid;
    bool m_trayAdded;
    bool m_reallyClosing;
    UINT m_uTaskbarRestartMsg;

    std::vector<BluetoothDeviceInfo> m_cachedDevices;
};

#endif // UI_WINDOW_H
