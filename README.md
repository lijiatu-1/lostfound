# 校园失物招领

微信小程序 + Spring Boot 4.1 / Java 17 + MyBatis-Plus + MySQL 8 的校园失物招领项目。当前业务主线是：发布物品 → 提交认领或线索申请 → 发布者批准 → 双方私信 → 结案；发布者也能把处理中的物品重新开放。

## 目前的使用边界

- 2026-12-03 视觉改版：小程序统一为浅紫渐变背景、白色大圆角卡片、紫色主按钮与胶囊分段控件；本轮进一步完成系统字体栈、WCAG 近似对比度、88rpx 触控目标与 Lucide/Feather 风格线性图标精修，tabBar 发布图标保留“圆角方框 + 加号”轮廓。页面结构与业务交互未变，开发者工具／真机视觉仍待验收。
- 2026-12-03 最新（识图提供方）：AI 识图从智谱 GLM 切换为通义千问 Qwen3.7-Flash（阿里云百炼 OpenAI 兼容接口）。`DASHSCOPE_API_KEY` 为 Key，`QWEN_MODEL` 默认 `qwen3.7-flash`（可填快照 `qwen3.7-flash-2026-07-15`），`QWEN_BASE_URL` 默认 `https://dashscope.aliyuncs.com/compatible-mode/v1`，仅允许 `dashscope.aliyuncs.com`／`dashscope-intl.aliyuncs.com` 的 HTTPS `compatible-mode/v1`。旧 `ZHIPU_API_KEY`／`ZHIPU_MODEL` 不再使用，应撤销或轮换。未配置 Key 时 AI 返回 503；只发送本人受控物品图 data URL + 固定提示词，连接 5 秒／读取 30 秒，每日限额 1–5 次且失败仍计次等行为不变。全量后端 244 项（Surefire 238、Failsafe 6）、JavaScript 188 项通过；JAR 34,289,538 字节，SHA-256 `662e801b06cf7aa5e80b0d3c95d32afa04d14514480394cadeb50b3e3fe7ec70`。本机已配置 `DASHSCOPE_API_KEY` 并完成一次真实识别（assetId=10 演示图，HTTP 200，6.755 秒，title/description/category 字段有效）；真实相册照片、内容审核异常与真机回填仍待验收。
- 2026-12-02 当时（业务可靠性修复）：重新开放会把该物品所有 accepted 申请改为 closed 并通知申请人，批准时防御性关闭其它 accepted 申请；私信已读游标只推进到回执 ID 之前最后一条对方消息，自己最新消息或越界 ID 不会跳过未读；`POST /messages/read-all` 必须带 `{maxId}`，只标记 `id <= maxId` 的通知；通知分页按 `created_at DESC, id DESC` 稳定排序；评论公开路径改为精确匹配、未知路径 404、旧 category 手机号遮盖、status 缺失详情 404；结案/删除时 pending 申请逐条关闭并通知。本期规则：同一用户对同一物品同类型只能有一条申请，被拒或重新开放后不能再次申请；自然过期不关闭 pending，续期后可继续处理；新评论不发系统通知（种子 `comment_notice` 仅演示）。全量后端 227 项（Surefire 221、Failsafe 6）、JavaScript 188 项通过，JAR SHA-256 `6ae3d19469de39bb47d308d55cf0cf7162cd59d4b5667231f817a05bb80b1b10`。未验证：真实设备、真实微信/智谱、生产 HTTPS 与部署。
- 2026-12-02 同日早前（演示图片）：dev 启动在种子／续期后，为 7 条初始演示帖各补 1 张受控公开图片（`media_assets` purpose=item、is_public=true，`items.images=[assetId]`）。图片资源在 `backend/src/main/resources/demo-media/`，落盘到 `MEDIA_UPLOAD_DIR/demo/`，按 storage_key 复用，重启不重复插入或复制；已有合法 images 的物品跳过，U盘／篮球／用户新建物品不做图片关联，prod 无该组件。图片由 ImageGen 生成（无人物、真实证件、品牌标识或水印；已裁掉工具标记、重编码并清除元数据），1024×960、61–158 KB，来源与许可见 [demo-media/SOURCES.md](backend/src/main/resources/demo-media/SOURCES.md)。本机 example_db 7 条资产 ID 为 10–16，`/api/items` 返回 images，`/api/assets/{id}/content` 为 200；重启后资产 ID 与文件时间不变。当时全量后端 217 项（Surefire 211、Failsafe 6）、JavaScript 185 项通过，JAR SHA-256 `0c99ace464b087aeae75e57bab7f92cd8d2b65a1ef93463bad20671f9a5eea8a`。真实设备图片渲染、生产图片卷与最终部署仍未验收。
- 2026-12-02 同日更早（dev 演示刷新 P1 修正）：dev 启动时若发现页没有任何“active 且未过期”的物品，只续期 7 条初始演示帖：按发布者 openid + 类型 + 标题 + 描述 + 地点完整文本匹配，仅当恰好命中 1 行且原状态为 active/expired 时，更新为 active、`expire_at=now+7d`、`created_at` 平移到近期。已删除／已解决／处理中的种子、用户新建物品（同名但文本不同）及完整文本重复行均跳过；已有任何有效物品时整体跳过，重复启动幂等；prod 无此逻辑。隔离 MySQL 真实 HTTP 冒烟 41 步通过（登录、列表、发布、申请、批准、双方私信／已读、重新开放、结案），新增 3 项边界回归修复前失败、修复后通过。完整回归为后端 213 项（Surefire 207、Failsafe 6）、JavaScript 185 项通过，JAR 已重建；8091 已用新 JAR 恢复并显示 7 条演示帖。生产 HTTPS、真实微信登录、双账号真机与最终部署仍未验收。
- 2026-10-16 当时验收：当前开发配置真实代码包报告通过（60 文件／231526 字节）；获准饮料瓶原资产单次真实智谱调用返回 HTTP 200，约 5.7 秒，字段有效且含饮料／瓶子描述，分类为生活用品。没有重新上传、自动重试、换模型或发布帖子；单次 API 成功不替代小程序实际确认／回填与真机验收。当时独立源码完整回归为后端 208 项（Surefire 202、Failsafe 6）、JavaScript 185 项通过，本轮未改应用代码。原 IDEA 8091 已恢复，列表／新旧图片与匿名会话权限正常；生产 HTTPS、真实微信登录和双账号真机仍未验收。各阶段完整状态见 [上线验收状态](RELEASE_READINESS.md)，以下时间记录是历史。
- 2026-10-16 00:07 最新完整回归：后端 204 项（Surefire 198、Failsafe 6）、JavaScript 182 项通过；生产必填配置已提前到连接池／迁移前检查，新增实际 JAR 缺失／空白数据库配置验证。本机图片目录已安全复制并切换到 `D:/LOSTP/uploads/media`，原件保留，旧图和新上传读取正常。真实智谱诊断已确认上游 HTTP 429，成功识别仍未通过；生产 HTTPS、真实登录和双账号真机也未验收，不能宣称可以直接上线。更早测试数字仅为历史记录。
- 2026-10-15 23:49 最新完整回归为后端 180 项（Surefire 177、Failsafe 3）、JavaScript 182 项通过。修复“发信误清尚未显示的对方消息”：发信不再推进已读位置，只有显式回执推进；真实 HTTP／MySQL 验证双方未读数及汇总一致，IDEA 8091 已载入修复。本轮未改前端或数据库结构，下面当前开发包清单仍匹配；真实 AI 成功识别和生产环境验收仍未完成。
- 2026-10-15 当前源码完整后端回归 178 项（Surefire 175、Failsafe 3）、JavaScript 182 项通过；重新查询的 130 个 Maven 依赖 OSV 无命中，199 个待提交源码快照的脱敏密钥扫描无命中。原 Docker 数据库与 IDEA 8091 已恢复。实际发布页在后端文件变化和图片上传后不再意外重载；当前开发配置实际包报告通过（60 文件／230897 字节）。识图确认／取消和失败提示已实测，但单次真实智谱调用仍返回 502，成功回填、生产配置代码包与真机 HTTPS 等尚未全部验收，不能宣称可直接上线。
- 2026-10-01 Boot 4.1.1 完整构建通过，后端 177 项（含真实小程序页面代码调用隔离 HTTP／MySQL 的业务闭环、新旧受控图片读取隐私检查及 3 项实际打包 JAR 启动验证）、JavaScript 180 项回归通过。IDEA 原开发配置的 8091 已重启，7 条公开物品与原物品图片读取正常；未清理原库或修改私有配置。Jackson 两套 BOM 已升为 3.1.7／2.21.7 安全补丁，2026-09-30 的 130 个第三方 Maven JAR OSV 查询无命中，CI 另拒绝已知 Jackson 官方公告中的受影响范围。远端 CI、最终运行环境及真实小程序验收尚未完成，不等同于可公网部署，详见 [部署前依赖审计](DEPENDENCY_AUDIT.md)。
- 发现和搜索只显示 `active` 且未过期的物品。`processing` 详情仍可读，但不能再申请；`resolved` 私信历史可读但不能再发送。
- 物品接口不接收或返回电话和精确经纬度字段，公开物品／评论文字中的手机号会被遮盖；申请内容与私信属于参与者可见文本，允许手机号，不应视为公开数据。旧数据库列暂保留，等待备份后另行清理。
- 发布和编辑只能引用本人上传的物品图片资产 ID；校园卡图片存入私有目录，只能由本人或管理员通过授权接口下载。
- 新上传的物品图和校园卡图均清除 GPS／设备／拍摄时间等附加元数据，历史受控资产也在下载或 AI 发送前执行同样保护；无法安全处理则拒绝读取，不返回原始内容。只重建方向及必要显示控制，不重新压缩像素。ICC 删除可能影响色彩管理显示；不隐藏图片中的可见个人信息，旧文件不自动改写，也不撤回此前下载或缓存，详见 [图片契约](API.md)。
- AI 入口仅接受本人物品图片资产 ID，旧任意 URL 下载入口已移除。配置 `AI_ENABLED=true` 和 `DASHSCOPE_API_KEY` 后，可在本人主动点击时调用通义千问（阿里云百炼）识图；默认模型 `qwen3.7-flash`，可用 `QWEN_MODEL` 指定快照版本，`QWEN_BASE_URL` 仅允许 DashScope 官方 HTTPS 兼容地址。默认每人每天 5 次；`AI_DAILY_LIMIT` 有效范围为 1–5，0 或负数会被提升为 1，大于 5 按 5 执行；未配置 Key 或未启用时返回 503。旧 `ZHIPU_*` 配置不再使用。
- 开发演示用户和 mock 登录仅存在于 `dev` profile。生产默认使用 `prod`，缺少配置时拒绝启动。

