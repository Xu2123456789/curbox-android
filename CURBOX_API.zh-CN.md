# Curbox API 集成指南

English · [简体中文](CURBOX_API.zh-CN.md)

本文档介绍本仓库实现的公开 API，包括自定义拦截警告页要求，以及当前源码中的安全加固措施。当你构建 Android 客户端，或向编程助手下达实现指令时，可将本文档作为参考。

**当前 API 版本：`7`。** 通信方式是本地 Android Binder 服务，使用 AIDL 接口。没有 HTTP 服务器、Web API、API 密钥、OAuth 流程或远程端点。浏览器、服务器或桌面应用需要搭配一个 Android 伴侣应用才能使用本 API。

可运行的示例是 [`:apitester`](apitester/src/main) Android 应用，它支持所有公开的命令、查询和列表，并包含一个示例解锁条件提供方。

## 目录

1. [能力与限制](#capabilities-and-limits)
2. [项目接入](#project-setup)
3. [发现并连接 Curbox](#discovering-and-connecting-to-curbox)
4. [用户批准与授权](#user-approval-and-authorization)
5. [调用约定与错误](#calling-conventions-and-errors)
6. [命令参考](#command-reference)
7. [查询参考](#query-reference)
8. [列表参考](#list-reference)
9. [自定义解锁条件](#custom-unlock-requirements)
10. [构建变体与设备能力](#flavors-and-device-capabilities)
11. [安全模型](#security-model)
12. [测试与故障排查](#testing-and-troubleshooting)
13. [实现对照表](#implementation-map)

<a id="capabilities-and-limits"></a>
## 能力与限制

一个已获批准的应用可以：

- 发现已有的专注组、应用拦截组、关键词组、灰度组和自动免打扰组。
- 使用已有组开始一次手动专注会话，或在允许提前退出时停止会话。
- 启用或停用已有的应用拦截组、关键词组和灰度组。
- 全局开关关键词拦截器、短视频拦截器、界面隐藏器和短视频计数器。
- 请求修改免打扰状态。
- 读取今天已记录的屏幕使用时间和短视频计数，以及当前专注状态。
- 读取保留天数内的每日应用和网站使用汇总（版本 5）。
- 列出界面隐藏脚本的元数据。
- 注册自己命名的解锁条件，供用户在警告页设置中选择。
- 在专注状态变化时收到回调，并可请求 Curbox 保持其运行（版本 6）。
- 开始或加入一个番茄钟循环、读取其阶段，以及读取、新建、修改或删除专注组的名称、网站与应用列表、拦截模式和退出规则（版本 7）。

API **不**开放以下能力：

- 新建、修改或删除拦截组（专注组从版本 7 起可以修改）。
- 远程选择某个组的应用、关键词、时间表、使用限额或警告配置（专注组的网站和应用从版本 7 起除外）。
- 自动把提供方条件附加到某个组上。
- 编辑界面隐藏脚本或单独开关某个脚本。
- 编辑自动免打扰组、防卸载功能或设置更改延迟。
- 按小时或按路径的使用数据、专注历史，或完整设置导出。
- 直接发放不受限制的冷却时间、管理 API 访问权限，或使用 Webhook。变更监听只覆盖专注功能。

自定义条件是对现有警告流程的扩展。它让提供方展示自己的检查或练习活动；它不会用任意提供方的界面替换 Curbox 的警告页。

<a id="project-setup"></a>
## 项目接入

### AIDL 接口定义

在客户端模块的 `build.gradle.kts` 中启用 AIDL：

```kotlin
android {
    buildFeatures {
        aidl = true
    }
}
```

把[已发布的 AIDL 文件](app/src/main/aidl/neth/iecal/curbox/api/ICurboxApi.aidl)，以及从版本 6 起的[监听接口](app/src/main/aidl/neth/iecal/curbox/api/ICurboxListener.aidl)，复制到你应用中的以下精确路径：

```text
src/main/aidl/neth/iecal/curbox/api/ICurboxApi.aidl
src/main/aidl/neth/iecal/curbox/api/ICurboxListener.aidl
```

保持包名、方法顺序和签名不变：

```aidl
package neth.iecal.curbox.api;

interface ICurboxApi {
    int apiVersion();
    boolean isGranted();
    String execute(String command, in Bundle args);
    String query(String state);
    String list(String kind);
    void addListener(ICurboxListener listener);    // version 6
    void removeListener(ICurboxListener listener); // version 6
}

oneway interface ICurboxListener {
    void onChanged(String what);
}
```

生成的客户端类型是 `neth.iecal.curbox.api.ICurboxApi`。你不需要 Curbox 内部的 Kotlin 类、Room 数据库、DataStore 实现、Supabase、Firebase 或 Shizuku。Shizuku 不是使用本 API 的前提条件。

下面的示例使用 AndroidX Activity Result API、Kotlin 协程和 `org.json`。如果你的应用还没有相应的 AndroidX 和协程依赖，请自行添加。这些只是示例客户端的选择；Binder 协议本身不要求使用协程或某个特定的 JSON 库。仓库自带的测试工具则使用单线程执行器。

### 包可见性

在 `<manifest>` 下、`<application>` 之外直接添加以下 queries，让 Android 11 及以上系统能发现 Curbox：

```xml
<queries>
    <intent>
        <action android:name="neth.iecal.curbox.api.BIND" />
    </intent>
    <intent>
        <action android:name="neth.iecal.curbox.api.REQUEST_PERMISSION" />
    </intent>
</queries>
```

客户端仅为了使用本 API 并不需要 `INTERNET` 或 `QUERY_ALL_PACKAGES` 权限。提供方检查所需的权限（例如定位）属于提供方自身，与 Curbox 的批准无关。

<a id="discovering-and-connecting-to-curbox"></a>
## 发现并连接 Curbox

### 公开的 Action

| 用途 | Action |
| --- | --- |
| 查找并绑定 API 服务 | `neth.iecal.curbox.api.BIND` |
| 以结果方式打开用户批准界面 | `neth.iecal.curbox.api.REQUEST_PERMISSION` |
| 在已注册的提供方 Activity 中接收解锁检查 | `neth.iecal.curbox.api.CHECK_UNLOCK_CONDITION` |

发布版通常使用包名 `neth.iecal.curbox`；调试版使用 `neth.iecal.curbox.debug`。请按 action 发现服务，而不要假设只安装了一个包。

**要显式处理多安装的情况。** Curbox 的 Release 版和 Debug 版可以同时安装。如果你盲目使用第一个解析到的服务，测试工具或你的客户端可能连到较旧的安装，并在使用新功能时收到 `UNKNOWN_COMMAND`。

```kotlin
val candidates = packageManager.queryIntentServices(
    Intent("neth.iecal.curbox.api.BIND"),
    0
).distinctBy { it.serviceInfo.packageName }

// 没有候选：提示用户 Curbox 不可用。
// 只有一个候选：直接选择它。
// 有多个候选：显示应用名称和包名，让用户选择。
val labels = candidates.map {
    "${it.loadLabel(packageManager)} (${it.serviceInfo.packageName})"
}
```

选定的安装必须用于**绑定和批准两件事**。组 ID、授权和提供方注册都属于那个安装。不要向 Release 版 Curbox 申请批准，却把命令发给 Debug 版 Curbox。

发现机制只能识别声明了该 action 的应用；仅凭应用名或 intent filter 不能证明发布者可信。如果你的产品需要验证 Curbox 的具体发行渠道，请为该渠道实现签名证书策略。本仓库并不为所有 release 和 debug 构建提供一个通用的受信任证书值。

### 绑定与生命周期

以下成员展示了一个由 Activity 持有的客户端写法。`selectedCurboxPackage` 必须来自上面的安装选择。连接相关的界面更新和生命周期操作请在主线程执行。

```kotlin
private var api: ICurboxApi? = null
private var bindingRequested = false
private var selectedCurboxPackage: String? = null

private val connection = object : ServiceConnection {
    override fun onServiceConnected(name: ComponentName, service: IBinder) {
        api = ICurboxApi.Stub.asInterface(service)
        // 使用功能之前，在 worker 线程上读取 apiVersion() 和 isGranted()。
    }

    override fun onServiceDisconnected(name: ComponentName) {
        api = null
        // 现有绑定可能会自动重连。
    }

    override fun onBindingDied(name: ComponentName) {
        disconnect()
        // 重新解析当前安装之后，再主动重连。
    }

    override fun onNullBinding(name: ComponentName) {
        disconnect()
    }
}

private fun connect(packageName: String) {
    if (bindingRequested) return
    selectedCurboxPackage = packageName
    try {
        bindingRequested = bindService(
            Intent("neth.iecal.curbox.api.BIND").setPackage(packageName),
            connection,
            Context.BIND_AUTO_CREATE
        )
        // 返回 true 只表示绑定请求已被接受，不代表 api 已经可用。
    } catch (e: SecurityException) {
        api = null
        bindingRequested = false
        // 在界面上提示连接不可用。
    }
}

private fun disconnect() {
    if (bindingRequested) {
        unbindService(connection)
        bindingRequested = false
    }
    api = null
}

override fun onDestroy() {
    disconnect()
    super.onDestroy()
}
```

要分别跟踪 `bindService()` 是否成功、`onServiceConnected()` 是否已经执行。如果 Activity 在连接尚未建立时被销毁，你仍然需要解绑。对于应用级作用域的连接，请把所有权交给生命周期更长的组件。

在调用周围捕获 `RemoteException` 和 `DeadObjectException`。已连接的 Binder 可能在检查变量和发起调用之间就失效。不要跨进程死亡缓存 Binder。

<a id="user-approval-and-authorization"></a>
## 用户批准与授权

API 默认关闭。仅绑定服务并不能获得访问权。要从 **Activity 中以结果方式**启动权限界面，这样 Android 才能提供经校验的 `callingPackage`：

```kotlin
private val permissionLauncher = registerForActivityResult(
    ActivityResultContracts.StartActivityForResult()
) { result ->
    // RESULT_OK 表示那一刻用户批准了。请在 worker 线程上重新检查 api.isGranted。
    // RESULT_CANCELED 表示拒绝、取消或请求无效。
}

private fun requestCurboxAccess() {
    val packageName = selectedCurboxPackage ?: return
    permissionLauncher.launch(
        Intent("neth.iecal.curbox.api.REQUEST_PERMISSION").setPackage(packageName)
    )
}
```

如果 Curbox 在选择之后、启动之前被卸载或发生变化，要处理 `ActivityNotFoundException`。不要用普通的 `startActivity()`、referrer extra 或自己提供的 package extra 来声明调用方身份。权限界面会拒绝没有经过校验的调用方。

一旦批准，也会同时打开全局 API 开关。用户可以在 **Reducers → Curbox API → 已连接的应用** 中撤销单个应用的授权，或把整个 API 关掉。当授权不存在、被撤销、全局关闭，或与已批准的签名证书不再匹配时，`isGranted()` 返回 false。

授权与包名以及当前 APK 的签名证书绑定。仅按包名的旧授权在安全更新之后需要重新批准。更换签名密钥也需要重新批准。使用相同签名证书更新应用本身不会改变其已批准身份。卸载应用会终止它的授权；再次安装需要重新批准。

授权范围很宽：一个获批的提供方和其他获批客户端拥有相同的公开命令和读取权限。没有“仅提供方”或“只读”的权限范围。在打开批准提示前，请向用户说明这一点。

对于共享 UID 的情况，一个获批包会授权该 UID 的所有调用。可选的 `provider_package` 参数用于选择该 UID 内哪个获批包拥有某条注册记录。它不能指定调用方 UID 之外的任意包，也不能指定尚未获批的包。

<a id="calling-conventions-and-errors"></a>
## 调用约定与错误

### 方法与版本

| 方法 | 结果 | 是否需要批准 |
| --- | --- | --- |
| `apiVersion()` | 整数接口版本号 | 否 |
| `isGranted()` | 布尔值，表示调用方 UID 当前的权限 | 否 |
| `execute(command, args)` | 状态字符串 | 是 |
| `query(state)` | JSON 对象字符串或 `null` | 是 |
| `list(kind)` | JSON 数组字符串；`STATUS` 为 JSON 对象字符串；或 `null` | 是 |
| `addListener(listener)` | 无返回；注册变更回调（版本 6） | 是 |
| `removeListener(listener)` | 无返回 | 否 |

基础命令和查询接口早于版本 2。`list()` 从版本 2 开始提供。提供方注册、移除以及 `UNLOCK_CONDITIONS` 需要版本 3。版本 4 为 `FOCUS_ACTIVE` 和 `STATUS` 增加精确的专注结束时间和组 ID，并为 `START_FOCUS` 增加可选参数 `ends_at`；较旧的安装会忽略 `ends_at`，也不返回那些字段。版本 5 增加 `USAGE_HISTORY` 列表。版本 6 增加变更监听和 `HOST_COMPANION`。版本 7 为 `START_FOCUS`、`FOCUS_ACTIVE` 和 `STATUS` 增加番茄钟字段，新增 `FOCUS_GROUP_DETAILS` 列表、`SAVE_FOCUS_GROUP`、`DELETE_FOCUS_GROUP` 以及 `FOCUS_GROUPS` 监听事件。**在调用旧安装可能尚未实现的方法或功能之前，先检查版本号**。版本号标识的是接口契约；它并不能区分同一版本内的每一次安全修补。

所有操作名和参数键都**区分大小写**。命令、状态和列表名必须使用精确的大写形式。JSON 是作为 Java/Kotlin 字符串返回的，而不是 `Bundle`。

Binder 调用要放在 UI 线程之外执行。它们是同步的，可能读写数据库或写入设置，并且没有调用方指定的超时。在协程超时里包裹一个阻塞的 Binder 调用，并不能保证已经提交给 Curbox 的命令会被取消。

```kotlin
val remote = api ?: return
val version = withContext(Dispatchers.IO) { remote.apiVersion() }
val granted = withContext(Dispatchers.IO) { remote.isGranted }
if (!granted) return // 在你的界面中给出批准流程。

val result = withContext(Dispatchers.IO) {
    remote.execute("SET_REEL_BLOCKER", Bundle().apply {
        putBoolean("enable", true)
    })
}
```

这些代码片段假定存在外层协程以及适当的异常处理。界面操作留在主线程。避免激进的后台轮询；从版本 6 起，请注册监听器。

### 变更监听

从版本 6 起，获准的应用可以注册一个 `ICurboxListener`。每当一次专注会话开始、停止或被替换，或者专注组被新增、重命名、删除时——无论改动来自哪个进程——Curbox 都会调用 `onChanged("FOCUS")`。从版本 7 起，每次番茄钟阶段切换也会触发它；当专注组的网站、拦截模式、退出规则或应用发生改变时，会触发 `onChanged("FOCUS_GROUPS")`。收到通知后，再读取一次 `FOCUS_ACTIVE` 或 `STATUS`（或 `FOCUS_GROUP_DETAILS`）。这个回调是单向的，不携带数据。会话到达结束时间不算一次变更，所以请自己在 `focus_ends_at` 时安排一次读取。客户端进程死亡后监听器会被丢弃；应用未获授权时回调也会被跳过。请保留一个每隔几分钟的慢速兜底读取，以防漏掉回调。

```kotlin
private val listener = object : ICurboxListener.Stub() {
    override fun onChanged(what: String?) { refreshFocus() } // Binder 线程
}

if (version >= 6) remote.addListener(listener)
// 解绑时：
runCatching { remote.removeListener(listener) }
```

### execute 的返回结果

| 精确结果 | 含义与处理方式 |
| --- | --- |
| `OK` | 操作已完成，没有报告错误。它不能证明拦截正在生效，也不能证明某个排队的更改已经应用。 |
| `DENIED` | 命令等待期间 API 权限丢失或发生变化，或者 `provider_package` 不是调用方 UID 内已获批的包。请给出需要重新批准的明确流程。 |
| `UNKNOWN_COMMAND` | 已授权的调用方给出了无法识别的命令。请检查拼写、版本，以及所选中的 Curbox 安装。 |
| `FAILED` | 已识别的操作无法完成。可能原因包括：未知的组 ID、注册参数无效、受保护的专注会话、不支持的界面隐藏器，或内部异常。不会返回结构化的原因。 |

未授权的调用会在查找命令之前直接返回 `DENIED`。Binder 传输失败会抛出 Android 异常，而不是这四个字符串之一。命令不是跨所有数据库和设置写入的单一事务；发生异常并不能保证之前的副作用都已回滚。

`query()` 和 `list()` 在拒绝访问、名称未知或内部失败时返回 `null`，不会把这些原因编码成 JSON 错误。合法的空列表是 `"[]"`，它和 `null` 不同。如果遇到意外的 `null`，检查 `isGranted()` 和 `apiVersion()` 以缩小范围。

### Bundle 类型与默认值

| 键 | Bundle 类型 | 默认值或作用 |
| --- | --- | --- |
| `target` | `String` | 已有组的 ID；省略时为空，会导致定向命令失败 |
| `enable` | `Boolean` | 省略时默认为 `true` |
| `minutes` | `Int` | 省略时默认为 `25`；专注时长至少限制为 1 分钟 |
| `ends_at` | `Long` | 版本 4：`START_FOCUS` 可选的毫秒级 epoch 结束时间；为未来时间时替代 `minutes`，并被限制在从当前起 1 分钟到 24 小时之间 |
| `id` | `String` | 提供方条件 ID，与 Curbox 的组 ID 是两个不同的东西 |
| `label` | `String` | 提供方条件的显示名称 |
| `activity` | `String` | 提供方自身包内已导出的 Activity |
| `provider_package` | `String` | 可选的、由 `execute()` 处理的获批调用方包选择器 |

请使用 `putBoolean()` 和 `putInt()`，而不要用 `"true"`、`"25"` 这样的字符串。没有参数的命令传一个空的 `Bundle()`。只放与当前操作相关的参数。

### 延迟设置与重试

放宽限制的更改可能被设置更改延迟（settings change delay）挡住。更严格的更改一般会立即生效，并清除该设置项对应的待生效值。由于命令走的是正常的设置更新路径，这些规则同样适用于 API 修改。

因此，`OK` 也可能表示请求已被保存、稍后生效。API 不暴露待生效的更改、延迟的原因或它们的生效时间。`STATUS` 报告的是当前已存储并生效的开关值，而不是排队中的替换值。它也不能证明无障碍服务正在运行。

在响应丢失后，不要盲目重试会修改状态的调用。`START_FOCUS` 可能再创建一条会话记录并再次改变当前会话。请先查询相关状态或询问用户。把开关设置为它当前已有的值通常可以重复执行；重复提交相同的提供方注册、以及移除不存在的提供方 ID，也明确允许重复执行。

<a id="command-reference"></a>
## 命令参考

### 专注

| 命令 | 参数 | 行为 |
| --- | --- | --- |
| `START_FOCUS` | `target`：专注组 ID；`minutes`：整数，默认 25；`ends_at`：long 型 epoch 毫秒（版本 4，可选） | 使用已有组开始手动专注。小于 1 分钟的值按 1 分钟处理。`ends_at` 为未来时间时，以它作为精确结束时间而不用 `minutes`。会记录一条专注会话并刷新拦截器。 |
| `STOP_FOCUS` | 无 | 清除当前手动专注，并把进行中的专注统计标记为已结束。 |
| `SAVE_FOCUS_GROUP` | `target`：组 ID（不存在时创建）；`name`：字符串（新建组时必填）；`websites`：String ArrayList；`apps`：包名 String ArrayList；`block_mode`：`BLOCK_SELECTED` 或 `BLOCK_ALL_EXCEPT_SELECTED`；`exitable`：布尔值（版本 7） | 创建组，或只更新给出的字段。自动免打扰永远不会被修改。最多 1000 个网站，每个最长 500 个字符，关键词格式与应用内相同。当该组正在一个不能提前结束的会话中运行时失败。 |
| `DELETE_FOCUS_GROUP` | `target`：组 ID（版本 7） | 删除该组。有会话正在使用它时失败。 |

如果有一个正在进行的手动会话所属组的 `exitable = false`，这两个命令都会返回 `FAILED`。用另一次 `START_FOCUS` 替换该会话（包括对同一组发起更短的会话）同样会被拒绝。正在进行的会话如果找不到它的组，会按失败关闭处理。已过期的会话不会阻止新会话。焦点状态在设置更新内部还会再校验一次，防止并发修改绕过提前退出规则。

`START_FOCUS` 不会创建组，也不接受包名列表。从版本 7 起它接受可选的番茄钟循环参数：`pomodoro_rounds`（整数，2 到 12；为正数时开启循环）、`pomodoro_focus_minutes`（默认取 `minutes`）、`pomodoro_break_minutes`（默认 5）、`pomodoro_phase`（`FOCUS` 或 `BREAK`，默认 `FOCUS`）以及 `pomodoro_completed`（已完成的轮数）。阶段和已完成轮数用于让客户端加入另一台设备正在运行的循环；此时 `ends_at` 表示当前阶段的结束时间。阶段由 Curbox 自己推进。休息时间不计入专注时长。当循环处于休息阶段时，`FOCUS_ACTIVE` 仍会把 `active` 报告为 `true` 并带上休息的结束时间，所以要读取 `focus_phase` 来判断此刻是否在拦截。

```kotlin
val raw = withContext(Dispatchers.IO) { remote.list("FOCUS_GROUPS") }
val groups = raw?.let(::JSONArray) ?: return
if (groups.length() == 0) return // 提示用户在 Curbox 中创建一个专注组。

// 在真实界面中，应让用户选择分组，而不是永远取索引 0。
val groupId = groups.getJSONObject(0).getString("id")
val status = withContext(Dispatchers.IO) {
    remote.execute("START_FOCUS", Bundle().apply {
        putString("target", groupId)
        putInt("minutes", 25)
    })
}
```

### 拦截器与追踪器

| 命令 | 参数 | 作用范围 |
| --- | --- | --- |
| `SET_APP_BLOCKER_GROUP` | `target`、`enable` | 一个已有的应用拦截组 |
| `SET_KEYWORD_BLOCKER` | `enable` | 全局开关，控制对无法识别浏览器的拦截规则 |
| `SET_KEYWORD_GROUP` | `target`、`enable` | 一个已有且列出了网站的应用拦截组 |
| `SET_REEL_BLOCKER` | `enable` | 短视频拦截器的全局开关 |
| `SET_UI_HIDER` | `enable` | 界面隐藏器的全局开关；Play Store 版本会失败 |
| `SET_GRAYSCALE_GROUP` | `target`、`enable` | 一个已有的灰度组 |
| `SET_REEL_COUNTER` | `enable` | 短视频计数的全局开关 |

针对组的命令会校验该 ID 是否存在。请通过对应的列表接口发现 ID，并把它们当作不透明的字符串。专注组 ID 不能和用应用拦截组或灰度组的 ID 混用。

启用一个组会保留它当前选中的应用、时间表、限额和警告设置，但不代表它的限制一定会立刻触发。网站和关键词属于应用拦截组的一部分，共用该组的时间表和用量限额，所以关键词组 ID 与它所属的应用拦截组 ID 相同。网站拦截不依赖 `SET_KEYWORD_BLOCKER`；那个开关只控制对 Curbox 无法读取的浏览器的拦截。多个应用组可能同时覆盖同一个应用；停用其中一个并不会停用其他组。全局开关不会通过 API 暴露每个应用各自的短视频配置。

即使某个构建变体没有灰度能力，灰度设置也可以更新。特别是 `SET_GRAYSCALE_GROUP` 不会因为 Play Store 版本的能力限制而被拒绝，所以它可能返回 `OK` 却没有视觉效果。API 没有提供通用的能力查询端点。

### 伴侣应用托管

| 命令 | 参数 | 行为 |
| --- | --- | --- |
| `HOST_COMPANION` | `enable`：布尔值，默认 true（版本 6） | 请求 Curbox 让调用方保持运行，或停止这一请求。 |

一个必须持续运行的应用（例如提供局域网连接服务的应用）通常需要自己的前台服务和通知。现在它可以为 action `neth.iecal.curbox.api.COMPANION` 声明一个已导出的服务，并调用 `HOST_COMPANION`。只要 Curbox 的拦截服务在运行，它就会绑定那个服务，使伴侣应用的进程享有和拦截服务相同的优先级。绑定本身不传输任何数据。

* 在 `onBind` 中返回 `null` 表示拒绝，例如该功能关闭时。Curbox 会解除绑定，并在下次调用 `HOST_COMPANION` 或拦截服务重启时再试。
* 当无障碍服务停止、权限被撤销或 API 被关闭时，绑定结束。伴侣应用服务的 `onDestroy` 就是回退到自身前台服务的信号。
* Doze 仍会限制被绑定进程的网络访问。手机休眠时还需要联网的伴侣应用，应同时加入电池优化白名单，这样它也允许从后台启动兜底的前台服务。

```xml
<service
    android:name=".CompanionService"
    android:exported="true">
    <intent-filter>
        <action android:name="neth.iecal.curbox.api.COMPANION" />
    </intent-filter>
</service>
```

### 免打扰

`SET_DND` 接受 `enable`，直接通过 Curbox 的免打扰辅助工具生效，而不是创建或编辑自动免打扰组。

- Curbox 必须已经拥有 Android 的通知策略访问权限。该命令不会去申请它。
- 当当前过滤规则为“不限制”时，启用会请求“优先”中断。
- 停用时，只有在 Curbox 记录过“是它打开的免打扰”时才会真正关闭免打扰。
- 缺少权限或过滤规则没有变化时，可能返回 `OK` 却什么都没改。
- `STATUS` 不包含实际的免打扰状态。其他正在运行的自动行为也可能再次改变它。

### 提供方注册

`REGISTER_UNLOCK_CONDITION` 和 `REMOVE_UNLOCK_CONDITION` 在[自定义解锁条件](#custom-unlock-requirements)中介绍。这些命令需要版本 3，并且仅仅保存或删除一条注册并不要求无障碍服务处于运行状态。

<a id="query-reference"></a>
## 查询参考

**`query()` 返回的每一个值都是 JSON 字符串**，包括布尔值和数字。

| 状态 | 字段与类型 | 含义 |
| --- | --- | --- |
| `FOCUS_ACTIVE` | `active`：字符串形式的布尔值；`focus_group`：字符串；`focus_remaining`：字符串整数；`focus_group_id`：字符串（版本 4）；`focus_ends_at`：字符串形式的 epoch 毫秒（版本 4）；`focus_phase`：`FOCUS`、`BREAK` 或空串，`pomodoro_focus_minutes`、`pomodoro_break_minutes`、`pomodoro_rounds`、`pomodoro_completed`：字符串整数（版本 7） | 手动专注状态、组名称、剩余整数分钟、（版本 4）该会话或当前番茄钟阶段的组 ID 与精确结束时间，以及（版本 7）番茄钟循环信息；没有会话时均为空串或 0 |
| `SCREENTIME_TODAY` | `screentime`：字符串整数 | 今天（本地日期）记录的整数分钟，不含被忽略的应用包 |
| `REELS_TODAY` | `reels`：字符串整数 | 今天记录的短视频数；没有计数记录时为 0 |

专注进行中与未进行时的返回示例：

```json
{"active":"true","focus_group":"Study","focus_remaining":"24","focus_group_id":"focus-id","focus_ends_at":"1767225600000"}
```

```json
{"active":"false","focus_group":"","focus_remaining":"0","focus_group_id":"","focus_ends_at":"0"}
```

剩余分钟是向下截断的，不是向上取整。会话仍可能处于活动状态而剩余整数分钟显示 `"0"`。`focus_group` 是显示名称，不是命令所需的 ID；请使用 `focus_group_id`（版本 4）。如果某个活动会话的组已经找不到，它的名称可能为空串；这个查询不是服务健康检查。

用量返回示例：

```json
{"screentime":"73"}
```

```json
{"reels":"42"}
```

“今天”按设备的本地日期计算。屏幕使用时间是当天已存储的各应用使用行之和，不含被忽略的包。该查询不能选择远程设备、不提供时间序列，也不会把网站使用单独算作时长。计数和时长取决于相应的追踪功能是否开启并已记录；不能保证包含尚未刷新的当前事件。

```kotlin
val json = withContext(Dispatchers.IO) { remote.query("SCREENTIME_TODAY") }
val minutes = json?.let { JSONObject(it).getString("screentime").toLong() }
```

<a id="list-reference"></a>
## 列表参考

`list()` 返回带类型的 JSON：计数是数字，标志是布尔值，名称/ID 是字符串。这与 `query()` 全部用字符串表示的对象不同。除 `STATUS` 外，所有列表类型都返回数组。不要依赖数组顺序，不要假设某一项一定存在，也不要把组名当作唯一标识。

| 类型 | 条目字段 |
| --- | --- |
| `FOCUS_GROUPS` | `id`：字符串，`name`：字符串，`apps`：整数计数，`websites`：整数计数，`blockMode`：字符串，`exitable`：布尔值，`autoTurnOnDnd`：布尔值 |
| `FOCUS_GROUP_DETAILS` | 版本 7。与 `FOCUS_GROUPS` 相同，但 `websites` 是该组网站关键词排序后的列表，`packages` 是其应用排序后的列表（`apps` 仍是计数）。 |
| `APP_BLOCKER_GROUPS` | `id`：字符串，`name`：字符串，`isActive`：布尔值，`apps`：整数计数 |
| `KEYWORD_GROUPS` | `id`：字符串，`name`：字符串，`isActive`：布尔值，`keywords`：整数计数（包含导入列表中的网站）。列出的是带有网站或关键词的应用拦截组。 |
| `GRAYSCALE_GROUPS` | `id`：字符串，`name`：字符串，`isActive`：布尔值，`apps`：整数计数，`excludeSelectedApps`：布尔值（为 true 时，`apps` 统计的是保持彩色的应用） |
| `AUTO_DND_GROUPS` | `id`：字符串，`name`：字符串，`autoTurnOnDnd`：布尔值 |
| `UI_HIDER_SCRIPTS` | `id`：字符串，`label`：字符串，`packageName`：字符串（当用户自选脚本应用时为空），`isEnabled`：布尔值 |
| `UNLOCK_CONDITIONS` | `packageName`：字符串，`id`：字符串，`label`：字符串，`activityName`：字符串，`signingCertificates`：字符串数组 |
| `USAGE_HISTORY` | 版本 5。`date`：ISO `yyyy-MM-dd` 字符串，`screenTimeMs`：整数，`apps`：`{packageName, label, ms, launches}` 数组，`websites`：`{domain, ms}` 数组 |

专注组的 `blockMode` 为 `BLOCK_SELECTED` 或 `BLOCK_ALL_EXCEPT_SELECTED`。`websites` 计数是已配置的专注关键词数量。`apps`、`websites`、`keywords` 都是**计数**，不是包名、网址或关键词值数组。API 不会透露这些选中的具体内容。

示例：

```json
[{"id":"focus-id","name":"Study","apps":12,"websites":3,"blockMode":"BLOCK_SELECTED","exitable":true,"autoTurnOnDnd":false}]
```

```json
[{"id":"apps-id","name":"Social apps","isActive":true,"apps":4}]
```

```json
[{"id":"keywords-id","name":"Distractions","isActive":true,"keywords":8}]
```

```json
[{"id":"gray-id","name":"Evening","isActive":true,"apps":3}]
```

```json
[{"id":"dnd-id","name":"Quiet time","autoTurnOnDnd":true}]
```

```json
[{"id":"script-id","label":"Hide feed","packageName":"com.example.social","isEnabled":true}]
```

```json
[{"packageName":"com.example.practice","id":"daily_cards","label":"Finish 20 cards","activityName":"com.example.practice.CheckRequirementActivity","signingCertificates":["example_sha256_hex_digest"]}]
```

最后一条的证书值只是示意。实际值是目前已注册 APK 签名证书的 SHA256 十六进制哈希，小写并按顺序排列。`UNLOCK_CONDITIONS` 列出的是所有获批应用中可用的提供方，而不仅是调用方自己的注册。缺失、未授权、被禁用或签名不匹配的提供方会被过滤掉。`UI_HIDER_SCRIPTS` 在 Play Store 版本上返回 `[]`。

### USAGE_HISTORY

版本 5。每个有使用记录的本地日期一项，最新的在前，最多覆盖最近 28 天（Curbox 只保留 28 天）。`screenTimeMs` 是该日所有应用行之和（不含被忽略的包），与 `SCREENTIME_TODAY` 以分钟报告的合计相同。`apps` 和 `websites` 各保存当天前 25 名、按数值从大到小排列，因此它们的总和可能小于当天总量。`websites` 是 Curbox 在这台手机浏览器中追踪到的网站使用，按域名汇总。

```json
[{"date":"2026-11-03","screenTimeMs":5400000,"apps":[{"packageName":"com.example.social","label":"Social","ms":1800000,"launches":14}],"websites":[{"domain":"example.com","ms":600000}]}]
```

### STATUS

`list("STATUS")` 返回单个对象：

```json
{
  "focusActive": true,
  "focusGroup": "Study",
  "focusRemainingMinutes": 24,
  "focusGroupId": "focus-id",
  "focusEndsAt": 1767225600000,
  "focusPhase": "",
  "keywordBlocker": true,
  "reelBlocker": false,
  "reelCounter": true,
  "uiHider": false
}
```

`focusGroup` 是名称而不是 ID；`focusGroupId` 和 `focusEndsAt`（版本 4）给出 ID 与精确的 epoch 毫秒结束时间。`focusPhase`（版本 7）在番茄钟循环中为 `FOCUS` 或 `BREAK`，其他时候为空串。专注未激活时，名称和 ID 为空串，剩余分钟和结束时间为 0。在不支持的构建变体上 `uiHider` 恒为 false。这里的任何字段都不报告免打扰、无障碍服务健康状况、待生效的设置更改、各应用的实际拦截情况，或选中的组内容。分多次调用得到的快照不是原子的整体快照。

<a id="custom-unlock-requirements"></a>
## 自定义解锁条件

### 职责划分

一个“条件”是提供方自己命名并实现的检查，由用户在 Curbox 中选择。例如：

- **在图书馆里：** 提供方在被要求时验证设备处于设定区域内。
- **完成 20 张卡片：** 提供方验证今天的练习目标，或者先打开一个练习流程。

Curbox 负责：拦截、警告页、继续之前的等待时间、可使用时长、继续次数限制，以及任何已配置的专注目标。提供方负责：自己的配置、运行时权限、数据访问、界面和最终判定。本仓库不内置任何位置检查器或 Anki 集成。

在 Curbox 中，提供方注册不携带任意设置数据。请把位置、半径、卡片目标或其他提供方专属配置保存在你自己应用内，并以条件 ID 为键。把 ID 当作含义稳定的条件。如果它的含义发生实质变化，请新建一个 ID，让用户重新选择。Curbox 无法察觉提供方私有数据的变化。

### 注册

绑定并获得批准后，确认 `apiVersion() >= 3`，然后发送：

```kotlin
val status = withContext(Dispatchers.IO) {
    remote.execute("REGISTER_UNLOCK_CONDITION", Bundle().apply {
        putString("id", "daily_cards")
        putString("label", "Finish 20 cards")
        putString("activity", "com.example.practice.CheckRequirementActivity")
    })
}
```

| 字段 | 校验规则 |
| --- | --- |
| `id` | 必须匹配 `[A-Za-z0-9_.]{1,100}`；在所属包内唯一 |
| `label` | 先移除控制字符和不可见格式字符，再去除首尾空白，非空，最多 100 个字符 |
| `activity` | 非空字符串，最多 300 个字符；完整类名，或以 `.` 开头的名称 |
| 所有者 | 由经校验的 Binder UID 和一个获批包推导，永不采用外部提供的任意所有者 |
| Activity | 必须存在于该所有者的包内，已导出且已启用，所属应用已启用，且不要求任何 manifest 权限 |
| 证书 | 必须能解析为非空的当前签名者列表 |
| 容量 | 在这台 Curbox 安装中，每个提供方包最多注册 50 个条件 |

例如 `.CheckRequirementActivity` 会按所属提供方包展开相对名称。该 Activity 可以位于同一 APK 内的其他命名空间，但不能属于另一个应用。

重复提交完全相同的注册会返回 `OK`。已有的 `(packageName, id)` 不能原地修改：只要 label、activity 或签名列表变化，注册就会失败。如果确实要换一个新的定义，请注册新的 ID。这样可以避免在用户不知情的情况下悄悄改变已选条件的指向。

### 用户设置

1. 在提供方应用中配置并注册该条件。
2. 在 Curbox 中创建或编辑一个应用拦截组，选择要限制的应用。
3. 打开**警告页配置（Warning Screen Configuration）**。
4. 选择**需要努力才能解锁 → 需要另一个应用**。
5. 选择已注册的条件，并配置解锁时长与其他警告选项。
6. 保存该组并启用需要的限制。

关键词拦截器和短视频拦截器也有同样的共享警告选项。提供方注册在所有构建变体中都可用。提供方不能通过公开 API 把自己附加到某个组上。请让提供方应用本身避开会阻挡其检查或练习 Activity 的限制。

对于行为设置为**每次打开时（On each open）**的应用组，批准逻辑遵循 Curbox 的所选应用会话行为；其他情况下由配置的解锁间隔控制可使用时长。提供方不能在自己的结果里返回更长的时长。其他同样覆盖目标应用的拦截组仍会独立生效。

移除或切换已有的警告条件会被保守地视为放宽限制，遵循正常的设置更改延迟规则。删除提供方注册并不会把该条件从已保存组的警告设置里移除。

### 声明检查用 Activity

在提供方的 manifest 中、`<application>` 内：

```xml
<activity
    android:name=".CheckRequirementActivity"
    android:exported="true" />
```

使用默认的 Activity 启动模式和正常的结果返回方式。不要添加会阻止 Curbox 启动它的 manifest 权限。不需要 intent filter：Curbox 使用注册时的显式组件。导出这个 Activity 意味着任意应用都可能尝试启动它，所以请校验输入，并避免通过这个入口暴露有特权的副作用。

### 请求与响应约定

Curbox **以结果方式**启动该 Activity：

| 请求字段 | 值 |
| --- | --- |
| Action | `neth.iecal.curbox.api.CHECK_UNLOCK_CONDITION` |
| Component | 精确的、已注册的提供方包名与 Activity 类 |
| 字符串 extra `condition_id` | 已注册的条件 ID |
| 字符串 extra `request_id` | 新生成的不透明尝试 ID；批准时原样回传 |

这个请求里没有组 ID、目标应用包名、位置、解锁时长或 Anki 数据。不要假设存在未写入文档的 extra。把请求 ID 当作一次性的临时挑战，而不是登录凭据或可重复使用的访问令牌。

要**在验证真实条件之后才批准**：

```kotlin
setResult(Activity.RESULT_OK, Intent().putExtra("request_id", requestId))
finish()
```

要拒绝、取消或报告无法验证：

```kotlin
setResult(Activity.RESULT_CANCELED)
finish()
```

不要用发送内部冷却广播、调用 `SET_APP_BLOCKER_GROUP` 停用限制或关闭拦截器来替代返回结果。

### 提供方实现范式

下面只是一个抽象模板，不是内置的位置或 Anki 实现。请写出具体子类，用你自己应用的数据实现这两个方法，并注册该子类。如果你需要一个可见的练习或权限流程，请保持 Activity 打开，等该流程完成后再运行检查，而不是立刻返回取消。

```kotlin
abstract class RequirementCheckActivity : AppCompatActivity() {
    // 从你自己保存的连接选择中读取，绝不使用调用方传入的 extra。
    protected abstract fun selectedCurboxPackage(): String?

    // 检查权威的提供方数据。无法获取或不完整时返回 false。
    protected abstract suspend fun requirementIsMet(conditionId: String): Boolean

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(Activity.RESULT_CANCELED)

        val conditionId = intent.getStringExtra("condition_id")
        val requestId = intent.getStringExtra("request_id")
        val expectedCaller = selectedCurboxPackage()
        val valid = intent.action == "neth.iecal.curbox.api.CHECK_UNLOCK_CONDITION" &&
            expectedCaller != null && callingPackage == expectedCaller &&
            conditionId != null && conditionId.matches(Regex("[A-Za-z0-9_.]{1,100}")) &&
            requestId != null && requestId.isNotEmpty() && requestId.length <= 100
        if (!valid) {
            finish()
            return
        }

        lifecycleScope.launch {
            try {
                // 同时拒绝你应用没有配置过或已经下线的 ID。
                val approved = withContext(Dispatchers.IO) {
                    requirementIsMet(requireNotNull(conditionId))
                }
                if (approved) {
                    setResult(RESULT_OK, Intent().putExtra("request_id", requestId))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // 用你应用常规的非致命错误上报记录日志。保持 RESULT_CANCELED。
            } finally {
                finish()
            }
        }
    }
}
```

提供方注册、用户批准和调用方校验必须使用同一个选定的 Curbox 安装。如果需要更强的发布者验证，请按你产品的受信任证书策略再校验该安装的签名身份。不要信任 `referrer`、显示名称或调用方自带的 package extra 作为身份认证。对重复的界面提交做防抖处理，不要凭缓存的结果直接批准而不再次确认当前这次尝试仍然满足条件。

对于位置类提供方：请自行申请运行时权限，并用足够新的定位结果与配置的区域进行比对。无法验证位置就拒绝。对于练习类提供方：通过该应用支持的方式读取练习记录，定义什么算“已完成”，并检查相应目标与日期。仅仅打开 Anki 不能证明练习过卡片。

### 校验、过期与生命周期

一次批准最多只被接受一次，必须匹配请求 ID，并且必须在尝试开始后的 **10 分钟**内。这个时限 Curbox 用单调流逝时间（elapsed time）计算。它还会再次检查：

- 提供方仍处于获批状态，全局 API 仍处于开启状态。
- 自尝试开始以来授权修订号（authorization revision）没有变化。撤销再重新批准，或把 API 关掉再打开，都会使旧尝试失效。由于修订号是全局的，无关应用的授权变化也可能使某次尝试失效。
- 精确的提供方定义仍处于注册状态，它的 Activity 可用，签名证书与保存的定义一致。
- 相关的拦截器/组仍处于启用状态，其警告配置与发起检查的那个警告页一致。
- 警告页已准备好继续，包括其既有的专注目标和继续次数限制。

如果结果无效、过期或已取消，目标保持被拦截状态。提供方不应通过广播令牌或复用上一次尝试的结果来重试批准。

尚未完成的尝试只存在于 Curbox 警告 Activity 的内存中。该 Activity 被重建（包括旋转屏幕或进程死亡）会丢弃这次尝试，需要重新检查。提供方一侧的重建不会延长 Curbox 的时限。提供方或注册缺失时按失败关闭处理，不会退化成简单的“继续”按钮。

位置在解锁那一刻检查。离开该位置不会撤销已经发放的可使用时段。持续地理围栏或离开即重新锁定不属于本协议的范围。

### 移除与恢复注册

```kotlin
val status = withContext(Dispatchers.IO) {
    remote.execute("REMOVE_UNLOCK_CONDITION", Bundle().apply {
        putString("id", "daily_cards")
    })
}
```

只会移除所选定的、经校验的调用方包自己拥有的注册。ID 不存在时视为成功的空操作。已有的组会保留其保存的条件，并在该条件重新可用或用户通过 Curbox 修改该组之前保持拦截状态。

用完全相同的定义和相同的签名证书恢复注册，可以让已有的选择重新生效。如果定义发生变化，需要用户重新选择新的定义。没有编辑其他提供方注册的命令。

注册信息保存在 Curbox 的设置里。接收设置同步不会覆盖这台安装本地保存的注册列表。同步过来的警告配置仍需要在接收方设备上具备精确对应的提供方定义、匹配的签名以及本地的 API 批准。同步既不会授予 API 访问权，也不会安装提供方应用。

<a id="flavors-and-device-capabilities"></a>
## 构建变体与设备能力

| 能力 | `full` | `playstore` | `fdroid` |
| --- | --- | --- | --- |
| 本地 AIDL API 和自定义条件 | 是 | 是 | 是 |
| 界面隐藏器 | 是 | 否 | 是 |
| 通过安全设置的灰度能力 | 是（需相应访问权限） | 否 | 是（需相应访问权限） |
| 同步 | 是 | 是 | 否 |
| Curbox 联网权限 | 有 | 有 | 无 |

拦截功能需要 Curbox 的无障碍服务已启用并正在运行。保存一个开关或注册一个条件并不会启用无障碍服务。灰度与免打扰还需要各自独立的设备权限/能力。即使 Curbox 是 F-Droid 版本，提供方也可能拥有自己的联网或定位权限；那些权限属于提供方自己的应用。

API 没有 `CAPABILITIES` 方法。请依据文档中说明的构建变体行为来写代码、处理失败，不要把 `OK` 或已保存的开关当作设备上已产生效果的证据。

<a id="security-model"></a>
## 安全模型

- **经校验的调用方：** Binder UID 决定哪些包有资格。客户端无法通过在命令 Bundle 里填写包名来冒充其他包。
- **固定授权：** 批准与包名和签名证书绑定。旧版授权和签名变更都需要重新批准。组数据会保留。
- **受保护的批准界面：** 只有经校验的 Activity 调用方才能请求批准。对话框会显示包身份，过滤被遮挡的批准点击，并在 Android 12 及以上隐藏非系统悬浮窗。
- **内部广播：** 冷却、警告可见性和专注解除挂起的接收器都是应用私有的。Curbox 的界面和服务可以跨自己的进程通信而不把这些操作暴露给无关应用。公开集成必须使用 AIDL。
- **命令顺序：** execute 操作在 API 服务中串行执行。等待之后会再次检查授权。但这并不会把多次分开的 API 调用或数据库/设置写入变成通用事务。
- **限制规则：** API 的开关更改使用正常的设置门槛，受保护的手动专注会话不能通过 API 结束或替换。
- **有限的批准有效期：** 提供方的响应绑定到一次尝试、当前的访问权限、注册定义、签名身份和警告配置。
- **提供方可信性：** Curbox 无法独立证明位置、练习进度或提供方的私有数据。获批的应用仍然拥有完整的 API 能力。请只安装并批准你信任的提供方；这不是用来隔离恶意插件的沙箱。

永远不要让用户为了完成提供方检查而关闭所有拦截器，不要在生产环境的提供方里放置无条件批准的按钮，也不要把注册成功当作条件已完成的证明。测试工具里的批准按钮是刻意做成模拟的。

<a id="testing-and-troubleshooting"></a>
## 测试与故障排查

### 自带的测试工具

先构建并安装更新后的 Curbox 和测试工具，例如：

```bash
./gradlew :app:installFdroidDebug :apitester:installDebug
adb shell am start -n neth.iecal.curbox.apitester/.MainActivity
```

测试拦截效果时，请在 Android 系统设置里启用 Debug 版 Curbox 的无障碍服务。本仓库也提供了 `:app:installAndGrantAccessibilityFdroidDebug`；它当前的辅助脚本会直接写入 Android 的已启用无障碍服务列表，因此可能会替换掉其他已启用的服务。如果你需要保留那些服务，请用普通安装方式并手动开启无障碍。

在 API Tester 中：

1. 点**连接（Connect）**，若弹出选择，选择要使用的那个 Curbox 安装。
2. 在日志中确认选中的包名和 `apiVersion=5`。
3. 点**请求权限（Request permission）**，并在同一个 Curbox 安装里批准。
4. 检查 `isGranted`、列出各组，并发送一条命令。
5. 使用**全部导出（Dump everything）**查看所有列表类型和今天的用量查询。

测试提供方时：点**注册示例条件（Register sample requirement）**，在某个 Curbox 组的警告设置里选择**示例练习目标（Sample practice goal）**，触发该组的拦截，然后点**检查条件（Check requirement）**，在示例提供方里选择批准或拒绝。用**列出条件（List requirements）**查看注册结果，用**移除示例条件（Remove sample requirement）**验证已保存的组在没有提供方定义时仍保持拦截。示例并不检查真实的位置或练习数据。

### 建议的集成检查项

- 覆盖没有安装、只有一个安装，以及 release/debug 两个版本同时安装的情况。
- 绑定、断开、重建客户端 Activity，以及绑定期间更新 Curbox。
- 拒绝、批准、撤销、重新批准 API 访问；测试全局 API 开关。
- 使用空组列表、已被删除的 ID、错误的命令名和错误的 Bundle 类型。
- 验证放宽开关的更改可能返回 `OK`，而实际生效的设置并未改变。
- 验证受保护的专注会话既拒绝停止也拒绝替换。
- 对同一个提供方定义注册两次，然后尝试在同一 ID 下修改定义。
- 测试批准、取消、返回错误/缺失的请求 ID，以及返回已过期的批准。
- 在提供方检查界面打开期间撤销并恢复授权；旧响应不得解锁。
- 在检查期间禁用/移除该组或修改其警告配置；旧响应不得解锁。
- 移除注册、禁用提供方 Activity、重建警告 Activity、测试签名不匹配；每一种都必须按失败关闭。
- 覆盖正常警告计时、继续次数限制、“每次打开时”行为，以及多个组重叠的情况。
- 验证直接来自外部的冷却广播会被拒绝，而正常的 Curbox 解锁仍然有效。

### 常见问题

| 现象 | 可能原因或下一步检查 |
| --- | --- |
| 找不到 Curbox 服务 | 没安装 Curbox、缺少包可见性 queries，或已安装的版本没有对应的服务。 |
| `bindService()` 返回 true 但 `api` 是 null | 绑定是异步的；等待 `onServiceConnected()`。 |
| 注册时返回 `UNKNOWN_COMMAND` | 检查 `REGISTER_UNLOCK_CONDITION` 拼写是否精确、`apiVersion() >= 3`，以及选中的包。可能更新后的 Debug 版 Curbox 旁边还装着一个旧版 release。 |
| 之前正常，后来返回 `DENIED` | 访问被撤销、API 被关闭、旧授权需要重新批准、应用被重装、签名身份变化，或传入的 `provider_package` 无效。 |
| 权限界面立刻关闭 | 要从 Activity 以结果方式启动，并使用所选安装的包名。referrer extra 不能证明身份。 |
| 针对某个组的开关返回 `FAILED` | 刷新对应的组列表；确认 `target` 是正确种类的、已存在的 ID。 |
| 专注开始/停止返回 `FAILED` | 可能有一个不允许提前退出的活动会话，或目标组不存在。 |
| 注册时返回 `FAILED` | 检查字段校验、Activity 是否已导出且启用、所属包、manifest 权限、同 ID 的重复定义、签名证书，以及 50 条的上限。 |
| 返回 `OK` 但拦截器仍开着 | 放宽的更改可能还在等待生效，或者还有别的组在拦截目标。 |
| 返回 `OK` 但没有任何拦截 | 检查无障碍服务状态、时间表、限额、组成员以及相关的全局开关。 |
| 免打扰返回 `OK` 但没有变化 | Curbox 缺少策略访问权限、过滤规则已被别的东西改过，或 Curbox 没有记录过免打扰是由它开启的。 |
| 灰度返回 `OK` 但没有效果 | 检查构建变体能力和安全设置访问权限；该命令本身不会拒绝 Play Store 版本。 |
| 查询/列表返回 `null` | 重新检查授权、版本、精确名称以及 Curbox 日志。`null` 不区分这些原因。 |
| 查询值的类型和预期不符 | `query()` 全部用字符串；`list()` 使用带类型的布尔值和数字。 |
| 条件不出现 | 确认在同一个 Curbox 安装中注册成功、版本 3、API 访问权限、Activity 可用以及证书匹配。 |
| 已保存的条件无法解锁 | 它可能被移除、禁用、修改、撤销或已过期。恢复匹配的提供方，或通过 Curbox 编辑该组。 |
| 提供方结果被拒绝 | 检查结果码、精确的请求 ID、流逝时间、授权变化、当前警告配置以及 Activity 是否被重建。 |
| 提供方打不开 | 让提供方自己的包避开会阻挡检查界面的组，并使用普通的已导出结果 Activity。 |
| 离开区域后位置批准仍有效 | 预期行为：本协议在解锁时检查，并发放配置的可使用时段。 |

### 仓库验证

修改 API 实现的贡献者：

```bash
./gradlew testFullDebugUnitTest
./gradlew assembleFullDebug assemblePlaystoreDebug assembleFdroidDebug :apitester:assembleDebug
./gradlew connectedFdroidDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=neth.iecal.curbox.api.ApiSecurityTest
```

最后一条命令需要连接 Android 真机或模拟器。安全相关的仪器测试使用独立的测试偏好设置，不会改变实际的 API 授权。设备测试不能替代对真实提供方 Activity 交接和跨进程拦截生命周期的测试。

<a id="implementation-map"></a>
## 实现对照表

| 源码 | 职责 |
| --- | --- |
| [`ICurboxApi.aidl`](app/src/main/aidl/neth/iecal/curbox/api/ICurboxApi.aidl) | 公开的 Binder 接口；保持包名、方法顺序和签名不变 |
| [`CurboxApiContract.kt`](app/src/main/java/neth/iecal/curbox/api/CurboxApiContract.kt) | 版本号、精确的操作名、通用参数/结果键 |
| [`CurboxApiService.kt`](app/src/main/java/neth/iecal/curbox/api/CurboxApiService.kt) | 调用方认证、串行执行、JSON 序列化 |
| [`CurboxApiCommands.kt`](app/src/main/java/neth/iecal/curbox/api/CurboxApiCommands.kt) | 命令效果、查询与列表响应结构 |
| [`ICurboxListener.aidl`](app/src/main/aidl/neth/iecal/curbox/api/ICurboxListener.aidl) | 单向变更回调（版本 6） |
| [`CompanionHost.kt`](app/src/main/java/neth/iecal/curbox/api/CompanionHost.kt) | 托管的伴侣应用列表以及拦截服务一侧的绑定 |
| [`ApiAuthStore.kt`](app/src/main/java/neth/iecal/curbox/api/ApiAuthStore.kt) | 授权、签名固定、API 开关与授权修订号 |
| [`ApiPermissionActivity.kt`](app/src/main/java/neth/iecal/curbox/api/ApiPermissionActivity.kt) | 用户批准与经校验的 Activity 调用方 |
| [`ApiPackageIdentity.kt`](app/src/main/java/neth/iecal/curbox/api/ApiPackageIdentity.kt) | APK 签名证书哈希 |
| [`ExternalUnlockProviders.kt`](app/src/main/java/neth/iecal/curbox/api/ExternalUnlockProviders.kt) | 注册校验、提供方可用性与显式检查 intent |
| [`ExternalUnlockAttempt.kt`](app/src/main/java/neth/iecal/curbox/api/ExternalUnlockAttempt.kt) | 一次性请求 ID、过期时间与授权修订号匹配 |
| [`ApiRestrictionPolicy.kt`](app/src/main/java/neth/iecal/curbox/api/ApiRestrictionPolicy.kt) | 受保护的专注会话与当前警告配置检查 |
| [`WarningActivity.kt`](app/src/main/java/neth/iecal/curbox/ui/activity/WarningActivity.kt) | 提供方 Activity 的启动/结果回收以及现有解锁流程 |
| [`DataStore.kt`](app/src/main/java/neth/iecal/curbox/utils/DataStore.kt) | 提供方持久化、设置门槛、同步保留、原子的专注保护 |
| [`MainActivity.kt`](apitester/src/main/java/neth/iecal/curbox/apitester/MainActivity.kt) | 客户端发现、安装选择、权限与调用 |
| [`SampleRequirementActivity.kt`](apitester/src/main/java/neth/iecal/curbox/apitester/SampleRequirementActivity.kt) | 刻意模拟的提供方结果流程 |

更新本文档时，请以实现和已发布的 AIDL 契约为准。不要编造尚未实现的命令、响应字段、SDK 类或隐式绕过方式。扩展公开契约要经过慎重考虑，并在新增功能时提升版本号。

