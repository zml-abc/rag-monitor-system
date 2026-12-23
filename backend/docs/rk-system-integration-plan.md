# rk-system 集成方案（工作台 · CORE 01 自动表单生成）

> 调研对象：<https://github.com/hdf-cmd/rk-system>（main，Python）
> 调研时间：2026-12-18
> 目标：把 rk-system 的「入库信息卡自动回填」能力接进本工作台左侧菜单的 **自动表单生成（core · 01）** 功能位。
> 本文只做方案，不改代码。

---

## 0. 结论先行

1. rk-system 是一个**独立的 Python 本地 Web 服务**（`127.0.0.1:8765`），业务闭环完整：上传清单 → 解析 → 国标分类 → 按 17 张模板分组 → 参数/预览/人工修正 → 生成 Excel 信息卡 → 校验与缺项。
2. 它已经**为外部工作台预留了 HTTP JSON API**（仓库内 `INTEGRATION.md` 就是对接说明），页面不需要被驱动，直接调接口即可。
3. 它与本工作台的技术栈完全不同（Python 标准库 http.server vs Spring Boot 3.5 + Vue 3），**不建议移植逻辑**（核心约 30 万字符 Python，含大量中文业务规则与 Excel 模板细节）。
4. 推荐路径：**旁挂服务 + Spring Boot BFF + Vue 模块**。Python 服务只监听本机，浏览器不直连；由 Spring Boot 代理并补上鉴权、用户隔离、文件流、超时与错误归一化；前端把 CORE 01 从占位页换成一个三栏模块（任务 / 流程 / 助手）。
5. 设计稿里 CORE 01 的三个空位（**表单模板 / 字段与逻辑 / 生成记录**）与 rk-system 的三块能力几乎一一对应，UI 叙事可以直接沿用，不需要另起一套概念。
6. 主要风险不在代码，在**运行环境与数据**：Python 3.12 运行时分发、3 张模板文件损坏、公开版本已移除内部单位/分类字典（接入真实单位时需提供自己的合规字典）、服务无鉴权且任务存储是单进程 JSON。

---

## 1. rk-system 是什么

### 1.1 业务定位

面向学校**固定资产入库**场景：拿到采购清单/送货单/合同/压缩包/PDF/图片后，自动识别物品、判定国标资产分类、路由到对应的**资产信息卡**模板，填好后导出 Excel，并列出缺项供业务老师补充。

### 1.2 主要能力（来自 README 与源码）

| 能力 | 说明 | 关键实现 |
|---|---|---|
| 输入解析 | `.xlsx` 规则解析；`.xls` 先转换；`.zip/.rar` 批量；PDF/图片交给视觉大模型 | `archive.py`、`parse_input.py`、`table_parse.py` |
| 分类 | 源表分类列 → 名称/分节知识库 → **AI 按国标末级判定**（A01–A10） | `pipeline.ensure_classification`、`data/name_class_map.json`、`data/ai_class_map.json` |
| 模板路由 | 国标分类 → 17 张信息卡模板之一（车辆/房屋/土地/设备/无形资产/公共基础设施…） | `template_registry.route_by_class` |
| 多模板拆分 | 一份清单拆成多套模板，每套单独生成一张卡、单独下载 | `pipeline.prepare_groups` |
| 业务规则 | 相同物品合并数量与原值；非资产费用按原值比例平摊；设备+配套软件按名称相似度捆绑 | `_apply_fee_allocation`、`_bundle_device_software` |
| 模板特有字段 | 源表有列直接填；没有的让 AI 从资料提取，预览浅蓝高亮"待复核" | `_ai_extract_template_fields` |
| 生成前预览 | 按模板看最终单元格行、缺项、AI 字段，不写文件 | `/api/preview` |
| 生成与校验 | 复制模板只填单元格（不改样式），校验必填/枚举/金额勾稽/分类/日期 | `fill.py`、`validate.py` |
| 缺项通知 | 缺项清单发企业微信群机器人 | `notify.py`（`RK_WEBHOOK`） |
| 任务/对话 | 多任务独立保存：上传件、解析、参数、聊天、生成结果；右键删除、搜索、状态筛选、导出备份 | `workbench.py`（`out/workbench_tasks.json`，上限 200） |
| 模型设置 | OpenAI 兼容（DeepSeek/千帆/Ollama），Key 只存本机，云端需显式勾选 | `llm.py`（根目录 `.env` 的 `RK_MODEL_CONFIG_JSON`，兼容 `out/model_config.json`） |
| 侧边工具 | PDF→PNG zip、PDF 文字识别、多图 OCR | `pdf_tools.py`、`llm.extract_text_from_image` |

### 1.3 技术栈与运行形态

