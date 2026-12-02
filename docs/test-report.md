# 独立验收报告（2026-12-02）

## 一、验收结论与范围

**结论：通过（有条件）——“只差部署”的代码与隔离环境门槛已满足；未发现阻塞明天演示或部署的缺陷。** 发现 1 个仅影响 dev 演示数据兜底的边界缺陷（同一演示账号发布与种子同名的物品会被一并续期），当前 `example_db` 与 prod 均不受影响，不阻塞本轮演示；真实微信登录、双账号真机、生产 HTTPS、生产图片卷、最终小程序代码包与远端 CI 仍未验证。

- 被测提交：`ffd727f`（`ffd727fd1bbc8a6695fe8617b64468f88fd54738`），分支 `main`，与 `origin/main` 一致；验收开始时工作树干净。
- 环境：Windows 10.0.26200 x64；Node.js v24.15.0；Java 17.0.18；Maven 3.9.9（`--offline`）；Docker Desktop；开发库 `lostp-mysql-dev`（`example_db`）与 8091 现有 dev JAR；独立临时 MySQL 8.0.46 容器。
- 验收范围：全量前端/后端回归、JAR 产物与哈希、8091 实际发现页、隔离库 dev 演示数据刷新（首启/刷新/幂等/prod 不触发）、演示主链路真实 HTTP 冒烟、部署门槛静态与空库启动核对、QA.md 更新。
- 本轮未执行：任何部署、上传、清库、删除用户上传文件、真实微信或智谱调用；`example_db` 只做只读查询，测试数据只进入临时容器/临时库并已清理。

## 二、逐项结果

