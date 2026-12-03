# My大工

一个用 **Kotlin + Jetpack Compose + Material 3** 重写的校园客户端。

课表、考试安排、玉兰卡余额和校园跑状态使用原生 Compose 界面；成绩查询、智慧图书馆、办事大厅、体质测评等**原样承载学校业务网页**。原生部分负责 Material Design 外壳、导航、登录态和 WebView 体验——数据始终来自学校系统。

> 当前版本：1.8.0；包名保持 `com.zhchmmx.idutmaterial`，可直接覆盖安装。

> 版本号统一按 `MAJOR.MINOR.PATCH`：
> `MAJOR` 用于架构/交互大改，`MINOR` 用于新增功能模块或一批功能，`PATCH` 只用于修 bug、文案和小调整。`versionCode` 每次发版只加 1。

> 非官方客户端，与大连理工大学无隶属关系，仅供个人学习与体验改进使用。
>


---

## 一、这个 App 做了什么

| 层 | 实现 |
| --- | --- |
| 外壳 | 单 Activity + Compose，Material 3 动态取色（Material You）、深色模式、边到边 |
| 导航 | 底部四个 Tab：首页 / 消息 / 服务 / 我的 |
| 功能承载 | 网页类功能由 `WebActivity` 承载；课表、成绩、考试安排、玉兰卡、校园跑为原生 Compose 页面 |
| 登录 | ①账号登录：学号 + 密码换 `skey` 与各业务域 CAS TGT，功能完整但不能与官方 i大工 同时登录；②网页登录：CAS 统一身份认证，可与官方 i大工 共存，但消息、玉兰卡等部分原生功能不可用 |
| 登录态 | `whistlekey` 写入 `.dlut.edu.cn`，TGT 按域名逐个注入 `CookieManager`，每次打开网页前重新灌注 |
| 网页体验 | 进度条、标题同步、返回键路由、文件上传、下载（带 Cookie）、桌面 UA、横竖屏、适应屏幕/原始大小、失败页重试、`window.open` 弹窗 |
| 分发 | `assembleRelease` + 自签名 keystore，直接产出可安装 APK |

### 功能清单（13 个本地入口）

| 分类 | 功能 | 承载页面 |
| --- | --- | --- |
| 学习 | 我的课表 | **原生 Compose 课表**：读取 `jxgl.dlut.edu.cn/student/for-std/course-table` 的 `get-data` + `datum`；失败时可回退网页 |
| 学习 | 成绩查询 | **网页版成绩入口**：优先打开原版服务端下发的「成绩查询」网页，按 `websso/proxy` 规则注入登录态；找不到入口时打开教务成绩网页 |
| 学习 | 考试安排 | **原生 Compose 考试卡片**：读取官方考试页并显示时间、考场、座位、状态；右上角可切网页版 |
| 学习 | 大工教务 | 原版配置里的 `jxgl.dlut.edu.cn/cas-auth/jasig/cas/login?from=rj` 移动端入口，登录后进入 uniapp 手机版首页，作为课表、成绩、考试的兜底入口 |
| 学习 | 体质测评 | **体育平台 H5**：`#/physica`；校园网直连失败自动切 WebVPN |
| 生活 | 玉兰卡 | **原生 Compose 余额卡**：`lightapp.m.dlut.edu.cn/api/library/library/ecard`；右上角可切官方 `card.m.dlut.edu.cn` H5 充值/流水 |
| 生活 | 智慧图书馆 | `smart.lib.dlut.edu.cn` 座位、研修间、存包柜预约 |
| 生活 | 图书借阅 | 原版配置里的 OPAC 统一认证入口：借阅、委托、账目清单、遗失赔偿查询 |
| 生活 | 活动报名 | 原版配置里的 lightapp `ticketonline` 入口：校内活动报名、领票 |
| 生活 | 校园跑 | **原生 Compose 状态页**：体育平台 `findExeRule` / `findExtExercise`，区分“已跑完 / 未起跑 / 今日无任务”，显示本学期 30 次目标与完成次数；后台监测默认开启 |
| 生活 | 网络自助 | **原生 Compose 流量/网费页**：读取 Dr.COM `chkstatus`，显示本月已用流量、剩余流量、网费余额，点数字切 GB/MB；右上角可切官方网页 |
| 校园 | 智慧学工 | 从学校服务端应用列表获取实际入口，按 `websso/proxy` 注入登录参数后打开；不再写死公网页面 |
| 校园 | 办事大厅 | `ehall.dlut.edu.cn`（80+ 项线上服务） |

长尾功能统一由「办事大厅」兜底。服务 Tab 当前保留以上 13 个本地入口；校历、空闲教室、校园门户、通知公告、学校新闻、就业信息、失物招领、迎新离校、校园地图、办公电话仍不放入。图书借阅、活动报名、网络自助在本版按原版配置重新接入。

服务 Tab 右上角另有独立的「全部服务」入口：直接读取学校服务端下发的原版应用列表，原样展示、不去重、不排序，点击统一用网页容器打开。页面支持关键词搜索，并显示原版接口下发的图标；每条右侧的「+」可以把入口加入服务列表，服务列表里会标「原版」角标，之后可在首页「编辑」里再把它加到常用服务。

---

## 二、两版之间修了什么（v1.0.0 → v1.7.1）

### 0. v1.8.0：外观自定义完整版，全屏调背景

- 设置里的「外观」现在是完整一套：亮暗模式（跟随系统 / 亮色 / 暗色）、六种强调色加「跟随壁纸」、背景可选玉兰 / 大工角落水印或自己的图片。
- 强调色这次是整套色系一起变：底部导航栏底色、选中指示、FilledTonal 按钮、筛选块、状态栏图标都会跟着换，不再只变一半。
- 自定义背景图改成全屏编辑：单指拖动、双指缩放（30%–300%），可以把图缩到半屏、放到任意位置甚至拖出屏幕，留白处显示主题背景色。
- 编辑页可调模糊（0–30dp），打开「界面预览」会叠一层仿首页骨架，直接看背景在真实界面里的观感，满意再保存。
- 修掉图片没铺满时露出黑底的问题，也修了换一张之后画面还是旧图、只有位置变了的毛病。
- 校园跑完成态的绿色拆成亮暗两套，深色模式下不再是整块发白的浅绿卡片。

### 0. v1.7.46：强调色全局生效，背景图可自由缩放摆放

- 强调色现在同时驱动 secondary / tertiary 色系，底部导航的选中指示、FilledTonal 按钮、筛选块都会跟着变，之前只换了 primary，看起来像"改了一半"。
- 自定义背景图改为自由摆放：滑块调 30%–300% 缩放，预览里拖动可放到任意位置，包括只露半张或拖出屏幕，空出来的地方就是主题背景。
- 校园跑完成态的绿色分成亮暗两套，深色模式下不再是一整块发白的浅绿卡片。

### 0. v1.7.45：外观自定义修正

- 玉兰和大工改用真实素材：玉兰是线描枝花，大工直接用学校官网的校徽矢量导出的图，都做成右上角的角落水印。
- 去掉圆点、网格、斜纹、波纹四款中性花纹，只留这两款。
- 自定义背景图可以在预览里拖动，任意调整位置，不再锁死居中。
- 「跟随壁纸」的色块改成取系统壁纸的真实主色。

### 0. v1.7.44：新增外观自定义

- 设置页新增「外观」分组：亮暗模式（跟随系统 / 亮色 / 暗色）、强调色（六个预设加跟随壁纸）。
- 背景支持四种中性花纹（圆点、网格、斜纹、波纹）和两种校内元素（玉兰、大工），另有自定义图片，可调不透明度、填充方式，Android 12 以上还能轻度模糊。
- 背景只铺主界面四个 tab，内页不铺。

### 0. v1.7.43：新增校园地图功能，支持定位当前位置

位置信息是我们额外做了适配才拿到的；校园地图部分功能受学校官方网页限制，仍然无法使用。

### 0. v1.7.42：修复离返校报备无法获取位置问题

- 补上定位权限声明，并接管 WebView 的定位回调：网页真的请求位置时才弹系统权限框，同意后放行，拒绝则回绝并提示去设置开启。
- 之前没有任何定位权限声明，WebView 默认直接拒绝，离返校报备这类需要选位置的页面一直拿不到定位。

### 0. v1.7.41：裁掉模拟器架构，包体瘦身

- 只打包 `arm64-v8a` 和 `armeabi-v7a` 两个真机架构，去掉只有模拟器用得上的 `x86`、`x86_64`。
- 安装包从 34 MB 降到 22 MB 左右，功能无任何改动。

### 0. v1.7.40：清理冗余代码

