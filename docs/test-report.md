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


---

## 八、2026-12-02 业务可靠性修复独立复验（HEAD `2a330be`）

**结论：功能与业务可靠性修复通过，未发现新的可复现应用缺陷；但当前工作区 JAR 的 SHA-256 与自报／文档不一致，属于未关闭的发布元数据问题，不阻塞功能演示。** 测试起点 `2a330be`（`2a330beaf22c0571b5c9b5290ef0138b6a99df17`），`main` 与 `origin/main` 一致，工作树干净；未改源码，临时 MySQL 容器/库已删除，`example_db` 只读。

### 1. 全量回归与产物

| 检查 | 实际结果 | 状态 |
| --- | --- | --- |
| 前端 `node --test tests/*.test.mjs` | **188 通过**，0 失败/跳过；[日志](test-evidence/20261202-frontend-tests-audit.log) | **通过** |
| 后端 `mvn --offline --batch-mode verify` | **BUILD SUCCESS**；Surefire **221** + Failsafe **6** = **227**，0 失败/错误/跳过；DevDemo 5、DemoMediaInitializer 3、DemoMediaAutoStartup 1 均执行且 skipped=0；[日志](test-evidence/20261202-backend-verify-audit.log) | **通过** |
| JAR 大小 | `backend/target/lost-found-1.0.0.jar` 为 **34,286,770 字节**，与自报一致 | **通过** |
| JAR SHA-256 | 实测 **`6ae3d19469de39bb47d308d55cf0cf7162cd59d4b5667231f817a05bb80b1b10`**；自报／README／DEPLOYMENT／RELEASE_READINESS／backend README 为 `c994ae03cf6bc80d066634b9a4aba98b475309bb72ddbeeabb99b1b0bc909f31` | **不一致（发布元数据问题）** |

**JAR 哈希说明**：首次 `mvn verify` 在 repackage 阶段因并发测试进程/8091 持有目标 JAR 而失败，JAR 被临时替换为未打包 thin JAR；停止 8091、清理占用后重跑 verify 成功并重建 JAR（类条目时间戳为本次编译时间）。自报 `c994...` 原始产物在重建前未单独保留，工作区已无副本，无法逐字节复核。当前 JAR 已通过 227 项测试、隔离审计、主链路冒烟和 8091 实际启动；同一 HEAD、相同大小、相同依赖，但 **不能声称与 c994 字节一致**。该差异需要 Leader 决定：恢复实现方原始 JAR，或接受当前重建 JAR 并更新 README/DEPLOYMENT/RELEASE_READINESS/backend README 的哈希（以及后续采用可复现构建）。证据 [JAR SHA](test-evidence/20261202-jar-audit.sha256.log)。

### 2. P1-A / P2 隔离真实 HTTP 复验

临时 MySQL 8.0.46 独立库，当前 JAR；[核心证据](test-evidence/20261202-audit-core-result.json.log)、[运行日志](test-evidence/20261202-audit-core.log)、[最终库状态](test-evidence/20261202-audit-db-final.log)。**16/16 项通过**：

| 编号 | 场景 | 实际结果 | 状态 |
| --- | --- | --- | --- |
| P1-A | 发布→申请→批准→重新开放 | accepted→closed、申请人收到“申请已关闭”、旧会话 closed、物品 active；同一申请人再次申请 400 | **通过** |
| P1-A | 另一用户申请并批准 | 全库仅 1 条 accepted，旧会话 closed，新会话 open | **通过** |
| P1-A | 异常历史 accepted 防御 | 批准时旧 accepted/旧 open 会话均 closed 并通知，新会话 open | **通过** |
| P2-A | 已读游标 | 用自己最新消息回执只推进到最后一条对方消息；未显示对方消息仍计 1 未读；旧回执不推进；最后一条对方消息回执清零；无对方消息 no-op 成功 | **通过** |
| P2-B | read-all 截止 | maxId 只标记截止内通知；截止后新增保持未读；汇总正确；缺失/0/负数/小数/非数字/溢出/null body 均 400 | **通过** |
| P2-C | 同秒通知分页 | 3 条同秒通知跨 2 页按 `created_at DESC,id DESC`，无重复/丢失 | **通过** |
| P2-D | 评论/未知路径 | 公开精确路径 200；子路径/非数字匿名 401；认证后子路径/未知路径 404 JSON；新评论不产生系统通知 | **通过** |
| P2-E | 公开文本/异常详情 | category 手机号遮盖；status NULL 详情 404；缺失 expireAt 详情可延期；自然过期不关闭 pending，续期后可批准 | **通过** |
| P2-F | 结案/删除 pending | pending 逐条 closed 并通知申请人 | **通过** |

