# RAG 监测前端 · 液态玻璃工作台

Vue 3 + TypeScript + Vite。页面包含任务管理工作台，以及基于设计稿实现的
**自动表单生成（入库信息卡自动回填）**与 **AI 自动回复监测** 两个模块。

## 启动

```bash
npm install
npm run dev
```

打开 <http://127.0.0.1:5175/> 会先看到开屏页（晨光湖景背景 + 缓慢流动的光束、
水波焦散与浮尘光斑，标题随机轮播人民日报金句）。点中间的「进入工作台」或右上角
「直接进入工作台」即可进入 <http://127.0.0.1:5175/#/workbench>，无需登录。
在左侧点击「AI 自动回复监测」，或点击任务页底部的 02 号核心功能卡进入模块。

自动表单生成：左侧「自动表单生成」或任务页 01 号核心功能卡，也可以直接打开
<http://127.0.0.1:5175/#/workbench?menu=form>。

## 任务管理

- **快速添加**：输入「明天下午 3 点和设计确认字段」「周五 10:00 评审 45 分钟」
  这类自然语言，自动识别今天 / 明天 / 后天 / 周几、上午 / 下午 / 晚上、分钟与时长；
  输入时会在提示行实时显示解析结果。没有识别到时间的内容进入「待安排」收件箱。
- **今日日程**：只显示当天的任务，按时间排序；「今天 / 明天 / 本周」会作为
  未写日期任务的默认日期。点击圆点完成，悬停行可编辑、移回待安排或删除。
- **今日概览**：完成率、已完成 / 已安排 / 待安排数量，以及下一项。
- **待安排**：可直接记下想法（快捷键 `I`），支持拖到今日日程、点「排期」按
  下一个空闲时段安排、编辑和删除。
- **快捷键**：`N` 聚焦快速添加，`I` 打开待安排输入，`Esc` 关闭弹层 / 输入。
- **本机保存**：任务写入浏览器 `localStorage` 的 `rag-workbench-tasks-v1`，
  刷新、重新打开页面后仍在；不会访问后端。

## 自动表单生成模块

把「入库信息卡自动回填工作台」（`backend-python` FastAPI 服务）接入到工作台
的功能位，并换成工作台的液体玻璃 / 浅色主题设计。交互保持原业务流程：

- **生成工作台**：对话 / 任务列表、资料上传、解析结果与模板分组、缺项清单、项目参数、
  人工修正物品分类、生成前信息卡预览、AI 提取字段复核、生成结果逐张下载
  （点「下载」会弹出系统「另存为」对话框选择保存路径，写法与原版一致：先
  `showSaveFilePicker` 选位置、再取文件写入；浏览器不支持时回退默认下载）
- **AI 助手**：分析当前任务、起草缺项通知、让模型从对话中提取项目参数、
  附带当前任务上下文、可清空本对话聊天
- **模板 / 模型**：17 张模板状态与路由、上传替换模板、OpenAI 兼容模型方案、
  连接测试、通用预览行数设置
- **PDF / 图片工具**：PDF 转 PNG 压缩包、PDF 识别文字、多图识别、复制 / 导出 TXT

工作台首页与左侧菜单的「待接入」状态已移除，其他页面和模块未改动。

### 数据模式与后端接口

默认连接 `backend-python` 的 FastAPI 服务，开发环境由 Vite 代理
`/form-api` → `http://127.0.0.1:8000`。需要离线预览界面时，在 `.env.local`
中使用内置演示数据：

```dotenv
VITE_FORM_FILL_MODE=mock
```

代理目标默认写在 `vite.config.ts`，本地联调时可以用环境变量改到其他实例：

```powershell
$env:VITE_FORM_FILL_PROXY_TARGET = 'http://127.0.0.1:8000'
npm run dev
```

也可以跳过代理，直接指定接口地址（后端已开启 CORS）：

```dotenv
VITE_FORM_FILL_BASE_URL=http://127.0.0.1:8000
```

生产环境建议把 `/form-api` 同源反代到 FastAPI，避免浏览器跨域和端口暴露。

接口与字段映射集中在：

- `src/api/formFillTypes.ts` — 页面依赖的数据契约（任务、解析、预览、生成、模型、设置、工具）
- `src/api/formFill.ts` — mock / live adapter、上传与下载、错误转换

后端需要提供的接口（与 `backend-python/INTEGRATION.md` 一致）：

| 能力 | 接口 |
|---|---|
| 健康检查 | `GET /api/health` |
| 上传 / 解析 / 预览 / 生成 | `POST /api/upload`、`/api/parse`、`/api/preview`、`/api/generate` |
| 任务管理 | `GET /api/tasks`、`/api/tasks/{id}`，`POST /api/tasks/new`、`rename`、`delete`、`params` |
| 人工修正 | `POST /api/tasks/item_override`、`/api/tasks/field_override` |
| 模板 / 模型 | `GET /api/templates`、`POST /api/templates/upload`；`GET /api/models`、`POST /api/models/save`、`add`、`activate`、`test` |
| AI 助手 | `POST /api/ai/chat`、`/api/ai/clear` |
| 设置 / 单位候选 | `GET/POST /api/settings`、`GET /api/units?kw=...` |
| 工具 / 文件 | `POST /api/tool/pdf-to-images`、`pdf-ocr`、`image-ocr`；`GET /download/{id}`、`/files/classification.xlsx` |

启动 backend-python（默认 8000）：

```powershell
cd backend-python
.\start.bat
# 或：python -m uvicorn app.main:app --host 127.0.0.1 --port 8000
# 接口文档：http://127.0.0.1:8000/docs
```

## AI 自动回复模块

- 监测主页：4 个指标、消息监控、4 个功能入口
- 问答测试：试运行提问、命中来源、企业微信回复预览、近 7 天未命中
- 知识条目：搜索、分类 / 状态筛选、分页、新增 / 编辑 / 删除、CSV / JSON 导出
- 知识补充：问法、标准回答、预览、相似知识、冲突检查、入库
- 待处理：工单筛选、详情、相近知识引用、AI 建议草稿、关闭 / 沉淀知识
- 统计 / 设置：运行指标、模型与 webhook 设置、测试推送、重建索引

## 后端接入

模块默认使用 `src/api/aiReply.ts` 中的演示数据，可以直接预览和操作。
需要接真实服务时，在 `.env.local` 中设置：

```dotenv
VITE_AI_REPLY_MODE=live
```

接口路径、字段映射和 mock / live 切换都集中在：

- `src/api/aiReply.ts` — 接口函数、live adapter、mock 数据
- `src/api/aiReplyTypes.ts` — 页面依赖的数据契约

文件顶部列出了后端需要提供的完整接口清单。页面组件不直接调用 axios，
只调用这层 API，后续字段调整不需要改页面。
