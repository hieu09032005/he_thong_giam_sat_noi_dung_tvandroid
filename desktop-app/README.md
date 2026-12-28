# TVMonitoring Desktop · DESK01

Ứng dụng Windows x64 cho phụ huynh quản lý TV đã ghép nối qua Parent REST API. Desktop chạy độc lập với Web Dashboard và không kết nối MySQL. Backend lưu chính sách INT01. Android TV Agent nhận và thực thi ở lần đồng bộ tiếp theo.

## Cài đặt và chạy

Mở PowerShell trong VS Code tại thư mục repository. Môi trường kiểm tra dùng Windows 10 x64, Node.js 26.15.1 và npm 11.21.3. Cần mạng khi cài đặt và tải Electron lần đầu.

```powershell
Set-Location .\desktop-app
npm.cmd ci
npm.cmd run dev
```

Dev build bằng Vite rồi chạy Electron với asset cục bộ. Chạy lại sau khi sửa source. Không có HMR hoặc Vite proxy. Launcher bỏ ELECTRON_RUN_AS_NODE trong tiến trình con để tương thích terminal của VS Code.

## Cấu hình Backend

Mặc định dùng http://localhost:8080 cho thử nghiệm trên máy. Với production, bắt buộc chọn Backend HTTPS tin cậy, có chứng chỉ hợp lệ. Chỉ dùng origin, không thêm /api/v1, query, fragment hoặc thông tin xác thực. Main chỉ chấp nhận HTTP cho localhost, 127.0.0.1 và [::1].

```powershell
# Dev và preview
Copy-Item .\backend.example.json .\backend.json
code .\backend.json
# Sau lần mở bản đóng gói đầu tiên, dùng cấu hình riêng trong userData
code "$env:APPDATA\tvmonitoring-desktop\backend.json"
```

Ví dụ nội dung production

```json
{"origin":"https://api.example.org"}
```

Thay bằng origin của hệ thống thực tế rồi khởi động lại. Kiểm tra cấu hình trước khi đăng nhập. Bảo vệ file bằng quyền tài khoản Windows và không dùng file do bên không tin cậy cung cấp. Không lưu token hay mật khẩu vào đây.

## Kiến trúc và bảo mật

- `electron/main.cts` quản lý cửa sổ, quyền và protocol tvapp://desktop/. Chỉ phục vụ index và asset JS/CSS trong dist. CSP giới hạn script và kết nối cùng origin, cho phép style nội tuyến của biểu đồ. Bật sandbox, contextIsolation và webSecurity. Tắt Node integration, chặn navigation ngoài, popup và download. Chỉ cấp quyền ghi clipboard dạng văn bản cho giao diện nội bộ.
- `electron/bridge.cts` kiểm tra route, method, query và cấu trúc JSON. Main gọi Backend bằng fetch với timeout 10 giây, không chuyển cookie hoặc theo redirect. Cùng origin phía Renderer nên không cần đổi CORS, preload hay IPC. Backend vẫn xác thực, phân quyền và kiểm tra giá trị nghiệp vụ.
- `src/App.tsx` dùng HashRouter. `src/pages`, `components`, `hooks`, `contexts` dùng React, Tailwind CSS, Lucide, Recharts. `src/services` dùng Axios, `types` và `utils` định nghĩa DTO, định dạng và validation. Đây là bản sao độc lập từ Web đã điều chỉnh. Cần đối chiếu hai bản khi thay đổi contract hoặc giao diện.
- Đăng nhập lấy Parent JWT và gọi /auth/me. JWT chỉ trong bộ nhớ. Đăng xuất, hết hạn, 401 của phiên hiện hành hoặc đóng ứng dụng yêu cầu đăng nhập lại. Chỉ lưu tùy chọn theme ở localStorage. Mã pairing đã sao chép có thể còn trong clipboard Windows.
- Policy dùng expectedVersion khi sửa, bật/tắt hoặc xóa. Khi 409, xem lại dữ liệu mới trước khi quyết định gửi lại. Không tự retry mutation. Sau timeout, tải lại trước khi thao tác tiếp.
- `scripts/` chạy Electron. `tests/` chứa fixture và test riêng. Renderer được bundle hoàn toàn nên package npm nằm ở devDependencies. Main chỉ dùng Electron và Node built-in. Overrides trong package.json áp dụng bản vá cho công cụ build. Kiểm tra lại đóng gói khi nâng cấp electron-builder.