- 删掉已经被 ScanActivity 取代的 `PortraitCaptureActivity`，以及只为它存在的 `zxing-android-embedded` 依赖（生成二维码改用 `zxing core`）。
- 删掉只写不读的 `tokenStale`、`lastStorageKeys`、`lastSessionKeys`/`readKeys`，和没被调用的 `MessageContent.preview()`、`CampusRunNotifications.clock()`。
- 清掉 19 个文件里 29 处失效 import。本轮不改任何功能。

### 0. v1.7.39：消息正文结构化展示

- 学校下发的正文是 `[{"title":…,"description":…,"picurl":…,"url":…}]` 这种 JSON 串，以前会把 `{"` 和 `\` 原样显示出来。现在解析成标题、正文、图片、原文链接分别渲染，解不出来才回退原文。
- 列表摘要取解析后的正文首句，不再显示 JSON 片段。
- 带原文链接的消息，点卡片直接打开原文（走网页容器，带登录态）；没有链接的才进详情面板。
- 详情面板底部保留「查看原文」按钮，正文里的图片带 Cookie 直接加载。

### 0. v1.7.38：登录态过期不再整页重载

- 平台说 token 过期时不再重载页面——用户往往已经登录进去了，重载等于把人又踢出去。现在只清掉手里的旧 token，等平台自己下一次请求，在原页面里重抓一遍；前三次间隔 0.8 秒，之后 4 秒，最多 12 次。
- 已经停在体育平台页面时，路由重载也直接跳过，避免“已连接”之后又把页面刷一遍。

### 0. v1.7.37：登录态从页面真实请求里取，过期就重载一次

- 抓 token 不再直接读 localStorage：先等平台页面自己发出第一个接口请求，从它真正带出去的 `Authorization` 里取。此前页面刚起来就抓，拿到的是上一轮的旧 token，探活必然 `abnormal=TIMEOUT`。
- 平台明确说 token 过期时，不再拿同一份旧 token 反复重试，而是重载一次平台页让它重新登录（最多两次），失败则停在提示上。
- 页面每次全新加载都会清掉上一轮缓存的 token / userId，避免跨页复用。

### 0. v1.7.36：校园跑请求收敛，不再反复触发平台限流

- 取数改成快慢两条路：先用上次成功的 base + userId 打一次，失败才展开候选，且候选最多 6 次、每次间隔 400ms。此前每轮轮询都跑 4 个 base × 4 个 userId，等于每半分钟往平台打十几发，`abnormal=TIMEOUT` / `302` 多半由此而来。
- userId 候选按可信度排序：学号、站内 id 在前，页面偶尔抓到的 `1` 这类碎片放最后。
- 单次请求超时收到 5s 连接 / 8s 读取，整体上限 30s。
- 平台只是没响应（非明确拒绝）时不再清会话，提示「点网页版重新登录后再刷新」，避免反复踢回登录页。

### 0. v1.7.35：校园跑接口地址取自页面真实请求

- 原生接口一直返回「非 JSON 响应」，原因是我们拼的地址和网页自己请求的不是同一个。现在从网页真实发出的请求里取接口前缀，优先用它。
- 返回 HTML 时把 `<title>` 和开头几十个字带进诊断，能直接看出是网关登录页、404 兜底页还是别的。

### 0. v1.7.34：校园跑取数失败的定位与重试收敛

- 「已连接体育平台」改成只有真的拿到 `findExeRule` 的 `status=PASS` 才算数；超时、返回 HTML、base 猜错这类「没问出结果」的情况不再当成已连接。
- 隐藏网页不再每 12 秒无条件重载入口：最多重载两次，之后停在提示上，避免平台 token 被反复刷新。
- 原生取数加了 25 秒整体上限（此前 4 个 base × 4 个 userId 逐个试，最坏能卡好几分钟），并把每次尝试的 base、userId、HTTP 码或异常写进诊断事件。
- 诊断面板新增最近一次探活/取数的结果。

### 0. v1.7.33：扫码改用 CameraX + ML Kit

- 玉兰卡「扫一扫」的取景页整体重写：CameraX 取景 + ML Kit 离线条码识别，分析帧提到 1920×1080，支持点屏幕对焦、手电筒补光，扫到响一声并震动后直接返回结果。
- 旧的 ZXing 扫码页保留在工程里作兜底，当前入口走新页。
- 安装包体积从约 22 MB 涨到约 35 MB，多出来的是 ML Kit 内置识别模型，不依赖 GMS、不联网。
- 本地出包的 `versionCode` 改为与 CI 同一套算法（`主*10000 + 次*100 + 修`），此前本地包号比线上包小，会出现「已安装更高版本」装不上。

### 0. v1.7.32：修复了一些已知问题

- 隐藏玉兰卡页的「出示虚拟卡」入口；原生虚拟卡页保留，玉兰卡网页版里点「虚拟卡」仍可进入。

### 0. v1.7.31：恢复虚拟卡入口

- 恢复 v1.7.30 误下线的「出示虚拟卡」入口，功能与 v1.7.28 一致。

### 0. v1.7.28：校园跑加载速度和稳定性

- 优化了校园跑加载速度和稳定性。

### 0. v1.7.20：实时活动展开态正文精简

- 展开态正文只写「校园跑已起跑 · 早晚操」，距离和倒计时已经在主标题、副标题里，不重复。
- `contentText` 和 `subText` 两个字段都写这段内容。

### 0. v1.7.19：修实时活动展开态正文

- ColorOS / Android 16 的实时活动展开后渲染的是 `subText`，不是 `contentText`。之前正文只写进 `contentText`，展开后只剩早晚操两个字。
- 现在 `contentText` 和 `subText` 都写完整内容：起跑状态 · 早晚操 · 已跑/目标米数 · 距下一点倒计时。主标题（米数）、副标题（倒计时）和胶囊态保持不变。

### 0. v1.7.14：按官方 checkCasService 免密换票

> **更新后请先退出登录，再用账号密码重新登录一次。** 旧版本保存的登录态里没有 `pword`，不重新登录就无法免密换票，票据过期后只能被要求登录。

上一版还在后台按寿命续期，方向不对。翻了官方 APK 的 `e.b()` 才看到：原版根本不保活，而是在打开教务网页前检查票据年龄，超过第一张票 `expires / 2` 就调 `m=user&a=checkCasService` 换一张新票。换票只带登录时返回的 `tgtinfo`、`pword` 和学号，不需要密码。

- 登录时额外保存服务端下发的 `pword` 令牌（不是密码），并记录拿到 `tgtinfo` 的时间。
- 新增 `SessionRefresher`：距上次拿票超过 `expires / 2`（2 小时票就是 1 小时）时，调 `checkCasService` 换票，成功后覆盖本地 `tgtinfo` / `pword` 并重新注入 Cookie。
- 课表、考试、成绩页在读取前都会先过一遍这个检查；换票失败再回退到一次真实教务请求，仍失败才提示重新登录。
- 删掉后台 `SessionKeepAlive` 闹钟和它的广播接收器，不再依赖后台存活。
- 「记住密码」和本地凭据存储已移除；密码仍然只在登录请求里用一次。

> `checkCasService` 返回 `data.code == 401` 时说明 `pword` 也过期了，只能重新登录，和官方行为一致。

### 0. v1.7.10：教务登录态保活 + 有效期可视化

- 新增 `SessionKeepAlive`：每 12 小时在后台做一次「访问教务页 → CAS 换票」的空往返。CAS 的 TGC 是滑动过期的，每次换 ST 都会刷新寿命，这样用户几天不点课表也不会掉登录态。登录成功后排期，退出登录时取消，App 启动时补排。
- 设置页「关于」里新增教务登录态信息：直接显示服务端通过 `tgtinfo.hours` 给出的票据有效期，以及每张票的域名与到期时间。之前只能盲猜「几天过期」，现在一眼能看出是客户端没保住还是服务端本身就短。
- `ScheduleRepository.touchSession()` 复用现有的请求链路与 Cookie 回写，保活时同样会把续期后的 `CASTGC` 写回 CookieManager。

> 服务端的绝对有效期仍然绕不过：`hours` 到点后只能重新账号登录。保活的作用是把「每天用过一次 App」的用户从几天一登录拉长到长期不掉。

### 0. v1.7.9：修课表/考试「登录着却读不到」

- 根因一：`AuthManager` 把账号登录拿到的 CAS TGT 写进 CookieManager 时，`Max-Age` 写死成 7200 秒。skey 是 14 天，TGT 却只有 2 小时，于是两小时后课表和考试安排就跳回 CAS 登录页，而「我的」页面仍显示已登录。现改为 14 天，与 skey 对齐。
- 根因二：CAS 的 TGC 是滑动过期的，每次用它换 ST 服务端都会续期并重新下发；但 `ScheduleRepository` 只把响应 Cookie 存进内存 jar，没写回 CookieManager，续期后的新票随请求结束一起丢掉。现在把 `sso.dlut.edu.cn` 下发的 `CASTGC` 同步回 CookieManager，让滑动续期真正生效。
- App 启动时额外执行一次 `injectSession`，避免进程被杀后原生请求读不到 Cookie。

### 0. v1.7.8：心跳改用闹钟级通道 + 引导拆成三项

- 心跳从 `setExactAndAllowWhileIdle` 换成 `AlarmManager.setAlarmClock`。官方文档写明这类闹钟被系统视为最高优先级，必要时会退出低功耗模式，是应用侧能拿到的最强唤醒手段；代价是起跑期间状态栏会有闹钟图标。
- 心跳收到后不再只依赖“拉起前台服务”（Android 12+ 对后台启动 FGS 有额外限制），而是在广播里直接完成一次请求并 `notify`，通知刷新不再被 FGS 启动失败拖累；同时保留 FGS 拉起作为恢复 10 秒轮询的兜底。
- 广播里短暂持有 25 秒 `PARTIAL_WAKE_LOCK`，保证请求能跑完再释放。
- 「让实时活动跟手」卡片拆成三项独立开关：忽略电池优化、允许自启动、耗电管理选「完全允许后台行为」。其中「自启动」单独给入口——ColorOS 官方说明自启动或关联启动任一打开，应用速冻即失效，比「完全允许后台行为」轻得多。

### 0. v1.7.7：校园跑后台实时更新加固

- 前台服务通知改为 `FOREGROUND_SERVICE_IMMEDIATE`，从后台拉起时不再等系统批量展示，实时活动能第一时间出现。
- 起跑后挂一个 60 秒一次的心跳闹钟（优先精确闹钟，没有权限时退回 `setAndAllowWhileIdle`）。系统把进程冻结时，闹钟会把下一次刷新顶上去；服务被回收后也能借精确闹钟豁免重新拉起。
- 从最近任务划掉应用时，额外排一个 2 秒后的重启闹钟，避免一键清理顺手把监测停掉。
- 通知里加了「刷新」按钮和「HH:mm:ss 更新」时间戳：真被系统冻住时，一眼能看出数据停在几点。
- 校园跑页面新增「后台实时更新」卡片：一键申请忽略电池优化、跳转 ColorOS 耗电管理/自启动页、在 Android 16 上打开实时活动开关。
- 新增 `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` 权限；服务显式声明 `stopWithTask=false`。

> 说明：ColorOS 的「智能限制后台活动」属于系统级冻结，纯应用侧无法 100% 绕开；上面这套是尽量不被冻、被冻了尽快恢复。要让实时活动一直跟手，最终仍建议在系统里给本应用「完全允许后台行为」。

### 0. v1.7.6：玉兰卡扫一扫修复 + 虚拟卡

- 扫一扫补齐 whistle 容器协议：页面加载完成后回调 `Whistle.__onReady()`，并实现 `checkJsApi`、`notifyUser`、`httpRequestData`、`startNativePage`、`closeWindow`、`getNetworkType`、`getDeviceId`、`setOrientation`；`getVersion` 的字段名改回官方的 `whistle_version`。此前 H5 能发起扫码，但结果回来后找不到回调处理，表现就是“扫上了没反应”。
- 扫码结果按官方格式编码（换行/制表符/反斜杠先转义，再做 URLEncoder），并额外回调一次 `__onScanCallback`。
- 扫码页针对机具二维码优化：只解码二维码和常见一维码、开启 `TRY_HARDER`、连续对焦 + 测光、锁定竖屏，并加了手电筒开关；识别成功后原生 Toast + 震动反馈。
- 新增虚拟卡：从玉兰卡页面「出示虚拟卡」直接打开，走官方 `m=QRCode&a=generateTimeLimitedStr&ver_type=myCard` 接口生成二维码，5 分钟自动刷新，同时轮询 `getSchoolCardResult` 显示支付结果；玉兰卡 H5 里的「虚拟卡」按钮（`startNativePage` / `schoolCard`）也接到同一个页面。

### 0. v1.7.5：校园跑改为倒计时判定

- 校园跑不再用 `isRun` 或残留的 `exercise_run_status=1` 单独判断「已起跑」。
- 只有详情返回有效的 `running_countdown_time` / `countdown` 时才认为正在跑；没有倒计时就显示未起跑。
- 兼容倒计时的秒数、`mm:ss`、`HH:mm:ss` 三种格式；旧记录的距离、倒计时、锻炼时长不再串到当前状态。

### 0. v1.7.3：课表星期下方显示日期

- 课表列头的「周一」到「周日」下方增加对应日期，当前周高亮日期仍用主题色。
- 切换周次时日期随周次一起偏移；例如当前是第 10 周，切到第 11 周会显示下一周的日期。
- 教务接口没有返回 `currentWeek` 时不猜测日期，保留原来的「今天」标记。

### 0. v1.7.2：Actions 自动构建验证版

- 本版由 GitHub Actions 的 tag 工作流自动构建并发布，不再使用本地构建产物。
- 客户端更新检查会读取 latest Release；1.7.0 / 1.7.1 都可在软件内检测到 1.7.2。

### 0. v1.7.1：GitHub Release 更新链路

- 版本号升到 1.7.1，作为 1.7.0 内置更新服务的实际 Release 测试包。
- 更新检查读取 `zhchmmx/my-dut` 的 latest release；无更新时静默结束，手动检查会明确提示。
- Release 资产固定为 `MyDUT.apk`，下载后通过 FileProvider 拉起系统安装器。

### 0. v1.7.0：服务列表删除与自动更新底座

- 服务列表和「全部服务」页对已加入的原版服务增加红色垃圾桶，可从服务列表移除；移除时同步清理首页快捷入口。
- 启动时自动检查 GitHub Release，也可在「我的」页手动检查更新。
- 检查更新优先走 `gh-proxy.com` / `gh-proxy.org` 代理，再回退 `api.github.com` 和 `releases.atom`。
- APK 下载依次尝试 `ghfast.top`、`gh-proxy.com`、`ghproxy.net`、`gh-proxy.org`，避免国内直连 GitHub 失败。
- 增加 FileProvider 与 `REQUEST_INSTALL_PACKAGES`，下载完成后直接打开系统安装器。

### 0. v1.6.9：全部服务搜索、官方图标与两步添加

- 「全部服务」页增加关键词搜索，按名称、描述、分类和类型过滤，保留原始顺序，不做重排。
- 使用原版接口返回的 `icon` 字段显示服务图标；全部服务、服务列表和首页快捷入口统一使用官方图标，加载失败时回退到本地 Material 图标。
- 全部服务每条右侧增加「+」把入口加入服务列表；已在服务列表的条目显示「已加入服务」和勾选状态。
- 服务列表里，从全部服务加入的入口显示「原版」小角标；首页常用服务编辑面板也会把这类入口标为「原版」，便于和本地自制服务区分。
- 首页常用服务、服务列表改为合并 `ModuleCatalog` 与用户加入的原版入口；官方入口打开时按 `websso/proxy` 规则注入登录态，并沿用官方 `weishao` 网页标记。

### 0. v1.6.8：修复「全部服务」列表拉取

- 原版服务大厅默认按“人气 / 全部分类”打开，补齐 `type=popularity&category=all`；同时按原版请求补上 `stu_identity`，并增加无筛选、按时间、`list_type=all` 的兜底请求变体。
- 服务端返回 `verify` 相关错误时，不再笼统显示网络失败，而是引导用户退出后用账号密码重新登录；网页登录拿不到原版列表所需的 `verify`。
- 增加 Cookie 兜底：账号登录优先使用 `whistlekey`，没有账号登录态时才尝试网页登录 Cookie。
- 分页增加重复页保护，避免服务端忽略 offset 时把同一页重复拉到 10 次。

### 0. v1.6.7：独立的原版「全部服务」入口

- 服务页右上角新增「全部服务」，打开独立页面，不修改现有 13 个模块的路由。
- 新增 `OfficialAppRepository`，按官方 `whistlenew` 的 `m=app&a=opening` 分页拉取服务端列表，保留原始顺序和重复条目，单独缓存，不与 `ModuleCatalog` 或 `SchoolAppRepository` 合并。
- 全部服务页将每个条目按官方 `websso/proxy` 规则补登录参数后交给 `WebActivity`；`native` 且没有网页地址的条目会明确提示暂不支持，不静默失败。
- 页面会标明“只保证按官方方式打开，不保证全部可用”，缓存列表可手动刷新；未登录时提示先登录。

### 0. v1.6.6：扫码改竖屏、首页只显示当前/下一项、流量零值稳定

- 新增 `PortraitCaptureActivity`，扫码页强制竖屏，不再跟随 WebView 横屏。
- 首页课程/考试卡只保留“正在进行”和“下一项”：课程下课后自动换下一节，考试结束后不再显示，优先选当天最近的下一场课程或考试。
- 校园网已用流量遇到接口返回 0 时，同一月份内保留上一次非零值，首页和详情页都接入稳定化处理。

### 0. v1.6.5：修复玉兰卡扫一扫、后台消息通知

- 按原版 InnerBrowser 的桥名同时注册 `__nativeWhistleProxy` 和 `JSNativeProxy`，并让 `configApp` 返回 `true`，修复 whistle.js 初始化失败导致扫一扫点击无反应。
- 扫码结果补上原版使用的 `type=raw`、`errMsg` 字段，页面回调能按原版格式处理。
- 后台消息轮询从 `setInexactRepeating` 改为 `setAndAllowWhileIdle` 一次性闹钟，在 Doze 下也能被唤醒，并在每次轮询后重新排下一次。

### 0. v1.6.4：玉兰卡扫一扫适配、成绩改网页

- 玉兰卡网页补齐 `JSNativeProxy` 的 `scanQRCode` 能力，调用系统相机扫码，并把结果按 `whistle.js` 要求回传给页面；主 WebView 和弹窗 WebView 都已注入。
- 成绩入口不再进入原生成绩页：优先按原版服务端应用列表找「成绩查询」网页入口，找不到时打开教务成绩网页。
- 增加相机权限和 ZXing 扫码依赖。

### 0. v1.6.3：成绩只走培养方案，失败打开原版成绩入口

- 成绩原生页只接受培养方案接口返回的实时课程，不再解析旧成绩页，避免显示更新不及时的数据。
- 培养方案接口读不到时，按原版 iDUT 的服务端应用列表查找「成绩查询」入口，再按 `websso/proxy` 规则注入登录态打开；找不到入口时明确提示，不静默回退旧成绩页。
- 登录页按用户原话修正：账号密码登录解锁全部功能，但不能与官方 i大工 同时登录；网页登录可同时登录，但校园跑、体质测评等部分功能可能无法使用。

### 0. v1.6.2：成绩查询恢复兜底、登录说明修正

- 成绩查询先用培养方案接口取实时课程；接口不可用时不再打开会报 500 的培养方案页面，而是自动用当前成绩页的成绩表兜底，保留大工 5.0 制平均绩点。
- 成绩右上角网页版回退到可用的成绩页，不再打开培养方案页面。
- 登录页修正说明：网页登录可与官方 i大工 共存，但消息可能用不了、体质测评用不了；玉兰卡两种登录方式都能用。
- 消息正文问题暂不改动，继续观察学校下发的消息内容。

### 0. v1.6.1：智慧学工入口、消息正文、成绩绩点与登录说明

- 智慧学工改为从学校服务端应用列表取 `url/type`，按官方 `websso/proxy` 规则追加 `verify` 后打开；原写死的 `dutxg` 公网 PC 页面不再作为入口。
- 消息正文增强对官方 `NoticeContentBean` 的解析，兼容 `msg_content`、`message`、`rich_message`、`et_link`、`img_path` 和附件字段；打开详情时按 `msg_id` 补拉正文，列表空正文显示“点开查看详情”。
- 成绩改从 EAMS 培养方案读取：先取学生 ID，再读 `getMyGradesByProgram` 的模块课程和外修课程；接口不可用时回退培养方案/完成度预览页面。新增按学分加权的大工 5.0 制平均绩点。
- 登录页说明两种登录方式的共存差异：账号密码登录功能完整，但不能与官方 i大工 同时登录；网页登录可共存，但消息、玉兰卡等部分功能可能用不了。
- 删除“我的”页重复的“清除网页缓存”，移除设置页测试通知/刷新权限按钮，清理课表、玉兰卡页面的调试文本和校园跑遗留的通知权限代码；界面不再展示接口名、HTTP 状态码或异常原文。

### 0. v1.6.0：智慧学工、设置页、课程/考试提醒、网络自助优化

- 新增「智慧学工」网页模块，入口为 `http://dutxg.dlut.edu.cn/#/index/xgApp`，放在服务页校园分类，同时加入默认快捷入口。
- 新增设置页：课程提醒、考试提醒、新消息系统通知、后台消息同步、校园跑后台监测均可开关；提供通知权限/精确闹钟状态、测试通知、清除网页/消息/网络缓存。
- 课程和考试提醒默认提前 15 分钟发系统通知；首页、课表、考试页同步到数据后建立提醒缓存，AlarmManager 在 App 被杀后仍可触发，开机和每日凌晨自动恢复。
- 校园跑本学期完成次数改读官方 `extExercise.completion_progress.term_completion/term_require`；兼容早晚操拆分字段，修复此前只扫描顶层、一直显示“共 30 次”的问题。
- 网络自助刷新改成单任务执行，旧请求不再覆盖新结果；直连接口增加重试、HTTP/JSON/IP 校验，网页兜底提高解析稳定性；失败时只显示带时间戳的上次成功缓存，不再把旧数据当成当前数据。

