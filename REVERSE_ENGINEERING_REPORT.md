# 学习通（超星）逆向分析与 v5 同步引擎修复报告

- 版本：v5.0.1（versionCode 501）
- 目标项目：`chadian-native-v5`（Android 原生，包名 `com.chadianwangle.v5`）
- 日期：2026-12-22
- 范围：学习通只读同步（课程 / 作业 / 考试 / 章节 / 课堂活动 / 通知 / 详情补读）与安全验证处理

## 0. 结论摘要

v5.0.0 原生同步引擎存在若干与学习通官网真实接口不符的缺陷，最严重的是**考试列表接口是 404 死链**、**课堂活动类型映射缺失一半**、**活动任务无跳转链接**、**通知正文里的作业/考试未解析**、**状态判定会把“满分100分/答题时长60分钟”误判为已完成**。本次按官网实测 + v4 JS 引擎（已在真实账号下长期使用）逐项校正，重新编译并签名通过。

## 1. 实测方法与限制

- 使用 `curl --noproxy '*'` 直连（本机代理不稳定，会返回 exit 7）。
- 无真实账号凭据，因此登录态下的响应内容只能依据 v4 引擎已验证的解析逻辑与接口存在性（302/404/200）推断；未登录态可直接验证的响应已逐条记录。
- 无真机/模拟器连接（`adb devices` 为空），运行时冒烟测试未执行；已完成 javac 编译、d8、zipalign、apksigner verify、aapt2 badging 校验。

## 2. 官网接口地图（实测证据）

### 2.1 登录（passport2）

| 接口 | 方法 | 关键参数 | 未登录实测 |
|---|---|---|---|
| `/mlogin` | GET | `fid=-1&newversion=true&refer=` | 200，25103 字节，隐藏字段 `t=true`、`uuid`、`enc`（32 位 hex）、`refer` |
| `/fanyalogin` | POST | `fid=-1&uname=AES&password=AES&refer&t=true&doubleFactorLogin=0&forbidotherlogin=0&independentId=0&independentNameId=0` | 302/JSON |
| `/fanyaloginbycode` | POST | `fid=-1&uname=phone&verCode=encode(AES(code))&refer&doubleFactorLogin=0&independentNameId=0&countrycode=86` | 302/JSON |
| `/createqr` | GET | `uuid&fid=-1` | 无有效 uuid → 302 `passport2-api.../passport403.html` |
| `/getauthstatus` | POST | `enc&uuid` | 200 `{"mes":"验证失败","type":"1","status":false}` |
| `/num/booleanCode` | POST | `key=phone&type=1` | 200 `true`（未超上限）/`alert` |
| `/isPhoneExist` | POST | `phone=` | 302/true/false |
| `/num/phonecode` | GET | `phone&code=&type=1&needcode=true&countrycode=86&validate=&fid=-1` | 403 tengine（缺 cookie/风控） |

AES：`u2oh6Vu^HWe4_AES`（16 字节），AES/CBC/PKCS5Padding，IV=key，Base64 无换行。`login.js?v=20261029` 中 `encryptByAES` 为 CryptoJS AES-CBC Pkcs7，无 Salt。

### 2.2 门户与课程（mooc1 / mooc2-ans）

| 接口 | 方法 | 实测 |
|---|---|---|
| `mooc1-api.chaoxing.com/mycourse/backclazzdata?view=json&rss=1` | GET | 200 `{"result":0,"msg":"请重新登录","status":false,"errorMsg":"请重新登录"}` |
| `mooc1.chaoxing.com/mooc2/work/list` | GET | 302 存在（v4 使用） |
| `mooc1.chaoxing.com/mooc-ans/mooc2/work/list` | GET | 302 存在 |
| `mooc1.chaoxing.com/exam-ans/mooc2/exam/exam-list` | GET | 302 存在（v4 使用） |
| `mooc1.chaoxing.com/mooc-ans/mooc2/exam/exam-list` | GET | 302 存在（镜像） |
| `mooc1.chaoxing.com/mooc-ans/mooc2/exam/examlist` | GET | **404 不存在（v5.0.0 误用）** |
| `mooc2-ans.chaoxing.com/mooc2-ans/mycourse/studentcourse` | GET | 302 存在（v4 使用） |
| `mooc1.chaoxing.com/mooc-ans/mycourse/studentcourse` | GET | 302 存在（镜像） |
| `mooc1.chaoxing.com/visit/stucoursemiddle` | GET | 302 存在 |
| `mooc1.chaoxing.com/visit/courses` | GET | 302 存在 |
| `mooc2-ans.chaoxing.com/mooc2-ans/visit/courselistdata` | GET | 302 存在 |
| `mooc1-api.chaoxing.com/exam-ans/exam/test/examcode/examlist` | GET | 302 存在 |
| `mooc1.chaoxing.com/mooc-ans/work/doHomeWorkNew` | GET | 302 存在 |
| `mooc1.chaoxing.com/mooc-ans/knowledge/cards` | GET | 302 存在 |

### 2.3 课堂活动（mobilelearn）

