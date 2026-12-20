#include "bluetooth_manager.h"
#include "protocol.h"
#include "logger.h"
#include <sstream>
#include <iomanip>
#include <iostream>

// Only advertise and resolve Lapdroid, never an unrelated serial device.
static const GUID BT_SerialPortServiceClass_UUID = {
    0xf84c8412, 0x03b3, 0x4f90, {0xbd,0x35,0x4f,0x2d,0xcd,0xf0,0x1b,0xe1}
};

static SOCKET SecureSocket() {
    SOCKET s = socket(AF_BTH, SOCK_STREAM, BTHPROTO_RFCOMM);
    if (s == INVALID_SOCKET) return s;
    ULONG required = TRUE;
    for (int option : {int(SO_BTH_AUTHENTICATE), int(SO_BTH_ENCRYPT)}) {
        if (setsockopt(s, SOL_RFCOMM, option, reinterpret_cast<char*>(&required), sizeof(required))) {
            closesocket(s);
            return INVALID_SOCKET;
        }
    }
    return s;
}

std::wstring FormatBthAddress(BTH_ADDR address) {
    std::wstringstream ss;
    for (int i = 5; i >= 0; --i) {
        uint8_t byte = (uint8_t)((address >> (i * 8)) & 0xFF);
        ss << std::hex << std::uppercase << std::setw(2) << std::setfill(L'0') << (int)byte;
        if (i > 0) ss << L":";
    }
    return ss.str();
}

std::wstring FormatWsaError(int err) {
    switch (err) {
        case 10049: return L"WSAEADDRNOTAVAIL (Cannot assign requested address)";
        case 10050: return L"WSAENETDOWN (Network is down)";
        case 10051: return L"WSAENETUNREACH (Network unreachable)";
        case 10054: return L"WSAECONNRESET (Connection reset by peer)";
        case 10060: return L"WSAETIMEDOUT (Connection timed out - phone unreachable)";
        case 10061: return L"WSAECONNREFUSED (Connection refused - app not listening on phone)";
        case 10065: return L"WSAEHOSTUNREACH (No route to host)";
        default:    return L"Error " + std::to_wstring(err);
    }
}

BluetoothManager::BluetoothManager()
    : m_serverSocket(INVALID_SOCKET)
    , m_clientSocket(INVALID_SOCKET)
    , m_status(ConnectionStatus::Disconnected)
    , m_statusMessage(L"Disconnected")
    , m_connectedDeviceName(L"")
    , m_running(false)
    , m_serviceRegistered(false)
{
    ZeroMemory(&m_serviceRecord, sizeof(m_serviceRecord));
}

BluetoothManager::~BluetoothManager() {
    Cleanup();
}

bool BluetoothManager::Initialize() {
    WSADATA wsaData;
    int err = WSAStartup(MAKEWORD(2, 2), &wsaData);
    if (err != 0) {
        LOG_ERROR(L"Bluetooth", L"WSAStartup failed with error " + std::to_wstring(err));
        SetStatus(ConnectionStatus::Error, L"WSAStartup failed");
        return false;
    }
    m_initialized = true;
    LOG_INFO(L"Bluetooth", L"Winsock 2.2 Bluetooth subsystem initialized");
    return true;
}

void BluetoothManager::Cleanup() {
    if (!m_initialized) return;
    Disconnect();
    WSACleanup();
    m_initialized = false;
}

void BluetoothManager::SetStatus(ConnectionStatus status, const std::wstring& msg) {
    {
        std::lock_guard<std::mutex> lock(m_stateMutex);
        m_statusMessage = msg;
        m_status = status;
    }
    if (m_statusCb) {
        m_statusCb(status, msg);
    }
}