| # | 检查项 | 实际命令/证据 | 预期 | 实际结果 | 状态 |
| --- | --- | --- | --- | --- | --- |
| 1 | 前端全量回归 | 根目录 `node --test tests/*.test.mjs`；[前端日志](test-evidence/20261202-frontend-tests.log) | 全部通过且 0 跳过 | `tests 185 / pass 185 / fail 0 / skipped 0 / todo 0` | **通过** |
| 2 | 后端全量回归 | `cd backend && mvn --offline --batch-mode verify`；[后端日志](test-evidence/20261202-backend-verify.log) | BUILD SUCCESS，0 失败/错误/跳过 | `BUILD SUCCESS`；Surefire **204**、Failsafe **6**，合计 **210**，Failures/Errors/Skipped 均为 0；耗时 03:17 min | **通过** |
| 3 | JAR 产物 | `ls -l` / `sha256sum`；实际 `java -jar` 启动 | 存在、可执行、哈希与报告一致 | `backend/target/lost-found-1.0.0.jar`，**33,529,605 字节**，SHA-256 `9fbae260ed9d2111e53663078d06a9350a34571d40a4ed0e2778891ee31a7b7e`；`java -jar` 实际启动：主流程 dev 3 次、prod 同库 1 次、空库 prod 1 次、边界 dev 2 次均成功，另有 1 次非法 HTTP 基址按预期拒绝启动 | **通过** |
| 4 | 8091 实际发现页 | `GET http://127.0.0.1:8091/api/items?page=1&pageSize=100`；只读查 `example_db`；[8091 JSON](test-evidence/20261202-8091-items.json.log)、[库只读结果](test-evidence/20261202-example-db-readonly.log) | 发现页 7 条；U盘 deleted、篮球 resolved、用户后建物品不变 | `total=7`，7 条均 `active`；U盘 `deleted`、篮球 `resolved`、id=10 用户后建“学生证”`expired`；Flyway 成功 4 条；未写 `example_db` | **通过（API 级）** |
| 5 | dev 首次启动种子 | 临时容器独立库 `lostp_acceptance`；[隔离日志](test-evidence/20261202-isolated-run.log)、[结果 JSON](test-evidence/20261202-run-result.json.log) | 9 条演示物品、7 条可见、3 用户、admin、Flyway 4 | `items=9 / active=7 / users=3 / role=admin / flyway=4` | **通过** |
| 6 | 全过期后 dev 刷新 | 全部 active 置过期；U盘置 deleted；篮球保持 resolved；插入非种子过期物品；二次 dev 启动 | 仅 7 条原始种子恢复 active；过期时间在未来；其他状态不变 | `active=7`；7 个标题与种子集合完全一致；`expire_at` 异常 0 条；`created_at` 异常 0 条；U盘 `deleted`、篮球 `resolved`、非种子物品 `expired|2026-01-02 03:04:05` 原样；总行数 10 | **通过** |
| 7 | 二次启动幂等 | 三次 dev 启动后对比 7 条种子 `created_at` | 完全不变 | 7 条 `created_at` 与上次完全一致；active 仍 7 | **通过** |
| 8 | prod 不触发刷新 | 清空可见物品后以 `prod` 启动同一隔离库 | 可见数保持 0，时间/用户不变 | `active=0`；种子时间不变；Flyway 1–4 成功；mock 登录 400；用户数 3→3 | **通过** |
| 9 | 演示主链路 HTTP 冒烟 | 隔离 dev 实例真实 HTTP，20 项断言；[冒烟结果](test-evidence/20261202-smoke-result.json.log) | 登录→发布→申请→批准→私信/未读/显式已读→重新开放/结案全部通过 | 20/20 通过（详见下节） | **通过** |
| 10 | 部署门槛（空库 prod） | 临时空库 `lostp_prodcheck`；[门槛日志](test-evidence/20261202-prod-gate.log)、[门槛结果](test-evidence/20261202-prod-gate-result.json.log) | 无演示数据/管理员；V1–V4；拒绝 mock；拒绝非法 HTTPS | `users=0 / items=0 / Flyway=1,2,3,4`；mock 登录 400 且用户仍 0；匿名 `/api/items/my` 401；HTTP API 基址退出码 1，先于 Hikari/Tomcat 拒绝且库未变化 | **通过（配置与空库启动）** |
| 11 | 种子同名边界 | 额外临时库 `lostp_edge`；[边界结果](test-evidence/20261202-edge-title-result.json.log) | 非种子同名物品保持原状、仅 7 条种子 | 同一演示账号插入同名“学生证”后，active 变为 **8**，该物品 `created_at` 被平移 | **边界失败（非阻塞）** |
| 12 | 文档与打包规则 | `project.config.json` + 185 项前端回归；`DEPLOYMENT.md` 对照 | 排除规则无 include 覆盖；文档无矛盾结论 | 打包排除规则 3 项回归通过；`DEPLOYMENT.md` 最新构建数字仍为 2026-10-16 的 208 项（当前为 210），属历史/数值滞后，无功能结论矛盾 | **通过（有文档滞后提示）** |

### 演示主链路冒烟明细（隔离库，20/20）

管理员 `mock_openid_demo`（role=admin）与普通用户 `mock_openid_user2`（authorized）mock 登录；发现页 7 条种子；管理员发布隔离物品（itemId=11），用户申请（applicationId=1），重复申请 400，非发布者读取申请列表 403；发布者可读取申请；批准生成 conversationId=1；物品变为 processing 并从发现页消失（7 条）；管理员发信 messageId=1，用户未读 `unreadCount=1 / conversationCount=1`；读取消息列表后仍未读；用户先发信（messageId=2）后自身未读仍为 1（自己发信不清零）；用户以 messageId=1 显式已读后未读 0；管理员看到 2 条消息，读取列表不自动已读，显式已读 messageId=2 后未读 0；重新开放后物品 active、发现页 8 条，旧会话发信 409、历史 2 条仍可读；结案后物品 resolved、发现页 7 条、发信 409、历史仍可读。库内最终：物品 11 `resolved`、会话 1 `closed`、消息 2 条、用户 3 个。

## 三、发现的问题

### DEF-1（非阻塞，dev 演示兜底边界）：同名物品被误判为种子

