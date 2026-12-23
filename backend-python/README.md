# 入库信息卡自动回填后端（backend-python）

面向学校资产入库场景的 **FastAPI 后端服务**：接收采购清单、压缩包、PDF 或图片，自动识别入库物品与资产分类，按资产分类路由到对应的资产信息卡模板，生成 Excel 信息卡并校验/列出缺项；同时提供任务（对话）管理、人工修正、模型配置、单位台账候选和 PDF/图片工具接口。

前端在 `../frontend`（Vue 3 + Vite），通过 `/form-api` 代理调用本服务；本仓库**只提供 HTTP API，不再内置页面**。

> 仓库内的单位/项目候选字典已脱敏为示例数据，仅用于演示。请不要提交真实单位的运行数据、人员信息或模型 API Key。

## 目录结构

```text
backend-python/
  app/                    FastAPI 接口层
    main.py               应用入口（CORS、异常处理、路由注册）
    core.py               共享状态与业务适配（上传、任务序列化、AI 回复解析）
    http.py               请求读取（JSON / 表单 / multipart）
    routers/
      cards.py            /api/upload、/api/parse、/api/preview、/api/generate
      tasks.py            任务列表/加载/新建/改名/删除/参数/人工修正、/api/health
      resources.py        模板、模型、设置、单位候选、资产分类清单下载
      ai.py               /api/ai/chat、/api/ai/clear
      tools.py            PDF 转图片、PDF 识别、图片识别
      files.py            /download/{id}
  rk_system/              业务引擎（不含 HTTP）
    pipeline.py           分类、多模板分组、行生成、缺项、费用平摊、捆绑规则
    parse_input.py        表格解析（表头/同义词/两级表头/分类）
    archive.py            压缩包/多格式解析与磁盘解析缓存
    llm.py                OpenAI 兼容模型调用（视觉识别、分类、聊天、AI 字段）
    template_registry.py  17 张模板登记、分类→模板路由、模板安装
    templates.py          模板列/必填/枚举、国标分类字典
    fill.py, validate.py  复制模板填值、生成后校验
    workbench.py          任务/对话 JSON 存储
    config.py             路径/默认值（支持 RK_* 环境变量）
    pdf_tools.py          PDF → PNG zip
    convert.py            .xls → .xlsx 适配（LibreOffice Kit）
    notify.py             企业微信 webhook
    data/                 分类/单位字典、国标分类源表
    templates/            17 张模板（3 张损坏，见下）
    templates_fixed/      已修复模板优先目录
    docs/                 业务/字段/模板说明与文档
  tests/                  接口冒烟测试与测试样本
  run.py                  开发启动脚本
  start.bat               Windows 一键启动
  requirements.txt
  INTEGRATION.md          接口对接说明
```

## 快速开始（Windows / Python 3.12）

```powershell
cd backend-python
python -m venv .venv
.\.venv\Scripts\Activate.ps1
python -m pip install -r requirements.txt

$env:PYTHONIOENCODING = 'utf-8'
python run.py                 # 等价于 uvicorn app.main:app --host 127.0.0.1 --port 8000
```

- 服务地址：<http://127.0.0.1:8000/>
- 健康检查：<http://127.0.0.1:8000/api/health>
- 交互式接口文档：<http://127.0.0.1:8000/docs>（OpenAPI：`/openapi.json`）

也可以直接：

```bash
uvicorn app.main:app --host 127.0.0.1 --port 8000
```

模型方案与 API Key 由项目根目录 `.env` 的 `RK_MODEL_CONFIG_JSON` 提供，也可在页面「模型设置」里修改并写回该 `.env`。不配置模型也可以本地解析 Excel 并生成设备模板卡，但 PDF/图片识别、AI 分类补判、AI 助手需要模型。

## 接口

完整字段说明见 [INTEGRATION.md](INTEGRATION.md)。典型流程：

1. `POST /api/upload`（multipart `file`）→ `{path, name, size}`；
2. `POST /api/parse`（表单含 `path`，可选 `sheet`/`task_id`/项目参数）→ 物品、模板分组、缺项、`task_id`；
3. `POST /api/preview`（字段同上）→ 每张模板的最终信息卡行（只读，不写文件）；
4. `POST /api/generate`（字段同上）→ 生成 Excel，返回 `generated[]`，下载走 `GET /download/{id}`。

