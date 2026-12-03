# 后端

2026-12-03 当前源码完整 `mvn --offline --batch-mode verify`：244 项通过（Surefire 238、Failsafe 6），前端 188 项通过；识图提供方已从智谱 GLM 切换为通义千问 Qwen3.7-Flash（阿里云百炼 OpenAI 兼容）。`AiControllerTest` 15 项、`AiHttpIntegrationTest` 9 项、生产配置测试覆盖 endpoint、Bearer Key、Data URL、模型、401/403/404、400 内容审核、429 频率/额度、5xx、超时、非法 base URL 和不泄露正文/Key。配置为 `DASHSCOPE_API_KEY`、`QWEN_MODEL`（默认 `qwen3.7-flash`）、`QWEN_BASE_URL`（默认 `https://dashscope.aliyuncs.com/compatible-mode/v1`，仅允许两个 DashScope 官方域名）；未配置 Key 时 503。本机已配置 Key 并完成一次真实识别（assetId=10 演示图，HTTP 200，6.755 秒，字段有效）；真实相册照片、内容审核异常与真机回填仍待验收。旧 `ZHIPU_*` 不再使用并应撤销。JAR 34,289,538 字节，SHA-256 `662e801b06cf7aa5e80b0d3c95d32afa04d14514480394cadeb50b3e3fe7ec70`；JAR 含构建时间戳，同源码重建可能不同。以下 2026-12-02 及更早条目保留为历史。

2026-12-02 当时源码完整 `mvn --offline --batch-mode verify`：227 项通过（Surefire 221、Failsafe 6），前端 188 项通过；业务可靠性审计修复（重新开放关闭 accepted、已读游标夹取、read-all maxId、通知稳定排序、评论路径/404、category 遮盖、pending 关闭通知）均有回归。dev 演示数据刷新 5 项与演示图片 4 项（含自动启动顺序）Testcontainers 回归保持通过；另有隔离真实 HTTP 冒烟（未写入用户 `example_db`）。dev 启动为 7 条初始演示帖补受控公开图片，资源/生成说明见 `src/main/resources/demo-media/`，prod 无该组件。JAR 34,286,770 字节，SHA-256 `6ae3d19469de39bb47d308d55cf0cf7162cd59d4b5667231f817a05bb80b1b10`；JAR 含构建时间戳，同源码重建可能不同，部署前以实际产物为准。本期规则：同一用户同物品同类型仅一条申请，被拒/重新开放后不能再次申请；自然过期不关闭 pending，续期后可继续处理；新评论不发系统通知。以下 2026-10-16 及更早条目保留为历史。

2026-10-16 00:33 当时源码独立构建 `mvn --offline --batch-mode -f backend/pom.xml verify`：208 项通过（Surefire 202、Failsafe 6），前端 185 项通过；没有复用旧项目编译产物，但复用本机已下载依赖。智谱 429 的安全分类和白名单诊断、每日限额独立错误码新增回归通过，上游全部模拟，不证明真实识图成功。本机已将经测试的 JAR 放回 `backend/target/lost-found-1.0.0.jar` 并核对 SHA-256；IDEA 原 8091 正常重启载入同版控制器，旧图／新图和匿名权限检查通过，没有新调用智谱。生产必填配置提前检查与实际 JAR 拒启动仍通过。下面更早数字保留为历史，生产和真机门槛没有被自动放行。

2026-10-15 23:49 最新完整 `mvn verify` 为 180 项通过（Surefire 177、Failsafe 3），前端 182 项通过。已移除发信时隐式推进已读游标的逻辑，防止未显示的对方消息被误清；新增单元／真实 HTTP MySQL 回归。IDEA 原 8091 配置正常重启载入修复，匿名物品与图片读取正常，匿名访问会话仍为 401；未改开发库、私有配置或真实识图次数。

2026-10-15 当前源码完整 `mvn verify` 为 178 项通过（Surefire 175、Failsafe 3），前端 182 项通过。原 Docker 数据库和 IDEA 8091 已正常启动；列表为空的原因为原 8 条在途帖子已过期，未造演示数据或延期。真实识图一次仍返回 502；新增诊断只在服务端记录上游整数 HTTP 状态，不记录照片、Key、响应原文或异常对象。诊断测试已通过，真实上游成功与最终运行环境仍未验收。