- Python 3.12；依赖仅 4 个：`openpyxl`、`PyMuPDF`、`Pillow`、`pypdf`（`python-docx` 仅文档生成脚本用）。
- Web 层用**标准库 `http.server`**（无 Flask/FastAPI），单进程，端口 `RK_PORT`（默认 8765），只监听 `127.0.0.1`。
- 存储全部是本地文件：`RK_OUT_DIR`（默认 `rk_system/out`）下任务 JSON、上传件、生成卡、模型 Key、设置、解析缓存（`parse_cache/*.pkl`，最多 300）。
- 可选外部依赖：`.xls` 转换需要 Node + LibreOffice Kit（`RK_NODE`/`RK_DOC_CLI`）；`.rar` 依赖 Windows `tar.exe`。
- 无登录、无权限体系；`path` 参数必须在 `RK_OUT_DIR` 下（`/api/upload` 产出）。

### 1.4 代码地图（阅读入口）

| 文件 | 体量 | 作用 |
|---|---|---|
| `rk_system/web.py` | 141 KB | 页面 + 全部 HTTP 路由 + 前端内联脚本 |
| `rk_system/pipeline.py` | 42 KB | 分类、分组、行生成、缺项、费用平摊、捆绑（**业务核心**） |
| `rk_system/llm.py` | 25 KB | OpenAI 兼容客户端、模型配置、隐私校验、分类/字段/OCR 提示词 |
| `rk_system/table_parse.py` | 23 KB | PDF 文字片段与表格还原 |
| `rk_system/archive.py` | 23 KB | 压缩包/多格式解析、磁盘缓存 |
| `rk_system/parse_input.py` | 18 KB | 表头识别、同义词、两级表头、日期/数字归一 |
| `rk_system/template_registry.py` | 8.6 KB | 17 张模板登记与分类路由（**改模板必看**） |
| `rk_system/workbench.py` | 4.4 KB | 任务 JSON 存储 |
| `rk_system/fill.py` / `validate.py` | 2–3 KB | 填值与校验 |
| `rk_system/docs/` | — | 工作台与模型接入说明、字段映射表、模板登记表、资产分类清单 |

---

## 2. 对外契约（HTTP API，已具备）

服务地址 `{base}` = `http://127.0.0.1:8765`。绝大多数 POST 收表单（urlencoded/multipart），标注 JSON 的必须带 `Content-Type: application/json`；失败返回 `{"error": "..."}` + 非 2xx。

### 2.1 标准流程

```text
POST {base}/api/upload          multipart: file            → {path, name, size}
POST {base}/api/parse           表单: path, task_id?, sheet?, unit_kw, project_code, date, dept, use_dept, manager, user, location
                                                           → {task_id, items[], groups[], missing[], missing_text, fee_rows[], bundles[], warnings[]}
POST {base}/api/preview         同 parse 字段               → {groups[{columns, rows, row_keys, row_ai_fields, preview[], missing[]}], ...}
POST {base}/api/generate        同 parse 字段               → {generated[{id, name, template_id, rows, missing[], validation, ai_fields}], ...}
GET  {base}/download/{id}                                  → 文件流（每套模板一张 xlsx）
```

### 2.2 任务与人工修正

| 接口 | 说明 |
|---|---|
| `GET /api/tasks` | 任务摘要列表（含 `unit_kw`、`generated_count`） |
| `POST /api/tasks/new` | 新建空白对话 → `{id}` |
| `GET /api/tasks/{id}` | 完整恢复：解析、分组、聊天、生成结果 |
| `POST /api/tasks/params` | `{task_id, params:{7 个参数}}` 保存项目参数 |
| `POST /api/tasks/rename` / `delete` / `delete_many` | 重命名/删除（删除同时清文件） |
| `POST /api/tasks/item_override` | `{task_id, key, cls, template_id}` 改分类或指定模板 |
| `POST /api/tasks/field_override` | `{task_id, overrides:{row_key:{字段:值}}}` 复核 AI 字段 |
| `GET /api/tasks/export` | 导出任务备份 JSON |

### 2.3 模板 / 模型 / 设置 / 工具

`GET /api/templates`、`POST /api/templates/upload`、`GET /api/models`、`/api/models/save|add|activate|test`、`POST /api/ai/chat`、`POST /api/ai/clear`、`GET|POST /api/settings`、`GET /api/units?kw=`、`POST /api/tool/pdf-to-images|pdf-ocr|image-ocr`、`GET /files/classification.xlsx`。

### 2.4 关键数据结构（前端要吃的）

- `items[]`：`{name, spec, brand, unit, qty, value, cls, key, template_id, template_name, missing[], ai_fields[]}`
- `groups[]`：`{template_id, template_name, available, error, row_count, item_count, preview[], missing[], missing_text, columns[], rows[][], row_keys[], row_ai_fields[][]}`
- `missing[]` 是展示文本（`"原值缺失（3 项：…）"`），`missing_full` 是完整版（用于复制/通知）。
- 项目参数固定 7 个：`unit_kw`、`project_code`、`date(YYYY-MM-DD)`、`dept`、`use_dept`、`manager`、`user`、`location`。
- 生成结果是"每模板一张卡"，`generated[]` 的 `id` 直接对应 `/download/{id}`。

---

## 3. 与本工作台的匹配度

### 3.1 设计稿的三个空位 ↔ rk-system 的三块能力

