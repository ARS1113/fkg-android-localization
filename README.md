# 花騎士A test 安卓汉化

测试版基于花騎士A 1.9.29，应用名为 **花騎士A test**，包名为 `jp.co.dmm.games.flower.test`。

## 同步 PC 插件 0.5.9

同步了任务、礼物箱、战斗状态、关卡地图、资料图鉴和小游戏等翻译。APK 随附 Noto Sans SC，供中文界面、剧情和字幕使用。首页和图鉴语音鉴赏可显示词库里已有译文的 Howler 语音字幕。

2026-12-07 同步了 61 份角色剧情的修订，以及角色、技能、界面和语音字幕译文。外置词库现有 298 份剧情和 3,013 条语音字幕。

同日第二版适配了新版首页字幕框位置，并支持单独调节字幕框背景和文字的不透明度。

第三版同步 PC 提交 `819770c` 的专属装备、菜单和界面显示修正。

2026-12-08 同步 PC 提交 `eb84261`，补齐圣诞活动前半、限时任务、图鉴素材与秘密花园译文。外置词库现有 300 份剧情和 3,013 条语音字幕。

2026-12-10 同步 PC 提交 `4dfc02f`，采用重整后的外置词库目录，加入支线剧情「冰霜的小荆棘」并同步道具、皮肤和圣诞任务修正。外置词库现有 306 份剧情和 3,013 条语音字幕。

`Documents/locales/zh-CN` 的目录、文件名和内容均与 PC 词库一致。其上一级的 `config.json` 保存安卓端的汉化和字幕设置。

2026-12-11 同步 PC 工作区 `7f60804` 及本地更新，新增 122 份角色词库和突袭首领词库，补齐登录奖励台词、引导员道具和界面译文。安卓新版首页字幕框沿用此前确认的位置。

2026-12-13 同步 PC 工作区 d9e0354 及本地修正，新增 259 份角色词库，现有 436 份。修正技能关键词说明的高亮、角色资料侧栏、扭蛋阵容翻译和技能名位置。保留安卓排序筛选、剧情加载、外置配置和首页字幕位置。

2026-12-13（第二版）同步 PC 本地工作区更新：新增 95 份角色词库（累计 531 份）、25 份角色剧情（累计 331 份剧情）及 21 份语音字幕文件（累计 4,132 条语音字幕），修订 340 份现有词库，并同步登录奖励语音与对话气球匹配逻辑。完整保留安卓排序筛选、剧情加载、外置配置和首页字幕位置。

2026-12-14 同步 PC 本地工作区更新（含 12 月 14 日活动后篇与试看 CQ1、第七部最终任务、东莨菪引导员、商店及圣诞寄语）：新增 92 份角色词库（累计 623 份）、6 份主线/活动剧情（累计 337 份剧情）及圣诞寄语图鉴，修订 83 份现有词库与语音字幕（累计 4,138 条语音字幕）。本次无运行时代码变动，安卓全部专有适配保持不变。

已有共存版可以覆盖安装。升级时先把旧 `Documents/locales/zh-CN` 移出 `locales` 备份，再放入新版 `zh-CN`。保留原来的 `config.json`。自定义译文和剧情可按新目录结构放回。

## 在手机上安装和更新词库

1. 首次安装时，把 `Documents-locales.zip` 里的 `locales` 文件夹复制到手机内部存储的 `Documents`。
2. 安装 `花騎士A-1.9.29-test-pc0.5.9-20261211.apk`。首次打开时，点「选择 locales」，在系统文件选择器中进入 `Documents/locales`，点「使用此文件夹」。
3. 权限会保存。支持应用快捷方式的桌面可以长按测试版图标，选择「汉化目录」重新授权。
4. 修改 JSON 或增加剧情文件后，退出并重新打开游戏，使游戏页面重新加载。应用会在每次加载游戏页面时重新读取目录。

```text
Documents/
  locales/
    config.json
    zh-CN/
      ui and others/
      stages/
      items/
      equipment/
      garden/
      archive/
      story-meta/
      flower-memory/
      skills/
      characters/
      voice-subtitles/
      character story/
      main and event story/
```

在 `Documents/locales/config.json` 中把 `enabled` 改为 `false` 可关闭全部汉化。把 `voiceSubtitles` 改为 `false` 可关闭首页和图鉴语音文字框。两项默认开启，修改后重新加载游戏页面。

`voiceSubtitleBoxOpacity` 和 `voiceSubtitleTextOpacity` 分别控制背景和文字的不透明度，取值为 0 到 100。缺省时背景为 50、文字为 100。修改后重新加载游戏页面。

词库和剧情文件均从外置目录读取。缺少目录授权、找不到 `zh-CN/ui and others` 或读取词库失败时，应用会提示并加载日文原版。剧情文件须保留游戏原始的 32 位小写十六进制文件名和 `.bin` 后缀。

## 构建

需要 JDK 21、Python 3.9 或更新版本、Apktool 2.12.1、Android API 35 的 `android.jar`、AndroidX WebKit 1.12.1 AAR、R8 的 D8 编译器和 Google apksig。构建时从调用进程的 `FKG_SIGNING_PASSWORD` 环境变量读取签名密码。

```powershell
.\build.ps1 -OriginalApk 'C:\path\花騎士A-1.9.29.apk' `
    -SigningFile 'C:\path\signing.p12' -ToolsPath 'C:\path\tools' `
    -WorkPath 'C:\path\fkg-test-build' -OutputApkName '花騎士A-1.9.29-test-pc0.5.9-20261211.apk'
```

运行 `Get-Help .\build.ps1 -Detailed` 可查看构建参数。WebView 加载、词库授权和剧情请求的适配代码在 `src`，网页运行时代码在 `web`。供复制到手机的词库源文件在 `Documents/locales`。
