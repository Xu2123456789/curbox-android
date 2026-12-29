<p align="center">
  <img src=".github/readme/banner.png" alt="Curbox。拦截浪费你时间的应用。一款免费开源的 Android 应用拦截与屏幕使用时间追踪工具。" width="100%">
</p>

<p align="center">
  <a href="Readme.md">English</a> · <b>简体中文</b>
</p>

<p align="center">
  <a href="https://play.google.com/store/apps/details?id=neth.iecal.curbox"><img alt="在 Google Play 获取" src="https://img.shields.io/badge/Google_Play-0A0E0D?style=for-the-badge&logo=googleplay&logoColor=86D7C4"></a>
  <a href="https://f-droid.org/packages/neth.iecal.curbox"><img alt="在 F-Droid 获取" src="https://img.shields.io/badge/F--Droid-0A0E0D?style=for-the-badge&logo=fdroid&logoColor=86D7C4"></a>
  <a href="https://github.com/curbox-app/curbox-android/releases/latest"><img alt="从 GitHub 下载 APK" src="https://img.shields.io/badge/GitHub_APK-0A0E0D?style=for-the-badge&logo=github&logoColor=86D7C4"></a>
</p>

<p align="center">
  <a href="https://curbox.app/docs">设置指南</a>
  &nbsp;·&nbsp;
  <a href="#浏览器扩展">浏览器扩展</a>
  &nbsp;·&nbsp;
  <a href="https://discord.com/invite/Vs9mwUtuCN">Discord</a>
  &nbsp;·&nbsp;
  <a href="https://t.me/curboxapp">Telegram</a>
</p>

<br>

<p align="center">
  <img src=".github/readme/screenshots.png" alt="Curbox 界面：按周统计的屏幕使用时间、短视频拦截、解锁任务与专注模式" width="100%">
</p>

<br>

Curbox 帮你把时间拿回来。它可以拦截应用、网站、Reels 和 Shorts 短视频，让你看清自己的时间都花在了哪里，并让「忍不住点开」这件事难上加难。所有数据都只留在你的手机上。

## 周期锁（本 fork 新增）

本 fork 在 Curbox 的基础上新增了**周期锁**：选定要锁的应用后，锁定若干天、放行若干小时，自动循环。入口在「专注」页面，锁定期间会像普通专注一样记录会话（计入使用统计与成就）。该功能完全在设备本地运行，并沿用 Curbox 既有的主题、通知与备份体系。

## 为什么选择 Curbox

- **完全离线。** Curbox 从不连接互联网。没有服务器、不需要账号，没有任何东西会泄露。
- **开源。** 每一行代码都是公开的，任何人都可以检查其中有没有追踪器。
- **轻量。** 约 3 MB，耗电量和内存占用和你用的输入法差不多。
- **上手快。** 功能很多，但组织得井井有条。大多数人不到五分钟就能设置完。
- **值得信赖。** Curbox 是 Android 上第一个开源的屏幕使用时间管理套件，已有数百万人在使用。

## 功能

#### 拦截

- **应用和网站。** 可以彻底拦截、按时间表拦截，或设置每日时长上限后再拦截。例如：只允许在早上 7 点到晚上 9 点之间使用 1 小时 WhatsApp。
- **短视频。** 只屏蔽 Instagram Reels、YouTube Shorts 和 Facebook Reels，应用的其余功能照常可用。
- **应用里的某些部分。** 隐藏 YouTube 首页推荐流但保留搜索，或隐藏 Instagram 动态但保留好友消息。
- **网站的某些部分。** 屏蔽 `m.youtube.com/shorts/*`，同时仍允许访问 `m.youtube.com`。
- **专注模式。** 在倒计时结束前暂停让你分心的应用和网站。支持番茄钟轮次，还能为专注过程录制延时视频。
- **专注节拍（Focus beats）。** 手机在你工作时为你生成的舒缓音乐。可从 17 种音效中选择，比如轻柔节拍、咖啡馆爵士、远处的合唱、雨声或布朗噪声。没有歌词，也从不重复，让你的心思始终留在工作上。

#### 让「忍不住」变得更难

时间用完后，打开应用需要付出什么代价，由你来定。

- 完全不给入口
- 短暂解锁一段固定时长，或者每次由你现场选择时长
- 扫描二维码或条形码，比如你放在另一个房间里的麦片盒上的码
- 一字不差地输入一段很长的句子
- 写下你为什么想打开它
- 碰一碰 NFC 标签
- 做数学题，而且越做越难
- 请朋友帮忙：朋友在网页上生成一个 4 个单词的短语，并选择它的有效期。整个过程离线可用，就像身份验证器应用一样。
- 限制每隔几小时可以解锁的次数