| 设计稿（CORE 01） | rk-system 对应 | 落地形态 |
|---|---|---|
| **表单模板**（"模板作为这一页面主体出现"） | 17 张资产信息卡模板 + `template_registry` 路由 + 模板管理上传 | 模板列表/可用性、分类→模板路由提示、损坏模板提示与上传替换 |
| **字段与逻辑**（"字段、校验和条件逻辑进入预览区"） | `pipeline` 分类合并/费用平摊/捆绑、`validate.py` 校验、缺项清单、AI 字段复核 | 物品表、按模板分组的预览表、缺项面板、AI 字段复核弹窗 |
| **生成记录**（"每次生成的结果按时间留在列表里"） | `workbench.py` 任务 + `generated_files` + `/api/tasks/{id}` 恢复 | 左侧任务列 + 生成记录列表 + 重新下载 |

也就是说，**这不是"新加一个页面"，而是把 CORE 01 的占位内容换成真实功能**，设计语言不需要改。

### 3.2 技术差异（决定不能直接拷贝代码）

| 维度 | rk-system | 本工作台 | 影响 |
|---|---|---|---|
| 语言/框架 | Python 3.12 + 标准库 http.server | Java 21 + Spring Boot 3.5.16 | 只能进程间对接，不能直接调用 |
| 前端 | 内联 HTML/JS（`web.py` 内） | Vue 3 + TS + Vite | 页面需要重做，接口可复用 |
| 数据存储 | 本地 JSON（`out/`，单进程） | MySQL + MyBatis-Plus | 任务映射要落库，避免多实例抢同一份 JSON |
| 鉴权 | 无 | `AuthService` 已存在（当前拦截器未注册，接口默认开放） | BFF 层补鉴权与用户隔离 |
| 模型配置 | 根目录 `.env` 的 `RK_MODEL_CONFIG_JSON`（不提交；旧版 `out/model_config.json` 兼容） | `LlmSettings`（`application.yml`/设置页） | 两套 Key 需要明确归属，避免双份维护 |
| 文件 | 本机路径 + `/download/{id}` | 无文件服务 | BFF 负责流式转发与路径校验 |
| 并发 | 单进程 + 线程锁，重解析会阻塞 | 多线程 Web | 需要超时、排队或限流 |

### 3.3 可直接复用 vs 必须改造

**可直接复用（零改动）**：解析/分类/分组/合并/平摊/捆绑/填值/校验的全部业务逻辑；17 张模板；国标分类字典；AI 提示词；HTTP API 语义。

**必须改造（在 BFF/前端层）**：任务归属与鉴权；文件上传大小与类型限制；下载流；错误码归一；`/api/tasks` 全局列表按用户过滤；重接口超时（PDF/图片解析 240s 级别）；模型 Key 的归属；部署与环境变量。

**建议在 rk-system 侧小改（可选，非阻塞）**：把"用户/租户"作为可选字段放进任务（`owner`）；把 `/api/tasks` 支持 `owner` 过滤；把 `RK_OUT_DIR` 按实例拆分；补一个 `/healthz`。

---

## 4. 集成路径对比

| 方案 | 做法 | 成本 | 体验 | 风险 | 结论 |
|---|---|---|---|---|---|
| A. iframe 嵌入 | CORE 01 里放 `<iframe src="http://127.0.0.1:8765">` | 0.5–1 人日 | 风格割裂、导航/快捷键冲突、无鉴权、跨域 Cookie 麻烦 | 中 | 只适合当天的演示验证 |
| **B. 旁挂服务 + BFF + Vue 模块** | Python 服务本机运行，Spring 代理 `/api/form/**`，Vue 重做三栏 UI | 8–12 人日 | 与工作台一致，可联动任务时间轴 | 低–中 | **推荐起步** |
| C. 逻辑移植到 Java | 把 pipeline/archive/llm 重写为 Spring 服务（POI/PDFBox/RestClient） | 35–50 人日（含回归），且需长期跟进业务规则 | 最好（单栈、可多实例） | 高（解析/Excel 兼容回归） | 可行，但不要"一次性重写" |
| **D. 契约先行 + 双实现** | 先按本文契约接 Python；Java 按模块替换，`app.form.engine=python\|java` 灰度 | 12–16 人日起，后续按需追加 | 与 B/C 相同 | 低（每步用 Python 对拍） | **若确定单栈，推荐这条** |

推荐 B。演进路径保留：如果以后要去掉 Python，可以按 BFF 的接口契约在 Java 里逐步替换实现，前端无感。

---

## 5. 推荐架构

```text
┌─────────────────────────────┐
│ 浏览器（Vue 3 / Vite 5175）  │
│  CORE 01 · FormModule        │
└──────────────┬──────────────┘
               │ /api/form/**（同源，走现有 vite 代理）
┌──────────────▼──────────────┐        ┌──────────────────────────────┐
│ Spring Boot 8080（BFF）      │  HTTP  │ rk-system（Python 3.12）      │
│ 鉴权 / 用户隔离 / 任务映射    │───────▶│ 127.0.0.1:8765（仅本机）       │
│ 文件流 / 超时 / 错误归一      │◀───────│ 解析·分类·模板·生成·AI        │
│ MySQL：form_task / form_file │  文件  │ out/ 任务JSON、上传件、生成卡  │
└──────────────┬──────────────┘        └──────────────┬───────────────┘
               │                                       │
        MySQL 3307（既有）                    模型服务（OpenAI 兼容）
```

