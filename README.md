# open-sk-power

Ứng dụng Android native (Kotlin, Jetpack Compose, Material 3) để theo dõi và điều khiển nguồn lập trình **Sinilink XY-SK200W** hoàn toàn trong mạng LAN qua **Modbus RTU bọc trong UDP** (cổng `1024`, slave `1`).

> **Tuyên bố miễn trừ:** `open-sk-power` là **dự án mã nguồn mở độc lập, không liên kết, không được tài trợ hay xác nhận bởi Sinilink**. App không dùng logo, mã nguồn hay hình ảnh từ app Sinilink. Không tài khoản, không cloud, không quảng cáo, không analytics.

> **Cảnh báo bảo mật:** Nguồn XY-SK200W trả lời lệnh Modbus qua UDP **không cần xác thực**. Chỉ sử dụng trong mạng LAN nội bộ tin cậy, **tuyệt đối không mở cổng `1024` (port forward) ra internet**.

---

## Tính năng

1. **Màn hình chính:** Hiển thị cỡ lớn điện áp (V), dòng điện (A), công suất (W); chế độ CV/CC/CP; áp đặt, dòng đặt, áp vào, nhiệt độ trong/ngoài (`8888` tự nhận là không có đầu dò), thời gian chạy, Ah/Wh, độ trễ UDP; biểu đồ theo thời gian thực. Đặt áp (`0–40.00 V`), dòng (`0–9.100 A`), công suất CP (`0–200.0 W`) đầy đủ dải thiết bị (thanh trượt chỉ gửi lệnh khi thả tay).
2. **Nhóm nhớ M0–M9 & Bảo vệ:** Xem, sửa, lưu (FC `0x10` offset 0–13), gọi nhóm, chép V/I đang dùng; đặt LVP/OVP (`0–41.00 V`), OCP (`0–9.200 A`), OPP (`0–200.0 W`), OHP, OAH, OWH, OTP, trạng thái đầu ra khi cấp điện lại; xóa mã bảo vệ (`0x10 = 0`).
3. **Pin & Năng lượng mặt trời:** MPPT (`0x1F/0x20`), tự sạc theo ngưỡng BCH (`0x29/0x2A`), ngắt khi đầy BTF (`0x2B/0x2C`), hiển thị chỉ đọc dòng cắt cũ (`0x21`).
4. **Thiết bị:** Khóa phím (`0x0F`), còi (`0x1C`), đèn nền (`0x14`, 0–5), chờ tắt màn hình (`0x15`, 0–9 phút), đơn vị nhiệt độ (`0x13`), hiệu chỉnh nhiệt độ trong/ngoài (`0x1A/0x1B`), tắt đầu ra khi đổi nhóm (`0x2D`), model (`0x16`) & firmware (`0x17`).
5. **Hẹn giờ & Quét áp/dòng:** Đếm ngược bật/tắt, lịch theo ngày trong tuần, chạy theo chu kỳ; chuỗi quét nhiều bước có tạm dừng/tiếp tục/dừng ngay và tự dừng + báo động khi mất kết nối. *(Hẹn giờ chạy trên điện thoại/máy tính bảng nên cần giữ máy bật và cùng WiFi; muốn nguồn tự tắt độc lập hãy dùng OHP của mạch.)*
6. **Cảnh báo không lặp:** Áp vào thấp (mặc định `19 V`), CC dòng thấp (`< 0.02 A`), mã bảo vệ, mất kết nối, lệch thang công suất `0x04`. Mỗi sự cố chỉ báo 1 lần.
7. **Chạy nền, Widget & Quick Settings Tile:** Foreground service hiện áp/dòng và nút tắt nhanh đầu ra; widget màn hình chính; ô cài đặt nhanh.
8. **Nhật ký & Xuất CSV:** Lưu số đo và mọi lệnh ghi (giá trị cũ → gửi → đọc lại → kết quả), giới hạn dung lượng (tối đa 5 MB), xuất CSV UTF-8.
9. **Cài đặt:** Quản lý nhiều thiết bị theo IP/cổng/slave, chu kỳ đọc (mặc định 2 s, tối thiểu 1 s), giao diện Sáng/Tối/Theo hệ thống, tùy chọn xác nhận trước khi bật đầu ra / gọi nhóm nhớ, ngưỡng cảnh báo.

## Cơ chế an toàn tích hợp

