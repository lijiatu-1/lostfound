# 部署与凭据

## 必做的外部动作

1. 撤销／轮换此前写入 Git 历史的旧智谱 Key；在阿里云百炼创建并妥善保管新的 `DASHSCOPE_API_KEY`；在 GitHub 撤销此前嵌入本机 remote URL 的访问令牌。工作区源码已去除明文值，本机 remote URL 已改为无令牌形式。仓库旧提交仍可能包含旧值，因此必须撤销旧凭据。
2. 在微信小程序后台配置正式 HTTPS request / upload / download 合法域名。生产 API 基址由部署私有配置提供，不可为 localhost。
3. 备份生产数据库和上传目录。旧 `phone`、`location_lat`、`location_lng` 列及旧记录暂保留；彻底清理与公开 Git 历史重写需单独确认。

新上传照片落盘前会清除 GPS／设备／时间／注释等附加元数据，仅重建方向及必要显示控制。下载与 AI 共用读取环节也对历史受控资产做同样保护：按实际文件大小限制读取，不能安全处理时拒绝返回，绝不回退原始字节。该保护不改写历史文件，也不隐藏图片本身的姓名、证件或电脑屏幕，不能撤回已有下载或缓存；旧照片与自定义 ICC 移除后的展示效果须另行验收，不能将读取测试当作历史磁盘资料已清理的证明。反向代理不得绕过应用直接暴露图片目录。

## 生产环境变量

`SPRING_PROFILES_ACTIVE=prod`，以及 `DB_URL`、`DB_USERNAME`、`DB_PASSWORD`、`JWT_SECRET`（至少 32 字符随机值）、`WECHAT_APPID`、`WECHAT_SECRET`、`PUBLIC_API_BASE_URL`（真实 HTTPS 域名，路径必须为 `/api`）、`MEDIA_UPLOAD_DIR`（持久化私有卷路径）。启用 AI 时还需 `AI_ENABLED=true`、`DASHSCOPE_API_KEY`；可选 `QWEN_MODEL`（默认 `qwen3.7-flash`）和 `QWEN_BASE_URL`（默认 `https://dashscope.aliyuncs.com/compatible-mode/v1`，仅允许 DashScope 官方 HTTPS 兼容地址）。旧 `ZHIPU_API_KEY`／`ZHIPU_MODEL` 不再使用。不应把这些值提交到 Git。