要点：

- **浏览器不直连 8765**：避免 CORS、避免把无鉴权端口暴露给局域网；所有调用走同源 `/api/form/**`。
- **同机部署优先**：Python 服务绑定 `127.0.0.1`；若必须分机，走内网 + 网关鉴权，并给 rk-system 加一个共享 token 头。
- **模型调用留在 Python 侧**：PDF/图片识别、AI 分类、AI 字段提取都在 Python 内完成，BFF 不中转图片，避免大 body 二次转发。
- **文件不落 Spring**：上传直接流式转给 Python（`/api/upload`），下载从 Python 流式回浏览器，Spring 只做透传与 `Content-Disposition`。

### 5.1 部署形态（Windows 主机 + Docker MySQL）

当前工程的启动方式是 `start-all.bat`：MySQL 跑在 Docker 容器 `rag-monitor-mysql`（3307），Spring（8080）与 Vite（5175）跑在 Windows 主机上。rk-system 有三种落地方式：

| 形态 | 做法 | 优点 | 代价 | 适用 |
|---|---|---|---|---|
| **A. 主机 venv（P0 默认）** | 建 `.venv`，`start-form.bat` 拉起 `python -m rk_system.web`，绑定 `127.0.0.1:8765` | 与现有 `start-all.bat` 一致；`.xls`/`.rar` 直接复用主机 Node/LibreOffice；改代码即时生效 | 依赖目标机装 Python 3.12；环境靠脚本保证 | 本机开发、单机交付 |
| B. Docker 镜像 | 基于 `python:3.12-slim`，挂载 `out/`、`data/`、`templates_fixed/` 卷，`-p 127.0.0.1:8765:8765` | 交付物单一、环境可复现 | 镜像内要装 LibreOffice/Node 才能转 `.xls`（镜像 ~1 GB）；卷权限与中文文件名要测 | 多机交付、后续上服务器 |
| C. PyInstaller 单文件 | 打包 exe，`data/`、`templates/` 外置 | 目标机零依赖 | PyMuPDF/openpyxl 打包体积大；升级要重新打包；路径需相对 exe 解析 | 客户现场不能装环境 |

**建议**：P0/P1 用 A（最快打通，也不影响后面换形态，因为 BFF 只认 HTTP 接口）；确认交付机器后再决定 B 或 C。三种形态对 Spring 侧完全透明，切换只改 `app.form.base-url`。

---

## 6. 后端 BFF 设计（Spring Boot）

### 6.1 包结构

```text
com.ragmonitor.form
  FormController            # /api/form/** 入口
  FormGateway               # 对 Python 的 HTTP 客户端（JDK HttpClient 或 RestClient）
  FormTaskService           # 任务映射、用户归属、状态
  FormFileService           # 上传透传、下载流、路径/大小校验
  dto/                      # FormTask, FormParams, ParseResult, PreviewGroup, GeneratedCard ...
  config/FormProperties      # app.form.base-url / enabled / timeout / max-upload-size
```

### 6.2 BFF 接口清单（前端只认这一套）

| BFF 接口 | 转发到 rk-system | 备注 |
|---|---|---|
| `POST /api/form/tasks` | `POST /api/tasks/new` | 建映射行 |
| `GET /api/form/tasks?status=&kw=` | `GET /api/tasks` | 按当前用户过滤 |
| `GET /api/form/tasks/{id}` | `GET /api/tasks/{rkId}` | 恢复预览/聊天/生成结果 |
| `DELETE /api/form/tasks/{id}` | `POST /api/tasks/delete` | 同步删映射与文件记录 |
| `POST /api/form/tasks/{id}/params` | `POST /api/tasks/params` | 7 参数 |
| `POST /api/form/upload` | `POST /api/upload` | multipart 透传，限 50 MB |
| `POST /api/form/parse` | `POST /api/parse` | 超时 180 s |
| `POST /api/form/preview` | `POST /api/preview` | 超时 120 s |
| `POST /api/form/generate` | `POST /api/generate` | 超时 300 s |
| `GET /api/form/download/{id}` | `GET /download/{id}` | 流式，文件名 RFC 5987 |
| `POST /api/form/items/override` | `/api/tasks/item_override` | 分类/模板修正 |
| `POST /api/form/fields/override` | `/api/tasks/field_override` | AI 字段复核 |
| `GET /api/form/templates` | `/api/templates` | 模板可用性 |
| `POST /api/form/templates/{id}/upload` | `/api/templates/upload` | 替换损坏模板 |
| `GET/POST /api/form/settings` | `/api/settings` | 界面设置同步 |
| `GET/POST /api/form/models` | `/api/models*` | Key 不出后端 |
| `POST /api/form/ai/chat` | `/api/ai/chat` | 参数助手/分析 |
| `GET /api/form/units?kw=` | `/api/units` | 历史单位候选 |

### 6.3 数据库（新增 2 张表，不动既有表）