| 接口 | 方法 | 实测 |
|---|---|---|
| `/v2/apis/active/student/activelist?fid=&courseId=&classId=&showNotStartedActive=0&_=` | GET | 无参数 500；带参数 302 到 `passport2.chaoxing.com/mlogin?...&HASHKEY=1` |
| `/v2/apis/discuss/getTopicDiscussInfo?activeId=` | GET | 200（需登录态/参数） |

活动类型映射（来自 v4 引擎与官网页面路径）：

| activeType | 语义 | 类型 | 页面路径 |
|---|---|---|---|
| 2 / 74 | 签到 / 签退 | sign | `/page/sign/signIn` |
| 5 / 50 | 主题讨论 | topic | `/page/topicDiscuss/student/stu_reply_discuss` |
| 19 | 作业 | work→homework | 由 `content.stuUrl` 给出 |
| 34 / 45 | 通知 | notice | 无固定路径 |
| 42 | 随堂练习 | quiz | `/page/quiz/stu/answerQuestion2` |
| 14 | 问卷 | quiz | `/page/quiz/stu/answerQuestion` |
| 43 | 投票 | quiz | `/page/quiz/stu/answerQvote` |
| 68 | 互动练习 | quiz | `/page/interactivepractice/stu/answerQu` |
| 4 / 11 / 17 / 48 | 抢答 / 选人 / 直播 / 章节 | other | 仅展示 |

### 2.4 收件箱（notice）

| 接口 | 方法 | 实测 |
|---|---|---|
| `notice.chaoxing.com/pc/notice/getNoticeList` | POST | 302 存在；form：`type=0&notice_type=0&lastValue=&sort=0&folderUUID=&kw=&startTime=&endTime=&gKw=&gName=&year=&tag=&fidsCode=&filterSenderPuids=&filterTags=` |
| `notice.chaoxing.com/pc/notice/index` / `myNotice` | GET | 302 存在 |

## 3. v5.0.0 缺陷清单与修复

### 3.1 接口地址
| 缺陷 | 位置 | 修复 |
|---|---|---|
| 考试列表用 `/mooc-ans/mooc2/exam/examlist`（实测 404） | `ChaoxingSyncService.EXAM_COURSE_LIST_URL` | 改为 `https://mooc1.chaoxing.com/exam-ans/mooc2/exam/exam-list` |
| 章节用 mooc1 路径 | `CHAPTER_URL` | 改为 v4 主路径 `https://mooc2-ans.chaoxing.com/mooc2-ans/mycourse/studentcourse` |
| 作业用带 `mooc-ans` 前缀 | `WORK_LIST_URL` | 改为 `https://mooc1.chaoxing.com/mooc2/work/list` |
| 通知 referer 用 `myNotice` | `NOTICE_REF_URL` | 改为 `https://notice.chaoxing.com/pc/notice/index` |

### 3.2 课堂活动
- 补全 `kindOfActiveType`：74/50/19/34/45/68/43/4/11/17/48；补 `kindNameOfActiveType`、`activePagePath`、`sourceKindOfActive`。
- 活动链接：优先 `act.content` JSON 的 `stuUrl`；否则用 `activePagePath` 拼 `https://mobilelearn.chaoxing.com{path}?courseId=..&classId=..&activeId=..&fid=..`；主题讨论（50）无链接时调 `getTopicDiscussInfo`（预算 8 次）拼 `groupwebDomain/course/topicDiscuss/info?...`。
- 活动请求 Referer 改为带 `courseid/clazzid/cpi` 的课程页 URL。
- 活动列表返回非 JSON 且落到 passport 时抛 `AuthExpiredException`，不再静默返回空。

### 3.3 状态判定
- 删除 `isWorkDone` / `isExamDone` 的粗糙 `.*\d+分.*` 判定，统一改用 `TaskLogic.isWorkDoneStatus` / `isExamDoneStatus`（排除“未交/未完成/未提交/待提交”，排除“满分/赋分/分钟”）。
- `mergeChaoxingTasks` 改为 v4 语义：按 id → url → `sourceKind|courseKey|title` 匹配；`manualOverride` 保留旧字段并仅补空 URL；保留 `pinned/customSkinId/createdAt`；`complete` 时删除已扫描课程中消失的旧任务（考试保留）；ignored 过滤；用 `isPlatformDone` 校正完成态。

### 3.4 时间解析
- `parseChaoxingDue` 优先“结束时间/截止时间/结束/截止”，无关键词时取最后一个“至”之后的日期；含“开始”且无“结束/截止”时忽略；短日期 `MM-dd HH:mm` 处理跨年 ±180 天；支持“剩余 X 天 X 小时 X 分”推算。
- 新增 `parseExamStart` 解析“开始时间”。
- 通知时间支持数字/日期串；`parseNoticeFacts` 解析课程名称/作业名称/试卷名称/考试名称/开始/结束/考试时间区间/时长/提示状态。

