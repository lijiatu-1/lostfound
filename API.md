# API 契约

基址为 `/api`。除了登录、公开物品列表/详情、公开评论和公开物品图片，其余接口都需要 `Authorization: Bearer <JWT>`。错误返回 `{ "success": false, "message": "..." }`；非法 JSON、缺失或类型错误的参数返回 400，错误请求方法返回 405，错误 Content-Type 返回 415；业务状态仍使用 401、403、404、409、429 或 503。

客户端不把 HTTP 2xx 本身视为业务成功：HTML、空响应、JSON 原始值或缺失／非数组的列表字段会提示“服务返回数据异常，请稍后重试”，不是空列表；`success=false` 会进入错误分支。物品、申请、通知、会话、公开评论和管理员待审核列表校验集合结构及成员类型，分类须为字符串数组，会话消息还须附带会话对象。真正的空集合仍按下表契约正常展示。错误提示只接受去空白后最多 200 字符的单行文本，不展示 HTML 或对象形式的诊断数据；这些是客户端错误码，不改变后端 HTTP 状态码。

## 登录和认证

请求中的 ID 必须是正整数且不超过有符号 64 位上限；小数、指数表示、溢出值等返回 400，不会截断或转换成其他记录 ID。`itemId` 使用 JSON 整数；图片资产 ID 与已读 `messageId` 兼容纯数字字符串。

| 方法和路径 | 请求 / 返回 |
| --- | --- |
| `POST /auth/login` | `{code}` → `{token,user,unreadMessageCount}`。只有 dev 允许 `mock_` code |
| `GET /auth/user` | 当前用户资料，以及 `certificationStatus`（`none/pending/rejected/authorized`）；`status=authorized` 表示身份已通过审核 |
| `POST /auth/profile` | `{nickname?,avatarUrl?}` 修改当前用户资料；`nickname` 去除首尾空白后必须为 1–50 字且不能包含电话号码，`avatarUrl` 为可选字符串并原样保存；空请求或不在上述字段内的键返回 400 |
| `POST /auth/certification` | `{realName,studentId,cardPhotoAssetId}`；姓名与学号去除首尾空白后分别最多 100／50 字，缺失或超长返回 400；同一学号只能绑定一个当前账号，冲突返回 409；待审核不可重复提交，被拒后可重提，已认证不可重提 |
| `GET /auth/certifications/pending` | 管理员待审核列表 |
| `POST /auth/certification/{id}/review` | 管理员提交 `{action:"accept"|"reject",reviewMsg?}`；仅待审核可处理一次，拒绝后用户姓名与学号清空 |

## 物品和图片

发现、搜索和本人发布列表按 `createdAt`、`id` 均降序排列，同一创建时间的记录分页顺序稳定。时间字段保持 ISO 本地时间文本，不因 Jackson 3 迁移改为数组或数字。

| 方法和路径 | 请求 / 返回 |
| --- | --- |
| `GET /items?type=&category=&keyword=&page=&pageSize=` | `{items,total,page,pageSize}`；只含公示中且未过期的物品；关键词、类型和分类同时生效 |
| `GET /items/{id}` | 详情；不会出现电话和经纬度；status 缺失或 deleted 返回 404；历史公开文本（含 category）中的手机号会遮盖 |
| `GET /items/my?status=&page=&pageSize=` | 本人的发布，`status` 可选 `active/processing/resolved/expired`；按实际到期时间区分 active/expired，不依赖定时任务是否已运行；返回 `{items,total,page,pageSize,resolvedCount}` |
| `POST /items` | `{type,title,description,locationName,category?,tags?,imageAssetIds?}` |
| `PUT /items/{id}` | 相同可编辑字段；仅发布者、仅未到期的 active，过期后须先延期 |
| `POST /items/{id}/resolve` | 发布者可将 active、processing 或 expired 物品结案，并关闭私信；该物品所有 pending 申请逐条改为 closed 并通知申请人。自然过期不会触发该关闭 |
| `POST /items/{id}/reopen` | 发布者将 processing 重新开放：该物品所有 accepted 申请改为 closed 并通知申请人，关闭旧会话，物品回到 active。重新开放后同一申请人仍不能再次申请 |
| `POST /items/{id}/renew` | active 临期或 expired 延期 |
| `DELETE /items/{id}` | 逻辑删除，保留历史申请/会话；pending 申请逐条 closed 并通知申请人 |
| `POST /assets` | multipart `file` + `purpose=item|certification` → `{assetId,url,purpose}` |
| `GET /assets/{id}/content` | 物品图公开；校园卡图仅本人/管理员凭 JWT 下载 |

