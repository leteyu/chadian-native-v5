# 差点忘了 · Android 原生版（v5.0.1）

> 纯原生 Android 学习任务与考试提醒工具：卡片堆视图 + 全部票卡筛选 + 90 天学习统计 + 专注计时 + 本地定时提醒 + 学习通（超星）只读直连同步。
> 应用界面 **不使用 WebView**，全部由原生 View + 120fps Choreographer 弹簧物理引擎绘制；仅在学习通登录 / 安全验证时使用应用内 WebView 展示官方页面。

- 包名：`com.chadianwangle.v5`
- 版本：`5.0.1`（versionCode `501`）
- 系统要求：Android 8.0（API 26）及以上，targetSdk 35
- 语言：Java 11（零第三方依赖，仅使用 Android 平台 API）
- 安装包：`dist/chadianwangle-v5.0.1-native-signed.apk`
- 同步引擎逆向校正说明：`REVERSE_ENGINEERING_REPORT.md`

## 安装包信息

| 项目 | 值 |
| --- | --- |
| 文件 | `dist/chadianwangle-v5.0.1-native-signed.apk` |
| 大小 | 195,085 字节 |
| 签名方案 | APK Signature Scheme v2 / v3（`apksigner verify` 通过） |
| 签名证书 | `CN=ChaDianWangLe, OU=App, O=ChaDian, L=Beijing, ST=Beijing, C=CN`（RSA 2048） |
| 证书 SHA-256 | `38466ed67510aabf5ef6fc07c16a3ac06a66bbd810e35501822aa49ba7c55945` |
| APK SHA-256 | `2ed0f1f779c2aa66c8875055a552278607e3cb9919395bceae5995d941e01aba` |

> 仓库不包含签名密钥 `chadian-release.keystore`；如需重新打包并保持升级覆盖安装，请使用你自己的密钥并替换 `build-apk.ps1` 中的签名参数。

## 功能特性

### 卡片堆（主视图）
- 3D 扇形卡片堆：`CardDeckView` 基于 `Choreographer` 帧同步 + 弹簧物理（`SpringEngine`），支持拖拽甩卡、速度交接、边界橡皮筋与动量投影。
- 6 套虹彩渐变卡片皮肤：星雾蓝、朝霞珊瑚、青柠薄荷、落日琥珀、紫罗兰雾、海盐苍蓝（`ThemeTokens.MESH_SKINS`）。
- 卡片点击后 90° 翻转为详情视图（`CardDetailMorphView`），可快速更新进度（0/25/50/75/100%）、标记完成、专注计时、延后 1 天、置顶、加入日历、编辑与删除。
- 上滑完成任务，支持撤销（浮动 Snackbar + `AppStore.performUndo()`）。

### 全部票卡（列表视图）
- 搜索课程 / 任务 / 考试，按状态（全部、今日、即将截止、考试、已逾期）、学期、类型（作业、考试、章节、练习/测验、讨论、签到、通知、其他）筛选。
- 多种排序（截止时间、创建时间等），支持多选批量删除、批量导出日历、清空已完成。

### 学习统计与专注
- 近 7 天完成趋势柱状图、连续记录天数（90 天本地日志）、分类占比、48 小时临近提醒。
- 25 分钟专注计时对话框（`FocusTimerDialog`），可给当前任务一键 +25% 进度。

### 本地提醒
- `AlarmManager` 每日学习汇总提醒（可设时间）+ 任务截止前提醒（15 分 / 30 分 / 1 小时 / 2 小时 / 3 小时 / 1 天）。
- 设备重启 / 应用更新后由 `ReminderReceiver` 自动恢复全部提醒。
- 同意隐私政策前不注册任何闹钟。

### 学习通（超星）只读同步
- 四种登录方式：官方网页登录（应用内 WebView）、扫码登录、账号密码登录（内存中按官方参数加密直传）、短信验证码登录。
- 直连官方 HTTPS 域名（`*.chaoxing.com` / `*.xuexitong.com`），只读拉取作业、考试、章节、测验、讨论、签到与通知；绝不代签、代答、提交作业或绕过人机验证。
- 遇到滑块 / 安全验证时，在应用内打开学习通官方页面由本人完成验证，验证后自动重试同步。
- 支持前台同步 + `JobScheduler` 后台定时同步（30–1440 分钟可调，默认 60 分钟）。
- 一键断开会话，清除全部学习通 Cookie。

### 数据与隐私
- 全部数据保存在本机 `SharedPreferences`（`chadian_native_v5`），无自建服务器、无账号体系、不上传任何数据。
- 支持通过系统文件选择器导出 / 导入 JSON 备份（SAF，`ACTION_CREATE_DOCUMENT` / `ACTION_OPEN_DOCUMENT`）。
- 首次启动弹出隐私政策与用户协议，同意后才启用提醒与联网能力；设置内可一键清空全部本地数据。