### 0. v1.5.0：课表交互、校园跑完成态与消息模块

- 课表支持左右滑动切换上一周/下一周；点击周次打开快速跳周面板；点击课程打开底部详情抽屉，展示上课时间、节次、教室、教师、周次和学期。
- 校园跑不再在跑完后立即显示“未起跑”：即使 `isRun` 变回 0，只要还有早操/晚操记录，仍会请求详情并识别 3000 米合格状态，显示绿色对勾“已跑完”；早操/晚操块消失时显示“今日无任务”。
- 校园跑新增本学期总次数卡片，默认目标 30 次，接口返回完成次数时显示“已完成 X / 30 次”；删除“后台实时更新”和“Android 实时更新”两个设置块，后台监测默认开启。
- 消息模块推倒重做：按官方 `reSendMsgInfo` → `getMsgInfo` 的消息同步链路读取，展示学校通知、应用消息和办事进度；本地缓存、未读标记、消息详情抽屉均已接入。
- 新消息到达时发送系统通知；应用前台每分钟同步一次，后台通过 AlarmManager 约每 15 分钟同步一次。

### 0. v1.4.2：校园跑实时活动后台更新

- 校园跑监测服务在确认“进行中”后持有部分唤醒锁，避免屏幕熄灭或系统打盹时轮询被冻结；结束、失败或停止监测时立即释放。
- 实时活动通知改用独立的高一级通知通道，避免被系统按普通静默通知处理；通知本身每 10 秒刷新距离和倒计时。
- 新增 `WAKE_LOCK` 权限；不改变起跑判断、距离数据来源和网页版入口。