上传默认限制 5 MiB、1600 万像素，仅接受按文件内容识别的 JPEG／PNG／GIF；不信任文件名和客户端 MIME。先检查尺寸上限，再验证首帧可解码。新上传的物品图与校园卡图均在落盘前清除附加元数据和文件终止标记后的尾随内容，再次确认处理后首帧可解码；空文件、超限、伪装内容、PNG CRC 错误或无法安全处理的结构返回 400，不创建资产或保存文件。数据库 `sizeBytes` 为实际处理后字节数；新资产公开展示和 AI 发送均使用这些字节。

JPEG 只重建必要的 JFIF／Adobe 颜色解释与单一 EXIF 方向标签，不保留 GPS、设备、拍摄时间、缩略图、XMP、IPTC、ICC 或注释；压缩扫描数据不重新编码。PNG 保留标准关键块、透明度、基本颜色解释及 APNG 帧控制／图像块，EXIF 同样只重建方向，删除文本、时间、ICC 和其他附加块；[PNG 规范](https://www.w3.org/TR/png-3/)区分图像数据和这些附加块。GIF 保留图像帧、调色板、帧控制、可见文本及标准循环记录，删除注释和其他应用载荷；不重新编码动画。但首帧检查仍不保证所有后续帧都可解码。移除自定义 ICC 色彩配置可能改变色彩管理软件中的显示；不承诺色彩配置完全不变，也不隐藏图片像素中可见的姓名、证件内容或背景信息。

物品图公开下载、校园卡授权下载和 AI 识图共用受控读取：对新旧资产均在返回／发送前清除上述附加元数据，不原样回退。读取按实际文件字节数限制（与上传大小上限一致），不能通过旧数据库 `sizeBytes` 绕过；文件缺失、超限、类型不支持或结构无法安全处理时返回安全的 404 提示“图片暂时无法读取，请重新上传”，识图不会调用平台或扣次数。下载的字节数可能小于历史记录的 `sizeBytes`。

旧图片文件和历史数据库记录不自动改写；读取保护不等于历史磁盘资料已清理，不隐藏像素中的个人信息，也不能撤回此前已下载或缓存的原图片。迁移前的非资产 URL 不通过该接口恢复公开访问，历史文件清理仍需另行备份和确认。

`images` 字段在物品响应中是资产 ID 的 JSON 数组字符串。客户端根据 ID 拼出 `/api/assets/{id}/content`。历史旧 URL 不会从物品接口返回；若原记录含旧 URL，响应中的 `legacyImagesPresent` 为 `true`，数据库原值暂保留。编辑时不传 `imageAssetIds` 可保留原图片记录，主动更换时提交受控资产 ID 列表。发布和编辑不接受任意图片 URL、电话或坐标，公开文本也拒绝填写手机号；旧帖物品响应（包括状态操作返回值）中的手机号会遮盖。

公开评论仅允许未过期的 active 寻物帖；评论中的连续或以空格、连字符分隔的手机号会被拒绝，历史评论读取时会遮盖。新评论不会发送系统通知；dev 种子中的 `comment_notice` 仅为演示数据，不代表新评论会产生通知。

`GET /api/comments/item/{id}` 是唯一公开的评论读取路径；`/api/comments/item/{id}/extra`、非数字 ID 等不匹配路径需要认证。未知 API 路径在通过认证后返回 404 JSON，不误报 500。

## 申请、私信和通知

| 方法和路径 | 请求 / 返回 |
| --- | --- |
| `POST /applications` | 仅 `{itemId,content}`；found 自动 claim，lost 自动 help。同一用户对同一物品同类型只保留一条申请（`uk_application_once`）；被拒或重新开放后不能再次申请。自然过期不关闭 pending，续期后可继续处理 |
| `GET /applications/item/{itemId}` | 仅发布者可查看，软删除物品的历史仍可读；每条申请附带脱敏的 `itemTitle` 与 `applicantName`，不返回学号或校园卡图片 |
| `GET /applications/my` | 当前用户的申请；每条附带脱敏的 `itemTitle` 和 `itemRemoved`（软删除或缺失时为 `true`），记录不存在时给出占位标题 |
| `GET /applications/my/item/{itemId}` | `{application}`；仅查询当前用户对该物品的申请，尚未申请时为 `null` |
| `POST /applications/{id}/handle` | `{action:"accept"|"reject"}`；仅未到期的 active 物品可处理待处理申请，过期须先延期；批准返回 `conversationId`。批准时会防御性关闭该物品其它 accepted 申请和旧会话并通知 |
| `GET /conversations` | `{conversations:[...]}`，仅本人参与的会话；按最近消息或建立时间排序，每条含 `lastActivityAt` 与当前用户的 `unreadCount` |
| `GET /conversations/{id}/messages?limit=50&beforeId=` | `{conversation,messages,hasMore}`；按 ID 升序返回最近消息，传入最旧消息 ID 可翻阅更早历史（limit 1–100） |
| `POST /conversations/{id}/messages` | `{content}`；仅 open 且物品 processing 可发 |
| `POST /conversations/{id}/read` | `{messageId}`；先校验消息属于会话，再把游标推进到该会话中 `id <= messageId` 的最后一条对方消息；没有对方消息时成功 no-op。自己发送的最新消息或越过当前消息的 ID 不会直接成为游标 |
| `GET /messages?page=&pageSize=` | 分页系统通知列表，返回 `{messages,total,page,pageSize}`；按 `created_at DESC, id DESC` 稳定排序 |
| `POST /messages/read-all` | `{maxId}` 正整数必填；只把当前用户 `id <= maxId` 的未读通知标为已读，请求期间新插入的通知不受影响；缺失、0、负数、小数、溢出或非数字返回 400 |
| `GET /messages/count` | `{count,notificationCount,conversationCount}` |

发信与已读回执独立：发送自己的消息不会推进任一方的已读位置，也不会把尚未显示的对方消息误标为已读。获取消息列表本身不推进已读位置；页面显示完成后调用 `/read`，服务端只把游标推进到该会话中不超过回执 ID 的最后一条对方消息，客户端自己的最新消息或过大的 ID 不能直接把游标推到更远；没有可推进的对方消息时成功 no-op，游标只向前移动。会话列表及个人中心统计均排除本人发出的消息。

`POST /ai/recognize` 仅接受 `{assetId}`，验证本人、已认证用户和物品图用途；启用后默认每人每天最多 5 次，`AI_DAILY_LIMIT` 有效范围为 1–5（0 或负数会被提升为 1，配置大于 5 仍按 5 执行）。未配置 Key 或未启用返回 503，本地超额返回 HTTP 429／`AI_DAILY_LIMIT_REACHED`，上游失败返回 502；不接受 `imageUrl`。识图提供方为通义千问 Qwen3.7-Flash（阿里云百炼），请求只包含固定提示词和本人受控物品图的 `data:<mime>;base64,...`，并显式发送 `enable_thinking:false` 与 `max_tokens:1024`，发送到 `QWEN_BASE_URL` 去尾斜杠后的 `/chat/completions`；`QWEN_BASE_URL` 只允许 `https://dashscope.aliyuncs.com/compatible-mode/v1` 或 `https://dashscope-intl.aliyuncs.com/compatible-mode/v1`（可带 443 端口和尾斜杠）。DashScope 官方视觉文档确认 OpenAI 兼容内容数组的 `image_url.url` 支持 `data:image/jpeg;base64,...` Data URL。

响应解析兼容 `message.content` 为字符串或文本 part 数组，可剥离 markdown 代码块，并截取首个 `{` 到最后一个 `}`；`title`／`description` 必须非空，`category` 不在白名单时归为“其他物品”。上游 `finish_reason=length`、空内容或只有 `reasoning_content` 时返回 `AI_RESULT_INCOMPLETE`；只有确实无法解析出 JSON 对象时才返回 `AI_RESULT_INVALID`。解析失败只记录 `contentKind`、`contentLength`、`finishReason`、`reasoningLength`、`hasBrace` 等安全结构信息，不记录原文、照片或 Key。

DashScope 失败统一保持 HTTP 502，响应为 `{success:false,code,message}`，`code` 只来自后端固定分类，不包含上游响应或异常内容：

服务端诊断只输出固定文本、上游整数 HTTP 状态码，以及规范化白名单业务码或 `unknown`。对至多 4096 字节错误正文只解析字符串 `error.code`；非字符串、畸形、超长或夹带文本均降为 `unknown`，绝不输出原正文、消息、响应头、照片或异常对象。4096 字节是诊断解析限制，不是传输层响应大小限制。分类依据为[DashScope 官方错误码](https://help.aliyun.com/zh/model-studio/error-code)（400 `DataInspectionFailed`／`data_inspection_failed`，401 `invalid_api_key`，403 `access_denied`／欠费，404 `ModelNotFound`，429 `Throttling.RateQuota`／`limit_requests` 与 `Throttling.AllocationQuota`／`insufficient_quota`）。

| code | 含义 |
| --- | --- |
| `AI_PROVIDER_TIMEOUT` | 与 DashScope 通信时连接（5 秒）或读取（30 秒）超时 |
| `AI_PROVIDER_UNAVAILABLE` | 与 DashScope 通信时发生其他 I/O 错误 |
| `AI_PROVIDER_RATE_LIMITED` | 上游 429 `limit_requests`／`Throttling.RateQuota`／`rate_limit` 等请求频率限制 |
| `AI_PROVIDER_BUSY` | DashScope 5xx：服务暂不可用或繁忙 |
| `AI_PROVIDER_QUOTA_EXCEEDED` | 上游 429 `insufficient_quota`／`account_arrears`／`Throttling.AllocationQuota` 等额度限制，不是用户本地每日次数 |
| `AI_PROVIDER_ACCOUNT_UNAVAILABLE` | 上游 429 权限类 `access_denied`／permission：账号状态或模型权限不可用 |
| `AI_PROVIDER_RESTRICTED` | 上游 429 但没有可安全识别的已知业务码，不能据此断言繁忙、欠费或本地次数用完 |
| `AI_PROVIDER_REJECTED` | 400 非内容审核、401、403 或 404：请管理员检查 API Key、模型权限或请求参数 |
| `AI_RECOGNITION_FAILED` | 400 `data_inspection`：图片未通过内容审核；或其他识图发送异常 |
| `AI_RESULT_INVALID` | 已收到响应，但无法解析为有效识图结果 |
| `AI_RESULT_INCOMPLETE` | `finish_reason=length`、内容为空或只有推理内容，未形成可解析结果 |

DashScope 的 401／403／404 不变成用户 JWT 过期，DashScope 的 429 不变成当前用户每日额度用完；只有本项目额度检查返回 HTTP 429。上述错误不输出 Key、照片、上游响应体／头或异常文本，也不自动重新发送。

小程序请求层保留数值 HTTP `error.code`；仅对识图接口按状态白名单传递 `reasonCode`。只有 HTTP 429 且 `reasonCode=AI_DAILY_LIMIT_REACHED` 才显示每日次数指导，不再根据提示中的“429／次数／限额”等文字猜测；未知代理 429 保留安全错误提示。所有上述上游分类仍是 HTTP 502，不退出微信用户会话。

每天按 `Asia/Shanghai` 日期统计。次数按进入上游发送尝试计算，不是只计算成功结果；上游拒绝、超时或无法解析的结果也计次，不返还额度，避免通过失败重试突破每天照片传输上限。权限／参数校验失败、文件缺失或识图未启用不消耗次数。

聊天刷新使用现有 `beforeId` 游标补齐已展示尾部与最新页之间的消息，不能把最新 50 条直接拼接成不连续历史。补齐完成后才提交消息快照和已读位置；中途失败保留原快照并允许重试。阅读旧消息时不自动推进已读，离开页面后丢弃晚到结果。

识图模型由后端 `QWEN_MODEL` 配置，默认 `qwen3.7-flash`，可填官方快照 `qwen3.7-flash-2026-07-15`；`QWEN_BASE_URL` 只允许上述 DashScope 官方兼容接口，请求体不接受模型或接收方地址。配置只改变固定上游接口中的模型标识，不放宽本人图片、认证、限额或传输授权要求。

小程序识图请求的客户端等待上限为 45 秒，网络超时与普通连接失败分别显示安全提示；超时不保证后端已取消发送，也不返还发送尝试次数。客户端不自动重试，保留照片和草稿，手动重试需再次确认。确认窗口只允许一个待处理实例，每个确认回调至多触发一次请求；平台明确返回弹窗失败或同步抛错时，不发送照片，显示安全错误并保留草稿。旧表单的迟到确认／失败不会作用于新表单。只有 `success=true` 且标题、描述、分类有效时回填，错误／成功信息持续显示在识图按钮下方。

历史物品标题作为会话标题或系统通知内容返回时也会遮盖手机号；历史通知在读取时遮盖，新通知在保存前遮盖。不会自动改写旧数据库记录。
