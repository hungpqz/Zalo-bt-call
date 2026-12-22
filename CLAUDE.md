# Zalo qua xe: cho cuộc gọi Zalo (Android) ra loa xe qua Bluetooth như Messenger

Người dùng viết tiếng Việt: trả lời và viết chú thích bằng tiếng Việt.
Điện thoại: Xiaomi 15T, Android 16 (HyperOS). Xe: màn FYT UIS7862, nối điện thoại qua Bluetooth HFP.

## Nguyên lý
- Messenger đăng ký cuộc gọi với Telecom nên dịch vụ Bluetooth HFP thấy cuộc gọi, mở kênh thoại (SCO).
  Zalo Android không làm vậy nên xe không có tiếng.
- App này: ZaloListener đọc thông báo cuộc gọi của Zalo (com.zing.zalo) -> CallBridge tạo
  "cuộc gọi tự quản lý" (PhoneAccount CAPABILITY_SELF_MANAGED + EXTRA_ADD_SELF_MANAGED_CALLS_TO_INCALLSERVICE)
  -> xe thấy cuộc gọi, Telecom mở SCO; app ép thêm setCommunicationDevice sang Bluetooth SCO.
- Bấm nghe/từ chối/gác trên xe -> app bấm hộ nút tương ứng trên thông báo Zalo.
- Nhận dạng thông báo Zalo chỉ là đoán (chưa thấy thông báo thật): nhật ký ghi mọi thông báo Zalo để chỉnh.

## Đọc tin nhắn trên xe (0.2.0, người dùng yêu cầu 2026-12-22)
- ZaloListener → MessageForwarder (app người dùng chọn, core MessageFilter: chỉ tin mới CÓ NỘI DUNG) → CarLink → DoorAlert đọc.
- CarLink là máy chủ: Bluetooth RFCOMM (không cần ghép đôi) và TCP 47631 (Wi-Fi, tìm bằng UDP 47630). Mã ghép nối 12 số, AES-GCM.
- core/link/ (SecureLink, LinkMessage, LinkSpec) PHẢI giống hệt repo fyt-door-alert (chỉ khác package); test "vectơ chuẩn" canh việc này.
- Không ghi tên người gửi và nội dung tin vào nhật ký. Đang nghe gọi thì giữ tin, xong mới gửi; tin quá 2 phút thì bỏ.

## Cấu trúc
- core/  CallClassifier (thông báo -> trạng thái, nút), BridgePlanner (trạng thái -> việc cần làm), có test
- app/   CarLink, LinkService (dịch vụ nền), MessageForwarder; App, Prefs, EventLog, CallBridge, BridgeConnectionService (+BridgeConnection), ZaloListener, MainActivity (View thường, không Compose)

## Build
- Cloud không tới được Google Maven: APK build trên GitHub Actions mỗi lần push main,
  đăng ở release "latest" (ZaloQuaXe-debug.apk). versionCode = 1000 + run_number.
- Test logic: ./gradlew :core:test (trên cloud phải chạy trong dự án tạm chỉ có :core, vì plugin Android không tải được).