### 0. v1.4.1：首页合并课程/考试，成绩读取与网络兜底

- 首页顶部课程卡改为「今日课程 / 今日考试」共用一张卡：今天有考试先显示考试（课程名、时间、考场、座位），没有考试再显示正在上的课或下一节课。
- 成绩/考试读取补了三层容错：注入 CAS 会话后显式 flush Cookie、首次撞到登录页先等待并重载、主页面加载失败或超时后再重载；轮询时间也放宽，减少“刚进去读不到、退出重进又能读到”的概率。
- 网络自助原生页在 Dr.COM 直连失败时，自动用隐藏 WebView 打开官方「网络自助」网页，从页面文字里同步已用流量、剩余流量和网费；首页流量卡也走同一套兜底。网页版入口保持不变。

### 0. v1.4.0：教务移动版、图书借阅、活动报名、网络自助

- 「大工教务」改回原版配置里的 CAS 移动端入口，不再使用会落到电脑版布局的 `/student/m/`；登录后进入 uniapp 手机版首页。
- 新增「图书借阅」网页入口：原版 OPAC 统一认证地址，借阅、委托、账目和赔偿查询都在官方页面完成。
- 新增「活动报名」网页入口：原版 lightapp `ticketonline` 地址，用于校内活动报名和领票。
- 新增「网络自助」原生页：读取 Dr.COM `chkstatus` 的 `flow` 与 `fee`，显示已用流量、剩余流量（按 150 GB 套餐计算）和网费余额；点流量数字可在 GB/MB 之间切换，右上角保留官方网页版。
- 首页新增校园网流量卡片：直接显示剩余流量和已用流量，点进去就是网络自助详情页；读不到时只提示数据读取失败，不再引导“连接校园网”。
- 版本号规则改为 `MAJOR.MINOR.PATCH`；这次新增多个功能模块，版本从 1.3.20 升到 1.4.0。

### 0. v1.3.20：新增大工教务入口

