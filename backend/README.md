# TVMonitoring Backend · BE03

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

## BE05 Agent integration

Agent BE05 dùng đúng ba API thiết bị hiện có: `POST /api/v1/devices/pair` (mã 6 chữ số),
`GET /api/v1/devices/me` (xác minh Device Token) và `POST /api/v1/devices/me/sync` (device
information, complete inventory, cumulative daily usage, policy revision và policy violations).
Agent không gửi Parent PIN hay Parent JWT. Device Token chỉ được trả một lần cho Agent, lưu dưới
Android Keystore/AES-256-GCM ở phía Agent; Backend chỉ lưu hash token. Cấu hình Backend vẫn lấy
từ biến môi trường (`DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `JWT_SECRET`, `PAIRING_SECRET`),
không đưa credential vào APK.

Agent tạo pairing generation mới sau mỗi lần pair thành công và lập usage baseline trước lần sync
đầu tiên để ngăn gửi dữ liệu trước pairing hoặc của owner trước. Agent chỉ gửi phần tăng lũy kế
từ các phiên monitoring bắt đầu trong generation hiện tại, kể cả trong ngày pairing. Các policy remote được snapshot
nguyên tử, giữ cache khi offline và hợp nhất với local policy theo chiến lược bảo thủ (chọn
ALWAYS_RESTRICTED hoặc daily limit nhỏ hơn). Đồng bộ tự động chỉ chạy khi monitoring session do
người dùng bật; chu kỳ 45 giây, batch tối đa 500 usage rows, backoff có giới hạn cho lỗi tạm thời.
HTTP 401 đưa association vào trạng thái xác thực lỗi và không tự động pair lại.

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

## BE03 Monitoring Data

BE03 thêm migration `V2__monitoring_data.sql`. Migration này chỉ mở rộng `devices` bằng các trường thông tin thiết bị nullable, đồng thời tạo `device_applications` và `daily_app_usage`. Migration V1 không bị sửa và dữ liệu BE02, `flyway_schema_history`, pairing, unpairing được giữ nguyên. Hibernate tiếp tục chạy với `ddl-auto=validate`.

Agent hiện cung cấp `DeviceInfo` gồm `manufacturer`, `brand`, `model`, `deviceCodeName`, `androidVersion`, `sdkVersion`, `supportedAbis`, `availableProcessors`, bốn trường RAM/storage dạng bytes, `displayWidthPx`, `displayHeightPx` và `isTelevisionMode`. Contract Backend dùng tên `sdkInt`, `screenWidth`, `screenHeight` cho ba trường tương ứng. `agent_version` không được thêm vì Agent hiện không cung cấp trường này. Các trường nullable được giữ nullable. `supportedAbis` được lưu dạng chuỗi phân tách bằng dấu phẩy.

Inventory dùng đúng tập ứng dụng mà Module 04 thu thập từ `CATEGORY_LEANBACK_LAUNCHER` và `CATEGORY_LAUNCHER`. Đây là tập ứng dụng launchable nhìn thấy được từ Agent, không phải danh sách toàn bộ package đã cài. `isSystemApp` phản ánh hợp nhất cờ system và updated-system, còn `isUpdatedSystemApp`, `isEnabled`, `hasTvLauncher` và `hasStandardLauncher` được giữ riêng. `firstInstallAt` và `lastUpdateAt` là epoch-millis của Android và được lưu thành UTC `DATETIME(6)`.

Module 07 dùng cumulative counters theo một package và một `usageDate` của timezone Agent. Backend lưu nguyên `usageDate` dạng `DATE`, không tính lại theo timezone Backend. `totalForegroundMillis` là milliseconds quan sát được và `launchCount` là số lần launch quan sát được. Các giá trị này không được mô tả là screen time chính xác.

### Synchronization contract

`POST /api/v1/devices/me/sync` yêu cầu Device Token và chỉ nhận danh tính từ token đang hoạt động. `deviceInfo`, `applicationInventory` và `dailyUsage` đều độc lập và có thể bỏ qua từng phần. Request phải chứa ít nhất một phần, trong đó inventory rỗng vẫn là một snapshot hợp lệ.

```json
{
  "deviceInfo": {
    "capturedAt": "2026-12-17T08:00:00Z",
    "manufacturer": "Google",
    "brand": "Google",
    "model": "Android TV",
    "deviceCodeName": "generic",
    "androidVersion": "16",
    "sdkInt": 36,
    "supportedAbis": ["x86_64"],
    "availableProcessors": 4,
    "totalRamBytes": 2147483648,
    "availableRamBytes": 1073741824,
    "totalStorageBytes": 17179869184,
    "availableStorageBytes": 8589934592,
    "screenWidth": 1920,
    "screenHeight": 1080,
    "isTelevisionMode": true
  },
  "applicationInventory": {
    "capturedAt": "2026-12-17T08:00:00Z",
    "applications": [{
      "packageName": "com.example.tv",
      "appName": "Example TV",
      "versionName": "1.0",
      "versionCode": 1,
      "isSystemApp": false,
      "isUpdatedSystemApp": false,
      "isEnabled": true,
      "firstInstallAt": 1765958400000,
      "lastUpdateAt": 1765958400000,
      "hasTvLauncher": true,
      "hasStandardLauncher": false
    }]
  },
  "dailyUsage": [{
    "packageName": "com.example.tv",
    "usageDate": "2026-12-17",
    "totalForegroundMillis": 3600000,
    "launchCount": 5,
    "lastUsedAt": "2026-12-17T07:55:00Z",
    "sourceUpdatedAt": "2026-12-17T08:00:00Z"
  }]
}
```

Thành công trả HTTP 200 với `{"status":"SYNCED","deviceId":2,"serverTime":"..."}`. Server cập nhật `last_seen_at` sau khi tất cả phần được chấp nhận trong cùng transaction. Phần bị bỏ qua vì cũ không thay đổi dữ liệu hiện tại, nhưng request hợp lệ vẫn cập nhật last seen.

Device information và inventory chỉ được áp dụng khi `capturedAt` mới hơn snapshot đã lưu. Snapshot trùng timestamp được coi là duplicate và bỏ qua theo quy tắc deterministic. Inventory mới đánh dấu các row đã quan sát nhưng không còn xuất hiện thành `is_present=false`, sau đó lần xuất hiện lại đặt thành `true`. Trạng thái false chỉ có nghĩa là không xuất hiện trong inventory gần nhất, không khẳng định package đã bị gỡ.

Daily usage upsert theo `(device_id, package_name, usage_date)`. `sourceUpdatedAt` cũ bị bỏ qua. Với timestamp mới hơn, duration hoặc launch count thấp hơn dữ liệu đã nhận sẽ bị bỏ qua để bảo vệ cumulative snapshot. Giá trị mới bằng hoặc lớn hơn được lưu trực tiếp, không cộng dồn. Timestamp bằng nhau chỉ giữ giá trị lớn nhất và không làm tăng số liệu khi gửi lại request.

Mỗi synchronization khóa row `devices` đang active bằng pessimistic write, kiểm tra lại Device Token trong transaction rồi mới ghi. Unpair cũng khóa cùng row, vì vậy token bị thu hồi không thể ghi sau khi unpair. Unique constraints của database bảo vệ insert đồng thời. Không dùng Redis, Kafka hoặc lock phân tán.

### Parent monitoring APIs

| Method và đường dẫn | Bearer | Ghi chú |
|---|---|---|
| `POST /api/v1/devices/me/sync` | Device Token | Đồng bộ một hoặc nhiều phần monitoring |
| `GET /api/v1/devices/{id}/info` | Parent JWT | Thông tin thiết bị đã đồng bộ, các trường nullable trước lần sync đầu, 404 khi không thuộc parent |
| `GET /api/v1/devices/{id}/applications` | Parent JWT | Mặc định chỉ row hiện diện, hỗ trợ `includeAbsent`, `page`, `size` |
| `GET /api/v1/devices/{id}/usage` | Parent JWT | Bắt buộc `from`, `to`, hỗ trợ `packageName`, `page`, `size` |
| `GET /api/v1/devices/{id}/usage/summary` | Parent JWT | Tổng theo package và most-used deterministic |

Date range usage là inclusive và tối đa 31 ngày. Page size tối đa 100. Inventory và daily usage tối đa 500 row trong một synchronization. Package name phải có dạng Android package hợp lệ và dài tối đa 255 ký tự. Query chỉ đọc thiết bị đang paired và thuộc parent hiện tại. Cross-account và thiết bị đã unpair trả 404. Device Token không truy cập các API parent.

API giới hạn request body có `Content-Length` ở mức 512 KiB. Các collection trong payload vẫn có giới hạn riêng để bảo vệ trường hợp request dùng chunked transfer.

`usage` trả empty list khi không có row, không tạo zero-usage day. Tên ứng dụng lấy từ inventory nếu có, sau đó fallback về package name. Summary cộng theo package trong date range, dùng overflow-safe addition, tổng bằng zero và `mostUsedPackageName` bằng null khi không có dữ liệu.

### Manual BE03 test sequence

Sau khi khởi động Backend theo phần trên, chạy PowerShell với các biến `$api`, `$parentHeaders` và `$deviceHeaders` đã được tạo từ chuỗi BE02:

```powershell
$captured = '2026-12-17T08:00:00Z'
$sync = @{
  deviceInfo = @{ capturedAt = $captured; manufacturer = 'Google'; brand = 'Google'; model = 'Android TV';
    deviceCodeName = 'generic'; androidVersion = '16'; sdkInt = 36; supportedAbis = @('x86_64');
    availableProcessors = 4; totalRamBytes = 2147483648; availableRamBytes = 1073741824;
    totalStorageBytes = 17179869184; availableStorageBytes = 8589934592; screenWidth = 1920;
    screenHeight = 1080; isTelevisionMode = $true }
  applicationInventory = @{ capturedAt = $captured; applications = @(@{
    packageName = 'com.example.tv'; appName = 'Example TV'; versionName = '1.0'; versionCode = 1;
    isSystemApp = $false; isUpdatedSystemApp = $false; isEnabled = $true; hasTvLauncher = $true;
    hasStandardLauncher = $false }) }
  dailyUsage = @(@{ packageName = 'com.example.tv'; usageDate = '2026-12-17';
    totalForegroundMillis = 1200000; launchCount = 3; sourceUpdatedAt = $captured })
} | ConvertTo-Json -Depth 8
Invoke-RestMethod -Method Post "$api/devices/me/sync" -Headers $deviceHeaders -ContentType application/json -Body $sync
Invoke-RestMethod -Method Post "$api/devices/me/sync" -Headers $deviceHeaders -ContentType application/json -Body $sync
Invoke-RestMethod "$api/devices/$deviceId/info" -Headers $parentHeaders
Invoke-RestMethod "$api/devices/$deviceId/applications" -Headers $parentHeaders
Invoke-RestMethod "$api/devices/$deviceId/usage?from=2026-12-17&to=2026-12-17" -Headers $parentHeaders
Invoke-RestMethod "$api/devices/$deviceId/usage/summary?from=2026-12-17&to=2026-12-17" -Headers $parentHeaders
```

Gửi lại `$sync` phải giữ nguyên usage totals. Sau đó gửi một request có `sourceUpdatedAt` cũ và counters nhỏ hơn để xác nhận dữ liệu mới hơn không bị ghi đè. Gửi snapshot mới với counters lớn hơn để xác nhận cumulative update. Kiểm tra parent khác nhận 404, unpair nhận 204, token cũ nhận 401 khi sync, rồi pair lại cùng Agent ID và xác nhận `deviceId` mới không đọc được monitoring data của pairing cũ.

Monitoring rows vẫn tham chiếu device ID cũ sau unpair. Pair lại tạo device ID mới và không chuyển lịch sử theo `agent_id`. BE03 không cung cấp API xem historical device đã unpair. Agent integration và offline upload queue chưa thuộc phạm vi BE03.

## BE04 – Remote Policy Management

BE04 thêm Flyway `V3__remote_policy_management.sql`; không sửa V1/V2. Migration thêm `devices.policy_revision`, bảng `app_policies` (soft-delete, per-package `version`, tối đa 500 policy đang active) và `policy_violations` (evidence bất biến, unique theo `(device_id,event_id)`). MySQL dùng `utf8mb4`; Agent không kết nối trực tiếp MySQL.

### Parent policy APIs

Các endpoint dưới đây yêu cầu Parent JWT và chỉ hoạt động với thiết bị đang paired thuộc parent:

| Method và đường dẫn | Ghi chú |
|---|---|
| `GET /api/v1/devices/{id}/policies?page=0&size=50` | Danh sách policy active, có `policyRevision` |
| `POST /api/v1/devices/{id}/policies` | Tạo `DAILY_TIME_LIMIT` (1–1440 phút) hoặc `ALWAYS_RESTRICTED`; package phải xuất hiện trong inventory mới nhất |
| `GET /api/v1/devices/{id}/policies/{policyId}` | Đọc policy |
| `PUT /api/v1/devices/{id}/policies/{policyId}` | Cập nhật với `expectedVersion`; stale version trả 409; no-op không tăng revision |
| `DELETE /api/v1/devices/{id}/policies/{policyId}` | Soft-delete, trả 204 |
| `GET /api/v1/devices/{id}/violations?from=YYYY-MM-DD&to=YYYY-MM-DD` | Date range inclusive tối đa 31 ngày, filter package/type, pagination tối đa 100 |

Không cho phép policy trên package hệ thống/protected (`android`, Settings/SystemUI, permission controller và `com.tvmonitoring.agent`). Device Token bị từ chối trên Parent APIs; cross-account và unpaired device trả 404.

### Agent synchronization

`POST /api/v1/devices/me/sync` vẫn dùng Device Token. Có thể gửi riêng `knownPolicyRevision` để lấy policy mà không cần monitoring section. Nếu revision khác (kể cả thấp hơn hoặc cao hơn), response trả `policiesChanged=true` và full active policy list; nếu giống nhau, `policies` là `null`. Policy response `version` là revision per-package mà Agent dùng khi tạo violation.

Violation snapshot giữ nguyên đơn vị Android Agent: `usedMillis`, `limitMillis`, `detectedAt` (epoch millis), `usageDate` (Agent-local date), `policyRevision` (policy version) và `deduplicationKey`. Backend xác thực `limitMillis` là bội số phút 60,000–86,400,000 rồi lưu `daily_limit_minutes`. Gửi lại cùng event id và payload là idempotent; cùng event id nhưng payload khác trả 409. Violation vẫn được lưu khi policy đã bị xóa hoặc không còn tìm thấy lịch sử, để bảo toàn evidence.

Mỗi sync khóa pessimistic row `devices`; do đó policy mutation, sync đồng thời và unpair được serialize trên cùng thiết bị. Unique constraint của MySQL chống duplicate event. Không triển khai polling, push, WebSocket, backend scheduler hay BE05.

### BE04 test fixture

Automated tests dùng MySQL 8.0.45 fixture cô lập trên cổng 3307 (`BE04_TEST_DB_URL`, `BE04_PRESERVE_DB_URL`), không dùng schema `tvmonitoring` chính thức và không thay đổi MySQL80/3306. Chạy toàn bộ test với JDK 25:

```powershell
.\mvnw.cmd -B -ntp clean verify
```

Trong môi trường không bootstrap được Maven Wrapper, có thể dùng Maven 3.9.12 cài sẵn với `-Dmaven.repo.local=C:\Users\DELL\.m2\repository`; kết quả cần ghi rõ là đường chạy thay thế.

## Lỗi thường gặp

| Triệu chứng | Kiểm tra |
|---|---|
| Wrapper báo sai phiên bản Java | Dùng `.\mvnw.cmd --version` để kiểm tra JDK thực tế. Nếu cần, đặt `JAVA_HOME` và đưa `$env:JAVA_HOME\bin` lên đầu `PATH` trong cửa sổ PowerShell dành cho Backend. |
| Port 8080 đang dùng | Kiểm tra cổng bằng `Get-NetTCPConnection -LocalPort 8080 -State Listen`. Nếu tiến trình đang lắng nghe là mock đã mở trước đó, dừng mock từ cửa sổ của nó. |
| Flyway lỗi khi khởi động | Kiểm tra MySQL80, cổng 3306, schema và quyền của tài khoản Backend. Backend có thể dừng trước khi health endpoint hoạt động. |
| Health trả 503 | Backend còn chạy và JDBC probe thất bại. Kiểm tra kết nối MySQL rồi gọi lại endpoint để quan sát phục hồi. |
| Windows gọi được nhưng Emulator chưa Connected | Kiểm tra bản debug, URL `10.0.2.2:8080` và phản hồi JSON của Backend. |
## BE05 UTC storage

Absolute instants are converted to UTC LocalDateTime fields at microsecond precision.
Hibernate binds Java time directly through JDBC 4.2. Connector/J sets the connection
and MySQL session to +00:00. The Agent's usageDate remains a calendar date.
Before deploying over an existing database, compare raw DATETIME values against
independent event timestamps and historical writer time zones. Mixed historical
offsets cannot safely be repaired by a blanket shift. No historical rows are converted.

## INT01 · Đồng bộ policy từ TV

Flyway V4 lưu biên nhận theo cặp device ID và mutation UUID. Trên thiết bị đã ghép nối,
Agent gửi từng thao tác bằng Device Token tới `POST /api/v1/devices/me/sync`.

```json
{"policyMutation":{"mutationId":"31794f0e-24a0-4828-a730-d5a9c0d145ef","operation":"CREATE","packageName":"com.example.video","baseRevision":0,"expectedVersion":0,"policyType":"DAILY_TIME_LIMIT","dailyLimitMinutes":30,"enabled":true}}
```

CREATE yêu cầu version 0. Nếu có tombstone, baseRevision phải khớp revision hiện tại
của thiết bị. UPDATE gửi đủ cấu hình và version hiện tại, kể cả khi chỉ đổi enabled.
DELETE bỏ policyType, dailyLimitMinutes và enabled. Retry giữ nguyên UUID và payload.
Response có acknowledgedMutationId và snapshot hiện hành khi bỏ knownPolicyRevision.
HTTP 409 yêu cầu tải snapshot và xác nhận lại. Parent DELETE hỗ trợ query parameter
expectedVersion để phát hiện dữ liệu đã thay đổi kể từ khi mở trang Web.