- **Danh sách trắng ghi ở tầng `protocol`:** Chỉ cho phép ghi các thanh ghi được phép. **Tuyệt đối chặn ghi `0x25` (khôi phục cài đặt gốc)**, `0x21`, `0x18` (slave), `0x19` (baud), `0x30–0x34` (WiFi), và offset 14 của nhóm nhớ.
- **Đọc lại sau khi ghi:** Mọi lệnh ghi `0x06`/`0x10` đều đọc lại thanh ghi thực tế từ mạch và hiển thị đúng giá trị mạch báo; nếu lệch sẽ cảnh báo.
- **Đọc trước khi gửi lại khi timeout:** Nếu lệnh ghi hết thời gian chờ, app đọc trạng thái thanh ghi trước để tránh gửi trùng lệnh đã được thực thi.
- **Một yêu cầu tại một thời điểm (Mutex)**, bỏ qua gói JSON tự đẩy (`{"method":"pw_return",...}`) mà vẫn chờ tiếp trong timeout còn lại.
- **Tắt đầu ra luôn 1 chạm** và luôn bấm được ngay cả khi mất kết nối / số liệu cũ. Bật đầu ra và gọi nhóm nhớ có hộp thoại xác nhận hiện rõ áp/dòng sắp cấp (có thể tắt trong Cài đặt).
- **Không tự gửi lệnh ghi** khi mở app, kết nối lại hay khởi động lại thiết bị.
- Khi mất kết nối: ghi rõ số đang thấy là **số cũ**, không hiện `0` thay cho lỗi đọc.

## Build và cài đặt

### Yêu cầu
- JDK 17 hoặc 21
- Android SDK `platforms;android-35` và `build-tools;35.0.0` (đặt `ANDROID_HOME` hoặc tạo `local.properties` cục bộ — không commit file này).

### Chạy test, lint và build APK
```bash
./gradlew testDebugUnitTest lintDebug assembleDebug
```
File APK đầu ra: `app/build/outputs/apk/debug/app-debug.apk`.

### Cài lên máy tính bảng / điện thoại qua ADB
```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## GitHub Actions CI & Build APK Release

Workflow [.github/workflows/android-ci.yml](.github/workflows/android-ci.yml) tự động chạy khi:
- `push` lên `main` hoặc `app-v1`, hoặc tạo tag `v*`
- Mở/cập nhật Pull Request vào `main`
- Chạy thủ công qua **Actions → Android CI & Release APK → Run workflow** (`workflow_dispatch`)

Mỗi lần chạy CI sẽ kiểm thử `tools/mock_sk200w_server.py --self-test`, chạy `./gradlew testDebugUnitTest lintDebug assembleDebug assembleRelease` (bật R8 minify & shrinkResources cho bản release) và xuất 3 artifact:
- `open-sk-power-release-apk`: file `app-release.apk` (hoặc `app-release-unsigned.apk` nếu chưa cấu hình secrets ký) kèm `SHA256SUMS-release.txt` (giữ 30 ngày).
- `open-sk-power-debug-apk`: file `app-debug.apk` kèm `SHA256SUMS-debug.txt` (giữ 14 ngày).
- `lint-and-test-reports`: báo cáo JUnit và Lint HTML (giữ 14 ngày).

Khi đẩy tag dạng `v*` (ví dụ `git tag v1.0.0 && git push origin v1.0.0`), job `release` sẽ tự tạo GitHub Release và đính kèm APK release cùng checksum SHA-256.

### Cấu hình ký APK release (tùy chọn, không commit keystore)
Nếu chưa đặt secrets, CI vẫn build thành công bản `app-release-unsigned.apk`. Để CI tự ký `app-release.apk`, tạo keystore cục bộ:
```bash
keytool -genkeypair -v -keystore release.jks -keyalg RSA -keysize 2048 -validity 10000 -alias openskpower
base64 -w 0 release.jks
```
Sau đó vào **Settings → Secrets and variables → Actions** trên GitHub và thêm 4 secrets:
- `KEYSTORE_BASE64`: chuỗi base64 của `release.jks`
- `KEYSTORE_PASSWORD`: mật khẩu keystore
- `KEY_ALIAS`: alias khóa (ví dụ `openskpower`)
- `KEY_PASSWORD`: mật khẩu khóa

Không bao giờ commit file `.jks`/`.keystore` hay dán secrets vào code.

## Chạy server UDP giả (kiểm thử trước khi nối nguồn thật)

Script `tools/mock_sk200w_server.py` chỉ dùng thư viện chuẩn của Python 3:

```bash
# Kiểm thử nhanh logic server giả
python3 tools/mock_sk200w_server.py --self-test