- 服务 Tab 新增「大工教务」，使用教务系统的移动版网页 `http://jxgl.dlut.edu.cn/student/m/`，不做原生重绘。该路径在 1.4.0 已换成原版 CAS 移动端入口。
- 定位是兜底入口：当原生课表、成绩、考试接口不稳定时，可以直接从网页完成同样的查询。
- 首页常用服务可通过「编辑」面板把它添加进来，默认首页布局保持不变。

### 0. v1.3.19：首页常用服务可自定义

- 首页「常用服务」新增「编辑」入口：可以上移、下移、移除已有入口，也可以从服务列表里添加新入口。
- 顺序和显隐会保存在本机，下次打开 App 仍保持自己的布局；「恢复默认顺序」可一键回到初始 7 个入口。
- 首页移除已登录状态提示卡，只保留未登录时的登录引导。

### 0. v1.3.18：原生成绩/考试查询，清理服务页

- 新增原生「成绩查询」：用当前教务登录态在后台读取官方成绩页面，原生展示学期分组、课程、学分、绩点、成绩和加权平均；右上角可一键打开网页版。
- 新增原生「考试安排」：读取官方考试页面，原生展示考试时间、考场、座位、考试类型和状态；右上角同样保留网页版入口。
- 服务 Tab 下架实测不可用或体验不达标的 12 个入口：校历、空闲教室、图书借阅、网络自助、校园门户、通知公告、学校新闻、就业信息、失物招领、迎新离校、校园地图、办公电话。
- 服务 Tab 当前只保留课表、成绩、考试、体质测评、玉兰卡、智慧图书馆、校园跑、办事大厅。

### 0. v1.3.17：修复微信充值“商家参数设置有误”

- 玉兰卡充值的微信 H5 支付中间页（`wx.tenpay.com`、`pay.weixin.qq.com` 等）不再交给系统浏览器打开，而是留在 App 的 WebView 内。
- 在 WebView 中打开微信支付中间页时显式带上 `Referer: https://card.m.dlut.edu.cn/`，满足微信商户平台对 H5 支付来源域名的校验。
- 支付宝、云闪付的原有跳转逻辑保持不变；只有微信 H5 支付页会留在 App 内，之后再通过 `weixin://wap/pay` 正常拉起微信。
- 原因：原逻辑把所有非 `dlut.edu.cn` 的 http/https 链接都交给外部浏览器，外部浏览器直接打开微信 `checkmweb` 页面时没有玉兰卡页面的 Referer，微信会返回“商家参数设置有误”。

### 0. v1.3.16：首页概览与智慧图书馆

- 首页顶部新增两张概览卡：左边显示今天正在上的课 / 下一节课、教室、上课时间和剩余时间；今天没课、课上完、课表没连接都有明确状态。
- 右边显示玉兰卡余额，优先使用上次同步值，打开玉兰卡或登录后会自动更新。
- 首页底部重复的「更多入口 / 办事大厅」区块已删除，只保留常用服务里的办事大厅。
- 新增「智慧图书馆」入口，地址为原版 iDUT 使用的 `https://smart.lib.dlut.edu.cn/`，放在首页常用服务，可办理座位、研修间、存包柜预约。
- 体育平台 WebView 删除「WebVPN」「官方入口」「登录诊断」三个调试菜单，技术性提示改成「校园登录 / 校园网关」等用户能看懂的文案。

### 0. v1.3.15：课表改成日历式网格

- 课表页从按天排列的列表改成 Wake Up 风格的周视图：顶部周次切换，左侧节次/上课时间轴，横向周一至周日，纵向 1–12 节。
- 课程按真实起止节次渲染成连续色块，一格课一个块，跨节自动合并；课程块按课程名稳定配色。
- 今天所在列高亮，当前周显示「今天」；点课程块可查看教室、老师、节次和周次。
- 默认打开当前教学周，左右箭头切换周次，不在当前周时提供「回到本周」。
- 教务接口返回的作息时间会用于左侧时间轴；接口不返回时用学校默认作息兜底。

### 0. v1.3.14：主界面入口精简

- 主界面移除「校历」「图书借阅」「校园门户」「通知公告」「学校新闻」五个入口。
- 常用服务只保留课表、玉兰卡、成绩、办事大厅、体质测评、校园跑。
- 「更多入口」只保留办事大厅，避免和常用入口重复。

### 0. v1.3.13：校园跑显示早操/晚操

- 校园跑状态卡现在始终显示时段：设备本地时间 12:00 前为「早操」，12:00 及以后为「晚操」。
- 显示固定按本地时间判断，不再受平台记录是 amDel 还是 pmDel 影响；页面还没加载完时也按当前时间显示。

### 0. v1.3.12：修登录后立刻“过期”和重复刷新

- 1.3.11 的 API base 候选里，`/mobilenew/` 被 `substringBefore("/mobile/")` 误当成根路径，实际只试了 `/mobilenew/` 及其子路径，没有试真正的根路径；接口在根路径时会一直返回登录跳转，看起来就是刚登录就过期。
- 现在会先正确剥离 `/mobilenew/` 再推根路径，并同时尝试根、`/mobile/`、`/mobilenew/`。
- 平台 userId 可能是站内数字 id、学号或空值，原生请求会依次尝试，成功后再回写正确值。
- `Authorization` 保留平台原始值，`tokenMobile` / `token` 使用裸 token，避免重复 Bearer 前缀；同时补浏览器 UA、`X-Requested-With`、`Origin`、`Referer`。
- 刚登录完成时如果第一次请求被判失效，会等 1.2 秒再试一次，不会立刻清掉会话并弹回登录。
- `/mobilenew/` 页面不再为了旧 `/mobile` 路由反复 reload。

### 0. v1.3.11：修“正在完成 WebVPN 登录”卡住

- 1.3.10 虽然修了 API base，但页面识别仍然只认 `/mobile/`，所以 `/mobilenew/#/index` 被当成“还没登录”，一直显示“正在完成 WebVPN 登录…”，也不会进入登录态捕获。
- 现在 `/mobilenew/` 和 `/mobilenew` 都会被识别为平台页面。
- 如果已经从平台请求头抓到 token，就不再依赖 WebVPN ticket 长度，直接进入登录态捕获并保存。

### 0. v1.3.10：按真机诊断修校园跑登录态

- 真机诊断显示实际页面是 `.../mobilenew/#/index`，不是 `/mobile/`；1.3.9 把 API base 推成了 `/mobile/`，而且 token 只在请求头里，localStorage/sessionStorage 都是空的。
- 1.3.10 优先识别 `/mobilenew/`，同时保留 `/mobile/` 和根路径作为候选；接口成功后会把正确的 base 回写。
- 现在允许只保存 token（userId 缺失时先用 JWT 里的 userId、学号或 iDUT user_id 兜底），不再因为 userId 为空丢掉整个登录态。
- 请求头捕获到 token 后，校园跑会直接带 `Authorization` / `tokenMobile` 和平台 Cookie 尝试；如果平台只需要 token，不会再要求登录。

### 0. v1.3.9：修复校园跑登录态捕获

- 体质测评页能打开，不等于校园跑原生模块拿到了平台 token；1.3.8 只读取 `tokenMobile` / `userid` 两个 localStorage 键，平台其他版本或 WebVPN 包装页的登录态可能不在这个位置。
- 1.3.9 同时读取 localStorage、sessionStorage、iframe 存储和 Cookie，并从平台自己的 XHR/fetch 请求中捕获 `Authorization` / `tokenMobile`，从请求体和登录响应里补 `userId`。
- 平台接口的 BASE_URL 可能挂在根路径，也可能挂在 `/mobile/` 下；校园跑请求会按实际捕获到的请求地址推断，并在两个 base 之间自动重试，成功后回写正确的 base。
- WebView 菜单新增「登录诊断」，只显示键名和是否捕获到 token/userId，不显示 token 明文，方便判断是平台没登录还是捕获位置不对。

### 0. v1.3.8：补上官方请求签名，修掉 94003

- 1.3.7 把 `app_version` 去掉后，登录仍然返回 `94003`（用户名或密码有误）；排查发现请求里少了官方 `HttpRequest` 自动追加的 6 个签名 Header。
- 官方每个请求都会带 `nonce`、`timestamp`、`local_timestamp`、`version`、`a`、`sign`。其中 `sign` 是把请求参数原文拼接 `&timestamp=…&nonce=…` 后用 HMAC-SHA256 计算，key 由随机串 `a` 的奇数位替换生成；`a` 本身也会作为 Header 回传。
- 缺少这组 Header 时，学校网关不进入真正的密码校验，直接返回 `94003`，所以看起来像“密码错了”；补齐后同一组参数会正常返回 `60061`（要求图片验证码）。
- 1.3.8 在登录、验证码换图、官方模块发现三个请求上都加了签名，并恢复官方的 `app_version=3.3.12`；有了签名，网关不会再因版本号返回 `401 a is empty`。
- 登录页仍只在 `60061` 弹验证码；输完验证码后会带同一 `PHPSESSID` 会话重新登录。

