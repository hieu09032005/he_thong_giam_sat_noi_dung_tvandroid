# TVMonitoring Backend · BE01

Yêu cầu môi trường gồm JDK 25, MySQL Server 8.0 và hai cổng TCP 8080 (Backend), 3306 (MySQL). Project dùng Spring Boot 4.0.10 và Maven Wrapper 3.9.12. Lần chạy Wrapper đầu tiên cần tải Maven và dependency từ Maven Central.

## Chuẩn bị MySQL

Dùng tài khoản quản trị trong MySQL Workbench hoặc MySQL CLI. Nếu schema hoặc tài khoản đã tồn tại, hãy kiểm tra cấu hình và quyền hiện có trước khi chạy các lệnh tạo mới. MySQL Server đang phục vụ ứng dụng khác có thể tiếp tục chạy.

```sql
CREATE DATABASE tvmonitoring
    CHARACTER SET utf8mb4
    COLLATE utf8mb4_0900_ai_ci;

CREATE USER 'tvmonitoring_backend'@'localhost'
    IDENTIFIED BY RANDOM PASSWORD;

GRANT SELECT, INSERT, CREATE, INDEX
    ON tvmonitoring.* TO 'tvmonitoring_backend'@'localhost';
```

MySQL trả mật khẩu được sinh khi tạo tài khoản. Giữ mật khẩu đó để nhập vào PowerShell và dùng tài khoản riêng này để chạy Backend. Các quyền giới hạn trong schema `tvmonitoring` phục vụ BE01, gồm tạo và sử dụng bảng lịch sử Flyway. Schema nghiệp vụ sẽ được bổ sung bằng migration ở các module sau.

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
java -jar .\target\backend-0.1.0-SNAPSHOT.jar
```

Flyway kết nối khi khởi động và quản lý lịch sử schema. Hibernate dùng `ddl-auto=validate` và Open Session in View được tắt. Hãy đóng phiên PowerShell hoặc xóa biến `DB_PASSWORD` của phiên sau khi dùng xong.

## Health Check và Android TV Emulator

1. Nếu mock Backend Python đang chạy, hãy dừng tiến trình mock trước để giải phóng cổng 8080.
2. Từ PowerShell khác, chạy `curl.exe -i http://127.0.0.1:8080/api/v1/health`. Khi kiểm tra JDBC thành công, API trả HTTP 200 với `{"status":"UP"}`. Nếu probe thất bại khi Backend còn chạy, API trả HTTP 503 với `{"status":"DOWN"}`.
3. Trên Android TV Emulator, dùng bản debug của Agent, nhập PIN phụ huynh và mở **Backend Connection**. Lưu URL `http://10.0.2.2:8080/` và chọn **Test Connection**. Khi Backend trả HTTP 200 và JSON hợp lệ, Agent hiển thị **Connected**. Môi trường production dùng HTTPS.

Các bài trong `clean verify` gọi controller qua Spring MVC với DataSource và JDBC Connection mock. Kiểm thử runtime riêng đã dùng MySQL 8.0.45 với schema tạm để xác nhận Flyway, chuỗi HTTP 200 → 503 → 200 và trạng thái Connected trên Android TV Emulator API 28. Dùng các bước trên để nghiệm thu với schema `tvmonitoring` và tài khoản Backend của bạn.

## Lỗi thường gặp

| Triệu chứng | Kiểm tra |
|---|---|
| Wrapper báo sai phiên bản Java | Dùng `.\mvnw.cmd --version` để kiểm tra JDK thực tế. Nếu cần, đặt `JAVA_HOME` và đưa `$env:JAVA_HOME\bin` lên đầu `PATH` trong cửa sổ PowerShell dành cho Backend. |
| Port 8080 đang dùng | Kiểm tra cổng bằng `Get-NetTCPConnection -LocalPort 8080 -State Listen`. Nếu tiến trình đang lắng nghe là mock đã mở trước đó, dừng mock từ cửa sổ của nó. |
| Flyway lỗi khi khởi động | Kiểm tra MySQL80, cổng 3306, schema và quyền của tài khoản Backend. Backend có thể dừng trước khi health endpoint hoạt động. |
| Health trả 503 | Backend còn chạy và JDBC probe thất bại. Kiểm tra kết nối MySQL rồi gọi lại endpoint để quan sát phục hồi. |
| Windows gọi được nhưng Emulator chưa Connected | Kiểm tra bản debug, URL `10.0.2.2:8080` và phản hồi JSON của Backend. |
