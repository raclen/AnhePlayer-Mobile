# AnhePlayer

<img src="./assets/outertune.webp" height="88" alt="AnhePlayer 应用图标">

AnhePlayer 可以播放手机里的音乐、导入洛雪歌单、浏览免登录的排行榜，也能通过网易云推荐、酷狗专区或在线电台发现音乐。桌面端请看 [AnhePlayer Windows 版](https://github.com/raclen/AnhePlayer)。

## 下载与系统要求

- [下载最新正式版](https://github.com/raclen/AnhePlayer-Mobile/releases/latest)
- [全部版本](https://github.com/raclen/AnhePlayer-Mobile/releases)
- [GitHub Actions](https://github.com/raclen/AnhePlayer-Mobile/actions)

具体的版本号与更新内容以 [Releases 页面](https://github.com/raclen/AnhePlayer-Mobile/releases/latest) 和 [CHANGELOG.md](./CHANGELOG.md) 为准；安装后也可以在应用内 **关于** 页查看当前版本。

支持 **Android 7.0（API 24）及以上**。正式发布仅提供两份 core APK，请按设备架构安装：

| 架构 | 适用设备 |
| --- | --- |
| `arm64-v8a` | 64 位 ARM 设备 |
| `armeabi-v7a` | 32 位 ARM 设备 |

不提供 universal、x86 或 full 正式包。新版本的 APK 会在发布工作流构建完成后上传到 Release 页面。

## 界面预览

界面截图更新于 **2026-12-14**。点击图片可查看原图；截图仅供界面参考，当前功能与交互以实际安装版本为准。

<table>
  <tbody>
    <tr>
      <td align="center"><a href="./assets/player.jpg"><img src="./assets/player.jpg" width="100%" alt="沉浸式播放器：Nachdi Phira 封面背景、歌词与底部播放控制"></a><br><strong>沉浸式播放器</strong><br>封面背景、歌词与播放控制</td>
      <td align="center"><a href="./assets/radio.jpg"><img src="./assets/radio.jpg" width="100%" alt="在线电台：最近播放、网络电台卡片与分类"></a><br><strong>在线电台</strong><br>最近播放、网络电台与分类</td>
    </tr>
    <tr>
      <td align="center"><a href="./assets/rankings.jpg"><img src="./assets/rankings.jpg" width="100%" alt="排行榜：酷狗、网易云音乐、QQ 音乐与酷我平台标签"></a><br><strong>排行榜</strong><br>酷狗、网易云音乐、QQ 音乐与酷我</td>
      <td align="center"><a href="./assets/extensions.jpg"><img src="./assets/extensions.jpg" width="100%" alt="扩展功能：平台专区设置与电台侧栏入口显隐"></a><br><strong>扩展功能</strong><br>平台专区与电台侧栏显隐设置</td>
    </tr>
  </tbody>
</table>

## 当前功能

### 从哪里找音乐？

| 入口 | 能做什么 | 播放需要什么 |
| --- | --- | --- |
| 本地音乐 | 按文件夹浏览 MP3、FLAC、OGG、WMA 等音乐；搜索歌名、歌手或专辑。重新扫描会从曲库移除失效条目，不删除磁盘文件。 | 手机里可读取的音频文件；不需要账号或音源脚本。WMA 首次播放会转成 PCM WAV 缓存。 |
| 搜索 | 本地匹配优先；在线一次查一个平台。酷狗、网易云、QQ 音乐和酷我可搜歌曲或歌单并翻页，汽水仅提供首屏歌曲。 | 搜索不需要脚本；播放或下载在线歌曲需要支持该平台的洛雪音源。 |
| 排行榜／热门歌单 | 从抽屉「在线」进入，不登录就能切换酷狗、网易云、QQ 音乐；热门歌单可按标签或「全部分类」筛选。 | 使用洛雪音源，不需要登录酷狗概念版账号。 |
| 网易云推荐 | 扫码、官方移动网页登录或手动输入 Cookie 后，查看当前账号的私人雷达、每日推荐和自己创建或收藏的歌单。 | 播放需支持网易云的洛雪音源，不会因账号登录解锁会员音频。 |
| QQ 音乐 | 入口默认隐藏。开启后，可用 QQ「扫一扫」扫描，也可截图后尝试从 QQ 相册识别。扫码确认后按提示在官方页面完成授权；受限时可切换微信扫码或 QQ 音乐官方网页登录。专区只读取该账号的「猜你喜欢」与「我的歌单」。 | 登录只读取当前账号资料和歌单；播放需支持 QQ 音乐的洛雪音源。 |
| 酷狗专区 | 在 **设置 → 扩展功能 → 酷狗账号** 扫码或短信登录后，可搜索、看推荐歌单与合集，以及当前账号创建、收藏和默认歌单，也可选择自动领取官方当日可领的畅听 VIP。概念版 VIP 的广告升级需在官方客户端完成，本应用不代做广告任务。 | 专区用概念版账号直接播放，可选择标准、高品质或无损音质，实际仍受账号权益限制；可另选「使用洛雪下载」，需支持酷狗的洛雪音源。概念版本身不下载、导出或永久缓存。 |
| 汽水音乐 | 在 **设置 → 扩展功能** 开启汽水专区后，可用抖音 App 扫码（按页面提示同意「汽水音乐车载版」授权）或手机号验证码登录，查看账号资料和创建、收藏的歌单。 | 登录只读取账号目录，不解锁会员音频；播放或下载仍需支持汽水的洛雪音源。 |
| 电台 | 浏览国内广播，按地区、分类或台名进入列表；首页显示最近播放和内置网络台的前四项，点「全部」查看本机名单，顶部星标打开收藏。 | 网络台名单无需联网，收听仍连接直播源；其他国内广播目录免登录。进入列表或返回电台首页不中断播放，点击首页左上角退出即停止电台。 |

### 播放与个性化

- **播放音质：** 设置首页可选择洛雪播放音质与酷狗概念版播放音质；洛雪音源页和酷狗账号页也提供对应入口，复用同一份配置。洛雪支持 128k、320k、FLAC、Hi-Res，概念版支持 128k、320k、FLAC，默认仍为 128k；实际音质取决于歌曲、音源支持与官方账号权益，不会通过选项解锁权限。新偏好用于后续在线播放取流，不转换已有缓存或下载；下载音质改为按单曲在发起下载时选择。
- **启动首页：** 在 **设置 → 播放与界面 → 启动首页** 从可见入口中选择，本地音乐为默认。下次全新打开时生效，从后台返回不跳页。已隐藏的入口不能选；如果隐藏了原先选好的首页，下次启动会打开本地音乐。
- **扩展功能：** 在 **设置 → 扩展功能** 管理酷狗账号，并单独显示或隐藏网易云推荐、酷狗专区、QQ 音乐、汽水音乐和电台。QQ 音乐与汽水音乐默认关闭；隐藏入口不会退出账号或清除数据。汽水专区开启后可用抖音 App 扫码、手机号验证码登录，查看账号资料与创建、收藏的歌单；登录不解锁会员音频。
- **播放器：** 支持后台播放与媒体通知、多队列与重启恢复、Android Auto、均衡器、速度和音调调整。Material 3 界面可切换浅色／深色主题。优先读取本地音乐内嵌封面与歌词；没有内嵌歌词时，再按设置查找同目录或在线歌词，支持 LRC、TTML 等格式。
- **蓝牙歌词：** 在 **设置 → 播放与界面 → 蓝牙歌词** 开启后，连接车载蓝牙时把当前歌词随媒体元数据推送到车机屏幕，可选显示在歌名栏或歌手栏、仅连接蓝牙音频时开启、单行显示原文 / 译文；暂停或无时间轴歌词时自动恢复原歌名，需车机支持蓝牙 AVRCP 曲目信息显示。
- **本地 WMA：** 支持未加密的 WMA Standard、Pro 和 Lossless。系统未索引时，可在设置里添加文件所在的本机扫描目录（不新增权限）。首次播放在应用内生成 PCM WAV 缓存（最多 512 MiB），不会修改原文件或改变歌曲 ID，也不会清理正在读取的缓存。DRM、损坏或超限文件会提示原因。
- **电台偏好：** 地区从电台首页选择，不需要定位权限。**设置 → 电台设置** 保留后台播放和自动重连选项；地区与分类不筛掉收藏。旧收藏保留，新国内电台收藏仅保存在本机，不混入桌面端的旧电台同步格式。
- **更新与诊断：** 在 **关于** 页检查更新，按设备架构后台下载 APK，校验包名、版本、签名及可用的 SHA-256 后交给系统安装器。在 **设置 → 日志与错误排查** 可查看或复制崩溃记录和最近 20 条运行日志。

## 导入洛雪音源

搜索可以先使用；通过洛雪来源播放或下载歌曲前，需要导入可用的 JS 音源脚本。网易云推荐歌曲也使用该解析路径，酷狗概念版账号直连播放不需要洛雪脚本。

1. 进入 **设置 → 洛雪音源**。
2. 选择 **导入本地音源脚本**，打开 `.js` 文件；或选择 **从在线链接导入**，填写指向 `.js` 文件的 HTTP(S) 链接。
3. 可导入多个脚本。新导入的脚本会成为当前音源，原有脚本仍保留；要换回旧音源，在「已导入音源」列表点它旁边的 **切换**，不用重新导入。当脚本上报更新提示时会展示更新弹窗，支持复制下载链接或选择新版 `.js` 脚本原位替换；列表右侧也支持直接替换对应音源。
4. 设置 **默认音质**（播放）：128k、320k、FLAC 或 Hi-Res（FLAC 24bit）。播放时会按歌曲支持的音质降级，不改变下载音质。

应用不内置默认音源；导入的脚本保存在本机，在线链接导入的单个脚本上限为 2 MiB。实际支持的平台与音质取决于脚本和歌曲，详见 [音源帮助](https://anhe-player.loc.cc/sources/)。

## 搜索、播放与下载

1. 点击搜索后输入框自动获得焦点，可输入歌名、歌手或专辑。搜索页支持在线／本地模式，并记忆模式选择。
2. 在线结果页默认选择酷我，可切换酷狗、网易云、QQ 音乐、酷我或汽水；本地匹配结果始终排在在线结果之前。
3. 用「歌曲／歌单」切换结果类型。支持分页的搜索结果、在线歌单与榜单详情、热门歌单和酷狗专区列表，都可在滚动接近末尾时加载下一页；仍可手动点「加载更多」，失败时点「重试」。
4. 点歌时，队列只包含当时已加载的结果。继续浏览和翻页不会把新结果插入正在播放的队列。想听整张榜单或公开歌单，点页头的 **播放全部**，应用会先补齐剩余分页再开始播放；酷狗合集页对应的是 **播放完整合集**。

在歌曲菜单或播放器中点歌手、专辑：本地歌曲打开曲库详情，在线歌曲则回到原平台按名称搜索，搜索结果不一定是完整专辑。恢复播放队列也不等于缓存了在线音频。

在 **设置 → 存储** 选择下载文件夹后，从歌曲菜单或播放器菜单点 **下载**，每次只下载当前这首歌。若歌曲提供明确可选音质（如酷我、QQ 音质大小或导入歌单），点击下载会弹出「选择下载音质」弹窗供单曲选择，按所选音质保存（128k/320k 为 `.mp3`，FLAC/Hi-Res 为 `.flac`）；若无法确定可选音质则直接下载，完成后在底部提示实际保存的音质。不支持歌单、专辑或多选批量下载；酷狗概念版账号直连仍不提供下载或导出，专区可通过下面的显式洛雪入口下载。

酷狗专区歌曲可在单曲菜单或播放器菜单中明确选择 **使用洛雪下载**：应用以同一酷狗 hash 创建独立的洛雪下载条目，不向音源脚本传酷狗账号凭据或账号播放地址。下载成功后从 **下载** 页播放离线文件；专区仍走账号直连，不会因为下载而更换当前队列、喜欢或歌单里的歌曲。来源不支持、歌曲标识不一致或下载失败时会提示原因，不按歌名换成另一首歌。

专区首页的 **我的歌单 → 查看全部** 只显示当前账号的创建、收藏及默认歌单，与公共推荐和本地歌单分开。支持分页及显式播放完整歌单；本轮只读取账号歌单，不提供云端新建、删除或编辑。退出、登录失效或换号后旧歌单详情立即失效，接口拒绝不会改用公共目录冒充本人数据。

QQ 搜索优先使用签名接口，失败再回退同平台旧接口；各平台歌曲搜索采用短期内存缓存。搜索元数据与洛雪播放地址解析保持分离，切换音源脚本不会自动替换搜索接口。

**设置 → 播放与界面 → 播放失败自动换源** 默认开启。关闭后不再自动换平台或换音源，仍保留断网恢复、失效直链同源重试和手动切换音源。

开启时，普通在线歌曲播放失败后会先按歌名、歌手、版本和时长严格匹配当前音源支持的其他平台。平台耗尽或该音源的 30 秒预算用尽后，按列表顺序尝试其他已导入音源。整轮自动恢复最多 90 秒，包含初始化、搜索、取流与起播等待。备用音源真正起播后会保存为默认音源，后续请求使用它，但不会中断在途下载。播放详情页右下角 **三点菜单 → 播放日志** 可查看音源、平台和脱敏失败记录。备用播放不改变原曲的收藏、歌单和队列身份，不写入原曲磁盘缓存。本地、已下载歌曲、酷狗概念版和电台不参与自动换平台或换源。

原平台和备用平台均无法播放时，仍按原设置暂停或跳过，并显示简洁弹框：**知道了** 只关闭当前提示，**今日关闭** 关闭当天同类弹框，次日恢复；音源问题可点击 **音源帮助** 查看说明。

## 导入歌单

从 **歌单列表 → 菜单 → 导入歌单** 进入，根据手里的内容任选一种方式：

- **洛雪文件**：点「选择洛雪歌单文件」，打开 `.lxmc` 或 `.json`。若文件含多个歌单，先选择要导入的歌单。导入不需要音源或平台账号，播放其中的在线歌曲才需要支持对应平台的音源。
- **平台链接**：粘贴网易云、QQ 音乐、酷狗或酷我的分享链接、短链或分享文本；只输入歌单 ID 时，先手动选平台。

预览歌曲后，选择新建本地歌单或加入已有可编辑歌单，点「确认导入」。洛雪文件重复导入同一目标时会跳过已有歌曲。

洛雪文件须为**导出的歌单**，不是设置或完整备份。支持的在线曲目会保留原顺序和各自的平台；重复、无效或不支持的条目会跳过。解压后内容超过 8 MiB 时，请在洛雪中分歌单导出。导入不会下载音频或同步回平台账号。

如果是本地 **M3U** 文件，在同一歌单列表菜单选择独立的「导入播放列表（m3u）」，不要在洛雪文件选择器中打开。单个歌单的详情页和操作菜单没有导入入口。

## 架构说明

UI 与播放队列统一使用 `MediaMetadata`。平台信息放入 `source`、`sourceId` 和 `sourceData`，随歌曲持久化，由统一来源边界决定解析与下载能力。

- [LxSearchClient.kt](app/src/main/java/com/dd3boh/outertune/source/lx/LxSearchClient.kt)：五个平台的搜索元数据适配。
- [SourceResolver.kt](app/src/main/java/com/dd3boh/outertune/source/SourceResolver.kt)：按来源选择洛雪或酷狗概念版的播放、歌词解析。
- [SourceCapabilities.kt](app/src/main/java/com/dd3boh/outertune/source/SourceCapabilities.kt)：统一判断来源能力，隔离概念版的下载限制。
- [LxSourceRuntime.kt](app/src/main/java/com/dd3boh/outertune/source/lx/LxSourceRuntime.kt)：QuickJS 运行时、洛雪 API 和 HTTP Bridge。
- [LxSourceInstaller.kt](app/src/main/java/com/dd3boh/outertune/source/lx/LxSourceInstaller.kt)：本地／在线音源脚本导入与链接校验。
- [KugouConcept.kt](app/src/main/java/com/dd3boh/outertune/source/kugou/KugouConcept.kt)：酷狗概念版账号与独立取流。
- [NeteaseApi.kt](app/src/main/java/com/dd3boh/outertune/source/netease/NeteaseApi.kt)：网易云登录、账号资料与推荐内容。
- [QishuiAccountApi.kt](app/src/main/java/com/dd3boh/outertune/source/qishui/QishuiAccountApi.kt)：汽水账号登录入口与账号资料、歌单读取；扫码协议在 [QishuiCarApi.kt](app/src/main/java/com/dd3boh/outertune/source/qishui/QishuiCarApi.kt) 与 [QishuiCarProtocol.kt](app/src/main/java/com/dd3boh/outertune/source/qishui/QishuiCarProtocol.kt)。
- [PlaylistImporter.kt](app/src/main/java/com/dd3boh/outertune/source/playlist/PlaylistImporter.kt)：在线歌单识别、解析与元数据导入。
- [LxPlaylistFile.kt](app/src/main/java/com/dd3boh/outertune/source/playlist/LxPlaylistFile.kt)：读取洛雪歌单文件，保留曲目顺序与逐曲平台信息。
- [user-api-preload.js](app/src/main/assets/script/user-api-preload.js)：洛雪移动版 API 兼容桥接，不是默认音源脚本。
- [updates](app/src/main/java/com/dd3boh/outertune/updates/)：正式版本检查、APK 下载与安装前校验。

## 构建

### 环境

- Windows 11（Git Bash / PowerShell）或 Linux
- JDK **21**
- Android SDK Platform **36**、Build Tools **36.0.0**
- Android NDK **29.0.13113456（r29-beta1）**、CMake **3.31.6**：完整 APK 构建所需的固定原生工具链

SDK 组件可通过 Android Studio 的 SDK Manager 或 `sdkmanager` 安装；安装固定 beta NDK 时需启用 beta 渠道。不要随意替换模块声明的工具链版本。

### 本地命令（Git Bash / Linux）

先将以下路径替换为本机的 JDK 与 Android SDK 安装位置：

```bash
export JAVA_HOME="PATH_TO_JDK_21"
```

```bash
export ANDROID_HOME="PATH_TO_ANDROID_SDK"
```

```bash
export ANDROID_SDK_ROOT="$ANDROID_HOME"
```

仅校验 core Kotlin 编译与非 UI 单测，不生成 APK：

```bash
./gradlew :app:compileCoreDebugKotlin :app:testCoreDebugUnitTest --no-daemon "-Dkotlin.incremental=false"
```

构建 core Debug 安装包：

```bash
./gradlew :app:assembleCoreDebug --no-daemon "-Dkotlin.incremental=false"
```

构建结束后停止 Gradle 守护进程：

```bash
./gradlew --stop
```

PowerShell 下设置同名环境变量，并使用 `./gradlew.bat` 执行对应任务。生成的 Debug APK 位于 `app/build/outputs/apk/core/debug/`，包名为 `com.dd3boh.outertune.debug`，可与正式包并存。

### 正式包与 CI

- 正式包使用 `:app:assembleCoreRelease`，输出目录为 `app/build/outputs/apk/core/release/`。
- 本地构建正式包必须提供有效的 `keystore.properties` 与对应签名文件；缺少正式签名配置时构建会失败。升级包必须沿用既有签名，不要提交私钥或密码。
- `main` 的自动 push 只执行 core Kotlin 编译与非 UI 单测，不生成 Debug APK。
- PR、canary 与手动触发保留 Debug 构建流程。
- 推送 `v*` tag 会触发正式构建，并根据 [CHANGELOG.md](./CHANGELOG.md) 的对应版本段落发布 GitHub Release。

### 共用 WMA 原生组件

`wma/` 是薄 JNI 模块，静态链接仓库根目录 `native/wma/` 的共用 C 组件（FFmpeg 8.1.4，只启用 ASF/WMA 解码与 FLAC/WAV 输出）。打包前需先构建对应 ABI 的静态库：

```bash
bash native/wma/build.sh android-arm64-v8a
bash native/wma/build.sh android-armeabi-v7a
```

未配置 `native/wma/.build` 时 `:wma` 的 CMake 会直接报错提示命令。`bash native/wma/build.sh source` 生成对应 FFmpeg 源码归档，正式/预发布会随 Release 一并上传。

## 项目状态

YouTube/InnerTube 登录、浏览、推荐、同步、队列、播放解析及构建模块均已移除，构建不再包含 `:innertube`。新增在线能力通过统一来源边界接入，不将平台专属类型传播到 UI 和播放队列。

在线搜索结果不代表歌曲一定可播放；实际播放仍取决于用户音源、网络、平台版权及账号权益。开发与发布约束见 [PROJECT_RULES.md](./PROJECT_RULES.md)。

## 目录结构

```text
app/src/main/java/com/dd3boh/outertune/
  source/             统一来源解析与能力边界
    lx/               多平台搜索与洛雪脚本运行时
    kugou/            酷狗概念版账号与直连播放
    netease/          网易云账号与推荐接口
    playlist/         平台链接与洛雪歌单文件导入
  playback/           播放服务、队列和 Media3 接入
  radio/              在线电台与独立播放管理
  updates/            正式版本检查、下载与安装校验
  ui/screens/         Compose 页面
  db/                 Room 数据库和队列持久化
app/src/main/assets/script/
  user-api-preload.js  洛雪 API 兼容桥接
wma/                   WMA 薄 JNI 与 CMake（消费 native/wma 产物）
native/wma/            共用 WMA C 组件与构建脚本（主代理维护）
media/                本地 Media3 定制模块
```

## 许可证与致谢

本项目沿用原 OuterTune/InnerTune 代码的 GPL-3.0 许可证。具体版权和第三方依赖请查看应用内开源许可页面及各模块源码头部声明。

本地 WMA 解码使用共用 C 组件静态链接的 FFmpeg 8.1.4（LGPL-3.0-or-later，未启用 GPL 或 nonfree 组件）。完整声明与许可证文本随 APK 放在 `assets/licenses/anhe-wma-*`，对应源码归档随 Release 提供（`anhe-wma-source-ffmpeg-8.1.4.tar.xz`）。

- [OuterTune](https://github.com/OuterTune/OuterTune)
- [InnerTune](https://github.com/z-huang/InnerTune)
- [洛雪音乐 API 规范](https://github.com/lyswhut/lx-music-desktop)