## 本地开发

需要 Java 17、Maven 3.8+、MySQL 8、微信开发者工具。先创建 `example_db`，再在本机环境设置 `DB_USERNAME`、`DB_PASSWORD` 和随机 `JWT_SECRET`（至少 32 字符）；开发配置不内置弱凭据：

```powershell
cd backend
mvn spring-boot:run -Dspring-boot.run.profiles=dev
```

构建可执行 JAR（`mvn verify`）时，JAR 内条目包含构建时间戳，同一源码重建可能得到不同的 SHA-256；部署前应以实际产物计算并记录哈希，文档中的哈希只是当次构建记录，不能作为逐字节校验或可复现构建的证明。

打开微信开发者工具前，先复制 `utils/runtime-config.example.js` 为被 Git 忽略的 `utils/runtime-config.local.js`；这个文件是小程序构建所需的本地配置。开发版默认请求 `http://localhost:8080/api`。构建体验版或正式版前，必须将其中对应的示例地址替换为已备案并在微信后台配置的真实 HTTPS 合法域名。

根目录同时存放后端与本机配置，构建时必须保留 `project.config.json` 的打包排除规则，并在上传前核查代码包文件列表。`.env*`、后端和私有资料不能进入小程序包；`utils/runtime-config.local.js` 只放客户端公开配置，不得放数据库密码、JWT 密钥、微信 AppSecret、旧智谱 Key 或 `DASHSCOPE_API_KEY`。详见 [部署与凭据处理](DEPLOYMENT.md)。

