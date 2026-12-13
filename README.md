# My大工（HarmonyOS NEXT）

大连理工大学非官方校园客户端的 **HarmonyOS NEXT（ArkTS / ArkUI）原生版本**。

本项目移植并重构自上游开源项目 [zhchmmx/my-dut](https://github.com/zhchmmx/my-dut)，在完整保留校园核心功能的基础上，结合鸿蒙原生能力新增了**盘锦校区校园网自助**、**独立原生虚拟卡**、**桌面服务卡片**、**桌面长按快捷入口**、**自定义课表编辑**与**鸿蒙动效外观**等特性。

> **说明**：本仓库 `main` 分支当前维护 HarmonyOS NEXT 工程，可直接用 DevEco Studio 克隆打开；历史 Android / KMP 提交与上游 PR 分支（如 `fix/panjin-network-kmp`）仍完整保留在对应分支与 Git 历史中。

---

## 核心功能

### 认证与双校区支持
- **统一身份认证**：支持账号密码登录与网页登录，自动维护 `skey` / `CASTGC` 会话并无感续期。
- **双校区校园网自助**：同时支持**凌水主校区**与**盘锦校区（锐捷自助中心 `pjrz.dlut.edu.cn`）**的流量、网费查询、SSO 自动恢复与直达充值。

### 课表、考试与提醒
- **原生课程表**：按周查看课程、支持手动添加/编辑/删除课程与冲突覆盖，内置深浅色高对比度色板。
- **日历与提醒**：支持将课程表与考试安排同步至系统日历，并可自定义课前提前提醒时间。
- **桌面服务卡片**：提供原生课表卡片与校园卡余额卡片，桌面直接查看当前与下节课程。

### 玉兰卡与原生虚拟卡
- **独立原生虚拟卡**：重写二维码获取与刷新逻辑，无需跳转网页版，支持会话自动恢复与后台静默无闪烁续码。
- **全端余额联动**：首页、玉兰卡页、虚拟卡页余额实时同步。
- **直达充值与完整服务**：支持微信、支付宝等全支付方式直达充值，并保留玉兰卡全部功能入口。

### 首页与鸿蒙原生交互
- **常用服务自定义**：首页常用服务支持长按拖拽排序与一键增删；服务页支持长按任意服务直接固定/移出首页。
- **应用图标长按快捷方式**：桌面长按 App 图标直达**虚拟卡**、**扫一扫**、**课程表**。
- **原生下拉刷新与外观定制**：首页、消息、玉兰卡、校园网均支持原生下拉刷新；支持深浅色主题、自定义背景图/纹理着色、粒子特效与官方应用图标加载。
- **内置应用承载**：成绩、图书馆、办事大厅、体育平台、智慧学工等校园服务内置 Web 容器直连与自动注入会话，内置扫码与诊断信息导出。

---

## 目录结构

```text
.
├── AppScope/                       # 应用全局配置（bundleName、版本号、图标）
├── entry/
│   └── src/main/
│       ├── module.json5            # 权限、Ability、FormExtension 与桌面快捷方式配置
│       ├── ets/
│       │   ├── data/               # 认证、课表、成绩、玉兰卡、虚拟卡、校园网、消息、设置仓库
│       │   ├── entryability/       # 主 Ability 与全局状态初始化
│       │   ├── notification/       # 系统日历同步与课前提醒管理
│       │   ├── pages/              # 主入口页（Index）
│       │   ├── ui/                 # 原生页面（首页、课表、玉兰卡、虚拟卡、充值、网络、服务、消息、设置等）
│       │   ├── utils/              # 加解密、HTTP/Cookie、KV 存储、路由总线
│       │   ├── web/                # 静默认证 WebView 容器、脚本注入与扫码桥接
│       │   └── widget/             # 鸿蒙桌面服务卡片（课表卡 / 校园卡）
│       └── resources/              # 图标、主题资源与快捷方式配置
├── build-profile.json5             # 工程构建与 SDK 版本配置
├── hvigorfile.ts                   # Hvigor 构建脚本
└── oh-package.json5                # OHPM 依赖配置
```

---

## 开发与编译

### 环境要求
- **IDE**：DevEco Studio（含 HarmonyOS NEXT SDK `26.0.1` 及以上）
- **设备**：HarmonyOS NEXT 真机（支持 `phone` / `tablet` / `2in1`）

### 编译与安装步骤
1. 克隆仓库并用 **DevEco Studio** 打开项目根目录：
   ```bash
   git clone https://github.com/Resuccess200/my-dut.git
   ```
2. 配置签名（仓库不包含 `.sign/` 私有签名证书）：
   - 在 DevEco Studio 中打开 **File → Project Structure → Project → Signing Configs**。
   - 连接已开启开发者模式的真机，勾选 **Automatically generate signature** 登录华为开发者账号生成调试签名。
   - 如需自定义包名，可按需修改 `AppScope/app.json5` 中的 `bundleName`。
3. 点击 DevEco Studio 运行按钮，或使用命令行构建并安装：
   ```powershell
   hvigorw assembleHap --mode module -p product=default -p debuggable=true
   hdc install -r entry/build/default/outputs/default/entry-default-signed.hap
   ```

---

## 权限说明

| 权限 | 用途 |
| :--- | :--- |
| `INTERNET` / `GET_NETWORK_INFO` | 访问校园网、教务、玉兰卡、消息等校内接口与网页 |
| `CAMERA` | 校园服务与玉兰卡内置扫一扫 |
| `READ_CALENDAR` / `WRITE_CALENDAR` | 同步课程表与考试日程至系统日历 |
| `PUBLISH_AGENT_REMINDER` | 课程与考试代理提醒 |
| `APPROXIMATELY_LOCATION` / `LOCATION` | 校内网页定位能力桥接 |
| `VIBRATE` / `KEEP_BACKGROUND_RUNNING` | 扫码反馈与后台数据刷新 |

---

## 致谢与免责声明

- 致谢上游项目 [zhchmmx/my-dut](https://github.com/zhchmmx/my-dut) 提供的接口分析与设计思路。
- 本项目为非官方客户端，与大连理工大学无任何隶属关系，所有数据均直接来自学校官方系统，凭据仅存储于本地设备，仅供个人学习与自用。
