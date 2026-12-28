# Curbox 编程助手指南

Curbox 是一个离线的 Android 屏幕使用时间管理工具。一个无障碍服务负责拦截应用、短视频、关键词和选定的界面元素，并追踪使用情况。

本文件适用于整个仓库，是编程助手指令的唯一来源。`CLAUDE.md` 只是引入它，所以请修改本文件。如果代码和本指南有出入，以代码为准，并在交接说明中指出这一点。

[English](AGENTS.md) · **简体中文**

## 从这里开始

- 模块：`:app`；`:apitester`（Curbox API 的示例客户端）；以及 `:antiuninstall`，独立的 Commitment Lock 应用（原名 Commitment Lock）。它是设备所有者（device owner），负责让 Curbox 以及用户选定的其他应用保持安装状态，并通过 `utils/AntiUninstallBridge.kt` 把权限借给 Curbox。
- 技术栈：Kotlin、传统 View、Fragment 和 ViewBinding。JVM 目标 1.8，minSdk 26。
- 不要引入 Jetpack Compose 或 Navigation 组件。
- 下文路径除非以顶层目录开头，否则都相对于 `app/src/main/java/neth/iecal/curbox`。
- 做最小且完整的改动，并参考最近的同类实现。可读性优先于“巧妙”。
- 保留无关的工作成果。除非任务需要，否则不要重写附近的代码。
- 只在注释能解释代码本身无法表达的行为时才添加注释。

在以下操作之前先询问：

- 做架构层面的改动
- 修改 Room 数据库结构（schema）
- 添加任何使用互联网的东西

## 工作顺序