生产必填项缺失、全为空白或占位符未解析时，在普通组件／数据库连接池／Flyway 初始化之前拒绝启动，错误仅指出配置项名称，不打印值或原始解析异常。先检查运行模式，再检查生产配置；不能以空密码、混合 profile 或延后检查绕过。合法密码中的首尾空格不由校验器改写；无效的 `AI_ENABLED` 会被拒绝，启用 AI 时同样提前要求非空 `DASHSCOPE_API_KEY`；`QWEN_BASE_URL` 必须为 DashScope 官方 HTTPS 兼容地址。环境配置仍须由服务管理器注入，应用不会自动读取本机 `.env.local`。[Spring 初始化阶段说明](https://docs.spring.io/spring-framework/reference/core/beans/factory-extension.html)

`JWT_SECRET` 去除首尾空白后的有效长度必须至少 32 字符，不能用空格补足；仍需自行生成高熵随机值，长度校验本身不能证明密钥随机。修改密钥会使已有 JWT 失效，用户需要重新登录。

只支持单一 `prod` 或显式 `dev`，未指定时默认 `prod`。禁止 `prod,dev`、额外叠加 profile、未知名称或隐式默认 `dev`；启动校验在数据库和演示初始化前拒绝这些配置。部署服务、IDEA 与命令行须统一运行模式，不能通过另一套 profile 绕过必填配置或 HTTPS 规则。

前后端均拒绝 IP 地址、`localhost` 及其子域名、保留的示例／测试域名；API 地址不能包含账号密码、查询参数或片段，也不能使用 `/v1/api` 等不同路径。显式端口须在 1–65535 内；微信后台登记的合法域名和端口仍须与实际部署一致。

首次迁移全新库时 Flyway 自动执行 V1 至 V4。已有旧库需先备份和核对旧结构，再临时设置 `FLYWAY_BASELINE_ON_MIGRATE=true`；成功后恢复为 false。若旧 `applications` 存在同一物品、申请人和类型的重复行，V2 的唯一约束会拒绝迁移；若 `users.student_id` 存在重复非空学号，V4 会拒绝迁移。均需人工核查后处理，不能盲目删除或合并身份数据。

首次管理员需由运维人员在核实本人微信账号后，通过受控数据库操作将对应 `users.role` 设为 `admin`；生产不会自动创建演示管理员。管理员账号应使用独立强凭据与审计流程维护。

小程序构建前必须复制 `utils/runtime-config.example.js` 为忽略提交的 `utils/runtime-config.local.js`，填体验版和正式版 API 域名；该文件可由私有构建配置注入，不要提交示例域名作为正式配置。正式版或体验版使用非 HTTPS / localhost 时客户端拒绝请求。

`project.config.json` 的打包规则明确排除 `.env*`、后端、用户上传目录、Git／IDE／助手配置、测试与工具脚本、文档及常见密钥文件。`suffix` 是字面后缀，须写 `.md`／`.ps1`，不能写 `*.md`／`*.ps1`。不要用 `packOptions.include` 覆盖这些边界；上传前仍须在开发者工具核查代码包文件列表。`utils/runtime-config.local.js` 则必须参与小程序构建，它仅可包含客户端公开 API 基址等配置，绝不能放数据库密码、JWT 密钥、微信 AppSecret、智谱旧 Key 或 `DASHSCOPE_API_KEY`。Git 忽略与小程序打包忽略是不同机制，不能互相替代。

2026-09-30 曾核对开发配置的官方代码依赖分析导出清单：60 个文件，229463 字节，全部是允许的运行文件且当时文件大小与工作区一致；页面、六张底部图标和公开运行配置都保留。随后修改识图确认处理，旧报告已因文件大小变化被脚本拒绝，不能代表当前源码。此前源码及公开运行配置的脱敏密钥扫描无命中。旧报告副本为本机忽略的 `backend/target/mini-program-analysis-20260930.json`。可用 `node scripts/audit-mini-program-package.mjs <报告.json>` 检查未知文件、遗漏、重复和大小不一致；这不是编译器，也不读取私密配置或执行上传。须重新编译导出当前报告，换正式域名或再改代码后也须重验，不能用旧清单或同大小校验证明内容未变化；最终上传字节及正式配置仍需现场验收。

## AI 识图现状

2026-12-03 当前提供方：**通义千问 Qwen3.7-Flash（阿里云百炼 OpenAI 兼容接口）**。官方文档确认：兼容基址 `https://dashscope.aliyuncs.com/compatible-mode/v1`（国际站 `https://dashscope-intl.aliyuncs.com/compatible-mode/v1`），识图调用 `POST /chat/completions`，鉴权 `Authorization: Bearer $DASHSCOPE_API_KEY`；模型别名为 `qwen3.7-flash`，快照为 `qwen3.7-flash-2026-07-15`，支持文本、图像、视频输入并以文本回答。OpenAI 兼容视觉输入支持 `messages[].content` 数组中的 `{"type":"image_url","image_url":{"url":"data:image/jpeg;base64,..."}}` Data URL，响应文本在 `choices[0].message.content`。参考 [OpenAI Chat 兼容](https://help.aliyun.com/zh/model-studio/compatibility-of-openai-with-dashscope)、[图像与视频理解](https://help.aliyun.com/zh/model-studio/vision)、[qwen3.7-flash](https://help.aliyun.com/zh/model-studio/qwen3-7-flash)、[错误码](https://help.aliyun.com/zh/model-studio/error-code)。

应用把 `QWEN_BASE_URL` 去尾斜杠后拼接 `/chat/completions`，并强制 HTTPS 且 host 仅为 `dashscope.aliyuncs.com`／`dashscope-intl.aliyuncs.com`、路径为 `compatible-mode/v1`；不接受任意代理 URL。连接超时 5 秒、读取超时 30 秒（前端仍 45 秒）。DashScope 错误分类：超时 `AI_PROVIDER_TIMEOUT`；其他 I/O `AI_PROVIDER_UNAVAILABLE`；5xx `AI_PROVIDER_BUSY`；401/403/404 `AI_PROVIDER_REJECTED`；400 且 `error.code` 含 `data_inspection` 为 `AI_RECOGNITION_FAILED`（内容审核，可换图或手填）；429 的 `limit_requests`／`Throttling.RateQuota`／`rate_limit` 为 `AI_PROVIDER_RATE_LIMITED`，`insufficient_quota`／`account_arrears`／`Throttling.AllocationQuota` 等为 `AI_PROVIDER_QUOTA_EXCEEDED`，权限类为 `AI_PROVIDER_ACCOUNT_UNAVAILABLE`，未知为 `AI_PROVIDER_RESTRICTED`。只读取至多 4096 字节错误体的字符串 `error.code`，日志只记 HTTP 状态与规范化白名单码或 `unknown`，不记录正文、Key、照片或异常对象。

2026-12-03 本机已配置 `DASHSCOPE_API_KEY` 并完成一次真实识别（assetId=10 演示图，HTTP 200，6.755 秒，字段有效）；真实相册照片、内容审核异常与真机回填仍待验收。未配置 Key 时 AI 仍返回 503；旧 `ZHIPU_API_KEY` 不再使用并应撤销／轮换。

以下 2026-10-16／10-15 记录属于旧提供方（智谱）历史，不代表当前 Qwen 行为：

2026-10-16 旧提供方历史诊断：用户协助完成新报告后，按既有照片／智谱授权，仅对原获准饮料瓶资产 8 调用一次，HTTP 200／5736 ms，标题、描述和分类字段有效，内容含饮料／瓶子，分类为生活用品。没有重新上传、自动重试、换模型或重置次数，也没有发布帖子；本机 API 的单次成功不证明小程序页面实际回填、真实微信和手机 HTTPS 已通过。00:06 的历史失败只能确认上游 HTTP 429，无法反推当时业务码；如果再次发生，应核查当次安全诊断，不得发送 Key 或连续调用猜测。

旧提供方历史错误处理参照[智谱官方错误码](https://docs.bigmodel.cn/cn/api/api-code)：429／1302 为频率受限，1305 为繁忙，已知平台限额和账号／权限码分别显示固定提示，其他 429 明确为原因未定的上游限制。只诊断白名单业务码或 `unknown`，不记录原始错误正文、消息或异常；最多解析 4096 字节错误正文不代表传输层响应限长。所有上游失败仍为 HTTP 502；本地五次上限返回 HTTP 429／`AI_DAILY_LIMIT_REACHED`。前端不再按“限额／次数／429”等提示文字猜测每日用尽。详见 [API 契约](API.md)。新实现不能补出历史失败的业务码，当前成功也不证明旧失败原因已根治。

开发包当前证据：2026-10-16 15:02 实际导出报告核验通过，60 文件／231526 字节，无未知／缺失／重复／大小不一致；副本 `backend/target/mini-program-analysis-ai-reasons-20261016.json`，SHA-256 为 `AB7EB80FB0800FE77BAD47A083B06B629DAA4712C53356DE59331B274AC5DFD2`。它替代已过期的 10 月 15 日报告作为当前开发配置清单证据，不是生产配置或最终上传字节证明。同大小不是逐内容核验，HTTP 开发基址不能用于手机／正式版；改前端或注入生产 HTTPS 域名后仍须重新编译、导出和检查。

2026-10-15 旧提供方历史：实际模拟器可打开识图确认窗口，取消后照片保留；单次确认发送仍返回旧分类 502／`AI_PROVIDER_BUSY`，成功回填门槛未通过。当时的诊断仅记录 HTTP 状态，不能从旧错误反推业务码；当前诊断范围以上一段为准，仍禁止打开请求／响应正文或 Authorization 头日志。任何新增调用仍需本人主动确认，不自动重试或切换模型。

旧版可提交任意图片 URL 的识图方式已移除。用户主动点击并确认识图时，新接口先检查 JWT、校园认证、本人图片资产用途与归属，以及文件大小和像素上限，再将这张物品图的 Data URL 发送到固定的 DashScope OpenAI 兼容地址。设置 `AI_ENABLED=true` 和 `DASHSCOPE_API_KEY` 才启用；默认每人每天 5 次，`AI_DAILY_LIMIT` 有效范围为 1–5（0 或负数会被提升为 1，大于 5 按 5 执行）。未配置 Key 或未启用返回 503，次数用尽返回 429，调用超时或失败返回安全的 502 错误，用户可手动填写。小程序在发送前会向最终用户展示图片接收方与用途（通义千问／阿里云百炼）；上线前仍需在真机上用新 Key 验收一次。

模型名通过后端环境变量 `QWEN_MODEL` 更改，默认 `qwen3.7-flash`，可填快照 `qwen3.7-flash-2026-07-15`；`QWEN_BASE_URL` 默认 `https://dashscope.aliyuncs.com/compatible-mode/v1`，国际站可用 `https://dashscope-intl.aliyuncs.com/compatible-mode/v1`。官方文档目前建议新项目使用业务空间专属域名，但本应用本期按安全口径仅放行上述两个 DashScope 域名；如必须使用专属域名，应另行评审后再放开。模型名只能包含字母、数字、点、下划线和连字符（1–80 字符），不能填 URL；客户端不能自行选择模型或更改接收方。修改配置后需重启后端。

## 上线前验收

2026-12-03 当前完整构建（识图提供方切换后）：后端 244 项（Surefire 238 + Failsafe 6）、前端 188 项全部通过，0 失败／错误／跳过；AI 单元／隔离 HTTP／生产配置测试覆盖 DashScope endpoint、Data URL、401/403/404、400 内容审核、429 频率/额度、5xx、超时与不泄露正文/Key。JAR 为 `backend/target/lost-found-1.0.0.jar`（34,289,538 字节），SHA-256 `662e801b06cf7aa5e80b0d3c95d32afa04d14514480394cadeb50b3e3fe7ec70`。本机已配置 Key 并完成一次真实识别（assetId=10 演示图，HTTP 200，6.755 秒）；真实相册照片、内容审核异常与真机回填未验收；旧 `ZHIPU_*` 不再使用。本轮未新增依赖，OSV 仍为 2026-12-02 的 130 个第三方包 0 命中记录。以下 2026-12-02 及更早数字保留为历史。

2026-12-02 当时完整构建（业务可靠性修复后）：后端 227 项（Surefire 221 + Failsafe 6）、前端 188 项全部通过，0 失败／错误／跳过；隔离真实 HTTP 冒烟 33 步通过，覆盖重新开放关闭 accepted、已读边界、read-all 截止、评论路径/404 与主链路。JAR 为 `backend/target/lost-found-1.0.0.jar`（34,286,770 字节），SHA-256 `6ae3d19469de39bb47d308d55cf0cf7162cd59d4b5667231f817a05bb80b1b10`。本轮未新增依赖，OSV 仍为同日 130 个第三方包 0 命中。`demo-media` 与 `DemoMediaInitializer` 仅用于 dev；prod 虽随包携带资源文件，但不会生成资产或写入 `items.images`，部署时无需复制演示图片到生产媒体卷。未部署、未调用真实微信／智谱；真实生产 HTTPS、域名与双账号真机门槛不变。以下 2026-10-16 及更早数字保留为历史。

2026-10-16 00:33 当时独立源码完整构建：后端 208 项（202 + 6）、前端 185 项全部通过，0 失败／错误／跳过；隔离 MySQL 与模拟上游验证平台限制安全分类、本地第五次之后不再发送、错误不泄露秘密。独立 201 文件源码快照的禁网／只读脱敏扫描无命中，不覆盖私有配置或 Git 历史。IDEA 8091 正常重启，匿名列表与旧／新资产均 200，匿名会话 401；未再发送照片到智谱。以下更早数字为历史，实际部署、真实识图与双账号真机门槛仍保留。

2026-10-15 23:49 最新完整构建为后端 180 项（177 + 3）、JavaScript 182 项全部通过，新增发信与已读回执隔离的真实 HTTP／MySQL 回归；原开发 8091 已正常载入。POM 未变，依赖查询仍采用当日 23:34 的 130 包 OSV 无命中证据。本机完整测试不等于最终环境、真实智谱、双账号真机或生产 HTTPS 已通过，以下部署门槛继续保留。

2026-10-01 Spring Boot 4.1.1 的可执行 JAR 已完成构建与隔离 MySQL／HTTP 回归，真实小程序页面代码也已与隔离后端跑通申请私信闭环；打包后还以 `java -jar`、默认生产模式和独立临时配置执行了 3 项启动测试，验证迁移、无演示数据、受保护接口、拒绝 mock 登录和错误配置，合计后端 177 项通过。IDEA 原开发服务已在 8091 重启载入新旧资产读取隐私保护，原 V4 数据库沿用、7 条公开物品及原公开图片读取通过，未改私有配置或清理数据。隔离 JAR 测试不使用本机私有配置或真实微信／智谱，不等同于最终部署环境、反向代理与 HTTPS 已复验；依赖安全复核与真实小程序验收也尚未完成，先按 [部署前依赖审计](DEPENDENCY_AUDIT.md) 处理。下方启动示例仅说明运行方式，不是当前版本可以立即对公网部署的承诺。

在项目根目录执行 `node --test tests/*.test.mjs`，在 `backend` 目录执行 `mvn verify`，并执行密钥扫描和 [人工验收清单](QA.md)。测试需要 Node.js 22+ 和可用 Docker（MySQL Testcontainers）；CI 会检查测试实际运行。图片目录的访问应由应用接口控制，不要在反向代理中把 `uploads/media` 直接映射为静态目录。

### 后端构建与启动

`mvn verify` 成功后，将 `backend/target/lost-found-1.0.0.jar` 部署到 Java 17 运行环境。JAR 内条目包含构建时间戳，同一源码重建可能产生不同的 SHA-256；部署前应以实际产物计算并记录哈希，文档中的哈希只是当次构建记录，不能作为逐字节校验或可复现构建的证明。通过服务管理器或私有环境文件注入上述变量，然后运行：

```sh
java -jar lost-found-1.0.0.jar --spring.profiles.active=prod
```

应用默认监听 8080，可用 `PORT` 调整；外部 HTTPS 由反向代理／负载均衡终止，只转发 `/api` 到应用。数据库不得暴露到公网；上传目录须由服务账号可读写，持久化并与数据库一起备份，不能在每次发版时替换或清空。缺失必填配置或迁移失败时服务拒绝启动，应先修正原因，不要临时切成 `dev` 或禁用 Flyway 绕过。

若使用 `dev` profile 连接全新开发库，Tomcat 可能先于演示图片初始化接受请求；请等待 `media_assets=7`（或发现页 7 条演示帖均带图）后再操作。`prod` 不运行演示初始化。

更换已有图片目录时，先停止写入服务，按数据库中的相对路径完整复制文件并逐一核对哈希，再更改 `MEDIA_UPLOAD_DIR`、启动原配置并验证旧图／新上传。先保留旧目录，不直接移动或删除；切换后新文件只在新目录，回退前也要停服并核对新增文件，不能只改回环境变量。持久化目录不得放在 Maven `target`、临时目录或每次发布会替换的位置。本机开发目录已按此流程切到 `D:/LOSTP/uploads/media`，不表示生产路径或备份已配置完成。