std::vector<BluetoothDeviceInfo> BluetoothManager::GetPairedDevices() {
    std::vector<BluetoothDeviceInfo> devices;
    LOG_INFO(L"Bluetooth", L"Querying paired Bluetooth devices...");

    BLUETOOTH_DEVICE_SEARCH_PARAMS searchParams;
    ZeroMemory(&searchParams, sizeof(searchParams));
    searchParams.dwSize = sizeof(BLUETOOTH_DEVICE_SEARCH_PARAMS);
    searchParams.fReturnAuthenticated = TRUE;  // Paired devices
    searchParams.fReturnRemembered     = TRUE;
    searchParams.fReturnUnknown        = FALSE;
    searchParams.fReturnConnected      = TRUE;
    searchParams.fIssueInquiry         = FALSE; // Fast cached query
    searchParams.cTimeoutMultiplier    = 2;
    searchParams.hRadio                = NULL;

    BLUETOOTH_DEVICE_INFO deviceInfo;
    ZeroMemory(&deviceInfo, sizeof(deviceInfo));
    deviceInfo.dwSize = sizeof(BLUETOOTH_DEVICE_INFO);

    HBLUETOOTH_DEVICE_FIND hFind = BluetoothFindFirstDevice(&searchParams, &deviceInfo);
    if (hFind != NULL) {
        do {
            if (!deviceInfo.fAuthenticated) continue;
            BluetoothDeviceInfo info;
            info.name = deviceInfo.szName;
            info.address = deviceInfo.Address.ullLong;
            info.addressStr = FormatBthAddress(info.address);
            info.isConnected = deviceInfo.fConnected ? true : false;
            info.isRemembered = deviceInfo.fRemembered ? true : false;
            devices.push_back(info);
            LOG_INFO(L"Bluetooth", L"Found paired device: " + info.name + L" [" + info.addressStr + L"]");
        } while (BluetoothFindNextDevice(hFind, &deviceInfo));
        BluetoothFindDeviceClose(hFind);
    }

    if (devices.empty()) {
        LOG_WARN(L"Bluetooth", L"No paired Bluetooth devices discovered in Windows Settings.");
    } else {
        LOG_INFO(L"Bluetooth", L"Found total " + std::to_wstring(devices.size()) + L" paired device(s)");
    }

    return devices;
}