### 界面与交互
- 全面屏 edge-to-edge、刘海与输入法（IME）适配。
- 极简顶栏：左侧齿轮 ↔ 返回箭头变形，中间标题 + 实时同步状态，右侧同步图标（同步时旋转 + 状态点）。
- 底部深色悬浮胶囊 Dock（卡包 / 票卡 / 统计 / 专注），带弹簧滑动指示胶囊与未读红点。
- 底部弹层 `BottomSheetHost`：跟手拖拽关闭、橡皮筋回弹、键盘避让；居中对话框缩放 0.94→1.0。
- 浅色纸感 / 深色墨韵 / 跟随系统三种主题。

## 目录结构

```
chadian-native-v5/
├── app/src/main/
│   ├── AndroidManifest.xml
│   ├── java/com/chadianwangle/v5/
│   │   ├── MainActivity.java              # 主界面装配、顶栏/Dock/Snackbar、同步与权限编排
│   │   ├── core/
│   │   │   ├── AppStore.java              # 状态持久化（SharedPreferences）、撤销、通知已读
│   │   │   ├── DateUtils.java             # 本地时区日期解析与格式化
│   │   │   ├── PrivacyDocs.java           # 隐私政策与用户协议正文
│   │   │   ├── SpringEngine.java          # Choreographer 弹簧物理 / 速度追踪 / 动量投影
│   │   │   ├── TaskLogic.java             # 任务筛选排序、统计、周趋势、分类占比、学习通合并
│   │   │   └── ThemeTokens.java           # 浅色/深色调色板与 6 套虹彩卡片皮肤
│   │   ├── model/AppModels.java           # TaskItem / AppState / AppSettings / MeshSkin 等模型
│   │   ├── service/
│   │   │   ├── ChaoxingHttpClient.java    # 仅信任 *.chaoxing.com / *.xuexitong.com 的 HTTPS 客户端
│   │   │   ├── ChaoxingSyncService.java   # 四种登录方式 + 作业/考试/章节/测验/讨论/签到/通知同步
│   │   │   ├── ReminderScheduler.java     # AlarmManager 每日提醒与截止提醒
│   │   │   ├── ReminderReceiver.java      # 闹钟/开机/应用更新广播接收
│   │   │   └── AutoSyncJobService.java    # JobScheduler 后台静默同步
│   │   └── ui/
│   │       ├── CardDeckView.java          # 3D 卡片堆
│   │       ├── CardDetailMorphView.java   # 卡片 90° 翻转详情
│   │       ├── TaskCatalogView.java       # 全部票卡列表、筛选、多选
│   │       ├── BottomSheetHost.java       # 底部弹层与对话框宿主
│   │       ├── TaskEditorSheet.java       # 新建/编辑任务
│   │       ├── SettingsSheetBuilder.java  # 设置与同步中心（登录、提醒、主题、备份、隐私）
│   │       ├── StatsSheetBuilder.java     # 学习统计
│   │       ├── FocusTimerDialog.java      # 25 分钟专注计时
│   │       ├── ChaoxingWebOverlay.java    # 学习通官方登录 / 安全验证 WebView 浮层
│   │       └── UiKit.java                 # 视图与绘图工具
│   └── res/                               # 图标（vector drawable）、主题、网络安全配置
├── dist/
│   ├── chadianwangle-v5.0.1-native-signed.apk   # 当前版本
│   └── chadianwangle-v5.0.0-native-signed.apk   # 历史版本
├── build-apk.ps1                          # 无 Gradle 的一键打包脚本（aapt2 + javac + d8 + zipalign + apksigner）
├── CHANGELOG.md
└── README.md
```

## 权限说明

| 权限 | 用途 |
| --- | --- |
| `INTERNET` / `ACCESS_NETWORK_STATE` | 仅在同意隐私政策并主动连接学习通或开启后台同步时访问官方 HTTPS |
| `POST_NOTIFICATIONS` | 本地每日学习提醒、截止前提醒、同步到新任务时通知 |
| `SCHEDULE_EXACT_ALARM` | 精确到分钟的本地提醒 |
| `RECEIVE_BOOT_COMPLETED` | 设备重启后恢复提醒 |
| `VIBRATE` | 卡片搓转 / 按钮按压的触感反馈 |

网络安全配置 `network_security_config.xml` 禁止明文 HTTP（`cleartextTrafficPermitted="false"`），仅信任系统证书。

## 重新构建

需要 Android SDK（build-tools 36.0.0、platforms/android-35）与 Android Studio 自带的 JBR（JDK 11+）：

```powershell
powershell -ExecutionPolicy Bypass -File .\build-apk.ps1
```

脚本流程：`aapt2 compile` → `aapt2 link` → `javac --release 11` → `d8` → 写入 `classes.dex` → `zipalign` → `apksigner sign/verify`，产物输出到 `dist/chadianwangle-v5.0.1-native-signed.apk`。若密钥库不存在，脚本会自动生成一个（`CN=ChaDianWangLe`）。

## 免责声明

「差点忘了」是本地学习任务管理工具，并非学习通（超星）官方产品，与运营方无隶属关系。请使用本人合法持有的学习通账号登录；遇到滑块或安全验证时由本人在官方页面完成验证。

## 更新日志

见 [CHANGELOG.md](CHANGELOG.md)。
