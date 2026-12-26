# LiteMail

从 `XYCulina-android` 拆离出来的轻量独立多账号 Android 邮箱客户端（Kotlin + Jetpack Compose + Material 3）。

## 特点

- **极简依赖**：移除了 Hilt、KSP、Retrofit、OkHttp、Coil、Glasmio、Navigation Compose、DataStore 与服务端账号同步逻辑。
- **体积轻巧**：开启 R8 与资源收缩后，Release APK 仅约 **3.5 MB**（`app-release-unsigned.apk`）。
- **完整核心功能**：
  - 多账号管理（QQ / 网易 / 139 / Outlook 及通用 IMAP/SMTP）
  - Microsoft Outlook OAuth（`litemail://oauth/callback` PKCE 授权码流程自动跳回 App + 设备代码流备用）+ **Microsoft Graph API** 收发信（绕开部分个人 Outlook 邮箱 `535 5.7.139` SMTP AUTH 禁用），在「设置 → Outlook 客户端 ID」填写 Azure 应用的 `client_id`
  - 本地加密凭据存储（`EncryptedSharedPreferences` + Android Keystore AES256-GCM）
  - 本地 SQLite 缓存、文件夹切换、搜索、筛选、日期分组、下拉刷新
  - 安全 HTML 邮件渲染（含 `cid:` 内联图片修复与横向溢出处理）
  - 发信、回复、附件选择与下载至系统 `Downloads` 目录、删除撤销

## 构建与测试

本机需要 **JDK 21** 运行 Gradle：

```powershell
$env:JAVA_HOME = 'D:\AAA-Tools\jdk21'
$env:PATH = "D:\AAA-Tools\jdk21\bin;$env:PATH"

.\gradlew.bat testDebugUnitTest
.\gradlew.bat assembleRelease
```

- `minSdk`: 29 / `targetSdk`: 36 / `compileSdk`: 37
- 当前版本：`0.1.17`（`versionCode 15`），包名：`com.litemail.app`
- 版本规则：每次打包 `versionCode` 固定 `+1`，`versionName` 按本次新增/优化条数递增第三段，产物保留为 `LiteMail-<versionName>.apk`。

## License

[![License: MITNC-1.1](https://img.shields.io/badge/License-MITNC--1.1-red.svg)](https://github.com/the-shop/mitnc/blob/v1.1/LICENSE)

Licensed under the [MIT + No Capture License (MITNC-1.1)](LICENSE) (`LicenseRef-MITNC-1.1`).