说明：自报的 33 步 `audit-smoke.mjs` 本轮未原样复跑；独立覆盖为上述 16 项核心断言 + 下文 21 项主链路冒烟，覆盖任务要求的 P1-A/P2 场景。

### 3. 主链路与演示图片

- 独立库真实 HTTP 主链路 **21/21 通过**：双 mock 登录、发布、申请、批准、双方私信/未读/显式已读、重新开放、结案；[日志](test-evidence/20261202-main-smoke.log)、[结果](test-evidence/20261202-main-smoke-result.json.log)。首次冒烟在 DemoMediaInitializer 尚未完成时发起，曾出现会话消息 5 分钟 headers timeout；等待 `media_assets=7` 后重跑 21/21 通过；现有 8091 已完成图片初始化，未复现该时序，未定性为应用缺陷。
- 8091 实际：`/api/items` 7 条 active，images 分别为 10–16；7 个 `/api/assets/{id}/content` 均 200，类型/字节数与文件一致；[列表证据](test-evidence/20261202-8091-items-audit.json.log)、[只读库](test-evidence/20261202-example-db-readonly-audit.log)。`example_db` 中 U盘 deleted、篮球 resolved、id=10 用户后建“学生证” expired，id=10 原 `[1]` 图片未被覆盖；重启 8091 后资产 ID/文件时间不变。
- 隔离 dev 首启：7 条种子可见物品各关联 1 个受控公开图片，共 7 个 `media_assets`/7 个文件；重启后资产 ID、行数、物品 images、文件 SHA-256 全部不变。全新 prod 库：`items=0 / users=0 / media_assets=0`，无 `demo/` 文件。[媒体结果](test-evidence/20261202-media-result.json.log)、[日志](test-evidence/20261202-media.log)。

### 4. 文档、CI 与运行状态

- 前端 `pages/messages/messages.js` 的 `maxLoadedMessageId` → `messageApi.markAllRead(maxId)` 与 `pages/chat/chat.js` 的 `lastIncomingMessageId` 已由 188 项前端回归覆盖（含“mark all uses the largest loaded notification id”“chat read receipts use the last incoming message”用例），全部通过。
- `API.md` 的 read-all maxId、reopen 语义、已读夹取、申请唯一性/自然过期、评论不发通知与代码/HTTP 实测一致；`README.md`、`backend/README.md`、`DEPLOYMENT.md`、`RELEASE_READINESS.md`、`DEVLOG`、`QA.md` 的 **227/188** 与实测一致，当前 JAR 哈希已同步为 **6ae3**；第八节保留当时的不一致历史。
- CI 未新增独立工作流，在现有 Surefire 必跑清单中加入 `DevDemoDataRefreshIntegrationTest`、`DemoMediaInitializerIntegrationTest`、`DemoMediaAutoStartupIntegrationTest`；本地 227 项均执行、skipped=0，合理。远端 CI 未触发。
- 为恢复 JAR，本轮停止并用当前重建 JAR 重启 8091（原进程已退出），只读确认 7 条/图片正常；未改私有配置、未写 `example_db`、未上传文件。

### 5. 未关闭风险与剩余部署步骤

1. **JAR 哈希/产物**：当前工作区 6ae3 已与当前发布文档一致；原首次构建产物未保留，JAR 含时间戳、同源码重建可能不同，部署前以实际产物为准；建议后续启用可复现构建（固定 `project.build.outputTimestamp`）。
2. **首启图片时序**：全新库首次启动时若在 DemoMediaInitializer 完成前立即发起业务请求，本轮观察到一次 5 分钟 headers timeout；等待图片完成后通过。现有 8091 不受影响；演示若重建库请等图片初始化完成。
3. **外部验收**：真实微信登录/双账号真机与页面视觉、真实智谱、生产 HTTPS/域名、生产图片卷/备份、最终小程序代码包、远端 CI 仍未验证；本轮未部署、未上传、未调用真实微信/智谱。
4. 其余按前文第五节部署步骤执行；部署前先解决第 1 项产物的哈希/文档一致性。