**更改延迟（Change delay）** 会让更宽松的规则等到整整一天后才生效，而更严格的规则立刻生效。免费的 **Commitment Lock** 应用则让 Curbox 难以被卸载。

#### 看清时间花在了哪里

- **使用统计**：按天、按周统计应用和网站的使用情况，数据只保存在你的手机上。
- **短视频计数器。** 实时统计你刷过的视频数量，以及你看每条视频时的注意力时长。
- **用心提示（Mindful messages）。** 使用应用时在屏幕上显示一句话，比如这个应用已经开了多久，或者你已经看了多少条短视频。
- **专注统计** 和 **主屏幕小组件。**

#### 温和的提醒

- **灰度模式**：只对你选中的应用生效，其他应用保持彩色。
- **自动免打扰**：在设定时间让手机静音。
- **轻推（Nudges）**：当你不知不觉又陷入「自动驾驶」时，轻轻提醒你一下。
- **喝水与伸展（Sip and Stretch）**：长时间使用后暂停应用，让你短暂休息一下。
- **冲动冲浪（Urge surfing）**：帮你熬过一阵强烈的冲动。
- **定时通知（Scheduled notifications）**：把通知先攒着，在你选定的时间统一还给你。

#### 面向开发者

[Curbox API](CURBOX_API.zh-CN.md) 可以让你的应用在获得用户许可后，开始专注会话、修改设置以及读取使用统计。

## 获取 Curbox