```sql
form_task(
  id bigint pk auto,
  rk_task_id varchar(32) unique,   -- Python 侧 tasks id
  title varchar(120),
  status varchar(20),              -- new/parsed/generated
  owner varchar(64),               -- 当前无登录时填 'local'
  params_json text,
  item_count int, missing_count int, generated_count int,
  created_at datetime, updated_at datetime
)
form_file(
  id bigint pk auto,
  task_id bigint,
  kind varchar(12),                -- upload / generated
  rk_file_id varchar(32),          -- /download/{id}
  name varchar(255), size bigint, path varchar(512),
  created_at datetime
)
```

### 6.4 转发实现要点

- HTTP 客户端：JDK 21 `HttpClient`（项目里 `LlmClient` 已是这个风格），或 Spring `RestClient`；连接超时 5 s，读超时按接口分级。
- multipart：用 `MultipartFile.getResource()` 作为 body，保留原文件名；不落盘。
- 下载：`HttpResponse.BodyHandlers.ofInputStream()` → `StreamingResponseBody`，`Content-Disposition: attachment; filename*=UTF-8''…`。
- 错误归一：Python 的 `{"error": ...}` 转成 `{ok:false, error, code}`；连接失败 → 503 `表单服务未启动`。
- 路径安全：只接受 BFF 自己产生的 `path`（不把前端字符串直接透传），下载 id 白名单校验。
- 开关：`app.form.enabled=false` 时 CORE 01 继续显示占位（平滑回退）。

### 6.5 鉴权与隔离

- 现状：`WebConfig` 注释说明登录拦截已取消，`/api/**` 默认开放；`AuthService` 仍可用（Bearer / `X-Admin-Token`）。
- **已确认**：rk-system 是本地工具，没有登录/用户体系，任务列表全局；鉴权与归属隔离由工作台/BFF 负责。
- 落地口径：`owner = 登录用户名，未登录 = local`；`form_task` 额外预留 `tenant varchar(64)` 空列，P0 不启用。
- 所有带 `task_id` 的接口必须先校验 `form_task.owner`，不匹配一律 404（不返回 403，避免探测）。
- 若以后恢复全局登录拦截，前端无需改动；若做多租户，只需把 `owner` 换成 `tenant:user` 复合键。

---

## 7. 前端模块设计（Vue）

### 7.1 接入点（改动很小）

| 文件 | 现状 | 改动 |
|---|---|---|
| `src/components/workbench/types.ts` | `form` 项 `pending: true` | 去掉 `pending`（或按 `app.form.enabled` 动态） |
| `src/views/WorkbenchView.vue` | `active==='form'` 落到通用占位页；core-card 01 静态 | 增加 `<FormModule v-else-if="active==='form'" />`；core-card 01 变可点击 |
| `src/router/index.ts` | 只有 `/workbench` | 可选：`/workbench?menu=form` 深链（已有 `menu` query 解析，扩展即可） |

### 7.2 组件树

```text
components/workbench/form/
  FormModule.vue          # hero（CORE 01 · 已接入）+ 三栏骨架 + 顶部状态
  FormTaskList.vue        # 左：任务搜索/状态筛选/新建/右键删除/重命名
  FormFlow.vue            # 中：步骤条 ①上传 ②参数 ③预览 ④生成
  FormUpload.vue          # 拖拽/选择、解析遮罩、文件解析情况
  FormParams.vue          # 7 个参数、AI帮我填、自动保存、过期提示
  FormItems.vue           # 物品表：合并后行、修正分类/模板
  FormPreview.vue         # 按模板分组的最终行、缺项、AI 字段高亮/复核
  FormGenerate.vue        # 每模板一张卡、单独下载、校验摘要
  FormAssistant.vue       # 右：模型状态、聊天、附带上下文、清空
  FormTemplates.vue       # 模板管理（可用性/上传替换）
```

样式复用 `src/assets/monitor.css` / `design.css` 的 `glass`、`panel`、`mon-btn` 等类；三栏在窄屏折叠为纵向（与 MonitorModule 的响应式策略一致）。

### 7.3 数据层

- `src/api/form.ts`：与 `aiReply.ts` 同风格，支持 `mock | live` 两种模式（mock 用仓库里已有示例数据，便于无 Python 环境时演示）。
- `src/api/formTypes.ts`：`FormTask / FormParams / ParseResult / PreviewGroup / GeneratedCard`，字段与 §2.4 一一对应。
- 状态：优先组件内 `ref` + `provide/inject`；不引入 Pinia（现有项目只在 `stores/auth.ts` 用了极简 store）。

### 7.4 与任务时间轴的联动（设计稿已预留）

生成成功后，BFF 返回 `generated[]`；前端可调既有任务接口创建一条"来自表单"的任务（`tag: '表单'`），在设计稿的"来源标签"里回跳 `/workbench?menu=form&task=xxx`。这一步放在 P4，不阻塞主流程。

---

## 8. 分阶段实施计划

