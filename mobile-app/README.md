# TVMonitoring Mobile · MOB01

Ứng dụng Android cho phụ huynh dùng chung Parent API, tài khoản và policy INT01 với Web Dashboard. TV vẫn thực thi chính sách và báo cáo usage. Điện thoại chỉ gửi yêu cầu REST bằng Parent JWT.

## Cấu trúc

- `app/` dùng Expo Router với Stack được bảo vệ, bốn tab và các màn hình phụ.
- `src/session.tsx` quản lý phiên qua React Context và Expo SecureStore. JWT đi kèm địa chỉ máy chủ và hạn dùng. Khôi phục qua `/auth/me`. Lỗi mạng cho phép thử lại. 401 của phiên hiện hành hoặc hết hạn sẽ đăng xuất. Không lưu mật khẩu.
- `src/services/api.ts` chứa Axios, timeout, phân trang và các endpoint dưới `/api/v1`.
- `src/types` và `src/utils` chứa kiểu dữ liệu, validation và định dạng. Ngày sử dụng giữ nguyên theo TV, mỗi truy vấn tối đa 31 ngày.
- `src/devices.tsx`, `Overview.tsx`, `Policies.tsx`, `Reports.tsx` hiển thị dữ liệu thực. Biểu đồ dùng thanh React Native. `ui.tsx`, `theme.tsx` và `hooks.ts` dùng chung.
- `tests/` dùng Node Test Runner cho logic thuần TypeScript.

## Chuẩn bị từ VS Code trên Windows

Dùng Node.js hỗ trợ chạy TypeScript trực tiếp (đã kiểm tra với Node 26.15.1, npm 11), Expo SDK 58, Android SDK có platform-tools và emulator. Dùng Expo Go tương thích SDK 58. Không cần Expo CLI global, eject hay prebuild.

Từ thư mục gốc repository trong PowerShell:

```powershell
Set-Location mobile-app
npm.cmd ci
if (!(Test-Path .env)) { Copy-Item .env.example .env }
```

Khởi động Backend theo `../backend/README.md` trên cổng 8080. Trong `.env` chỉ đặt địa chỉ gốc, không thêm `/api/v1`.

- AVD Android dùng `EXPO_PUBLIC_API_BASE_URL=http://10.0.2.2:8080`.
- Điện thoại thật dùng địa chỉ máy chủ có thể truy cập từ mạng của điện thoại. Ưu tiên HTTPS. HTTP chỉ dành cho development trong mạng thử nghiệm tin cậy.
- Bản phát hành phải đặt URL HTTPS trước khi bundle, ví dụ `EXPO_PUBLIC_API_BASE_URL=https://api.example.org`. Nếu thiếu cấu hình an toàn, ứng dụng từ chối kết nối. Không đưa secret vào biến EXPO_PUBLIC.
- Khởi động lại Metro sau khi thay đổi URL. Địa chỉ Metro và địa chỉ REST API là hai cấu hình khác nhau.

## Chạy trên TVMonitoringMobile

```powershell
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
$adb = "$env:ANDROID_HOME\platform-tools\adb.exe"
$emu = "$env:ANDROID_HOME\emulator\emulator.exe"
& $emu -list-avds
& $adb devices -l
# Chỉ khởi động nếu TVMonitoringMobile chưa chạy
Start-Process -FilePath $emu -ArgumentList '-avd','TVMonitoringMobile','-gpu','swiftshader','-no-snapshot-load'
```

Đợi hiện màn hình chính. Xác định serial theo tên AVD, tránh mở trên Android TV.

```powershell
$phones = @(& $adb devices | ForEach-Object {
  if ($_ -match '^(emulator-\d+)\s+device$') {
    $serial = $Matches[1]
    if ((& $adb -s $serial emu avd name | Select-Object -First 1) -eq 'TVMonitoringMobile') { $serial }
  }
})
if ($phones.Count -ne 1) { throw 'Cần đúng một TVMonitoringMobile đang online' }
$env:ANDROID_SERIAL = $phones[0]
npx.cmd expo start --go --localhost --port 8093
```

Trong terminal Metro nhấn Shift+A và chọn TVMonitoringMobile. Khi chỉ có một điện thoại, có thể thêm `--android`. Nếu Expo Go đã cài, có thể dùng terminal khác với biến SDK và serial tương ứng:

```powershell
& $adb -s $env:ANDROID_SERIAL reverse tcp:8093 tcp:8093
& $adb -s $env:ANDROID_SERIAL shell am start -a android.intent.action.VIEW -d exp://127.0.0.1:8093 host.exp.exponent
```

Địa chỉ loopback trên chỉ dùng cho Metro qua ADB reverse. Backend của AVD vẫn là 10.0.2.2.

## Kiểm tra

```powershell
npm.cmd run typecheck
npm.cmd run lint
npm.cmd test
npx.cmd expo install --check
npx.cmd --yes expo-doctor
npm.cmd run export:android
```

Export tạo bundle Hermes trong dist, không tạo APK. Kiểm tra thủ công bằng tài khoản và TV thử nghiệm được phép:

1. Đăng ký hoặc đăng nhập, đóng mở ứng dụng và kiểm tra khôi phục. Đổi giao diện ở Tài khoản.
2. Tạo mã 6 chữ số, nhập trên TV trước hạn, tải lại danh sách và đối chiếu chi tiết cùng inventory.
3. So sánh thống kê hôm nay và 7 ngày với Web. Kiểm tra ngày thiết bị và các bộ lọc vi phạm.
4. Tạo giới hạn trên Mobile. Tải lại Web và đồng bộ Agent. Sửa và tắt trên TV, đồng bộ và kéo làm mới Mobile.
5. Giữ form sửa trên Mobile, sửa cùng policy ở Web rồi lưu trên Mobile. Kiểm tra HTTP 409, danh sách mới và không tự động ghi đè. Thử xóa và xác nhận trên thiết bị thử.
6. Thử ngắt Backend và kết nối lại. Không gửi lại thao tác chưa rõ kết quả trước khi tải lại dữ liệu. Đăng xuất và kiểm tra không quay lại trang được bảo vệ.

## Xử lý sự cố và giới hạn

- Kiểm tra từ Windows bằng `Invoke-RestMethod http://localhost:8080/api/v1/health`. Nếu lỗi, kiểm tra Backend và kết nối mạng. Không tắt xác thực TLS hoặc Spring Security.
- Nếu ADB offline, đợi boot hoàn tất, chạy `& $adb devices -l`, kết nối lại đúng emulator bằng `& $adb -s $env:ANDROID_SERIAL reconnect`. Không wipe dữ liệu. Nếu màn hình đen, khởi động lại riêng AVD điện thoại với tham số GPU trên.
- Nếu Metro giữ cache cũ dùng `npx.cmd expo start --go --clear`. Không lưu pairing code vào file. Khi sao chép mã, hãy lưu ý clipboard của hệ điều hành.
- Phiên bản này không có refresh token, hàng đợi mutation offline hay điều khiển TV. Thay đổi được lưu trên máy chủ trước khi TV đồng bộ. Liên lạc gần đây không cho biết trạng thái nguồn. Vi phạm không chứng minh overlay đã chặn ứng dụng. Theme thủ công chỉ giữ trong phiên.
- Danh sách ứng dụng, policy và usage tải lần lượt các trang API để lọc và tổng hợp trong bộ nhớ. Lịch sử vi phạm phân trang trực tiếp trên máy chủ.