源码使用 Spring Boot 4.1.1、Java 17、MyBatis-Plus 3.5.17、MySQL 8、Flyway；最近一次完整构建为 2026-10-01 的 177 项后端回归通过（Surefire 174 项、Failsafe 打包 JAR 3 项）。IDEA 的原 8091 开发服务恢复连接原 Docker 数据库后已重启载入新旧资产读取隐私保护，物品接口仍返回 7 条，原公开图片可读取；这不代表真实 AI、真机 HTTPS 或生产部署已全部验收。接口定义见根目录 [API.md](../API.md)，部署配置见 [DEPLOYMENT.md](../DEPLOYMENT.md)。

开发环境显式选择 `dev` profile，并在本机设置 `DB_USERNAME`、`DB_PASSWORD` 与至少 32 字符的随机 `JWT_SECRET`；配置文件不提供默认凭据：

本机 IDEA 的原配置保留 `dev` 和私有环境文件引用，Program arguments（程序参数）当前为 `--server.port=8091 --app.public-api-base-url=http://localhost:8091/api`。这些是本机开发参数，不适用于生产。重新运行沿用此配置即可，不要把参数截断为 `--app.public-api-`，也不要填入 VM options 或环境变量文本中。

运行模式只能为单一 `dev` 或 `prod`，未指定时默认 `prod`。`prod,dev`、`dev,staging`、未知名称或将默认 profile 改成 `dev` 都会在数据库／业务对象初始化前拒绝启动，不能用叠加 profile 绕过生产校验。IDEA 的 Active profiles 与程序实参不要填写不同或多个模式。

生产配置检查同样在普通 Bean、连接池与 Flyway 初始化之前执行：数据库 URL／用户名／密码以及其他必填项不能缺失、全为空白或保留未解析占位符；报错仅显示配置项名称。先校验运行模式，`prod,dev` 不会因为缺少数据库凭据而掩盖模式错误。校验不会裁剪合法密码；`AI_ENABLED` 只能是 `true`／`false`，启用时提前要求 `DASHSCOPE_API_KEY`，并校验 `QWEN_BASE_URL` 为 DashScope 官方 HTTPS 兼容地址。这些规则不替你生成或修改实际凭据。

```powershell
mvn spring-boot:run -Dspring-boot.run.profiles=dev
```

在 IntelliJ IDEA 中运行 `LostFoundApplication` 时，到“运行 → 编辑配置”设置程序实参 `--spring.profiles.active=dev`（或 Active profiles 填 `dev`），并在该配置的环境变量中填入本机私有的 `JWT_SECRET`、`DB_USERNAME`、`DB_PASSWORD`。如数据库不在默认的 `localhost:3306/example_db`，再填 `DB_URL=jdbc:mysql://主机:端口/数据库名`。不要把密钥或密码写入共享的运行配置、源码或 Git。仅打开 Docker Desktop 不会自动创建数据库或提供这些环境变量；启动前需确认目标 MySQL 8 数据库已经可连接。

本机原开发库位于已有的 `lostp-mysql-dev` 容器，IDEA 读取本机被忽略的 `.env.local`。启动顺序为：打开 Docker Desktop → 确认原容器运行且 MySQL 就绪 → 运行 IDEA 原开发配置 → 小程序点击“重试”。容器的主机映射端口可能不是 3306；本机 MySQL80 服务监听 3306 不证明它就是项目原库，不能据此直接改 `DB_URL`。出现 `Communications link failure`／`Connection refused` 时，先核对目标主机、映射端口和容器状态，不重置数据库、创建替代库或更换密码。未成功启动后端前，小程序显示连接失败是正常错误提示。

建议同时设置 `MEDIA_UPLOAD_DIR` 为固定的本机绝对路径，并让 IDEA 与命令行共用同一目录。未设置时，开发环境默认使用相对于后端进程工作目录的 `uploads/media`；工作目录变化会导致数据库中的图片记录仍在、文件却读取不到。不要把长期使用的上传文件放在 Maven 的 `target` 目录，清理构建可能删除它们。