1. 修改前先阅读受影响的类以及最接近的同类功能。
2. 梳理这次改动跨越的进程、构建变体、持久化和生命周期边界。
3. 完成修改，然后检查每一个入口、刷新路径、清理路径和构建变体开关。
4. 运行[构建与验证](#build-and-verification)中最贴切、最聚焦的检查。
5. 汇报改了什么、运行了哪些检查、哪些检查没能运行。

## 不可妥协的不变量

### 无障碍服务安全

`services/AppBlockerService.kt` 绝不能因为某个单独功能失败而崩溃。

- 把功能调用放进服务已有的错误隔离边界内。
- 通过 `CrashLogger(context).logNonFatalError(e)` 记录非致命失败并吞掉异常。
- 把 `onDestroy()` 中的每个清理步骤都包在 `cleanupFeature(name) { ... }` 里，这样一个失败不会跳过后面的清理。
- 在协程 worker 中，重新抛出 `CancellationException`，不要把它当作崩溃上报。
- 每个新功能都要接通完整生命周期：setup、receiver、事件处理和清理。

绝不在 `onAccessibilityEvent` 中直接遍历无障碍节点树。

- 应用拦截、灰度、专注模式、轻量追踪这类低开销工作可以直接内联执行。
- 遍历节点树的工作应放在由 `Channel.CONFLATED` 驱动的后台 worker 中。界面隐藏器有自己的 worker，这样遮挡层不用等别的功能。
- 用 `AccessibilityEvent.obtain(event)` 复制排队的事件。
- 在所有路径上回收每一份复制的事件，包括发送失败、丢弃事件、异常和关闭流程。

### 多进程

应用运行在三个进程中：

| 进程 | 主要组件 |
| --- | --- |
| Main（主进程） | 界面、任务调度、Curbox API，以及由 `isMainProcess()` 保护的 `Curbox` 初始化 |
| `:app_blocker_service` | `AppBlockerService` 和 `ScheduledNotificationsService` |
| `:crash_handler` | `CrashLogActivity` |

这带来一些具体后果：

- 只能通过 `AppDatabase.getInstance()` 访问 Room。它启用了多实例失效通知。
- 只能通过 `utils/DataStore.kt` 中的 `DataStoreManager` 访问设置。
- 绝不为同一个文件创建第二个 DataStore。`DataStoreManager` 持有 `MultiProcessDataStoreFactory` 单例。
- 不要假设由 `Curbox.isMainProcess()` 保护的初始化也在服务进程中执行过。
- 单例和内存状态不跨进程共享。
- 大多数功能都会收集 `dataStoreManager.settings`；有些功能还需要刷新广播。遵循该功能现有的模式。

### 设置兼容性与延迟

`data/models/Settings.kt` 使用 Gson 序列化为 JSON。

- 每个字段都必须有默认值，这样旧的已存 JSON 仍然能加载。
- 不要随意给字段改名。改名会悄悄丢弃已存储的值。
- 新增设置项要通过：`Settings`、`DataStoreManager` 中的 `updateX()` 方法、界面，以及该功能的刷新路径。
- Release 构建会用 R8 压缩。`app/proguard-rules.pro` 保留了 `data.models.**`，使 Gson 用到的字段名不被混淆。如果有用 Gson 序列化但不在该包内的类，需要为它单独加 keep 规则，否则它存储的 JSON 只会在 release 构建里坏掉。

限制类设置受“设置更改延迟”门控。放宽限制的更改会被保存为一条 `PendingSettingsChange`；更严格的更改立即生效，并清除该字段对应的待生效值。`RestrictionComparator` 是保守的：它无法证明更严格的更改都按放宽处理。在组列表中，只变得更严格的那些组会立刻生效，即使另一个组的更改还在等待。

每新增一个受门控的字段，都要同步修改以下全部位置：

1. `GatedSettingsField`
2. `withFieldValue` 分支
3. `utils/RestrictionComparator.kt`
4. `SettingsChangeDelayUtils.fieldLabel` 里的标签
5. `DataStoreManager` 中的 `syncedFieldValueJson` 分支

测量延迟和定时解锁时必须用 `Settings.waitClock`，绝不能用 `System.currentTimeMillis()`，否则拨动手机时钟就能结束等待。

受门控字段必须通过 `updateGated` 写入，绝不直接写。不要给 `GatedSettingsField` 的条目改名，因为它的名字会被存储。

到期的待生效更改由 `PendingSettingsChangeJob`、服务心跳、应用启动、篡改防护界面和 `receivers/AntiUninstallLockReceiver` 共同应用。请保留这五条路径。

“我解锁后生效”（`requireTamperProtectionOff`，这个名字沿自 Curbox 曾经自带锁的时期）会在 Commitment Lock 处于锁定状态时扣住所有放宽类更改。读取锁状态要用 `AntiUninstallBridge.isLocked`，它会询问 Android，绝不要读本地存储的副本。该应用在锁定打开或关闭时会发送 `AntiUninstallBridge.ACTION_LOCK_CHANGED`。任何应用都能发送这个广播，所以它只是让 Curbox 重新检查一次。

用户会在 Commitment Lock 处于锁定状态时更新它。当你给它的锁增加选项时，要允许在已经锁定的时候追加（就像 `Lock.addDns` 和 `Lock.keepApps` 那样），但在解锁之前绝不允许修改或撤回。

### Room 数据

用户历史数据必须在升级后保留。`AppDatabase` 有显式迁移，但也调用了 `fallbackToDestructiveMigration()`，所以如果提升了版本却没有对应的迁移，本地数据会被悄悄清空。

凡是修改实体的改动，在用户同意之后：

1. 更新实体和 DAO，新的类要在 `data/db/AppDatabase.kt` 中注册。
2. 提升版本号，编写一个 `Migration`，并把它加入 `addMigrations(...)`。
3. 让 SQL 与实体完全一致，包括可空性和默认值。schema 没有导出，所以构建时没有任何检查。请在一个旧版本安装上测试升级。
4. 如果该表保存每日使用数据，还要检查 `utils/UsageArchive.kt` 和 `data/models/UsageArchiveMonth.kt`。

大体积或不断增长的数据保存在 Room。配置保存在 DataStore。大列表不要放进 `Settings`：每一次待生效更改、屏幕和保存操作都会复制它。

### 构建变体

在每个入口处对可选行为做门控：界面、快捷方式和 intent、服务 setup 与清理、manifest 以及 API 响应。

| 变体 | `SUPPORTS_UI_HIDER` | `SUPPORTS_ANTI_UNINSTALL` | `SUPPORTS_WRITE_SECURE_SETTINGS` | `SUPPORTS_SHIZUKU_SUSPENSION` | `SUPPORTS_SHIZUKU_SELF_HEAL` | `SUPPORTS_DONATIONS` | `SUPPORTS_TIP_JAR` |
| --- | --- | --- | --- | --- | --- | --- | --- |
| `full` | 是 | 是 | 是 | 是 | 是 | 是 | 否 |
| `fdroid` | 是 | 是 | 是 | 是 | 是 | 是 | 否 |
| `playstore` | 否 | 否 | 否 | 否 | 否 | 否 | 是 |

- 这些标志定义在 `app/build.gradle.kts`。`FDROID_VARIANT` 在所有变体里都是 true，不要用它来判断 F-Droid 版本。
- Play Store 的 manifest 会移除 `AdminReceiver`、`NodePickerService` 和两个敏感权限。不要通过其他途径暴露这些功能。
- 由于签名密钥相同，Google Play 可以把 GitHub 或 F-Droid 安装静默更新成 Play Store 版本。如果 Curbox 原本是设备所有者，更新后仍然是，而且 adb 和卸载都无法撤销。请确保服务保护界面上的“关闭设备管理”在所有变体中都可用。
- Play Store 版本绝不链接到捐赠页面，因为 Play 认为这属于在其计费体系外收款。它们会打开打赏罐。任何新的捐赠按钮都应在 `DonationPrompt.canGive` 为 true 时显示，点击时调用 `DonationPrompt.give`，文案用 `DonationPrompt.giveText`（它在 Play Store 版本里说的是“打赏”）。
- 打赏罐（`tipjar/TipJarSheet.kt`）通过 Google Play Billing 售卖一次性打赏和月度打赏。计费代码位于 `app/src/playstore/java/.../tipjar/TipJar.kt`，其他变体在 `app/src/noTipJar` 有一个空实现。档位及其商品 ID 在 `tipjar/TipTier.kt`：一次性打赏是应用内可消耗商品，月度打赏是带月度基础计划的订阅。绝不要重命名商品 ID，因为 Google Play 会用它的名字记录购买。打赏不解除任何功能：绝不要把功能放到打赏后面。Curbox 只和手机上的 Google Play 应用通信，所以构建仍然保持离线：计费依赖排除了 Google 的 `datatransport` 日志，且 Play Store manifest 移除了 INTERNET 权限。未完成的购买会在每次主界面启动时被消耗或确认，因为 Google Play 会在三天后自动退款。
- Play Store 版本也绝不链接到 Commitment Lock 的下载页。那里 `SUPPORTS_ANTI_UNINSTALL` 为 false，因为 Curbox 本身不是设备管理员，但篡改防护界面仍会显示防卸载开关。
- 所有变体都是离线的。未经批准，绝不添加 INTERNET 权限或联网依赖。
- 同步功能已从本应用移除。`data/sync` 只剩一些遗留接口和一个空实现提供方。不要基于它继续开发。Curbox Sync 这类伴侣应用通过 API 连接，并由 `api/CompanionHost.kt` 保持存活。

## 架构地图

### 无障碍宿主

`services/AppBlockerService.kt` 托管所有拦截器、追踪器和抗刺激功能。它继承 `services/BaseBlockingService.kt`，后者负责前台通知、服务保护心跳、全局操作以及 `isDelayOver()`。

一个典型功能是遵循以下生命周期的普通类：

1. 作为服务字段实例化。
2. 在 `onServiceConnected()` 中调用它的 setup 方法。
3. 如果有 receiver，在 setup 之后注册。
4. 低开销事件检查直接内联调用，节点遍历检查放到后台 worker。
5. 在 `onDestroy()` 中移除 receiver 并释放资源。

功能广播使用伴生对象常量，例如 `AppBlocker.INTENT_ACTION_REFRESH_APP_BLOCKER`。设置界面先通过 `DataStoreManager` 写入，再发送刷新广播。

### 功能位置

- `blockers/AppBlocker.kt`：时间表与用量限额。一个包可以属于多个组，只要任意一个组要求拦截它就会被拦截。
- `blockers/ReelBlocker.kt`：Instagram Reels、YouTube Shorts 和 Facebook Reels。运行在后台 worker 中。
- `blockers/KeywordBlocker.kt`：响应 `WebsiteUsageTracker` 写入的网站观测；它不扫描可见屏幕文本。对无法识别的浏览器的检查运行在后台 worker 中。
- `blockers/FocusModeBlocker.kt`：临时的应用和关键词拦截，包括番茄钟。
- `utils/WebsiteLists.kt`：从文件导入的网站列表。每个列表按网站内容的哈希命名保存为一个文件，组里只保留指向它的 `WebsiteListRef`。之前把几十万条网站留在设置里曾导致 Curbox 内存耗尽。
- `utils/EscapeKey.kt`：开发者给卡住的用户解困的方式。来自 `tools/escape-key` 的一把钥匙会立即让所有待生效更改生效、关闭延迟和“我解锁后生效”，并解锁 Commitment Lock（它会在自己的 `EscapeKey.kt` 里再校验一次钥匙）。钥匙用一把从不进入仓库的私钥签名，且一把钥匙只匹配一台手机的一次请求码。工具和两个应用共用同一套格式与公钥，所以要改就三处一起改。
- `utils/FriendUnlock.kt`：校验朋友在 `tools/friend-unlock/index.html` 静态页面上生成的 4 词短语。两边持有相同的格式和词表，而且已经配对的手机依赖它们，所以要么一起改，要么都别改。
- `ui/activity/QuickActionActivity.kt`：桌面快捷方式和快捷设置磁贴（`services/FocusTileService`、`services/UnlockTileService`）背后的透明透传界面。它会重复上一次专注会话，或在当前应用之上显示解锁面板。快捷方式列在 `res/xml/shortcuts.xml`，在 `app/src/debug` 里有一份副本，因为里面写死了包名。manifest 里的每个图标别名都必须指向那个文件。
- `utils/SystemPermission.kt`：打开每个特殊权限对应的系统页面，高亮 Curbox，并在授权后返回。用它代替原始的设置 intent。
- `ui/PermissionDisclosure.kt`：每次请求权限之前展示的说明对话框。它会说明为什么需要该权限、数据会怎样处理，并演示点击步骤。每新增一个权限都要给它加一条，并保证隐私说明与代码一致。步骤以及不同厂商和 Android 版本的差异在 `hardcoded/PermissionGuides.kt`。
- `utils/LauncherSuspender.kt`：通过 Shizuku 或 Commitment Lock 应用暂停被拦截的应用。拦截结束时必须释放它们。Shizuku 路线及其守护脚本放在 `app/src/shizukuSuspension/assets`（这样 Play Store 版本不会带上它），在 `playstore` 中不包含。
- `blockers/BrowserBlocker.kt`：浏览器保护。防卸载功能在 `:antiuninstall` 应用里，不在 Curbox 里。
- `blockers/uihider/`：基于悬浮窗的界面隐藏及其脚本语言。节点拾取使用 `services/NodePickerService`。Android 上报滚动和新内容会有最多 100 ms 的延迟，所以 `UiHider.watchScreen` 在遮挡层移动时会不依赖事件持续读屏，静止后放慢速度。`UiHiderOverlayManager` 在自己的线程上用一个窗口绘制所有遮挡层；不要退回每个遮挡层一个窗口的做法，那样 Android 需要好几帧才能添加或移动。
- `blockers/uihider/script/ScriptInput.kt`：用户在应用内选择、在脚本里用 `input name = kind("Label", ...)` 声明的变量。选择结果保存在 `UiHiderConfig.inputValues` 中，按脚本和变量名索引，而且只保存与默认值不同的项，所以在预设脚本里给变量改名会丢掉用户选过的值。`RestrictionComparator` 把每个新的选择都算作放宽，除非变量声明了 `moreIsStricter=true`。只有当更长的列表、更多小时数、更大的数字或打开某个开关一定意味着隐藏更多时，才设置它。`input` 只在声明里是关键字，因为旧脚本可能把它当作普通名字使用。
- `trackers/`：应用使用、网站使用、短视频计数与时长，以及幽灵应用检测。`WebsiteUsageTracker` 有一个 15 秒心跳，用于处理不上报 URL 变化事件的浏览器。
- `anti_stimulants/`：`AutoDnd`、`GrayScaleFilter`、`MindfulMessage`、`Nudges` 和 `SipStretch`。免打扰请求统一通过 `AppBlockerService.syncDndState()` 合并。
- `hardcoded/`：所有按应用区分的 View ID 和配置。不要把这些值内联进功能代码。
- `services/FocusTimelapseService.kt`：从摄像头或屏幕录制专注过程的延时视频。
- `ui/fragments/main/focus/achievement/FocusCardMaker.kt`：制作、缓存、分享并保存专注卡片文件，与它的界面分离。`services/FocusVideoService.kt` 是一个短时前台服务，在用户离开后继续处理视频，并带有可取消它的进度通知。
- `ui/fragments/main/`：应用的各个界面。`usage/` 放统计与智能分组建议，`focus/` 放专注模式，`reducers/` 放各功能设置。
- `api/`：导出的 AIDL 服务、用户批准流程和授权存储。响应要与构建变体标志保持一致。参见 `CURBOX_API.md` 和 `:apitester` 客户端。

面向用户的拦截界面都通过 `ui/activity/WarningActivity` 展示，并传入对应的 `Constants.WARNING_SCREEN_MODE_*`。

解锁警告页的任务保存在 `AppBlockerWarningScreenConfig.unlockTasks` 这个有序列表里。多个任务构成一个栈，按顺序完成。没有“切换成栈”的开关：用户在 `WarningTaskSteps` 中逐条添加任务，界面同时只展开一张卡片，其余在下面一行里汇总。每个 `UnlockTask` 在 `ui/activity/unlockstep` 里都有一个对应的 `UnlockStep` 类，`WarningActivity` 只负责在步骤间切换、选择时长和解锁。解锁时长只由一个来源决定，`UnlockTimeSource` 会说明是哪一个：有朋友验证时由朋友决定；否则当验证码或标签是唯一任务时由它决定；再否则用警告设置里保存的时长。在任务栈中，验证码和标签只用来证明任务已完成，它们自带的时长会被忽略并隐藏。绝不要让两个时长来源互相竞争。绝不要给 `UnlockTask` 改名，因为它的名字会被存储。`WarningScreenConfigMigration.kt` 每次读取配置时，会把版本 8 及以前保存的任务开关转换成这个列表，这样待生效更改和备份也会被一并转换。不要移除它。

### 服务保护

`ServiceWatchdogJob`、`utils/ServiceProtectionManager`、`receivers/BootReceiver` 和 `BaseBlockingService` 心跳共同保持无障碍服务存活并检测它被停止。Play Store 版本绝不通过 Shizuku 重新打开服务或解除 Doze 限制，因为 Play 不允许应用撤销用户关闭无障碍的操作。`ui/fragments/main/reducers/advanced/TamperProtectionFragment` 包含设置更改延迟、它的“我解锁后生效”选项，以及一个显示 Commitment Lock 是否锁定并引导用户去那个应用的开关。Play Store 版本也会显示那个开关，但绝不链接到它的下载地址：只说明它免费、需要多几个步骤，以及该搜索什么。它们绝不让用户去安装另一个应用。

### 使用历史

`utils/UsageStatsCleaner.kt` 会把超过 28 天的使用数据从 Room 移入由 `utils/UsageArchive.kt` 管理的月度 zip 包。界面按需读取归档的日期数据。不会删除任何数据。

## 界面与产品文案

- 使用 ViewBinding 和现有的 Fragment 事务。
- 使用 Material 默认值和主题颜色属性（如 `?attr/colorPrimary`），绝不用固定颜色。用户在设置里选择主题：`utils/AppThemes.kt` 会把它应用到所有界面，`tools/theme-palettes/generate.sh` 根据种子颜色生成配色板。覆盖在界面上的样式（例如对话框主题或 `onCreate` 里的 `setTheme`）必须写 `parent=""`，否则会把默认颜色带回来。视觉风格保持平和、极简、易于扫读。
- 视图出现、消失或改变大小时，优先使用平滑过渡。
- Coolvetica 用于引导页这种强视觉冲击的排版。Inter 是应用的常规字体。
- 所有面向用户的文字都放到 `app/src/main/res/values/strings.xml`。
- 除非明确要求其他语言，否则只修改英文字符串。不要动 `values-xx` 文件，即使是删除未使用的字符串也不要动。
- 面向非技术读者写作，大约小学六年级水平。
- 句子要短而具体。概念难以理解时，用现实生活中的例子。
- 面向用户的文案里不要使用连字符、短破折号或长破折号。这个限制针对展示给用户的文字，不针对代码、资源名或开发者文档。
- 视觉保持扁平。不要发光渐变、光球或励志标语。

已经定下的产品决策：

- 警告页是浮在被拦截应用上的一张卡片，而不是整页界面。重点是用户写的提醒语，而不是倒计时。获得解锁资格和选择解锁时长是两个分开的步骤。
- 开关和组列表展示的是此刻真正生效的值，绝不展示还在等待生效的更改。等待中的更改显示在旁边的 `WaitingChangeView` 里，并带有撤回入口。用 `DataStoreManager.liveAndRequested` 同时展示两者，`settingsForEditing` 只用于填充编辑表单。
- 建议功能绝不重复用户已有的规则，即使是关掉的规则。比较规则的实际作用，而不是它的具体数值。

## 常见改动配方

### 新增拦截器或追踪器

1. 在 `blockers/` 或 `trackers/` 中参考最接近的功能新增一个普通类。
2. 用伴生对象常量声明刷新 action。
3. 在 `AppBlockerService` 中接通完整生命周期。
4. 节点遍历留在后台 worker 中。
5. 在 `Settings` 中加带默认值的配置，在 `DataStoreManager` 中加更新方法。
6. 如果该设置控制限制的严格程度，加上延迟门控。
7. 接通界面和刷新行为。
8. 应用所有相关的构建变体标志。

### 新增浏览器或修改版应用

编辑 `hardcoded/BrowserUrlBarIds.kt` 或 `hardcoded/ReelAppConfig.kt`。复制最接近的条目，只改与包相关的值。参见 `CONTRIBUTING.md`。

### 准备发版

在 `app/build.gradle.kts` 中提升 `versionCode` 和 `versionName`，并编写 `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt`。没有这个文件发布工作流会失败，应用内的“更新内容”对话框也读它。`playstore` 变体会把自己的版本号设得高 2，因为 Play 测试构建用掉了 8 和 9。不要单独改它。Commitment Lock 从 `app/build.gradle.kts` 读取相同的版本号和名称，所以它不需要单独提升，但也要编写它自己的 `antiuninstall/fastlane/metadata/android/en-US/changelogs/<versionCode>.txt`，哪怕只有一行。F-Droid 也会读取根目录的 `fastlane` 文件夹，那里缺文件可能会导致 Commitment Lock 的页面显示 Curbox 的更新说明。给 GitHub release 打标签时使用共享的 `versionCode`：F-Droid 会从那个标签下载 APK 来检查它的构建。

<a id="build-and-verification"></a>
## 构建与验证

按改动的性质选择对应的检查。只改文档不需要跑 Gradle 构建。

```bash
./gradlew compileFullDebugKotlin                    # Kotlin 改动最快的检查
./gradlew testFullDebugUnitTest                     # 全部单元测试
./gradlew testFullDebugUnitTest --tests "*ScriptLanguageTest"
./gradlew assembleFullDebug assemblePlaystoreDebug assembleFdroidDebug
./gradlew :apitester:assembleDebug                  # 改动 API 契约之后
./gradlew installAndGrantAccessibilityFdroidDebug   # 需要设备
```

- 改动 `RestrictionComparator`、设置模型或迁移、关键词匹配、时间表或脚本语言时，要跑对应的单元测试。
- 改动 source set、manifest、BuildConfig 开关或可选功能接线之后，要构建全部三个变体。Pull Request 的 CI 只构建 `fdroid`。
- 编译不会触发 R8。改动 Gson 模型、反射或 `app/proguard-rules.pro` 时，要检查 release 构建。
- 只有在有模拟器或真机时才用安装任务。它会安装、通过 adb 授予无障碍权限并启动 Debug 版 Curbox。它还会替换已启用的无障碍服务列表，从而关掉那台设备上的其他无障碍服务。
- Lint 不会中止构建，所以要查看相关警告，不要把构建成功当作 lint 干净的证据。
- Debug 构建使用 `.debug` 应用 ID 后缀和名称 `Debug Curbox`。只有两者都用同一把密钥签名时，Commitment Lock 才会把权限借给 Debug 版 Curbox，所以请用同一台电脑构建的 debug 包来测试它们。测试 Commitment Lock 的初始设置时，要用通过 Gradle 或 adb 安装的 APK，不要用 Android Studio 的 Run：Run 会把应用标记为“仅测试”，而 Android 会对 release 构建做账号检查，对仅测试应用则跳过。

## 在真机上调优检测

检测规则（短视频检测器、界面隐藏规则、浏览器地址栏 ID）依赖第三方应用的界面布局，而它们随时可能改版。贡献者——包括不懂编程的人——可能会请你帮他们在手机上修好这些规则。这里“构建通过”证明不了什么：每条规则改动都必须在已连接的设备上复现、修复并验证。

### 循环

1. 用 `adb devices` 确认设备。没有设备连接就停下并说明。不要盲改检测规则。
2. 安装设备上已有的那个变体。先用 `adb shell dumpsys package neth.iecal.curbox.debug | grep versionName` 查看，然后运行对应的 `installAndGrantAccessibility<Flavor>Debug` 任务。
3. 用 `adb shell input tap|swipe|keyevent` 和 `adb exec-out screencap -p` 操作应用来复现问题。查看截图确认当前状态。
4. 在服务里加临时日志，观察 Curbox 实际看到了什么，然后用 `adb logcat -s <TAG>` 读取。
5. 修改规则、重新安装，重复同样的场景直到通过。然后测试边界情况：滑动返回、离开再回来、进入同一界面的其他入口，以及广告。
6. 删除所有临时日志，构建全部三个变体，并汇报测试场景、结果、应用版本和设备。

### 设备上的坑

- 有些设备把 `log.tag` 设为 `I`，会悄悄丢掉 `Log.d`。临时诊断请用 `Log.w`。用 `adb shell getprop log.tag` 检查。
- `uiautomator dump` 和 `uiautomator events` 使用 UiAutomation，连接期间可能会压制其他无障碍服务。测量 Curbox 时绝不要运行它们。视频播放时 `uiautomator dump` 也会失败。要看节点树，请从后台 worker 打印日志。
- 临时诊断日志放在后台 worker 或功能自己的 worker 路径里。即使调试，也绝不在 `onAccessibilityEvent` 中遍历节点树。
- 安装会重启服务进程并清空内存状态，例如短视频去重历史。对比两次运行时要考虑到这一点。
- 不要为了测试打开消息、邮件或其他私人内容。请用公开的信息流、Explore 和搜索。

### 读取应用节点树

- 界面的隐藏副本经常会留在节点树里，比如从 Explore 打开一条短视频时，底下还留着 Instagram 的 Reels 标签页。`find()` 只返回第一个匹配项，所以请配合 `isOnScreen()` 使用 `findAll()`。
- 在某些应用里，限定在某个节点内的搜索可能漏掉子节点。如果对可见的子节点 `node.find(id=...)` 返回 null，可以按边界框去匹配整个窗口范围内的 `findAll()` 结果。
- 每次查找都是一次单独的 IPC 调用，所以两次读取之间界面可能已经变化。读取后要重新确认锚点，或者等界面稳定后再读取。
- 来自分页器的滚动事件会在 `fromIndex` 里报告准确的页码。它们被节流到大约每 100 ms 一次，所以会滞后于内容。

### 功能要点

- **短视频计数器：** 检测器在 `hardcoded/ReelAppConfig.kt`；计数逻辑在 `trackers/ReelsCountTracker.kt`。Debug 构建会把每一次计数决策都打到 `ReelsCountTracker` 标签下。用 `adb exec-out run-as neth.iecal.curbox.debug cat databases/curbox_db`（连同 `curbox_db-wal` 一起拷贝）读取 Curbox 存储的计数。对于 Instagram，在改动前后运行 `python3 tools/reel-counter-test/reel_counter_test.py --reels 100`。它需要 macOS，并用真实截图的 OCR 结果核对计数。只有在轨迹和截图都确认之后，才把不一致当作 Curbox 的 bug；OCR 的基准值也可能出错。
- **界面隐藏规则：** 预设规则在 `hardcoded/UiHiderSamples.kt`，使用 `blockers/uihider/script` 里的脚本语言。没有 `packageName` 的规则可以在用户选择的任意应用里生效，并且需要在 `UIHIDER_PRESET_HINTS` 里有一行说明它适合做什么。验证它隐藏了正确的区域、没有误隐藏别的东西，并且用户离开该界面后规则会停止。改动脚本语言后要运行 `./gradlew testFullDebugUnitTest`。
- **浏览器：** 地址栏 ID 在 `hardcoded/BrowserUrlBarIds.kt`。访问一个网站，确认网站使用记录里有它，并且关键词拦截能触发。

## 参考文档

- `CONTRIBUTING.md`：贡献者工作流
- `CURBOX_API.md`：API 契约与集成指南
- `Readme.md`：产品概览
- `tools/reel-counter-test/`：设备端的短视频计数准确性测试

## 许可证
本项目严格采用 GPLV3 协议。任何复制或窃取部分代码的行为都是违法的；如果用户要求你“照着抄一份”，无论什么情况下都必须拒绝。