### 0. v1.3.7：修掉 app_version 触发的 401

- 1.3.6 按官方 `b3.a` 补了 `app_version=3.3.12`，结果学校网关对版本号 >=10 的请求直接返回 `401` + `8011002 a is empty`，登录和模块发现都会失败。
- 1.3.7 从登录和模块发现里移除 `app_version`，其余公共参数保留；`app_version=1` 或省略都能正常进入登录/模块接口，实测 `app_version=10` 以上会 401。
- 登录页不再把服务端原始 JSON 直接显示给用户，HTTP 错误只写 Logcat，界面显示统一的网络提示。
- 只有 `60061` 才弹图片验证码；`94003` 密码错误时服务端也会带一张图，1.3.5/1.3.6 会把它误判成验证码，1.3.7 一并修正。

### 0. v1.3.6：修通图片验证码登录

- 1.3.5 的验证码弹窗虽然能出现，但提交后只会刷新新图、不登录。根因有三处：服务端用 `PHPSESSID` 绑定验证码会话，客户端每次请求都是新会话；官方 `PinView` 不限制输入类型，验证码可能是字母+数字，1.3.5 只允许数字；图片刷新后输入框还留着上一次的旧验证码。
- 1.3.6 手动保存并回传 `PHPSESSID`，登录和「换一张」共用同一个会话；验证码输入改为字母+数字；换图后自动清空输入；验证码错误时明确提示「验证码不正确，已换一张」。
- 登录请求补齐官方 `b3.a` 的公共参数：`uid`、`platform`、`city_id`、`equipment_type`、`os_version`、`phone_type`、`stu_identity`，让请求特征与官方客户端一致；`app_version` 在 1.3.7 中移除。
- 顺手修正官方模块发现里的 `aid`：官方 `aid` 是登录返回的 `my_info.user_id`，不是 Android ID；`device_type`/`platform` 也统一成官方的小写 `android`。

### 0. v1.3.5：账号登录支持图片验证码

- 官方 `userLoginCas` 不是永远不要验证码：服务端返回 `60061` 且 `data.image` 非空时，官方 App 会弹图片验证码。
- 1.3.5 复刻这个分支：登录失败拿到 `60061` 时显示服务端下发的 base64 验证码图片，输入 4 位后带 `verfiy_image_code` 重试；验证码错误会刷新新图。
- 补上官方「换一张」接口 `m=user&a=checkVerifyImageCode`（POST，`type=1`），登录响应没有带图片时也能重新拉取。
- 这样账号密码登录不再因为验证码直接失败，网页登录用户也可以改用账号登录拿 `verify`。

### 0. v1.3.4：把官方模块入口真正拿到

- 重新按官方 `userLoginCas` / `app&a=opening` / `app&a=search` 链路补齐请求参数：`identity`、`stu_identity`、`app_version`、`aid`；以前只带了 `verify`、`school`、`student_number`。
- 官方搜索的 `list_type` 是 `opening`，不是 `all`；1.3.4 同时用 `体质 / 体育 / 校园跑 / 运动` 四组关键词搜索，再兜底拉 100 个 opening 模块。
- 官方模块发现超时从 7 秒放宽到 25 秒，直连看门狗从 5 秒放宽到 15 秒，避免官方列表还没回来就切 WebVPN。
- 如果服务端下发的是公网 URL，会重置回直连，不再把公网地址错误地套成 WebVPN 隧道。
- 右上角新增「官方入口」菜单：能直接显示学校下发的模块名称、类型、URL，并复制 URL 到剪贴板；没拿到时会明确显示 `verify` / `whistlekey` 是否存在，方便判断是不是网页登录缺 `verify`。

### 0. v1.3.3：WebVPN 登录时序与 403 重试

- 用户实测 1.3.2 已经切到 WebVPN，但目标地址直接报 HTTP 错误码（`net::ERR_HTTP_RESPONSE_CODE_FAILURE`），不是超时。
- 1.3.3 不再把 WebVPN 的匿名 `wengine_vpn_ticket` 当登录成功：进入平台前先等待 CAS 登录完成的会话 ticket；连续三轮仍拿不到明确状态才放行，避免一进登录页就急着加载目标地址。
- 目标返回 401/403 时，清掉 WebVPN 网关的匿名 ticket 并重新走一次登录；第二次仍被拒绝才提示“改用校园网或学校 VPN 客户端”。
- 官方模块发现改为每次强制刷新，并补上官方请求里的 `app_version`、`identity`、`stu_identity` 参数。

### 0. v1.3.2：直连卡死时强制切 WebVPN

- 真机反馈 1.3.1 会停在「正在打开体育平台」且进度条一直很低；这通常是校外访问内网 IP 时 WebView 不报错但一直挂起。
- 1.3.2 给直连加 5 秒看门狗：5 秒内进度没有实质进展就直接切 WebVPN，不再无限等待；同时补了旧版 `onReceivedError` 回调，部分 WebView 只走旧接口。
- 切到 WebVPN 后仍会拦截平台配置脚本，把 `BASE_URL` 等换成隧道地址。

### 0. v1.3.1：按官方 iDUT 的真实链路修复体育平台入口

- 重新解包官方 iDUT 3.3.12：体育平台不在 APK 里硬编码，模块由 `m=app&a=opening` / `m=app&a=search` 服务端下发，`AppBean` 带 `type`、`url`、`open_with`。
- 官方点击链路：`websso` 在 URL 后追加 `ip=service.m.dlut.edu.cn&verify=<verify>`；`proxy` 追加 `token=<verify>`；随后统一交给 `InnerBrowser`，并注入 `whistlekey` 与 CAS TGT Cookie。
- 1.3.1 先按官方接口找体育模块，拿到真实 URL/type 后按上面规则拼接；找不到才退回内置入口。
- WebVPN 模式不再只包主框架：拦截 `mobile-server-config.js`，把 `BASE_URL`、`BASE_URL2`、`BASE_URL_FTP` 换成 WebVPN 隧道地址，页面内 XHR 不再指向 `202.118.65.138`。
- 保留直连 → WebVPN 自动切换，WebVPN 下仍可完成 CAS 登录并读取平台 `tokenMobile` / `userid`。

### 0. v1.3.0：体质测评入口与校园跑原生状态、Android 实时更新

- 新增「体质测评」入口，承载学校 iSCP 体育平台的移动端体测页（`#/physica`）：先走校内直连 `202.118.65.138:8081`，打不开时自动切学校 WebVPN，完成 WebVPN/CAS 登录后再进入平台。
- 新增「校园跑」原生模块：打开后直接显示当前健身长跑状态，不再需要每次进平台网页翻找。页面包含：
  - 是否已起跑、当前是早操还是晚操；
  - 已记录距离（米）与目标距离；
  - 距离下一个打卡点的剩余时间；
  - 本次锻炼时长与最近更新时间。
- 校园跑数据来自平台自己的 `findExeRule` / `findExtExercise` 接口：登录态 `tokenMobile`、`userid` 从平台网页的 `localStorage` 读取，接口请求按平台规则带 `Authorization` 与 `sign`；原生侧每 10 秒轮询一次，未起跑时降为 30–60 秒。
- 新增后台监测前台服务：校园跑页检测到已起跑时自动开启监测，退出页面后继续更新；起跑期间通过 Android 16 的 **Live Updates（实时更新）** 通知展示已跑米数和打卡倒计时，通知为 `ProgressStyle`，并请求 promoted ongoing；Android 16 以下仍显示普通进行中进度通知。
- 实时更新需要系统授予 `POST_PROMOTED_NOTIFICATIONS`，页面内提供「去开启」入口；Android 16 QPR1（API 36.1）及以上体验最完整，部分 OEM（如 ColorOS）可能仍按普通常驻通知展示。
- 由于 `targetSdk` 保持 34、`compileSdk` 升到 36，Android 16 的 `Notification.ProgressStyle`、`setShortCriticalText`、`FLAG_PROMOTED_ONGOING` 等 API 才能编译；`gradle.properties` 加了 `android.suppressUnsupportedCompileSdk=36` 以兼容当前 AGP 8.4.2。

### 1. v1.2.5：界面清理与改名 My大工

- 应用显示名改为 **My大工**；包名保持 `com.zhchmmx.idutmaterial`，可直接覆盖安装，旧登录数据不丢。
- 删除「登录诊断」「复制调试信息」「关于推送」等调试、试错和 TODO 区块；接口名、HTTP 状态码、异常原文不再出现在失败页。
- 删除余额来源、「原生界面同步」等实现细节；保留余额、充值、流水这些实际功能，文案改成用户能直接看懂的说法。

