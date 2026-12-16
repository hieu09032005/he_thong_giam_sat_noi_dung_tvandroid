# TVMonitoring Backend · BE02

Yêu cầu môi trường gồm JDK 25, MySQL Server 8.0 và hai cổng TCP 8080 (Backend), 3306 (MySQL). Project dùng Spring Boot 4.0.10 và Maven Wrapper 3.9.12. Lần chạy Wrapper đầu tiên cần tải Maven và dependency từ Maven Central.

## Chuẩn bị MySQL

Dùng tài khoản quản trị trong MySQL Workbench hoặc MySQL CLI. Nếu schema hoặc tài khoản đã tồn tại, hãy kiểm tra cấu hình và quyền hiện có trước khi chạy các lệnh tạo mới. MySQL Server đang phục vụ ứng dụng khác có thể tiếp tục chạy.

```sql
CREATE DATABASE tvmonitoring
    CHARACTER SET utf8mb4
    COLLATE utf8mb4_0900_ai_ci;

CREATE USER 'tvmonitoring_backend'@'localhost'
    IDENTIFIED BY RANDOM PASSWORD;

GRANT SELECT, INSERT, UPDATE, CREATE, INDEX, REFERENCES
    ON tvmonitoring.* TO 'tvmonitoring_backend'@'localhost';
```

MySQL trả mật khẩu được sinh khi tạo tài khoản. Giữ mật khẩu đó để nhập vào PowerShell và dùng tài khoản riêng này để chạy Backend. Nếu đã tạo tài khoản ở BE01, quản trị viên chỉ cần chạy lại dòng `GRANT` để bổ sung quyền cho BE02. Flyway tự tạo bảng nghiệp vụ, khóa ngoại và chỉ mục.

## Build và chạy trên Windows

Trong PowerShell, mở thư mục `backend` và dùng JDK 25 cho phiên làm việc này.

```powershell
.\mvnw.cmd --version
.\mvnw.cmd clean verify
```

Thiết lập cấu hình và chạy JAR với cùng cửa sổ PowerShell. `DB_URL` và `SERVER_PORT` có thể bỏ qua để dùng các giá trị dưới đây.

```powershell
$env:DB_URL = 'jdbc:mysql://localhost:3306/tvmonitoring'
$env:DB_USERNAME = 'tvmonitoring_backend'
$env:DB_PASSWORD = [System.Net.NetworkCredential]::new(
    '', (Read-Host 'MySQL password' -AsSecureString)
).Password
$env:SERVER_PORT = '8080'
# Sinh hai khóa riêng và giữ ổn định qua các lần khởi động.
$generator = [System.Security.Cryptography.RandomNumberGenerator]::Create()
try {
    $jwtKey = [byte[]]::new(32)
    $pairingKey = [byte[]]::new(32)
    $generator.GetBytes($jwtKey)
    $generator.GetBytes($pairingKey)
    $env:JWT_SECRET = [Convert]::ToBase64String($jwtKey)
    $env:PAIRING_SECRET = [Convert]::ToBase64String($pairingKey)
} finally {
    $generator.Dispose()
}
java -jar .\target\backend-0.1.0-SNAPSHOT.jar
```

Flyway kết nối khi khởi động và quản lý lịch sử schema. Hibernate dùng `ddl-auto=validate` và Open Session in View được tắt. Hãy đóng phiên PowerShell hoặc xóa biến `DB_PASSWORD` của phiên sau khi dùng xong.

Backend yêu cầu `JWT_SECRET` và `PAIRING_SECRET` là hai khóa Base64 khác nhau, mỗi khóa giải mã thành ít nhất 32 byte ngẫu nhiên. Ví dụ trên dành cho lần tạo khóa đầu tiên. Lưu khóa trong nơi quản lý bí mật của môi trường triển khai và nạp lại khi restart. Thay JWT secret làm JWT cũ mất hiệu lực. Thay pairing secret làm các mã đang phát hành mất hiệu lực. Production yêu cầu HTTPS cho lưu lượng xác thực và pairing.

## Health Check và Android TV Emulator

