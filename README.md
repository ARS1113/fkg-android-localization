# 花騎士A test 安卓汉化

测试版基于花騎士A 1.9.26，应用名为 **花騎士A test**，包名为 `jp.co.dmm.games.flower.test`。

## 同步 PC 插件 0.4.68

安卓端读取外置词库，包含 PC 的道具、花之记忆、世界探索等文本更新。汉化剧情的台词、人名、选项和回看会应用原插件的字体设置。手机缺少所选字体时使用系统字体。

2026-11-23 同步版更新了鲸鱼艇、扭蛋种子与抽卡券、购买和兑换确认框、引导员话框及角色和剧情译文。安装时请同时更新 APK 和外置词库。已有自定义译项时，先备份，再将自定义文件放到新版对应的目录中。

## 在手机上安装和更新词库

1. 把 `Documents-locales.zip` 里的 `locales` 文件夹整个复制到手机内部存储的 `Documents`。
2. 安装 `花騎士A-1.9.26-test-pc0.4.68.apk`。首次打开时，点「选择 locales」，在系统文件选择器中进入 `Documents/locales`，点「使用此文件夹」。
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
      story/
```

在 `Documents/locales/config.json` 中将 `"enabled": true` 改为 `"enabled": false`，重新加载游戏页面即可关闭全部汉化（包括剧情）。省略配置文件时默认启用。

APK 只包含汉化运行代码。缺少目录授权、找不到 `zh-CN/ui and others` 或读取词库失败时，应用会提示并加载日文原版。剧情文件须保留游戏原始的 32 位小写十六进制文件名和 `.bin` 后缀。

## 构建

需要 JDK 21、Python 3.9 或更新版本、Apktool 2.12.1、Android API 35 的 `android.jar`、AndroidX WebKit 1.12.1 AAR、R8 的 D8 编译器和 Google apksig。构建时从调用进程的 `FKG_SIGNING_PASSWORD` 环境变量读取签名密码。

```powershell
.\build.ps1 -OriginalApk 'C:\path\花騎士A-1.9.26.apk' `
    -SigningFile 'C:\path\signing.p12' -ToolsPath 'C:\path\tools' `
    -WorkPath 'C:\path\fkg-test-build' -OutputApkName '花騎士A-1.9.26-test-pc0.4.68.apk'
```

运行 `Get-Help .\build.ps1 -Detailed` 可查看构建参数。WebView 加载、词库授权和剧情请求的适配代码在 `src`，网页运行时代码在 `web`。供复制到手机的词库源文件在 `Documents/locales`。