### 6. 本轮证据

- [20261202-audit-core.log](test-evidence/20261202-audit-core.log) / [20261202-audit-core-result.json.log](test-evidence/20261202-audit-core-result.json.log) / [20261202-audit-db-final.log](test-evidence/20261202-audit-db-final.log)
- [20261202-main-smoke.log](test-evidence/20261202-main-smoke.log) / [20261202-main-smoke-result.json.log](test-evidence/20261202-main-smoke-result.json.log)
- [20261202-media.log](test-evidence/20261202-media.log) / [20261202-media-result.json.log](test-evidence/20261202-media-result.json.log)
- [20261202-backend-verify-audit.log](test-evidence/20261202-backend-verify-audit.log) / [20261202-frontend-tests-audit.log](test-evidence/20261202-frontend-tests-audit.log)
- [20261202-8091-items-audit.json.log](test-evidence/20261202-8091-items-audit.json.log) / [20261202-example-db-readonly-audit.log](test-evidence/20261202-example-db-readonly-audit.log)
- [20261202-jar-audit.sha256.log](test-evidence/20261202-jar-audit.sha256.log) / [20261202-restart-8091.log](test-evidence/20261202-restart-8091.log)

## 九、JAR 哈希处理

- 接受独立复验时从 `2a330be` 重建的当前产物：`backend/target/lost-found-1.0.0.jar`，34,286,770 字节，SHA-256 `6ae3d19469de39bb47d308d55cf0cf7162cd59d4b5667231f817a05bb80b1b10`。
- README、backend README、DEPLOYMENT、RELEASE_READINESS、DEVLOG 与 QA 的当前 2026-12-02 业务修复记录已同步为 6ae3；原首次构建产物未保留，不再作为当前发布记录。
- 未配置可复现构建；JAR 条目包含构建时间戳，同一源码重建可能得到不同 SHA-256。部署前应以实际产物重新计算并记录哈希，文档哈希不能作为逐字节校验或可复现构建证明。
- 第八节“不一致”表保留为当时复验事实，不回写；本节记录后续接受与文档同步处理。


2026-12-02 哈希文档聚焦复核：**通过**。当前 `backend/target/lost-found-1.0.0.jar` 为 34,286,770 字节、SHA-256 `6ae3d19469de39bb47d308d55cf0cf7162cd59d4b5667231f817a05bb80b1b10`；README、backend/README、DEPLOYMENT、RELEASE_READINESS、DEVLOG 当前条目及 QA 业务修复段均已引用该值，原首次构建哈希仅保留在第八节历史说明；JAR 时间戳/重建说明、全新 dev 等待 `media_assets=7` 与 prod 无演示初始化说明均已核对；`git diff --name-only` 仅有 Markdown 文档，前端 188 项通过。


---

## 十、2026-12-03 识图切换 Qwen3.7-Flash（阿里云百炼）独立验收（HEAD `aaa2a69`）

**结论：通过。** 全量回归、8091 环境重启、前端授权文案/错误分支、8091 基本功能均通过；真实百炼识图授权调用**仅执行一次并成功**（HTTP 200，6,755 ms），结果字段有效。JAR 实际哈希与当前文档一致；未改代码、`.env.local`、runtime-config，未 commit/push，未部署。

### 1. 全量回归与产物

| 检查 | 实际结果 | 状态 |
| --- | --- | --- |
| 前端 `node --test tests/*.test.mjs` | **188 通过**，0 失败/跳过；[日志](test-evidence/20261203-frontend-tests.log) | **通过** |
| 后端 `mvn --offline --batch-mode verify` | **BUILD SUCCESS**；Surefire **238** + Failsafe **6** = **244**，0 失败/错误/跳过；[日志](test-evidence/20261203-backend-verify.log) | **通过** |
| JAR | `backend/target/lost-found-1.0.0.jar`，**34,289,538 字节**，SHA-256 **`662e801b06cf7aa5e80b0d3c95d32afa04d14514480394cadeb50b3e3fe7ec70`**；与 README/backend README/DEPLOYMENT/RELEASE_READINESS 当前记录一致；[哈希证据](test-evidence/20261203-jar.sha256.log) | **通过** |
| 时间戳说明 | README 第 32 行、backend README 第 3 行、DEPLOYMENT 第 71 行等已有“JAR 含构建时间戳、同源码重建可能不同、部署前以实际产物为准”的说明 | **通过** |

