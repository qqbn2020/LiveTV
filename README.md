# 电视直播

一款适用于 **Android TV / 手机** 的电视直播 App。三播放内核可切换、四种直播源格式通吃、支持节目单和回看，播放界面干净清爽。工程为纯 **Kotlin** 实现。

**[⬇️ 下载最新版 APK](https://github.com/qqbn2020/LiveTV/releases/latest/download/LiveTV.apk)** · [全部版本](https://github.com/qqbn2020/LiveTV/releases)

---

## 下载安装

1. 点击上面的 **下载最新版 APK**（或打开 [Releases 页面](https://github.com/qqbn2020/LiveTV/releases)，在最新版本下点击 `LiveTV.apk`）；
2. 把 APK 拷贝到电视盒子 / 手机（U 盘、微信文件传输、局域网均可）；
3. 在设备上点击安装（电视上用文件管理器打开），如提示"未知来源"允许即可；
4. 打开 App，按弹窗提示进入设置，添加你的直播源地址即可开始观看。

> 版本发布后由 GitHub Actions **自动构建并挂到 Release**，上述直链永远指向最新版。APK 约 52 MB（内置三套播放内核，已开启 R8 混淆与资源收缩），支持 Android 5.0 及以上、TV 盒子与手机通用。

## 界面预览

> 以下截图仅展示应用自身界面（分组 / 频道列表、首次启动引导），播放区域为黑屏，不含任何真实节目画面、频道台标或直播源地址。

| 分组与频道列表 | 分组切换 |
| --- | --- |
| ![分组与频道列表](docs/images/channel-panel.png) | ![分组切换](docs/images/channel-groups.png) |

| 首次启动 · 无源引导 |
| --- |
| ![首次启动引导](docs/images/onboarding.png) |

## 核心功能

### 播放

- **三内核自由切换**（设置 → 播放设置 → 播放内核）：
  - ExoPlayer — 系统硬解，HLS / DASH / RTMP / RTSP，支持**直播时移**（暂停、±30 秒、拖动进度、回到直播）；
  - IJKPlayer — FFmpeg 解码，软解 / 硬解可切；
  - libmpv — FFmpeg + libass，软字幕能力最强；
  - 内核切换后自动重载当前频道，上层功能（回看、EPG、弹幕）与内核无关。
- **线路降级**：同一频道多个地址，播放失败自动切下一条，全部失败重试一次。
- **画面比例**：适应 / 拉伸 / 裁剪；缓冲时长、解码方式（硬解优先 / 软解）可调。
- **干净的播放界面**：全屏只显示视频画面，频道信息按 INFO 键临时呼出、6 秒自动消失，无常驻时钟 / 提示条 / 转圈。

### 直播源（四种格式自动识别）

| 格式 | 说明 |
| --- | --- |
| M3U / M3U8 | 支持台标、频道号、UA / Referer 请求头、catchup 回看属性 |
| TXT | `名称,地址` 一行一个，`分组,#genre#` 分组，`#` 拼接多线路 |
| XML（TVBox） | `<channels>` 分组 / 频道结构 |
| JSON（FongMi） | `lives` / `groups` 结构，子源递归合并 |

- 多源管理：保存、切换、编辑、删除、刷新；支持网络地址、本地文件；
- 深链一键加源：`livetv://add?url=...&name=...&epg=...`（浏览器、二维码均可触发）；
- 需要外置运行时（jar/js/py）的源无法执行，会跳过并提示。

### 节目单与回看

- **EPG 节目单**：标准 XMLTV，显示当前 / 下一档节目与进度条；
- **回看 Catchup**：支持 `{utc}` / `{utcend}` / `{(b)格式}` / `{(e)格式}` / `catchup-replace` 等模板，节目单里点击已结束节目即可回看；
- 长按 OK（TV）或长按频道（手机）打开节目单。

### 其他

- **频道面板**：分组 / 频道 / 多线路，频道收藏（虚拟「收藏」分组）、频道搜索、分组长按隐藏；
- **直播弹幕**：源里带弹幕地址的频道（B 站 XML / JSON 格式）自动滚动弹幕，可开关；
- **局域网播放页**：手机 / 电脑浏览器访问 `http://电视IP:8899` 直接看，`/playlist.m3u` 可导出到其他播放器；
- **TV 遥控器完整适配**：上下切台、左右 / OK 开面板、数字选台、菜单键进设置、开机自启可开关；
- **手机触屏适配**：单击呼出面板、上下滑切台、双击工具栏、长按频道菜单。

## 快速上手

1. **添加直播源**：设置页 →「添加直播源」，填入名称和地址（网络 URL 或本地文件），EPG 地址可选；
2. **看节目**：上下键 / 滑动切台，OK / 单击开面板选台；
3. **切换内核**：设置 → 播放设置 → 播放内核，遇到播放不了的频道换一个内核试试。

### 遥控器按键

| 按键 | 作用 |
| --- | --- |
| 上 / 下 | 切换频道 |
| 左 / 右 / OK | 打开频道面板 |
| 长按 OK | 当前频道节目单（含回看） |
| 菜单键 | 设置 |
| 数字键 | 频道号跳台（1.5 秒自动跳转） |
| INFO | 临时显示频道信息，6 秒自动隐藏 |
| 返回 | 关闭面板 → 双击退出 |

## 自行构建

工程为纯 **Kotlin** 实现（37 个 `.kt`，无 `.java` 源码）。

| 组件 | 版本 |
| --- | --- |
| Kotlin | 2.2.10（`kotlin-android` + `kotlin-stdlib`，`jvmTarget = 17`） |
| Android Gradle Plugin | 8.6.1 |
| Gradle / JDK | 8.7 wrapper / JDK 17+ |
| compileSdk | 34（minSdk 21 / targetSdk 34） |

源码沿用 Java 目录布局，统一放在 `app/src/main/java`（`app/src/test/java` 为 JVM 单测），Kotlin 插件默认已包含该目录，无需额外配置 `sourceSets`。

```bat
set JAVA_HOME=C:\path\to\jdk-17

rem 跑单测（CatchupUtil / 模型去重与复制语义）
gradlew.bat testDebugUnitTest

rem 构建调试包与混淆发布包
gradlew.bat assembleDebug
gradlew.bat assembleRelease
```

需要 JDK 17 + Android SDK Platform 34（Android Studio 打开也会自动配置）。产物在 `app/build/outputs/apk/release/app-release.apk`（已开启 R8 混淆 + 资源收缩，debug 密钥签名，可直接安装）。

> 构建时可能出现 2～3 条 `R8: An error occurred when parsing kotlin metadata` 警告：AGP 8.6.1 自带的 R8 不认识 Kotlin 2.2 的元数据，仅表示跳过 Kotlin 元数据优化，不影响编译结果、混淆产物与运行。需要彻底消除可把 AGP 升到 8.13+（同步升 Gradle 8.13+）；直接降 Kotlin 到 2.1 及以下不可行，`libs/libmpv-classes.jar` 由 Kotlin 2.2 编译，低版本编译器会直接报元数据版本不兼容。

**自动构建**：仓库自带 `.github/workflows/release.yml`，推送 `v*` 标签即自动跑单测、构建混淆版 APK 并创建 Release 挂载 `LiveTV.apk`；也可在 Actions 页面手动触发。

## 常见问题

- **解析不到频道**：确认地址可访问；TXT 源必须有 `分组,#genre#` 行；编码支持 UTF-8 / GBK。
- **没有节目单**：源未配 EPG，或频道 `tvg-id` 与 EPG 不匹配；可在设置里为源补填 EPG 地址。
- **播放失败**：多为源失效或需要特定 UA / Referer；可在源里设置 UA，或换播放内核再试。
- **时移不可用**：直播时移仅 ExoPlayer 内核 + HLS 流支持；其他内核 / 格式会自动回退普通直播。

## 免责声明

- 本应用是一个**播放器工具**，本身不提供、不内置、不推荐任何直播源，也不包含任何频道内容；应用首次启动时需要用户自行添加直播源地址或本地文件。
- 用户通过本应用访问的所有内容均来自用户自行配置的第三方地址，与本项目开发者无关。
- 使用者应确保所添加的直播源已获得合法授权，并遵守所在国家/地区的法律法规；因使用不当产生的任何法律责任由使用者自行承担。
- 本项目仅供学习与技术交流使用，请勿用于任何商业或非法用途。