bool BluetoothManager::StartServer(ULONG port) {
    Disconnect();

    LOG_INFO(L"Bluetooth", L"Creating RFCOMM server socket...");
    m_serverSocket = SecureSocket();
    if (m_serverSocket == INVALID_SOCKET) {
        int err = WSAGetLastError();
        LOG_ERROR(L"Bluetooth", L"Failed to create RFCOMM socket: " + FormatWsaError(err));
        SetStatus(ConnectionStatus::Error, L"Failed to create RFCOMM socket");
        return false;
    }

    auto& sa = m_local;
    ZeroMemory(&sa, sizeof(sa));
    sa.addressFamily = AF_BTH;
    sa.btAddr = 0; // Local radio
    sa.port = (port == 0) ? BT_PORT_ANY : port;

    if (::bind(m_serverSocket, (SOCKADDR*)&sa, sizeof(sa)) == SOCKET_ERROR) {
        int err = WSAGetLastError();
        LOG_ERROR(L"Bluetooth", L"Failed to bind RFCOMM socket: " + FormatWsaError(err));
        closesocket(m_serverSocket);
        m_serverSocket = INVALID_SOCKET;
        SetStatus(ConnectionStatus::Error, L"Failed to bind socket");
        return false;
    }

    // Determine allocated port/channel
    int saLen = sizeof(sa);
    if (getsockname(m_serverSocket, (SOCKADDR*)&sa, &saLen) == SOCKET_ERROR) {
        int err = WSAGetLastError();
        LOG_ERROR(L"Bluetooth", L"getsockname failed: " + FormatWsaError(err));
        closesocket(m_serverSocket);
        m_serverSocket = INVALID_SOCKET;
        SetStatus(ConnectionStatus::Error, L"Failed to get socket name");
        return false;
    }

    LOG_INFO(L"Bluetooth", L"RFCOMM server bound to channel/port " + std::to_wstring(sa.port));

    if (listen(m_serverSocket, 1) == SOCKET_ERROR) {
        int err = WSAGetLastError();
        LOG_ERROR(L"Bluetooth", L"listen failed: " + FormatWsaError(err));
        closesocket(m_serverSocket);
        m_serverSocket = INVALID_SOCKET;
        SetStatus(ConnectionStatus::Error, L"Failed to listen on socket");
        return false;
    }

    // Register SDP service
    ZeroMemory(&m_serviceRecord, sizeof(m_serviceRecord));
    m_serviceRecord.dwSize = sizeof(m_serviceRecord);
    m_serviceRecord.lpszServiceInstanceName = (LPWSTR)L"Lapdroid_Bridge";
    m_serviceRecord.lpszComment = (LPWSTR)L"Lapdroid - Windows to Android Bluetooth Input Bridge";
    m_serviceRecord.lpServiceClassId = (LPGUID)&BT_SerialPortServiceClass_UUID;
    m_serviceRecord.dwNumberOfCsAddrs = 1;

    auto& csAddr = m_endpoint;
    ZeroMemory(&csAddr, sizeof(csAddr));
    csAddr.LocalAddr.lpSockaddr = (LPSOCKADDR)&sa;
    csAddr.LocalAddr.iSockaddrLength = sizeof(sa);
    csAddr.iSocketType = SOCK_STREAM;
    csAddr.iProtocol = BTHPROTO_RFCOMM;

    m_serviceRecord.lpcsaBuffer = &csAddr;

    if (WSASetServiceW(&m_serviceRecord, RNRSERVICE_REGISTER, 0) == SOCKET_ERROR) {
        int err = WSAGetLastError();
        closesocket(m_serverSocket);
        m_serverSocket = INVALID_SOCKET;
        SetStatus(ConnectionStatus::Error, L"Bluetooth registration failed: " + FormatWsaError(err));
        return false;
    } else {
        m_serviceRegistered = true;
        LOG_INFO(L"Bluetooth", L"SDP service record 'Lapdroid_Bridge' published successfully");
    }

    m_running = true;
    SetStatus(ConnectionStatus::Listening, L"Waiting for Android phone to connect...");
    LOG_INFO(L"Bluetooth", L"Server is active and waiting for Android phone connection...");

    m_serverThread = std::thread(&BluetoothManager::ServerThreadProc, this);
    return true;
}

void BluetoothManager::ServerThreadProc() {
    SOCKADDR_BTH clientAddr;
    int addrLen = sizeof(clientAddr);
    ZeroMemory(&clientAddr, sizeof(clientAddr));

    SOCKET clientSock = accept(m_serverSocket, (SOCKADDR*)&clientAddr, &addrLen);
    if (clientSock == INVALID_SOCKET) {
        if (m_running) {
            LOG_INFO(L"Bluetooth", L"Server accept thread stopped");
            SetStatus(ConnectionStatus::Disconnected, L"Server stopped");
        }
        return;
    }

    if (!m_running) { closesocket(clientSock); return; }
    m_clientSocket = clientSock;
    StartSender();
    { std::lock_guard<std::mutex> lock(m_stateMutex);
      m_connectedDeviceName = FormatBthAddress(clientAddr.btAddr); }

    LOG_INFO(L"Bluetooth", L"Incoming client connection accepted from " + m_connectedDeviceName);
    std::wstring msg = L"Connected to " + m_connectedDeviceName;
    SetStatus(ConnectionStatus::Connected, msg);

    // Launch receive thread
    m_receiveThread = std::thread(&BluetoothManager::ReceiveThreadProc, this);
}

bool BluetoothManager::ConnectToDevice(BTH_ADDR address) {
    Disconnect();

    m_running = true;
    SetStatus(ConnectionStatus::Connecting, L"Connecting to " + FormatBthAddress(address) + L"...");
    LOG_INFO(L"Bluetooth", L"Launching asynchronous connection thread to " + FormatBthAddress(address) + L"...");

    if (m_connectThread.joinable()) {
        m_connectThread.join();
    }
    m_connectThread = std::thread(&BluetoothManager::ConnectThreadProc, this, address);
    return true;
}