### 2. 8091 环境重启与基本功能

- 停止旧 8091 后，按 `.env.local` 逐行读取环境（不 `source`，DB_URL 的 `&` 原样保留）并使用当前 JAR 重启；重启输出仅含 `keyPresent=true`、`aiEnabled=true` 和 PID/条数，**未输出 Key、密码或 JWT**；[重启记录](test-evidence/20261203-restart-8091.log)、[环境存在性记录](test-evidence/20261203-env-presence.log)。
- 8091 `/api/items`：**7 条 active**，images 为 10–16；匿名 `/api/conversations` **401**；`/api/items/1` 详情 **200**；[核对记录](test-evidence/20261203-8091-check.log)。

### 3. 真实百炼识图（仅一次）

使用管理员 mock 登录，调用 `POST /api/ai/recognize {assetId:10}`（asset 10 为 admin 的 AirPods 演示图，已只读核验 owner/purpose）：

| 字段 | 结果 |
| --- | --- |
| HTTP 状态 | **200** |
| 耗时 | **6,755 ms**（脚本总耗时 7,141 ms） |
| success | **true** |
| title | **「白色无线耳机充电盒」**，有效 |
| description | 有效，非空且 42 字符（≤50） |
| category | **电子产品**，属于允许集合 |
| code/message | 无错误码/错误消息 |
| 调用次数 | **仅 1 次，未重试**；`ai_usage` 当日 request_count 调用前=2、调用后=**3**；[用量记录](test-evidence/20261203-ai-usage.log) |

安全说明：请求/响应未输出 Key、图片、上游正文或异常对象；识别脚本在打印成功结果后触发 Node/libuv 退出断言（exit 127），但 HTTP 响应已完整返回，服务未受影响，且未再次调用。证据 [20261203-ai-once.log](test-evidence/20261203-ai-once.log)。

### 4. 前端授权文案与错误分支

- 发布页确认弹窗/失败文案为 **“通义千问（阿里云百炼）”**（`pages/publish/publish.js`），无“智谱”残留文案。
- `utils/api.js` 的 AI reasonCode 白名单仍包含既有超时、繁忙、频率、额度、账号、结果异常等分支；`AI_DAILY_LIMIT_REACHED` 仍仅由 HTTP 429 + 本地限额触发；前端 188 项回归（含授权文案与上游错误不冒充本地限额用例）通过。
- 说明：当前 README/backend README/DEPLOYMENT/RELEASE_READINESS 与 QA 下文的 2026-12-03 段仍写“Key 尚未填入／真实百炼未调用”，是本次授权调用前的状态；本次调用已成功，相关文档表述已过时。本轮按约束只更新 QA 与验收报告，未改其他文档；建议后续同步真实调用结果。

### 5. 未验证与剩余部署步骤

- 仅验证了一张内置 AirPods 演示图的真实识别成功，不能外推到其他图片、内容审核失败、真实用户长文本/相册照片、真机页面回填与内容展示。
- 真实微信登录、双账号真机、生产 HTTPS/合法域名、生产图片卷/备份、最终小程序包、远端 CI 仍未验证。
- 部署前：同步真实调用结果到当前文档；轮换/保管 DashScope Key，旧智谱 Key 撤销；按生产环境变量与私密卷部署；在真机用新 Key 完成一次实际页面确认/回填。
- 本轮未部署、未上传、未调用真实微信；真实 AI 调用仅此一次。

### 6. 本轮证据

- [20261203-backend-verify.log](test-evidence/20261203-backend-verify.log) / [20261203-frontend-tests.log](test-evidence/20261203-frontend-tests.log)
- [20261203-jar.sha256.log](test-evidence/20261203-jar.sha256.log) / [20261203-restart-8091.log](test-evidence/20261203-restart-8091.log) / [20261203-env-presence.log](test-evidence/20261203-env-presence.log)
- [20261203-ai-once.log](test-evidence/20261203-ai-once.log) / [20261203-ai-usage.log](test-evidence/20261203-ai-usage.log) / [20261203-8091-check.log](test-evidence/20261203-8091-check.log)