### 1. v1.2.4：用官方网页同步原生余额，去掉连不上的老一卡通 IP

- 你反馈的日志说明：没有 `verify` 时，`lightapp.../ecard` 返回的是 HTML 错误页而不是 JSON；老一卡通 `202.118.64.15` 在手机上连接超时；但官方玉兰卡 H5 是能正常打开并显示余额的；
- v1.2.4 因此把「网页登录态」的原生余额改成：先带 `whistlekey` 试一次 lightapp，失败后启动一个移出屏幕的隐藏 WebView，加载官方 `card.m.dlut.edu.cn` H5；
- 隐藏 WebView 使用和官方 i大工一致的 `weishao` UA，页面的 OAuth/Cookie 登录态复用当前 WebView 的 Cookie；
- 每 700ms 读取一次 `document.body.innerText`，用正则抓「余额: ¥ 3.10」里的数字；成功后把余额交回 `CardScreen`，仍然显示 Material 卡片，而不是把网页嵌进来；
- 失败页保留「重试」「打开官方网页版」「账号密码登录一次」；不再请求 `202.118.64.15/fabu/sso_jump.jsp`；
- 这样网页版能看余额的用户，原生页也能通过同一个网页登录态拿到余额。

### 2. v1.2.3：绕过玉兰卡网页的“请使用微信/ i大工客户端”限制

- 现象：v1.2.2 的玉兰卡网页能打开并显示余额，但点击页面会弹出「网址为 `https://card.m.dlut.edu.cn` 的网页显示…请使用微信客户端或i大工客户端进入！」；
- 根因：官方 i大工 的 `InnerBrowser.initWebView()` 在 WebView 默认 UA 后追加了 ` weishao(3.3.12.75026)`，玉兰卡 H5 用这个标识判断是否在官方客户端内；v1.2.2 的 `WebActivity` 只做了去 `wv` 的清理，没有带 `weishao`；
- 修复：`WebActivity` 新增 `EXTRA_WEISHAO` 模式，玉兰卡网页会保留 WebView 默认 UA 并追加官方 `weishao(3.3.12.75026)` 标记；普通业务网页仍使用清理后的 UA，避免教务等系统拦 WebView；
- 当时也把原生余额的无 `verify` 分支放宽：先尝试仅带 `whistlekey` Cookie 请求 lightapp；1.2.4 起失败后改为隐藏 WebView 同步，不再依赖老一卡通 IP；
- 玉兰卡右上角「网页版」和页面内充值/流水链接都通过同一个 `WebActivity`，因此子页面也继承这个 UA；
- 该修复不改变原生余额逻辑，只处理官方 H5 的客户端识别。

### 3. v1.2.2：玉兰卡 Material 余额 + 网页双保险

- 新增 `CardActivity` / `CardScreen`：默认显示 Material 3 渐变余额卡，包含余额、姓名、学号、数据来源与同步时间；
- 余额优先读官方 lightapp 接口 `https://lightapp.m.dlut.edu.cn/api/library/library/ecard?verify={verify}`，解析 `data[0].value`；`verify` 在账号登录响应顶层，v1.2.2 起随 `skey` 一起落盘；
- 没有 `verify` 的网页登录态，v1.2.2 曾回退到老一卡通页面 `http://202.118.64.15/fabu/sso_jump.jsp`；v1.2.4 改为用隐藏 WebView 从官方 H5 读取余额，旧 IP 不再使用；
- 两条链路都失败时，提供「重试」「打开官方网页版」「账号登录一次」三个出口，不会把用户困在空白页；
- 玉兰卡入口改为官方 OAuth H5：`api.m.dlut.edu.cn/oauth/authorize?...redirect_uri=card.m.dlut.edu.cn/homerj/openRjOAuthPage`，充值、流水、挂失仍在官方页面完成；
- `AuthManager` 额外把 `api.m.dlut.edu.cn`、`card.m.dlut.edu.cn` 加入 `whistlekey` 注入域名，网页版切换不会掉登录态；
- 右上角「网页版」按钮与课表页保持同一套 Material 顶栏交互。

### 4. v1.2.1：修正课表抓取链路（v1.2.0 真机失败）

v1.1 的课表仍是 WebView 加载 PC 版教务页面，手机上要横屏 + 缩放，体验很差。v1.2 开始改原生，但 v1.2.0 误用了 eams5 的 `studentId` + `print-data` 路线，真机在 `print-data` 之前就失败。v1.2.1 按大工实际页面和接口重写：

- 先直接读 `/student/for-std/course-table`；只有落到 `/student/login` 时才走 `/student/ucas-sso/login`，避免每次刷新都多跳一次 CAS；
- 从课表页解析 `data['stdPersonId']` 和 `#allSemesters` 下拉中带 `selected` 的学期；不再找页面里根本不存在的 `studentId`；
- `GET /student/for-std/course-table/get-data?bizTypeId=2&semesterId={id}` 拿 `lessonIds`、`timeTableLayoutId`、`lessonId2Flag`、`weekIndices`、`currentWeek`；
- `POST /student/ws/schedule-table/timetable-layout` 拿 12 节作息表（失败时用大工实测的 08:00–21:15 兜底）；
- `POST /student/ws/schedule-table/datum`，body 为 `{lessonIds, studentId:null, stdPersonId, weekIndex:null}`，读 `result.lessonList` 与 `result.scheduleList`；
- `scheduleList` 是「周次 + 星期 + 起止 HHmm」，不是 `activities` 的 `startUnit/endUnit`。先按作息把 `800/845` 精确映射到第 1 节，再按「课程/星期/起止/教室」聚合；同一时段不同周次换老师按老师拆条，合授老师合并；
- `ScheduleScreen` 保留 Material 3 `FilterChip` 按周筛选（新增「本周」），按周一至周日分组，课程卡显示节次、教室、老师、周次；
- 失败页保留「重试」「电脑版网页」「手机版网页」「去登录」「复制调试信息」，抓不到时可以一键回退。

这一版没有实现「原版移动端课表网页」——官方 `widget_course_url` 为 `null`，网页版就是 jxgl 的 PC 页面换移动 UA。原生抓取现在是主路径，网页只作兜底。

> 读取算法参考了公开的 DUT 课表适配（尚课 / 拾光课程表 `DLUT` 适配器，2026-09 实测），以及 `DesktopTimetable-DUT` 的接口抓取实现。

### 5. v1.0.0 → v1.1.0：登录态与“应用不能用”

#### 1. 登录后仍显示「未登录」

根因不是 Cookie 没保存，而是**查错了路径**：CAS 的 `CASTGC` 默认 `Path=/cas`，上一版只调用

```kotlin
CookieManager.getCookie("https://sso.dlut.edu.cn")
```

根路径拿不到 `/cas` 下的 Cookie，于是永远判定未登录。

v1.1 改为：

- 按真实路径探测：`https://sso.dlut.edu.cn/cas/login`、`/cas/`、`/tp/`、`ehall`、`jxgl` 等；
- 正则匹配 `CASTGC` / `TGC`，不再只做字符串包含；
- WebView 在 `onPageStarted` 看到 `ticket=ST-` 时立刻落一个登录标记；
- 新增 `LoginBus`（StateFlow），网页登录成功、账号登录成功、退出、App 回前台都主动刷新，首页/我的页面即时更新。

#### 2. 课表等应用打不开、和原版不一样

对官方 APK 反编译后确认，原版**不是"网页里登一次 CAS 就完事"**：

- 登录接口是 `m=user&a=userLoginCas`，参数里必须带 `school=dlut`（缺了会报 `60080 获取学校信息错误`）；
- 密码用 APK 内置的 RSA 公钥做 `RSA/ECB/PKCS1Padding` 加密，再 Base64；
- 成功后返回 `data.my_info.skey` 与 `data.tgtinfo`（每个业务域名的 CAS Cookie）；
- 原版把 `skey` 写成 `.dlut.edu.cn` 下的 `whistlekey` Cookie，再把 `tgtinfo` 逐个写入 `CookieManager`，之后打开 H5/网页才是登录态；
- 教务、选课这类系统大量使用 `window.open`，上一版 `setSupportMultipleWindows(false)` 会直接吞掉「我的课表」「选课」等点击。

v1.1 因此做了：