同一配置中的 `watchOptions.ignore` 独立隔离后端构建、上传目录和工具文件，避免后端写文件使小程序重编译、丢失未提交表单；不能用打包排除代替文件监听隔离。修改监听规则后需正常重开工具验证，所有前端页面与运行配置仍保留监听。

开发者工具“代码依赖分析”恢复后，2026-09-30 曾核对开发配置的实际导出清单：60 个运行文件、229463 字节，没有后端、上传资料或私密配置。随后修改了识图确认处理，旧报告已因文件大小变化被检查脚本拒绝，当前源码需重新编译、导出，再运行 `node scripts/audit-mini-program-package.mjs <报告.json>`。旧报告和同大小校验不能证明代码内容未变化，也不证明最终上传包或生产 HTTPS 已验收。

2026-10-15 的开发配置真实导出报告曾通过：60 文件／230897 字节，副本位于本机忽略的 `backend/target/mini-program-analysis-20261015.json`。10 月 16 日识图错误处理修改后，该报告已不能匹配当前前端；必须重新导出核对，不能继续作为当前包验收结果。正式域名注入后还需重验，不上传本机 HTTP 开发配置。

2026-10-16 15:02 用户协助导出的新报告已核验：60 文件／231526 字节，无未知、缺失、重复或大小不一致；独立副本为本机忽略的 `backend/target/mini-program-analysis-ai-reasons-20261016.json`。这是当前开发配置的文件清单证据，不证明最终上传字节或生产 HTTPS；同大小校验也不是逐内容校验，改代码／配置后仍须重新编译导出。