void BluetoothManager::ConnectThreadProc(BTH_ADDR address) {
    std::wstring addrStr = FormatBthAddress(address);
    LOG_INFO(L"Bluetooth", L"[ConnectThread] Target device: " + addrStr);

    SOCKET sock = INVALID_SOCKET;
    bool connected = false;

    // Strategy 1: Connect via SDP SPP UUID (port = 0 / BT_PORT_ANY)
    LOG_INFO(L"Bluetooth", L"[ConnectThread] Strategy 1: Attempting SDP SPP UUID resolution...");
    sock = SecureSocket();
    if (sock != INVALID_SOCKET) {
        SOCKADDR_BTH sa;
        ZeroMemory(&sa, sizeof(sa));
        sa.addressFamily = AF_BTH;
        sa.btAddr = address;
        sa.serviceClassId = BT_SerialPortServiceClass_UUID;
        sa.port = 0; // Trigger Winsock SDP lookup

        if (connect(sock, (SOCKADDR*)&sa, sizeof(sa)) == 0) {
            connected = true;
            LOG_INFO(L"Bluetooth", L"[ConnectThread] Successfully connected via SDP SPP UUID!");
        } else {
            int err = WSAGetLastError();
            LOG_WARN(L"Bluetooth", L"[ConnectThread] SDP connect failed: " + FormatWsaError(err));
            closesocket(sock);
            sock = INVALID_SOCKET;
        }
    }

    if (!m_running) {
        if (sock != INVALID_SOCKET) closesocket(sock);
        LOG_INFO(L"Bluetooth", L"[ConnectThread] Connection cancelled by user");
        return;
    }

    if (connected && sock != INVALID_SOCKET) {
        m_clientSocket = sock;
        StartSender();
        { std::lock_guard<std::mutex> lock(m_stateMutex); m_connectedDeviceName = addrStr; }
        SetStatus(ConnectionStatus::Connected, L"Connected to " + m_connectedDeviceName);
        LOG_INFO(L"Bluetooth", L"Link established with Android phone. Ready for input capture (F12).");
        m_receiveThread = std::thread(&BluetoothManager::ReceiveThreadProc, this);
    } else {
        LOG_ERROR(L"Bluetooth", L"Connection failed. Please ensure Lapdroid is running on Android in Server Mode or paired properly.");
        SetStatus(ConnectionStatus::Error, L"Connection failed (check Android app)");
    }
}

void BluetoothManager::ReceiveThreadProc() {
    uint8_t buffer[2048];
    size_t bufferLen = 0;
    LOG_INFO(L"Bluetooth", L"Receive thread started");

    while (m_running && m_clientSocket != INVALID_SOCKET) {
        int bytesRead = recv(m_clientSocket, (char*)(buffer + bufferLen), (int)(sizeof(buffer) - bufferLen), 0);
        if (bytesRead > 0) {
            bufferLen += (size_t)bytesRead;

            size_t offset = 0;
            while (offset + 4 <= bufferLen) {
                if (buffer[offset] != PROTOCOL_MAGIC_0 || buffer[offset + 1] != PROTOCOL_MAGIC_1) {
                    offset++;
                    continue;
                }

                uint8_t type = buffer[offset + 2];
                uint8_t payloadLen = buffer[offset + 3];
                size_t totalPacketLen = 4 + (size_t)payloadLen + 1; // Header(4) + Payload + Checksum(1)

                if (offset + totalPacketLen > bufferLen) {
                    // Incomplete packet, wait for more bytes
                    break;
                }

                uint8_t checksum = buffer[offset + totalPacketLen - 1];
                uint8_t calculated = CalcChecksum(type, payloadLen, &buffer[offset + 4]);

                if (checksum == calculated) {
                    // Dispatch decoded packet
                    if (m_packetCb) {
                        m_packetCb(type, &buffer[offset + 4], payloadLen);
                    }
                    if (m_dataCb) {
                        m_dataCb(&buffer[offset], totalPacketLen);
                    }
                }

                offset += totalPacketLen;
            }

            if (offset > 0) {
                size_t remaining = bufferLen - offset;
                if (remaining > 0) {
                    memmove(buffer, buffer + offset, remaining);
                }
                bufferLen = remaining;
            }
        } else if (bytesRead == 0 || bytesRead == SOCKET_ERROR) {
            LOG_INFO(L"Bluetooth", L"Connection closed by remote device or lost");
            break;
        }
    }

    if (m_running.exchange(false)) {
        { std::lock_guard<std::mutex> lock(m_sendMutex); m_ready.notify_all(); }
        SetStatus(ConnectionStatus::Disconnected, L"Connection lost");
    }
}