---

## 十一、2026-12-03 小程序视觉改版独立验收（HEAD `935cc63`）

**结论：静态/结构验收通过；真实视觉渲染未在命令行验证，需微信开发者工具/真机确认。** 本轮仅前端视觉/图标/文档变化；8091 后端与 Qwen 配置未重启、未改动。未改代码/配置，未 commit/push、未部署、未调用真实微信/智谱。

### 1. 全量前端与硬门槛

| 检查 | 实际结果 | 状态 |
| --- | --- | --- |
| `node --test tests/*.test.mjs` | **188 通过**，0 失败/跳过；[日志](test-evidence/20261203-ui-full-tests.log) | **通过** |
| `page-contract` | **15 通过**，0 失败/跳过；[硬门槛日志](test-evidence/20261203-ui-hard-gates.log) | **通过** |
| `ui-legibility` | **7 通过**，0 失败/跳过 | **通过（不含颜色对比断言）** |
| `tab-icons` | **1 通过**，0 失败/跳过 | **通过** |
| `package-boundary` | **3 通过**，0 失败/跳过 | **通过** |
| `page-loading` | **108 通过**，0 失败/跳过 | **通过** |

### 2. 变更范围

`git diff --name-only ffd5291..935cc63` 共 **27 个文件**：[范围记录](test-evidence/20261203-ui-scope.log)

- 12 个页面 WXSS：index、publish、mine、detail、auth、messages、my-publish、my-claim、applications、conversations、chat、admin-cert。
- `app.wxss`、`app.json`；6 张 `images/*.png` tab 图标；`pages/auth/auth.wxml`（仅“💡 认证说明”改为“认证说明”纯文本）；6 个 Markdown 文档（DEPLOYMENT/DEVLOG/QA/README/RELEASE_READINESS/backend README）。
- **无后端代码、无页面 JS 逻辑、无 `.env`/runtime-config/私有配置变动**；`pages/index/index.wxml` 与 `pages/index/index.js` 未变；其他页面 WXML 仅 auth 文本变化。[结构记录](test-evidence/20261203-ui-structure.log)

### 3. 结构与关键元素

按 WXML/JS 抽查，关键功能元素与事件仍在：[元素记录](test-evidence/20261203-ui-elements.log)

- 发现页：搜索输入/提交/清空、全部/寻物/招领分段、分类滚动、物品卡片、下拉刷新/加载更多。
- 详情页：申请/线索入口、固定操作栏、申请弹层、评论输入、批准/结案/延期入口。
- 申请页：拒绝/批准并私信；管理员审核：通过/拒绝；聊天：输入/发送/加载更早；我的发布：筛选/编辑/延期/删除。
- `page-contract` 15 项（含事件处理器存在、WXML 标签平衡、页面文件齐全、页面级组件标签选择器禁用）全部通过。

### 4. 图标、tab 配置与包边界

- 6 张图标均为 **81×81 RGBA**，alpha 0–255；非透明像素 1799–3516，bbox 均落在可见区域；常态色 #7B7F9E、选中色 #5B5BD6。[图标记录](test-evidence/20261203-ui-icons.log)
- `app.json` 3 个 tab（发现/发布/我的）、页面路径、普通/选中图标路径正确；tabBar 常态/选中/背景色分别为 #7B7F9E/#5B5BD6/#FFFFFF。
- `package-boundary` 3 项通过：图标与 `runtime-config.local.js` 在包内；后端、上传、测试、私有配置被排除。

### 5. WXSS 与可读性

- `page-contract` 的页面样式检查通过；独立扫描页面 WXSS **未发现组件标签选择器**（`view/text/button/image/input/textarea` 等）；`app.wxss` 的 `page` 根选择器为既有写法，并非本轮新增。[扫描记录](test-evidence/20261203-ui-css-scan.log)
- `ui-legibility` 7 项主要断言关键文字字号 ≥24rpx、按钮/操作触控高度 ≥80–88rpx、搜索图标居中、聊天气泡换行、发布输入内边距、缩略图/照片提示等；**没有颜色对比断言**。
- 独立对比度（WCAG 参考）：正文/白 **15.30:1**、白/主按钮 **5.37:1** 达标；次要/白 **3.91:1**、时间/白 **2.34:1**、lost/found 标签 **3.52–3.66:1** 低于 AA 4.5:1（小字号）。这是待真机确认的可读性风险，不把该计算当作渲染结果或功能失败；若产品要求 WCAG AA，应加深这些颜色。[对比记录](test-evidence/20261203-ui-contrast.log)