## Kiểm thử và đóng gói

```powershell
npm.cmd run typecheck
npm.cmd run lint
npm.cmd test
npm.cmd audit
npm.cmd run build
npm.cmd run smoke
Get-Content .\smoke.log -Tail 4
npm.cmd run preview
# Đóng cửa sổ trước khi đóng gói
npm.cmd run unpack
npm.cmd run smoke:unpacked
.\release\win-unpacked\TVMonitoring.exe
# Tùy chọn tạo NSIS installer, không publish
npm.cmd run pack:win
```

Smoke chạy Renderer thật với fetch fixture trong Main. Smoke unpacked kiểm tra request health từ EXE bằng server loopback và profile tạm. Cả hai không thay thế kiểm thử Backend thật. Có thể còn profile thử nghiệm desk01-* trong thư mục TEMP. Bản x64 chưa ký, cần giữ nguyên cả thư mục win-unpacked. Không phát hành trực tiếp bản thử nghiệm.

## Checklist nghiệm thu thủ công

Dùng Backend và tài khoản thử nghiệm được phép, TV thử nghiệm riêng và tắt Web Dashboard khi kiểm tra khởi động.

1. Mở EXE, resize, minimize, maximize, đổi theme. Kiểm tra thông báo khi Backend tắt rồi bật lại.
2. Đăng ký, thử sai mật khẩu, đăng nhập đúng, xem tên và email, đăng xuất. Đóng rồi mở lại phải yêu cầu đăng nhập. Thử phiên hết hạn.
3. Tạo và sao chép mã, kiểm tra countdown, nhập trên TV rồi refresh. Xem chi tiết thiết bị và lần liên lạc gần nhất. lastSeenAt không phản ánh nguồn điện.
4. Đổi TV nhanh, tìm kiếm, lọc system/user và trạng thái hiện diện, chuyển trang. Ứng dụng vắng mặt chưa chắc đã bị gỡ.
5. Xem hôm nay, 7 ngày, 31 ngày và thử 32 ngày. Đối chiếu usageDate gốc, tổng thời gian, lượt mở, hai biểu đồ, bảng và dữ liệu trống. Khi tải nhiều trang, giới hạn tổng hợp phía client là 50 trang × 100 dòng cho inventory và usage.
6. Tạo cả hai loại policy, kiểm tra giới hạn 1–1440 phút, package bảo vệ, sửa, bật/tắt và xóa. Dùng Mobile hoặc Web sửa cùng policy trước khi Desktop gửi thay đổi cũ. Xác nhận 409, tải lại và không ghi đè. Kiểm tra TV sau sync rồi sửa từ TV và refresh Desktop.
7. Lọc vi phạm theo ngày, ứng dụng, LIMIT_REACHED và RESTRICTED, chuyển trang. Một bản ghi không chứng minh khóa đã thành công. Cuối cùng thử hủy liên kết có xác nhận nếu được phép.

## Xử lý lỗi

- Không thấy giao diện khi preview thì chạy build và dùng npm run preview thay vì gọi electron trực tiếp.
- Không kết nối được thì kiểm tra backend.json, cổng, chứng chỉ và GET /api/v1/health. Không tắt TLS hoặc webSecurity.
- Nếu release bị khóa, đóng đúng bản Desktop đang chạy rồi chạy lại unpack. Khi tải Electron lỗi, kiểm tra mạng và proxy của npm/GitHub.
- npm có thể cảnh báo deprecated dependency gián tiếp và script electron-winstaller chưa được duyệt. Không chạy audit fix --force. Kiểm tra npm audit và test lại trước khi thay lockfile.
