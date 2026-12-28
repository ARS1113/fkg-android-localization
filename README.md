# 花騎士A 安卓汉化（基于 PC 版移植）

本项目是《FLOWER KNIGHT GIRL》（花騎士A **1.9.29**）的安卓共存版简体中文汉化插件，基于 PC 端浏览器扩展 [fkg-edge-localization](https://github.com/ARS1113/fkg-edge-localization)（**0.7.1**）移植并持续同步。

> **下载引导**：普通安装与更新请直接前往 [GitHub Releases](https://github.com/ARS1113/fkg-android-localization/releases) 下载最新**签名共存版 APK** 与配套的紧凑分包词库 **`Documents-locales.zip`**。**仅当需要自行构建 APK、修改词库或参与维护时**，再从 `main` 分支拉取或下载源码。

- **应用名称**：`花騎士A test`
- **共存包名**：`jp.co.dmm.games.flower.test`（可与原版 `jp.co.dmm.games.flower` 同时安装，互不覆盖）
- **核心能力**：提供界面、任务、礼物箱、战斗状态、关卡地图、图鉴、小游戏、角色资料、双语 JSON 按需分包剧情及首页/图鉴 Howler 语音字幕的简体中文显示，并内置 Noto Sans SC 字体（见 `web/fonts/OFL.txt`）。
- **安卓端专有适配与启动优化**：
  - 剧情模块（`web/src/shared/story-schema.js`、`web/src/hooks/story.js`）与 PC 端 100% 同源：官方 CDN 日文 `.bin` 直连下载，同时通过 Android WebView 拦截 `/__fkg_localization__/stories/<pack>.json` 按需流式读取白名单 JSON 分包，经双 SHA-256 指纹校验后原子注入（失败完整回退日文）。
  - 适配手机端排序与筛选弹窗（`web/src/core/bootstrap.js`、`web/src/hooks/menus.js`）及全部 SP 专属排版边界。
  - 针对安卓新版首页布局微调语音字幕框位置（`web/src/hooks/voice-subtitles.js`）。
  - 通过系统存储访问框架（SAF）读取手机外置 `Documents/locales` 目录及 `config.json` 配置，支持紧凑运行分包（`catalog-manifest.json`，含角色/字幕/剧情三类分包）、关闭字幕时跳过字幕目录、零 DOM 字节直拼词库、启动期仅读 `stories/story-index.json`（0 剧情分包读取），以及带 SHA-256 校验与自动失效重建的应用内部缓存（`cache-meta.json` < 1 KiB）。

## 插件用法

### 1. 首次安装与授权

1. 准备共存版 APK 与配套的外置词库压缩包 `Documents-locales.zip`。
2. 解压 `Documents-locales.zip`，将其中的 `locales` 文件夹复制到手机内部存储的 `Documents` 目录（完整路径为 `内部存储/Documents/locales`）。
3. 安装共存版 APK（应用图标显示为 **花騎士A test**）。
4. 首次打开游戏时，点击「选择 locales」，在系统文件选择器中进入 `Documents/locales`，点击「使用此文件夹」完成授权。
5. 授权会持久保存。如需更改目录、手动清缓存或重新授权，在支持应用快捷方式的桌面上长按 **花騎士A test** 图标，选择「汉化目录」，可按需执行：
   - **选择 locales 目录**：重新授权外置词库目录（自动清除旧缓存）；
   - **清除词库缓存（下次启动重新读取）**：强制在下次进入游戏时从外置目录完整重建缓存；
   - **清除目录授权**：解除授权并清除缓存，恢复日文原版。

### 2. 更新插件与词库

- **更新 APK**：新版本共存版 APK 可直接覆盖安装，无需卸载旧版。
- **更新词库**：先将手机中旧的 `Documents/locales/zh-CN` 与旧 `catalog-manifest.json` 移出备份，再放入新版 `Documents-locales.zip` 中的 `zh-CN` 目录与 `catalog-manifest.json`，避免已迁移或废弃的旧词库继续生效。
- **保留个人设置**：更新词库时可保留手机上原有的 `Documents/locales/config.json`；如希望获取最新注释或新增配置项，可对照新版 `config.json` 合并修改。
- **自定义译文与缓存自动失效**：应用会将编译后的词库快照缓存在私有免备份目录（`no_backup/fkg-locale-cache/`）以加速日常二次启动。在 `Documents/locales/zh-CN/` 对应目录下修改任意 JSON（含 `stories/story-index.json` 与剧情分包）、修改 `config.json` 或更新 `catalog-manifest.json` 后，完全退出并重新打开游戏即会自动识别变更并重建缓存；若极少数文件管理器保持了完全相同的字节长度与修改时间，可在桌面长按图标 →「汉化目录」→「清除词库缓存」手动强制重载。

### 3. 外置配置文件（`config.json`）

外置目录根目录下的 `Documents/locales/config.json` 用于控制汉化与语音字幕行为，修改保存后重新加载游戏页面生效：

```json
{
  "_enabled": "汉化总开关：true 开启汉化，false 关闭全部汉化（恢复日文原版）",
  "enabled": true,
  "_voiceSubtitles": "语音字幕开关：true 开启首页与图鉴语音字幕，false 关闭",
  "voiceSubtitles": true,
  "_voiceSubtitleBoxOpacity": "语音字幕框背景不透明度（0 到 100，默认 50）",
  "voiceSubtitleBoxOpacity": 50,
  "_voiceSubtitleTextOpacity": "语音字幕文字不透明度（0 到 100，默认 100）",
  "voiceSubtitleTextOpacity": 100,
  "_navigatorInteraction": "PC端引导员互动开关（实验性）：true 在骑士团/商店/交换所页面开启引导员触碰晃动与专属台词语音，false 关闭（默认）",
  "navigatorInteraction": false
}
```

| 配置项 | 类型 | 默认值 | 说明 |
| --- | --- | --- | --- |
| `enabled` | `boolean` | `true` | 设为 `false` 时关闭全部汉化，直接加载日文原版 |
| `voiceSubtitles` | `boolean` | `true` | 设为 `false` 时关闭首页与图鉴语音字幕框，并在启动期直接跳过 `voice-subtitles/` 目录读取以节省启动耗时与内存 |
| `voiceSubtitleBoxOpacity` | `number` | `50` | 语音字幕框背景不透明度，取值范围 `0`–`100` |
| `voiceSubtitleTextOpacity` | `number` | `100` | 语音字幕文字不透明度，取值范围 `0`–`100` |
| `navigatorInteraction` | `boolean` | `false` | 实验性开关：设为 `true` 时在骑士团/商店/交换所顶层页面开启 PC 端同款引导员触屏点击/划动晃动及专属台词与语音（默认 `false` 关闭） |

> 以 `_` 开头的字段仅作可读注释，客户端解析时会自动忽略。

### 4. 外置词库目录结构

仓库内的 `Documents/locales/zh-CN` 采用与 PC 版 `locales/zh-CN` 逐文件一致的**日常维护格式**（每基础角色 1 份 v2 角色/字幕 JSON，剧情为双语维护 JSON＋开发态 `story-index.json`，保留原文与溯源，便于人工维护与审查）；通过 `prepare.py` / `build.ps1` 构建发布的 `Documents-locales.zip` 则自动生成**紧凑运行分包**（**70 份紧凑 JSON** ＋ `catalog-manifest.json` ＋ `config.json`，共 **72 份文件、0 份 `.bin`**，与维护版运行时 100% 等价），同时运行时也兼容用户手动放入的维护版 `stories/character/*.json`、`stories/main-and-event/*.json` 以及维护版 v2 / 旧版 v1 角色与字幕 JSON：

```text
Documents/
  locales/
    config.json                 # 安卓端开关与字幕透明度配置
    catalog-manifest.json       # 发布分包清单（记录格式版本、各分包体积与 SHA-256 校验值）
    zh-CN/
      ui and others/            # 基础界面、布局、模板、合并菜单（menus.json）与弹窗
      stages/                   # 主线、活动、终局、鲸鱼艇、地图、剧情标题组合与关卡提示
      items/                    # 道具、合并素材（materials.json）、兑换券、礼包与礼物
      equipment/                # 合并装备（equipment-items.json）与附魔
      garden/                   # 庭园装扮、家具与害虫图鉴
      archive/                  # 执务室标题、梗概、用语集、调查报告与季节寄语卡
      flower-memory/            # 花之记忆卡片与能力
      skills/                   # 通用战斗技能、状态与能力关键词
      characters/               # 角色资料（发布包为 characters-001..005.json 分包，维护版为每角色 1 份 v2 JSON）
      voice-subtitles/          # 语音字幕（发布包为 voices-001..003.json 紧凑分包，维护版为每角色 1 份 v2 JSON）
      stories/                  # 剧情 JSON（启动期仅读 story-index.json；发布包为 stories-001..009.json 按需分包，维护版为 character/ 与 main-and-event/）
```

> 缺少目录授权、找不到 `zh-CN/ui and others` 或读取词库失败时，应用会给出提示并自动回退到日文原版。

## 同步与更新记录

- **2026-12-28（v0.7.1，架构去重、组合式匹配、实机问题修复与引导员互动开关）**：同步 PC 版 **0.7.1**（架构去重与组合式匹配 1～4 批优化、72 条多行能力措辞与 `スキル発動率:` 统一、PC 实机验收修复——含任务完成弹窗动态名、活动维护倒计时、活动货币交换所、素材仓库剩余经验、探索结算与突袭恢复模板统一、庭院 5 款小游戏 34 项任务组合匹配——上下游模板口径对齐、`ミズウォルム` 统一音译为「米兹沃尔姆」及首页名次去冗余「第」字），并新增安卓端可选 PC 引导员互动开关（升级时请**覆盖安装新版 APK**，并**先移出旧 `Documents/locales/zh-CN` 再放入新版 `zh-CN` 与 `catalog-manifest.json`**）：
  - **运行时与打包同步**：同步 7 份共享前端脚本并合并 4 份安卓专有脚本（完整保留全部 7 处安卓 SP 专属适配，`bootstrap.js` 体积保持 **516.6 KiB**，< `1 MiB` 上限）；`web/build-catalog.js` 接入合并菜单 `menus.json`、`equipmentSeriesBases`（195 套装备四件套展开）、`entryGroups`、`leaderCard.conditionGroups` 与 `{ stripReview: true }`；`prepare.py` 在打包角色分包时自动剥离 `loginBonusEntries` / `loginBonusReview` 复核字段并移除已退役的 `story-meta/`；`src/LocaleFiles.java` 移除 `story-meta` 扫描、透传 `navigatorInteraction` 开关并升级 `CACHE_FORMAT_VERSION = 3`。
  - **可选 PC 端引导员互动（默认关闭）**：在 `config.json` 新增 `"navigatorInteraction": false` 实验开关；开启后可在骑士团/商店/交换所顶层页面通过点击、跨区划动或原地来回摩擦触发与 PC 端一致的引导员晃动动画、表情切换、中文气泡及专属语音（内置顶层场景防误触与滤镜异常自动回退）。
  - **词库精简成效**：发布态 `Documents-locales.zip` 总文件数由 94 份进一步降至 **72 份（70 份紧凑 JSON＋清单＋配置）**，其中非分包 JSON 由 70 份合并为 **52 份**，角色分包由 9 份（4.43 MB）压缩至 **5 份（2.51 MB，-43.4%）**，与 PC `build-release-locales.mjs` 产出 70/70 份 JSON 逐字节一致。
- **2026-12-28（v0.7.0，剧情 JSON 化按需分包＋12-28 同步）**：先同步 PC 端 2026-12-27/28 非剧情更新（受保护扭蛋页道具/角色浮窗、满血回合结束能力修订、相册与关卡剧情标题复用机制、花之记忆 2 条与鲸鱼艇任务全量 74 条相册标题及阅读条件），再完成 [FKG剧情JSON化与按需分包重构方案](../FKG插件更新计划汇总/FKG剧情JSON化与按需分包重构方案.md) 安卓端 AS1～AS3 改造（升级时请**覆盖安装新版 APK**，并**先移出旧 `Documents/locales/zh-CN` 再放入新版 `zh-CN` 与 `catalog-manifest.json`**）：
  - **前端同源化与维护词库迁移（AS1）**：引入与 PC 逐字节一致的 `web/src/shared/story-schema.js` 与 `web/src/hooks/story.js`（**正式取消安卓 `story.js` 平台分叉，安卓专有 JS 文件由 8 份减至 7 份**）；`web/adapter.js` 监听 `story-pack-request` 按需拉取 `__fkg_localization__/stories/<pack>`；`prepare.py` 注入 `story-schema.js` 至 `bootstrap.js`（502.1 KiB）并将维护版 `stories/` 自动打包为 **9 份紧凑剧情分包（`stories-001..009.json`，含 16 位双 SHA-256 指纹 `fp`）＋ 1 份数字索引 `story-index.json`**，与 PC `build-release-locales.mjs` 92/92 份 JSON 逐字节一致；镜像同步全部 30 份双语剧情（962 篇 / 1,068 路径，含联动《再度启程》后篇 5 话）并彻底移除 957 份旧 `.bin`、`story-paths.json` 与 `story-meta/speakers/`，`Documents-locales.zip` 总文件数由 1,055 骤降至 **94 份（-91.1%）**。
  - **Java 原生层极简改造（AS2）**：`LocaleFiles.java` 移除全部 `.bin` 扫描、`story-paths.json` 校验与 `story-meta/speakers/` 递归，启动期仅将 `stories/story-index.json` 嵌入 `catalog.json` 并将白名单分包元数据纳入 B3 缓存指纹（升级 `CACHE_FORMAT_VERSION = 2`，自动使旧 v1 缓存失效；`cache-meta.json` 由 302 KiB 骤降至 **< 1 KiB**，热启动保持 **2 次** SAF 文件打开，冷启动 0 剧情分包打开）；`GameLocalization.java` 移除 `.bin` 拦截与自定义响应头（官方日文 `.bin` 直连 CDN），改为拦截 `/__fkg_localization__/stories/<pack>.json` 按白名单流式返回 UTF-8 JSON（内置路径穿越 403 防护与未知分包 404 隔离，同时兼容发布分包与维护版目录）。
- **2026-12-27（v0.6.3，架构升级与启动性能优化）**：追平 PC 端 **0.6.3**（含 0.6.2 共享能力/模板、关键词归一化高亮修复与 v2 词库合并架构），并完成安卓启动链路三阶段深度优化（升级时请**覆盖安装新版 APK**，并**先移出旧 `Documents/locales/zh-CN` 再放入新版 `zh-CN` 与 `catalog-manifest.json`**）：
  - **运行时与统一词库解析（A1～A2）**：同步 7 份核心运行时模块并合并 `dialogs.js` / `scenes-knight.js`（完整保留全部 8 处安卓专有适配）；引入与 PC 共享的 `web/src/shared/locale-schema.js`，使 `web/build-catalog.js` 原生支持 v1 / v2 / 紧凑运行分包；仓库维护版 `Documents/locales/zh-CN/` 镜像同步至 PC 0.6.3（368 份 v2 角色 / 1,097 版本、25 份 v2 语音字幕 / 8,852 键、957 份剧情 BIN / 1,063 路径，共 1,436 份文件）。
  - **紧凑分包与按需跳过（B1）**：`prepare.py` 打包 `Documents-locales.zip` 时默认自动产出 **96 份紧凑 JSON**（9 角色包＋3 字幕包＋84 其他）＋`catalog-manifest.json`＋957 剧情 BIN（共 1,055 文件），并支持 `--locales-only` 与 `--prebuilt-locales`；`LocaleFiles.java` 在 `voiceSubtitles: false` 时跳过 `voice-subtitles/` 遍历与读取（`catalog.json` 载荷从 11.55 MiB 降至 9.39 MiB，关闭字幕时进一步降至 8.09 MiB）。
  - **SAF 与解析链路减负（B2）**：`LocaleFiles.list()` 同步读取 `COLUMN_SIZE` 与 `COLUMN_LAST_MODIFIED`，消除启动期对 957 个剧情 BIN 逐一 `openInputStream` 的瓶颈（启动期 SAF 文件打开次数由 1,054 降至 97）；新增零分配 RFC 8259 / UTF-8 字节校验器直接透传拼接词库 JSON，消除 Java 层对大 JSON 的 `JSONObject` 双重解析与二次序列化；`GameLocalization.MAX_SCRIPT_BYTES` 放宽至 1 MiB。
  - **应用内部缓存与手动清缓存（B3）**：在应用私有免备份目录落盘 `catalog.json` 与去重 `cache-meta.json`，以多维指纹（`tree` URI、`config.json` 与 `catalog-manifest.json` 哈希、全目录 `(路径, docId, 大小, 修改时间)`）与 SHA-256 完整性校验控制自动失效与损坏静默重建，热启动 SAF 打开次数进一步降至 **2 次**；桌面长按快捷方式「汉化目录」新增「清除词库缓存」入口，切目录或清授权自动清缓存。
- **2026-12-24**：同步 PC 本地更新并完成安卓 Java/Web 架构专有适配（升级时请务必先移出旧 `Documents/locales/zh-CN` 再放入新版，并覆盖安装新 APK）：
  - **Java 层适配**：`LocaleFiles.java` 支持递归扫描 `story-meta/speakers/**` 多级子目录，按 `story-paths.json` 执行与 PC `story-paths.js` 等价的路径校验与同源异名共享剧情路由；`GameLocalization.java` 按精确路径优先、未登记文件名回退拦截剧情，并对两个剧情目录统一返回 `X-FKG-Story-File: <本地文件名>` 响应头。
  - **Web 层适配**：`build-catalog.js` 切换为 `storySpeakerGroups` 协议，`story.js` 通过 `X-FKG-Story-File` 为角色剧情（含 44 份合并共享剧情）与主线/活动剧情统一启用文件级说话人映射；同步登录奖励气泡（`loginVoices` / `loginBonusVoiceRef`）、虫图鉴敌人回退、共享皮肤奖励台词与皮肤商店判定，并保留全部安卓 SP 排版与专有适配。
  - **词库同步**：外置 `zh-CN` 累计 **1,656** 份（931 份角色资料、531 份本地剧情 BIN + 32 组异名共享映射、12 份 `story-meta/speakers/**` 说话人表、110 份 / 6,999 条语音字幕），移除 44 份已合并重复剧情 BIN 与 2 份旧 `story-meta` 文件。
- **2026-12-21（v0.6.1）**：同步 PC 版 **0.6.1**（提交 `73b7def`，适配游戏 1.611.0 跨年温泉活动）：
  - 补齐「悠闲自在的跨年温泉」活动关卡、任务、道具、兑换券与礼包文本，清理失效圣诞任务条件，修订 17 份现有词库。
  - 新增 36 份角色资料（累计 **917** 份）、112 份角色剧情与 9 份跨年活动剧情（累计 **458** 份剧情译包）以及 42 份语音字幕文件（累计 105 份 / **6,631** 条语音字幕），外置 `zh-CN` 累计 **1,552** 份。
  - 本次无新增运行时 JS 代码改动，安卓全部 8 处专有适配保持不变。
- **2026-12-20（第二版）**：同步 PC 本地小更新（鲸鱼艇技能名 `whale` 标记、英文技能名支持 `・` 及 `text-templates.json` / `whale-cruiser.json` 词库），并补齐其余 3 处安卓（SP）专属排版修正：购买华灵石顶部有效期文字改按 SP 坐标 `(568, 58, 376, 24)` 定位以消除与「注意事項」按钮重叠，交换所顶部来源提示放宽至 SP 通栏宽度 `784px`，编队能力行宽度同步收敛至 SP `560px`。
- **2026-12-20（v0.6.0）**：同步 PC 版 **0.6.0**（提交 `807d7fa`），升级全套运行时与词库：
  - 同步 `build-catalog.js` 新增的 `itemDialogTemplates`、`templateArguments`、`contextualTemplates` 模板字段及 17 份运行时脚本，优化兑换/出售/精炼弹窗的模板化匹配、世界探索/礼包详情/装备预览道具识别、战斗技能名与弹窗原版渲染保护。
  - 同步精简并校对 800 份词库（792 份角色资料、5 份界面、装备/庭园/技能各 1 份，外置词库保持 1,352 份）。
  - 完整保留并适配全部 5 处安卓专有改动（`bootstrap.js` 排序回退、`layouter.js` 安卓 SP 专属排版边界同步接入 `nativeName` 标记与礼物箱 SP 主标题缩字、`menus.js` 排序筛选回退与礼物箱排序弹窗接入 `localizeCaption`、`story.js` 剧情响应头、`voice-subtitles.js` 首页字幕 `y = 402`）。
- **2026-12-18（v0.5.11）**：同步 PC 版 **0.5.11**（提交 `e4d2055`），新增 183 份角色资料（累计 881 份），补齐特殊效果并统一娜丽花译名（修订素材库、皮肤礼包、战斗状态、基础界面与小游戏活动 5 份词库，外置词库累计 1,352 份）；本次无运行时代码变动，安卓全部专有适配保持不变。
- **2026-12-17（v0.5.10 重发）**：同步 PC 提交 `fbb6310`，新增 75 份角色与皮肤资料（累计 698 份），修订图鉴标题、素材库、皮肤礼包、常驻关卡与团长卡 5 份词库（外置词库累计 1,169 份）；本次无运行时代码变动，安卓全部专有适配保持不变。
- **2026-12-16（第三版）**：根据游戏 SP 布局与 `Platform.isPCHTML5` 分支源码，统一修正安卓（SP）专属文字排版边界（覆盖交换所卡片标题与说明、编队技能名与技能说明、编队能力详情、角色进化确认、抽卡阵容与概率说明、强化确认提示、鲸鱼艇系列界面以及礼物箱 SP 主标题自动缩字）。
- **2026-12-16（第二版）**：同步 PC 提交 `19c40c3`，修正交换所兑换期限模板并补齐团长辅佐任命权详情（更新 `items/item-exchanges.json`、`ui and others/item-dialogs.json`）；本次无运行时代码变动。
- **2026-12-16（v0.5.10）**：同步 PC 版 **0.5.10**（提交 `4dc5db7`），修复战斗信息栏与状态弹窗中己方角色与敌人名称漏译，并将图鉴长语音字幕框最大高度上限提升至 `200px`（完整保留安卓新版首页字幕框 `y = 402` 位置及其他专有适配）。
- **2026-12-15（第二版）**：同步 PC 版长语音字幕排版优化（图鉴字幕框支持动态扩高、字号下探至 12px 及多行左对齐，完整保留安卓新版首页字幕框 `y = 402` 位置），并修订 18 份语音字幕与 7 份角色词库。
- **2026-12-15**：同步 PC 提交 `1f60c8d`，清理 `ui and others`（`interface.json`、`layout.json`、`locale-policies.json`）中的占位数值条目。
- **2026-12-14**：同步 PC 版 0.5.9 更新（含 12 月 14 日活动后篇与试看 CQ1、第七部最终任务、东莨菪引导员、商店及圣诞寄语）。新增 92 份角色词库（累计 623 份）、6 份主线/活动剧情（累计 337 份剧情）与圣诞寄语图鉴，修订 83 份词库与语音字幕（累计 4,138 条字幕）；为 `config.json` 补充中文开关注释。
- **2026-12-13（第二版）**：同步 PC 版 0.5.9 登录奖励语音与对话气球匹配逻辑，新增 95 份角色词库（累计 531 份）、25 份角色剧情（累计 331 份剧情）与 21 份语音字幕文件（累计 4,132 条字幕），修订 340 份现有词库。
- **2026-12-13**：同步 PC 提交 `d9e0354` 及后续修正，新增 259 份角色词库（累计 436 份），修正技能关键词说明高亮、角色资料侧栏、扭蛋阵容翻译与技能名位置。
- **2026-12-11**：同步 PC 提交 `7f60804` 及后续更新，新增 122 份角色词库与突袭首领词库，补齐登录奖励台词、引导员道具与界面译文。
- **2026-12-10**：同步 PC 提交 `4dfc02f`，切换为重整后的多目录外置词库结构并清理 3 份旧词库；新增支线剧情「冰霜的小荆棘」，同步道具、皮肤与圣诞任务修正；微调安卓新版首页语音字幕框纵向位置，避免遮挡活动横幅。
- **2026-12-08**：同步 PC 提交 `eb84261`，补齐圣诞活动前半、限时任务、图鉴素材与秘密花园译文。
- **2026-12-07**：同步 PC 提交 `819770c`，更新 61 份角色剧情修订、专属装备说明与界面显示；适配新版首页字幕框位置，并支持在 `config.json` 中分别设置字幕背景与文字不透明度。

## 构建与维护

### 仓库结构

- `src/`：Android 端 Java 代码（WebView 拦截、SAF 词库目录授权、外置资源与剧情读取）。
- `web/`：注入游戏 WebView 的前端运行时代码、字体（`web/fonts/`）与 `build-catalog.js` / `adapter.js` / `runtime-order.json`。
- `Documents/locales/`：与 PC 版一致的日常维护格式词库与默认 `config.json`（由 `prepare.py` 打包为紧凑分包版 `Documents-locales.zip`）。
- `prepare.py`、`package-apk.py`、`SignApk.java`、`build.ps1`：反编译、注入、紧凑词库分包（支持 `--locales-only` / `--prebuilt-locales`）、重打包、Dex 合并、对齐与 APK v2/v3 签名脚本。

### 从 PC 版同步时的维护要点

- `Documents/locales/zh-CN/` 应与 PC 仓库 `locales/zh-CN/`（维护版 v2＋双语剧情 `stories/`）保持逐文件一致；`Documents/locales/config.json` 为安卓独有配置，切勿被覆盖删除。
- `web/src/shared/locale-schema.js`、`web/src/shared/story-schema.js` 与 `web/src/hooks/story.js` 与 PC 仓库对应文件保持逐字节一致；`locale-schema.js` 与 `story-schema.js` 由 `prepare.py` 注入在 `build-catalog.js` 之前。
- `web/src/` 中以下 7 个文件包含安卓专有改动，从 PC 版同步代码时需保留对应适配：
  1. `web/src/core/bootstrap.js`（装备素材出售/合成排序键回退 + 可选 `navigatorInteraction` PC 引导员触屏互动开关）
  2. `web/src/hooks/dialogs.js`（购买华灵石顶部 `expiration_text` 的 SP 坐标定位）
  3. `web/src/hooks/layouter.js`（安卓 SP 专属文字边界覆盖与礼物箱 SP 主标题缩字）
  4. `web/src/hooks/menus.js`（手机端排序/筛选按钮与礼物箱排序弹窗适配）
  5. `web/src/hooks/scenes-knight.js`（编队能力行 `installPartyAbilityRows` 的 SP 宽度 `560` 及空安全判断）
  6. `web/src/hooks/scenes-workroom.js`（交换所顶部来源提示 `exchange_lineup_base.Text2` 的 SP 宽度 `784`）
  7. `web/src/hooks/voice-subtitles.js`（安卓新版首页字幕框 `revisedHome.y = 402`）
- 若 PC 端 `background.js` 中的 `buildCatalog` 或 `manifest.json` 脚本加载顺序有变更，需同步更新 `web/build-catalog.js` 与 `web/runtime-order.json`。
- 如仅更新外置词库包而无需重新编译 APK，可直接运行 `python prepare.py --locales-only <输出路径>/Documents-locales.zip` 生成紧凑分包压缩包；如希望在 `build.ps1` 中直接复用 PC 端 `tools/build-release-locales.mjs` 的产出目录，可附加 `-PrebuiltLocales <目录>` 参数。

### 自行构建 APK

构建环境需要：
- JDK 21
- Python 3.9 或更新版本
- Apktool 2.12.1（`apktool.jar`）
- Android API 35 `android.jar`
- AndroidX WebKit 1.12.1 AAR（`webkit.aar`）
- R8 的 D8 编译器（`d8.jar`）
- Google apksig（`apksig.jar`）

将上述工具统一放入某个工具目录后，设置签名密钥库密码环境变量 `FKG_SIGNING_PASSWORD` 并运行 `build.ps1`：

```powershell
$env:FKG_SIGNING_PASSWORD = '<your-keystore-password>'
.\build.ps1 `
    -OriginalApk '<path-to>\花騎士A-1.9.29.apk' `
    -SigningFile '<path-to>\signing.p12' `
    -ToolsPath '<path-to>\tools' `
    -WorkPath '<path-to>\build-work' `
    -OutputApkName '花騎士A-1.9.29-test.apk'
```

运行 `Get-Help .\build.ps1 -Detailed` 可查看全部可选参数（例如 `-OutputPath`、`-SigningAlias`）。构建完成后会在输出目录生成签名共存版 APK 以及配套的 `Documents-locales.zip`。

## 免责声明

- 本项目为面向玩家的非官方开源简体中文汉化移植项目，基于 [fkg-edge-localization](https://github.com/ARS1113/fkg-edge-localization) 适配至安卓端，与《FLOWER KNIGHT GIRL》开发及运营方（EXNOA / DMM GAMES 等）无任何关联，亦未获得官方授权或背书。
- 游戏内的所有角色、设定、美术、音频、剧本及相关商标与著作权均归原版权方所有。本仓库不包含原版游戏 APK 或受版权保护的游戏原始资源，仅包含社区整理的本地化词库、适配脚本、构建工具及遵循 SIL Open Font License（见 `web/fonts/OFL.txt`）分发的 Noto Sans SC 字体，严禁将本项目用于任何商业用途。
- 本项目仅在用户设备本地进行界面文本替换、语音字幕渲染与已收录剧情资源的本地加载，不修改游戏服务端数据，不涉及外挂、加速或自动化游玩功能。尽管如此，使用第三方修改或重打包客户端仍可能因游戏版本更新产生显示异常、闪退或潜在合规风险，请自行评估并承担使用后果。
- 本项目按「现状（AS IS）」提供，不对其完整性、准确性或持续可用性作任何明示或默示保证；对于因安装、使用或无法使用本项目而导致的任何直接或间接损失，维护者概不负责。如版权方认为本项目内容存在不当之处，请通过仓库渠道联系，我们将及时配合处理。