没有微信登录凭据时，可在本地配置里显式设置 `devMockCode: 'mock_openid_demo'`，配合 `dev` 后端和本机 API 查看演示账号及业务页面。该开关只对开发版且 API 地址为 `localhost`/`127.0.0.1` 生效；体验版和正式版不会发送 mock code。

dev 启动时若发现页没有有效物品，会自动续期上述 7 条初始演示帖并平移发布时间，但只更新按完整文本唯一命中且原状态为 active／expired 的行；已删除／已解决／处理中的种子、用户新建的同名异文物品和重复文本行都保持原状。存在任何有效 active 物品时跳过，不删除记录、不改演示用户。该行为仅在 `dev` profile 生效，`prod` 不会创建或续期演示数据。

dev 启动还会为这 7 条演示帖补 1 张受控公开图片，资源与生成说明见 `backend/src/main/resources/demo-media/`；图片只写入本机 `MEDIA_UPLOAD_DIR/demo/` 和受控资产表，不覆盖已有合法图片。全新 dev 库首次启动时，Tomcat 可能先于演示图片初始化接受请求；请等待 `media_assets=7`（或发现页 7 帖均带图）后再操作。`prod` 不运行演示初始化，也不生成、不关联演示图片。

当前开发者工具基础库可能拒绝让 `<image>` 直接显示本机 HTTP 图片。开发版在这种情况下只对本机公开物品图启用本地预览回退；校园卡私有图片不走该路径。手机上的 `localhost` 指向手机自身，真机测试仍需可从手机访问、已配置合法域名的 HTTPS API，不能把模拟器回退当作真机连通性验证。

## 文档

- [当前验收状态与尚未通过的放行项](RELEASE_READINESS.md)
- [API 契约](API.md)
- [部署与凭据处理](DEPLOYMENT.md)
- [部署前依赖审计](DEPENDENCY_AUDIT.md)
- [人工验收清单](QA.md)
- [后端构建说明](backend/README.md)
- [开发日志](DEVLOG.md)

`project_spec.md` 是早期 CloudBase / MongoDB 方案的归档；`问题清单.md` 是旧原型排查记录。两者均不代表当前实现或当前验收状态。

CI 执行密钥扫描、JavaScript 回归、真实 MySQL／Flyway 后端验证与依赖已知漏洞查询。依赖查询仅发送第三方 Maven 包坐标和版本；无命中不替代人工安全复核及真机验收。