void BluetoothManager::Disconnect() {
    m_running = false;

    if (m_serviceRegistered) {
        WSASetServiceW(&m_serviceRecord, RNRSERVICE_DELETE, 0);
        m_serviceRegistered = false;
        LOG_INFO(L"Bluetooth", L"SDP service record unregistered");
    }

    { std::lock_guard<std::mutex> lock(m_sendMutex); m_ready.notify_all(); }
    if (m_clientSocket != INVALID_SOCKET) shutdown(m_clientSocket, SD_BOTH);

    if (m_serverSocket != INVALID_SOCKET) {
        closesocket(m_serverSocket);
        m_serverSocket = INVALID_SOCKET;
    }

    if (m_connectThread.joinable()) {
        m_connectThread.join();
    }
    if (m_serverThread.joinable()) {
        m_serverThread.join();
    }
    if (m_clientSocket != INVALID_SOCKET) shutdown(m_clientSocket, SD_BOTH);
    if (m_sender.joinable()) m_sender.join();
    if (m_receiveThread.joinable()) {
        m_receiveThread.join();
    }

    SOCKET old = m_clientSocket.exchange(INVALID_SOCKET);
    if (old != INVALID_SOCKET) closesocket(old);
    { std::lock_guard<std::mutex> lock(m_sendMutex); m_queue.clear(); }
    SetStatus(ConnectionStatus::Disconnected, L"Disconnected");
    LOG_INFO(L"Bluetooth", L"BluetoothManager disconnected and cleaned up");
}

bool BluetoothManager::SendPacket(uint8_t type, const void* payload, uint8_t length) {
    if (m_clientSocket == INVALID_SOCKET || m_status != ConnectionStatus::Connected) {
        return false;
    }

    uint8_t packet[260];
    packet[0] = PROTOCOL_MAGIC_0;
    packet[1] = PROTOCOL_MAGIC_1;
    packet[2] = type;
    packet[3] = length;

    if (length > 0 && payload != nullptr) {
        memcpy(&packet[4], payload, length);
    }

    uint8_t cs = CalcChecksum(type, length, (const uint8_t*)payload);
    packet[4 + length] = cs;

    size_t totalLen = 4 + length + 1;
    return SendRaw(packet, totalLen);
}

bool BluetoothManager::SendRaw(const uint8_t* data, size_t length) {
    if (m_clientSocket == INVALID_SOCKET || m_status != ConnectionStatus::Connected) {
        return false;
    }

    std::lock_guard<std::mutex> lock(m_sendMutex);
    if (!m_running || !IsConnected()) return false;
    // Keep Bluetooth writes out of low-level keyboard and mouse hooks.
    if (m_queue.size() >= 256) {
        shutdown(m_clientSocket, SD_BOTH);
        return false;
    }
    m_queue.emplace_back(data, data + length);
    m_ready.notify_one();
    return true;
}

void BluetoothManager::StartSender() {
    m_sender = std::thread([this] {
        while (m_running) {
            std::unique_lock<std::mutex> lock(m_sendMutex);
            m_ready.wait(lock, [this] { return !m_running || !m_queue.empty(); });
            if (!m_running) return;
            auto packet = std::move(m_queue.front());
            m_queue.pop_front();
            lock.unlock();
            size_t offset = 0;
            while (offset < packet.size()) {
                int n = send(m_clientSocket, (const char*)packet.data() + offset,
                             (int)(packet.size() - offset), 0);
                if (n <= 0) { shutdown(m_clientSocket, SD_BOTH); return; }
                offset += n;
            }
        }
    });
}
