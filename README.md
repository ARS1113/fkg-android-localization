# 花騎士A test 安卓汉化

测试版基于花騎士A 1.9.27，应用名为 **花騎士A test**，包名为 `jp.co.dmm.games.flower.test`。

## 同步 PC 插件 0.5.9

同步了任务、礼物箱、战斗状态、关卡地图、资料图鉴和小游戏等翻译。APK 随附 Noto Sans SC，供中文界面、剧情和字幕使用。首页和图鉴语音鉴赏可显示词库里已有译文的 Howler 语音字幕。

2026-12-05 同步了角色、技能和界面术语修订，以及素材标题和文字排版修复。外置词库现有 298 份剧情和 3,013 条语音字幕。

已有共存版可以覆盖安装。把新版 `locales` 复制到原位置并覆盖同名文件。新版从下列两个剧情目录加载文件，之前的 `zh-CN/story` 可以留在手机上。自行添加的剧情放到对应的新目录。

## 在手机上安装和更新词库

1. 把 `Documents-locales.zip` 里的 `locales` 文件夹整个复制到手机内部存储的 `Documents`。
2. 安装 `花騎士A-1.9.27-test-pc0.5.9-20261205.apk`。首次打开时，点「选择 locales」，在系统文件选择器中进入 `Documents/locales`，点「使用此文件夹」。
3. 权限会保存。支持应用快捷方式的桌面可以长按测试版图标，选择「汉化目录」重新授权。
4. 修改 JSON 或增加剧情文件后，退出并重新打开游戏，使游戏页面重新加载。应用会在每次加载游戏页面时重新读取目录。

```text
Documents/
  locales/
    config.json
    zh-CN/
      ui and others/
      skills/
      characters/
      voice-subtitles/
      character story/
      main and event story/
```

在 `Documents/locales/config.json` 中把 `enabled` 改为 `false` 可关闭全部汉化。把 `voiceSubtitles` 改为 `false` 可关闭首页和图鉴语音文字框。两项默认开启，修改后重新加载游戏页面。

词库和剧情文件均从外置目录读取。缺少目录授权、找不到 `zh-CN/ui and others` 或读取词库失败时，应用会提示并加载日文原版。剧情文件须保留游戏原始的 32 位小写十六进制文件名和 `.bin` 后缀。

## 构建

需要 JDK 21、Python 3.9 或更新版本、Apktool 2.12.1、Android API 35 的 `android.jar`、AndroidX WebKit 1.12.1 AAR、R8 的 D8 编译器和 Google apksig。构建时从调用进程的 `FKG_SIGNING_PASSWORD` 环境变量读取签名密码。

```powershell
.\build.ps1 -OriginalApk 'C:\path\花騎士A-1.9.27.apk' `
    -SigningFile 'C:\path\signing.p12' -ToolsPath 'C:\path\tools' `
    -WorkPath 'C:\path\fkg-test-build' -OutputApkName '花騎士A-1.9.27-test-pc0.5.9-20261205.apk'
```

运行 `Get-Help .\build.ps1 -Detailed` 可查看构建参数。WebView 加载、词库授权和剧情请求的适配代码在 `src`，网页运行时代码在 `web`。供复制到手机的词库源文件在 `Documents/locales`。