### 3.5 通知与邮件任务
- `extractNoticeUrl` 支持 `attachment` JSON、`url/linkUrl/link/jumpUrl/jumpLink/targetUrl/href`、content 中 href 与裸链；仅接受可信 HTTPS 域。
- `harvestNoticeTasks` 支持 `workorexam=exam/work`、`dowork/workid//work/`、`quiz/answerquestion` 规则；按 `taskrefId/workId/examId` 去重；提取课程名、起止时间、提示状态与成绩；`publishedAt` 取通知时间。
- 新增 `enrichLinkedTasks`（最多 18 次）：对来自邮件或状态未定的作业/考试/练习补读详情页，解析“作业状态/提交状态/考试状态/作答状态/当前状态”与成绩（`extractScoreLabel`）。

### 3.6 冷课休眠与鉴权探针
- 新增 v4 状态机 `restNext`：`streak/since/resting/newest/warm`，连续 3 次空扫描且跨度 ≥7 天进入 resting；90 天无新任务标 cold；150 天无白名单任务维持 cold；7 天内不重复探测活动；`mailAlive` 判断通知是否覆盖课程，冷课有邮件时不走轻量探测。
- 连续 3 次鉴权失败 → `probeOnline(true)` 三态探针（true/false/null）复核，仅 `false` 才判 `authExpired`。
- 课程间间隔 1800ms + 随机 0–600ms。
- 新增 `SyncResult.skippedCourses`。

### 3.7 安全验证（9010 / 滑块 / 202 / 401 / 403 / 429）
- `ChaoxingHttpClient`：
  - `SECURITY_BLOCK_TEXT` 去掉裸 `9010`，新增 `SECURITY_BLOCK_9010`（9010 必须伴随“验证/验证码”），避免正常页面误判。
  - `LOGIN_PAGE_TEXT` 扩充“请登录/未登录/重新登录”，新增脚本跳转 `location.href/replace/assign` 与 `<meta refresh>` 检测。
  - 重定向 hop 链式更新 `Referer`（`currentReferer = currentUrl`）。
  - 202 → `SecurityBlockException(cooldown202=true)` 冷静 15 分钟；401 → `AuthExpiredException`；403/429 → 安全拦截。
- `getVerifyTargetUrl`：非 POST-only 的被拦截 URL 直接加载（可渲染官方 9010 验证页），POST-only（getNoticeList/getauthstatus/fanyalogin/fanyaloginbycode/booleanCode/isPhoneExist）回退到 `notice.../pc/notice/index`、`mooc1.xuexitong.com/visit/courses`、`mooc1.chaoxing.com/visit/courses`。
- `ChaoxingWebOverlay.probeVerifyPage`：9010 需伴随“验证”才判 blocked；`!stillBlocked && looksRealPage && hasAuthCookies()` 时自动关闭并 flush Cookie。
- 登录（密码/短信/扫码）遇到安全验证文案直接提示改用官方网页登录，不尝试绕过滑块/人机验证。

### 3.8 其他
- `fetchCourses` 增加脚本跳转跟随、`extractCoursesHtml` 支持 `data-course-url` 与内嵌 JSON 对象。
- `fetchChapter` 识别“暂无章节任务点/暂无任务点/未开放章节”，权限错误单独提示。
- `fetchAccountExams` 保留 `cells>=6` 并解析开始时间/截止时间。
- `MainActivity` 同步摘要显示休眠跳过课程数。
- 版本升至 5.0.1（manifest versionCode 501、AppModels.APP_VERSION、build-apk.ps1 产物名）。

## 4. 合规边界

- 仅只读同步；仅访问 `*.chaoxing.com` / `*.xuexitong.com` HTTPS；不代签、不代答、不提交作业、不绕过人机验证。
- 遇滑块/9010/202 时停止自动请求，由用户在应用内 WebView 完成官方验证后恢复。
- 通知/邮件任务仅作为提醒来源，不自动提交任何内容。

## 5. 验证记录

```
[3/6] Compiling Native Java sources...           通过（仅 deprecation 提示）
[4/6] Converting bytecode to DEX with d8...      通过
[5/6] Packaging classes.dex & zipaligning...     通过
[6/6] Signing APK with apksigner...
Verifies
Verified using v2 scheme (APK Signature Scheme v2): true
Verified using v3 scheme (APK Signature Scheme v3): true
NATIVE APK BUILD SUCCESSFUL: dist\chadianwangle-v5.0.1-native-signed.apk
```

```
package: name='com.chadianwangle.v5' versionCode='501' versionName='5.0.1'
minSdkVersion:'26' targetSdkVersion:'35'
Length: 195085
```

未执行：真机/模拟器安装与登录态端到端同步（`adb devices` 为空，且无真实账号凭据）。

## 6. 已知限制与后续

1. 未登录态无法验证登录后的 JSON 字段细节，若官网字段有变动需按实际响应微调解析别名。
2. `DateUtils.toLocalIso` 输出本地无时区串；官网时间为北京时间，设备非 UTC+8 时可能有偏移，后续可加北京时间→本地转换。
3. `mobilelearn` activelist 的 `HASHKEY` 参数在 302 后由 passport 追加；若后续官网强制校验，需要从重定向 URL 中提取并回带。
4. 建议在真机用真实账号做一次“深度同步”，核对作业/考试/活动/通知数量与官网一致。