- **影响范围**：仅 dev 启动时“发现页没有任何 active 且未过期物品”的兜底刷新；prod 无该逻辑。当前 `example_db` 中 id=10“学生证”属于发布者 1，原始种子“学生证”属于发布者 2，因此当前数据不受影响；但如果用户用同一演示账号（`mock_openid_user2`）再发布一条同名“学生证”，会被一并恢复/平移时间。
- **复现步骤**：
  1. 在独立临时库启动 dev，生成 9 条演示物品；
  2. 停止 JAR，把全部 active 物品置为过期；以 `publisher_id=2`（`mock_openid_user2`）插入一条 `title='学生证'`、`status='expired'`、`created_at='2026-01-02 03:04:05'` 的非种子物品；
  3. 再次启动 dev。
- **预期**：仅 7 条原始种子恢复 active，新插入的同名物品保持 `expired` 和原 `created_at`。
- **实际**：发现页 8 条；种子 id=3 与用户物品 id=10 均变为 `active`，两行 `created_at` 均为 `2026-12-01 19:05:05`，用户物品被改写。
- **原因**：`DataInitializer` 仅按“发布者 openid + 标题”匹配种子，且 `UPDATE ... WHERE publisher_id + title` 会更新所有同名行；没有种子标记或唯一约束。代码注释“用户后来新建的同名……也不会被匹配”与实际行为不符。
- **建议**：为原始种子使用固定 ID/种子标记，或只更新精确的种子 ID；补一条同名重复行的回归。该修改应经 Leader 排期，本轮未改实现。
- **证据**：[edge-title-result.json](test-evidence/20261202-edge-title-result.json.log)、[edge-title.log](test-evidence/20261202-edge-title.log)。

未发现其他可复现的应用缺陷；自报的“41 步冒烟”本轮未原样复跑，独立主链路为 20 项。

## 四、未验证项与覆盖缺口

- **真实微信登录**：本轮只使用 dev mock code；未配置/调用真实 `jscode2session`。
- **双账号真机与页面视觉**：没有可用的微信开发者工具/真机自动化；8091 的 7 条是 HTTP API 结果，未重新做模拟器视觉复核。页面渲染、键盘、窄屏、点击热区等人工项仍未验证。
- **真实智谱识图**：`AI_ENABLED=false`，未上传照片、未调用真实 API；历史 10-16 单次成功不替代本轮/真机回填验收。
- **生产 HTTPS/域名/反向代理**：只验证了配置校验和本地 prod 启动；未部署到真实服务器，未验证证书、微信合法域名、只转发 `/api`。
- **生产数据库与图片卷/备份**：未接入真实生产 MySQL、未验证持久化卷权限/备份恢复；本轮仅用临时库和绝对临时目录。
- **真实生产管理员初始化**：未在生产库执行 `users.role='admin'`；空库 prod 已验证不会自动创建演示管理员。
- **最终小程序代码包**：`project.config.json` 排除规则与 185 项前端包边界回归通过，但没有重新导出当前源码的开发者工具代码依赖报告，最终上传字节/文件列表未验证；旧 10-16 报告不能代表当前配置。
- **远端 CI/正式发布**：本轮只在本机 `--offline` 执行，未提交、未推送、未触发远端流水线。
- **文档时效**：`DEPLOYMENT.md` 的“最新独立源码完整构建”仍停在 2026-10-16（208 项）；当前事实为 210 项，见 QA/README/RELEASE_READINESS。该段是历史记录，未发现与当前实现矛盾的功能结论，但建议 Leader 在交付前更新构建数字或注明历史。

## 五、剩余部署步骤

