# 开发日志 (DEVLOG)

## 2026-12-03：修复 Qwen 返回 200 但识图结果格式异常（AI_RESULT_INVALID）

- 官方文档核实（2026-12-03）：[深度思考](https://help.aliyun.com/zh/model-studio/deep-thinking)确认 Qwen3.7-Flash 是混合思考模型且**默认开启思考**；OpenAI 兼容 HTTP 请求的 `enable_thinking` 为顶层参数，`true` 开启、`false` 关闭；思考内容通过 `reasoning_content` 返回，正式回答通过 `content` 返回。[DashScope API 参考](https://help.aliyun.com/zh/model-studio/qwen-api-via-dashscope)确认 `enable_thinking` 为顶层可选参数、`finish_reason` 与响应字段结构。
- 诊断：未调用 user1（今日 5/5 未重置）；仅使用 `mock_openid_user2` 和其演示资产 `assetId=16`。修复前 8091 真实调用返回 **HTTP 200、10.078 秒**，title/description 分别 5/39 字符，分类“生活用品”，没有复现 `AI_RESULT_INVALID`。因此没有触发“仍失败再直连 DashScope”的分支，也未额外重试；这次成功只能证明该次 `message.content` 是可被旧解析器读取的字符串，不能反推用户遇到的失败一定是数组或空内容。默认思考开启仍是高风险因素，旧解析器也不兼容数组/围栏/empty/length。
- 请求修复：`AiController` 增加 `enable_thinking:false`、`max_tokens:1024`，提示词强化为“只返回一个 JSON 对象，不要 markdown 代码块、不要解释、不要思考过程，字段仅 title/description/category”。
- 解析修复：兼容 `message.content` 字符串或文本 part 数组；剥离 ```json 围栏；截取首个 `{` 到最后一个 `}`；校验 title/description 非空，category 白名单外归为“其他物品”。`finish_reason=length`、空内容或只有 `reasoning_content` 返回安全错误 `AI_RESULT_INCOMPLETE`；只有无法解析成 JSON 对象时才返回 `AI_RESULT_INVALID`；失败只记录 `contentKind/contentLength/finishReason/reasoningLength/hasBrace`，不记原文、照片、Key。`utils/api.js` 同步接受新 reasonCode。
- 测试：`AiControllerTest` 16 项通过，覆盖字符串 JSON、数组 content、markdown 围栏、空内容、只有 reasoning、`finish_reason=length`、非法 JSON 和有效 JSON，并断言请求含 `enable_thinking=false` / `max_tokens=1024` 且不泄露内容或 Key。全量后端 `mvn --offline --batch-mode verify` **BUILD SUCCESS**，Surefire **239** + Failsafe **6** = **245** 项，0 失败/错误/跳过；前端 `node --test tests/*.test.mjs` **190 项通过**。重建 JAR **34,293,671 字节**，SHA-256 **`ef5e7cee3f90836a0957b8e16bdfff24aba97fab951680a39ab8f974f0507e77`**。
- 修复后真实验证：重启 8091 为上述 JAR 后，user2 + assetId=16 一次调用 **HTTP 200、3.156 秒**，title/description 分别 7/42 字符，分类“生活用品”，无错误 code；未自动重试。8091 `/api/items` 返回 total=7、首图 assetId=10。用户原失败（user1/其他图）未复现，下一次失败将由安全结构日志定位。
- 未改 `.env.local`、user1 的 `ai_usage` 或用户照片；未提交/推送/部署。未验证：用户原始失败的具体 `contentKind/finishReason`、真机回填与所有新形态；本次真实验证只证明 user2 演示图在新参数/解析下成功。

## 2026-12-03：视觉精修（B1 修复 / 字体栈 / 线性图标 / 对比度与触控）

- B1 修复：评审确认 `images/publish-active.png` 是纯 `#5B5BD6` 实心圆角块，加号不可见。新增可重复运行的 `scripts/generate_ui_icons.py`（本机 Pillow 11.3.0，无网络/新依赖），按 24×24 网格、2 单位描边、圆角线帽、透明底绘制；6 张 tab 图标统一为 81×81 RGBA 线条图，常态 `#6B708F`、选中 `#5B5BD6`，发布图标为圆角方框 + 加号。重绘前 `publish-active` bbox 透明像素占比约 **11.4%**（实心块），重绘后约 **41.8%**；其余选中图标为 45.2%（home/compass）与 65.0%（mine/user）。`tests/tab-icons.test.mjs` 新增 bbox 内透明像素 >20% 断言：临时替换为实心块时实际失败（“发布 selected icon looks like a solid block”）；另以缺少加号的中空圆角方框验证中心加号断言失败（“发布 selected icon is missing its plus mark”），均恢复线条图后通过。`scripts/generate_tab_icons.py` 改为兼容入口，防止旧实心图再生。
- 字体：`app.wxss` 字体栈改为 `-apple-system, BlinkMacSystemFont, "SF Pro Text", "PingFang SC", "HarmonyOS Sans SC", "MiSans", "Microsoft YaHei", sans-serif`，不加载在线字体；全局正文 400 / line-height 1.55，标题保持 600–700，大段中文行高收敛到 1.5–1.6；统计数字 `font-variant-numeric: tabular-nums` 并收紧字距。未大幅改字号。
- 图标体系：`scripts/generate_ui_icons.py` 生成的 96×96 PNG 位于 `images/icons/`，按需输出灰/紫/白变体；覆盖 shield-check、clipboard-check、file-text、message-circle、bell、user、trash-2、alert-circle、clock、search、arrow-up-right、plus、image、x、chevron-right、sparkles 等。菜单、空态/错误/加载、图片占位、认证、删除/关闭、返回箭头均改为 `<image>`；`pages/index/index` 搜索框保留原 CSS 放大镜几何与 88rpx 输入高度。没有使用 emoji、在线图标库或外部字体。
- 对比度与触控：时间/元信息改用 `#6B708F`，次要文字 `#5F6480`；标签前景加深为 `#9C4F1E` / `#1F6F4C` / `#4F46D6`；Hero 小标题改白色，已结束状态加深，未读底色改 `#C24A3F`。`my-publish.action-item`、`applications.item-state-retry`/`renew-link`、`index.empty-btn`、`mine.profile-sheet-close`、`detail.detail-review-link`、`auth.state-retry` 等触控目标补至 ≥88rpx；menu 图标由 `nth-child` 改为认证/审核/申请/私信/通知/昵称/清缓存显式 modifier class。
- 测试：`node --test tests/*.test.mjs` **190 项通过**，0 失败/跳过；硬门槛 page-contract 15、ui-legibility 8、tab-icons 1、package-boundary 4、page-loading 108，合计 **136 项通过**。新增线性图标空心断言、次要触控目标断言，并让 package-boundary 显式纳入 `images/icons/` 与 WXML 图标引用检查。未改后端、API、AI、`.env.local`、runtime-config 或 private config。
- 未验证：未做微信开发者工具实际渲染截图，也未做真机 DPR、窄屏、安全区与真实观感确认；线条图标在设备上的发丝粗细、对比度与 `nth-child` 移除后的菜单颜色仍需复看。未提交／推送、未部署。

## 2026-12-03：小程序视觉改版（浅紫渐变 / 白色卡片 / 胶囊控件）

- 设计语言：全局背景 `#F2F3FF → #FAF9FF`；主色 `#5B5BD6`（辅紫 `#6C63FF`），正文 `#1F2340`，次要 `#7B7F9E`；白色卡片 30rpx 圆角、`rgba(31,35,64,.06)` 柔和阴影；辅助色蓝 `#7C9CFF`、橙 `#FFB26B`、绿 `#4CC38A`。大数字 56–64rpx、标题 34–40rpx、正文 26–28rpx、辅助 24rpx；分段控件为浅灰紫轨道 + 白色选中药丸，按钮为紫色胶囊或浅紫胶囊。
- 页面范围：`app.wxss` 定义背景与通用卡片／按钮／标签；`app.json` 的窗口与 tabBar 改为浅紫背景、紫色选中态；发现页保持标题、搜索、寻物／招领切换、分类筛选、卡片、加载更多、空态与下拉刷新结构不变，仅换肤；详情、发布、我的、消息中心、私信列表、聊天、我的发布、我的申请、收到的申请、认证、认证审核均重做配色、卡片、间距与控件外观，字段、入口、事件、状态与文案含义未变。
- 细节：发现页搜索框保留原放大镜 CSS 几何与 88rpx 输入高度；审核页和发布页等触控按钮维持 ≥88rpx；我的发布缩略图仍为 172rpx 绝对定位；聊天气泡保持 `max-width: 100%` 与 `word-break: break-all`。移除认证页提示标题中的 emoji，改为纯 CSS 圆形 “i” 标识；页面图标继续使用文字字符或 CSS 绘制。6 个 tabBar PNG 由原图纯色重绘为 `#7B7F9E`（未选中）与 `#5B5BD6`（选中），仍为 81×81 RGBA 且内容非空。
- 检查：`node --test tests/*.test.mjs` **188 项通过**，0 失败；页面契约、可读性、tab 图标、包边界、页面加载等门槛均通过。未改后端、API、AI 逻辑、`.env.local`、runtime-config 或 private config，未新增依赖、迁移或外部图标库。
- 未验证：本轮未做微信开发者工具实际渲染截图，也未做真机与窄屏视觉确认；颜色对比、渐变、`nth-child` 图标底色和长文本换行仍需在开发者工具／真机复看。未提交／推送、未部署。

## 2026-12-03：识图提供方从智谱 GLM 切换为 Qwen3.7-Flash（阿里云百炼）

- 官方文档核实（2026-12-03）：[OpenAI Chat 兼容](https://help.aliyun.com/zh/model-studio/compatibility-of-openai-with-dashscope)确认 `POST https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions`（国际站 `dashscope-intl.aliyuncs.com`）、`Authorization: Bearer $DASHSCOPE_API_KEY`，响应文本为 `choices[0].message.content` 字符串；文档同时建议新项目使用业务空间专属域名，但旧域名仍可用，本应用按安全口径只放行两个 DashScope 域名。[图像与视频理解](https://help.aliyun.com/zh/model-studio/vision)确认 OpenAI 兼容 `messages[].content` 的 `{"type":"image_url","image_url":{"url":"data:image/jpeg;base64,..."}}` Data URL；[qwen3.7-flash](https://help.aliyun.com/zh/model-studio/qwen3-7-flash)确认别名 `qwen3.7-flash` 与快照 `qwen3.7-flash-2026-07-15`、图像输入/文本输出；[错误码](https://help.aliyun.com/zh/model-studio/error-code)确认 400 `DataInspectionFailed`／`data_inspection_failed`、401 `invalid_api_key`、403 `access_denied`／欠费、404 `ModelNotFound`、429 `Throttling.RateQuota`／`limit_requests` 与 `Throttling.AllocationQuota`／`insufficient_quota`、5xx `InternalError`／`ServiceUnavailable`。
- 配置：`application.yml` 删除 `zhipu` 块，改为 `qwen.api-key=${DASHSCOPE_API_KEY:}`、`qwen.model=${QWEN_MODEL:qwen3.7-flash}`、`qwen.base-url=${QWEN_BASE_URL:https://dashscope.aliyuncs.com/compatible-mode/v1}`；保留 `AI_ENABLED`、`AI_DAILY_LIMIT`。旧 `ZHIPU_API_KEY`／`ZHIPU_MODEL` 不再使用，需撤销／轮换。
- 后端：新增 `QwenEndpoint` 统一校验 HTTPS、host 仅 `dashscope.aliyuncs.com`／`dashscope-intl.aliyuncs.com`、路径 `compatible-mode/v1`、443/无端口，并生成 `/chat/completions`；`AiController` 读取 `qwen.*`，连接 5s／读取 30s，请求仍只含固定提示词 + 本人受控物品图 Data URL，模型格式校验保留；错误改为 DashScope 白名单：超时/IO/5xx、401/403/404、400 data_inspection、429 频率/额度/权限/未知，错误日志只记 HTTP 状态与规范化白名单 code 或 `unknown`。`ProductionConfigValidator` 启用 AI 时要求 `DASHSCOPE_API_KEY`，并始终校验 `QWEN_BASE_URL` 白名单；错误只报配置名。
- 前端：`pages/publish/publish.js` 确认弹窗接收方改为“通义千问（阿里云百炼）”，弹窗失败提示“未向通义千问（阿里云百炼）发送照片”；reasonCode 逻辑不变。测试结束仍在 45 秒客户端上限。
- 测试：`AiControllerTest` 15 项、`AiHttpIntegrationTest` 9 项、`ProductionConfigValidatorTest` 42 项、`ProductionEarlyValidationTest` 22 项及生产启动测试全部通过；覆盖 endpoint/Bearer/model/Data URL、401/403/404、400 内容审核、429 频率/额度/权限/未知、5xx、超时、非法 base URL、缺 Key 提前拒绝和不泄露正文/Key。全量前端 188 项通过；`mvn --offline --batch-mode verify` BUILD SUCCESS，Surefire 238 + Failsafe 6 = 244 项，0 失败/错误/跳过；JAR 34,289,538 字节，SHA-256 `662e801b06cf7aa5e80b0d3c95d32afa04d14514480394cadeb50b3e3fe7ec70`。
- 未调用真实百炼 API：`DASHSCOPE_API_KEY` 尚未填入 `.env.local`，未读取或使用旧 Key；真实识图、内容审核提示、小程序回填与真机仍待 Key 就绪后用无隐私演示图验收。未新增依赖/迁移，未改 `.env.local`、runtime-config 或 private config，未提交/推送、未部署。

## 2026-12-02：业务可靠性审计修复（P1-A / P2-A~F）

- P1-A 重新开放/批准一致性：`ItemController.reopen` 调 `ApplicationService.closeAcceptedByItemId`，把该物品所有 accepted 申请改为 closed、逐条发送含物品标题的“申请已关闭”通知，再关闭旧会话并回到 active；`ApplicationServiceImpl.handle` 批准后防御性关闭其它 accepted 申请（通知）并关闭旧 open 会话，再建本次会话；同一申请人因 `uk_application_once` 仍不能再次申请（400）。新增/扩展 WorkflowIntegrationTest 覆盖 accept→reopen、通知、旧会话 closed、同申请人 400、新申请人 accept 后全库仅 1 条 accepted，以及异常遗留 accepted 的防御性关闭。
- P2-A 私信已读游标：`ConversationServiceImpl.markRead` 先校验消息属于会话，再取 `id <= messageId AND sender_id <> userId` 的最大消息 ID；不存在则成功 no-op；只把该值交给 GREATEST。`pages/chat/chat.js` 新增 `lastIncomingMessageId`，load/refresh/jumpToLatest 不再取最后一条消息，而是最后一条对方消息。后端 HTTP 测试验证自己的最新消息只推进到上一条对方消息、旧回执不推进、最后一条对方消息清零、无对方消息 no-op；前端新增对应回归。
- P2-B 全部已读截止：`POST /messages/read-all` 改为 `{maxId}` 正整数必填；SQL 限定 `receiver_id=? AND is_read=false AND id<=?`；前端按已加载消息最大 ID 传参，无消息不发请求。HTTP 测试验证截止后新通知保持未读、非法 maxId 400；前端测试验证 maxId 与空列表不发请求。
- P2-C 通知分页：`MessageServiceImpl.findByReceiverId` 增加 `id DESC` 次级排序；新增 `MessageServiceOrderTest` 与同秒三条跨页不重复/不丢失 HTTP 回归。
- P2-D 公开路径与 404：`JwtAuthInterceptor` 评论公开路径改为精确 `GET /api/comments/item/[0-9]+`；`GlobalExceptionHandler` 对 `NoResourceFoundException` 返回 404 JSON。HTTP 测试验证 `/comments/item/1/extra`、非数字 ID 不再匿名放行，带认证未知路径 404。
- P2-E 历史数据边界：`ItemController.redactPublicText` 对 category 遮盖手机号；`GET /items/{id}` 对 status 缺失返回 404；`pages/detail/detail.js` 对缺失/非法 expireAt 的 `canRenew` 与 my-publish 一致（invalid 视为可延期）。后端与前端测试覆盖。
- P2-F 关闭申请通知：`ApplicationServiceImpl.closePendingByItemId` 改为查询 pending 后逐条 closed 并发送“申请已关闭”系统通知（结案/删除路径），不改变自然过期策略。Workflow 测试覆盖结案与删除两条路径。
- 先失败后通过：修复前实际复现 14 项失败——HTTP 4（read 边界、no-op、read-all、路径/404）、Workflow 5（reopen、防御 accept、pending 通知、category/status、同秒分页）、MessageServiceOrder 1、前端 4（chat 对方消息、messages maxId/空列表、detail expireAt）。日志 `backend/target/backend-before-fix*.log`、`frontend-before-fix.log`；修复后针对性 43 项通过，日志 `backend-after-fix-focused.log`、`frontend-after-fix.log`。
- 全量：前端 188 项通过；`mvn --offline --batch-mode verify` BUILD SUCCESS，Surefire 221 + Failsafe 6 = 227 项，0 失败/错误/跳过；JAR 34,286,770 字节，SHA-256 `6ae3d19469de39bb47d308d55cf0cf7162cd59d4b5667231f817a05bb80b1b10`（从 `2a330be` 重建的当前产物；JAR 含时间戳，同源码重建可能不同）。
- 隔离真实 HTTP 冒烟：临时 MySQL + 临时媒体目录启动新 JAR，33 步全部通过（`backend/target/audit-smoke.log`，`AUDIT_SMOKE_OK`）；覆盖发布→申请→批准→双方私信/已读边界→重新开放→同一申请人 400→第三用户申请/批准→结案→read-all 截止与新增未读→评论路径/未知 404。只读核对会话游标最终 publisher_read_id=3（最后一条对方消息），未写用户 `example_db`；临时容器与媒体目录已删除。
- 本期规则与文档：同一用户同物品同类型仅一条申请，被拒/重新开放后不能再次申请；自然过期不关闭 pending，续期后可继续处理；新评论不发系统通知（种子 `comment_notice` 仅演示）。同步 API/README/backend README/QA/RELEASE_READINESS/DEPLOYMENT/DEPENDENCY_AUDIT。未新增依赖或迁移，dev 演示图片与刷新逻辑未改。
- 未验证：真实微信登录、双账号真机与页面视觉、真实智谱、生产 HTTPS/域名、生产图片卷与备份、最终小程序包、远端 CI。未提交/推送、未部署、未调用真实平台。

## 2026-12-02：dev 演示帖接入受控图片（ImageGen 素材）

- 新增 `DemoSeedCatalog` 统一 7 条演示帖的发布者/类型/标题/描述/地点/图片文件名；`DataInitializer` 继续按完整文本唯一行续期。新增 dev-only `DemoMediaInitializer`（`@Order(1)`，在种子/续期之后）为 7 条演示帖各补 1 张图片：查询完整文本唯一行，若 `items.images` 已是正整数 JSON 数组则跳过；否则按 `demo/<文件名>` 查找或创建 `media_assets`（owner=发布者、purpose=item、is_public=true、contentType/size/width/height），文件落盘到 `MEDIA_UPLOAD_DIR/demo/`，并把 `items.images` 写成 `[assetId]`。按 storage_key 复用，重启不重复插入/复制；U盘、篮球、用户新建物品不做图片关联；`prod` 无该组件。
- 图片素材：7 张由内置 ImageGen 生成（未使用图库原图），无人物、真实证件、姓名/学号、车牌、品牌标识或水印；生成后裁掉工具右下角“AI 生成”标记，统一转 JPEG（quality 82、progressive）并去除 EXIF/GPS/设备/时间元数据，1024×960、61–158 KB。资源在 `backend/src/main/resources/demo-media/`，来源/生成方式/许可见 `SOURCES.md`；学生证为无真实信息的通用卡面示意。
- 测试：新增 `DemoMediaInitializerIntegrationTest` 3 项（Testcontainers dev + 隔离 MySQL + MockMvc）：① 全新库 7 条可见帖各有 1 个公开 JPEG 资产、文件存在、`/api/items` 与详情返回 images、`/api/assets/{id}/content` 200；② 二次启动资产 ID/行数/文件时间不变；③ 已有合法受控图片不覆盖，空数组/旧 URL 才补图。另新增 `DemoMediaAutoStartupIntegrationTest` 1 项，不手工调用 initializer，只验证全新库首次启动的自动顺序。`ProductionStartupIntegrationTest` 增加 prod 无 `demoMediaInitializer` Bean、`media_assets=0`、未创建 `demo/` 文件的断言。CI 必跑清单加入两个 dev 媒体的 Testcontainers 测试。
- 启动顺序缺陷与修复：首次自动启动测试在未标注 `DataInitializer` 顺序时失败（7 条 active 但 0 图；Spring 对无 `@Order` 的 runner 使用最低优先级，`@Order(1)` 的媒体组件反而先执行）。为 `DataInitializer` 补 `@Order(0)` 后自动启动测试通过；前后日志 `backend/target/demo-media-autostart-before-order-fix.log` / `...after-order-fix.log`。手工调用 initializer 的测试无法捕获该问题，因此保留独立自动启动回归。
- 本机 example_db 实测：7 条演示帖分别关联资产 ID 10–16，`/api/items` 返回 images，7 个内容接口均 200 且字节数与文件一致；U盘仍 deleted、篮球仍 resolved、id=10 用户后建“学生证”保持 expired（其既有 `[1]` 图片未被覆盖）。重启 8091 后资产 ID 与文件时间不变。
- 全量回归：`mvn --offline --batch-mode verify` 最终 BUILD SUCCESS，Surefire 211 + Failsafe 6 = 217 项，0 失败/错误/跳过；JAR 34,285,577 字节，SHA-256 `0c99ace464b087aeae75e57bab7f92cd8d2b65a1ef93463bad20671f9a5eea8a`；前端 185 项通过。接入过程中一次全量 verify 的 `PackagedApplicationIT` 因 Windows 临时目录日志文件被占用导致 JUnit 清理失败（6 项中 1 error，非业务断言失败），重跑通过；首次前端运行因仓库根临时 `vibe_images/` 未排除而失败，删除该生成工具 scratch 目录后 185 项通过。
- 未验证：微信开发者工具/真机的实际图片渲染与缓存、生产图片卷/备份、最终小程序代码包、真实微信/智谱、生产 HTTPS 与远端 CI。未新增数据库迁移或依赖，未提交/推送，未部署。

## 2026-12-02 修正轮：dev 演示刷新 P1 边界修复

- 评审指出的根因：`DataInitializer.refreshDemoItemsIfNeeded()` 仅按 `publisher_id + title` 批量更新，且未限制原状态；已删除／已解决／处理中的种子会被改回 active，同账号同名用户物品也会被一并更新，完整文本重复时还会一次改多行，造成状态与申请／会话不一致。
- 修复（`backend/src/main/java/com/example/lostfound/config/DataInitializer.java`）：7 条种子补充 `type`、`description`、`location_name` 完整文本；每条先按发布者 + 类型 + 标题 + 描述 + 地点查询，仅当恰好命中 1 行且原状态为 `active`／`expired` 时才按该行 ID 更新，UPDATE 再次限定 `status IN ('active','expired')`。0 行、多行或其它状态记录日志并跳过；整体触发条件、7 条种子范围、幂等与 `prod` 无逻辑均保持不变。
- 测试（`DevDemoDataRefreshIntegrationTest`，新增 3 项、共 5 项）：① 三个种子分别置 deleted／resolved／processing（处理中种子附带 accepted 申请与 open 会话），刷新后三者状态、`created_at`、会话／申请均不变，其余 4 条续期；② 同账号同标题但描述／地点不同的用户物品保持 expired 与原 `created_at`，种子本身续期；③ 完整文本重复两行时跳过该种子，其余 6 条续期。另加 `@BeforeEach` 重置隔离库，避免测试互相污染。
- 先失败后通过证据：修复前 `mvn --offline --batch-mode -Dtest=DevDemoDataRefreshIntegrationTest test` 为 5 项中 3 失败（deleted 种子 `expected "deleted" but was "active"`；同名异文用户物品 `expected "expired" but was "active"`；重复两行均变为 active），日志 `backend/target/dev-refresh-tests-before-fix.log`；修复后同命令 5/5 通过，日志 `backend/target/dev-refresh-tests-after-fix.log`。
- 全量复验：根目录 `node --test tests/*.test.mjs` 185 项通过；`backend` 执行 `mvn --offline --batch-mode verify` BUILD SUCCESS，Surefire 207 + Failsafe 6 = 213 项，0 失败／错误／跳过；JAR 33,530,399 字节，SHA-256 `476fb1f4b894c225889974c49696d89ad47c92daca592593e6a5b8ac320f4ecf`。
- 构建后用新 JAR 恢复 8091；`example_db` 只读核对仍为 7 条 active、U盘 deleted、篮球 resolved、id=10 用户后建“学生证”expired，Flyway 1–4 成功；本轮未向 `example_db` 写入测试数据。
- 打包 JAR 隔离全新库复检：临时 MySQL + 临时媒体目录首次 dev 启动后，等待初始化完成可看到 7 个资产、7 条 images 与内容接口 200。注意 Tomcat 会先于 CommandLineRunner 接受请求，启动瞬间查询可能短暂看到图片尚未关联（本次观察到 0 图/4 资产），随后完成；演示时启动后稍等再刷新，不以启动瞬间响应判定失败。未写入 `example_db`，临时容器已删除。
- 打包 JAR 隔离复检（临时 MySQL，未写 `example_db`）：首次 dev 启动生成 9 条；把 AirPods／Mate40／学生证分别置 deleted／resolved／processing（processing 附 accepted 申请与 open 会话），插入同账号同名异文“水杯”、复制一行完整文本“雨伞”，全部 active 置过期后重启。结果发现页 3 条（蓝色钱包、小米充电宝、水杯）；三条非安全状态、申请／会话保持不变；重复雨伞两行及同名异文水杯保持 expired 与原 `created_at`。证明修复已进入最终 JAR，证据 `backend/target/fixcheck-result.log`。
- 文档与 CI：README、backend README、RELEASE_READINESS、QA 与本日志改为“完整文本唯一命中 + active/expired”的准确表述；DEPLOYMENT 更新 213 项与 JAR；API 补 `avatarUrl` 与 `AI_DAILY_LIMIT` 有效范围；CI 必跑清单加入 `DevDemoDataRefreshIntegrationTest`。
- 依赖复核：按当前 POM 重新生成依赖树并实际查询 OSV（2026-12-02T11:24:49.551Z），130 个第三方包 0 条命中；证据 `backend/target/osv-audit-20261202.log`，已同步 DEPENDENCY_AUDIT。查询范围不含插件、JDK、数据库镜像或微信 SDK，不替代最终环境验收。
- 未验证：真实微信登录、双账号真机、真实智谱、生产 HTTPS／图片卷／备份、最终小程序包与远端 CI；本轮未写 `example_db`、未部署、未调用真实平台。

## 2026-12-02：dev 演示数据自动刷新、隔离 MySQL 真实 HTTP 冒烟与全量复验

- 新增 dev-only 启动兜底：`DataInitializer` 在发现页没有“active 且未过期”物品时，按当时实现（发布者 openid + 标题）识别 7 条原始演示帖（苹果AirPods Pro蓝牙耳机、华为Mate40手机、学生证、蓝色钱包、小米充电宝、雨伞、水杯），续期为 active、`expire_at=now+7d`，并把 `created_at` 平移到 25 分钟至 2 天前；存在任何有效物品时整体跳过，重复启动不再改写。U盘（已删除）、篮球（已解决）和 mock 用户不改动，不删除数据；`prod` 无任何变化。该实现未限制原状态且会命中同账号同名用户物品，已在 2026-12-02 修正轮改为完整文本唯一行 + active／expired 限制。
- 新增 `DevDemoDataRefreshIntegrationTest`（Testcontainers MySQL、`dev` profile）2 项：空发现页时只刷新 7 条种子且时间自然、U盘／篮球／不同标题的非种子物品保持原状态、mock 用户与角色不变；存在任何有效 active 物品时跳过；二次启动 created_at 不变。当时未覆盖同名用户物品、重复文本行及 deleted／resolved／processing 种子，已在修正轮补齐。
- 用隔离 MySQL（临时容器 `example_db_e2e`，未写入用户 `example_db`）启动新 JAR 做真实 HTTP 冒烟 41 步：管理员与普通用户 mock 登录、发现页 7 条种子、发布、搜索、申请（found→claim）、重复申请 400、非发布者批准 403、批准生成会话、处理中离开发现页、双方发信与显式已读、重新开放后旧会话只读、新用户再申请并生成新会话、结案后禁止发送且历史可读。全部通过；当轮未发现可复现应用缺陷，后续独立验收定位到同名物品边界问题，已在修正轮修复。
- 同一隔离库重启验证自动刷新：把所有 active 物品置为过期后重启，发现页恰好恢复 7 条种子，created_at 为 25／45 分钟、3／5／6 小时、1／2 天前；U盘仍 deleted、篮球仍 resolved、两条 E2E 非种子分别保持 resolved／expired；再次重启 created_at 无变化（幂等）。随后以新 JAR 在 8091 连接本机开发库 `example_db`，按用户同意的 dev 刷新续期 7 条过期种子；U盘、篮球及用户后建的 id=10“学生证”保持原状态，只读检查 mock 登录、发现页 7 条、我的发布 3 条、申请／会话读取正常。
- 为重建 JAR，停止了此前遗留的 8091 `java -jar` 进程（该进程锁定 target JAR）；完整构建后用新 JAR 恢复 8091，未改 `.env.local`、上传目录或业务记录。
- 全量复验：根目录 `node --test tests/*.test.mjs` 185 项通过、0 失败；`backend` 执行 `mvn --offline --batch-mode verify` BUILD SUCCESS，Surefire 204 + Failsafe 6 = 210 项，0 失败／错误／跳过，重新产出 `backend/target/lost-found-1.0.0.jar`（SHA-256 `9fbae260ed9d2111e53663078d06a9350a34571d40a4ed0e2778891ee31a7b7e`）。本轮未改前端、未上传／部署、未调用真实微信或智谱；生产 HTTPS、真实微信登录、双账号真机与最终部署仍未验收。
- 本地证据（均在忽略的 `backend/target/`）：`e2e-smoke.log`（41 步）、`e2e-refresh.log`（隔离库刷新与幂等）、`dev-8091-refresh.log`（本机 example_db 刷新快照）、`dev-8091-readonly.log`（8091 只读检查）、`verify-20261202.log`、`js-tests-20261202.log`。

## 2026-10-16 15:02 后：当前开发包报告通过与真实智谱单次成功

- 用户完成导出后，实际报告落在 `C:\fakepath\analysis-ai-reasons-20261016.json`（56393 字节），原 `backend/target/analysis-ai-reasons-20261016.json` 仍只是 3 字节占位，不混作报告。对实际报告运行边界脚本退出 0：60 文件／231526 字节，无未知、遗漏、重复或大小不一致。复制到此前不存在的 `backend/target/mini-program-analysis-ai-reasons-20261016.json`，源／副本 SHA-256 均为 `AB7EB80FB0800FE77BAD47A083B06B629DAA4712C53356DE59331B274AC5DFD2`；没有覆盖旧报告、上传或发布。该证明限于当前开发配置文件清单，不代替最终上传字节、生产域名或逐内容校验。
- 依据用户已明确同意的同一饮料瓶照片与智谱接收方，并在操作前说明只做一次诊断，使用本机开发演示账号和既有资产 8，不读取私有密钥、不重传照片。确认原资产仍为 JPEG／345944 字节后，仅调用一次 `/api/ai/recognize`：HTTP 200、5736 ms、success=true，标题／描述／分类字段有效，结果含饮料或瓶子，分类为生活用品。只输出状态、耗时与这些检查结果，不输出 JWT、图片、Key 或上游原文；没有保存／发布帖子、自动重试、换模型或重置次数。
- 临时手动诊断脚本只在忽略的 `backend/target/`，不进入 CI；完成后已加终止保护，后续误运行不会再次登录或发送。真实 API 单次成功已取得，但没有从小程序页面触发该次调用，不能宣称实际确认／回填和真机已验收。00:06 的 429 未保留业务码，当前成功不能证明历史原因已根治；若复发再核对当次固定安全诊断，不继续为追溯旧错误发送照片。
- README、部署、QA 和上线验收状态同步当前证据，取消“当前报告待导出／真实上游从未成功”的过时状态；保留各时间点历史记录。本轮无应用源码变化，最近完整回归仍为后端 208／前端 185；没有提交／推送、生产部署或平台配置变更，完整目标未完成。

## 2026-10-16 14:58：重开软件后的开发连接恢复与报告导出复查

- 续作时实查：新报告仍未生成，旧目标文件仍为 3 字节占位；微信工具已重新打开，实际模拟器首页显示连接服务失败。原 `lostp-mysql-dev` 已运行且仍映射 127.0.0.1:53326，但 8091 没有监听，原因是开发后端未启动，不是需要清库或切换到另一套数据库。
- 使用 computer-use 在 IDEA 原 `LostFoundApplication` 配置点击 Run，8091 由 PID 40248 监听（14:58:40 启动）。匿名列表 200／0 条，原资产 8 为 200／345944 字节、新目录资产 9 为 200／2527 字节，匿名会话 401。实际模拟器点击一次首页“重试”后，错误变为正常空状态；原帖子已过期，不延长或伪造帖子填充列表。没有清库、重置、上传照片或调用智谱。
- 从编辑器左上“更多 → 代码依赖分析”重新打开并刷新分析，显示 60 文件／227 KB；只点导出，没有触发预览、上传或发布。新的原生“打开”框可见，但窗口列表仍只返回主窗口，按工具返回的弹窗截图定位文件名框也被窗口目标校验拒绝；没有绕过校验或继续猜点。仍需用户在该框选择 `D:\LOSTP\backend\target\analysis-ai-reasons-20261016.json`，实际报告落盘后才运行完整边界检查。
- 本轮仅恢复运行状态并更新日志／验收记录，未改应用源码，未重复完整构建；最近已验证的应用源码仍为后端 208／前端 185 项通过。基础库 3.15.2 的诊断仍可见；真实智谱成功、真实微信和双账号 HTTPS、生产配置与远端 CI 等门槛没有自动通过，目标尚未完成。

## 2026-10-16：智谱限制原因安全分类与本地次数误提示修复

- 官方错误码表确认上游 429 包含频率、模型繁忙、平台使用限额和账号／权限等多类原因；旧版统一繁忙提示不足以定位。新增回归先在旧实现得到三项后端失败及前端误判用例失败：含“限额／次数／429”的上游 502 被页面改写成了今日次数用尽。
- 后端仅对至多 4096 字节的 429 错误正文读取 `error.code`，只接受精确字符串或整数白名单，其他统一 `unknown`。只记录固定状态与规范化码，不输出原文／消息／异常／照片／Key。区分频率、繁忙、平台额度、账号或权限、未知限制，均保持 HTTP 502；本地额度返回 HTTP 429／`AI_DAILY_LIMIT_REACHED`。4096 字节限制仅适用于诊断解析，不冒称传输响应上限。
- 小程序保留数值 HTTP code，仅对识图接口按状态白名单传递 reasonCode；页面只凭明确本地码显示每日指导，移除文字／429 猜测。失败保留照片和草稿且不自动重试。单元与隔离 HTTP／MySQL 覆盖 16 个已知上游码、恶意／未知／超长码不泄露、五次尝试后本地阻断；针对性后端 21 项通过，前端 185 项全通过。
- 创建 201 文件独立源码副本，逐文件 SHA-256 相符，不含私有配置、原编译物或上传数据，快照指纹 `C25D074D10EC25E04D077CB609D2F1578729CFD713DE2D3637FEBCD9C659F67B`（本文等后续文档更新前）。Gitleaks 8.24.2 禁网／只读脱敏扫描无命中。副本前端 185 项、完整离线 Maven verify 于 00:33:48 通过：Surefire 202、Failsafe 6，均 0 失败／错误／跳过；复用缓存依赖，不证明全新系统联网下载或远端 CI。
- 将经测试 JAR 复制到原生成目录并核对 SHA-256 `3C126876D02F312414945445C6EDDDCC65B99D89F5F7691EFF2468FD6ED32A5A`。computer-use 正常 Rerun IDEA 原开发配置，8091 PID 33164 → 38968，控制器 class 与独立构建相符；匿名列表 200／空结果（帖子已过期）、资产 8 为 200／345944 字节、资产 9 为 200／2527 字节、匿名会话 401。没有读取或更改私有凭据、数据库或图片。
- 微信工具刷新当前代码分析显示 60 文件；10 月 15 日旧报告被脚本正确拒绝，不能再作当前包证明。导出框显示但未返回独立可定位窗口，按 computer-use 窗口约束停止猜点，请用户协助选择独立目标 `backend/target/analysis-ai-reasons-20261016.json`；截至本条写入，新报告尚未落盘，不能把 `{}` 占位文件当报告。未上传或发布小程序。
- 本轮没有再向智谱发送照片、自动重试、换模型、重置次数或改费用／平台权限；00:06 历史请求只有上游 HTTP 429，新增代码不能补出其业务码，真实识图成功仍未验收。README、API、部署、QA 与验收状态同步，未提交／推送 Git，目标仍未完成。

## 2026-10-16：独立源码干净构建与原方案验收核对

- 对当前 200 个跟踪／未忽略待提交文件创建独立临时副本，逐文件核对 SHA-256、拒绝目录外路径和链接，跳过已删除文件。未复制 `.env.local`、微信个人配置、`utils/runtime-config.local.js`、原 `backend/target` 或用户上传目录；源码清单指纹为 `6848CFF75799878E31410A4991D8FE769A0BD87AB4E88E961133BB5777E8CC61`。没有修改或清理原目录、原数据库与图片。
- 副本前端 182 项通过；在副本使用本机 Java 17 和已下载 Maven 依赖执行 `mvn --offline --batch-mode -f backend/pom.xml verify`，00:16:04 BUILD SUCCESS。核对副本 XML 报告：Surefire 198、Failsafe 6，均 0 失败／错误／跳过；四套数据库／HTTP 集成、21 项提前配置校验与六个打包 JAR 场景实际执行。项目类和 JAR 全部在新目录生成；没有证明全新依赖下载、Linux 远端 CI、真实微信或智谱成功。
- 本机已有 Gitleaks 8.24.2 对副本禁网／只读脱敏扫描无命中；仅是该源码副本，不涵盖原 Git 历史、忽略配置或最终小程序上传内容。测试进程使用隔离配置及数据库，不读取原私有配置或调用真实平台；原 8091 仍由 PID 33164 监听，没有为测试重启它。
- 新增 RELEASE_READINESS.md 按原约定逐项关联当前证据，区分自动验证、开发工具／PC 实测与尚未通过的真实平台／手机／生产门槛。当前实际开发包报告仍仅代表开发配置；智谱上游 429、真实微信与双账号 HTTPS、生产卷／备份与最终包、远端 CI 等没有因为干净构建通过而放行。没有新增识图请求、发布帖子、提交／推送或外部部署。

## 2026-10-16：生产必填配置提前拒绝、图片目录持久化及智谱 429 定位

- 生产配置复查发现数据库 URL／用户名／密码未纳入 `ProductionConfigValidator` 检查，原 `@PostConstruct` 也晚于普通 Bean 创建。新增 18 项容器上下文回归，旧实现 16 项失败，包括缺少数据库配置仍允许该校验上下文启动。改为只读 Environment 的 `BeanFactoryPostProcessor`：8 项必填配置缺失、全空白或占位符未解析均在连接池／Flyway 前拒绝；错误仅包含配置项名，不附原异常／配置值。`RuntimeProfileValidator` 优先执行，混合 profile 仍先失败。
- 新增启用 AI 缺 Key、合法 Key 保留及无效开关回归，共 21 项提前校验测试；其他原配置和模式回归保持。测试最初用字符串属性接口，框架裁剪了带空格的合成密码，已改成隔离系统环境的 MapPropertySource，确认校验器保留合法密码／Key 原值。扫描随后命中测试里写死的假 JWT，改成每次随机生成，并校验失败信息不包含该随机值；没有关闭扫描或加豁免。启动类只机械去除一行尾随空格，不改逻辑。
- 打包 JAR 增加 DB_URL／DB_USERNAME／DB_PASSWORD 三个参数化场景，各验证缺失与全空白都退出、没有 HikariPool／HTTP 启动且隔离库表数不变；缺 JWT 也检查未启动连接池。原正常生产 JAR、模式、迁移和真实页面 HTTP／MySQL 流程继续通过。最终 `mvn --batch-mode -f backend/pom.xml verify` 于 00:07:18 成功：Surefire 198 项、Failsafe 6 项，合计 204 项，0 失败／错误／跳过；JavaScript 182 项再次通过。POM 未变，OSV 仍引用 10 月 15 日 23:34 的查询，不虚构新扫描。
- 本机原 `MEDIA_UPLOAD_DIR` 指向 `backend/target/dev-media`，有 8 个上传文件／3321219 字节。经 computer-use 在 IDEA 正常停止原 8091（PID 34692），确认不监听后，只复制到此前不存在的 `D:/LOSTP/uploads/media`，拒绝链接和覆盖，逐文件 SHA-256 对比且原件保留。仅通过补丁更改 `.env.local` 的图片目录行，其他配置内容的归一化哈希前后相同；不输出或更改凭据，不迁移或清理数据库。
- 用 IDEA 原配置启动 8091（PID 33164），旧资产 8 读取 200／345944 字节。确认原演示账号存在后，仅以项目公开图标做一次本地上传，资产 9 下载 200／2527 字节；新目录 9 文件、旧目录仍 8 文件，新增文件只在新目录，证明确实载入新路径。原库仍为 3 用户／10 物品，资产增为 9；没有发布帖子或删除测试资产。旧目录仅是迁移前副本，后续新增文件不自动同步；回退前须停服并核对新增文件，不能直接改回路径，也未通过执行 clean 验证安全。
- 按用户此前对同一饮料瓶照片与智谱的明确授权，单独对原资产 8 做一次真实诊断，不重新上传照片、不自动重试、不换模型。00:06:47 返回 502／AI_PROVIDER_BUSY，耗时 756 ms；通过 IDEA 实际控制台横向查看固定诊断行，确认上游 `httpStatus=429`，不是本地五次限额响应。只能定位到智谱限制请求，不能仅据此断定并发、账号额度或模型侧限流；已请用户提供后台数字错误码或无 Key 截图。未打印上游原文、Key、JWT 或照片数据，真实成功识别仍未验收。
- 当前开发代码包报告仍匹配 60 文件／230897 字节；`.env.local` 与新图片目录均被 Git 和小程序包排除。已有 Gitleaks 8.24.2 对当前 `backend/src` 禁网／只读脱敏复扫退出 0，无命中；这不含私有配置、历史或最终上传字节。未提交／推送 Git、发布小程序、改变域名／工具安全设置或生产环境。API、README、部署与 QA 同步，目标尚未完成。

## 2026-10-15：发信不再误清尚未阅读的私信

- 核查发现 `ConversationServiceImpl.send` 在插入本人消息后，把本人的 read_id 推进到该条新消息；此前对方已入库、但客户端尚未显示的消息也被跨过，发送后的刷新失败时会漏掉未读提醒。会话列表和汇总 SQL 已排除本人消息，不需要靠推进游标排除自己的发信。
- 新增真实 HTTP／JWT／隔离 MySQL 回归，旧实现确实失败：申请人发送自己的回复后，预期仍有 1 条未读，实际变成 0。移除发信时的两个已读更新分支，仅保留显式 `/read` 推进；双角色新测试验证发信、读取消息列表均不清除未读，明确回执才清除，旧回执不清除新消息，列表与通知／私信汇总保持一致。另补服务单元测试覆盖双方发信不调用任何 read 更新；8 项针对性测试通过。
- 首次完整回归暴露旧 `migrationAndApprovalChatClosure` 场景也依赖隐式已读：两条对方消息均无回执，却预期 1 条。改为先验证 2 条，再显式读到第一条后验证仍有 1 条，不删除断言或放宽业务规则。API 和 QA 已同步独立回执语义；最终完整 `mvn --batch-mode -f backend/pom.xml verify` 于 23:49:48 成功，Surefire 177 项、Failsafe 打包 JAR 3 项，合计 180 项，0 失败／错误／跳过，含真实页面代码调用 HTTP／MySQL 的核心闭环。该结果不替代真实微信、智谱与 HTTPS 验收。
- 通过 computer-use 的 IDEA 原配置正常 Rerun，8091 从 PID 44644 切到 34692；匿名列表 200／空结果、原测试图片 8 返回 200／345944 字节、匿名访问会话 401。没有改数据库结构、私有配置、原业务记录或触发真实聊天／识图；实际双账号真机仍待独立验收。已有日志未取得新的智谱 HTTP 状态，不虚构先前 502 的具体原因。
- 前端 182 项再次通过；当前开发包实际报告仍匹配 60 文件／230897 字节（无前端源码改动）。已有 Gitleaks 8.24.2 禁网／只读脱敏扫描 `backend/src` 退出 0，无命中；不扩展为历史或私有配置扫描。未提交／推送 Git、发布小程序或改模型。

## 2026-10-15：文件监听隔离实测与识图失败诊断

- 重新确认当前环境：微信登录失效、Docker 引擎及 8091 均未运行。用户扫码后，正常启动已有 Docker Desktop，原 `lostp-mysql-dev` 自动恢复；通过 IDEA 原 LostFoundApplication Run 启动 8091（PID 43428），未重建容器、改凭据或清理数据库。匿名列表返回正常空结果；原库只读统计为 8 条已过期、1 条已删除状态、1 条已解决，3 个用户，不伪造新帖子补充列表。
- 补验上轮已加入的 `watchOptions.ignore`：在全新工具进程的发布页，仅修改被忽略的后端 JS 探针，等待 5 秒，发布页未重编译或返回首页；选择用户授权的同一张饮料瓶照片上传（资产 8）后再等待 5 秒，图片和表单仍保持。2 项配置回归覆盖非前端目录被忽略、所有前端页面／资产／公开运行配置仍被监听；它们本身不代替实际工具验证。
- AI 确认弹窗实际打开，取消后保留照片，再次打开并确认一次；真实 POST `/api/ai/recognize` 返回 502／`AI_PROVIDER_BUSY`，页面显示智谱暂不可用或繁忙并保留照片，没有发布帖子、自动重试、重置次数或改换模型。仍不能区分该次上游 429 与 5xx，也不能宣称成功回填已验收。基础库 3.15.2 诊断仍可见，与文件监听问题分开记录。
- 新增仅记录固定文本与上游整数 HTTP 状态码的服务端诊断，不记录请求、响应正文、响应头、照片、Key 或异常对象；对 429／503／401 的新回归验证日志与 API 均不泄漏测试秘密，每次只调用一次上游。针对性 10 项通过；当前源码完整 `mvn --batch-mode -f backend/pom.xml verify` 于 23:33:42 成功，Surefire 175 项、Failsafe 3 项，0 失败／错误／跳过；前端 182 项通过。真实调用发生在新增诊断前，不虚构其具体上游状态；随后通过 IDEA 正常 Rerun，8091 由 PID 43428 切至 44644，列表 200／空结果，原测试资产 8 下载 200／345944 字节，没有重试 AI。
- 重新生成实际 Maven 依赖树后，于 23:34 查询 OSV：130 个第三方 Maven 包，无命中。仅发送包坐标和版本，不替代人工公告、真实微信、HTTPS 或最终环境验收。代码依赖分析首次仍报 service worker 错误；正常关闭项目及启动窗口、确认工具停止后重开原项目，视图恢复并显示 60 个文件；导出子窗口暂不能被 computer-use 可靠定位，已停止该窗口输入并请用户协助，不能拿旧报告放行。
- 用户协助完成导出后，实际报告写入 `C:\fakepath\analysis-export-20261015.json`（56393 字节），不是原空白占位文件；保留独立副本 `backend/target/mini-program-analysis-20261015.json`。检查脚本确认当前 60 个运行文件／230897 字节，没有未知、缺失、重复或大小不一致。报告 SHA-256 为 `0E38934F2B1ECB8093013A0C08F8BCEB217EFCDA49A170E630CC295AC0834EBC`。这不是最终上传内容或生产域名配置验收；换配置／前端代码后须重验。
- 23:38 将当时 199 个跟踪及未忽略的待提交文件复制到独立临时快照（跳过已删除文件、拒绝目录外或文件链接），已有 Gitleaks 8.24.2 在禁网／只读容器中脱敏扫描约 1.01 MB，退出 0，无命中。不涵盖忽略的私有配置、Git 历史或最终上传字节；快照和测试资产保留在本机，未删除数据。diff 空白检查通过，未提交／推送 Git。
- 补录 10 月 1 日上一轮的误操作：重载用的全局快捷键被解释成“预览”，代码已传到微信开发预览服务并生成预览码，当时已向用户说明；不是正式发布。本轮只使用明确菜单，未预览、上传代码、发布正式版本或提交／推送 Git。未清理测试照片或历史业务数据。

## 2026-10-01：历史受控资产读取隐私保护

- 复查发现上传阶段的新保护未覆盖历史资产：`MediaAssetServiceImpl.readContent` 仍原样读盘，旧 GPS／设备／时间或尾随载荷可以经公开下载或 AI 发送。新增 JPEG／PNG／GIF 回归，在旧实现得到 3 项失败，再在共用读取环节执行容器级清理；不改写历史文件或数据库记录，不恢复旧 URL 公开入口。
- 按真实文件大小限制读取，与上传大小配置共用上限，额外用有界流防止大小检查后文件增长；空文件、超限、未知类型或结构处理失败不回退原字节。下载／识图给出安全的重新上传提示，识图在读取失败时不调用提供方或消耗额度。原校园卡 JWT 授权和 no-store 保持；已下载／缓存的原内容无法撤回，不隐藏像素中可见资料。
- 新增 5 项读取服务测试、2 项真实 HTTP／MySQL 测试，验证生成的历史附加元数据在公开下载、授权下载和模拟智谱请求中均清除，原文件与 size_bytes 不变，坏文件失败不扣额度。全量 `mvn --batch-mode verify` 于 02:07:34 成功：Surefire 174 项、Failsafe 3 项，0 失败／错误／跳过；前端 180 项通过。仅使用隔离数据库和生成图，不调用真实智谱或使用用户照片。
- 依据 computer-use 的原窗口状态，通过 IDEA 原配置正常 Rerun，8091 从 PID 53184 切到 64452；匿名物品列表 200／7 条，原公开 JPEG 资产 1 读取 200／649140 字节。未修改私有配置、数据库凭据、Docker 设置或手动业务数据；根 README、API、部署说明、后端 README 和 QA 已同步。真实识图、最终包导出、两账号真机与生产 HTTPS 等门槛仍未全部验收，不将本次保护补齐视为目标完成。
- computer-use 刷新实际模拟器后，首页 7 条原数据与图片可见；只读点击个人中心、我的发布，等待异步绘制后均打开，我的发布显示原 4 条。未点编辑、保存、延期、删除或识图；已有 SDK 诊断和本机 HTTP 图片提示仍可见，不能据此宣称基础库或完整 UI 已修复。
- 本机已有 Gitleaks 8.24.2 在禁网、只读容器中扫描 `backend/src`，使用脱敏输出，退出 0、无命中；该扫描不覆盖 Git 历史、私有配置或最终上传包，不能替代这些门槛。全工作区 diff 空白检查通过；未提交或推送 Git。

## 2026-10-01：恢复原数据库连接与小程序首页

- 用户报告首页“连接服务失败”，只读检查当时 8091 未监听；IDEA 日志确认 `dev`／8091 正确，但 Flyway 建立 MySQL 连接时 `Connection refused`，程序退出。通过 computer-use 查看原运行配置，环境来自被忽略的 `.env.local`；只提取数据库地址相关信息，目标为 `127.0.0.1:53326/example_db`，不打印密码、JWT 或 AI Key。
- 本机 MySQL80 的 3306 可建立 TCP 连接，但用项目现有账号只读尝试返回 1045，因此没有将配置切到它。随后当前 Docker 引擎恢复可用，已有 `lostp-mysql-dev` 仍映射 53326，具备持久化 MySQL 数据卷、`unless-stopped` 策略且非自动删除容器；原连接成功，已有 10 条物品、3 个用户、6 个资产和 4 条迁移历史保留。没有新建、重置、升级 Docker 或修改连接配置。
- 使用 IDEA 原 Run 操作启动服务，8091 由 PID 53184 监听，匿名列表接口正常返回 7 条公开物品；computer-use 点击原错误页“重试”，实际首页显示 7 条物品及原图片，连接失败提示消失。启动前后只读记录计数一致，未手动改业务记录、调用 AI 或重置额度；应用自身的正常定时任务仍运行。
- 补充后端启动顺序文档：原 Docker 库就绪后再运行 IDEA，不能因另一套 MySQL 的 3306 在运行而切换数据库。本次不改业务代码，因此未重复执行 Maven／前端测试；最近回归仍为后端 170／前端 180 项。开发者工具仍可见基础库诊断，真实识图、完整真机闭环及部署验收不因本次首页恢复自动通过。

## 2026-09-30：识图确认窗口失败处理与防重复调用

- 补上 `showModal` 的失败回调和同步异常处理；待确认状态阻止连点打开多个窗口，同一回调只能消费一次。取消／失败可重新主动确认，旧草稿的迟到回调不会识别新照片或清除新窗口状态。明确失败时保留图片、文字和标签，显示“未向智谱发送照片”的安全提示，不显示平台内部诊断。按钮在待确认时显示“等待识图确认”。
- 新增 4 项回归，先在旧实现上得到 4 项失败，再修复通过；全量 `node --test tests/*.test.mjs` 180 项全通过，diff 检查通过。本次没有修改后端；最近后端完整构建仍为 170 项通过，不重复发送获准照片或执行单次真实诊断脚本。
- computer-use 正常关闭自动弹出的工具更新提示，未升级、清缓存或改变安全设置；正常重新编译后能进入个人中心，但“我的发布”点击未打开，控制台仍见基础库 3.15.2 超时与页面路由异常。未到达本轮计划的已有照片确认／取消检查，因此不能声称实际弹窗问题已修复。未保存、发布、删除原数据或增加识图次数。
- 前端源码变化后，`audit-mini-program-package.mjs` 对旧官方报告明确报“pages/publish/publish.js 文件大小不一致”并非零退出；保留历史报告，不合成新报告。README／部署门槛／QA 明确当前源码须重新编译导出报告，真实 AI 和微信运行环境故障也仍待处理。

## 2026-09-30：获准饮料瓶照片的单次真实智谱调用

- 用户提交新饮料瓶照片并明确同意测试。computer-use 在空白发布表单中选择该照片，点击 AI 入口后模拟器反复切回首页，没有出现可确认弹窗；控制台可见微信基础库 3.15.2 的 `SystemError (appServiceSDKScriptError) timeout`。停止代码修改并完成构建后仍复现，正常退出项目／启动窗口并确认工具已停止，再重开原项目也仍可见该基础库错误。因此此前的切回首页不能简单归因于 Maven／文件热重载；未点击“同意识图”，没有通过这些 UI 操作提交 AI 请求。
- 为独立核对上游，在已获准的同一张照片／一次调用范围内，通过 8091 本机 API 使用文档中的开发演示登录，不读取私有配置或真实凭据；上传返回 200，资产 6，源 346534 字节、处理后公开内容 345944 字节。仅执行一次 `/ai/recognize`：1432 ms 后返回 HTTP 502、`AI_PROVIDER_BUSY` 和安全提示“智谱识图服务暂时不可用或繁忙，请稍后手动重试或手动填写”。该分类对应上游 429 或 5xx，不足以确定更具体原因，也不证明 Key／模型／余额等已正确配置。
- 未重试、重置次数、保存或发布帖子、删除测试资产、改变工具安全设置、读取打印 Key／JWT／上游原始响应。临时单次诊断脚本仅放在被 Git 与小程序包忽略的 `backend/target/`，不得当作 CI 用例执行；当前公开物品仍为 8 条。真实调用失败及模拟器确认弹窗故障均未验收通过；下一步需分别处理页面运行环境与上游可用性，不将独立 HTTP 测试替代真实页面成功。

## 2026-09-30：新上传照片附加元数据隐私保护

- 代码复查发现原上传验证通过后仍原样落盘，EXIF GPS／设备／拍摄时间等可随公开物品图或 AI 图片一并读取。新增 `ImagePrivacy`：在落盘前按 JPEG／PNG／GIF 容器解析清除附加元数据、注释及尾随内容，重建单一方向标签，保留压缩像素、透明度、动画帧控制和标准循环记录；处理后再次解码检查并记录真实字节数。校园卡同样处理，原授权规则不变；不修改历史图片／数据库。
- 补充 14 项工具回归、3 项上传回归及 1 项真实 HTTP／MySQL 链路测试：从 multipart 上传、公开下载、数据库大小到模拟智谱图片载荷均为处理后的字节，私有校园卡仍拒绝匿名下载。只使用生成的测试图片，不发送用户照片或真实智谱请求。自定义 ICC 配置被删除可能影响色彩管理显示；这不是可见图片内容的脱敏，也不保证动画每一帧可解码。
- 初轮 TIFF 测试构造长度有误，修正后方向 1–8／大小端通过；极小 GIF 的交错编码测试样本显示异常，固定为非交错生成并验证原首帧确实为红色，随后两帧颜色、透明度／延时／循环保留测试通过。第一次全量回归暴露原复制 PNG 样本 IDAT CRC 错误，已独立验算确认；统一改为 `TestImages` 生成合法 PNG，未放宽生产校验。
- 通过 computer-use 的正常 Run 操作重启当前原开发配置，8091 从 PID 50524 变为 53596，未读取或更改私有配置；重启前仅观测到 8091 监听，8080 当时已不在运行，未操作旧服务。真实识图获准后选择了用户指定饮料瓶照片，但自动重编译将未提交表单切回首页，没有点确认或发送智谱；等待构建完成再测试，不能把照片加载记为真实识图成功。全量复验与实际识图结果另记。
- 修正测试样本后，完整 `mvn --batch-mode -f backend/pom.xml verify` 于 15:33:47 成功：Surefire 167 项及 Failsafe 3 项，0 失败／错误／跳过；JavaScript 176 项全通过，diff 检查通过。隔离测试包含真实 MySQL／Flyway 和实际打包 JAR，不修改开发业务库，也不能替代真实微信、智谱及 HTTPS 验收。

## 2026-09-30：恢复官方代码依赖分析并核对实际报告

- computer-use 通过命令面板执行 Reload Window，service worker 错误仍复现。随后正常退出项目并关闭启动窗口，确认工具不再运行，再启动已有工具并打开原项目；分析视图恢复，无清缓存、升级、数据库修改或代码上传。
- 导出提示成功但指定临时文件没有变化。只读检查已安装工具的导出处理代码，发现旧 NW.js 属性配合 HTML 文件 input.value 导致实际路径为 `C:\fakepath\analysis.json`；按该精确路径找到了 56393 字节报告，并复制到被 Git／打包规则忽略的 `backend/target/mini-program-analysis-20260930.json`。未修改工具安装代码；额外报告留在本机，没有删除用户文件。
- 实际清单含 60 个文件、229463 字节，报告 SHA-256：`95e1af1f193ea610c6f23cae99247d1b574e425ff8b98ecd2ee06cba47a15eba`。全部为当前运行文件，没有非运行文件；所有实际存在的页面文件、六张图标和公开运行配置保留，文件大小与当前工作区一致。公开运行配置单独经禁网、只读 Gitleaks 8.24.2 扫描，无命中。
- 新增 `scripts/audit-mini-program-package.mjs`，接收官方导出报告，拒绝空清单、未知文件、遗漏、重复、大小变化及统计不一致，不合成报告、不上传、不读取凭据值。首个真实报告运行暴露路径校验未允许 `.local.js` 双后缀，修正后报告通过；5 项新回归及全部 JavaScript 176 项通过。当前开发包边界有实际报告证据；同大小不能证明内容未变化，换正式域名／改代码后仍须重新编译导出，最终上传字节、真实 AI、真机与生产 HTTPS 尚待验收。

## 2026-09-30：当前源码密钥扫描与实际编译包检查

- 在独立临时目录中收集当前跟踪及未忽略的待提交文件，排除已删除文件并拒绝目录外路径和文件链接；Gitleaks 8.24.2 在禁网、只读容器中扫描 192 个文件（约 927.60 KB），无命中。未扫描本机忽略的私有配置或旧 Git 历史，未提交、推送、清理数据或改变凭据。JavaScript 171 项再次全通过。
- 使用 computer-use 再次打开开发者工具“代码依赖分析”，仍是 service worker 注册失败，未得到实际代码包清单。检查已安装 CLI 的帮助后，未发现独立包导出命令；仅在临时目录下载官方 miniprogram-ci 2.1.31 压缩包，核验 npm SHA-512 完整性并阅读编译入口。其 Project 构造函数实际要求私钥，默认属性读取走远端接口，因此没有安装依赖、加载运行该包、读取私钥或上传源码。保留实际包检查门槛，不能用自制列表或伪造应用属性放行。

## 2026-09-30：真实页面代码与后端的双角色联动验收

- 新增 `tests/integration/mini-program-workflow.mjs`，由 `HttpWorkflowIntegrationTest` 启动 Node 执行真实发布、详情、申请管理、我的申请和聊天页面处理函数及 `utils/api.js`，微信平台层桥接至随机回环 HTTP 服务；业务请求由真实后端和隔离 MySQL 处理，没有预制成功响应。
- 寻物／招领均完成发布、多图编辑与标签保存、重复点击只提交一次申请／批准／发信、其他待处理申请关闭、私信入口回连、双方文本聊天与已读；发送时继续输入的新草稿保留。寻物另验重新开放：旧会话关闭但历史可读、物品重返发现、新申请创建不同会话；最后结案且页面禁止发信、没有延期入口。
- 首轮发现测试桥接在切换角色前尚有请求清理回调，已改为等待所有请求及后续页面回调结束后再切换。单场景复跑通过，完整 `mvn --batch-mode verify` 于 13:53:11 成功：Surefire 149 项、Failsafe 3 项，0 失败／错误／跳过；JavaScript 171 项也通过。后续补充回环监听和 Maven 根目录调用路径适配，只影响测试启动配置；从仓库根目录以 `mvn --batch-mode -f backend/pom.xml -Dtest=HttpWorkflowIntegrationTest test` 复验当前 7 个 HTTP 场景，13:54:37 全部通过，0 跳过。
- Node 子进程仅接收临时测试 JWT 和图片资产 ID，不继承项目密钥，不读取本机私有配置，不调用真实微信／智谱或修改原开发数据。CI 的 Node 22 与 `mvn verify` 已包含此检查；后端 README 增加 Node 前置要求，旧 `问题清单.md` 标为原型归档。页面联动证明业务契约与页面状态，实际微信渲染、真机 HTTPS、真实识图和最终部署仍待独立验收。

## 2026-09-30：当前构建与依赖树复验

- 重新运行完整 `mvn --batch-mode verify`，本机 Docker／MySQL Testcontainers 可用；Flyway 从空库执行 V1–V4。Surefire 148 项、Failsafe 打包 JAR 3 项全部通过，0 失败／错误／跳过；00:52:13 BUILD SUCCESS。前端 `node --test tests/*.test.mjs` 171 项通过。
- 按当前 POM 重新生成 `backend/target/dependency-audit-tree.txt` 后再查询 OSV：2026-09-30 00:53 北京时间，130 个第三方 Maven 包，0 条命中。`git diff --check` 通过；Git 的 LF／CRLF 提示不代表 diff 校验失败。
- 此次测试只修改构建输出及审计文档，没有改原 8091／8080 服务、私有凭据或开发业务记录。OSV 无命中和本机全绿不能代替远端 CI、实际小程序包清单、真实微信与智谱、真机 HTTPS 或最终部署验收。
- 包边界新回归先失败：按当前排除规则，未用的 `pages/index/index-simple.js` 演示数据页与 `utils/runtime-config.example.js` 示例配置会成为候选文件。现已明确排除这两份文件，新增遍历本地全部候选文件的白名单检查，前端回归由 170 增至 171 项并全绿。此检查按项目排除规则计算，仍不替代开发者工具实际包文件列表。

## 2026-09-30：开发者工具重开后的只读页面复查

- 用户手动重新打开开发者工具后，首页显示原有 8 条物品，并确认“我的发布”入口、耳机盒编辑页各字段回填，以及“我的申请”与“私信会话”的空状态均正常。这解释了先前模拟器点击无响应未持续复现，但没有证明开发者工具超时或代码依赖分析视图的根因已修复。
- computer-use 在当前模拟器筛选招领帖，打开非本人发布的“蓝色钱包”详情，看到“申请认领”按钮及含输入框、500 字计数和隐私说明的弹层；关闭弹层后，用“招领”加“钱包”搜索得到 1 条对应结果。未提交申请、保存编辑、上传或发送照片识图。
- 实际代码包分析仍报 `Could not register service worker: InvalidStateError`，没有拿到包内文件列表；生产 HTTPS、真实微信登录、AI 真实成功与双角色事务闭环仍未验收。不能据本次只读页面复查认定已经可部署。

## 2026-09-29：获准的单次 PC 识图与每日额度核对

- 用户明确同意仅对当前 PC 编辑页的耳机盒照片执行一次识图；通过 computer-use 核对同一张照片后，点击一次入口及“同意识图”，没有再次提交、保存物品、发布、清缓存或更改照片。页面随后回到原编辑表单，没有持续的成功／错误提示，不能把这次尝试记作真实识图成功。
- 只读查询原开发数据库 `ai_usage`，当前开发账号 2026-09-29 的 `request_count` 为 5；IDEA 当前运行日志能查到此次额度判定调用。检查没有重置／增加额度、修改数据库或读取打印 Key。没有请求前的计数快照或此次 HTTP 响应体，因此不能只凭查询结果断定该次是第 5 次发送还是额度拒绝，也不能确认最早偶发失败原因。
- 已停止真实识图尝试，保留耳机盒编辑表单。当前 PC 预览没有呈现新的持续反馈，前端新包是否已加载仍待核对；不能把源码／回归通过等同于当前预览已更新。后续重编译／预览需先保护可能未保存的草稿，不通过保存或重发来制造验收通过。

## 2026-09-29：识图失败安全分类与当前开发服务更新

- 将原来统一吞成“识图失败”的上游异常拆分为固定安全错误码：连接／读取超时、其他通信失败、智谱 429／5xx、其他错误状态、结果解析异常及未分类发送失败。HTTP 均保持 502，智谱 401／403 不退出用户 JWT，智谱 429 不冒充本项目每日额度 429。只检查异常类型和状态码，不记录／返回上游响应、照片、Key 或异常文本。
- 不延长后端超时、不自动重发、不返还已发送尝试额度；每个请求仍仅发送一次。单元回归覆盖各分类及敏感内容不泄露；HTTP／JWT／上传／隔离 MySQL 回归用模拟上游连续产生 5 类失败，确认计次为 5、第 6 次在本地返回 429 而不访问上游。
- 新增 3 项后端、2 项前端回归；单元测试先失败后通过。完整 `mvn verify` 于 16:58:15 成功，148 项 Surefire 加 3 项 Failsafe，共 151 项，0 失败／错误／跳过；前端 170 项通过，diff 检查通过。实际打包 JAR／MySQL 测试包含在此构建中，但没有调用真实智谱或使用用户照片。
- 使用 computer-use 运行 IDEA 当前选中的原 `LostFoundApplication`，本次没有停止／重启确认框；新 8091 进程为 52292，实际公开 API 200、仍有 8 条原物品。旧 8080 进程 31440 保持，未修改私有运行配置、业务数据或密钥。真实首次失败原因、新提示在 PC／真机的呈现和完整部署验收仍待确认。

## 2026-09-29：识图失败无反馈与手动重试

- 用户报告真实识图有时首次转圈后无填写，第二次点击可成功。核对代码发现原流程先 `showToast` 再在 `finally` 中 `hideLoading`，且失败不保留页面提示；这解释了反馈可能消失，但不能证明首次请求的具体上游／网络失败原因。
- 识图完成改为先关闭加载层再显示反馈；按钮下方保留成功或错误信息，超时明确说明照片和已填写内容仍保留。AI 请求显式设置 45 秒客户端超时，并区分网络超时；后端原有连接／读取限制不变。成功结果缺少有效标题、描述或分类时拒绝回填，不再将空对象误报成功。
- 不自动重试，不改变本人照片授权或每日发送尝试计数；再次手动识图仍需确认。切换表单后的旧请求不显示错误、不关闭新请求加载层。新增 6 项回归先失败后通过，全量 JavaScript 168 项通过，diff 检查通过。
- 本轮仅修改前端与测试／文档，没有重启后端、上传照片、调用真实智谱、修改数据库或推送 Git。新反馈在 PC／真机的实际呈现和首次失败原因仍需用户重新编译预览后复测；用户报告的一次成功不等于完整 AI／UI／部署验收通过。

## 2026-09-29：IDEA 导入锁错误与补丁进程复验

- computer-use 实看普通 Maven Sync 显示 `Could not acquire lock(s)`、外部库仅有 JDK、启动类存在红色错误标记。读取锁异常发现其指向 Jackson 3.1.7；Maven CLI 已完成，没有继续运行的 CLI 构建。未删除仓库／锁文件、杀 Maven 辅助进程或切换到无锁模式。
- 从 Maven 同步按钮的下拉菜单选择 `Reload All Maven Projects`，16:15 同步绿色完成，外部库恢复，源码错误标记消失。实际依赖列表确认 Jackson 2 core／databind 为 2.21.7，Jackson 3 为 3.1.7。普通同步与完整重新加载的表现不同，但不将这当作已穷尽的锁冲突根因证明。
- 对当前选中的 `LostFoundApplication` 执行 Run，本次没有出现停止／重启确认框；8091 新进程于 16:18:11 启动，实际 classpath 包含两套补丁。公开物品 API 200、原 8 条数据保持，未返回电话／坐标字段；原 JPEG 图片 200。旧 8080 进程保持。
- 未改私有配置、业务记录或密钥，未安装建议的 Spring 插件，未上传照片／调用真实识图、推送 Git 或清理数据库。当前开发运行已跟上补丁；真实微信、本人主动识图、UI 提交闭环、实际包清单、最终 HTTPS 和远端 CI 仍待验收。

## 2026-09-29：Jackson 两套同分支安全补丁与公告门槛

- 对官方公告进行复核，发现 2026-09-22 的 `GHSA-wv8q-qhhj-9h54`／`GHSA-cxp5-3px4-pw24` 覆盖当前实际解析的 Jackson 3.1.5／JJWT 内部 Jackson 2.21.5。漏洞依赖特定多态／对象 ID 配置；源码未发现对应注解，不能据此断言应用可被利用或绝对不受影响。按官方同分支修复版本将两套 BOM 覆盖为 3.1.7／2.21.7，不引入 Boot Jackson 2 桥接。
- 依赖审计脚本加入精确官方受影响范围的本地拒绝门槛，先检查再查询 OSV；版本限定符需人工复核，修复版本仍查询 OSV。新增 3 项回归覆盖各分支边界、无数据库命中也拒绝、未知限定符不绕过。当前 JavaScript 合计 162 项通过，脚本语法与 diff 检查通过。
- Java 17 完整 `mvn verify` 于 16:03:06 成功：145 项 Surefire、3 项 Failsafe，0 失败／错误／跳过；实际打包 JAR 启动与五套隔离 MySQL 验证执行。重新生成实际依赖树，15:59:53 OSV 查询 130 包无命中；它不能否定官方公告或代替最终全部依赖／环境复核。
- 原业务库、8091／8080 服务及私有配置不动，没有真实识图、上传到微信或提交／推送 Git。运行中的 IDEA classpath 不会随 POM 自动更换，需重新加载 Maven 并重启原 8091 配置后单独复验；真实微信、本人主动识图、UI 提交闭环、实际包清单和 HTTPS 仍未验收。

## 2026-09-29：实际代码包分析入口复核

- 使用 computer-use 打开当前微信开发者工具“基本信息 → 代码依赖分析”，页面持续报 `Could not register service worker: InvalidStateError: The document is in an invalid state`，无法显示实际包文件列表。关闭失败的分析标签并恢复文件浏览视图；没有清缓存、改变安全设置、上传或发布。这是该工具视图的可观察故障，不将其推断为模拟器点击无响应的共同根因。
- 本地 CLI 帮助可正常运行，但没有独立的代码包文件列表命令；未尝试上传／预览发送、重新登录、自动化代理聊天或未知原子工具。打包排除／运行文件保留的 2 项配置回归通过；实际代码包检查仍未完成，不能把配置测试替代真实包验收。
- 剩余功能验收仍包括本人主动识图、页面提交及双角色申请／批准／私信／结案／重新开放；最终 HTTPS、真实微信和远端 CI 均未验收。当前轮不改生产业务逻辑、私有配置或现有数据。

## 2026-09-29：识图启用链路的 HTTP／MySQL 集成验收

- 新增 `AiHttpIntegrationTest`，使用真实 HTTP、JWT、生成的 2×2 PNG 上传、生产模式与隔离 MySQL；只将上游请求截获为模拟响应，不使用本机 Key、不发送真实照片或访问智谱。4 项测试覆盖固定接收方／模型／上传字节、5 次额度及第 6 次拒绝、8 个并发请求最多 5 次发送尝试、认证／归属／用途／任意 URL 校验，以及上游错误、超时异常和畸形结果的安全 502。
- 测试初跑的匿名 POST 响应体被旧测试 HTTP 客户端丢失；改用 JDK HTTP 测试客户端后，在不改变生产认证代码的情况下确认 401 JSON 正常。额度断言按每项独立测试账号查询，避免其他用例记录影响结果。
- 完整 `mvn verify` 于 15:41:15 成功：Surefire 145、Failsafe 3，合计 148 项，0 失败／错误／跳过；JavaScript 159 项通过。CI 新增这套报告实际执行、未跳过门槛，Docker 不可用时该套测试失败而不跳过。191 个跟踪／未忽略文件的源码快照 Gitleaks 无命中；不扫描忽略的私有配置，不证明 Git 历史清理或依赖无漏洞。
- API 契约补充 `Asia/Shanghai` 日期及失败／超时也消耗发送尝试额度；参数／权限拒绝和未启用不扣次。原 8091、8080 服务与本机数据保持不动；真实智谱、真实微信、UI 提交闭环及最终 HTTPS 环境仍待验收。

## 2026-09-29：微信 PC 端预览的只读交互验收

- 用户确认开发者工具模拟器手动点击“我的发布”也无反应，但“预览 → 自动预览 → PC 端”可打开。用 computer-use 在真实 PC 小程序预览复查：个人中心可进入申请、会话、通知与发现，发布管理正常显示 4 条既有记录；编辑能打开，并回填图片、标题、地点、描述及标签，底部保存按钮完整可见。
- 申请与会话显示实际空状态；通知显示已有 3 条已读记录，未做标已读操作。他人的招领详情显示“申请认领”，弹层输入区、隐私说明和发送按钮正常，关闭后未创建申请。
- PC 预览诊断日志中的图片地址为 `http://localhost:8091/api/assets/1/content`，不是旧 8080；本机公开物品／分类接口为 200、8 条／6 类。临时点击诊断日志已全部移除，没有保存编辑、发申请、上传照片或调用真实 AI。
- 这证明上述 PC 端只读入口可用，不证明模拟器故障根因、编辑保存、完整申请／私信闭环、真实微信登录、真机 HTTPS 或本人主动识图已通过；不能用换到 PC 端把模拟器异常标为已修复。

## 2026-09-29：上传图片首帧解码与 IDEA 重启复验

- 复现仅有 PNG 头／尺寸而没有像素数据的文件也能上传成功；新增回归先失败。上传现在先限制像素，再验证首帧可解码；损坏或伪装内容返回 400，存储与资产写入之前终止。原始合法图片字节仍保留，不声称已清除 EXIF 或验证动画所有帧。
- 新增 7 项图片上传回归，覆盖合法 JPEG／PNG／GIF、客户端 MIME 与内容不符、截断 PNG、像素／字节超限和空文件。完整 `mvn verify` 通过：Surefire 141、Failsafe 3，共 144 项，0 失败／错误／跳过；JavaScript 159 项通过。
- 用户手动确认 IDEA 的 Stop and Rerun 后，8091 新进程正常监听，公开物品 API 返回 200 且原有 8 条数据仍可读，旧 8080 服务保留。未删除业务数据、改动私有凭据或调用真实识图；真实小程序全流程与最终部署环境仍待验收。

## 2026-09-29：实际打包 JAR 的生产启动验证

- 新增 `PackagedApplicationIT`，通过 Maven Failsafe 在打包后使用 Java 17 `java -jar` 启动实际 Boot launcher，不复用测试／IDEA classpath。清除子进程继承的应用环境，仅注入生成的测试配置；使用独立临时目录、隔离 MySQL 和回环随机端口，不读取 `.env.local`、不触碰原开发库，也不调用真实微信或智谱。
- 3 项验证覆盖默认生产模式与四个迁移、无演示账号／帖子、真实 HTTP 和匿名权限、拒绝 mock 登录、缺失 JWT 密钥拒绝启动，以及混合 profile 在数据库变更前被运行校验器拒绝。测试结束仅停止自己创建的子进程与容器；Docker 不可用时这套测试失败而不跳过。
- 初跑发现测试子进程中文日志在 Windows 上按非 UTF-8 编码输出，导致读取错误；固定测试 JVM 编码，并允许读取正在写入的日志尾部。另加强真实列表类型与具体校验器断言后，再完整复跑：01:55:47 `mvn verify` BUILD SUCCESS，Surefire 134、Failsafe 3，合计 137 项，0 失败／错误／跳过；前端 159 项通过。
- 移除与 Boot parent 重复的 repackage 执行，只保留父配置的一次打包；CI 增加 Failsafe 报告存在、实际执行且未跳过检查。190 个候选路径源码快照 Gitleaks 无命中。现有 8091 与旧 8080 保留，最终环境／真机 HTTPS、真实微信及本人主动识图仍未验收，不标记目标完成。

## 2026-09-29：生产 JWT 配置拒绝空白凑长度

- 生产 JWT 配置原先只检查总长度，32 个空格或用空格补足的短密钥可通过。新增回归先失败；现在按去除首尾空白后的有效长度校验，并使用固定 Locale 检查示例值。校验不会修改或输出实际密钥，也不能代替运维生成高熵随机密钥。
- Java 17 下重新完整 `mvn verify`：134 项，0 失败／错误／跳过，三套隔离 MySQL／HTTP 集成测试均执行，01:44:49 成功生成新可执行 JAR。189 个跟踪／未忽略候选路径的源码快照 Gitleaks 无命中；不包含忽略的本机私有配置，不证明 Git 历史干净。
- 本机私有配置和业务数据库未改动，未重启现有 8091／8080 服务。当前前端 159 项回归通过；模拟器交互、真实微信与本人主动识图、最终部署环境和真机 HTTPS 仍待验收。

## 2026-09-29：私信刷新补齐跨页消息

- 代码检查发现刷新仅拼接最新 50 条：当新消息超过一页时，已展示尾部与最新页之间的消息会漏掉，最新 ID 仍可能被标已读。新增 4 项回归先全部失败，确认原实现存在缺口。
- 复用现有授权消息接口的 `beforeId` 分页补齐，再一次性提交界面快照。补齐失败保留原聊天和已读位置；隐藏或重新加载页面使旧结果失效；游标必须单调推进，异常分页报错而不循环。阅读历史时统计全部新消息但不自动标已读，保留旧历史游标；补齐页多取的旧消息不混入尾部。
- 新增 6 项回归覆盖多页突发、失败重试、页面隐藏、异常游标、历史阅读与大整数文本 ID。完整 JavaScript 159 项通过，0 失败／跳过；未改后端契约、数据库或调用真实微信／智谱。实际小程序交互验收仍未完成。

## 2026-09-29：小程序连接 8091 的只读复查

- 使用 computer-use 将微信开发者工具置于前台并重新普通编译；控制台公开图片地址为 `http://localhost:8091/api/assets/1/content`，确认不再指向旧 8080。首页显示现有 8 条物品，个人中心显示现有身份及 4 条发布；本机 HTTP 图片限制仍出现，不能作为真机 HTTPS 验收。
- “我的发布”菜单的坐标点击和可访问元素点击均未完成跳转；进一步点击不涉及导航的“修改昵称”也未打开弹层。当前同时出现基础库 3.15.2 的 `appServiceSDKScriptError timeout`。因此问题不局限于某个路由，尚不能区分模拟器、自动化输入与应用事件处理的具体根因；需要人工点击对照，不把 SDK 错误本身当作根因证明。
- 8091 的新版 IDEA 进程与旧 8080 均仍监听。未清缓存、更改安全设置、修改业务记录、上传图片或调用真实 AI；完整交互验收保持未完成。

## 2026-09-29：IDEA 新版运行与现有库复验

- 用户提供的 Boot 4.1.1 启动日志已成功连接原 MySQL、校验 4 个 Flyway 迁移且保持 V4，最终因旧服务占用 8080 退出；不是数据库密码或 `AiUsage` 警告导致失败。用户明确委托后，使用 computer-use 为原 IDEA Spring Boot 配置增加完整的 `--server.port=8091 --app.public-api-base-url=http://localhost:8091/api`，保留 `dev` 和原本私有环境文件引用。
- 快捷键操作误在启动类输入了单个 `0`，立即仅撤销该字符并同步磁盘；已重新编译启动成功，业务代码没有为端口冲突新增默认值或绕过校验。IDEA 新进程 PID 47172 监听 8091，旧 8080 PID 31440 仍保留，没有停止旧服务或重置数据库。
- 新运行的公开物品／分类为 8 条／6 个，物品不含电话与经纬度字段；无 JWT 的本人发布请求为 401。本机原演示账号开发登录、资料、4 条本人发布、0 未读／0 会话和原公开 JPEG 图片 200 均正常；未创建物品、提交认证或发私信，未改动本机私有凭据或将其写入源码／提交文件，不调用真实 AI。
- 将忽略提交的小程序本机开发 API 地址同步为 8091，体验版／正式版配置不变。现有库迁移校验与新版 IDEA 启动阻塞已解除；完整小程序导航、真实微信／本人主动识图、最终运行环境及 HTTPS 真机验收仍未完成，目标未标记完成。

## 2026-09-29：异常成功响应不伪装为空状态

- 先补回归复现 HTTP 200 的 HTML／空值被当作成功、缺失列表字段被当作正常空列表、结构化错误进入页面的问题；4 项新增测试先失败。请求层现在拒绝非 JSON 对象／数组和显式业务失败，按实际 API 验证列表结构与成员类型、分类字符串和消息附带会话对象。保留现有物品／通知裸数组兼容及合法空集合，不改后端契约。
- 错误提示仅接受有长度上限的单行文本，不显示代理 HTML 或对象诊断；翻页失败保留原列表和页码，重试成功后继续加载。补各列表页面异常状态与首页恢复回归，共新增 7 项，完整 JavaScript 153 项通过，0 失败／跳过。
- 使用更新后的客户端 API 模块只读调用本机 8080 公开物品和分类接口，返回 8 条物品／6 个分类，未登录、写入或调用 AI。8080 仍为旧服务，8091 未启动；不能据此算新版后端现有库启动或完整 UI 闭环已验收。

## 2026-09-29：新增发布与编辑模式隔离

- 复现持久化发布 Tab 的两处模式错误：首页“我捡到物品”在旧编辑态下可能继续修改旧帖；重新打开同一编辑对象时，未消费的目标可能在保存后再次恢复旧编辑。先补失败回归，再统一新增／编辑入口并消费互斥的待处理目标。
- 显式新增入口离开旧编辑时须确认，取消或弹窗失败保留编辑草稿；普通底部 Tab 返回保留当前草稿。晚到的确认、详情响应和导航失败不能覆盖新编辑或清除较新的目标；当前导航失败显示安全重试提示，不残留待编辑 ID。
- 新增 10 项回归，完整 JavaScript 测试 146 项通过，0 失败／跳过。小程序打包保留新导航模块；188 个跟踪／未忽略候选文件快照 Gitleaks 扫描无命中，不代表 Git 历史或本机私有配置已清理。没有提交或推送 Git。
- computer-use 实看首页“我捡到物品”打开空白招领表单；直接编译“我的发布”显示原有 4 条记录，但点击“编辑”仍未跳转，控制台有 3.15.2 的 `appServiceSDKScriptError timeout`。已恢复普通编译，未清缓存、改权限、保存物品、上传照片或调用真实 AI。新模式确认的完整 UI 流程仍待导航恢复后验收。

## 2026-09-29：依赖已知漏洞查询与 CI 门槛

- 对 Boot 4.1.1 当前完整解析树中的 130 个第三方 Maven JAR 进行 OSV 批量查询，无命中；已知受影响的 Log4j 2.14.1 查询对照返回 7 条记录，未下载或运行该依赖。查询仅发送第三方坐标和版本，不发送本地项目根坐标、源码、环境变量、凭据或图片。
- 新增可重复的审计脚本：完整处理批次／各查询分页并去重；空列表、格式错误、网络失败、超时、无效／缺失结果和漏洞命中均失败退出，不产生虚假的“通过”。CI 在成功 `mvn verify` 后重新生成依赖树并执行查询。7 项脚本回归通过，完整 JavaScript 136 项通过；远端 CI 还未执行，不能宣称已发布。
- 同步审计说明、README、后端说明与 QA。无命中不是全量安全证明：不覆盖未收录漏洞、Maven 插件、JDK、MySQL 服务器、容器或微信 SDK。新后端的手动现有库复验仍待完成，8080 仍为原进程，8091 未监听；没有再次尝试被拒绝的启动命令或清理业务数据。

## 2026-09-29：Boot 4 迁移与构建证据区分

- 3.5.16 过渡版完整执行 133 项测试，0 失败／错误／跳过；但最终打包依赖 `zstd-jni` 下载中断，`mvn verify` 返回失败，旧 JAR 和原开发服务未替换。新增真实 HTTP 回归验证时间字段为 ISO 文本、分页实际生效；列表增加 ID 次序以稳定同一创建时间的分页结果。
- 源码转入 Boot 4.1.1：使用模块化 WebMVC／RestClient／Flyway 与对应测试 starter，MyBatis-Plus Boot 4 starter、Jackson 3、Testcontainers 2 和 JJWT 0.13.0；保留 Java 17、分页插件和既有迁移脚本，Tomcat 统一为 11.0.26。完整 `mvn verify` 成功并生成可执行 JAR；20 套、133 项后端测试全部通过，0 失败／错误／跳过，包含三套真实 MySQL 集成与生产随机端口 HTTP 启动；前端完整 129 项通过。
- 核查本机 Maven 3.9.9 的 Resolver 1.9.22 实际配置常量，修正仅写 2.x 超时配置名不生效的问题，同时提供两个版本的配置名；未绕过证书、HTTPS 或依赖校验。文档明确区分源码版本、测试成功和打包成功，不宣称升级或公网部署已完成。
- 生成当前实际依赖树，并核对可执行 JAR 中的真实版本；184 个候选源码文件快照 Gitleaks 扫描无命中，不等同于全量依赖漏洞复核或历史密钥清理。自动加载本机私有配置并启动现有库复验的命令被工具权限检查拒绝（不是已确认的 PowerShell ExecutionPolicy 问题），未运行、未停止旧 8080 服务；其仍返回现有 8 条记录。现有库启动复验仍待手动启动后检查，没有重置数据库。
- computer-use 实看 3.15.2 的首页与个人中心；身份和 4 条发布统计正常，但“我的发布”点击仍未跳转，控制台保留 SDK 超时错误。未清缓存或改安全设置，未上传照片、发起真实 AI 或修改业务记录。完整 UI、真实微信／本人主动识图和真机 HTTPS 仍待验收。

## 2026-09-28：获准迁移与基础库对照

- 用户确认跨主版本迁移和下载切换调试基础库。通过 computer-use 在官方工具选中 3.15.2，缓存实际生成对应包，控制台也报告 WeChatLib 3.15.2；共享项目配置同步该版本。没有修改域名／TLS／隐私设置或清理数据。
- 3.15.2 上仍复现 SDK 超时；个人页能加载既有身份和 4 条发布，但菜单“我的发布”未完成跳转。切换本身已完成，不等于 UI 闭环通过，也不能把根因定为单一灰度版本。
- 后端按官方迁移顺序先进入 Boot 3.5.16 与 MyBatis-Plus 3.5.17 过渡构建，显式保留分页解析插件。构建正在下载依赖，原 3.2.0 开发服务未替换，数据库未重置。新增真实 HTTP 时间格式与 SQL 分页回归，前端 129 项全通过；4.x 迁移仍在进行。

## 2026-09-28：发布管理单页渲染与依赖部署门槛

- 通过 computer-use 添加仅保存在忽略的 `project.private.config.json` 中的“本地验收-我的发布”编译入口，启动已注册的发布管理页。页面正常读取既有 4 条记录，公开缩略图显示且随卡片等高；点击第一条“编辑”仍未切页，控制台仍有 3.16.0 灰度基础库超时，不能据此宣称导航／编辑流程通过。验收后已恢复普通编译并确认首页显示。未提交物品、上传照片或调用 AI，也未切换基础库和安全设置。
- 实际解析 Maven 依赖：Boot 3.2.0、Spring WebMVC 6.1.1、Tomcat 10.1.16、MyBatis-Plus 3.5.5、MyBatis-Spring 3.0.3、Flyway 9.22.3。核对官方维护／迁移说明，3.5.x 也已结束开源支持；仅升级到旧主线不能作为长期上线方案。
- 新增 `DEPENDENCY_AUDIT.md` 的版本证据、上游出处、风险判断边界及迁移放行条件；根 README／部署说明／QA 明确当前 JAR 尚不能认定可公网部署。已请求用户确认跨主版本迁移，尚未修改 POM 或替换服务。本机后端仍正常监听 8080，公示 8 条记录，数据库未重置。

## 2026-09-28：真实 HTTP 闭环验收与参数边界修复

- 新增 `HttpWorkflowIntegrationTest`，使用真实随机 HTTP 端口、`prod`、隔离 MySQL、真实 JWT 和 multipart 上传；5 个场景覆盖认证审核／拒绝重提、受控图片与校园卡权限、发布编辑／申请审批／未读私信／结案、重新开放及并发批准。测试账号和生成图片仅在隔离环境中使用，不调用真实微信／智谱；CI 要求三套集成测试均执行且无跳过。
- 实际复现超长认证姓名／学号导致数据库 500；前后端限制去除首尾空白后的姓名 100 字、学号 50 字，异常请求明确 400 且不创建记录。补有效长度上限提交、空白归一化、重复学号冲突、非管理员审核拒绝及重复审核回归。
- 实际复现小数 `itemId` 被截断且成功创建申请；引入正整数 ID 精确校验，拒绝小数、溢出、指数表示等。申请／图片资产／已读消息均不再有隐式截断，AI 资产 ID 采用相同规则；24 项解析回归及真实 HTTP 验证异常请求不会创建申请、换图或清除未读。
- 完整 `mvn verify` 132 项通过，0 失败／错误／跳过；前端完整 129 项通过，待提交源码快照 Gitleaks 无命中。已更新本机开发后端并保持原数据库 V4，没有重置；现有 8 条公示帖子、4 条我的发布、未读统计、会话列表及公开图片 200 均正常。
- API 契约、后端测试说明和人工验收清单已同步。通过 computer-use 重新普通编译，实看首页新放大镜居中与 8 条记录、个人中心的现有身份／4 条发布；“我的发布”点击及元素操作仍未跳转，控制台再次出现灰度基础库 3.16.0 的 `appServiceSDKScriptError timeout`。导航绑定、目标路径与页面注册经源码核对一致；不能据此将整条 UI 流程算通过。没有切换基础库／修改域名校验或权限设置，下载切换的用户确认仍待回复。
- 真实微信登录、本人主动调用智谱、完整小程序交互、真机 HTTPS／部署仍未完成验收，目标继续保持进行中。

## 2026-09-28：放大镜整体图形对齐

- 搜索图标明确沿搜索栏中线对齐，调整圆圈尺寸和斜柄起点，让整个图形的横纵可见边界均以 34rpx 外框中点为中心，不添加整体位移补偿。
- 增加圆圈／旋转斜柄联合边界的静态回归，前端完整 129 项测试通过。后续已在微信开发者工具普通编译并实看首页，放大镜整体居中；窄屏真机效果仍待复核。

## 2026-09-28：禁止混用运行模式，业务测试启用生产校验

- 发现 `prod,dev` 会同时加载开发数据初始化器／CORS，而未知 profile 可以跳过 `prod` 的校验器。新增运行模式前置校验：只允许显式单一 `dev`／`prod`，未指定时只允许默认 `prod`；混用、未知模式或隐式默认 `dev` 在数据库和业务对象初始化之前明确失败，不回显环境变量值。
- 增加 10 项回归，其中 6 项实际 Spring Boot 启动验证非法模式先于缺失数据库配置报错，另验证普通对象尚未创建即拒绝混用。业务 MySQL 集成测试改为真正的 `prod`，使用隔离容器与测试专用配置；生产 HTTP 冒烟额外确认运行模式校验器存在。
- 完整 `mvn verify` 103 项通过，0 失败／错误／跳过；前端完整 126 项通过，待提交源码快照 Gitleaks 无命中。新 JAR 的本地显式 `dev` 启动通过，Flyway 保持 V4、没有重置数据库；首页仍有 8 条记录，本机 mock 登录、4 条我的发布及未读统计接口正常。
- 开发后端已更新并继续监听 8080，仍使用独立临时 JAR 避免构建文件锁。调试基础库 3.15.2 的可能下载／切换仍待用户确认，尚未操作；真实微信登录、本人主动识图、完整 UI 流程与真机 HTTPS 继续待验收，目标未完成。

## 2026-09-28：打包私有配置隔离与运行复验

- 小程序打包明确排除 `.env*`、后端与上传目录、Git／IDE／助手配置、测试与工具脚本、文档和常见私钥文件；修正原先 `*.md`／`*.ps1` 无法匹配字面后缀的问题。用本机微信开发者工具实际文件规则验证 10 个排除、4 个保留样例；新增回归确认全部页面、图标和公开 API 配置仍可打包。Git 也忽略各环境 `.env.*`，但不替代打包隔离。
- 前端完整 126 项、后端完整 `mvn verify` 93 项通过，后端 0 失败／错误／跳过，包含真实 MySQL Testcontainers 与生产启动测试；生成可执行 JAR。对 Git 跟踪文件和未忽略的待提交新文件快照做 Gitleaks 扫描，无命中。本机完整目录扫描的 3 处命中均为忽略且未跟踪的 `.env.local`，未输出私密值；这不证明历史提交已彻底清理。
- 开发后端恢复监听 8080，数据库保持 V4、未重置；首页 API 返回现有 8 条帖子，模拟器重新编译后也恢复数据和公开图片。运行改用独立临时 JAR 副本，避免 Windows 上运行中的 target JAR 阻止 Maven 重新打包。
- 智谱模型支持后端 `ZHIPU_MODEL` 环境变量，保留原默认值，验证模型标识格式且不允许改变固定接收方；补配置与错误回归，未代用户发起真实识图或消耗额度。实际账号可用模型、新 Key 成功调用仍待本人照片及主动识图验收。
- computer-use 实看首页搜索图标、个人中心及无图详情；“我的发布”数次点击未跳转，控制台仍报灰度基础库 3.16.0 的 `appServiceSDKScriptError timeout`。此轮未验证发布卡片新布局、全流程交互或真机 HTTPS，保留 QA 未验收状态，不宣称已完成部署。
- 调试工具提供非灰度 3.15.2 可供对比，尚未切换；考虑可能下载新的基础库，已请求用户确认。不修改域名校验／权限设置，不清缓存或重置用户数据。

## 2026-09-28：生产启动与域名配置边界

- 统一前后端生产 API 校验：要求合法 HTTPS 域名及准确 `/api` 路径，拒绝 IP、本地域名、保留的示例／测试域名、账号信息、查询／片段、无效端口。新增 25 个后端边界用例和相同前端地址矩阵；前端完整 124 项测试通过。
- 新增以真实随机 HTTP 端口、`prod` profile 与全新 MySQL Testcontainers 启动的集成测试，确认四个 Flyway 迁移、生产校验器、无演示数据／开发 CORS、受保护接口 401 和 mock 登录 400；生产 mock code 现在直接拒绝，不再出站调用微信。
- 完整 `mvn verify` 91 项通过，0 失败／错误／跳过，生成可执行 JAR。修复集成测试上下文在容器销毁后仍运行定时任务的生命周期问题，最新业务集成单独复验通过并正常关闭数据源。CI 同时要求业务与生产启动两套集成测试实际运行且无跳过。
- 部署说明同步为 V1–V4，补齐重复学号迁移风险、生产地址规则、JAR 启动和上传目录持久化要求。此处验证不涉及真实微信／智谱调用、外部 HTTPS 代理或真机验收，不能等同于已完成上线。

## 2026-09-28：搜索图标居中与发布卡片复核

- 用户最新截图确认放大镜偏上，删除此前 `translateY(-6rpx)` 补偿，回到搜索栏 Flex 垂直居中；当前开发者工具预览已复核，回归约束图标不再添加独立垂直偏移。前端完整 123 项测试通过。
- 实际打开“我的发布”并进入第二条记录的编辑表单，标题、地点和分类正确带入；第一条编辑按钮一次点击未响应，模拟器仍有间歇性异常，不能据此宣称全部导航验收完成。
- 发布管理缩略图改为随卡片等高，避免内容和操作撑高后图片底部留下断层；提高发布页图片说明字号和对比度。已补静态布局回归，卡片改动后的实际渲染和真机效果仍待复核。

## 2026-09-27：首页搜索与模拟器冒烟复核

- 首页将输入中的关键词与已提交的关键词分开，避免用户正在改词时，列表翻页把新查询的第二页拼到旧结果后面；新增回归，前端完整 120 项测试通过。
- 修正首页搜索图标的视觉中线；个人中心身份加载失败页增加已有的“清除本地缓存并重新登录”入口，前端完整 121 项测试通过。
- 本地 API 对“学生证”返回 2 条；开发者工具中实际点击搜索从 8 条缩为 2 条，叠加“招领”筛选显示空状态，切回“寻物”可进入有图的物品详情。当前 3.16.0 灰度基础库仍偶发白屏、入口模块未注册或点击无响应，手动重新编译后恢复过；这些模拟器结果不能代替真机验收。

## 2026-09-27：发布管理与页面样式兼容

- 开发者工具实看“我的发布”时发现，进行中帖子只露出醒目的“删除”，已有 `editItem` 入口却仍跳详情。卡片现在提供直接编辑；处理中可直达对应申请记录，已解决可查看详情，过期可延期，删除改为次要视觉操作。非进行中帖子不显示编辑。前端回归覆盖编辑目标传递与状态边界。
- 开发者工具报告部分页面 WXSS 标签选择器不受支持。将空状态按钮、申请处理按钮、管理员审核图片、详情重试按钮和私信输入框改为 class 选择器，并加入页面契约测试。Node 前端 119 项测试通过；模拟器页面交互仍偶发基础库超时，真机需按 QA 清单复核。

## 2026-09-27：API 非法请求不误报 500

- 本地 API 复现畸形 JSON、`null`/数组请求体与错误 Content-Type 原本会返回 500。统一异常处理现在对请求体、参数、媒体类型和方法错误分别返回 400/415/405，安全提示不回显原始请求；MySQL Testcontainers 集成测试确认非法申请不会写入记录。完整 `mvn verify` 64 项通过，0 失败、0 跳过。

## 2026-09-27：已移除物品的申请历史入口

- “我的申请”响应增加 `itemRemoved`，软删除或缺失物品均明确标记；历史卡片不再跳往已删除详情页，已有私信入口仍保留。MySQL Testcontainers 验证软删除后的申请列表字段，前端回归验证卡片跳转，`mvn verify` 63 项与 Node 114 项通过，均无失败或跳过。
- 开发者工具能打开物品详情，但详情中的“查看申请”和“编辑”均未响应；普通编译后首页出现同类无响应，同时控制台仍有基础库 `appServiceSDKScriptError timeout`。因此本轮不能据此证明这两个业务入口在真机可用，后续需真机或修复模拟器后验收。

## 2026-09-27：发布表单光标对齐

- 用户截图显示“标题”原生输入框聚焦后，光标低于占位文字。单行输入与多行文本域不再共用上下内边距：标题和地点只保留水平内边距，描述和标签保留原有多行内边距。前端 Node 113 项测试通过；微信开发者工具模拟器已实看标题、地点聚焦光标处于文字行，表单下半部分与发布按钮正常可见，真机仍待复核。

## 2026-09-27：私信断网恢复与窄屏长文本

- 首次打开会话若网络暂时失败，轮询成功后现在会清除错误页并显示已取回的消息；手动重载与后台刷新并发时也不会卡住后续轮询。
- 私信气泡对连续长字符强制换行，避免窄屏横向溢出；前端 Node 112 项测试通过。开发者工具实际页面仍待弹窗处理后验收。

## 2026-09-27：软删除后的申请历史

- 发布者申请页现在把申请列表和物品状态分开处理：物品详情因软删除返回 404 时，仍展示受 JWT 保护的历史申请，并明确标为仅供查看、关闭处理按钮；临时状态请求失败也不抹掉已拿到的申请。MySQL 集成测试确认仅发布者可读软删除后的申请，完整后端 `mvn verify` 63 项、前端 Node 109 项通过。

## 2026-09-27：到期申请的确定性处理

- 申请处理和编辑都检查实际到期时间，消除定时任务执行前的一分钟窗口；到期的旧申请需先延期再处理。已过期物品可直接结案，不必为了结案先延期。
- 发布者申请页同时加载物品状态，过期时隐藏批准/拒绝并给出“前往延期”；详情页到期时不显示编辑入口，保留延期和结案。MySQL Testcontainers 覆盖到期拒绝、延期后批准及过期结案；完整后端 `mvn verify` 62 项、前端 Node 107 项通过。

## 2026-09-27：公开评论与批准申请串行

- 公开评论创建现在与申请批准共享物品行锁；状态检查到保存评论处于同一事务，避免物品转为处理中后仍写入新的公开评论。无效 `itemId`、非文字内容和空 JSON 请求返回 400。
- 补充评论锁顺序单测及 MySQL Testcontainers 的处理中/畸形请求接口测试；完整 `mvn verify` 61 项通过、0 失败、0 跳过。

## 2026-09-27：到期筛选与页面状态一致

- “我的发布”原先只按数据库 `status` 筛选，刚到期但定时任务未运行的物品会在卡片显示“已过期”，却不在已过期列表。后端现按实际到期时间筛选进行中与已过期，同时不把处理中的物品误判为已过期。
- 定时任务也会处理历史数据里到期时间为空的进行中物品。MySQL Testcontainers 增加经由真实 `/api/items/my` 的状态筛选和定时过期测试；完整 `mvn verify` 58 项通过、0 失败、0 跳过，Flyway 4 个迁移验证通过。

## 2026-09-27：发布管理空状态与编译限制

- “我的发布”无记录时显示去发布入口，状态筛选无结果时提供查看全部；补充路由与筛选回归，前端 106 项测试通过。
- 检查了本机微信开发者工具 CLI。工具安装了 `cli.bat`，但当前安全设置关闭服务端口，命令行编译请求被拒绝；未改动该设置，也未上传代码。模拟器仍受自动热重载确认弹窗遮挡，实际交互待人工确认后复测。

## 2026-09-27：本地物品图预览回退

- 确认本地公开资产 GET 返回 200 和正确图片类型；开发者工具基础库拒绝 `<image>` 直接加载 HTTP。仅 `develop` + 本机 API 时，图片失败后用二进制请求读取公开资产、限制 5MB 和图片 MIME，并写到小程序本地路径恢复预览；远程 URL、非图片响应与正式版均不走此回退。
- 发现页、详情轮播、“我的发布”和发布/编辑图格加入回退及失败占位。发布页异步回退也受表单版本保护，旧编辑对象的图片结果不会改写新表单。新增并发去重、非图片拒绝、页面恢复和跨表单晚到结果测试；小程序 105 项 Node 测试通过。开发者工具弹窗仍挡住模拟器，实际呈现待用户确认后复测。

## 2026-09-27：时间显示边界与扫码验收准备

- 列表和消息共用时间格式器现在兼容旧数据中的空格分隔时间；无效时间不再显示 `Invalid Date`，远未来时间不再误显示“刚刚”，跨平台统一输出 `YYYY-MM-DD`。小程序 101 项 Node 测试通过。
- 微信开发者工具仍被恢复自动热重载的确认提示遮挡，等待用户本人确认；控制台另提示本地 HTTP 资产图片不受当前基础库支持。用户登录和真机 AI 识图尚未完成验收。

## 2026-09-27：申请列表空态与基础库对照

- “我的申请”仅在存在已批准申请时加载私信会话；无申请或全为待处理时不再发无用请求，也不会因私信接口断网在空态显示无关错误。补充空列表、待处理列表及下拉刷新回归，小程序 98 项测试通过；后端 `mvn verify` 在 MySQL Testcontainers 上 56 项通过、0 失败、0 跳过。
- 微信开发者工具用 3.15.3 对照复测发现页详情点击，仍出现基础库 `appServiceSDKScriptError timeout` 和不响应；已恢复原 3.16.0。临时关闭代码自动热重载并手动编译后仍可复现，说明不是单一基础库版本或热重载引起；恢复热重载时开发工具弹出警告，等待用户确认。此证据不能证明业务路由失败，模拟器与真机交互仍待复核。

## 2026-09-27：图片失败回退与模拟器复核

- 微信开发者工具实看了已认证的个人中心和私信空状态；发现页控制台提示本地 HTTP 物品图片不受支持。发现卡片和详情轮播现对图片加载失败显示“图片暂不可见”，并避免旧图片错误影响新的图片或其他物品。
- 小程序 Node 测试 97 项通过。热重载时模拟器短暂白屏并报 `app.js` 未注册，手动重新编译后首页恢复；后续页内点击仍有不响应现象，不能据此认定真机导航通过。HTTPS 图片与真机页面切换仍需验收。

## 2026-09-27：AI 识图结果脱敏

- 复核现有识图测试后确认成功解析和服务商报错已有覆盖；新增带空格或连字符的长编号脱敏，避免模型误抄学号时以拆分形式进入公开发布表单。
- 增加模拟智谱响应回归测试，同时确认不支持的分类回退到“其他物品”；后端 `mvn verify` 56 项通过、0 失败、0 跳过。真实出站识图仍待用户主动点击验证。

## 2026-09-26：AI 每日限额并发安全

- 新增 MySQL Testcontainers 10 路并发扣额测试，复现原先首次建档时的数据库死锁；改为单条原子 upsert，使用数据库连接内的结果值区分成功与限额。
- 并发复验恰好 5 次成功、库内计数为 5；完整后端 `mvn verify` 55 项通过，0 失败、0 跳过。真实智谱出站识图仍待本人主动操作验证。

## 2026-09-26：标签输入长度与模拟器联调

- 标签输入框原本最多 100 字，无法容纳后端允许的 10 个、每个 30 字的标签；现改为可换行的 320 字输入区，提高辅助文字可读性，并补充边界值回归和人工验收项。
- 微信开发者工具扫码登录后，本地 `dev` API 与 MySQL 已启动；模拟器发现页加载到真实演示列表，寻物详情页可显示内容和发布者操作。首次跳转短暂空白后重开恢复，仍需真机复核页面切换。

## 2026-09-26：多图选择与上传结果防护

- 选图弹层打开到上传结束期间只允许一次操作，取消或失败会解除锁；多张图部分失败时保留成功的图片，并在关闭加载提示后显示结果。
- 上传接口仅接受有效正整数资产 ID，展示 URL 从 ID 本地生成，不使用响应中的任意 URL；异常成功响应不会混入图片列表。前端 95 项测试通过，含多图部分失败和无效 ID 回归。
- 真实相册／拍照选择、弱网下的多图上传进度与保存仍需真机验收。

## 2026-09-26：发布表单与接口限制对齐

- 发布／编辑的标题、地点、描述和标签在本地按接口上限校验，公开电话在发送前阻止；自动从正文提取的标签最多发送 10 个，不再因关键词过多被后端拒绝。
- 描述增加字数提示，提交错误固定显示在按钮上方并自动滚动到可见区域；接口失败保留原草稿且可重试。微信开发者工具 iPhone 模拟器实看表单底部和空表单错误提示，错误与按钮均可见。
- 前端 93 项测试通过；真实多图上传及真机键盘弹出时的表单布局仍需验收。

## 2026-09-26：申请空状态与下拉刷新

- “我的申请”空状态增加发现入口和简短操作说明，调整为页眉与列表弹性布局；“收到的申请”页眉改为中文。微信开发者工具 iPhone 模拟器实看空状态并点击入口，成功返回发现页。
- 修复“我的申请”“我的发布”“我的”已开启下拉刷新但未结束刷新动画的问题；前端 92 项测试通过，新增对应回归测试。真机下拉手势、长列表及不同屏幕安全区域仍待验收。

## 2026-09-26：会话未读提示与空状态入口

- 会话列表新增当前参与者的逐条未读数与提示，空列表增加返回发现页入口；后端按参与身份和各自已读游标计算，陌生用户看不到会话。
- 微信开发者工具实看了私信列表的断网错误状态；后端在 MySQL Testcontainers 上完成 54 项测试（0 失败、0 跳过），前端 86 项测试通过。未读徽标的真机窄屏和双账号实时联调仍待验收。

## 2026-09-26：失效链接的可恢复页面

- 物品详情或私信页若缺少必要 ID，立即停止加载并说明如何恢复；提供“返回发现”或“查看私信列表”按钮，不对无效路径循环重试，也不启动无效私信轮询。
- 增加缺参导航与无请求的页面回归测试，小程序 86 项测试通过。真实分享链接、过期物品链接与真机返回栈仍需人工验收。

## 2026-09-26：通知已读竞态与沟通页可读性

- “全部已读”增加处理中状态与防重复提交；成功后仅将点击时已加载的通知标为已读，不误清请求期间新加载的通知。旧页面/旧账号请求结果不再改写刷新后的列表；单条已读失败也不会撤销稍后成功的“全部已读”。
- 消息中心、会话列表、聊天和“我的申请”的时间、状态与辅助文字提高字号和对比度；聊天发送、查看私信、加载旧消息及通知操作增大点击区域。
- 小程序 84 项 Node 测试通过，新增覆盖通知竞态和关键点击尺寸。聊天与消息中心的改动仍需真机观察安全区域、键盘弹出和长消息布局。

## 2026-09-26：发布者申请管理信息补齐

- “收到的申请”卡片补充物品标题和申请人昵称，后端仅在发布者已授权的该物品申请列表中附带这些字段；旧数据中的手机号在输出时遮盖，不改写原始记录。批准/拒绝与私信按钮增大到 88rpx 点击高度。
- 页面若缺少物品 ID，显示“从物品详情重新进入”，不再无限停留在加载态。API 契约和真机验收清单已同步。
- 小程序 81 项测试通过；后端 `mvn verify` 使用 MySQL Testcontainers 执行 53 项测试，0 失败、0 跳过，含发布者授权及申请信息集成断言。申请页新排版仍需在真机检查。

## 2026-09-26：真实数据首页与搜索入口

- 使用随机本地凭据和带标记的临时 MySQL 8 容器启动 `dev` API，微信开发者工具重新编译后显示 7 条演示物品，并打开了首条物品详情；检查了首页卡片、详情信息和新搜索栏的 iPhone 模拟器布局。
- 首页搜索栏增加明确的“搜索”按钮，同时保留键盘搜索确认；提高搜索栏触控高度，并调整列表可视区域。新增页面交互与布局测试，全部小程序测试共 79 项通过。实际开发 API 的“寻物＋电子产品＋耳机”组合查询返回预期 1 条。
- 模拟器的筛选点击出现不稳定响应，调试器同时有微信基础库超时错误，故不将该次点击视为筛选 UI 的通过证据；需要真机再验。联调结束后已停止 API，并停止且自动移除了本轮临时数据库容器，未触碰现有数据库。

## 2026-09-26：小屏文字与操作区域复核

- 提高发现卡片、详情、个人中心与“我的发布”中时间、地点、状态等辅助信息的字号和对比度；放大发布页图片删除按钮及“我的发布”删除/延期操作区域，降低误触。
- 微信开发者工具 iPhone 15 Pro 模拟器中检查了首页、个人中心断网态和发布表单：主要内容未见遮挡；因开发 API 未运行，未在本轮复验有数据的列表与详情。开发者工具偶有基础库超时，真机仍需验收。
- 小程序 77 项 Node 测试通过；Docker MySQL Testcontainers 下 `mvn verify` 52 项后端测试通过、0 跳过，Flyway V1–V4 迁移成功。智谱真实出站调用和真实微信登录尚未验收。

## 2026-09-26：开发版模拟器与本地 HTTP 闭环

- 为本地模拟器增加显式 `devMockCode` 开关，只在开发版连接本机 API 时生效；无开关时继续使用真实 `wx.login`。本地被 Git 忽略的配置已启用演示管理员，示例配置和 README 说明已更新。
- 使用随机凭据、随机命名且结束时自动移除的临时 MySQL 8 容器启动开发 API；Flyway V1–V4 成功。微信开发者工具中已实际看到 7 条演示物品、已认证个人中心、发布表单、招领详情和昵称编辑弹层。工具调试器同时出现基础库 `SystemError ... timeout`，偶有首次点击未响应；真机仍需验收。
- 本地 HTTP 实测：申请认领 → 发布者批准并生成会话 → 双方读取/发送私信 → 结案，结案后的发信返回 409。仅测试临时库，未触碰现有 MySQL；真实微信凭据和智谱识图未在本轮调用。

## 2026-09-25：Docker 恢复后的完整测试与昵称编辑

- Docker 引擎恢复可用后，本机 `mvn verify` 使用临时 MySQL 8 容器实际执行集成测试：Flyway V1–V4 迁移成功，后端 52 项测试通过、0 失败、0 跳过；未使用或改写本机已有 MySQL 数据。小程序 73 项 Node 测试全部通过。
- 个人中心改为与页面一致的昵称编辑弹层，校验长度和电话号码，保存期间防重复提交，失败保留草稿；后端对空昵称及无效请求返回明确 400。真机及真实微信登录/智谱密钥仍需联调验收。

## 2026-09-25：会话列表按最近活动排列

- 后端会话列表按最后一条消息时间排序，无消息时回退到创建时间，返回 `lastActivityAt`；前端“最近”时间同步采用该字段。较早建立的会话收到新消息后会升到前面，不再被创建时间固定压在列表下方。
- 新增客户端时间选择测试和 MySQL 集成场景测试；当时本机 `mvn verify` 共 51 项，41 项单元测试通过、10 项 MySQL Testcontainers 因 Docker 未启动而跳过；本日已在上节补跑并通过。本机原生 MySQL80 服务虽在运行，但当前环境未注入测试数据库凭据，不把现有用户库当作可随意改写的测试库。

## 2026-09-25：私信页面信息层次

- 会话列表重排物品标题、会话状态、建立时间与操作提示，加载/断网/空列表状态统一为可辨认的卡片；聊天页增加开放/结束状态标识和隐私提醒，空会话明确引导核对物品特征与安全交接地点。
- 前端结构与交互回归测试已覆盖新增状态文案；微信开发者工具中新增本地“私信列表预览”编译模式，已实际查看窄屏加载态和断网重试态，未出现遮挡或编译问题。有真实会话内容时的布局和双设备沟通仍待后端联通后验收。

## 2026-09-25：私信已读边界

- 已读请求改为携带前端确实显示过的 `messageId`；后端验证消息属于该会话后才更新读游标，不再读取服务器当前最大 ID，避免新消息在拉取与标已读之间到达时被误清未读。
- 标已读失败后随下一次成功刷新重试；成功后同一条消息不重复提交，离开页面后的旧回调不能污染新一轮状态。添加会话归属、已读上界及聊天页请求参数/重试测试。真实双设备并发收发仍需服务端联调。

## 2026-09-25：识图限额回归验证

- 补充限额配置单元测试：误配高于 5 次仍按 5 次执行，调低配置则按调低值执行；README 和 API 契约同步标明这个同意边界。
- 本机 `docker info` 仍无法连接 Docker 引擎。本轮后端 `mvn verify` 共 48 项测试，39 项通过、9 项 MySQL Testcontainers 因 Docker 不可用而跳过；真实智谱调用仍需用轮换后的私密 Key 验收。

## 2026-09-25：发布表单小屏可读性

- 在微信开发者工具的 iPhone 模拟器检查发布页，发现固定的提交按钮覆盖标题输入区。已改为跟随表单内容出现在末尾，保留底部导航，上滑后可完整看到并点击按钮。
- 提高发布页辅助文字、分类选项和隐私提示的字号与对比度；增加布局回归检查。真实上传和发布仍需服务端连通后在真机验收。

## 2026-09-25：申请结果的去向与可识别列表

- 处理中或已解决的物品保持只读；已提交申请的用户在详情中仍能进入自己的申请记录，发布者处理中的详情提供私信会话入口，并保留查看申请记录的链接。
- “我的申请”列表新增物品标题和申请摘要层次；后端批量读取物品标题并遮盖历史手机号，已移除物品显示占位标题。
- 小程序 68 项测试、后端 37 项单元测试通过；9 项 MySQL Testcontainers 测试仍因 Docker 引擎不可用而跳过。申请人从处理中详情返回私信入口的真机流程仍需联调。

## 2026-09-25：申请体验与首页入口整理

- 在微信开发者工具实际查看首页、发布页和个人中心的断网渲染；首页有重复的悬浮发布按钮，会遮挡列表错误态，已移除。底部导航文案缩短为“发现 / 发布 / 我的”。
- 详情页申请从系统单行输入框改为多行表单弹层，提供场景化说明、500 字计数与隐私提醒；失败保留草稿，提交期间锁定关闭及重复发送。
- 增加当前用户对单个物品申请状态的查询；再次进入已申请物品时显示记录入口，状态查询失败时先重试，避免诱导重复提交。
- 小程序 66 项测试、后端 36 项单元测试通过；9 项 MySQL Testcontainers 测试因 Docker 引擎不可用而跳过。申请弹层的真实服务端联调与真机布局仍待验证。

## 2026-09-25：历史联系方式的通知与会话出口

- 修复历史物品标题可经会话标题和申请处理通知再次返回手机号的问题；新通知保存前遮盖，历史通知读取时遮盖且不改写旧记录。物品发布、编辑和状态操作响应也统一经过图片资产和文本脱敏处理。
- 新增会话标题、历史通知、新通知和物品状态响应的回归测试。后端 `mvn verify` 通过：34 项单元测试通过、9 项 MySQL Testcontainers 测试因 Docker 引擎不可用而跳过；真实数据库和真机闭环仍待验证。

## 2026-09-25：认证状态与识图交互复核

- `GET /auth/user` 现在返回最近一次校园卡审核状态；待审核认证页显示明确的等待状态，不再继续展示可提交表单。状态接口的数据库错误不再被误判为 JWT 失效。
- 校园卡图片选择/上传与管理员审核操作均限制为单次进行；状态切换后晚到的上传响应不会恢复旧照片，审核确认取消或失败后可重新操作。
- 微信开发者工具曾短暂白屏并报 `summer-compiler miss js file`、`module 'app.js' is not defined`；待构建结束后模拟器恢复，首页和个人中心的断网状态重新渲染。认证页已单独预览，发现其断网状态按钮与文案挤在一行，现调整为独立标题、说明和居中重试按钮；完整业务流程仍需后端连通后验收。
- 审核页也已通过开发者工具的独立编译模式渲染，断网状态调整为与认证页一致的明确标题、说明和重试操作；未使用模拟审核数据掩盖连接故障。
- 个人中心现在使用后端 `certificationStatus` 区分待审核、拒绝和未提交；待审核不再显示“去认证”，拒绝后给出“重新提交”入口。
- 清除本地缓存后立即清空旧身份与统计，并重新登录后刷新个人中心；旧 Token 的晚到响应不能恢复旧账号资料，也不会使新登录会话被错误登出。失效的物品图上传和私有图下载同样拒绝旧会话结果。
- 详情页申请、公开评论和发布者结案/重新开放/延期/删除加入单次操作锁；发布者操作待详情刷新后才解锁，评论发送期间继续输入的文字不会被旧请求清空。
- “我的发布”列表的删除和延期也限制为单次确认、单次请求；操作取消或失败后恢复按钮。
- 详情页公开评论列表按请求顺序更新，旧响应不会覆盖新评论或新物品的评论状态。
- 详情页进入时重新读取后端身份状态，认证通过后无需重启小程序即可申请及评论；状态尚未确认或请求失败时不误用旧身份。认证页每次显示时也刷新状态并同步全局身份。
- 识图确认弹层之后若首图被删除，不再发出无效请求；识别过程中锁定图片增删，防止返回结果与所选图片错位。
- 个人中心在普通网络失败时不再清掉上次确认的全局身份；刷新请求晚到时也不会覆盖较新的用户资料。错误态改为与校园主题一致的图标、说明和重试按钮，已在微信开发者工具实际查看。
- 申请管理页在确认与处理期间锁定按钮，避免重复批准请求；私信发送中输入的新草稿不会被上一条发送成功后清空。
- 编辑加载失败现在留在原物品的编辑态并提供重试；发布 Tab 的旧编辑加载、上传、识图与提交结果不能写进新打开的物品表单。若识图确认期间首图改变，必须重新确认。
- 旧帖若仍存 URL 图片，编辑页不把 URL 当作资产 ID；未改图片时保存会保留旧记录，主动更换时才传受控资产列表。旧 URL 不再直接展示，页面有明确提示。
- 公开物品接口也不再返回旧 URL，只返回可识别的受控图片资产 ID，并通过 `legacyImagesPresent` 告知编辑页原记录有旧图片；数据库旧值未被自动删除。
- 提交或 AI 识图处理中锁定文字、类型与分类，避免成功回调覆盖用户刚输入的草稿；失败后恢复编辑。
- 小程序测试现为 62 项且全部通过，覆盖用户同意识图后仅传本人已上传的物品资产 ID。后端 `mvn verify` 通过，30 项单元测试通过、9 项 MySQL Testcontainers 测试因 Docker 引擎不可用而跳过。真实智谱调用与真机闭环仍待私有密钥、可运行后端和测试环境。

## 2026-09-24：开发者工具复核与环境配置防回退

- 重新检查微信开发者工具：上次的白屏未持续，首页、发布页和个人中心均已实际渲染，工具显示 0 个问题；未连接本地 API 时首页和个人中心正确显示连接失败及重试。由于后端未启动，仍不能据此认定申请、私信等真实流程已通过。
- 小程序运行环境无法识别时不再默认为开发版并连接 `localhost`，而是拒绝发起 API 请求；正常开发版保留本地开发地址。新增配置回归测试，当前小程序 27 项 Node 测试通过。
- 本次后端 `mvn verify` 构建通过，21 个单元测试通过；Docker Engine 未运行，8 个 MySQL Testcontainers 集成测试跳过，真实数据库流程仍未完成本轮验证。
- “我的发布”现与详情页一致：进行中物品在到期前 3 天可延期，超过到期时间但定时任务尚未更新数据库时立即显示已过期并允许延期；已解决物品不显示延期。相应回归测试通过，小程序测试增至 28 项。开发者工具重新编译该页后显示 0 个问题。
- 公开评论中的历史电话号码现在连同作者昵称一起遮盖，新设置昵称不得包含电话号码；后端对应测试通过。最新 `mvn verify` 共 22 个单元测试通过、8 个集成测试因 Docker Engine 未运行而跳过。
- 校园卡认证页的“一学号一账号”说明原先没有后端约束；现增加提交冲突检查与 Flyway V4 唯一索引，历史重复数据不会被自动清理。新增真实数据库测试，待 Docker 可用时执行并验证迁移。
- AI 识图启用链路新增模拟智谱接口测试：核对固定 HTTPS 接收方、模型名、Bearer 鉴权、仅物品图的 base64 数据格式与限额用尽时不出站；模型返回含分隔手机号时先遮盖再填表；第三方故障不透出原始响应。最新 `mvn verify` 26 个单元测试通过、9 个 MySQL 集成测试因 Docker 不可用而跳过；尚未用轮换后的真实密钥调用智谱。

## 2026-09-24：私信历史与新消息刷新

- 会话消息接口增加 `beforeId` 游标和 `hasMore`，服务端校验会话参与者并返回升序消息；小程序聊天页可加载更早的 50 条历史。
- 聊天页可见时每 10 秒轻量刷新并合并新消息，离开即停止；阅读旧消息时提示新消息且点击后定位到底部，刷新失败保留既有聊天并提供重试，结案状态同步后禁用发送。
- 补充会话分页权限与页面加载/刷新测试。完整数据库联调仍需可用的 Docker 或开发数据库配置。
- 本次 `mvn verify` 构建通过：21 个单元测试通过、8 个 Testcontainers 测试因 Docker 引擎不可用被跳过；小程序 24 项 Node 测试通过。微信开发者工具重新编译后未显示 WXML 模板错误，但本地 API 未启动，模拟器无法走通真实私信。

## 2026-09-24：模拟器复核与组合搜索

- 微信开发者工具实编译发现私信列表的 `wx:else` 与 `wx:for` 同节点错误，改为条件 `<block>` 后编译通过；补充 WXML 结构与事件处理器检查。
- 首页和个人中心在本地 API 未启动时显示清晰的连接失败/重试状态，不再把 `request:fail` 暴露给用户；修复首页横幅的转义字符显示。
- 关键词搜索现保留类型与分类筛选；新增服务层单元测试。`mvn verify` 的 12 个单元测试和 7 个前端契约测试通过，但本轮 Docker 未运行，6 个 Testcontainers 测试被跳过，真实流程仍待复测。
- 开发者工具曾显示旧预览，重新打开当前项目后已核对新源码生效。本机 MySQL 端口可用，但项目的数据库凭据环境变量未配置，后端无法用于本轮联调。
- 后续检查发现发现列表、我的发布和通知都只显示第一页；现补充滚动加载、加载失败重试和切换筛选条件时的旧响应丢弃。我的发布状态筛选移至数据库查询，个人中心统计取服务端总数，避免把前 20 条当作全部。
- 详情、收到的申请和私信列表去除页面初次进入时的重复请求，并保护较新页面数据不被旧请求覆盖；前端页面与请求测试扩展到 14 项。Docker Desktop 启动命令未能使服务就绪，已停止等待中的命令，未更新或重置 Docker。
- “我的申请”列表也加入新旧请求隔离，避免从详情返回后的旧响应覆盖最新申请和对应私信入口。
- 发布页增加提交中防重复点击，阻止上传或 AI 识图未完成时提交，并为失败后的重试补回归测试。
- 图片上传与私有校园卡图片下载等待启动时的微信登录完成后再读取令牌；登录失败时不发送匿名图片上传请求。
- 没有令牌时媒体请求直接停止，不发送校园卡或物品图片文件。
- 媒体请求遇到 401 时与普通 API 一样清除过期身份并触发一次重新登录，避免上传或查看校园卡图片时只显示模糊错误。
- 管理员认证审核页按请求轮次和申请 ID 校验校园卡下载结果，避免刷新列表后把旧照片展示在另一名申请人名下。
- 认证照片未加载成功前禁用“通过”，加载失败可重试，防止管理员未核对图片就误通过申请。
- 详情页按到期时间立即隐藏申请与评论入口；服务端公开评论也检查到期时间，不依赖每分钟运行的过期状态定时任务。
- 公开评论与物品字段统一手机号识别规则，覆盖用空格或连字符分隔的号码，历史评论读取时同样遮盖。
- 认证审核和重新提交补事务与状态限制；拒绝时用明确 SQL 清除用户姓名/学号，重新提交时清空旧审核信息，避免通用更新忽略 `null`。
- 最新一次微信开发者工具视觉复核遇到工具内构建停在 `getUvCodeWhitelistMiniProgram`，模拟器白屏；此前短暂显示 WXML 错误占位，但构建面板未给可定位行号。故不能把本次预览记为通过，待工具恢复后需重新编译并实看发布页、个人中心。

## 2026-09-24：微信登录可靠性与检查补充

- 微信 `jscode2session` 改为受超时约束的客户端与 JSON 解析，严格编码登录 code，不记录可能包含 AppSecret 的请求地址。
- 补充微信接口异常/响应及生产配置单元测试；CI 新增小程序 JavaScript 语法检查。
- 校园卡认证页移除没有实际入口的协议同意文案，改为说明资料用途与照片访问范围。正式法律文本和真机验收仍需上线前确认。
- 本机本次 `mvn verify` 的单元测试通过，但 Docker 不可用导致 6 个 Testcontainers 集成测试跳过；不能将该结果视为完整集成验证。

## 2026-09-24：真实数据库验证与隐私补强

- 本机 Docker 引擎临时恢复后，`mvn verify` 使用 MySQL Testcontainers 实际执行 6 个集成测试，Flyway V1–V3 均成功，0 失败、0 跳过；18 个小程序 JavaScript 文件通过语法检查。
- 物品公开标题、描述、地点和标签拒绝新填手机号，公开详情与搜索列表会遮盖历史文本中的手机号；新增图片/标签编辑持久化和隐私回归测试。
- 开发配置移除固定 JWT、默认数据库账号/密码；本机需显式设置环境变量。
- 当前源码密钥扫描（排除未跟踪的本机 `.claude/settings.local.json`）无其他命中，并将 `.claude/` 加入 Git 忽略规则。该本机文件里的 Bearer/JWT 需单独评估是否撤销；未读取或改写其值。
- Docker Desktop 4.71 的残留 socket 启动问题尚未持久修复；用户选择稍后自行更新，当前引擎可用于本次测试，不应将其视为已解决的部署问题。

## 2026-09-23：校园上线安全与申请私信闭环

- 生产默认拒绝缺失的数据库、JWT、微信凭据和非 HTTPS API 域名；开发 mock/演示数据只在 dev profile。
- Flyway V1-V3 覆盖现有表、申请唯一约束、会话/聊天、媒体资产和 AI 使用次数；旧电话与坐标列暂保留以兼容迁移，但新接口不再读取、写入或返回。
- 申请由物品类型决定认领或线索；批准在事务中切为 processing、关闭其他申请并创建私信。结案和重新开放由发布者执行，关闭会话。
- 发布和编辑只接受本人上传的物品图片资产 ID；校园卡图进入私有存储并由授权接口读取。
- 清除小程序网络异常时的假数据、电话入口和已解决物品延期按钮，新增申请管理和文本私信页面。
- AI 任意 URL 入口已移除；获得用户对智谱传输的明确同意后，识图只发送本人主动选择的物品资产图片，并添加每日限额、超时和安全错误返回。部署时仍需启用开关并配置轮换后的密钥。
- 新增 Testcontainers 集成测试和 CI；当日 Docker 不可用导致本机容器测试暂未执行，次日已完成真实 MySQL 验证。

以下是历史开发记录，其中“电话联系”和“mock fallback”等设计已被本次改造替代。

## 2026-05-26

### 1. WXML 编译错误：wx:else 找不到配对的 wx:if

**现象**：`Bad attr wx:else with message: wx:if not found`

**原因**：`wx:else` 和 `wx:for` 写在了同一个标签上。微信小程序编译器先展开 `wx:for`，导致 `wx:else` 找不到前面相邻的 `wx:if`。

**修复**：用 `<block wx:if>` 和 `<block wx:else>` 做条件分支，把 `wx:for` 放在 `<block>` 内部的子元素上。

**文件**：`pages/admin-cert/admin-cert.wxml`

---

### 2. 业务逻辑重构：审批制 → 直接联系 + 评论

**改动**：
- 取消"申请认领/帮助 → 发布者审批"流程
- 招领帖（found）：浏览者点"联系TA"复制手机号去微信联系
- 寻物帖（lost）：路人可评论提供线索 + 捡到的人点"联系TA"
- 新增 `comments` 表、`Comment` 全套后端、前端评论区
- `items` 表新增 `phone` 字段存储联系方式

**文件**：新建5个、修改10个

---

### 3. 个人中心"消息"入口重复

**现象**：统计栏的"消息"和菜单栏的"消息通知"都跳转到同一页面。

**修复**：去掉菜单栏的"消息通知"，只保留统计栏入口；统计栏新增"已解决"计数列；菜单分为"认证与管理"和"账号与设置"两组。

**文件**：`pages/mine/mine.wxml`, `mine.wxss`, `mine.js`

---

### 4. 边界问题修复（7项）

| # | 问题 | 修复 |
|---|------|------|
| 1 | 手机号在公开接口暴露 | 详情/列表接口隐藏 phone，新增 `GET /items/{id}/contact` 需登录获取 |
| 2 | 过期帖子还能联系 | 非发布者 + 过期/已解决 → 不显示底部联系按钮 |
| 3 | 过期帖子还能评论 | 后端 `CommentController.createComment` 加 status != active 拒绝 |
| 4 | 评论不显示用户名 | `getCommentsByItem` 返回附带 nickname |
| 5 | 发布者评论自己的帖子 | 后端拒绝 + 前端发布者不显示评论输入框 |
| 6 | 5分钟内重复评论 | `CommentMapper.countRecentDuplicate` 加5分钟窗口检测 |
| 7 | 发布后不能修改 | 详情页加"编辑"按钮，发布页支持编辑模式（调 update 接口） |

---

### 5. 物品分类筛选功能

新增 `items.category` 字段，6个预设分类：证件卡片、电子产品、服饰配件、学习用品、生活用品、其他物品。

**文件**：修改 `Item.java`, `ItemController.java`, `ItemService/Impl`, `DataInitializer.java`, `api.js`, `publish.js/wxml`, `index.js/wxml/wxss`

---

### 6. 真实微信登录

**改动**：
- `POST /api/auth/login` 从接收 `openid` 改为接收 `code`
- 后端调用微信 `jscode2session` 接口换取真实 openid
- 开发模式兼容：secret 未配置时自动用 `mock_openid_demo`，不影响开发

**文件**：`application.yml`, `AuthController.java`, `api.js`, `app.js`

---

### 7. AI 智能识图填表（智譜 GLM-4.6V-Flash）

**功能**：发布页上传图片后点击"AI智能识别"，自动填入标题、描述、分类。

**文件**：新建 `AiController.java`，修改 `api.js`, `publish.wxml/js/wxss`

---

### 8. 编译错误：List<Certification> 无法转换为 Certification

**原因**：`CertificationService.findByUserId()` 返回 `List<Certification>`，但 AuthController 里用成了单个对象。

**修复**：改为 `existingList.get(0)` 取第一个元素。

**文件**：`AuthController.java:161`

---

### 9. 编译错误：CertificationService 缺少 findById/update 方法

**原因**：写 AuthController 时使用了 `certificationService.findById()` 和 `.update()`，但这些方法没有被定义。

**修复**：在 `CertificationService` 接口和 `CertificationServiceImpl` 中新增这两个方法。

**文件**：`CertificationService.java`, `CertificationServiceImpl.java`

---

### 10. 智譜 API JWT Token 生成失败：密钥长度不够

**现象**：`The specified key byte array is 128 bits which is not secure enough for any JWT HMAC-SHA algorithm`

**原因**：智譜 API Key 的 secret 部分只有 128 位（16字节），JJWT 要求 HS256 密钥 >= 256 位。`SecretKeySpec` 同样被 JJWT 拒绝。

**修复**：放弃 JJWT，改为手动构造 JWT —— Base64URL 编码 header/payload，用 `javax.crypto.Mac`（HmacSHA256）直接计算签名，手动拼接成完整 JWT。

**文件**：`AiController.java — generateZhipuToken()`

---

### 11. 微信开发者工具预览报错：代码包超过 2MB

**现象**：`source size 2199KB exceed max limit 2MB`

**原因**：`uploads/images/` 目录下有大文件（3张 649KB 的 JPG），被一起打包到了小程序代码包。

**修复**：
1. 删掉测试图片（~2MB）
2. 在 `project.config.json` 的 `packOptions.ignore` 中配置忽略 `backend/`、`uploads/`、`*.md`、`*.ps1`
3. 这样以后上传新图片也不会超出限制

**文件**：`project.config.json`

---

### 12. AI 识别失败：图片URL无法被智譜访问

**现象**：`"error":{"code":"1210","message":"图片输入格式/解析错误"}`

**原因**：上传后的图片URL是 `http://localhost:8080/images/xxx.jpg`，智譜服务器无法访问 localhost。

**修复**：新增 `convertToBase64DataUrl` 方法 —— 检测到 localhost URL 时，读取本地文件转为 base64 data URL 再发给智譜。

**文件**：`AiController.java — convertToBase64DataUrl()`

---

### 13. 本地图片路径映射错误

**现象**：图片转 base64 时报 `\images\xxx.jpg` 找不到。

**原因**：上传接口返回的 URL 路径是 `/images/xxx.jpg`，但实际文件存储在 `{user.dir}/uploads/images/xxx.jpg`。路径不匹配。

**修复**：在 `convertToBase64DataUrl` 中将 `/images/` 替换为 `/uploads/images/`。

**文件**：`AiController.java — convertToBase64DataUrl()`

---

## 历史项目状态快照（2026-05-26，已归档）

以下状态表保留作早期开发记录，其中“电话联系”、旧 URL 识图等描述不代表当前实现；当前行为以 README、API.md 和上方较新的日志为准。

### 已完成的功能模块

| 模块 | 状态 |
|------|------|
| 用户认证（微信登录 + 校园卡认证）| 完成 |
| 物品发布（寻物/招领 + 分类）| 完成 |
| 首页列表（类型筛选 + 分类筛选 + 搜索）| 完成 |
| 物品详情（联系TA + 评论区）| 完成 |
| 消息通知中心 | 完成 |
| 个人中心 | 完成 |
| 管理员认证审核 | 完成 |
| 物品编辑 | 完成 |
| 延期/标记已解决/删除 | 完成 |
| AI 智能识图填表 | 完成 |
| 多模态搜索（CLIP） | 未开始 |

### 待办

- [ ] 获取微信 AppSecret 完成真实登录
- [ ] 多图上传
- [ ] 首页 UI 优化