1. Nếu mock Backend Python đang chạy, hãy dừng tiến trình mock trước để giải phóng cổng 8080.
2. Từ PowerShell khác, chạy `curl.exe -i http://127.0.0.1:8080/api/v1/health`. Khi kiểm tra JDBC thành công, API trả HTTP 200 với `{"status":"UP"}`. Nếu probe thất bại khi Backend còn chạy, API trả HTTP 503 với `{"status":"DOWN"}`.
3. Trên Android TV Emulator, dùng bản debug của Agent, nhập PIN phụ huynh và mở **Backend Connection**. Lưu URL `http://10.0.2.2:8080/` và chọn **Test Connection**. Khi Backend trả HTTP 200 và JSON hợp lệ, Agent hiển thị **Connected**. Môi trường production dùng HTTPS.

Các test Health của BE01 dùng JDBC mock. Bộ test BE02 trên MySQL thật chỉ chạy khi cung cấp `BE02_TEST_DB_URL`, `BE02_TEST_DB_USERNAME` và `BE02_TEST_DB_PASSWORD` cho MySQL thử nghiệm. URL test phải có dạng `jdbc:mysql://127.0.0.1:<cổng-khác-3306>/tvmonitoring_be02_test`. Chạy `.\mvnw.cmd clean verify` trong cửa sổ đó. Dùng một schema thử nghiệm mới cho mỗi lượt.

## BE02 Authentication và Device Management

Controller nhận và trả DTO. Service xử lý xác thực và giao dịch pairing. Repository dùng JPA và các khóa hàng cần thiết. Spring Security áp dụng quyền theo endpoint với hai loại Bearer riêng biệt.

- `V1__parent_accounts_and_devices.sql` tạo `users`, `devices`, `device_pairing_codes` và `device_tokens` dưới InnoDB và `utf8mb4`. Thiết bị và mã pairing thuộc parent, token thuộc thiết bị. Các mốc thời gian lưu UTC với độ chính xác microsecond. Email được lưu viết thường, có unique constraint.
- Mật khẩu tối thiểu 8 ký tự và tối đa 72 byte UTF-8 trước khi dùng BCrypt cost 12. Parent JWT ký HS256, hạn 24 giờ, kiểm tra issuer `tvmonitoring-backend` và purpose `parent-access`. Subject là ID parent.
- Mã pairing 6 chữ số có thể bắt đầu bằng 0, sống 5 phút và dùng một lần. Backend lưu HMAC-SHA256. Khóa hàng của parent và unique index cho mã đang hoạt động bảo vệ các request đồng thời. Mã mới thu hồi mã cũ trong cùng giao dịch. Pairing tạo thiết bị, lưu token hash và tiêu thụ mã trong cùng giao dịch.
- Device Token có 256 bit ngẫu nhiên và được trả một lần. Backend lưu SHA-256 và kiểm tra token còn hoạt động. Hủy pairing thu hồi mọi token và xóa liên kết `agent_id` khỏi bản ghi cũ. Bản ghi giữ `unpaired_at` và ID để các quan hệ dữ liệu tương lai có thể tham chiếu đúng lần pairing. Pair lại cùng Agent ID tạo ID thiết bị mới.
- Bộ giới hạn dùng cửa sổ một phút trong bộ nhớ. Mỗi IP được 8 lượt đăng ký, 12 lượt login và 12 lượt redeem. Mỗi parent được 6 lượt phát mã. Mỗi nhóm có thêm giới hạn chung 120 lượt một phút. Khi chạm ngưỡng trả 429. Bộ đếm đặt lại khi restart và có phạm vi một instance. Nếu dùng reverse proxy, giới hạn IP tính theo địa chỉ peer mà Backend nhận trực tiếp.

| Method và đường dẫn | Bearer | Kết quả chính |
|---|---|---|
| `GET /api/v1/health` | Công khai | 200 `{"status":"UP"}` hoặc 503 `{"status":"DOWN"}` |
| `POST /api/v1/auth/register` | Công khai | 201 với hồ sơ parent, 409 nếu email trùng |
| `POST /api/v1/auth/login` | Công khai | 200 với `accessToken`, `tokenType`, `expiresIn`, hoặc 401 |
| `GET /api/v1/auth/me` | Parent JWT | Hồ sơ gồm `id`, `email`, `displayName`, `createdAt`, `updatedAt` |
| `POST /api/v1/pairing/codes` | Parent JWT | 201 với `pairingCode` và `expiresAt` |
| `POST /api/v1/devices/pair` | Công khai | 201 với `deviceId`, `agentId`, `deviceToken` và `tokenType` |
| `GET /api/v1/devices/me` | Device Token | Hồ sơ thiết bị và cập nhật `lastSeenAt` |
| `GET /api/v1/devices` | Parent JWT | Danh sách thiết bị đang liên kết của parent |
| `GET /api/v1/devices/{id}` | Parent JWT | Hồ sơ thiết bị hoặc 404 nếu không thuộc parent |
| `DELETE /api/v1/devices/{id}` | Parent JWT | 204 khi hủy thành công hoặc 404 nếu không thuộc parent |

