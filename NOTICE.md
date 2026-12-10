# Sealion 6 Launcher – nguồn gốc mã và giấy phép

| Thành phần | Nguồn | Giấy phép | Thay đổi |
|---|---|---|---|
| `stubs-bydauto/` | OverDrive (github.com/yash-srivastava/Overdrive-release) | MIT, © 2026 Yash Srivastava | Không đổi. Chỉ dùng để biên dịch, không đóng vào APK. |
| `glasskit/` | OverDrive | MIT, © 2026 Yash Srivastava (phông Barlow: SIL OFL 1.1) | Không đổi. |
| `launcher-contracts/` | OverDrive | MIT, © 2026 Yash Srivastava | `RailsContract`: đổi CORE_PACKAGE, PERMISSION, BROKER_SERVICE, AUTHORITY sang `com.sl6.launcher`. |
| Tên hàm BYDAuto trong `BydFeed.kt` | Tham khảo `BydDataCollector` của OverDrive | MIT | Viết lại. |
| Trình tự cast cluster | OverDrive `ClusterCast`/`ClusterProjectionController`, DashCast (github.com/Kiroha/byd-dashcast) | MIT | Viết lại. |
| dadb | github.com/mobile-dev-inc/dadb | Apache-2.0 | Thư viện. |
| model-viewer | Google | BSD-3-Clause | Không đổi. |
| Mô hình 3D Seal U DM-i | Ddiaz Design (qua OverDrive) | CC BY-NC-SA 4.0 | Không đổi. Chỉ dùng phi thương mại. |
| Inter, Space Grotesk | Google Fonts | SIL OFL 1.1 | Không đổi. |

Không dùng phần đóng mã của OverDrive: OverDrive Launcher, Modes, Custom Layouts/Dashboard Builder, carbaker.
Không dùng gì từ KU Launcher.

Toàn văn MIT của OverDrive: `LICENSE-OverDrive-MIT.txt` (và `assets/LICENSE-OverDrive-MIT.txt` trong APK).