| 阶段 | 内容 | 产出 | 估算 |
|---|---|---|---|
| P0 环境打通 | 本机 venv 跑起 rk-system（`start-form.bat`）；Spring 加 `FormGateway` + `/api/form/health` + 单实例限流；验证 upload/parse 透传 | 一条命令起两个服务，BFF 能拿到 `groups` | 0.5–1 人日 |
| P1 只读流程 | 前端 `FormModule` 骨架 + 任务列 + 上传 + 解析结果（物品表/分组/缺项只读） | 可在工作台里看到真实解析结果 | 2–3 人日 |
| P2 参数与预览 | 7 参数、自动保存、`/api/preview` 分组表、物品修正、AI 字段复核 | 预览与人工修正闭环 | 3–4 人日 |
| P3 生成与下载 | `/api/generate`、每卡下载、校验摘要、任务恢复 | 端到端可用 | 1.5–2 人日 |
| P4 助手与打磨 | AI 聊天/参数提取、模板管理、设置、任务时间轴联动、空态/错误态、mock 模式 | 可交付版本 | 3–4 人日 |
| 联调回归 | 真实清单（xlsx/zip/pdf）、多模板、费用平摊、捆绑、坏模板 | 验收记录 | 2 人日 |

合计约 **12–16 人日**（前端 6–8、后端 3–4、联调 2–3），不含业务方补充模板与字典的时间。

> 若决定 Java 全栈重写：P0–P1 仍按本表先接 Python（保证业务能先用），重写按 §10.6 并行推进、逐模块替换，前端与接口不变。

---

## 9. 风险与待决策

### 9.1 已知风险与处置状态

| # | 风险 | 状态 / 结论 | 处置 |
|---|---|---|---|
| 1 | 3 张模板损坏（土地 `1_`、土地使用权 `6_1`、文物 `12_`） | **已确认**：程序标记不可用并跳过对应卡片，无需改代码 | 业务方给可用 xlsx → 「模板管理」上传 → 写入 `templates_fixed/` 立即生效 |
| 2 | 单进程 JSON + 进程内锁，不支持多实例共享运行目录 | **已确认**：只支持单进程内线程并发 | P0 单实例；BFF 限流（同时 1–2 个解析）+ 超时兜底；多实例/高并发以后再说 |
| 3 | 无鉴权、只监听本机，任务列表全局 | **已确认**：鉴权与任务归属由工作台/BFF 负责 | 只绑 `127.0.0.1`；BFF 按 `owner` 过滤并校验归属；分机部署加网关 |
| 4 | Python 运行时只有源码，无 exe/镜像 | **已确认**：3.12 + `requirements.txt` 可跑；形态待定 | 见 §5.1，P0 用主机 venv，交付形态后定 |
| 5 | 单位/分类/名称映射需对接入单位的合规字典 | 公开版本已移除内部历史字典 | 用 `RK_*` 环境变量或文件提供自己的字典；导入前先小样本验证 |
| 6 | 模型 Key 可能两套（工作台配置 / rk `model_config.json`） | 待定（见 §9.3 建议） | 由 rk 侧持有 Key，BFF 不读不传；工作台设置页只做状态展示 |
| 7 | 明文密钥 | **已确认**：属本工作台 Spring 工程，**不在 rk-system 仓库**；rk-system 未提交 Key，只在被忽略的本机 `.env`（兼容 `out/model_config.json`） | 本工程 `application.yml` 的 DeepSeek Key / 企业微信 webhook 挪到环境变量或密钥管理，删掉默认值 |
| 8 | `.xls`/`.rar` 依赖外部工具 | 已知限制 | 前端提示"请另存为 xlsx/zip"；`RK_NODE`/`RK_DOC_CLI` 显式配置 |
| 9 | 费用平摊/捆绑规则是业务约定 | 已知 | 预览页展示 `fee_rows`/`bundles`，生成前人工过目 |
| 10 | 数据合规（清单含供应商/价格，PDF/图片走云端模型） | 已知 | 默认本地模型；云端必须显式勾选 `allow_cloud`，页面提示"内容会发送到模型" |
| 11 | 运行期缓存可能包含业务数据 | 已知 | 公开版本已忽略 `ai_class_map.json`、`ai_field_map.json` 等运行期文件；不要提交真实客户数据 |

### 9.2 已确认的决策（2026-12-18）

1. **坏模板**不改代码，靠「模板管理」替换，缺失期间跳过对应卡片。
2. **并发**只做单实例 + BFF 限流；数据库/对象存储留到高并发版本。
3. **运行时**由接入方决定容器或 exe；当前仓库只提供源码。
4. **字典**必须按接入单位替换；公开版本仅保留脱敏示例数据。
5. **鉴权/隔离**由工作台/BFF 承担，rk-system 保持本地工具定位。
6. **密钥**问题归属本工作台工程，不进 rk-system 仓库。

### 9.3 我方建议默认（如无异议，按此执行）

