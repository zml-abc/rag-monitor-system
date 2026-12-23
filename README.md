# RAG 监测后台 + 入库信息卡自动回填

一个前后端分离的工作台，包含两个后端：

- **自动表单生成（入库信息卡自动回填）**：`backend-python/`，FastAPI + Python 业务引擎，负责解析采购清单 / PDF / 图片、分类、生成 Excel 信息卡。
- **AI 自动回复监测**：`backend/`，Spring Boot 3.5 + MyBatis-Plus + MySQL，负责知识库、问答记录、工单与统计。
- **前端**：`frontend/`，Vue 3 + Vite + TypeScript + Pinia + Element Plus。

> **安全提示**
> 本项目按本机 / 可信内网使用设计，工作台默认不启用登录鉴权，且 `backend-python` 没有用户权限体系。不要把 8080 / 8000 直接暴露到公网；如确需对外提供访问，请先增加 HTTPS、身份认证、访问控制和限流。
>
> 仓库中的单位 / 项目候选字典是脱敏后的演示数据。请勿向仓库提交真实客户资料、上传文件、生成的信息卡、运行日志、数据库数据、`.env` 或任何 API Key / Token。

## 目录结构

```text
rag-monitor-system/
├─ .env.example             统一环境配置模板（所有组件共用）
├─ backend/                 Spring Boot 监测后端
│  ├─ src/main/java/        Controller / Service / Mapper / Model
│  ├─ src/main/resources/   application.yml / schema.sql / seed
│  ├─ docs/                 企业微信接入等说明
│  └─ start.bat
├─ backend-python/          FastAPI 自动表单后端
│  ├─ app/                  HTTP 接口层
│  ├─ rk_system/            解析、分类、模板、Excel 回填业务引擎
│  ├─ tests/                回归测试与测试样本
│  └─ run.py / start.bat
├─ frontend/                Vue 3 工作台
├─ docker/                  MySQL 演示数据 SQL
├─ scripts/                 SQLite → MySQL 迁移脚本
├─ start-all.bat             Windows 一键启动（依赖已安装的 Docker / Java / Maven / Node）
└─ README.md
```

## 环境要求

| 工具 | 要求 |
|---|---|
| Node.js | 22.x（推荐 22.12+） |
| JDK | 21 |
| Maven | 3.9+ |
| Python | 3.12（测试过 3.12.10） |
| MySQL | 8.0+（推荐 8.4，使用 Docker 运行） |
| Docker Desktop | 可选，用于启动 MySQL 容器 |

首次安装依赖需要访问 npm registry、Maven Central、PyPI。

## 快速开始

以下命令在项目根目录执行。

### 1. 配置统一环境变量

```powershell
Copy-Item .env.example .env
# 编辑项目根目录的 .env，至少修改 DB_PASSWORD 和 ADMIN_PASSWORD
```

项目根目录的 `.env` 是唯一配置文件，`backend`、`backend-python`、`frontend` 都会读取它。它已被 `.gitignore` 忽略，不会被提交。`DB_PASSWORD` 与下面的 `MYSQL_PASSWORD` 保持一致，`ADMIN_PASSWORD` 请使用强密码。`ADMIN_PASSWORD` 留空时管理员登录不可用。

### 2. 启动 MySQL

```powershell
docker run -d --name rag-monitor-mysql --restart unless-stopped `
  -p 3307:3306 `
  -e MYSQL_ROOT_PASSWORD=change-me-root `
  -e MYSQL_DATABASE=rag_monitor `
  -e MYSQL_USER=rag `
  -e MYSQL_PASSWORD=change-me-db `
  -v rag-monitor-mysql-data:/var/lib/mysql `
  mysql:8.4
```

上面 `change-me-*` 只是占位示例，请替换成自己的密码，并把相同的数据库密码写入根目录 `.env` 的 `DB_PASSWORD`。后端首次启动会自动执行 `backend/src/main/resources/schema.sql` 并导入种子知识。

日常重新启动已有容器即可：`docker start rag-monitor-mysql`。

### 3. 启动自动表单后端

```powershell
cd backend-python
python -m venv .venv
.\.venv\Scripts\Activate.ps1
python -m pip install -r requirements.txt
python run.py
```

服务默认监听 `http://127.0.0.1:8000`，健康检查 `/api/health`，接口文档 `/docs`。模型 Key 不随仓库提供，请在页面「模型设置」里自行填写。

