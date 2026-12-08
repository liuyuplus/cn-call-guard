# CN Call Guard

[中文说明](#中文说明) | [English](#english)

## 中文说明

CN Call Guard 是一个面向港版、外版三星（One UI，Android 10+）的开源大陆来电归属地与标记悬浮提示工具，解决海外版三星在国内接听来电时经常只显示「中国」、无法看到省市与运营商的问题。

- **包名**：`app.cncallguard`
- **下载安装**：前往 [GitHub Releases](https://github.com/liuyuplus/cn-call-guard/releases) 下载最新正式签名 APK
- **系统要求**：Android 10（API 29）及以上，主要针对三星 One UI 来电小窗与全屏来电页适配

### 主要功能

- **不替换系统拨号**：保留三星原生通话界面，仅在来电小窗和全屏来电页上叠加归属地与运营商胶囊，自动适配浅色和深色模式。
- **离线优先 + 可选新号段补查**：内置 51.7 万条大陆手机号段、325 个固话区号、常见官方短号（如 `96110`、`12123` 等）和 50 多个国际区号。首页可选开启「新号段联网补查」（默认关闭，保持纯离线），离线库未命中时**仅发送前 7 位号段加 `0000`**（不上传后 4 位），查询结果缓存在本地。
- **陌生来电与熟人来电均支持**：陌生来电通过系统 `CallScreeningService` 识别；通讯录已存联系人来电在响铃时通过无障碍静默读取来电页号码补查，无需通讯录和通话记录权限。
- **低功耗待机**：平时无来电时，无障碍服务自动收缩为仅监听系统来电包，日常使用其他 App 不会触发唤醒；响铃时再临时切入全窗口监听，挂断或接通后立即回到待机态。
- **隐私与权限**：仅做归属地和风险提示，不自动挂断或拦截；不申请通讯录、通话记录、短信权限；无广告、无统计 SDK；禁止 Android 系统云备份（`allowBackup=false`）。详见 [PRIVACY.md](PRIVACY.md)。

### 安装与权限配置

1. 安装 APK 后打开 CN Call Guard，按首页引导开启：**来电筛选授权**、**电话状态权限**、**通知权限**、**来电页限定服务（无障碍）** 和 **后台电池不受限制**。
2. **Android 13+ 侧载提示**：如果开启无障碍服务时开关变灰并提示「受限制的设置」，请先前往 **系统设置 → 应用程序 → CN Call Guard → 右上角 `⋮` → 允许受限制的设置**，再返回开启无障碍即可。
3. 可直接在首页点击「号码测试」验证离线库识别或发起系统模拟来电检查悬浮效果。

---

## English

CN Call Guard is an offline-first Android call identification and region prompt app for mainland China number scenarios on overseas Android phones, especially Hong Kong Samsung / One UI devices.

- Android package: `app.cncallguard`
- Minimum Android version: Android 10 / API 29
- Distribution: signed APK via [GitHub Releases](https://github.com/liuyuplus/cn-call-guard/releases)
- Default behavior: notify only, never auto-hang-up or block
- Lookup mode: offline-first database + optional 7-digit prefix-only (`<prefix7>0000`) fallback for newly issued prefixes
- Idle efficiency: dynamic AccessibilityService scoping (listens only to in-call packages when idle; expands only while ringing)
- Android backup: disabled for app data (`android:allowBackup="false"`)
- Not included: contacts permission, call log permission, SMS permission, full-number upload, ads, or analytics

### Build

Configure your Android SDK path in `local.properties` (ignored by git):

```properties
sdk.dir=/path/to/android-sdk
```

Use JDK 17 when building:

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

Debug APK output:

```text
app/build/outputs/apk/debug/app-debug.apk
```

To build, install, and launch on a connected Android phone:

```bash
scripts/install-debug-apk.sh
```

See [docs/DEVICE_TESTING.md](docs/DEVICE_TESTING.md).

To collect real-device troubleshooting evidence:

```bash
scripts/collect-device-test-evidence.sh --install
```

To simulate incoming calls on the official Android Emulator:

```bash
scripts/setup-android-emulator.sh
scripts/start-android-emulator.sh
SEQ_END=5 scripts/test-incoming-calls.sh
```

See [docs/EMULATOR_TESTING.md](docs/EMULATOR_TESTING.md).

### Offline Database

The APK reads one runtime database:

```text
app/src/main/res/raw/cn_offline_seed.db
app/src/main/res/raw/cn_offline_seed_build_id.txt
```

It is generated from the seed files under `data/phone_number_seed/`. Regenerate and verify it after updating seed data:

```bash
python3 scripts/build-offline-seed-db.py
python3 scripts/verify-offline-seed-db.py
```

The generated build id is stored both in the SQLite `metadata` table and in `cn_offline_seed_build_id.txt`. On startup and lookup, CN Call Guard refreshes the copied on-device database whenever the bundled build id changes.

### Release APK

For a GitHub Release build, create a local release keystore first:

```bash
scripts/create-release-keystore.sh
```

Then package a signed release APK:

```bash
scripts/package-github-release.sh release
```

The script verifies the privacy contract (`scripts/verify-privacy-contract.py`), call-policy contract (`scripts/verify-call-policy-contract.py`), and offline seed database before assembling the signed release APK. See [docs/GITHUB_RELEASE.md](docs/GITHUB_RELEASE.md) and [docs/GITHUB_ACTIONS_SIGNING.md](docs/GITHUB_ACTIONS_SIGNING.md).

### Data & Privacy Notice

The bundled offline database is derived from open-source datasets including [`pangongzi/phone`](https://github.com/pangongzi/phone), [`google/libphonenumber`](https://github.com/google/libphonenumber), and [`xdtianyu/PhoneNumber`](https://github.com/xdtianyu/PhoneNumber). See [NOTICE.md](NOTICE.md) and [PRIVACY.md](PRIVACY.md).
