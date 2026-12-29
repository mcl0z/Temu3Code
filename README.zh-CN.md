<div align="center">

<img src="docs/screenshots/hero-banner.png" alt="Temu3Code Banner" width="100%" />

<br /><br />

[English](README.md) · **简体中文**

[![Latest Release](https://img.shields.io/github/v/release/mcl0z/Temu3Code?include_prereleases&label=Release&color=2e7d32)](https://github.com/mcl0z/Temu3Code/releases)
![Android 10+](https://img.shields.io/badge/Android-10%2B-3ddc84?logo=android&logoColor=white)
![Windows x64 and ARM64](https://img.shields.io/badge/Windows-x64%20%7C%20ARM64-0078d4?logo=windows&logoColor=white)
![Kotlin · Compose](https://img.shields.io/badge/Compose-Multiplatform-7f52ff?logo=kotlin&logoColor=white)
[![License: Apache-2.0](https://img.shields.io/badge/License-Apache--2.0-blue)](LICENSE)

**[下载最新版（Android APK / Windows .zip & .msi）](https://github.com/mcl0z/Temu3Code/releases)** · [界面预览](#界面预览) · [核心特性](#核心特性) · [快速开始](#快速开始) · [从源码构建](#从源码构建) · [项目结构](#项目结构)

</div>

---

**Temu3Code** 是一个独立维护的 **Android + Windows 桌面双端同源** [T3 Code](https://github.com/pingdotgg/t3code) 原生客户端，基于 Kotlin 与 Compose Multiplatform 构建。通过 SSH 隧道、局域网直连或 T3 Connect，在手机与桌面端随时管理多供应商 AI Agent、审批敏感操作、编排多子代理并统一交付每轮构建产物。

- **独立包名，同机共存**：Android 包名为 `com.mcl0z.temu3code`，Windows 使用独立 `upgradeUuid` 与配置目录，可与上游 Trefoil 同机安装互不干扰。
- **双端同源演进**：移动端与桌面端共享核心 Compose UI、协议层与会话运行时，新特性同步落地双端。

---

## 界面预览

### Windows / 宽屏桌面工作台

<div align="center">
  <img src="docs/screenshots/desktop-workspace.png" alt="Temu3Code Desktop Workspace" width="100%" />
  <br />
  <sub>左侧导航轨与多供应商会话列表 · 右侧主工作区展示本轮产物托盘、子代理折叠摘要、吸底任务进度条与顶栏产物库入口</sub>
</div>

<br />

### Android 移动端实机画面

<div align="center">
<table>
  <tr>
    <td align="center" width="33%"><img src="docs/screenshots/mobile-threads.png" width="260" alt="多供应商统一列表与自定义图标" /></td>
    <td align="center" width="33%"><img src="docs/screenshots/mobile-artifacts.png" width="260" alt="本轮产物托盘与顶栏产物库" /></td>
    <td align="center" width="33%"><img src="docs/screenshots/mobile-orchestration.png" width="260" alt="多子代理折叠与吸底任务条" /></td>
  </tr>
  <tr>
    <td align="center"><sub><b>多供应商列表与自定义图标</b><br/>按「需要处理 / 处理中 / 最近」分层聚合</sub></td>
    <td align="center"><sub><b>本轮产物托盘与产物库</b><br/>APK 一键安装 · 多类型色标 · 速率与进度</sub></td>
    <td align="center"><sub><b>多子代理折叠与吸底任务条</b><br/>单行重叠头像摘要 · 三态可展开清单</sub></td>
  </tr>
</table>
</div>

---

## 核心特性

### 本轮产物托盘与对话级产物库
- **单轮产物聚合托盘**：同一回合输出的安装包、图片与文档自动归入统一托盘，顶部汇总分类数量与总大小，支持一键「全部保存」。
- **四态主产物卡片**：APK、附件与工具输出置顶展示——未下载、下载中（实时百分比、速率、剩余时间与取消）、已就绪（直接主按钮「安装 / 打开」）、失败重试。
- **文件名中间省略与类型色标**：长文件名默认中间省略（`temu3code-…1.0.0-release.apk`），保留版本号和后缀；APK / MSI / ZIP / PDF / HTML / MD / JSON / PNG 均配有独立色标。
- **顶栏产物库面板**：点击顶栏产物入口即可跨回合浏览整段对话的全部文件，按「安装包 / 图片 / 文档」筛选，同类旧版构建自动标记「已替代」。

### 多供应商编排与目录级斜杠命令
- **多子代理单行折叠**：无论来自 `subagent` 工具事件还是 Orchestrator 派发的孤立子代理，2 个及以上自动折叠为单行重叠头像摘要组（准确统计运行中 / 空闲 / 已完成 / 失败），点击原地展开明细。
- **跨供应商自由切换**：修复从 Antigravity 切换至 OpenCode / Claude / Codex 后误判「供应商已锁定」的问题，跨模型与跨供应商无缝交接。
- **按工作目录加载专属 `/` 命令与技能**：按 `(instanceId, cwd)` 动态拉取并缓存工作目录快照，支持 OpenCode、Claude、Codex、Antigravity 等各 Harness 专属命令与项目 Skills，并在新建对话弹窗同步支持 `/` 补全。

### 吸底三态任务进度条与自定义会话图标
- **吸底三态 Todo 进度条**：默认单行胶囊展示当前步骤进度，点击原地展开完整可滚动清单，向下轻滑可折叠收纳至输入框后方；展开偏好持久化保存，耗时与子代理胶囊自动平滑避让。
- **双端持久化自定义图标**：支持 1~4 字符渐变徽章（10 套色板、圆角方/圆形切换）与本地图片居中裁剪导入，列表长按、菜单与顶栏头像均可编辑。

### 桌面端交互与完整 T3 运行时能力
- **桌面端快捷操作**：支持 `Ctrl+V` / `Cmd+V` 粘贴剪贴板文件与截图位图、窗口拖拽上传附件，内置全部 13+ 供应商图标。
- **完整 T3 交互协议**：支持安全密文输入（`request_secret`）、内联审批与子线程审批穿透、提问卡、流式命令输出与 Force Stop、`Plan` 模式、Checkpoint 检查点回滚、Diff 变更审查、PR 与 Issue 面板、设备屏幕与端口转发。
- **原生双语与自定义字体**：简体中文 / English 实时切换免重启，内置 `Inter`、`JetBrains Mono`、`Comic Sans` 与 `jf open 粉圆` 字体。

---

## 快速开始

### 1. 下载安装

前往 [Releases 页面](https://github.com/mcl0z/Temu3Code/releases) 获取对应平台安装包：

| 平台 | 产物 | 说明 |
|---|---|---|
| **Android（10+）** | `temu3code-*-release.apk` | 包名 `com.mcl0z.temu3code`，可与原版 Trefoil 同机共存 |
| **Windows（x64 便携版）** | `Temu3Code-windows-x64-portable.zip` | 解压后双击 `Temu3Code.exe` 免安装即用 |
| **Windows（x64 安装版）** | `Temu3Code-windows-x64.msi` | 标准安装器，支持同 UUID 覆盖升级 |
| **Windows（ARM64 便携版）** | `Temu3Code-windows-arm64-portable.zip` | 原生支持 Windows on Arm，解压即可运行 |
| **Windows（ARM64 安装版）** | `Temu3Code-windows-arm64.msi` | 为 Windows on Arm 的所有用户安装，需要管理员权限 |

### 2. 连接到 T3 Code 主机

确保目标机器上已运行 T3 Code，在 Temu3Code 中任选一种方式连接：

- **SSH 隧道（推荐）**：填写主机地址与凭据并校验 SSH 指纹，客户端自动发现远端 T3 服务并将所有流量封装在 SSH 隧道内，无需公网暴露端口。
- **直接配对（Direct Pairing）**：粘贴 T3 环境生成的配对链接即可连接（公网强制 HTTPS，私有局域网 IPv4 可在环境设置中显式允许 HTTP）。
- **T3 Connect**：在 T3 Code 的 **Settings -> Sharing & access** 开启后配对一次，客户端自动在 LAN、Tailscale 与中继隧道间择优切换。

### 安全模型

- Android 凭据由 Android Keystore 加密存储并排除系统备份；桌面端保存在独立用户配置目录（Windows `AppData/Roaming/Temu3Code`、macOS `Library/Application Support/Temu3Code`、Linux `~/.config/temu3code`）。
- 强制校验 SSH 主机指纹，变更时 fail-closed；客户端退出不影响远端 Agent 继续运行，断线不自动重放不确定状态的写操作。

---

## 从源码构建

环境要求：**JDK 21**；构建 Android 端另需 **Android SDK Platform 37.0**（通过 `ANDROID_HOME` 或 `android/local.properties` 配置）。

> 注：Compose UI 模块体量较大，首次全量编译建议为 Kotlin 编译器分配 `6g~7g` 堆内存（`-Dkotlin.daemon.jvm.options=-Xmx6g`）。

### 桌面端（Windows / macOS / Linux）

```sh
cd android
# 编译校验
./gradlew :desktop:compileKotlin -Dkotlin.daemon.jvm.options=-Xmx6g

# 本地启动桌面端
./gradlew :desktop:run

# 打包当前平台分发目录与安装器
./gradlew :desktop:createDistributable -Dkotlin.daemon.jvm.options=-Xmx6g
./gradlew :desktop:packageMsi          # Windows
./gradlew :desktop:packageDmg          # macOS
```

### Android 端与测试

```sh
cd android
# 运行核心与 UI 单元测试
./gradlew :core:model:test :core:ssh:test :core:protocol:test :core:session:test :app:testDebugUnitTest -Dkotlin.daemon.jvm.options=-Xmx6g

# 构建 Release APK
./gradlew :app:assembleRelease -Dkotlin.daemon.jvm.options=-Xmx6g
```

### GitHub Actions 自动发版

仓库内置 [`.github/workflows/release-dual.yml`](.github/workflows/release-dual.yml)：

- 推送 `v*` 标签后，`windows-latest` 和 `windows-11-arm` 分别构建 x64 和 ARM64 版本，各自把 ZIP 便携包和 MSI 安装包上传至对应的 GitHub Release。
- 同时支持在 Actions 页面通过 `workflow_dispatch` 手动按需构建 Android 或 Windows 产物。

---

## 设置与接口

[原版设置与接口对照](docs/T3_SETTINGS_PARITY.md)列出双端设置入口、所需权限、未对接功能和复查命令。

## 项目结构

| 路径 | 说明 |
|---|---|
| `android/core/model` | 跨端领域模型，消息、产物与子代理数据结构 |
| `android/core/protocol` | T3 Effect RPC 协议编解码与传输层 |
| `android/core/ssh` | SSH 认证、主机发现、命令执行与端口转发 |
| `android/core/session` | 会话鉴权、事件流订阅、工作目录快照与指令调度 |
| `android/app` | 共享 Compose UI、Android 入口、加密存储与桌面小组件 |
| `android/desktop` | Compose Desktop 入口、剪贴板/拖拽附件与本地存储 |
| `protocol` | 平台无关协议规范与测试夹具 |

---

## 开源协议与致谢

- 许可证：**Apache License 2.0**，详见 [LICENSE](LICENSE) 与 [NOTICE](NOTICE)
- 衍生致谢：早期架构衍生自 [tajchert/trefoil](https://github.com/tajchert/trefoil)（Apache-2.0）与 [Flocket](https://github.com/tajchert/flocket)（Apache-2.0）
- 协议与供应商图标：[T3 Code MIT License](licenses/T3-Code-MIT.txt)
- 内置字体：`Inter`、`JetBrains Mono`、`jf open 粉圆（jf-openhuninn）`（SIL Open Font License 1.1）

<sub>Temu3Code is an independent client for T3 Code.</sub>