| 项 | 建议 | 理由 / 回退成本 |
|---|---|---|
| 范围 | CORE 01 先做成**「入库信息卡」专用**，接口统一 `/api/form/**`，DTO 保留通用层（`FormTemplate`/`FormGroup`） | 专用能最快跑通；以后泛化只加适配层，前端组件可复用 |
| 模型归属 | rk-system 自己持有模型配置（它在 Python 内直接调模型、需要视觉能力）；工作台设置页只显示"表单服务模型：已配置/未配置" | BFF 中转图片成本高；Key 留在 Python 本机文件，泄露面更小；两处配置由运维一次性对齐 |
| 生成物去向 | MVP 只做**下载 + `form_task`/`form_file` 留痕**；任务时间轴联动放 P4 | 先保证业务闭环；时间轴联动依赖现有任务接口，改动可控 |
| 隔离粒度 | **按用户**（`owner`），预留 `tenant` 列 | 当前是单管理员场景，按用户足够；多租户时加列即可，不用改表结构 |
| 运行时 | P0 主机 venv；交付时优先 Docker，其次 PyInstaller | 与现有 `start-all.bat` 的"主机进程 + Docker MySQL"一致；BFF 只认 HTTP，换形态零改动 |

### 9.4 仍需确认（不阻塞 P0）

1. **交付目标机**：就是当前这台 Windows（已有 OctopDocker），还是要部署到别的机器/服务器？——决定 §5.1 选 B 还是 C。
2. **客户字典**：本次是否已有客户自己的单位/项目代码/部门/分类映射文件？没有的话 P1 只能跑通用分类。
3. **坏模板**：业务方交付 xlsx 的时间点，决定联调回归里三类卡片能否验收。

---

## 10. Java 全栈重写评估（2026-12-18）

**结论：方案可行，但不建议"一次性重写"。** 三处要改、四块要补、两个高风险点、一道回归闸门；若确定要单栈，走 §10.6 的分模块替换。

### 10.1 逐项评估

| 你的选型 | 判断 | 修正 / 补充 |
|---|---|---|
| Spring Boot 3.x + MVC | 可行 | 与现有工程一致 |
| Spring Security | **暂不建议** | 现工程用 `AuthService` + 拦截器，且 `WebConfig` 已主动取消拦截；引入 Security 要重做登录/token 过滤和 `permitAll` 清单，收益低、回归面大。若确实要，做最小 `SecurityFilterChain` 只保护 `/api/form/**`（约 2–3 人日） |
| JDK 17 或 21 | 用 **21** | 工程已是 21，不要为兼容降到 17 |
| MySQL/PostgreSQL | 只 **MySQL** | 既有 3307 实例；同时上 PG 没有收益 |
| MyBatis-Plus 或 JPA | 用 **MyBatis-Plus** | 工程已在用；双 ORM 只会增加维护成本 |
| 所有任务表带 `tenant_id`/`owner_id` | 对 | 与 §6.3 一致，`tenant_id` 先留空 |
| POI `XSSFWorkbook` 填模板 | 对 | 不要用 `SXSSF`（流式写会丢模板样式）。模板里的数据校验、打印区域、定义名称、合并区要逐项回归；WPS 另存的 xlsx 要测。`.xls` 输入 POI 可直接读（HSSF），比 Python 版依赖 LibreOffice 转换更省 |
| 不用 EasyExcel 做模板填充 | 认同 | EasyExcel 适合"从零导出"，不适合"原样回填" |
| PDFBox 提取/渲染 | 可行，但有坑 | ① 中文 CID 字体的文字提取质量可能不如 PyMuPDF → 保留"文字层优先、失败转渲染图给视觉模型"的双通道；② 旋转要读 `page.getRotation()`（PyMuPDF 自动处理）；③ 渲染 150–200 dpi 后长边缩到约 1600px、JPEG q≈82，与 Python 对齐；④ `table_parse.py`（23 KB）的表格还原是**移植风险最高**的一块 |
| RestClient/WebClient | 可行 | 现有 `LlmClient`（20 s / 300 tokens）不能复用，视觉要 240 s / 6000 tokens；WebClient 默认 256 KB 内存上限必须调大（图片 base64 会超）；不要依赖 `response_format=json_object`（各家兼容不一），要复刻 Python 的"剥 ```` ```json ```` + 取首个 `{`/`[` 解析"容错；重试只对 429/5xx 指数退避；并发用 `Semaphore` 限 2–3 路；保留 `allow_cloud` 隐私闸门 |
| MinIO 或本地/共享存储 | 可行 | P0 本地目录 + 路径白名单（对齐 rk 的"path 必须在运行目录下"）；MinIO 留给多实例。DB 只存元数据 ✓；Spring multipart 默认 1 MB/10 MB 必须调大 |
| 异步：DB 任务表 + 线程池 | 对 | 补状态机（queued/running/succeeded/failed/cancelled）、按文件 hash 幂等复用、取消与超时、进度查询（轮询或 SSE）、单实例信号量；不要纯内存队列（重启即丢） |
| 企微 webhook 走环境变量/密钥管理 | 对 | 与 §9.1 #7 一致 |

### 10.2 方案里没列、但必须补的四块