1. **准备生产环境变量**：`SPRING_PROFILES_ACTIVE=prod`、`DB_URL`、`DB_USERNAME`、`DB_PASSWORD`、`JWT_SECRET`（≥32 字符高熵）、`WECHAT_APPID`、`WECHAT_SECRET`、`PUBLIC_API_BASE_URL=https://<真实域名>/api`、`MEDIA_UPLOAD_DIR=<持久化私有卷绝对路径>`；如启用 AI，再配置 `AI_ENABLED=true`、`ZHIPU_API_KEY`（建议轮换后）。
2. **数据库**：全新生产库由 Flyway 执行 V1–V4；旧库先备份并按 `DEPLOYMENT.md` 使用一次性 `FLYWAY_BASELINE_ON_MIGRATE=true`；核实真实微信账号后手工将 `users.role` 设为 `admin`，确认无演示数据、mock 登录被拒。
3. **网络与存储**：反向代理终止 HTTPS 并只转发 `/api`；图片目录不直接暴露、由应用接口读取；配置数据库与图片卷备份/恢复演练。
4. **小程序**：将 `utils/runtime-config.example.js` 复制为 `utils/runtime-config.local.js`，填入体验版/正式版 HTTPS 域名；在开发者工具重新编译并导出当前代码依赖报告，用 `scripts/audit-mini-program-package.mjs` 核对；在微信后台登记 request/upload/download 合法域名；用真实微信双账号完成登录、认证、发布、申请、批准、私信/未读、重新开放/结案的真机验收。
5. **可选**：修复 DEF-1 并补同名重复行回归；更新 `DEPLOYMENT.md` 当前构建证据；提交本轮 QA/证据/报告由 Leader 统一处理。
6. **不执行**：本轮不部署、不上传代码包、不调用真实微信/智谱、不清理生产数据。

## 六、证据与 QA 更新位置

- QA.md 更新：文件顶部、标题下一行起新增 3 段“2026-12-02 独立验收”记录（全量回归、隔离刷新、部署门槛/边界缺陷/未验证项），原有 2026-12-02 及历史段落全部保留；本轮未改其他既有文档或源码。
- 证据目录：[docs/test-evidence/](test-evidence/)：
  - [20261202-isolated-run.log](test-evidence/20261202-isolated-run.log)
  - [20261202-run-result.json.log](test-evidence/20261202-run-result.json.log)
  - [20261202-smoke-result.json.log](test-evidence/20261202-smoke-result.json.log)
  - [20261202-prod-gate.log](test-evidence/20261202-prod-gate.log) / [20261202-prod-gate-result.json.log](test-evidence/20261202-prod-gate-result.json.log)
  - [20261202-edge-title.log](test-evidence/20261202-edge-title.log) / [20261202-edge-title-result.json.log](test-evidence/20261202-edge-title-result.json.log)
  - [20261202-backend-verify.log](test-evidence/20261202-backend-verify.log)
  - [20261202-frontend-tests.log](test-evidence/20261202-frontend-tests.log)
  - [20261202-8091-items.json.log](test-evidence/20261202-8091-items.json.log)
  - [20261202-example-db-readonly.log](test-evidence/20261202-example-db-readonly.log)
- 说明：本轮为 API/数据库级验收，无浏览器或真机截图；未用截图代替不可执行的 UI 检查。临时容器 `lostp-acc-mysql-20261202` 及临时库 `lostp_acceptance`、`lostp_prodcheck`、`lostp_edge` 已在结束后删除；未向 `example_db` 写入任何测试数据。

---

## 七、2026-12-02 修正轮独立复验（HEAD `81e79f6`）

**结论：DEF-1 已关闭；修正提交通过独立复验，未发现新的可复现应用缺陷。** 本节为修正轮追加记录，取代第六节中“DEF-1 仍开放、构建为 210 项、DEPLOYMENT 数字滞后”等当时结论；历史证据保留不改写。 测试起点 `81e79f6`（`81e79f6722d99925ba92a26db5518a7f7e538779`），`main` 与 `origin/main` 一致，工作树干净；本轮未修改源码，临时 MySQL 容器/库在结束后删除，`example_db` 只读。

### 1. 修正轮全量回归与产物

