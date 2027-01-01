// Local-only radio experiment. No ICS, NAT, forwarding or firewall changes.
#include <windows.h>
#include <bcrypt.h>
#include <winrt/Windows.Foundation.h>
#include <winrt/Windows.Devices.WiFiDirect.h>
#include <winrt/Windows.Security.Credentials.h>
#include <winrt/Windows.Devices.Enumeration.h>
#include <array>
#include <iostream>
#include <memory>
#include <mutex>
#include <string>

using namespace winrt;
using namespace Windows::Devices::WiFiDirect;
using Windows::Security::Credentials::PasswordCredential;

// A bounded laboratory admission slot. One explicitly approved station;
// no automatic Windows pairing of unknown devices. Freenet admission remains pinned separately.
struct StationSlot {
    std::mutex mutex;
    WiFiDirectConnectionRequest pending{nullptr};
    WiFiDirectDevice peer{nullptr};
    bool accepting=false;
    bool stopped=false;
};

static std::wstring random_hex(size_t count) {
    std::array<unsigned char, 32> bytes{};
    if (count > bytes.size() || BCryptGenRandom(nullptr, bytes.data(),
            static_cast<ULONG>(count), BCRYPT_USE_SYSTEM_PREFERRED_RNG) < 0)
        throw std::runtime_error("OS random generator failed");
    constexpr wchar_t alphabet[] = L"0123456789abcdef";
    std::wstring result;
    for (size_t i = 0; i < count; ++i) {
        result += alphabet[bytes[i] >> 4];
        result += alphabet[bytes[i] & 15];
    }
    SecureZeroMemory(bytes.data(), bytes.size());
    return result;
}

int wmain(int argc, wchar_t** argv) {
    try {
        init_apartment(apartment_type::multi_threaded);
        WiFiDirectAdvertisementPublisher publisher;
        if (argc == 2 && std::wstring(argv[1]) == L"--check") {
            WiFiDirectConnectionListener listener;
            std::wcout << L"WinRT publisher and connection listener APIs available (not broadcasting)\n";
            return 0;
        }
        if (argc != 2 || std::wstring(argv[1]) != L"--start-private-lab") {
            std::wcerr << L"Usage: private_ap --check | --start-private-lab\n";
            return 2;
        }
        std::wcout << L"Only start after validating guest-interface firewall, no ICS or forwarding, "
                      L"and subnet isolation. Type LAB to proceed: " << std::flush;
        std::wstring response;
        if (!std::getline(std::wcin, response) || response != L"LAB") return 3;
        auto advertisement = publisher.Advertisement();
        advertisement.IsAutonomousGroupOwnerEnabled(true);
        auto legacy = advertisement.LegacySettings();
        legacy.IsEnabled(true);
        auto ssid = L"FreeMesh-Lab-" + random_hex(4);
        auto passphrase = random_hex(16);
        legacy.Ssid(hstring(ssid));
        PasswordCredential credential;
        credential.Password(hstring(passphrase));
        legacy.Passphrase(credential);
        auto slot=std::make_shared<StationSlot>();
        WiFiDirectConnectionListener listener;
        auto requestToken=listener.ConnectionRequested([slot](auto const&, WiFiDirectConnectionRequestedEventArgs const& args){
            try {
                auto request=args.GetConnectionRequest();
                std::lock_guard lock(slot->mutex);
                if(slot->peer && slot->peer.ConnectionStatus()==WiFiDirectConnectionStatus::Disconnected) slot->peer=nullptr;
                if(slot->stopped||slot->accepting||slot->pending||slot->peer){request.Close();return;}
                slot->pending=request;
                std::wcout << L"A station requested association. Only approve the expected private test phone: type ACCEPT.\n" << std::flush;
            } catch(hresult_error const& e) {
                std::wcerr << L"Connection request failed: " << static_cast<unsigned long>(e.code().value) << L"\n";
            }
        });
        publisher.Start();
        for (int i = 0; i < 50 && publisher.Status() == WiFiDirectAdvertisementPublisherStatus::Created; ++i)
            Sleep(200);
        if (publisher.Status() != WiFiDirectAdvertisementPublisherStatus::Started) {
            publisher.Stop();
            listener.ConnectionRequested(requestToken);
            std::wcerr << L"AP failed to start. No mesh route published.\n";
            return 4;
        }
        std::wcout << L"Local-only lab SSID: " << ssid << L"\nOne-session password: " << passphrase
                  << L"\nType ACCEPT for the expected station, DECLINE to refuse, or press Enter to stop the AP.\n" << std::flush;
        SecureZeroMemory(passphrase.data(), passphrase.size() * sizeof(wchar_t));
        while(std::getline(std::wcin,response) && !response.empty()){
            if(response!=L"ACCEPT" && response!=L"DECLINE")continue;
            WiFiDirectConnectionRequest request{nullptr};
            {
                std::lock_guard lock(slot->mutex);
                if(!slot->pending){std::wcout << L"No pending private station request.\n";continue;}
                request=slot->pending;slot->pending=nullptr;slot->accepting=true;
            }
            if(response==L"ACCEPT"){
                try{
                    auto device=WiFiDirectDevice::FromIdAsync(request.DeviceInformation().Id()).get();
                    if(device){
                        std::lock_guard lock(slot->mutex);
                        slot->peer=device;
                        std::wcout << L"Station object retained for connection lifetime.\n";
                    }else std::wcout << L"Station not available.\n";
                }catch(hresult_error const& e){std::wcerr << L"Station acceptance failed: " << static_cast<unsigned long>(e.code().value) << L"\n";}
            }
            request.Close();
            {std::lock_guard lock(slot->mutex);slot->accepting=false;}
        }
        listener.ConnectionRequested(requestToken);
        {
            std::lock_guard lock(slot->mutex);slot->stopped=true;
            if(slot->pending)slot->pending.Close();slot->pending=nullptr;
            if(slot->peer)slot->peer.Close();slot->peer=nullptr;
        }
        publisher.Stop();
        return 0;
    } catch (hresult_error const& e) {
        std::wcerr << L"WinRT failure: " << static_cast<unsigned long>(e.code().value) << L"\n";
        return 1;
    } catch (std::exception const&) {
        std::wcerr << L"Radio helper failed.\n";
        return 1;
    }
}