2026-10-16 本机私有配置已将图片目录从 `D:/LOSTP/backend/target/dev-media` 切到 `D:/LOSTP/uploads/media`：停服后复制原 8 个文件并逐一校验 SHA-256，原目录未删除；数据库相对路径不变。随后原 IDEA 配置启动成功，旧图可读，新生成的测试图也只写到新目录。这是本机开发路径，不是生产卷配置；原目录仅为切换前副本，不含后来新增的图片。若回退，须先停服、核对并复制新目录新增文件，不能直接切回旧目录造成记录与文件不一致。不要运行清理命令来验证迁移安全；生产应使用独立持久化私有卷并备份。

测试与打包：

CI 还在成功构建后重新解析依赖，使用根目录 `scripts/audit-maven-dependencies.mjs` 先拒绝两条 2026-09-22 Jackson 官方公告中的受影响范围，再查询 OSV 已知漏洞；两套 Jackson BOM 均覆盖为同分支修复版本。只发送第三方 Maven 坐标和版本，不发送私有配置或源码。网络／响应错误、空扫描和漏洞命中均不放行；本地公告门槛不能代替完整 OSV 查询。完整命令与扫描边界见 [DEPENDENCY_AUDIT.md](../DEPENDENCY_AUDIT.md)，不能把无命中解释为整个部署环境无风险。

项目的 `.mvn/maven.config` 对 Maven Central 下载设置连接 10 秒、无数据 60 秒的超时与有限重试，同时保留 Resolver 1.x 的 `aether.connector.*` 和 2.x 的 `aether.transport.http.*` 配置名。只设置后者不会对本机 Maven 3.9.9 的 Resolver 1.9.22 生效；超时也不是整个构建的总时限。不会禁用 HTTPS／证书或依赖校验。首次构建需要下载依赖，下载失败应先检查网络并重跑，不把旧的测试报告当作本次成功。

```powershell
mvn verify
```

集成测试使用 MySQL Testcontainers。完整测试需要 Node.js 22 或更高版本可通过 `node` 命令运行，并保留仓库根目录的 `pages`、`utils` 和 `tests`：HTTP 集成套件会启动 Node 执行真实小程序页面代码。Docker 不可用时部分旧容器测试本地会跳过，但新增的打包 JAR 测试会失败，因此完整 `mvn verify` 必须有可用 Docker；CI 也会检查各套测试确实执行且没有跳过。Flyway 在启动时执行 `V1` 至 `V4` 迁移并校验历史。`V4` 给在用学号添加唯一约束；若历史库已有重复学号，迁移会失败以等待人工核对，不会自动合并或删除身份数据。已有开发库可在备份后使用 `dev` profile 的 baseline 设置；生产旧库需先备份、核对结构和重复学号，再一次性设置 `FLYWAY_BASELINE_ON_MIGRATE=true` 迁移。

`HttpWorkflowIntegrationTest.realMiniProgramPageHandlersCompleteWorkflowAgainstIsolatedHttpAndMySql` 把真实页面处理函数与 API 适配器接到隔离测试服务，覆盖寻物／招领发布、多图编辑与标签保存、申请及重复点击、批准并创建私信、关闭其他申请、双方发信与已读、发送中的新草稿、重新开放并创建新会话、结案后只读。测试仅替代微信平台调用，不伪造业务 HTTP 响应；只使用临时账号、图片和数据库，不读本机私有配置、不访问真实微信或百炼。此联动检查验证页面代码与后端契约，布局、键盘和真机交互仍按根目录 `QA.md` 验收。

`WorkflowIntegrationTest` 同样使用 `prod` 与隔离 MySQL，测试凭据仅用于该容器和测试进程；不再用跳过生产校验的 `test` profile。运行配置拒绝用例则通过实际 Spring Boot 启动验证混合／未知模式先于数据库配置报错。