你可以从 [Google Play](https://play.google.com/store/apps/details?id=neth.iecal.curbox)、[F-Droid](https://f-droid.org/packages/neth.iecal.curbox) 或 [GitHub](https://github.com/curbox-app/curbox-android/releases/latest) 下载 Curbox，然后照着[设置指南](https://curbox.app/docs)操作。

#### 浏览器扩展

<p>
  <a href="https://chromewebstore.google.com/detail/curbox/pibbkglphadkglpndilhefjkjpojmlie"><img alt="在 Chrome 网上应用店获取" src="https://img.shields.io/badge/Chrome_Web_Store-0A0E0D?style=for-the-badge&logo=googlechrome&logoColor=86D7C4"></a>
  <a href="https://addons.mozilla.org/en-US/firefox/addon/curbox/"><img alt="在 Firefox 附加组件获取" src="https://img.shields.io/badge/Firefox_Add--ons-0A0E0D?style=for-the-badge&logo=firefoxbrowser&logoColor=86D7C4"></a>
</p>

浏览器扩展有[独立的仓库](https://github.com/curbox-app/curbox-extension)。想让设置在多台设备间同步？可以使用 [Curbox Sync](https://github.com/curbox-app/curbox-sync)。iOS 版本即将推出。

## 媒体报道

<p>
  <a href="https://trendshift.io/repositories/14634?utm_source=repository-badge&amp;utm_medium=badge&amp;utm_campaign=badge-repository-14634" target="_blank" rel="noopener noreferrer"><img src="https://trendshift.io/api/badge/repositories/14634" alt="curbox-app%2Fcurbox-android | Trendshift" width="250" height="55"/></a>
  <a href="https://trendshift.io/repositories/14634?utm_source=trendshift-badge&amp;utm_medium=badge&amp;utm_campaign=badge-trendshift-14634" target="_blank" rel="noopener noreferrer"><img src="https://trendshift.io/api/badge/trendshift/repositories/14634/daily?language=Kotlin" alt="curbox-app%2Fcurbox-android | Trendshift" width="250" height="55"/></a>
</p>

| 创作者 | 粉丝数 | 视频 |
| :-- | --: | :-- |
| HowToMen | 900k | [2025 年 20 款最佳 Shizuku 应用](https://youtu.be/hGsPpd0uIco?t=123&si=I4wFOCA-ePm61XLk) |
| HowToMen | 900k | [2025 年 5 月 15 款最佳 Android 应用](https://youtu.be/_b-GRZEAENc?t=710&si=3L8m8WlS-qWoVX8C) |
| HowToMen | 900k | [2026 年 5 月 15 款最佳 Android 应用](https://youtu.be/B59glf2bweo?t=546&si=T2pUw2yZi9Krsv3A) |
| Techy Marathi | 723k | [Instagram Reel](https://www.instagram.com/reel/DJjcOc8yKOR/) |
| Sillycorns | 700k | [2025 年 10 款最酷的 Android 应用](https://youtu.be/FWn5ZEyqdvQ?t=273&si=hocsC2GTdYPPmNRK) |
| Sam Beckman | 600k | [2026 年最佳免费开源应用](https://youtu.be/bR19smAQfUs?t=624&si=DXNLiF-F1pY4neVq) |
| Sam Beckman | 600k | [这款应用让你的手机不再那么让人分心](https://youtu.be/ncc7Ho9cNLw?si=e5BFCPvh4FbFqDFC) |
| justtechit.english | 462k | [开源应用挖掘，第 2 期](https://www.instagram.com/reel/DY4dJbVMn4p/) |
| Anubhav Roy | 340k | [2026 年最佳免费开源 Android 应用](https://www.youtube.com/watch?v=M2ufnTybmH4) |
| El Androide Feliz | 50k | [兼容 Shizuku 的最佳应用](https://www.youtube.com/watch?v=rps2uw8Cokw) |
| Sohail TECH | 16k | [2025 年 5 款强大好用的 Android 应用](https://www.youtube.com/watch?v=u8B6TihqlPs) |
| GadgetGeek | 4k | [超棒的免费开源应用](https://youtu.be/rAQ85K337l8?t=1148&si=U2ZmJe7CALvYAuGE) |

你做了关于 Curbox 的视频？提一个 issue，我们就会把它加进来。非常感谢！

## 参与贡献

欢迎贡献。Fork 本仓库，在新分支上做修改，然后带着清晰的说明提交 Pull Request。

拦截功能很棘手，它们依赖各个应用如何布置自己的界面，所以任何能发现新的拦截干扰内容方式的想法都值得欢迎。请先阅读 [CONTRIBUTING.md](CONTRIBUTING.zh-CN.md)。里面也列出了一些很容易上手的切入点，比如把某个修改版应用加入短视频计数器，或者支持一个新的浏览器。

请不要为你不理解、只是靠 AI 生成出来的代码提 Pull Request。有想法的话，提个 issue 就好。

## 致谢

- 我所有亲爱的捐赠者和赞助者
- Usage Direct：提供了应用使用统计方面的帮助
- ShizuTools：提供了 Shizuku 调用器
- MPAndroidChart：提供了图表组件

## 许可证

Curbox 采用 GPL 3.0 或更高版本授权。你可以依照该许可证的条款自由使用、修改和分享它。

本许可证覆盖本仓库中的所有源代码，包括 Curbox 实现拦截的方式。如果你使用、改编或移植其中的任何内容（哪怕是移植到另一种语言或平台），你的项目也必须以 GPL-3.0-or-later 发布，并公开源代码。

## 联系方式

提 issue，或者通过 Discord（**@nethical**）、Telegram（**@nethicalps**）或邮件 [aguptaq88@gmail.com](mailto:aguptaq88@gmail.com) 联系。

<br>

<details>
<summary>关键词</summary>

应用拦截器、免费应用拦截器、开源应用拦截器、屏幕使用时间应用、屏幕使用时间追踪、数字健康应用、专注应用、效率应用、网站拦截器、色情内容拦截器、成人内容拦截器、防分心工具、社交媒体拦截器、Instagram 拦截器、Instagram Reels 拦截器、YouTube Shorts 拦截器、TikTok 拦截器、Snapchat Spotlight 拦截器、短视频拦截器、防无脑刷屏工具、Reels 计数器、滑动计数器、多巴胺戒断应用、数字排毒应用、手机成瘾应用、屏幕成瘾应用、网瘾应用、自控应用、专注模式应用、深度工作应用、学习专注应用、专注音乐应用、学习音乐、布朗噪声应用、灰度应用、应用使用追踪器、使用统计应用、定时免打扰应用、应用计时器、应用限额应用、时长限制应用。

StayFree 替代品、Opal 替代品、Freedom 应用替代品、Forest 应用替代品、Cold Turkey 替代品、AppBlock 替代品、ScreenZen 替代品、one sec 替代品、BlockSite 替代品、Stay Focused 替代品、ActionDash 替代品、Digital Wellbeing 替代品、Brick 替代品、Unpluq 替代品、Refocus 替代品、Roots 应用替代品、Clearspace 替代品、Jomo 替代品、LockMeOut 替代品、Detox 应用替代品、ZenScreen 替代品、Minimalist Phone 替代品、RescueTime 替代品、Offtime 替代品、Flipd 替代品、Forest 专注替代品、免费 StayFree 替代品、开源 Freedom 替代品、无订阅应用拦截器、离线应用拦截器、私密屏幕使用时间应用、不联网的应用拦截器、Android 应用拦截器、F-Droid 应用拦截器、Shizuku 应用拦截器。

</details>