### 4. 启动监测后端

```powershell
cd backend
mvn spring-boot:run
```

服务默认监听 `http://127.0.0.1:8080`，健康检查 `/api/health`。

### 5. 启动前端

```powershell
cd frontend
npm install
npm run dev
```

打开 <http://127.0.0.1:5175/>。Vite 开发代理把 `/api` 转发到 8080、`/form-api` 转发到 8000。也可以在依赖就绪后双击根目录 `start-all.bat`（Windows）一次启动上述进程。

## 环境变量

从项目根目录 `.env.example` 复制为 `.env` 后填写。主要变量：

- **监测后端**：
  - `DB_URL`、`DB_USERNAME`、`DB_PASSWORD`：MySQL 连接信息。
  - `ADMIN_PASSWORD`：管理员密码（未设置时管理员无法登录）。
  - `ALLOW_REGISTER`、`SESSION_HOURS`、`RESET_CODE_IN_RESPONSE`：账号策略。
  - `DEEPSEEK_API_KEY`、`LLM_BASE_URL`、`LLM_MODEL`：可选的大模型配置。
  - `WECOM_*`：可选的企业微信通知 / 会话存档配置，详见 `backend/docs/wecom-bot.md`。
  - `WECOM_CHAT_NAMES_JSON`：群会话 ID → 群名映射，JSON 格式，例如 `{"wr...":"示例群"}`（原 `wecom-chat-names.properties` 已并入）。
  - `WECOM_PRIVATE_KEY_PEM_BASE64`：会话存档私钥内容的 Base64 单行文本；也可以用 `WECOM_PRIVATE_KEY_PATH` 指定相对项目根目录的私钥文件路径。
- **自动表单后端**：`RK_MODEL_CONFIG_JSON` 保存模型方案和 API Key（页面「模型设置」修改后会写回根目录 `.env`）；其他 `RK_*` 变量见 `backend-python/README.md`。
- **前端**：`VITE_AI_REPLY_MODE`、`VITE_FORM_FILL_MODE`、`VITE_FORM_FILL_PROXY_TARGET` 等也在根目录 `.env` 中，Vite 已配置为读取项目根目录。

`WECOM_PRIVATE_KEY_PATH`、`WECOM_SDK_LIBRARY_PATH`、`WECOM_ARCHIVE_FILE_DIR` 等路径变量均相对项目根目录解析（也支持绝对路径）。

仓库中只保留变量名和安全示例值；任何真实 Key、Token、Cookie、密码、私钥或连接串都应放在本地环境变量 / 本地配置中。

## 数据与隐私

- 上传文件、任务记录、生成卡、缓存保存在 `backend-python/rk_system/out/`（默认已被忽略）；模型配置和 API Key 统一保存在根目录 `.env` 的 `RK_MODEL_CONFIG_JSON` 中（旧版 `out/model_config.json` 仅作兼容回退）。
- 监测后端的日志、运行时 jar、MySQL 数据目录等均已加入 `.gitignore`。
- 公开版本不包含原使用单位的历史名称字典 / 分类字典；`backend-python/rk_system/data/unit_*.json` 仅为脱敏演示数据。接入真实单位时请用 `RK_UNIT_PROJECT_CODES`、`RK_UNIT_DEPARTMENTS`、`RK_UNIT_ALIASES` 指向本地自有字典，不要把真实人员姓名、项目编码或单位台账提交到仓库。
- 若需要使用企业微信会话存档，请自行放置 SDK 到 `WECOM_SDK_LIBRARY_PATH` 指向的目录，并将私钥以 Base64 形式放入 `.env` 的 `WECOM_PRIVATE_KEY_PEM_BASE64`（或使用 `WECOM_PRIVATE_KEY_PATH` 指定本地路径）。SDK 二进制、私钥和 `.env` 都不在公开仓库内。

## 测试

```powershell
# Python 回归测试（在 backend-python 目录）
..\.venv\Scripts\python.exe -m unittest discover -s tests -v

# 接口冒烟测试：先启动 FastAPI 后端
..\.venv\Scripts\python.exe tests\make_sample.py
..\.venv\Scripts\python.exe tests\smoke_test.py

# Java 测试（在 backend 目录，需要 MySQL 或按项目测试配置）
mvn test

# 前端构建检查
cd frontend
npm run build
```

`docker/legacy-data.sql` 是演示数据，是否导入由你决定；不要导入真实客户数据。