`ProductionStartupIntegrationTest` 另外以 `prod` profile 启动真实随机端口 HTTP 服务及全新 MySQL，检查生产配置校验器生效、四个迁移完成、无演示账号／帖子、无开发 CORS Bean，匿名受保护请求和 mock 登录被拒绝。测试不会调用真实微信或百炼服务；这些外部集成仍需使用实际部署配置按根目录 QA 清单验收。

`HttpWorkflowIntegrationTest` 的 7 个场景使用真实 HTTP、multipart 上传、JWT 和隔离 MySQL 验证认证审核／拒绝后重提、图片私有权限、发布编辑、申请审批、未读与私信、结案／重新开放、并发批准，以及 Jackson 3 的时间格式和实际 SQL 分页（相同创建时间以 ID 稳定排序），并执行上文的小程序页面联动流程。测试账号仅在隔离库创建，图片为生成的测试 PNG；不修改本机开发库、不调用真实微信／百炼。CI 要求这三套集成测试及下述识图集成测试均实际执行且没有跳过；真实小程序交互与真机 HTTPS 仍需单独验收。

`AiHttpIntegrationTest` 在 `prod` 下启用识图，以真实 HTTP、JWT、生成图片上传和隔离 MySQL 验证 5 次每日限额、8 个并发请求最多 5 次发送尝试、图片归属／认证／用途及任意 URL 拒绝，以及第三方错误、超时异常和畸形结果的安全 502。只有上游传输被 `MockRestServiceServer` 截获并模拟，不调用真实百炼或使用本机 Key；不验证真实平台可用性或实际超时等待时长。Docker 不可用时这套测试失败，不跳过。

`ImageControllerUploadTest` 的 7 项回归验证 JPEG／PNG／GIF 正常上传、按实际内容而非客户端 MIME 判断类型，以及空文件、字节／像素超限、伪装内容和无像素数据的截断 PNG 拒绝入库／落盘。像素限制先于首帧解码；这不是完整动画验证或 EXIF 元数据清除。

真实微信登录通过 `jscode2session` 换取 openid，连接与读取超时默认分别为 3 秒和 5 秒，可通过 `WECHAT_CONNECT_TIMEOUT`、`WECHAT_READ_TIMEOUT` 调整（例如 `5s`）。微信返回异常或网络失败时不会在日志中输出含 AppSecret 的请求地址。

`PackagedApplicationIT` 在打包后通过 Maven Failsafe 执行，真正用 `java -jar` 启动刚生成的 Boot JAR，而不是测试或 IDEA classpath。子进程只使用生成的测试配置和隔离 MySQL，不继承本机项目凭据；随机端口仅监听回环地址。三个场景检查默认生产模式、迁移／无演示数据／HTTP／拒绝 mock 登录、缺失 JWT 密钥拒绝启动，以及混合 profile 先于数据库变更被拒绝。测试结束只停止自己启动的子进程与临时容器。使用 `mvn verify` 包含打包及验证阶段，不单独运行 `integration-test`。[Maven Failsafe 生命周期说明](https://maven.apache.org/surefire/maven-failsafe-plugin/usage.html)

AI 识图的配置放在后端进程环境变量或 IDEA 的私有运行配置中：`AI_ENABLED=true`、`DASHSCOPE_API_KEY` 为阿里云百炼 Key，`QWEN_MODEL` 为模型标识（默认 `qwen3.7-flash`，可填快照 `qwen3.7-flash-2026-07-15`），`QWEN_BASE_URL` 默认 `https://dashscope.aliyuncs.com/compatible-mode/v1` 且仅允许 DashScope 官方 HTTPS 兼容地址，`AI_DAILY_LIMIT` 为每天限额（有效范围 1–5，0 或负数会被提升为 1，大于 5 按 5 执行）。旧 `ZHIPU_API_KEY`／`ZHIPU_MODEL` 不再使用。不要把这些值写入小程序源码。Spring Boot 不会自动读取项目根目录的 `.env.local`；使用该文件时需由启动工具显式加载，或将所需值填到 IDEA 环境变量中。改完需重启后端，真实识图仍由用户本人点击并确认后触发。