### 6. 运行态与未验证视觉项

- 8091 未重启、未改动：`/api/items` 仍 **7 条 active、images 10–16**，匿名 `/api/conversations` **401**；[记录](test-evidence/20261203-ui-8091.log)。Qwen 未调用。
- **待用户在微信开发者工具/真机确认**：首页渐变/hero/搜索/分段/分类/卡片/空状态的实际观感；详情固定操作栏与申请弹层在安全区/窄屏/键盘下的布局；私信输入与滚动；认证页文本变化；管理员审核/申请操作按钮可点性；tab 图标在实际 DPR/选中态的清晰度与颜色；次要文字/时间/标签对比度是否满足产品可读性要求。
- 命令行的 `ui-legibility` 通过只证明尺寸/结构断言，不证明真实渲染、字体回退、设备 DPR、系统字体缩放或颜色观感。

### 7. 本轮证据

- [20261203-ui-full-tests.log](test-evidence/20261203-ui-full-tests.log) / [20261203-ui-hard-gates.log](test-evidence/20261203-ui-hard-gates.log)
- [20261203-ui-scope.log](test-evidence/20261203-ui-scope.log) / [20261203-ui-structure.log](test-evidence/20261203-ui-structure.log) / [20261203-ui-elements.log](test-evidence/20261203-ui-elements.log)
- [20261203-ui-icons.log](test-evidence/20261203-ui-icons.log) / [20261203-ui-css-scan.log](test-evidence/20261203-ui-css-scan.log) / [20261203-ui-contrast.log](test-evidence/20261203-ui-contrast.log)
- [20261203-ui-8091.log](test-evidence/20261203-ui-8091.log)


---

## 十二、2026-12-03 字体/线性图标精修独立复验（HEAD `e62311f`）

**结论：B1 已修复；静态/结构验收通过，真实视觉渲染仍待微信开发者工具/真机确认。** 本轮仅视觉/图标/字体/文档及对应测试、图标生成脚本变化；页面 JS 与后端未改，8091 未重启、未调用真实微信/智谱。未改代码/配置，未 commit/push、未部署。

### 1. 全量前端与硬门槛

| 检查 | 实际结果 | 状态 |
| --- | --- | --- |
| `node --test tests/*.test.mjs` | **190 通过**，0 失败/跳过；[日志](test-evidence/20261203-ui-polish-full-tests.log) | **通过** |
| `page-contract` | **15 通过**，0 失败/跳过；[硬门槛日志](test-evidence/20261203-ui-polish-hard-gates.log) | **通过** |
| `ui-legibility` | **8 通过**，0 失败/跳过 | **通过（不含颜色对比断言）** |
| `tab-icons` | **1 通过**，0 失败/跳过 | **通过** |
| `package-boundary` | **4 通过**，0 失败/跳过 | **通过** |
| `page-loading` | **108 通过**，0 失败/跳过 | **通过** |

### 2. B1 与 tab 图标

- `images/publish-active.png`：**81×81 RGBA**，线框圆角方框 + 可见加号；像素统计透明占比 **41.8%**、中心墨迹 376；修复前（`935cc63`）透明占比约 **11.4%**，实心块问题已关闭。[图标证据](test-evidence/20261203-ui-polish-icons.log)
- `home-active` 与 `mine-active` 均为空心线框，透明占比 **45.2% / 65.0%**，不是实心块；常态/选中色分别为 **#6B708F / #5B5BD6**，与 `app.json` tabBar 一致。
- 强化后的 `tab-icons` 断言独立负向对照：实心块实际失败“发布 selected icon looks like a solid block”；无加号中空方框实际失败“发布 selected icon is missing its plus mark”；恢复当前线框后通过。[负向对照](test-evidence/20261203-ui-polish-negative.log)

### 3. 图标完整性与包边界