1. **表头识别与清洗**（`parse_input.py`，18 KB）：同义词、两级表头、跳过合计/说明行、合并单元格表头、日期与金额清洗——规则型代码，回归最容易被忽略。
2. **分类知识库 + AI 候选**：名称/分节映射导入、国标末级候选构造（读国标 xlsx 的叶子标记）、AI 结果缓存落库（现在是 `ai_class_map.json`/`ai_field_map.json`，落库后要带版本，避免多实例写坏）。
3. **业务规则**：合并键（名称/规格/单位/单价）、费用平摊（`Decimal` 四舍五入、余数补给最大项）、设备+软件捆绑（去空白最长公共子串 ≥ 4、一对一优先）、每模板默认值表、折旧年限。
4. **模板动态列与缺项文案**：模板列/必填列运行时读取（README 说"红色必填列由程序动态读取"，POI 要用字体颜色判定复刻）、17 张登记与路由、损坏模板识别与跳过、缺项三段文案（展示/完整/可复制）与企业微信消息格式。

另需补：`zip/rar` 归档解析、多文件合并、解析缓存、任务/聊天/覆盖项/生成件持久化与恢复。

### 10.3 两个高风险点

- **Excel 模板保真**：POI 写回后可能丢失或改写模板特性（数据校验、条件格式、打印设置、定义名称）；3 张已损坏模板 POI 同样可能打不开。验收必须做"逐单元格 + 样式 + 合并区"对比，而不只是"能打开"。
- **PDF 文本/表格还原**：PDFBox 与 PyMuPDF 在 CJK 字体、旋转页、跨页表格上的输出不一致；这块决定 PDF 清单的识别质量，建议先用真实样本做 5–10 份对比，再决定是否照搬 Python 的表格还原策略。

### 10.4 工作量拆分（含回归）

| 模块 | 人日 |
|---|---|
| 模板登记 / 填值 / 校验（17 张 + 动态列） | 4–6 |
| 表格解析与清洗（xlsx/csv、表头、同义词） | 6–8 |
| 业务规则（合并/平摊/捆绑/默认值/缺项） | 5–7 |
| AI（分类、字段提取、视觉识别、重试/限流） | 4–6 |
| 归档与 PDF（zip/rar、PDFBox、表格还原） | 6–9 |
| 任务/存储/异步/下载 | 3–4 |
| 金标准回归对拍 | 6–10 |
| **合计** | **35–50** |

对照：旁挂 Python 起步 12–16 人日。重写的长期收益是单栈、可多实例、无 Python 环境、鉴权统一；代价是这 20–30 人日的差额和"双份规则要同步"的过渡期。

### 10.5 若坚持 Java：先做三处修正

1. **JDK 21**（不是 17）。
2. **MySQL + MyBatis-Plus**（不引 PG/JPA）。
3. **不引 Spring Security**，沿用 `AuthService` token，在 BFF 层解析 `owner` 并做归属校验；确需 Security 时只保护 `/api/form/**`。

### 10.6 推荐路径：契约先行 + 双实现对拍

```text
① 冻结契约（本文 §6）            —— 前端与两个实现都只认 /api/form/**
② 建"金标准语料"：10–20 份真实清单 + Python 输出（groups/rows/missing/生成的 xlsx 单元格）
③ 纵向切片：设备模板 + xlsx + 无 AI 先跑通（POI + 解析 + 规则 + 缺项）
④ 按模块替换：模板/填值 → 解析 → 规则 → AI → 归档/PDF；每步与 Python 对拍
⑤ app.form.engine=python|java 灰度，前端零改动
```

这样即使重写周期拉长，业务也能先用 Python 旁挂上线；重写完成一个模块就切一个模块，风险可控。

> 另有一个前置条件：业务方还要补 3 张模板。模板格式一旦变动，重写实现要跟着返工，所以**先把 17 张模板 + 客户字典冻结成"资产包"**，再开始重写。

---

## 11. 附：rk-system 关键约定速查

- 启动：`python -m rk_system.web`；`PYTHONIOENCODING=utf-8`；环境变量见 README 表格。
- 目录：`RK_OUT_DIR`（任务/上传/生成/Key/设置/缓存）、`RK_DATA_DIR`（字典）、`RK_TEMPLATE_DIR`、`RK_GB_CODE_FILE`、`RK_WEBHOOK`。
- 模板优先级：`templates_fixed/` > `templates/`；模板列与必填列运行时从 xlsx 读取，不写死。
- 分类路由：`A0203*`→车辆；`A01`（非 `A0103`）→房屋；`A0103*`→土地；`A02` 其余/`A05`→设备及家具；`A03`→文物；`A04/A06/A07`→其他固定资产；`A08`（非 `A08040101`）→无形资产；`A08040101`→土地使用权；`A09`→长期投资；`A10`→受托代理；文本含"公共基础设施/政府储备物资/保障性住房/PPP"按关键词。
- 合并规则：名称/规格/单位/单价一致 → 合并数量与原值；费用行（安装调试/质保/运费…）按原值比例平摊并写备注；设备+软件（含"系统/软件/平台/客户端/APP/小程序/v数字"且去空白最长公共子串 ≥ 4）合并为"设备（含…）"。
- 预览 `row_keys` = `items[].key`，用于 `item_override` / `field_override` 定位。
- 生成后 `generated[].id` 即 `/download/{id}`；多卡时不做打包。
