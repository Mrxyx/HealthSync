# HealthSync

<p align="center">
  <img src="screenshots/healthsync_main.jpg" width="250" alt="HealthSync 主界面"/>
</p>

> 将三星健康 (Samsung Health) 的运动数据同步到 Strava 的 Android 应用

[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)
[![Platform](https://img.shields.io/badge/Platform-Android-green.svg)](https://developer.android.com)
[![Kotlin](https://img.shields.io/badge/Kotlin-1.9-purple.svg)](https://kotlinlang.org)
[![Min SDK](https://img.shields.io/badge/Min%20SDK-29-orange.svg)](https://developer.android.com/about/versions/10)

## 功能特性

- ✅ 自动发现三星健康中的运动记录
- ✅ 支持多种运动类型（跑步、骑行、游泳、徒步等）
- ✅ 手动单个同步或批量同步
- ✅ 后台自动定期同步
- ✅ 同步状态追踪和错误重试
- ✅ 将运动、睡眠、步数和心率导出为文件，供 AI、脚本或其他应用使用

## 截图展示

<table>
  <tr>
    <td align="center"><img src="screenshots/healthsync_main.jpg" width="200"/><br/><b>HealthSync 主界面</b></td>
    <td align="center"><img src="screenshots/samsung_health.jpg" width="200"/><br/><b>Samsung Health 授权</b></td>
    <td align="center"><img src="screenshots/strava_synced.jpg" width="200"/><br/><b>Strava 授权</b></td>
  </tr>
</table>

## 系统要求

- Android 10.0 (API 29) 或更高版本
- 三星设备（需安装 Samsung Health 6.22+）
- Strava 账号

## 快速开始

### 1. 克隆项目

```bash
git clone https://github.com/YOUR_USERNAME/HealthSync.git
cd HealthSync
```

### 2. 配置 Strava API

1. 在 [Strava Developer Portal](https://www.strava.com/settings/api) 创建应用，记录 Client ID 和 Client Secret
2. 设置 "Authorization Callback Domain" 为你的域名（例如 `yourdomain.com`）
3. 复制配置模板并填入你的凭据：

```bash
cp local.properties.template local.properties
```

编辑 `local.properties`：

```properties
STRAVA_CLIENT_ID=你的Client_ID
STRAVA_CLIENT_SECRET=你的Client_Secret
STRAVA_REDIRECT_URI=https://yourdomain.com/strava/callback
```

> ⚠️ **安全提示**：`local.properties` 已在 `.gitignore` 中，请勿提交包含真实凭据的文件。

### 3. 配置 App Link（可选但推荐）

为了让 OAuth 回调自动唤起 App，需要在你的域名上部署 `/.well-known/assetlinks.json`：

<details>
<summary>Cloudflare Worker 示例</summary>

```js
export default {
  fetch(req) {
    const url = new URL(req.url);
    if (url.pathname === '/.well-known/assetlinks.json') {
      return new Response(JSON.stringify([{
        relation: ['delegate_permission/common.handle_all_urls'],
        target: {
          namespace: 'android_app',
          package_name: 'com.healthsync',
          sha256_cert_fingerprints: ['<your SHA256 fingerprint>']
        }
      }]), { headers: { 'content-type': 'application/json' } });
    }
    return new Response('Not found', { status: 404 });
  }
};
```

</details>

若暂时无法部署 App Link，可在服务器端对 `/strava/callback` 做 302 跳转到 `healthsync://strava/callback?...`。

### 4. Samsung Health 开发者模式

在 Samsung Health 应用中启用开发者模式以进行测试。

### 5. 安装 Rust 工具链

导出文件由 `rust/health-export` 中的 Rust 库生成，构建前需要：

```bash
rustup target add aarch64-linux-android armv7-linux-androideabi
cargo install cargo-ndk
```

构建使用 JDK 17。还需要在 Android Studio 的 SDK Manager 中安装 NDK（建议 r28 或更高版本）。

### 6. 构建项目

```bash
./gradlew assembleDebug
```

## 使用方法

1. 安装应用后，点击"连接"按钮连接三星健康
2. 授权应用访问三星健康数据
3. 点击"连接"按钮连接 Strava 账号
4. 完成 Strava OAuth 授权
5. 点击刷新按钮发现新运动
6. 点击单个运动的上传按钮，或使用"同步全部"批量上传

## 导出健康数据

连接三星健康后，在"导出健康数据"卡片中选择一个文件夹。首次导出读取全部历史记录，之后只更新有变化的部分。

| 文件 | 内容 |
|------|------|
| `summary/2026-12-27.md` | 一天的可读摘要，适合直接交给 AI |
| `records/2026-12.jsonl` | 当月全部记录，每行一条 JSON |
| `samples/exercise-….jsonl`、`samples/heart_rate-2026-12-27.jsonl` | 逐点心率、步频、速度、功率 |
| `routes/exercise-….gpx` | GPS 轨迹，会暴露你的住址，分享前请注意 |

所有记录使用相同的外层字段（`id`、`kind`、`source`、`start`、`end`、`updated_at`），只有 `data` 随类型变化，单位写在字段名中。

> 未经三星合作伙伴审核的版本，只能在三星健康的开发者模式（开启 "Developer Mode for Data Read"）下读取数据。

## 项目结构

```
app/src/main/java/com/healthsync/
├── HealthSyncApplication.kt      # Application 类
├── di/
│   └── AppModule.kt              # Hilt 依赖注入
├── data/
│   ├── model/Models.kt           # 数据模型
│   └── local/                    # Room 数据库
├── samsung/
│   ├── SamsungHealthConnectionManager.kt
│   └── SamsungHealthRepository.kt
├── strava/
│   ├── api/StravaApi.kt          # Retrofit API
│   ├── StravaAuthManager.kt      # OAuth 管理
│   ├── StravaAuthCallbackActivity.kt
│   └── StravaUploadService.kt
├── converter/
│   ├── GpxGenerator.kt           # GPX 文件生成
│   └── TcxGenerator.kt           # TCX 文件生成
├── sync/
│   ├── SyncManager.kt            # 同步管理
│   ├── SyncWorker.kt             # WorkManager
│   └── ...
└── ui/
    ├── MainActivity.kt           # 主界面
    ├── MainViewModel.kt
    └── theme/
```

## 技术栈

| 类别 | 技术 |
|------|------|
| **语言** | Kotlin |
| **UI** | Jetpack Compose + Material 3 |
| **架构** | MVVM + Hilt DI |
| **网络** | Retrofit + OkHttp |
| **数据库** | Room |
| **后台任务** | WorkManager |
| **认证** | OAuth 2.0 with DataStore |

## 注意事项

- Samsung Health SDK 仅在三星设备上可用
- 首次发布需要向三星提交 Partner Request
- Strava API 有速率限制，避免短时间内大量上传
- 同步窗口默认为最近 365 天，可在代码中调整

## Contributing

欢迎提交 Issue 和 Pull Request！

1. Fork 本仓库
2. 创建功能分支 (`git checkout -b feature/amazing-feature`)
3. 提交更改 (`git commit -m 'Add some amazing feature'`)
4. 推送到分支 (`git push origin feature/amazing-feature`)
5. 创建 Pull Request

## License

MIT License - 详见 [LICENSE](LICENSE) 文件
