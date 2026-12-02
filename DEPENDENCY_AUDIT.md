# 部署前依赖审计

2026-12-02 19:24（北京时间）复核：按当前 POM 重新生成实际依赖树并查询 OSV，**130 个第三方 Maven 包，0 条命中**；查询时间为 `2026-12-02T11:24:49.551Z`，证据日志 `backend/target/osv-audit-20261202.log`、依赖树 `backend/target/dependency-audit-tree-20261202.txt`（均不提交）。同日完整构建后端 227 项（Surefire 221、Failsafe 6）、前端 188 项通过。本轮未新增或变更依赖；查询范围仍是实际解析的 compile／runtime／test／provided JAR，不含 Maven 插件、JDK、MySQL 服务器、容器镜像或微信 SDK；无命中不代表无未知漏洞、公告延迟或最终生产环境已验收。

2026-10-16 00:07 补充：生产配置提前校验和实际 JAR 缺失／空白凭据场景补齐后，后端 204 项（Surefire 198、Failsafe 6）／前端 182 项通过。POM 未改，依赖查询仍为 10 月 15 日 23:34 的 130 包 OSV 无命中记录；当前后端源码密钥扫描复验无命中，不等于新的依赖查询、历史清理或生产放行。

2026-10-15 23:49 补充：发信／已读回执隔离修复后，当前源码完整后端 180 项（Surefire 177、Failsafe 3）、JavaScript 182 项通过；POM 与依赖未改，OSV 查询仍引用下方当日 23:34 的真实查询，不将新业务测试当作新的漏洞查询或最终环境放行。

2026-10-15 23:34（北京时间）复核：当前 POM 重新解析依赖树并查询 OSV，130 个第三方 Maven 包，0 条命中。当前源码完整 `mvn verify` 于 23:33:42 成功：Surefire 175 项、Failsafe 3 项，0 失败／错误／跳过；JavaScript 182 项通过。以下较早记录保留作历史，不能代替最终部署环境、远端 CI 或第三方实际验收；真实识图本轮仍失败，未因查询无命中而放行。

2026-09-30 13:53（北京时间）补充：新增真实小程序页面代码调用隔离 HTTP／MySQL 的双角色业务流程，完整 `mvn verify` 通过（Surefire 149 项、Failsafe 3 项）；JavaScript 171 项通过。POM 和运行依赖未变，依赖查询证据仍见下方 00:53 记录；新增业务联动不替代最终环境或第三方平台验收。

2026-09-30 00:53（北京时间）复核：基于当前 POM 重新生成实际 Maven 依赖树并查询 OSV，130 个第三方 Maven 包无命中；完整 `mvn --batch-mode verify` 于 00:52 成功，Surefire 148 项、Failsafe 3 项，均无失败、错误或跳过。前端 171 项 JavaScript 回归也通过。这是本机当前构建的证据，不代表远端 CI、微信实际代码包、真机 HTTPS、真实第三方识图或最终生产环境已经验收。

核查日期：2026-09-29。当前结论：依赖安全验收未完成，不能仅凭业务测试通过认定可对公网部署。

## 当前构建的实际解析版本

证据来自 2026-09-29 的实际 Maven 依赖树与可执行 JAR 的 `BOOT-INF/lib`，不是按 BOM 推测；依赖树保存在 `backend/target/dependency-audit-tree.txt`，不属于提交文件。IDEA 已完整重新加载 Maven，16:18:11 启动的新 8091 进程 classpath 确认 Jackson 3.1.7／2.21.7，公开物品与图片读取复验通过；8080 仍为旧 3.2.0 JAR。这是开发配置的运行证据，不等同于最终部署环境已验收。