| 检查 | 实际结果 | 状态 |
| --- | --- | --- |
| 前端 `node --test tests/*.test.mjs` | **185 通过**，0 失败/跳过；[日志](test-evidence/20261202-frontend-tests-fixed.log) | **通过** |
| 后端 `mvn --offline --batch-mode verify` | **BUILD SUCCESS**；Surefire **207** + Failsafe **6** = **213**，0 失败/错误/跳过；`DevDemoDataRefreshIntegrationTest` **5 项执行，skipped=0**；[日志](test-evidence/20261202-backend-verify-fixed.log) | **通过** |
| JAR | `backend/target/lost-found-1.0.0.jar`，**33,530,399 字节**，SHA-256 `476fb1f4b894c225889974c49696d89ad47c92daca592593e6a5b8ac320f4ecf`；dev/prod 实际启动多次 | **通过** |
| 8091 | `/api/items` 实际 `total=7`，7 条均 active；只读比对 7 条 type/title/description/location 与 `DataInitializer` 种子定义逐项一致（[种子文本](test-evidence/20261202-example-db-seed-text-fixed.log) / [比对结果](test-evidence/20261202-example-db-seed-text-compare-fixed.log)）；进程 `jps` 显示 `target/lost-found-1.0.0.jar`；[JSON](test-evidence/20261202-8091-items-fixed.json.log) | **通过（API 级）** |
| `example_db` 只读 | U盘 `deleted`、篮球 `resolved`、id=10 用户后建“学生证”`expired`；Flyway 成功 4 条；未写库 | **通过** |

### 2. DEF-1 边界独立复验（隔离 MySQL，真实 JAR）

使用临时 MySQL 8.0.46 容器独立库，先 dev 启动生成 9 条物品（7 active、3 用户、Flyway 4），再按场景重启：

| 场景 | 预期 | 实际 | 状态 |
| --- | --- | --- | --- |
| 三行分别置 deleted / resolved / processing（processing 附 accepted 申请 + open 会话），其余全过期 | 三行状态/`created_at`/申请/会话不变；安全种子恢复 active | AirPods `deleted|2026-02-01 01:02:03`、Mate40 `resolved|2026-02-02 02:03:04`、学生证 `processing|2026-02-03 03:04:05`；申请 `accepted`（`created_at=2026-02-03 03:10:00`）、会话 `open`（`created_at=2026-02-03 03:11:00`）；其余 4 条安全种子 active | **通过** |
| 同账号同标题但描述/地点不同的用户“水杯” | 用户物品保持 expired 与原 `created_at`；种子正常恢复 | 用户物品 `expired|2026-01-02 03:04:05`；“水杯”种子 active；4 条 active | **通过** |
| 完整文本重复两行“雨伞” | 该种子跳过，两行不变；其余种子正常 | 完整文本命中 2 行，均保持 expired 且 `created_at` 一致；“雨伞”未恢复；其余 3 条安全种子 active | **通过** |
| 再次 dev 重启两次 | 全部物品状态/`created_at` 不变 | 两次快照均为 11 行且完全一致 | **通过** |
| 同库 prod 启动 | 不刷新；Flyway 4；mock 登录拒绝 | 可见数 0；快照 11 行不变；Flyway 4；mock 400；用户数 3→3 | **通过** |

最终隔离库：物品 1/2/3 分别为 deleted/resolved/processing，id=10 同名异文“水杯”为 expired 且时间 `2026-01-02 03:04:05`，id=11 完整重复“雨伞”为 expired，申请 accepted、会话 open；证据 [fixcheck 结果](test-evidence/20261202-fixcheck-result.json.log)、[最终库状态](test-evidence/20261202-fixcheck-db-final.log)、[运行日志](test-evidence/20261202-fixcheck.log)。**DEF-1 已关闭。**

### 3. 修正轮主链路与部署门槛