所有错误统一返回 `{"error": "..."}` 与非 2xx 状态码。

## 配置项（环境变量）

启动时会自动读取项目根目录的 `.env`（已经存在的系统环境变量优先）。不设置时使用仓库内的默认路径：

| 环境变量 | 默认值 | 说明 |
|---|---|---|
| `RK_PORT` | `8000` | 端口（`run.py` / `start.bat` 使用；直接 uvicorn 时以 `--port` 为准） |
| `RK_OUT_DIR` | `rk_system/out` | 运行时数据：任务/聊天记录、上传文件、生成卡、设置、缓存。**必须排除出版本控制** |
| `RK_MODEL_CONFIG_JSON` | 空 | 模型方案 JSON（含 API Key）；页面保存模型设置会写回根目录 `.env`。为空时兼容读取 `out/model_config.json` 或默认方案 |
| `RK_DATA_DIR` | `rk_system/data` | 知识字典目录（分类/单位） |
| `RK_TEMPLATE_DIR` | `rk_system/templates` | 资产信息卡模板目录 |
| `RK_GB_CODE_FILE` | `rk_system/data/固定资产等资产基础分类与代码（国标2022版).xlsx` | 国标资产分类源表 |
| `RK_UNIT_PROJECT_CODES` | `rk_system/data/unit_project_codes.json` | 单位→历史项目代码候选 |
| `RK_UNIT_DEPARTMENTS` | `rk_system/data/unit_departments.json` | 单位→历史部门/管理人候选 |
| `RK_UNIT_ALIASES` | `rk_system/data/unit_aliases.json` | 单位别名（如园区简称→台账单位） |
| `RK_WEBHOOK` | 空 | 企业微信群机器人 webhook；不设置则不推送缺项提醒 |
| `RK_NODE`、`RK_DOC_CLI` | 自动探测 | `.xls` 转 `.xlsx` 的 Node 与 LibreOffice Kit CLI（可选） |

多个实例不要共用同一个 `RK_OUT_DIR`（任务存储是本地 JSON，只适合单进程）。

## 测试

```powershell
# 生成测试样本（tests/fixtures/厨房设备采购清单.xlsx）
python tests/make_sample.py
# 后端已启动的情况下跑完整流程
python tests/smoke_test.py
```

冒烟测试覆盖：健康检查、上传、解析、预览、生成、下载、任务列表/恢复、重命名、模板清单、单位候选。

## 数据与模板

- **模板 17 张**（`rk_system/templates/`）：模板主表头、红色必填列由程序动态读取。`rk_system/templates_fixed/` 优先于 `templates/` 被使用（已放入修复后的 `7_交通公共基础设施资产信息卡.xlsx`）。
- 目前 `1_土地`、`6_1土地使用权`、`12_文物` 三个源模板文件损坏，接口会在 `/api/templates` 标记 `available=false` 并给出原因，不影响其他模板生成；可在前端「模板 / 模型」上传对应版本的 xlsx 覆盖，或直接把文件放进 `rk_system/templates_fixed/`。
- **字典与示例数据**：公开版本不包含原使用单位的历史名称字典 / 分类字典，`unit_*` 仅保留脱敏后的演示条目。接入真实单位时请用 `RK_*` 环境变量指向自己的数据字典，不要提交真实人员姓名、项目编码或单位内部数据。`ai_class_map.json` 是运行时生成的文件，已忽略。

## 已知限制

- 3 张模板文件损坏（见上），需要用户补充/上传。
- `.7z` 暂不支持；`.rar` 读取依赖 Windows `tar.exe`（或系统带 libarchive 的 tar）；`.xls` 转换依赖 Node + DSH 自带 LibreOffice Kit。
- PDF 页面/图片识别、分类补判等依赖已配置的视觉模型；模型结果需要人工复核。
- 任务/对话存储为本地 JSON，单进程使用。
- 服务只监听 `127.0.0.1`，没有登录/权限体系；不要直接暴露到公网，需要时放在带鉴权的反向代理之后。