| 组件 | 当前版本 | 下一步 |
| --- | --- | --- |
| Spring Boot | 4.1.1 | 完整构建和集成回归通过；仍需运行环境及最终安全复核 |
| Spring Web／WebMVC | 7.0.9 | 时间、分页、异常 JSON 与权限回归通过 |
| 嵌入式 Tomcat | 11.0.26 | core／el／websocket 均为同一版本，真实 HTTP 启动通过 |
| MyBatis-Plus | 3.5.17 | Boot 4 starter；同版本分页解析插件，实际 SQL 分页通过 |
| MyBatis-Spring | 4.0.0 | 由匹配 starter 解析，没有手动混搭 |
| Flyway | 12.4.0 | 五套隔离 MySQL 的全新迁移通过；IDEA 新运行校验现有 4 个迁移并保持 V4 |
| MySQL Connector/J | 9.7.0 | 连接实际 MySQL 8 集成测试通过 |
| Jackson | 3.1.7／2.21.7 | 两套 BOM 覆盖同分支安全补丁，实际依赖树及新 JAR 确认 core／databind；16:03:06 完整回归通过，应用与 HTTP 使用 3，JJWT 内部使用 2，未添加 Boot Jackson 2 桥接 |
| JJWT | 0.13.0 | JWT 生成、校验及权限回归通过 |
| Testcontainers | 2.0.5 | 仅测试依赖，四套 Spring 集成测试及打包 JAR 容器测试均执行，0 跳过 |

## 可重复的已知漏洞查询

2026-09-29 15:59:53 按 Jackson 补丁后的实际依赖树重新查询 OSV：130 个第三方 Maven JAR 包，0 条命中。此前额外用已知受影响的 `log4j-core:2.14.1` 验证查询链路，确实返回漏洞记录；它只是查询对照，不是项目依赖，未下载或运行。

```powershell
cd backend
mvn --batch-mode org.apache.maven.plugins:maven-dependency-plugin:3.6.1:tree '-DoutputFile=target/dependency-audit-tree.txt'
cd ..
node scripts/audit-maven-dependencies.mjs backend/target/dependency-audit-tree.txt
```

脚本先按两条 Jackson 官方公告的精确版本范围拒绝受影响的 databind；不能可靠比较的版本限定符要求人工复核，修复版本仍执行完整 OSV 查询。脚本仅向固定 HTTPS OSV API 发送第三方包坐标和版本，不发送本地项目根坐标、源码、环境变量、密钥或图片。读取完整批次和各查询分页，空扫描、网络失败、无效／缺失结果或超时都报错退出；漏洞命中也返回非零退出码。CI 每次在 `mvn verify` 后重新生成依赖树并运行查询，不能复用本机旧报告。10 项脚本回归通过，当前全部 JavaScript 回归合计 171 项通过。

