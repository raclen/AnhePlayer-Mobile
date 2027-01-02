# AnhePlayer

<img src="./assets/outertune.webp" height="88" alt="AnhePlayer 应用图标">

AnhePlayer 可以播放手机里的音乐、导入洛雪歌单、浏览免登录的排行榜，也能通过统一搜索、网易云推荐、QQ 音乐、汽水音乐、酷狗专区、Subsonic 兼容音乐服务器或在线电台发现音乐。桌面端请看 [AnhePlayer Windows 版](https://github.com/raclen/AnhePlayer)。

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
| 搜索 | 本地匹配始终置顶；一次查一个平台，平台栏默认停在酷狗，可切换酷狗、网易云、QQ 音乐、酷我、汽水以及已配置的音乐服务器（排在公开平台之后）。类型分「歌曲｜歌单｜歌手｜收藏」：公开平台与音乐服务器都能搜歌曲和歌手，酷狗、网易云、QQ 音乐、酷我及音乐服务器可搜歌单并翻页，收藏搜索仅音乐服务器支持；汽水歌曲只提供首屏，暂不支持歌单搜索。 | 搜索不需要脚本；播放或下载公开平台歌曲需要支持该平台的洛雪音源，音乐服务器歌曲由服务器账号直连播放。 |
| 排行榜／热门歌单 | 从抽屉「在线」进入，不登录就能切换酷狗、网易云、QQ 音乐、酷我；热门歌单可按标签或「全部分类」筛选。 | 使用洛雪音源，不需要登录酷狗概念版账号。 |
| 网易云推荐 | 扫码、官方移动网页登录或手动输入 Cookie 后，查看当前账号的私人雷达、每日推荐和自己创建或收藏的歌单。 | 播放需支持网易云的洛雪音源，不会因账号登录解锁会员音频。 |
| QQ 音乐 | 入口默认隐藏。开启后，可用 QQ「扫一扫」扫描，也可截图后尝试从 QQ 相册识别。扫码确认后按提示在官方页面完成授权；受限时可切换微信扫码或 QQ 音乐官方网页登录。专区只读取该账号的「猜你喜欢」与「我的歌单」。 | 登录只读取当前账号资料和歌单；播放需支持 QQ 音乐的洛雪音源。 |
| 酷狗专区 | 在 **设置 → 扩展功能 → 酷狗账号** 扫码或短信登录后，可搜索、看推荐歌单与合集，以及当前账号创建、收藏和默认歌单，也可选择自动领取官方当日可领的畅听 VIP。概念版 VIP 的广告升级需在官方客户端完成，本应用不代做广告任务。 | 专区用概念版账号直接播放，可选择标准、高品质或无损音质，实际仍受账号权益限制；高音质明确为试听或实测时长明显短于歌曲目录时会尝试标准音质；标准音质仍不完整时明确提示，不把未知权限直接当作没有会员。可另选「使用洛雪下载」，需支持酷狗的洛雪音源。概念版本身不下载、导出或永久缓存。 |
| 汽水音乐 | 在 **设置 → 扩展功能** 开启汽水专区后，可用抖音 App 扫码（按页面提示同意「汽水音乐车载版」授权）或手机号验证码登录，查看账号资料和创建、收藏的歌单。 | 登录只读取账号目录，不解锁会员音频；播放或下载仍需支持汽水的洛雪音源。 |
| 音乐服务器 | 在 **设置 → 内容与下载 → 管理音乐服务器** 添加 Navidrome、Airsonic 或其他 Subsonic 兼容服务器，可保存多台，认证方式支持「用户名 + 密码」或「API key」，需先测试连接通过才能保存。添加后每台服务器以自己的名称出现在统一搜索的平台栏，可按歌曲、歌单、歌手与服务器收藏搜索，歌单与歌手结果可进入详情页。 | 播放、歌词与封面直接连接服务器，不需要洛雪音源；已下载副本优先离线播放，单曲可下载服务器原始音频（能力由服务器账号权限决定）。服务器歌曲不参与自动换平台或换源；连接凭据在本机加密保存，不进入系统备份。 |
| 电台 | 在 **设置 → 电台设置 → 电台目录** 选择「国内精选」或「全球电台」。国内精选可浏览国内广播与内置网络台，按地区、分类或台名进入列表；全球电台可按国家和地区、流派分类或台名搜索进入列表。电台首页展示最近播放，顶部星标打开收藏。 | 网络台名单无需联网，收听仍连接直播源；其他电台目录免登录。进入列表或返回电台首页不中断播放，点击首页左上角退出即停止电台。 |

### 播放与个性化

- **播放音质：** 设置首页可选择洛雪播放音质与酷狗概念版播放音质；洛雪音源页和酷狗账号页也提供对应入口，复用同一份配置。洛雪支持 128k、320k、FLAC、Hi-Res，默认 320k；概念版支持 128k、320k、FLAC，默认 128k。实际音质取决于歌曲、音源支持与官方账号权益，不会通过选项解锁权限；概念版高音质明确为试听或实测时长明显短于目录时会尝试标准音质；标准音质仍不完整时明确提示。洛雪新偏好用于后续取流；修改概念版音质会从头重载当前歌曲并保持暂停状态，无需重启，不转换已有下载；下载音质独立设置，单曲手选优先。
- **启动首页：** 在 **设置 → 播放与界面 → 启动首页** 从可见入口中选择，本地音乐为默认。下次全新打开时生效，从后台返回不跳页。已隐藏的入口不能选；如果隐藏了原先选好的首页，下次启动会打开本地音乐。同页的 **启动时自动续播** 可在打开应用时自动恢复并播放上次的队列与进度，默认关闭。
- **扩展功能：** 在 **设置 → 扩展功能** 管理酷狗账号，并单独显示或隐藏网易云推荐、酷狗专区、QQ 音乐、汽水音乐和电台。QQ 音乐与汽水音乐默认关闭；隐藏入口不会退出账号或清除数据。汽水专区开启后可用抖音 App 扫码、手机号验证码登录，查看账号资料与创建、收藏的歌单；登录不解锁会员音频。
- **播放器：** 支持后台播放与媒体通知、多队列与重启恢复、Android Auto、均衡器、速度和音调调整、睡眠定时器（按 15／30／45／60 分钟档位、自定义分钟或播完当前歌曲后暂停）与淡入淡出。Material 3 界面可切换浅色／深色主题。优先读取本地音乐内嵌封面与歌词；没有内嵌歌词时，再自动查找同目录或在线歌词，支持 LRC、TTML 等格式。
- **播放队列：** 队列面板支持拖动排序，包括冷启动从快照恢复出来的队列；重复歌曲按独立条目拖动与移除。长按歌曲文字可进入多选，批量移除或加入歌单、其他队列（多选时禁用拖动排序）。删除、重排、追加和普通切歌不会打断当前浏览位置，首次打开或切换队列时才定位当前曲目。
- **歌曲详情：** 歌曲菜单或播放器菜单的 **详情** 展示当前实际音频的 MIME 类型、编码、比特率、采样率、采样深度、文件大小（只采用可信的完整资源长度）与播放次数，在线歌曲另显示响度；本地与已下载歌曲读取实际文件，未知或不可用字段显示「未知」，不沿用旧在线缓存或 WMA 转码后的 PCM 信息。
- **自定义背景：** 在 **设置 → 播放与界面 → 外观 → 播放器** 把「播放器背景样式」设为「自定义图片」，可从相册上传图片（自动缩放并压缩到 2 MB 以内），用滑块调节 20%–80% 的背景透明度，或清除恢复主题背景。同一张图片也会透出为列表、搜索与设置页等主导航内容背景，并叠加主题色遮罩保证文字可读；未选择或图片失效时回退主题背景。
- **音乐标签编辑：** 播放本地歌曲时可在播放器菜单打开 **音乐标签编辑**，修改标题、艺术家、专辑、年份、音轨号、碟号、风格、专辑艺术家与作曲，替换或移除内嵌封面、编辑内嵌歌词（LRC），并可从公开音乐标签来源检索匹配标签与高清封面；保存经 TagLib 写入暂存副本后再原子替换，支持撤销、恢复修改前状态与从文件重读。
- **预加载下一首：** 在线歌曲播放时会提前预热下一首歌词并准备音频：洛雪歌曲整首预取（以 512 KB 分片写入播放器磁盘缓存，上限 120 MB，需开启缓存），酷狗概念版只预热内存取流结果，音乐服务器整首写入独立临时文件（切走或停止即删除）。单曲循环跳过预加载；本地歌曲、已下载副本和电台不参与；暂停、切歌、切电台或退出服务会取消或重排。
- **备份与同步：** 在 **设置 → 内容与下载 → 备份与同步** 配置 WebDAV 地址（仅支持 HTTPS）、账号与密码（密码由系统 Keystore 加密保存），可分别开关歌曲歌单、国内与网络电台收藏、收藏的在线歌单和洛雪音源同步；洛雪音源默认关闭，开启前会提示脚本将原文上传。开启 **WebDAV 自动同步** 后会在启动、回到前台及同步内容变化时合并两端；**立即备份到 WebDAV** 为并集上传，不删除远端条目；**从 WebDAV 恢复** 支持追加或覆盖。平台登录态、账号歌单、音乐服务器凭据、当前音源与音质设置不会上传。
- **蓝牙歌词：** 在 **设置 → 播放与界面 → 蓝牙歌词** 开启后，连接车载蓝牙时把当前歌词随媒体元数据推送到车机屏幕，可选显示在歌名栏或歌手栏、仅连接蓝牙音频时开启、单行显示原文 / 译文；暂停或无时间轴歌词时自动恢复原歌名，需车机支持蓝牙 AVRCP 曲目信息显示。
- **本地 WMA：** 支持未加密的 WMA Standard、Pro 和 Lossless。系统未索引时，可在设置里添加文件所在的本机扫描目录（不新增权限）。首次播放在应用内生成 PCM WAV 缓存（最多 512 MiB），不会修改原文件或改变歌曲 ID，也不会清理正在读取的缓存。DRM、损坏或超限文件会提示原因。
- **电台偏好：** **设置 → 电台设置** 可切换「电台目录」（国内精选 / 全球电台），保留后台保活、自动重连与清理最近任务时保持播放等选项；全球电台还可设置国家和地区、语言与码率。地区与分类不筛掉收藏，选择地区不需要定位权限。国内与网络电台收藏、收听历史分开保存，WebDAV 只同步收藏的电台 ID 与展示信息，不写入歌曲歌单格式，也不保存直播地址。
- **更新与诊断：** 在 **关于** 页检查更新，按设备架构后台下载 APK，校验包名、版本、签名及可用的 SHA-256 后交给系统安装器。在 **设置 → 日志与错误排查** 可查看或复制崩溃记录和最近 20 条运行日志。

## 导入洛雪音源

搜索可以先使用；通过洛雪来源播放或下载歌曲前，需要导入可用的 JS 音源脚本。网易云推荐歌曲也使用该解析路径，酷狗概念版账号直连播放和音乐服务器直连都不需要洛雪脚本。

1. 进入 **设置 → 洛雪音源**。
2. 选择 **导入本地音源脚本**，打开 `.js` 文件；或选择 **从在线链接导入**，填写指向 `.js` 文件的 HTTP(S) 链接。
3. 可导入多个脚本。新导入的脚本会成为当前音源，原有脚本仍保留；要换回旧音源，在「已导入音源」列表点它旁边的 **切换**，不用重新导入。音源更新提示只在洛雪音源页面检查：当脚本上报更新提示时会展示更新弹窗，支持复制下载链接或选择新版 `.js` 脚本原位替换；列表右侧也支持直接替换对应音源。
4. 设置 **默认音质**（播放）：128k、320k、FLAC 或 Hi-Res（FLAC 24bit）。播放时会按歌曲支持的音质降级，不改变下载音质。

应用不内置默认音源；导入的脚本保存在本机，在线链接导入的单个脚本上限为 2 MiB。实际支持的平台与音质取决于脚本和歌曲，详见 [音源帮助](https://anhe-player.loc.cc/sources/)。

## 搜索、播放与下载

1. 点击搜索后输入框自动获得焦点，可输入歌名、歌手或专辑；输入页会列出最近搜索，支持单条删除或清空。搜索页与结果页顶部共用平台栏与搜索类型选择。
2. 平台栏默认停在第一个公开平台（酷狗），可横向切换酷狗、网易云、QQ 音乐、酷我、汽水，以及已配置的音乐服务器（排在公开平台之后，按服务器名称单独成项）。本地匹配结果始终排在在线结果之前。
3. 用「歌曲｜歌单｜歌手｜收藏」切换结果类型；当前平台不支持的搜索类型会置灰并禁用（例如汽水的歌单、公开平台的收藏）。支持翻页的搜索结果、在线歌单与榜单详情、热门歌单、酷狗专区列表和音乐服务器搜索，都可在滚动接近末尾时加载下一页；仍可手动点「加载更多」，失败时点「重试」。汽水歌曲只返回首屏 15 首。歌手结果可进入在线歌手曲目页；「收藏」搜索仅对音乐服务器开放，按歌名或歌手过滤服务器收藏。
4. 在统一搜索（本地与在线）、酷狗专区搜索和音乐服务器搜索里点歌，会把这一首插播到当前队列并立即播放，不再用整页搜索结果替换当前队列；当前队列已有同一首歌时直接跳转并补全缺失封面，没有可用队列时新建单曲队列并保留原队列顺序与随机播放状态。榜单、在线歌单与歌手曲目页点歌仍以该列表当时已加载的歌曲建立队列，继续浏览和翻页不会把新结果插入正在播放的队列；榜单与在线歌单详情页点页头的 **播放全部** 会先补齐剩余分页再开始播放（歌手曲目页的 **播放全部** 只播放已加载的曲目），酷狗合集页对应的是 **全部播放**（读取完整个合集后才开始）。

在歌曲菜单或播放器中点歌手、专辑：本地歌曲打开曲库详情，在线歌曲则回到原平台按名称搜索，搜索结果不一定是完整专辑。恢复播放队列也不等于缓存了在线音频。

### 音乐服务器

在 **设置 → 内容与下载 → 管理音乐服务器** 添加、编辑或删除服务器：

- 支持 Navidrome、Airsonic 与其他 Subsonic 兼容服务器，可保存多台；填写名称、地址后选择「用户名 + 密码」或「API key」认证，「测试连接」通过后才能保存。连接信息在本机加密保存，并排除系统备份。
- 每台已配置的服务器会以自己的名称出现在统一搜索的平台栏中（排在酷狗、网易云、QQ 音乐、酷我、汽水之后；未配置时不显示占位项），点击后只搜索这一台服务器，支持歌曲、歌单、歌手与收藏四类搜索并各自分页；搜索结果按服务器、类型、关键词和页码做短时有界缓存（最久 5 分钟、最多 30 项），修改或删除服务器、变更服务器收藏后立即失效，失败与取消的请求不写入缓存。
- 服务器搜索优先请求 `search3`，空结果或旧版服务器会自动回退 `search2`；远端没有返回艺人时，会对服务器艺人列表做不区分大小写的子串匹配。歌词优先取带时间轴的 `main` 主轨歌词（OpenSubsonic 不可用时回退旧版歌词接口），封面按列表尺寸请求缩略图，请求失败后短时冷却，不反复重试。
- 服务器歌曲每次播放都按当前服务器配置直连取流，绕过通用在线播放缓存，已下载副本优先离线播放；每次打开都会校验来源身份与服务器配置，网页、JSON、XML 等非音频响应会在交给播放器前拒绝，明确的协议、账号或权限错误不会自动重试或换到其他平台。服务器歌曲不参与「播放失败自动换源」，也不写入洛雪磁盘缓存。
- 歌曲菜单或播放器菜单的 **下载** 会保存服务器上的原始音频文件，扩展名按服务器返回的格式（缺省 `.mp3`）；是否允许下载与服务器账号权限有关。删除服务器只移除本机配置，不会改动服务器上的音乐。

### 下载与加密音频

在 **设置 → 内容与下载 → 下载与存储** 选择下载文件夹后，从歌曲菜单或播放器菜单点 **下载**，每次只下载当前这首歌。在 **设置 → 播放与下载音质 → 下载音质** 选择默认档位（默认 320k）。歌曲提供明确可选档位时可单曲选择，音质未知时按下载偏好自动尝试。

自动下载设为 **320k** 时，原平台只有 128k、返回低档或无法提供该档地址，会先在当前洛雪音源支持的其他平台寻找同一版本的歌曲，找不到再按原平台的可用档位继续尝试。只更换本次下载的音频来源，不改变播放、收藏或歌单。实际音质以保存的文件为准。

不支持歌单、专辑或多选批量下载；酷狗概念版账号直连仍不提供下载或导出，专区可通过下面的显式洛雪入口下载。

酷狗专区歌曲可在单曲菜单或播放器菜单中明确选择 **使用洛雪下载**：应用以同一酷狗 hash 创建独立的洛雪下载条目，不向音源脚本传酷狗账号凭据或账号播放地址。下载成功后从 **下载** 页播放离线文件；专区仍走账号直连，不会因为下载而更换当前队列、喜欢或歌单里的歌曲。来源不支持、歌曲标识不一致或下载失败时会提示原因，不按歌名换成另一首歌。

部分洛雪音源会返回 QMC 加密音频（`musicUrl` 返回 `{ url, ekey }` 对象，或直链中携带 ekey）。在线播放会流式解密并支持按偏移拖动进度；下载时先在暂存区解密再写入下载目录，缺少密钥或解密失败按无效内容拒绝。密钥只保存在进程内存，不写入数据库、文件、备份或日志。

专区首页的 **我的歌单 → 查看全部** 只显示当前账号的创建、收藏及默认歌单，与公共推荐和本地歌单分开。支持分页及显式播放完整歌单；本轮只读取账号歌单，不提供云端新建、删除或编辑。退出、登录失效或换号后旧歌单详情立即失效，接口拒绝不会改用公共目录冒充本人数据。

QQ 搜索优先使用签名接口，失败再回退同平台旧接口；各平台歌曲搜索采用短期内存缓存。搜索元数据与洛雪播放地址解析保持分离，切换音源脚本不会自动替换搜索接口。

**设置 → 播放与界面 → 播放失败自动换源** 默认开启。关闭后不再自动换平台或换音源，仍保留断网恢复、失效直链同源重试和手动切换音源。

开启时，普通在线歌曲播放失败后会先按歌名、歌手、版本和时长严格匹配当前音源支持的其他平台。平台耗尽或该音源的 30 秒预算用尽后，按列表顺序尝试其他已导入音源。整轮自动恢复最多 90 秒，包含初始化、搜索、取流与起播等待。备用音源真正起播后会保存为默认音源，后续请求使用它，但不会中断在途下载。播放器三点菜单 → **播放日志** 可查看当前曲目的音源、平台尝试与脱敏失败记录。备用播放不改变原曲的收藏、歌单和队列身份，不写入原曲磁盘缓存。本地、已下载歌曲、酷狗概念版、音乐服务器和电台不参与自动换平台或换源。

原平台和备用平台均无法播放时，仍按原设置暂停或跳过，并显示简洁弹框：**知道了** 只关闭当前提示，**今日关闭** 关闭当天同类弹框，次日恢复；音源问题可点击 **音源帮助** 查看说明。

## 导入歌单

在 **歌单** 页顶部点 **导入歌单** 进入，根据手里的内容任选一种方式：

- **洛雪文件**：点「从洛雪歌单文件导入」，打开 `.lxmc` 或 `.json`。若文件含多个歌单，先选择要导入的歌单。导入不需要音源或平台账号，播放其中的在线歌曲才需要支持对应平台的音源。
- **平台链接**：粘贴网易云、QQ 音乐、酷狗或酷我的分享链接、短链或分享文本；只输入歌单 ID 时，先手动选平台。

预览歌曲后，选择新建本地歌单或加入已有可编辑歌单，点「确认导入」。洛雪文件重复导入同一目标时会跳过已有歌曲。

洛雪文件须为**导出的歌单**，不是设置或完整备份。支持的在线曲目会保留原顺序和各自的平台；重复、无效或不支持的条目会跳过。解压后内容超过 8 MiB 时，请在洛雪中分歌单导出。导入不会下载音频或同步回平台账号。

本地歌单和文件夹的菜单支持导出为 M3U 文件；应用不提供 M3U 导入。单个歌单的详情页和操作菜单没有导入入口。公开在线歌单（非榜单、非账号歌单、非音乐服务器歌单）可在详情页收藏，收藏列表显示在歌单页的「收藏的在线歌单」分区，并可随 WebDAV 同步。

## 架构说明

UI 与播放队列统一使用 `MediaMetadata`。平台信息放入 `source`、`sourceId` 和 `sourceData`，随歌曲持久化，由统一来源边界决定解析与下载能力；音乐服务器使用 `source=subsonic:<服务器ID>`，播放与下载都按当前服务器配置直连。

- [LxSearchClient.kt](app/src/main/java/com/dd3boh/outertune/source/lx/LxSearchClient.kt)：五个平台的搜索元数据适配；歌手、歌单与排行榜/热门歌单分别由 [LxArtistClient.kt](app/src/main/java/com/dd3boh/outertune/source/lx/LxArtistClient.kt)、[LxPlaylistClient.kt](app/src/main/java/com/dd3boh/outertune/source/lx/LxPlaylistClient.kt) 与 [LxDiscoverClient.kt](app/src/main/java/com/dd3boh/outertune/source/lx/LxDiscoverClient.kt) 提供。
- [SearchPlatform.kt](app/src/main/java/com/dd3boh/outertune/source/SearchPlatform.kt)：统一搜索平台定义（公开平台与已配置的音乐服务器）及各类搜索能力判断。
- [SourceResolver.kt](app/src/main/java/com/dd3boh/outertune/source/SourceResolver.kt)：按来源选择洛雪、酷狗概念版或音乐服务器的播放与歌词解析。
- [SourceCapabilities.kt](app/src/main/java/com/dd3boh/outertune/source/SourceCapabilities.kt)：统一判断来源能力，隔离概念版的下载限制并开放音乐服务器单曲下载。
- [LxSourceRuntime.kt](app/src/main/java/com/dd3boh/outertune/source/lx/LxSourceRuntime.kt)：QuickJS 运行时、洛雪 API 和 HTTP Bridge；接受 `{ url, ekey }` 等 QMC 加密音频信息，密钥仅保存在进程内存。
- [LxSourceInstaller.kt](app/src/main/java/com/dd3boh/outertune/source/lx/LxSourceInstaller.kt)：本地／在线音源脚本导入与链接校验。
- [KugouConcept.kt](app/src/main/java/com/dd3boh/outertune/source/kugou/KugouConcept.kt)：酷狗概念版账号与独立取流。
- [NeteaseApi.kt](app/src/main/java/com/dd3boh/outertune/source/netease/NeteaseApi.kt)：网易云登录、账号资料与推荐内容。
- [QishuiAccountApi.kt](app/src/main/java/com/dd3boh/outertune/source/qishui/QishuiAccountApi.kt)：汽水账号登录入口与账号资料、歌单读取；扫码协议在 [QishuiCarApi.kt](app/src/main/java/com/dd3boh/outertune/source/qishui/QishuiCarApi.kt) 与 [QishuiCarProtocol.kt](app/src/main/java/com/dd3boh/outertune/source/qishui/QishuiCarProtocol.kt)。
- [QqAccountApi.kt](app/src/main/java/com/dd3boh/outertune/source/qq/QqAccountApi.kt)：QQ 音乐会话验证与账号接口，配合官方网页登录与微信二维码原生轮询（[QqQrLogin.kt](app/src/main/java/com/dd3boh/outertune/source/qq/QqQrLogin.kt)）。
- [SubsonicClient.kt](app/src/main/java/com/dd3boh/outertune/source/subsonic/SubsonicClient.kt)：Navidrome、Airsonic 等 Subsonic 兼容服务器的搜索、歌单/艺人/收藏、歌词、封面缩略图与取流/下载地址；[SubsonicSearch.kt](app/src/main/java/com/dd3boh/outertune/source/subsonic/SubsonicSearch.kt) 负责分页与短时缓存，[SubsonicServerStore.kt](app/src/main/java/com/dd3boh/outertune/source/subsonic/SubsonicServerStore.kt) 加密保存服务器配置，[SubsonicStreamResponse.kt](app/src/main/java/com/dd3boh/outertune/source/subsonic/SubsonicStreamResponse.kt) 在交给播放器前校验取流响应。
- [PlaylistImporter.kt](app/src/main/java/com/dd3boh/outertune/source/playlist/PlaylistImporter.kt)：在线歌单识别、解析与元数据导入。
- [LxPlaylistFile.kt](app/src/main/java/com/dd3boh/outertune/source/playlist/LxPlaylistFile.kt)：读取洛雪歌单文件，保留曲目顺序与逐曲平台信息。
- [NextTrackPreloadPolicy.kt](app/src/main/java/com/dd3boh/outertune/playback/NextTrackPreloadPolicy.kt)：下一首预加载的来源与条件判定；QMC 流式解密位于 [QmcDecryptingDataSource.kt](app/src/main/java/com/dd3boh/outertune/playback/qmc/QmcDecryptingDataSource.kt)。
- [MusicTagEditorDialog.kt](app/src/main/java/com/dd3boh/outertune/ui/dialog/MusicTagEditorDialog.kt)：本地音乐标签、封面与内嵌歌词编辑，公开标签检索在 [PublicTagSearchClient.kt](app/src/main/java/com/dd3boh/outertune/source/tag/PublicTagSearchClient.kt)。
- [WebDavSyncManager.kt](app/src/main/java/com/dd3boh/outertune/backup/WebDavSyncManager.kt)：WebDAV 备份、恢复与扩展分区三路合并。
- [user-api-preload.js](app/src/main/assets/script/user-api-preload.js)：洛雪移动版 API 兼容桥接，不是默认音源脚本。
- [updates](app/src/main/java/com/dd3boh/outertune/updates/)：正式版本检查、APK 下载与安装前校验。

## 构建

### 环境

- Windows 11（Git Bash / PowerShell）或 Linux
- JDK **21**
- Gradle **9.2.0**（Wrapper）、Android Gradle Plugin **8.13.2**、Kotlin **2.3.0**
- Android SDK Platform **36**、Build Tools **36.0.0**
- Android NDK **29.0.13113456（r29-beta1）**、CMake **3.31.6**：完整 APK 构建所需的固定原生工具链
- Node.js **22**（可选，仅用于运行洛雪脚本协议测试）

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

校验洛雪/QMC JS 桥接协议（`Android CI` 工作流在构建前也会执行）：

```bash
node --test app/src/test/js/*.test.cjs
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

- 正式包使用 `:app:assembleCoreRelease`，输出路径为 `app/build/outputs/apk/core/release/`；正式发布由 GitHub Actions 构建 `arm64-v8a` 与 `armeabi-v7a` 两份 core APK，并校验全部 `.so` 不残留调试符号。
- 本地构建正式包必须提供有效的 `keystore.properties` 与对应签名文件；缺少正式签名配置时构建会失败。升级包必须沿用既有签名，不要提交私钥或密码。
- `Android CI` 在推送 `main`、canary、PR 与手动触发时都会先执行洛雪/QMC JS 协议测试；其中 `main` 的自动 push 只执行 core Kotlin 编译与非 UI 单测，不安装原生打包工具链、不生成 Debug APK。
- PR、canary 与手动触发保留 Debug 构建、单测与 Android Lint 流程。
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

当前在线来源包括洛雪公开平台（酷狗、网易云、QQ 音乐、酷我、汽水）、酷狗概念版账号直连、网易云/QQ 音乐/汽水账号专区、Subsonic 兼容音乐服务器直连以及国内/全球电台。音乐服务器播放不进入通用在线缓存，也不参与自动换源；QMC 解密密钥只保留在进程内存。

在线搜索结果不代表歌曲一定可播放；实际播放仍取决于用户音源、网络、平台版权及账号权益。开发与发布约束见 [PROJECT_RULES.md](./PROJECT_RULES.md)。

## 目录结构

```text
app/src/main/java/com/dd3boh/outertune/
  source/             统一来源解析与能力边界
    lx/               多平台搜索、榜单发现与洛雪脚本运行时
    kugou/            酷狗概念版账号与直连播放
    netease/          网易云账号与推荐接口
    qishui/           汽水账号、车载扫码协议与歌单
    qq/               QQ 音乐扫码、官方网页登录与会话验证
    subsonic/         音乐服务器（Navidrome / Airsonic / Subsonic）接入
    account/          平台网页登录会话与 Cookie 加密
    playlist/         平台链接、在线歌单收藏与洛雪歌单文件导入
    tag/              音乐标签编辑的公开元数据检索
  playback/           播放服务、队列、下一首预加载与 Media3 接入
    qmc/              QMC 加密音频识别、流式解密与内存密钥
    wma/              本地 WMA 解码与 PCM 缓存
  backup/             WebDAV 备份、扩展分区同步与三路合并
  radio/              在线电台与独立播放管理
  lyrics/             本地与在线歌词来源及缓存策略
  updates/            正式版本检查、下载与安装校验
  ui/screens/         Compose 页面
  ui/dialog/          歌曲详情、音乐标签编辑、播放日志等弹窗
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