# Chạy server giả mô phỏng tải 5 Ohm ở cổng 1024
python3 tools/mock_sk200w_server.py --host 0.0.0.0 --port 1024 --load-ohms 5
```

- Với **Android Emulator**: đặt IP thiết bị trong app là `10.0.2.2`, cổng `1024`.
- Với **điện thoại/máy tính bảng thật trong LAN**: đặt IP của máy tính chạy script, cổng `1024`.
- Lệnh tương tác trên console server giả: `status`, `load <ohms|none>`, `vin <V>`, `trip <code|none>`, `json`, `drop <n>`, `delay <ms>`, `clamp <addr_hex> <max>`, `quit`.

## Những gì CHƯA được kiểm chứng trên nguồn SK200W thật

Các phần mềm và test tự động của bản v1 mới chỉ chạy trên **server UDP giả (loopback Kotlin & Python)**. Những điểm sau **chưa được thử trên nguồn XY-SK200W thật**:

1. **Tất cả lệnh ghi (`0x06` và `0x10`)** — định dạng lấy theo chuẩn Modbus và tài liệu SK120/SK150.
2. **Thang công suất thanh ghi `0x04`** khi có tải (app sẽ cảnh báo nếu lệch > 5× hoặc < 0.2× so với `V × I`, không tự sửa số gốc).
3. **Đơn vị `mAh` / `mWh` ở `0x06–0x09`** và giới hạn **`OWH` (10 mWh) ở offset 10–11** nhóm nhớ.
4. **Khả năng ghi của `LVP` (offset 2) và `OVP` (offset 3)** — một số tài liệu chỉ xác nhận đọc.
5. **Khối thanh ghi mở rộng `0x1F–0x2D`** (MPPT, CP, BCH, BTF, CLOF) và offset 14 của nhóm nhớ.
6. **Giao diện chưa được kiểm tra bằng mắt trên emulator** vì máy cloud không có `/dev/kvm` hay Android emulator.

## Danh sách tự kiểm tra trên nguồn SK200W thật

> **An toàn:** Tháo tải trước khi thử. Ghi lại toàn bộ giá trị cũ của mạch và trả lại sau mỗi bước. **Bước nào đọc lại không khớp thì DỪNG NGAY.**

Thực hiện theo đúng thứ tự:
1. Chỉ đọc và so sánh toàn bộ thông số với màn hình trên mạch (áp/dòng đặt, áp vào, nhiệt độ, model `22871`, firmware `146`, nhóm `M1`).
2. Bật/tắt **còi** (`0x1C`).
3. Thay đổi mức **đèn nền** (`0x14`, 0–5).
4. Đặt **áp đặt** (`0x00`) khi đầu ra đang **TẮT**.
5. Đặt **dòng đặt** (`0x01`).
6. **Bật/tắt đầu ra** (`0x12`) ở mức điện áp thấp (không tải).
7. Sửa và lưu một **nhóm nhớ ít dùng (`M9`)** qua FC `0x10`.
8. Thử thay đổi và đọc lại các **mức bảo vệ** (OVP, OCP, OPP, LVP, OTP).
9. Thử bật/tắt và đặt **CP** (`0x22/0x23`).
10. **MPPT và sạc pin (BCH/BTF)** thử **sau cùng** với nguồn/pin phù hợp.

## Kiến trúc mã nguồn

- `protocol/` — Kotlin thuần (CRC16, thang đo, bảng thanh ghi & danh sách trắng, khung Modbus RTU, giải mã mô hình).
- `data/network/` — Client `DatagramSocket` trên `Dispatchers.IO` (Mutex, lọc JSON, đọc trước khi gửi lại khi timeout, đọc lại xác minh).
- `data/` — `PowerSupplyRepository`, `SettingsStore` (DataStore), `TelemetryLogStore` (nhật ký giới hạn & xuất CSV), `AlertEvaluator`.
- `automation/` — `TimerController` (đếm ngược, lịch tuần, chu kỳ) và `SweepController` (quét áp/dòng nhiều bước).
- `service/` — `MonitorForegroundService`, `PowerWidgetProvider`, `OutputQuickTileService`, `ConfirmActionActivity`.
- `ui/` — Giao diện Compose Material 3 tiếng Việt, thích ứng điện thoại (`NavigationBar`) và máy tính bảng (`NavigationRail`), sáng/tối.
- `tools/` — `mock_sk200w_server.py` (server UDP giả độc lập).

Xem [THIRD_PARTY.md](THIRD_PARTY.md) để biết các tài liệu tham khảo và giấy phép.