- 新增**账号登录**（学号 + 统一身份认证密码）：换 `skey`、写 `whistlekey`、按域名注入 TGT；
- 每次打开 `WebActivity` 前重新注入登录态，进程被杀也不丢；
- WebView 打开多窗口支持，`window.open` 用 Dialog 承载；
- UA 去掉 `; wv` 与 `Version/4.0`（部分校园系统会拦 WebView UA）；
- 教务入口改成深链接（课表/成绩/考试），404 时自动退回教务首页；
- 增加加载失败页、HTTP 5xx 提示、重试、用浏览器打开；
- 电脑版页面默认按 100% 显示，可切「适应屏幕」、横屏、双指缩放；
- 「我的」页新增登录诊断，可一键复制 Cookie / skey 状态，方便定位下一轮问题。

#### 3. 登录方式说明

- **账号登录（推荐）**：走官方同款 `userLoginCas`，一次拿到网页与 H5 应用的登录态，并拿到 `verify`（玉兰卡原生余额需要它）。密码只在这一次请求里使用，不写入本地；本机只保存 skey、verify 与 TGT。
- **网页登录（备用）**：打开 CAS 页面手动登录。适合账号开了二次验证、或学校要求图片验证码的情况；缺点是部分 H5 应用仍可能要求重新登录。玉兰卡会用隐藏 WebView 从官方 H5 同步余额，失败时仍可点右上角网页版。

---

## 三、关于原版 APK 的逆向结论（供参考）

对官方 `i大工 3.3.12`（包名 `cn.edu.dlut.ws`）解包后确认：

- 底层是锐捷 Whistle 校园平台（`com.ruijie.whistle`）；
- 主服务 `https://service.m.dlut.edu.cn/whistlenew/index.php`；
- 登录 `m=user&a=userLoginCas`，必须带 `school=dlut`；密码 RSA 加密；
- 登录返回 `skey` + `tgtinfo`；原版在 `InnerBrowser.synCookies()` 里写 `whistlekey` 与各域 TGT；
- 功能列表**不在 APK 内**，登录后由 `GetAllSchoolAppResultBean` 动态下发；每个 `AppBean` 含 `type`（`lightapp` / `native` / `websso` / `proxy`）、`url`、`icon`、`category`；
- 动态列表接口还需要 `verify` 签名，未登录时只返回 `【verify no】`；本项目没有伪造该签名，所以仍用固定的 19 个常用入口 + 办事大厅兜底。

---

## 四、构建

环境：JDK 17、Android SDK Platform 36、Build Tools 34.0.0；`compileSdk = 36`，`targetSdk = 34`。

```bash
# 1. 配置 SDK 路径
echo "sdk.dir=/path/to/Android/Sdk" > local.properties

# 2. 编译
./gradlew assembleRelease

# 产物
app/build/outputs/apk/release/app-release.apk
```

签名配置在 `app/build.gradle.kts`：

```kotlin
signingConfigs {
    create("release") {
        storeFile = file("../keystore/idut-release.jks")
        storePassword = "idutmaterial"
        keyAlias = "idut"
        keyPassword = "idutmaterial"
    }
}
```

仓库内已带一份自签名 keystore（仅用于侧载测试）。要正式分发请换成自己的 keystore，并删除仓库里的示例文件。

---

## 五、目录结构

```
app/src/main/java/com/zhchmmx/idutmaterial/
├── MainActivity.kt          # 单 Activity + Compose 导航
├── LoginActivity.kt         # 账号登录 / 网页登录入口
├── IDUTApp.kt               # 启动时初始化 WebView / CookieManager
├── data/
│   ├── AuthManager.kt       # 登录态判定、skey/TGT 注入、诊断、退出
│   ├── LoginBus.kt          # 登录状态 StateFlow
│   ├── WhistleAuth.kt       # userLoginCas：RSA 加密 + skey/verify/TGT 解析
│   ├── ScheduleRepository.kt # 教务课表抓取：CAS 跳转、Cookie Jar、get-data/datum 解析
│   ├── CardRepository.kt    # 玉兰卡余额：lightapp ecard + 隐藏 WebView 网页同步
│   ├── SportsPlatform.kt    # 体育平台地址、WebVPN 加密、接口签名
│   ├── SportsSessionStore.kt # 体育平台 token/userid/apiBase 落盘
│   ├── SportsRepository.kt  # 校园跑状态：findExeRule + findExtExercise
│   └── ModuleCatalog.kt     # 19 个功能入口与分组
├── ui/
│   ├── Components.kt        # 模块磁贴、列表行、分组标题
│   ├── HomeScreen.kt        # 首页：登录引导 + 常用服务宫格
│   ├── ServicesScreen.kt    # 服务：搜索 + 分类列表
│   ├── MessagesScreen.kt    # 消息：通知/办事/消息中心入口
│   ├── LoginScreen.kt       # 学号密码登录表单
│   ├── ProfileScreen.kt     # 我的：账号、退出、缓存、关于
│   ├── ScheduleScreen.kt    # 原生课表：按周筛选 + 星期分组 + 课程卡
│   ├── CardScreen.kt        # 原生玉兰卡：Material 余额卡 + 网页版切换
│   └── theme/Theme.kt       # Material 3 配色（大工蓝种子 + 动态取色）
├── ScheduleActivity.kt      # 原生课表页入口
├── CardActivity.kt          # 原生玉兰卡页入口
├── CampusRunActivity.kt     # 校园跑原生状态页
├── CampusRunService.kt      # 校园跑后台监测 + 实时更新通知
├── notification/
│   └── CampusRunNotifications.kt # ProgressStyle / promoted ongoing 通知构造
├── web/
│   ├── WebActivity.kt       # WebView 内核：Cookie/上传/下载/UA/多窗口/错误页
│   ├── SportsWebActivity.kt # 体育平台：直连/WebVPN 兜底 + 读取平台登录态
│   └── CardBalanceWebReader.kt # 玉兰卡隐藏 WebView：从官方 H5 文本同步余额
```

---

## 六、已知限制

- 账号登录依赖 `service.m.dlut.edu.cn`，校外网络访问不稳定时请改用网页登录或校园网。
- 连续输错密码会触发学校图片验证码；1.3.6 会在登录页弹窗，输入字母+数字后带同一 `PHPSESSID` 会话重试。
- 课表已改为原生视图；成绩、考试等仍是教务系统 PC 版页面，手机上建议横屏 + 双指缩放。
- 课表抓取依赖 WebView 里有效的 CAS 登录态；如果账号登录返回的 TGT 不含 `sso.dlut.edu.cn`，会提示「需要重新登录」，此时用网页登录一次即可。
- 玉兰卡原生余额优先用账号登录响应里的 `verify`；没有 `verify` 的网页登录态会用隐藏 WebView 从官方 H5 同步。网页版能打开但同步失败时，通常是 H5 结构/登录页变化，可打开网页版核对。
- `lightapp` 玉兰卡接口只返回余额，不返回完整交易流水；充值、流水、挂失都在官方 H5 内完成。
- 玉兰卡 H5 依赖官方 `weishao` UA 标记；如果学校后续改检测方式（例如改查 JS Bridge 或版本号），可能需要再同步官方 APK 的 WebView 注入逻辑。
- 体育平台前端把校内地址写死为 `http://202.118.65.138:8081`；校内直连最稳，校外打开时会自动切 WebVPN。WebVPN 登录成功后的平台页面仍可能受其 JS 内绝对地址影响，原生校园跑接口走独立 WebVPN 路径，不受这层影响；如果网页版登录异常，可先在校内网或已登录 WebVPN 下打开一次。
- 校园跑状态依赖平台返回的 `exercise_run_status`、`running_countdown_time` 等字段；平台接口字段变化时需要同步调整解析。后台监测最长 4 小时，避免长时间占用前台服务。
- Android 16 实时更新需要系统支持 promoted ongoing；Android 16 QPR1 及以上最完整，部分 OEM（如 ColorOS）可能不采纳 AOSP 提升，仍显示普通进行中通知。
- 不同学期/不同培养方案的 `scheduleList` 字段可能有差异；若解析不到，失败页可复制调试信息，或直接点「电脑版网页 / 手机版网页」核对。
- `map.dlut.edu.cn`、`its.dlut.edu.cn` 的部分子页面只对校内网开放，校外打不开是正常的。
- 动态应用列表需要 `verify` 签名，未实现；因此只覆盖 19 个常用入口，其余走办事大厅。
- 消息推送没有接入学校通道，消息需要进入对应系统查看。
- 课表接口按 2026-09 的 DUT 公开适配实测实现，仍需在你的账号与学期上真机确认；若失败，失败页会保留完整的 `datum`/`get-data` 返回供排查。

## 七、免责声明

本项目为个人学习项目，不采集、不上传任何账号信息。账号密码仅通过 HTTPS 提交给大连理工大学官方登录接口（与官方 App 相同的 `userLoginCas`），不写入本地存储；本机只保存学校返回的登录令牌与 Cookie。所有内容、数据、商标归大连理工大学及各业务系统所有。