- WXML 引用的 **19 个** `/images/icons/*.png` 全部存在，均为 **96×96 RGBA**，非透明像素正常；无缺失。[图标引用](test-evidence/20261203-ui-polish-icons.log)
- 6 张 tab 图标均 **81×81 RGBA**、非透明像素 1447–2613、bbox 可见；`app.json` 3 个 tab 路径与普通/选中图标正确，tabBar 颜色 **#6B708F / #5B5BD6 / #FFFFFF**。
- `package-boundary` 4 项通过：`images/icons/` 与 runtime-config 在包内，后端/上传/测试/私有配置排除；新增 WXML 图标引用检查也通过。

### 4. 对比度、触控与搜索几何

- `ui-legibility` 8 项通过：关键文字 ≥24rpx；`my-publish.action-item`、`index.empty-btn`、`applications.item-state-retry`/`renew-link`、`mine.profile-sheet-close`、`detail.detail-review-link`、`auth.state-retry` 等次要触控目标 ≥88rpx；搜索图标几何与 88rpx 输入高度断言通过。
- 独立近似对比度（WCAG 参考）：次要 `#5F6480`/白 **5.80:1**、元信息 `#6B708F`/白 **4.84:1**、标签 **5.35–5.83:1**、未读徽标 **4.83:1**、已结束 **5.19:1**、resolved/pending/rejected **5.91–6.11:1** 均达标。
- **残余风险**：Hero 描述在渐变最亮端约 **3.28:1**（中点约 4.36）、Hero 小标题约 **4.04:1**，低于小字号 WCAG AA 4.5:1；`ui-legibility` 未断言颜色对比，需真机/实际渲染判断。[对比记录](test-evidence/20261203-ui-polish-contrast.log)
- 发现页 `search-input`/`search-input-wrap`/`search-submit` 仍为 88rpx，搜索几何测试通过；分类栏 80→88rpx 时列表高度同步调整，未发现结构回归。

### 5. 功能与运行态

- `git diff 935cc63..e62311f` 未改页面 JS 或后端 Java；修改为页面 WXML/WXSS、`app.wxss`/`app.json`（tabBar 常态色）、图标、图标生成脚本、测试与文档。[范围](test-evidence/20261203-ui-polish-scope.log)
- `page-loading` 108 项与 `page-contract` 15 项通过；搜索/分段/分类/卡片/分页、详情申请/批准/弹层/固定栏、申请/审核、聊天输入、我的发布操作入口仍在。[元素](test-evidence/20261203-ui-polish-elements.log)
- 8091 未重启、未改动：`/api/items` 仍 **7 条 active、images 10–16**，匿名 `/api/conversations` **401**。[记录](test-evidence/20261203-ui-polish-8091.log)

### 6. 文档与未验证视觉项

- DEVLOG/QA 当前记录为 190 项、硬门槛 136 项，与实测一致；B1 的修复前/后透明占比和负向对照可复现。README 的“WCAG 近似对比度”建议限定为改进/近似，因 Hero 亮部仍有低于 AA 的项，不能表述为全面达标。
- **待用户在微信开发者工具/真机确认**：系统字体回退与中文行高；tab 图标发丝粗细/DPR/选中态；Hero 文字在实际渐变上的可读性；首页/详情/聊天/认证/审核/窄屏/安全区布局；88rpx 触控目标的实际手感。
- 命令行门槛只证明静态尺寸/结构/图标像素与测试断言，不证明真实渲染。

### 7. 本轮证据

- [20261203-ui-polish-full-tests.log](test-evidence/20261203-ui-polish-full-tests.log) / [20261203-ui-polish-hard-gates.log](test-evidence/20261203-ui-polish-hard-gates.log)
- [20261203-ui-polish-negative.log](test-evidence/20261203-ui-polish-negative.log) / [20261203-ui-polish-icons.log](test-evidence/20261203-ui-polish-icons.log)
- [20261203-ui-polish-contrast.log](test-evidence/20261203-ui-polish-contrast.log) / [20261203-ui-polish-scope.log](test-evidence/20261203-ui-polish-scope.log) / [20261203-ui-polish-elements.log](test-evidence/20261203-ui-polish-elements.log)
- [20261203-ui-polish-8091.log](test-evidence/20261203-ui-polish-8091.log)
