# T3 Code 设置与接口对照

本次以 [T3 Code 42c1d0ab](https://github.com/pingdotgg/t3code/tree/42c1d0ab70afe91798bec3dcad610bc96b0a216e) 为基准，对照 [原版设置面板](https://github.com/pingdotgg/t3code/tree/42c1d0ab70afe91798bec3dcad610bc96b0a216e/apps/web/src/components/settings)、[设置字段](https://github.com/pingdotgg/t3code/blob/42c1d0ab70afe91798bec3dcad610bc96b0a216e/packages/contracts/src/settings.ts#L2338-L2577)、[RPC 定义](https://github.com/pingdotgg/t3code/blob/42c1d0ab70afe91798bec3dcad610bc96b0a216e/packages/contracts/src/rpc.ts#L652-L713) 和[服务端权限](https://github.com/pingdotgg/t3code/blob/42c1d0ab70afe91798bec3dcad610bc96b0a216e/apps/server/src/auth/RpcAuthorization.ts)。Android 与 Windows 共用设置页面。下列服务端设置只影响当前连接的机器，部分功能还取决于服务端版本、能力和账号权限。

## 从哪里使用

| 设置页 | 可用功能 |
| --- | --- |
| 模型与项目默认值 | 新对话、限额备用、文本生成、提交和 PR 文案、审查指南的模型选择。项目可单独设置默认模型、运行权限和工作目录，也可以恢复继承。 |
| 供应商与模型 | 展开供应商，在“模型排序”中调整顺序，保存或恢复默认。收藏和隐藏列表独立保留。 |
| Git 与工作树 | 项目及工作树路径、按主机与所有者组织克隆、自动拉取、子模块策略、分支命名模式、提交文案、PR 模板、审查指南和合并策略。 |
| 对话与服务端 | 分段或整轮显示回复、空闲压缩时机、自动收拢天数、保留有未关闭 PR 的对话、分组和标题生成指令。 |
| 后台与工具 | 后台活动预设、供应商自动更新、工作流和跳过记录、代理反馈模式、浏览器与设备访问、新设备审批。改变服务端开关不会在本机安装相应工具。 |
| 诊断与存储 | 按需查看进程及追踪摘要、数据库占用、清理结果，刷新用量费率。可调整用量保留天数，以及全局日志、浏览器产物和工作树清理策略。手动清理从“关于”移到这里。 |
| 缩放与排版 | 对话分组背景色调保存在本机。首次更改前仍读取旧服务端提供的色调偏好。 |

## 新接入的服务端调用

| 方法 | 调用时机 | 所需权限 |
| --- | --- | --- |
| `server.listTextGeneratorModels` | 手动列出已注册且已启用的文本生成服务的模型。仅提交 ID 和可选的刷新标志。 | `settings:write` |
| `server.getProviderRuntimeModeLimits` | 打开项目默认权限菜单时，查询当前供应商在该项目目录中的限制。仅显示服务端已知的限制原因。 | `orchestration:read` |
| `server.getProcessDiagnostics` | 点击查看进程统计。仅显示进程数、CPU 和内存等汇总。 | `diagnostics:read` |
| `server.getTraceDiagnostics` | 点击查看追踪统计，仅展示计数、阈值和采样时间等概况。 | `diagnostics:read` |
| `server.getDatabaseStorage` | 手动查询数据库大小与可回收空间。读取首个快照后取消订阅。 | `orchestration:read` |
| `server.getStorageCleanupReport` | 查询上次清理的数量和释放空间。无记录时也会取消订阅。 | `orchestration:read` |
| `server.refreshUsageRates` | 手动刷新费用估算所用价格，并清空客户端用量缓存。 | `diagnostics:read` |
| `server.reclaimDatabaseSpace` | 仅在服务端支持且有可回收空间时提供。确认后重新检查能力。服务端会重启，离线期间不会自动重试。 | `environment:maintain` |

多数新增控件走已有的 `server.updateSettings`。修改一般设置需要 `settings:write`，预览隧道与新设备审批需要 `access:write`，供应商自动更新需要 `providers:manage`。模型排序使用 `setProviderModelOrder`，只提交目标供应商。项目覆盖按项目整条替换，保存前用 `server.getSettings` 读取当前值，保留未编辑的字段，省略由服务端保留的 `providerInstances`。如果项目本身配置了脚本、MCP 命令或密钥引用，服务端还可能要求额外权限。跨客户端同时编辑同一项目仍有读写竞争的可能。

## 新增三个设置页

以下 25 个方法均省略 `server.` 前缀。使用前需连接机器并具有读取权限。客户端按当前连接、权限和项目检查请求，服务端仍会验证操作。较旧的服务端可能无法响应这些方法。

| 设置页 | 方法 | 使用范围 |
| --- | --- | --- |
| ACP 注册表 | `searchAcpRegistry`、`prepareAcpRegistryAgent`、`uninstallAcpRegistryManagedBinary` | 搜索最多显示 40 个结果。准备与卸载需要 `providers:manage`。准备可能下载第三方程序，不会自动创建代理实例。 |
| ACP 注册表 | `acceptAcpRegistryUrlAuth`、`logoutAcpRegistry` | 需要 `providers:manage`。只接受当前实例正在等待的登录请求。打开 HTTPS 登录页后需单独确认。 |
| ACP 注册表 | `listAcpRegistrySessions`、`importAcpRegistrySession`、`deleteAcpRegistrySession` | 选择项目后分页查看。导入、删除需要 `orchestration:operate` 和代理支持。已关联线程的会话无法从这里删除。 |
| ACP 注册表 | `listAcpRegistryProviders`、`setAcpRegistryProvider`、`disableAcpRegistryProvider` | 按项目查看连接。修改需 `providers:manage`。可选择支持的协议和服务地址，仅 HTTPS 支持可选 Bearer 令牌。只允许停用非必需连接。 |
| 资源历史 | `probe`、`getProcessResourceHistory`、`getResourceTelemetryHistory`、`getWrappedHistory` | 检测往返延迟。历史统计需 `diagnostics:read`，显示主机或进程的采样数、CPU 和内存峰值、年度活动计数。 |
| 资源历史 | `retryResourceTelemetry`、`signalProcess` | 本页要求诊断读取和 `environment:maintain`。发送中断或强制结束信号前，重新读取子进程列表并核对 PID 和启动时间。 |
| 主机工具 | `upsertKeybinding`、`removeKeybinding` | 需 `settings:write`，按命令 ID、组合键及可选条件修改原版 T3 的快捷键。Temu3Code 原生快捷键仍由本机管理。 |
| 主机工具 | `checkOtlpEndpoint`、`setTelemetryTier`、`checkSecretSource` | 需 `settings:write`。从主机测试 OTLP 地址、确认后调整遥测。验证密钥引用还需 `providers:manage`，只提交服务 ID 和引用。 |
| 主机工具、桌面端登录页 | `prepareTriage`、`reportClientError` | 生成排查提示需要 `orchestration:operate`，草稿不会自动发送。桌面端打开登录页出错后可手动报告错误类型，省略消息、网址和堆栈。 |
| 主机工具 | `commitDesktopUpdate` | 需 `environment:maintain` 和原版桌面宿主更新能力。先用 `updateServer` 请求同渠道版本下载，再确认重启。凭据只在当前连接使用一次。旧宿主可能在准备时重启。Temu3Code 自身更新仍走 GitHub Releases。 |

## 高级主机设置

在设置搜索里输入中文名称或字段名，打开“高级主机设置”，选择一项后按需读取当前机器。保存前会显示机器和目标条目，确认后再次读取设置。如原值发生变化，需刷新后再改。服务端没有提供跨客户端的原子比较写入，复查与写入之间仍有竞争窗口。修改项目清理规则时保留其他项目字段，按原版约定省略由主机保管的供应商实例。

| 类别 | 新增可编辑字段 | 行为 |
| --- | --- | --- |
| 主机和引导 | `environmentName`、`environmentIcon`、`guestSharingEnabled`、`deviceOnboardingCompleted`、`githubStarPromptDismissed` | 清空名称或图标恢复自动值。访客共享开关影响当前主机，不会创建共享链接。 |
| 后台和清理 | `automaticGitFetchInterval`、`providerHealthRefreshInterval`、`deleteOldToolCalls`、`worktreeCleanup` | 间隔以秒输入，按毫秒传输。修改间隔使后台活动进入自定义模式。清理支持全局和项目覆盖。 |
| 对话 | `hiddenThreadTags`、`hideTaggedThreads`、`snoozePresets` | 标签按行编辑，稍后提醒支持分钟数或 JSON 指定星期及时间。 |
| 语音 | `speechModelId`、`speechAcceleration`、`speechModelUnloadTimeout`、`speechProjectCustomWords`、`speechPostProcessingModelSelection` | 修改主机配置，不会自动下载模型。词条别名去重，后处理可以重置。 |
| 额度和价格 | `usageLimitSources`、`usagePriceOverrides`、`usageModelAliases` | 按条目更新或删除，费用按每百万 token 录入。 |
| 设备和服务 | `deviceHosts`、`easDeviceHosts`、`simlockDeviceHosts`、`sourceControlHosts`、`secretProviders` | 编辑单台设备时保留其他主机和未填写的已存令牌。代码托管字段按类型合并。密钥服务移除可能清除引用。 |
| 工具 | `disabledSkills`、`dismissedMcpSignIns`、`setMcpServerEager`、`setProjectMcpServer`、`removeProjectMcpServer`、`revokeCodexMcpToolApprovals` | 可逐项撤销已保存的授权。项目 MCP 通过单服务操作更新，覆盖配置可能在主机运行命令。 |
| 模型 | `migrateModelPreferences` | 仅允许导入服务端仍为 null 的收藏或供应商偏好。已初始化的空列表不会被覆盖。 |

复杂条目可通过 JSON 提交，驱动特有字段由主机验证。多数修改需 `settings:write`，额度源和密钥服务需 `providers:manage`。删除密钥服务、修改项目 MCP 服务需要两者。引用密钥或保留项目脚本时还需相应的供应商或执行权限。

### 原版客户端不能直接写入的字段

原版 [ClientServerSettingsPatch](https://github.com/pingdotgg/t3code/blob/42c1d0ab70afe91798bec3dcad610bc96b0a216e/packages/contracts/src/settings.ts#L2573-L2590) 排除了以下 9 项。新增入口将其中 8 项按服务端返回值展示，已接入的遥测级别使用专用方法。

- `defaultTheme`、`defaultAppearance`、`defaultSidebarRowLayout` 及其三个 `SetAt` 时间戳由原版主题工具管理，客户端只读。Temu3Code 的本地外观独立。
- `telemetryTier` 使用“主机工具”中的 `server.setTelemetryTier` 修改，`telemetryTierUpdatedAt` 由主机记录。
- `rememberCodexMcpToolApproval` 只能经提供“始终允许”的真实授权请求操作。高级设置展示 `codexMcpToolApprovals`，可单独撤销。

静态扫描匹配到本次基准中全部 46 个 `server.*` 方法名和 110 个设置字段名，其中 101 个属于客户端补丁契约。命中可能是只读、权限判断或操作名，不能直接换算成功能完成率。修改原版主机设置不会自动为本机添加相应的语音、主题或设备运行时。扫描范围不含独立的 `provider.*`、`device.*`、`git.*` 等接口族。

## 如何复查

在仓库根目录运行下列命令，参数指向本地 T3 Code 源码。脚本只读两份契约和生产 Kotlin 源码，排除测试与稀疏配置的默认值快照。更新基准版本后，请结合方法签名、服务端授权及实际界面复核输出。

```sh
python3 scripts/check-t3-settings.py /path/to/t3code
```