查询范围为实际解析的 compile／runtime／test／provided JAR，不含 Maven 构建插件、JDK、MySQL 服务器、容器镜像或微信 SDK。无命中仅表示查询时 OSV 已收录数据没有匹配，并不证明无未知漏洞、无公告延迟或应用配置安全；仍需复核上游公告和最终部署环境。[OSV 批量查询和分页契约](https://google.github.io/osv.dev/post-v1-querybatch/)

## 上游证据及判断边界

- Jackson 官方 2026-09-22 公告涉及多态未知类型 ID 缓存增长及对象 ID 前向引用解析的资源消耗；原 3.1.5／2.21.5 落在受影响范围，新 3.1.7／2.21.7 为各自分支的修复版本。源码搜索未发现相应 `JsonTypeInfo`／`JsonIdentityInfo` 注解及默认类型启用，但不能仅凭搜索断言任何依赖配置均不可利用。两套 BOM 升级并加本地公告门槛，不能用 OSV 无命中忽略官方公告。[未知类型 ID 公告](https://github.com/FasterXML/jackson-databind/security/advisories/GHSA-wv8q-qhhj-9h54)、[前向引用公告](https://github.com/FasterXML/jackson-databind/security/advisories/GHSA-cxp5-3px4-pw24)

- Spring 官方说明 3.5.16 是 3.5.x 最后一版开源维护发布，继续获得开源支持需升级 4.0.x 或 4.1.x；因此只从 3.2.0 升到 3.5.x 不能作为长期部署方案。[官方发布说明](https://spring.io/blog/2026/06/25/spring-boot-3-5-16-available-now/)
- 本次查到的官方稳定文档为 Boot 4.1.1，仍支持 Java 17，但使用 Spring Framework 7、Servlet 6.1 和 Tomcat 11。这不是仅改一行版本即可完成的升级。[系统要求](https://docs.spring.io/spring-boot/system-requirements.html)
- 官方迁移指南要求先验证最新 3.5.x，再迁移 4.x；需处理模块化 starter、测试包路径和 Jackson 3。Jackson 2 桥接仅是弃用的过渡方案，不能作为完成迁移的长期依据。[官方迁移指南](https://github.com/spring-projects/spring-boot/wiki/Spring-Boot-4.0-Migration-Guide)
- MyBatis-Plus 官方已提供 Boot 4 专用 starter；分页解析插件自 3.5.9 起为可选依赖，迁移必须保留实际分页功能并验证 SQL。[安装说明](https://baomidou.com/getting-started/install/)
- 原运行服务的 Spring 6.1.1 落在部分官方公告的受影响版本范围内，但公告存在具体配置前提。新构建的 Spring 7.0.9 高于此条公告的 7.0.8 修复版本；源码未发现版本化文件系统静态资源配置。这只复核了该公告，不代表整个依赖树无风险，未做主动攻击测试。[Spring 资源处理公告](https://spring.io/security/cve-2026-41843/)
- Boot 4.1.1 默认管理的 Tomcat 11.0.24 仍早于 2026-09-23 公开的一批修复，因此 POM 将 Tomcat 模块统一覆盖为 11.0.26。公告涉及 HTTP/2、WebSocket、AJP 等不同前提，不能直接推断本应用可被利用；覆盖版本仍需最终依赖树和运行回归确认。[Tomcat 11 官方公告](https://tomcat.apache.org/security-11.html)

## 迁移与放行条件

- [x] 用户已确认迁移至 Boot 4.x；先执行 3.5.16 过渡回归，不默认产生购买或外部账号操作。
- [x] 保持 Java 17；API 字段／状态码／时间格式、权限和图片隐私规则的已有回归通过；同步实际解析依赖树，没有绕过生产配置校验。
- [x] 五套全新隔离 MySQL 的四个 Flyway 迁移实际执行并校验。
- [x] 现有 V4 数据库使用新版 IDEA classpath 做迁移历史校验，4 个迁移全部通过且无新迁移；不重置、删数据或改旧脚本。部署 JAR 的最终环境仍须单独复验。
- [x] 完整 `mvn verify` 后端 151 项通过（Surefire 148、Failsafe 3），0 失败／错误／跳过；含真实 HTTP、并发、图片解码、识图启用链路与实际打包 JAR 测试；识图上游仍为模拟，不调用真实平台；当前 JavaScript 171 项通过。
- [x] 当前 130 个项目第三方 JAR 的 OSV 已知漏洞查询无命中；可重复脚本与 CI 检查已加入，扫描错误不会被当作通过。远端 CI 实际运行结果仍待提交后核查。
- [ ] 对最终解析依赖逐项复核适用的安全公告及修复版本，不把业务测试／密钥扫描误称为依赖漏洞扫描。
- [x] 新构建 JAR 在独立临时配置与 MySQL 中实际启动，默认生产模式、迁移、HTTP、拒绝 mock 登录和错误配置测试通过；子进程不继承本机私有凭据，不替换现有开发服务。
- [ ] 最终部署环境、真机 HTTPS、真实微信与本人主动识图仍单独验收；本机 JAR 测试不替代这些验证。

构建迁移已通过：Boot 4.1.1 的完整 `mvn verify` 成功并生成可执行 JAR；151 项后端、当前 171 项 JavaScript 回归通过。迁移时的 184 个跟踪／未忽略候选文件 Gitleaks 快照扫描无命中，这不是依赖漏洞扫描或 Git 历史清理证明。此前自动加载本机私有配置并启动复验的命令被工具权限检查拒绝，未执行；随后用户明确委托 IDEA 操作，开发 classpath 在 8091 启动，现有 V4 校验与数据／图片读取通过，未停止旧 8080。本次 Jackson 补丁再经 IDEA 的完整 Maven 重新加载和原配置重启，实际新进程确认补丁 classpath，现有数据／图片仍可读。另以隔离测试配置真正运行打包 JAR 并通过 3 项回归，但最终部署环境仍须单独验收。未安装新 Java，未执行破坏性数据库操作。微信调试基础库已切至 3.15.2；PC 端预览已通过部分只读页面检查，重开后模拟器只读页面也正常；但开发者工具 SDK 超时的根因仍未定位，不能据此勾选完整 UI 验收。