- 隔离库真实 HTTP **21 项全部通过**：管理员/普通用户 mock 登录、`avatarUrl` 保存并经 `/auth/user` 读回、发现页 7 条、发布、申请、重复申请 400、非发布者申请列表 403、批准建会话、处理中离开发现页、双方发信、未读汇总、读取列表不自动已读、自己发信不清零未读、双方显式已读、重新开放后旧会话 409 只读、结案后禁止发信且历史可读；最终库内 item=resolved、conversation=closed、messages=2、users=3。证据 [冒烟日志](test-evidence/20261202-smoke-fixed.log)、[冒烟结果](test-evidence/20261202-smoke-result-fixed.json.log)、[库状态](test-evidence/20261202-smoke-run-result.json.log)。
- 空库 prod：`users=0 / items=0 / Flyway=1,2,3,4`，mock 登录 400 且不创建用户；HTTP API 基址退出码 1，先于 Hikari/Tomcat 拒绝且库未变化。证据 [门槛日志](test-evidence/20261202-prod-gate-fixed.log)、[门槛结果](test-evidence/20261202-prod-gate-result-fixed.json.log)。
- 文档/CI 核对：`README.md`、`DEPLOYMENT.md`、`RELEASE_READINESS.md`、`backend/README.md`、`QA.md` 的 **213/185、JAR 哈希** 与实测一致（README 当前段落未列哈希/大小，属文档完整性提示，不是数值冲突）；`API.md` 的 `{nickname?,avatarUrl?}` 与真实 HTTP 保存/读回一致；`AI_DAILY_LIMIT` 的 1–5 与 `AiUsageServiceImpl` 的 `Math.max(1, Math.min(5, dailyLimit))` 一致；CI 必跑清单包含 `DevDemoDataRefreshIntegrationTest` 且本地该 suite 5 项、skipped=0。`project.config.json` 排除规则及前端 185 项继续通过；最终小程序代码包仍需重新导出。
- 说明：实现方提供的 `dev-refresh-tests-before-fix.log` / `after-fix.log` 显示 5 项中 3 项先失败、后全部通过；本轮未在旧提交上重跑红态，独立依据是上一轮已复现 DEF-1 + 本轮新 JAR 的 deleted/resolved/processing、同名异文、完整重复三场景绿态。

### 4. 修正轮未验证项与剩余风险

真实微信登录、双账号真机与页面视觉、真实智谱、生产 HTTPS/域名、生产图片卷/备份、真实生产管理员初始化、最终小程序代码包与远端 CI 仍未验证；本轮未部署、未上传、未调用真实微信/智谱。剩余部署步骤与前文第五节相同；另建议交付前补齐 README 的 JAR 哈希/大小并按最终域名重新导出小程序包报告。

### 5. 本轮证据

- [20261202-fixcheck.log](test-evidence/20261202-fixcheck.log) / [20261202-fixcheck-result.json.log](test-evidence/20261202-fixcheck-result.json.log) / [20261202-fixcheck-db-final.log](test-evidence/20261202-fixcheck-db-final.log)
- [20261202-smoke-fixed.log](test-evidence/20261202-smoke-fixed.log) / [20261202-smoke-result-fixed.json.log](test-evidence/20261202-smoke-result-fixed.json.log) / [20261202-smoke-run-result.json.log](test-evidence/20261202-smoke-run-result.json.log)
- [20261202-prod-gate-fixed.log](test-evidence/20261202-prod-gate-fixed.log) / [20261202-prod-gate-result-fixed.json.log](test-evidence/20261202-prod-gate-result-fixed.json.log)
- [20261202-backend-verify-fixed.log](test-evidence/20261202-backend-verify-fixed.log) / [20261202-frontend-tests-fixed.log](test-evidence/20261202-frontend-tests-fixed.log)
- [20261202-8091-items-fixed.json.log](test-evidence/20261202-8091-items-fixed.json.log) / [20261202-example-db-readonly-fixed.log](test-evidence/20261202-example-db-readonly-fixed.log)
