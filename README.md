# 风树 (WindTree) — 安卓听书与看书一体化应用

**风树** 是一款原生 Android（Kotlin + Jetpack Compose + Material 3）应用，整合了 **B站有声书精准续播**、**有声书转同步小说文字**、**本地 TXT/EPUB 全功能阅读器** 与 **多引擎 TTS 电子书朗读**。

---

## 核心功能

### 1. B站有声书 & 精准进度记忆
- **一键导入**：支持直接粘贴 B站分享口令、`b23.tv` 短链、完整 URL、`BV号`，以及从 B站 App 直接「分享」到风树；自动解析**多P视频**与 **UGC 合集**。
- **站内搜索**：支持关键词搜索、快捷分类标签、综合/最多播放/最新发布排序。
- **彻底不丢进度**：每 3 秒及暂停/切集自动保存精确到毫秒的进度和每集完播状态，首页「继续上次」与独立「历史记录」时间线随时回溯。
- **完备听书体验**：Media3 后台播放与锁屏/通知栏/蓝牙线控、0.5x~3.0x 倍速、定时关闭（支持播完本集停止）、按书自定义跳过片头片尾、时间点打点书签、离线音频缓存下载（单集/批量后 5 集）。

### 2. 有声书转文字 & 同步看小说模式
- 听书页顶部一键切换「听书封面」↔「同步小说」。
- **三级转写管线**：
  1. 优先秒级提取 **B站原生字幕 / AI 字幕**（填入 B站 Cookie 可解锁更多 AI 字幕）；
  2. 无字幕时支持 **Whisper 兼容 API**（OpenAI / Groq / 硅基流动 SenseVoice / 自建 Faster-Whisper），内置 Android 原生无损音频自动分片器，超长单集也能顺利转写；
  3. 支持手动导入/粘贴 **SRT / LRC / 纯小说文本** 自动对齐同步。
- 播放时自动高亮当前句并平滑滚动，点击任意句子音频立刻跳转，支持字号调节与整集文本复制，所有转写结果本地持久化缓存。

### 3. 本地电子书导入与全功能阅读器
- 支持导入本地 **TXT**（自动检测 UTF-8 / GB18030 / GBK 编码并智能分章）与 **EPUB**（完整解析封面、作者、目录与正文）。
- 支持**上下滚动**与**左右翻页**两种阅读模式，内置 5 套护眼配色（洁白 / 护眼绿 / 羊皮纸 / 深邃夜 / 纯黑 OLED）、字号/行距/独立亮度调节、目录跳转、书内全文搜索、书签与读书笔记、底部电量/时间/章节进度栏。

### 4. 多引擎电子书转语音 (TTS)
- 阅读器内一键开启语音朗读，自动逐段高亮跟随、跨章节无缝连读、支持后台锁屏朗读与定时停止。
- 支持三种语音引擎实时切换：
  - **系统 TTS**（离线免费，兼容手机内置引擎、讯飞语记、MultiTTS 等）
  - **Edge-TTS**（在线神经网络自然人声，内置晓晓/云希/云健等多位中文主播）
  - **自定义 TTS API**（兼容 OpenAI `/v1/audio/speech` 的任意语音服务）

### 5. B站官方扫码登录 & 软件内自动更新
- **B站扫码登录**：设置页一键生成官方二维码并轮询状态，扫码后自动获取完整登录态与昵称展示。
- **软件内检查更新**：默认对接 GitHub Releases（`treeofwind/reading-treewind`），支持启动静默检测、手动检查、自定义国内下载加速镜像、带进度条下载并调起系统安装器覆盖升级。

---

## GitHub Actions 云端自动发版

仓库已内置 [.github/workflows/release.yml](.github/workflows/release.yml)。每次发新版只需打标签并推送：

```bash
git tag v1.0.1
git push origin v1.0.1
```

GitHub Actions 会自动运行单元测试、编译 APK 并发布到 GitHub Releases，手机上的「风树」随后即可直接检测到新版本并一键下载更新。

> **实现永久无损覆盖安装（可选推荐）**：
> 在本机用 `keytool` 生成一份固定签名证书（`.jks`），将 Base64 内容及密码填入 GitHub 仓库 `Settings → Secrets and variables → Actions` 的以下 4 个 Secret：
> - `SIGNING_KEYSTORE_BASE64`
> - `SIGNING_STORE_PASSWORD`
> - `SIGNING_KEY_ALIAS`
> - `SIGNING_KEY_PASSWORD`
>
> 配置后，云端每次构建都会使用同一签名打包 Release APK，手机端覆盖安装无需卸载重装。

---

## 本地构建与安装

```powershell
$env:JAVA_HOME = "C:\Users\<你的用户名>\.jdks\jbr-21.0.11"
cd e:\06_Code\WindTree
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug
```

编译产物 APK 路径：
`e:\06_Code\WindTree\app\build\outputs\apk\debug\app-debug.apk`
