# 为 Curbox 做贡献

感谢你有兴趣为 Curbox 做贡献！Curbox 是一款进阶的 Android 屏幕使用时间管理工具，利用无障碍服务帮助用户管理自己的数字健康。

[English](CONTRIBUTING.md) · **简体中文**

## 目录
1. [快速贡献](#quick-contribute)
2. [核心原则](#core-principles)
3. [项目架构](#project-architecture)
4. [代码风格与规范](#code-style--standards)
5. [UI/UX 指南](#uiux-guidelines)
6. [数据存储](#data-storage)
7. [贡献流程](#contribution-workflow)
8. [开发技巧](#development-tips)

---

<a id="quick-contribute"></a>
## 快速贡献

如果你是刚接触这个项目的新人，下面这些是很容易上手的切入点：

### 1. 翻译应用
把 Curbox 翻译成你的语言，帮助更多人使用它。
- 基准字符串文件位于 `app/src/main/res/values/strings.xml`。
- 在 `app/src/main/res/` 下新建目录 `values-<语言代码>`（例如法语用 `values-fr`）。
- 把 `strings.xml` 复制到新目录，翻译 `<string>` 标签里的文字。
- 如果你只是打算用 AI 翻译，请不要提 Pull Request。我自己也能做，而且可能做得更好。

### 2. 支持新的浏览器
Curbox 需要知道地址栏的 ID 才能追踪网站使用情况。
- 打开 `app/src/main/java/neth/iecal/curbox/hardcoded/BrowserUrlBarIds.kt`。
- 在 `URL_BAR_ID_LIST` 中新增一条，填上包名和 `displayUrlBarId`。
- **提示：** 基于 Chromium 的浏览器通常使用 `com.android.chrome:id/url_bar`（前缀是各自的包名），基于 Firefox 的浏览器常用 `ADDRESSBAR_URL_BOX`。直接把 Firefox 或 Chrome 的配置复制一份，把包名换成修改版应用的包名即可。

### 3. 支持修改版应用（Instagram / YouTube）
如果你用的是 Instagram 或 YouTube 的修改版，可以为它加上短视频追踪／计数支持。
- 打开 `app/src/main/java/neth/iecal/curbox/hardcoded/ReelAppConfig.kt`。
- 找到原版应用的条目（例如 `com.google.android.youtube`）。
- 复制这个条目，把包名换成修改版应用的包名（例如 `app.revanced.android.youtube`）。
- 修改版通常保持相同的内部 ID 不变，所以一般只需要改包名键。

### 4. 让用户在 UI 隐藏脚本里自己选值
脚本可以要求用户选择应用、词语或时间段，这样用户不用看代码也能改。在脚本顶部声明变量，Curbox 就会为它显示选择器：

```
input pickedApps = apps("Apps to look in", runIn=true)
input pickedWords = words("Words to hide", default=["giveaway"])
input isOnNow = schedule("When to hide", default=["mon 09:00-17:00"])

if not isOnNow { return }
for match in findAll(hasWord=pickedWords) {
    if match.visible { match.hide(touch=false) }
}
```

| 类型 | 脚本得到的值 | 示例 |
| --- | --- | --- |
| `apps` | 包名列表 | `apps("Apps")` |
| `words` | 词语列表 | `words("Words")` |
| `schedule` | 在选定时间段内为 `true` | `schedule("When")` |
| `time` | 午夜起的分钟数，可与 `now.minutes` 比较 | `time("Start at", default="22:00")` |
| `number` | 数字 | `number("How many", default=3, min=1, max=10)` |
| `toggle` | `true` 或 `false` | `toggle("Hide more")` |
| `choice` | 选中的文字 | `choice("What to do", ["Cover it", "Go back"])` |
| `text` | 文本 | `text("Title")` |

- 所有类型都支持 `default`；`time` 必须提供 `default`。
- `apps` 上设置 `runIn=true` 后，脚本也会在选中的应用里运行。
- `moreIsStricter=true` 表示用户即使处在“修改需要等待生效”的状态，也能立刻加严。只在“更多内容一定意味着隐藏更多”时才用它。
- 遮罩会拦住触摸。在信息流里，给 `hide` 或 `draw` 传 `touch=false`，否则用户就没法继续往下滑了。
- `now.minutes` 是当天午夜起的分钟数，`now.day` 每天加一。脚本每分钟也会运行一次，所以规则可以在一个静止不动的界面上生效。
- `event.scrolled` 在自上次运行以来应用发生了上滑或下滑时为 true。不要用 `event.type` 判断这件事，因为大多数滚动事件根本不会传到脚本。
- 屏幕有变化时，脚本每秒会运行很多次，即使没有新事件也会跑。不要统计脚本的运行次数；尽量按 `id` 或 `text` 查找，这比扫描整个屏幕快得多。
- `back()` 和 `home()` 在上一次按键后的半秒内不再生效，这样脚本在界面关闭前再次运行时，不会多按一次、影响下一个界面。
- `findAll(isList=true)` 用于找信息流和其他列表，`findAll(editable=true)` 用于找回输入框。
- `findAll(hasWord=...)` 按完整单词匹配、不区分大小写。`hasWord(text, words)` 和 `contains(list, value)` 用于检查你手上已有的值。

### 5. 用 AI 编程助手调优检测规则
要让 Curbox 更准确，你不需要懂 Kotlin。Instagram、YouTube 和浏览器经常改版，Curbox 用来读界面的规则会悄无声息地失效。编程助手（Claude Code、Codex 等）可以帮你修好这些规则，前提是它能在真机上测试。

适合做的事：
- **短视频计数准确性：** 计数偏高、偏低，或某些界面漏计（`hardcoded/ReelAppConfig.kt`）。
- **UI 隐藏规则：** 某条预设规则不再能隐藏应用里正确的部分（`hardcoded/UiHiderSamples.kt`）。
- **浏览器支持：** 你的浏览器里网站追踪或关键词拦截不生效（`hardcoded/BrowserUrlBarIds.kt`）。

你需要准备：
- 一台开启了 USB 调试并连到电脑的 Android 手机。
- `adb` 和 Android SDK（安装 Android Studio 就都有）。
- 想修的那个应用已经装在那台手机上并登录好。
- 在这个仓库的副本里运行的编程助手。它会读取 `AGENTS.md`，里面说明了怎样安全地做这些事。

流程：
1. 用大白话告诉助手哪里不对。例如：“我在 Instagram 里滑一次，短视频计数器加了 3。用 adb 查一下原因并修好它。”
2. 助手会安装调试版，在你的手机上操作应用，并加临时日志来看 Curbox 实际看到了什么。
3. 它修改规则、重新安装、再次测试，直到结果正确。
4. 对于短视频计数器，它可以运行 `tools/reel-counter-test`，它会滑动大概一百条短视频并报告计数有多准。

这类 Pull Request 的规则：
- **必须真机测试。** 只编译过、没在手机上跑过的改动不会被合并。模拟器往往和真实应用的表现不一致。
- **拿出证据。** 在 PR 里写明之前哪里不对、现在哪里对了、应用版本、手机型号，以及任何测试报告。
- **保持改动小。** 尽量只改上面列出的规则文件，除非助手确实没法在那些文件里修好。如果它想改某个功能的工作方式，请先提 issue。
- **不要碰私人界面。** 测试时不要让助手打开你的聊天记录或其他个人内容。

**快速贡献的流程：**
1. 带着你的改动提一个 Pull Request。
2. 等 CI 构建出 APK。
3. 下载构建产物，在你的设备上试一下。
4. 在 PR 里评论，确认它是否按预期工作！

---

<a id="core-principles"></a>
## 核心原则

- **可读性优先于“巧妙”：** 优先写干净、易懂的代码。
- **安全第一：** `AppBlockingService` 和 `UsageTrackingService` 绝不能崩溃。
- **AI 政策：** **如果你用了 AI 助手却不清楚这些代码在干什么，就千万不要提 Pull Request。**

<a id="project-architecture"></a>
## 项目架构

Curbox 采用以两个主要无障碍服务为中心的分隔式架构：

1.  **使用追踪（`UsageTrackingService`）：** 负责追踪类功能（例如 `AppUsageTracker`、`ReelsCountTracker`）。
2.  **应用拦截（`AppBlockerService`）：** 负责拦截应用、短视频或关键词等动作（运行在单独的 Android 进程中）。

### 功能实现

每个功能都是一个独立的类，在 `onServiceConnected()` 时接收服务实例。加载配置、注册广播接收器等初始化逻辑都应该写在这个方法里。

- **拦截器（Blockers）：** 位于 `app/src/main/java/neth/iecal/curbox/blockers`。
- **追踪器（Trackers）：** 位于 `app/src/main/java/neth/iecal/curbox/trackers`。
- **性能：** 遍历界面树这类高内存占用的任务（比如短视频／视频流拦截）应该放到后台 worker 中执行，低内存占用的任务可以直接在 `onAccessibilityEvent` 里跑。

<a id="code-style--standards"></a>
## 代码风格与规范

- **尽量少写注释：** 只在确实必要或解释复杂逻辑时才写注释。
- **单一模块：** 项目严格只使用一个 `:app` 模块。
- **硬编码值：** 用于拦截的 View ID 必须存放在 `hardcoded` 目录下。

<a id="uiux-guidelines"></a>
## UI/UX 指南

### 设计理念
- **平和、安静：** 不要给用户压迫感。
- **极简与 Material 风格：** 结合 ASCII 艺术、字体排版和 Material Design。
- **字体排版：**
    - **Coolvetica：** 用于视觉冲击力强的界面（引导页）。
    - **Inter：** 用于常规应用界面。
- **颜色：** 能用动态取色的地方尽量用默认值。

### 给用户写文案
- **简洁利落：** 用第一人称、简单的语言（小学六年级水平）。
- **不用破折号：** 面向用户的文字里绝不使用破折号（`-`）。
- **易用性：** 面向不熟悉技术的用户，用现实生活中的例子解释复杂概念。

<a id="data-storage"></a>
## 数据存储

- **Room 数据库：** 用于日志、使用分析等大数据集，位于 `app/src/main/java/neth/iecal/curbox/data/db`。
- **DataStore：** 用于用户配置和简单设置。
- **数据模型：** 原始数据类放在 `app/src/main/java/neth/iecal/curbox/data/models`。

<a id="contribution-workflow"></a>
## 贡献流程

1.  **先讨论改动：** 涉及架构的改动，请先提 issue 或先把问题问清楚。
2.  **遵循现有风格：** 遵守现有的目录结构和命名习惯。
3.  **核实 AI 代码：** 如果你用 AI 工具辅助开发，你有责任完全理解你提交的每一行代码。
4.  **不联网：** 如果你要加任何需要联网的功能，请先提 issue 再动手。

<a id="development-tips"></a>
## 开发技巧

### 自动授予无障碍权限
开发无障碍服务时，Android 往往要求你在每次重新安装后手动重新开启服务。可以借助自定义 Gradle 任务来自动完成：
- 在终端里运行 `./gradlew installAndGrantAccessibilityFdroidDebug`。
- 它会构建 F-Droid 调试版、安装、通过 ADB 自动授予所需的无障碍权限，然后启动应用。