Lỗi JSON có dạng `{"code":"invalid_pairing_code","message":"Pairing code is invalid or unavailable."}`. Ví dụ thao tác từ PowerShell khi Backend đang chạy:

```powershell
$api = 'http://127.0.0.1:8080/api/v1'
$password = [System.Net.NetworkCredential]::new('', (Read-Host 'Test parent password' -AsSecureString)).Password

function New-ParentToken([string]$email) {
    $registration = @{ email = $email; password = $password; displayName = 'Parent' } | ConvertTo-Json
    Invoke-RestMethod -Method Post "$api/auth/register" -ContentType application/json -Body $registration | Out-Null
    $login = @{ email = $email; password = $password } | ConvertTo-Json
    (Invoke-RestMethod -Method Post "$api/auth/login" -ContentType application/json -Body $login).accessToken
}

function Assert-HttpFailure([int]$status, [scriptblock]$request) {
    try { & $request | Out-Null }
    catch {
        if ($_.Exception.Response -and [int]$_.Exception.Response.StatusCode -eq $status) { return }
        throw
    }
    throw "Expected HTTP $status"
}

$firstHeaders = @{ Authorization = "Bearer $(New-ParentToken ("parent-" + [guid]::NewGuid() + "@example.test"))" }
$otherHeaders = @{ Authorization = "Bearer $(New-ParentToken ("parent-" + [guid]::NewGuid() + "@example.test"))" }
Invoke-RestMethod "$api/auth/me" -Headers $firstHeaders
$pairing = Invoke-RestMethod -Method Post "$api/pairing/codes" -Headers $firstHeaders
$agentId = [guid]::NewGuid().ToString()
$pairBody = @{ pairingCode = $pairing.pairingCode; agentId = $agentId; deviceName = 'Living Room TV' } | ConvertTo-Json
$paired = Invoke-RestMethod -Method Post "$api/devices/pair" -ContentType application/json -Body $pairBody
$deviceHeaders = @{ Authorization = "Bearer $($paired.deviceToken)" }
Invoke-RestMethod "$api/devices/me" -Headers $deviceHeaders
Invoke-RestMethod "$api/devices" -Headers $firstHeaders
$deviceUrl = "$api/devices/$($paired.deviceId)"
Invoke-RestMethod $deviceUrl -Headers $firstHeaders
Assert-HttpFailure 404 { Invoke-RestMethod $deviceUrl -Headers $otherHeaders }
Assert-HttpFailure 404 { Invoke-RestMethod -Method Delete $deviceUrl -Headers $otherHeaders }
Invoke-RestMethod -Method Delete $deviceUrl -Headers $firstHeaders
Assert-HttpFailure 401 { Invoke-RestMethod "$api/devices/me" -Headers $deviceHeaders }
```

## Lỗi thường gặp

| Triệu chứng | Kiểm tra |
|---|---|
| Wrapper báo sai phiên bản Java | Dùng `.\mvnw.cmd --version` để kiểm tra JDK thực tế. Nếu cần, đặt `JAVA_HOME` và đưa `$env:JAVA_HOME\bin` lên đầu `PATH` trong cửa sổ PowerShell dành cho Backend. |
| Port 8080 đang dùng | Kiểm tra cổng bằng `Get-NetTCPConnection -LocalPort 8080 -State Listen`. Nếu tiến trình đang lắng nghe là mock đã mở trước đó, dừng mock từ cửa sổ của nó. |
| Flyway lỗi khi khởi động | Kiểm tra MySQL80, cổng 3306, schema và quyền của tài khoản Backend. Backend có thể dừng trước khi health endpoint hoạt động. |
| Health trả 503 | Backend còn chạy và JDBC probe thất bại. Kiểm tra kết nối MySQL rồi gọi lại endpoint để quan sát phục hồi. |
| Windows gọi được nhưng Emulator chưa Connected | Kiểm tra bản debug, URL `10.0.2.2:8080` và phản hồi JSON của Backend. |
