# DuLauncher – launcher cho BYD Sealion 6

Launcher cho BYD Sealion 6 (DiLink 3), làm lại từ đầu trên các module MIT của OverDrive.

## Kiến trúc
- `core/` – lõi chạy trong service nền: `VehicleFeed` (BydFeed cho xe thật, SimFeed giả lập) → `VehicleSnapshot`
  → phát qua `ILauncherRails` (OverDrive launcher-contracts) bằng `RailsServer`, do `RailsBrokerService` cấp.
  Extension riêng `sl6.extras` (AIDL `ISl6Extras`) cho ODO, lọc khí, hành trình và sạc.
- `data/CarLog` – ghi hành trình và phiên sạc (JSON trong bộ nhớ app).
- `ui/` – màn hình chính theo prototype, widget glasskit (pin/sạc, hành trình, lốp-công suất), lịch sử, cài đặt,
  danh sách app. Mọi màn hình là client của rails qua `RailsClient` (`CarLink`).
- `adb/` + `cluster/` – shell uid 2000 qua ADB localhost:5555 (dadb), cast lên cụm đồng hồ bằng AutoContainer.

## Build
`./gradlew assembleDebug` (JDK 17+, Android SDK 36, build-tools 36.0.0).

## Phát hành tự động
Mỗi lần đẩy mã lên `main`, GitHub Actions (`.github/workflows/release.yml`) build APK release ký bằng khoá cố định
(secrets `SL6_KEYSTORE_B64`, `SL6_STORE_PASSWORD`, `SL6_KEY_ALIAS`, `SL6_KEY_PASSWORD`) và tạo GitHub Release
`v1.1.<số lần chạy>` với file `DuLauncher-1.1.<n>-<versionCode>.apk`. versionCode = 100 + số lần chạy.

App tự kiểm tra Release mới nhất (Cài đặt › Cập nhật). Repo riêng tư nên app cần một token chỉ đọc
(fine-grained, chỉ repo này, quyền Contents: Read-only).
