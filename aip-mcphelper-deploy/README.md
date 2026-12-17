# aip-mcphelper-deploy 子工程文档

## 1. 工程定位

`aip-mcphelper-deploy` 是 MCP Server 的**部署管理面 + 运维控制台**。

它接收包含 MCP 服务代码的 ZIP 包，构建 Docker 镜像，注册到 Fn（fnproject）Server 的函数与 HTTP 触发器，保存 MCP 函数元数据，并提供以下能力：

- 部署包预览、提交、启动、停止、状态查询。
- 部署日志 SSE 实时推送、下载。
- MCP 函数 CRUD、分页排序。
- MCP Schema 查询（tools / prompts / resources）与工具代理调用。
- 定时探活与手动触发监控。
- Fn 容器 Syslog 日志接收、查询、下载。
- 从 Fn Server 反向重建本地 `mcp_data.json`。
- 过期部署记录、临时目录和泄漏 Docker 容器清理。

它不负责业务工具的实现；业务工具由 `aip-mcphelper-java` 框架承载，二者通过部署包、Fn 触发器和 MCP JSON-RPC 协作。

部署 ZIP 既可以在管理界面手工上传，也可以由 `aip-mcphelper-maven-plugin` 的 `mcp-deploy` goal 直接提交到本服务的 `/mcp/deploy/commit`；示例业务工程见 `mcp-server-datatime`。

## 2. 技术栈与产物

| 项目 | 说明 |
|---|---|
| 坐标 | `com.fh.aip:aip-mcphelper-deploy:0.2.8` |
| 框架 | Spring Boot 3.5.6 |
| JDK | 17 |
| 主要依赖 | Spring Web、Validation、Hutool 5.8.40、commons-lang3、commons-collections4、MCP SDK 0.17.2 |
| 外部依赖 | Docker CLI、Fn Server HTTP API、UDP Syslog |
| 构建 | `mvn clean package` |
| 产物 | 可执行 fat jar；`package` 阶段同时生成 `aip-mcphelper-deploy-0.2.8-bin.zip` |

打包细节：

- `pom.xml:71-86`：jar 内排除 `*.xml` / `*.properties`，生产配置外置。
- `pom.xml:88-107` + `src/main/assembly/assembly.xml:4-41`：生成 `bin.zip`，根目录放 jar 和 `run.sh`，`conf/` 放配置。
- `src/main/scripts/run.sh:115-122`：使用 `--spring.config.location=file:conf/application.properties --logging.config=file:conf/logback-spring.xml` 启动。
- `run.sh:51-71`：提供 `start|stop|restart|status|deploy|recover` 命令。

## 3. 代码结构

```text
src/main/java/com/fh/aip/mcphelper/
├── Application.java              # Spring Boot 启动类，开启定时任务
├── bean/                         # DTO、枚举、状态、Syslog 消息
├── controller/                   # REST 入口
│   ├── DeployController.java
│   ├── McpController.java
│   └── SyslogController.java
├── service/                      # 核心业务逻辑
│   ├── DeployService.java
│   ├── DockerService.java
│   ├── FnService.java
│   ├── McpService.java
│   ├── McpFnInfoRepository.java
│   ├── DeployDataService.java
│   ├── JsonFileStore.java
│   ├── McpDataRecoveryService.java
│   ├── CleanupService.java
│   ├── LogService.java
│   └── SyslogService.java
├── task/
│   └── McpMonitorTask.java       # 定时探活
└── config/
    └── JacksonConfig.java        # Hutool JSONNull 序列化补丁

src/main/resources/
├── application.properties
├── application-dev.properties
├── logback-spring.xml
├── swagger_v2.yml                # Fn Server API 参考
└── static/                       # 自带管理前端
```

### 3.1 关键类职责

| 类 | 路径 | 主要职责 |
|---|---|---|
| `Application` | `src/main/java/com/fh/aip/mcphelper/Application.java:7-13` | Spring Boot 启动，开启定时调度 |
| `DeployController` | `src/main/java/com/fh/aip/mcphelper/controller/DeployController.java:32-232` | 部署 REST 入口、日志文件名生成 |
| `McpController` | `src/main/java/com/fh/aip/mcphelper/controller/McpController.java:17-175` | MCP 函数、Schema、工具、恢复、监控接口 |
| `SyslogController` | `src/main/java/com/fh/aip/mcphelper/controller/SyslogController.java:29-116` | 运行日志查询与下载 |
| `DeployService` | `src/main/java/com/fh/aip/mcphelper/service/DeployService.java:31-465` | 部署主流程、线程池与任务生命周期，核心 `114-214`、`256-351` |
| `DockerService` | `src/main/java/com/fh/aip/mcphelper/service/DockerService.java:20-323` | `docker build`、镜像名清洗、泄漏容器回收 |
| `FnService` | `src/main/java/com/fh/aip/mcphelper/service/FnService.java:23-526` | Fn `/v2/apps`、`/v2/fns`、`/v2/triggers` 注册/更新/删除 |
| `McpService` | `src/main/java/com/fh/aip/mcphelper/service/McpService.java:23-570` | 手写 JSON-RPC 探活、Schema 获取、工具调用、缓存 |
| `McpFnInfoRepository` | `src/main/java/com/fh/aip/mcphelper/service/McpFnInfoRepository.java:21-205` | `mcp_data.json` 内存仓储、时间戳与配置清洗、整体替换 |
| `DeployDataService` | `src/main/java/com/fh/aip/mcphelper/service/DeployDataService.java:21-134` | `deploy_data.json` 内存仓储 |
| `JsonFileStore` | `src/main/java/com/fh/aip/mcphelper/service/JsonFileStore.java:20-151` | 原子写、`.bak` 备份、损坏文件归档 |
| `McpDataRecoveryService` | `src/main/java/com/fh/aip/mcphelper/service/McpDataRecoveryService.java:27-429` | 从 Fn + 本地 metadata 重建 MCP 数据 |
| `McpMonitorTask` | `src/main/java/com/fh/aip/mcphelper/task/McpMonitorTask.java:36-78` | 定时探活并回写状态 |
| `CleanupService` | `src/main/java/com/fh/aip/mcphelper/service/CleanupService.java:19-211` | 过期部署记录/目录清理、泄漏容器清理任务 |
| `LogService` | `src/main/java/com/fh/aip/mcphelper/service/LogService.java:25-190` | SSE 日志尾随、日志下载/清空 |
| `SyslogService` | `src/main/java/com/fh/aip/mcphelper/service/SyslogService.java:22-187` | UDP Syslog 接收，按 fnId 写 MDC 落盘 |
| `JacksonConfig` | `src/main/java/com/fh/aip/mcphelper/config/JacksonConfig.java:14-36` | 注册 Hutool `JSONNull` 序列化器，避免 Schema 接口 500 |

## 4. 对外功能与接口

### 4.1 部署接口

| 方法 | 路径 | 作用 |
|---|---|---|
| POST | `/mcp/deploy/preview-config` | 预览 ZIP 内 `conf/config.properties`（`DeployController.java:56-71`） |
| POST | `/mcp/deploy/commit` | 上传 ZIP + `config/memory/timeout/idleTime`，返回 deployId（`80-108`） |
| POST | `/mcp/deploy/start` | 启动部署任务（`116-131`） |
| POST | `/mcp/deploy/stop` | 停止部署任务（`133-144`） |
| GET | `/mcp/deploy/info/{deployId}` | 查询部署状态与元数据（`152-165`） |
| GET | `/mcp/deploy/logs/stream` | SSE 实时部署日志（`173-177`） |
| GET | `/mcp/deploy/logs/download` | 下载部署日志（`185-204`） |

### 4.2 MCP 管理接口

| 方法 | 路径 | 作用 |
|---|---|---|
| GET | `/mcp/config` | 返回平台最大超时（`McpController.java:36-41`） |
| POST | `/mcp/fn/list` | MCP 函数分页、排序、过滤（`48-58`） |
| GET | `/mcp/fn/{fnId}` | 查询单个函数（`61-72`） |
| DELETE | `/mcp/fn/{fnId}` | 删除函数（`74-80`） |
| POST | `/mcp/fn/save` | 保存函数配置（`82-121`） |
| GET | `/mcp/schema/{fnId}/{mcpId}` | 获取 tools/prompts/resources Schema（`123-132`） |
| POST | `/mcp/tool/call/{fnId}/{mcpId}/{toolName}` | 调用 MCP 工具（`160-174`） |
| GET | `/mcp/monitor/trigger` | 异步手动触发探活（`138-158`） |
| POST | `/mcp/fn/recover-from-fn?dryRun=&probe=` | 从 Fn 重建本地数据（`60-72`） |

### 4.3 日志接口

| 方法 | 路径 | 作用 |
|---|---|---|
| GET | `/mcp/syslog/last?fnId=&count=` | 最近运行日志，count 上限 1000（`SyslogController.java:48-61`） |
| GET | `/mcp/syslog/download?fnId=` | 下载函数运行日志（`69-88`） |

管理前端在 `src/main/resources/static/`，`js/script.js` 是上述接口的调用示例。

## 5. 核心配置

来自 `src/main/resources/application.properties`：

| 配置 | 默认值 | 说明 |
|---|---|---|
| `server.port` | `18081` | 服务端口 |
| `fn.server-url` | `http://172.21.109.173:18080` | Fn Server 地址 |
| `fn.mcp-app.name` | `mcp` | Fn 应用名 |
| `fn.func.memory/timeout/max-timeout/idleTimeout` | `512/30/300/30` | 函数资源默认值 |
| `upload.path` | `/tmp/mcp-deploy` | ZIP 解压与临时文件目录 |
| `metadata.file` / `config.file` | `metadata.json` / `config.properties` | 部署包内约定文件名 |
| `deploy.data.file` / `mcp.data.file` | `deploy_data.json` / `mcp_data.json` | 本地持久化文件 |
| `log.path` | `./logs` | 日志根目录，按 deployId / fnId 分子目录 |
| `cleanup.cron` / `deploy.retention.days` | `0 0 0 * * ?` / `7` | 部署记录清理 |
| `docker.container.cleanup.*` | 开启，每天 2 点，最小 24 小时 | 泄漏容器清理 |
| `mcp.monitor.cron` | `0 0/30 * * * ?` | 探活周期 |
| `mcp.monitor.*-timeout-seconds` | `5/10` | 探活超时，独立于 Schema/调用 |
| `mcp.client.*-timeout-seconds` | `120/120` | Schema 与工具调用超时 |
| `mcp.schema.cache-ttl-seconds` | `60` | Schema 缓存 TTL，`<=0` 禁用 |
| `syslog.*` | UDP，端口 `10514` | Syslog 接收与向 Fn 注册 |
| `spring.servlet.multipart.*` | `100MB` | 上传限制 |

`application-dev.properties` 仅覆盖端口、Fn 地址、超时和 Syslog 地址，且打包时被 `assembly.xml:28-30` 排除。

## 6. 推荐代码阅读顺序

1. `pom.xml` → `src/main/assembly/assembly.xml` → `src/main/scripts/run.sh` → `application.properties`：先理解打包形态、外置配置和启动方式。
2. `Application.java` → `bean/` 下全部 DTO：建立数据模型认知，重点是 `MetadataBean`、`ServerInfo`、`McpFnInfo`、`DeployInfo`。
3. `controller/DeployController.java` → `service/DeployService.java`：主干部署流程。
4. `service/FnService.java` → `service/DockerService.java`：两个外部系统边界。
5. `service/DeployDataService.java`、`McpFnInfoRepository.java`、`JsonFileStore.java`：持久化与容错策略。
6. `service/McpService.java` → `task/McpMonitorTask.java`：探活、Schema、工具调用的原生 JSON-RPC 实现。
7. `service/McpDataRecoveryService.java`、`CleanupService.java`、`LogService.java`、`SyslogService.java`：运维与恢复链路。
8. `config/JacksonConfig.java`、`resources/static/js/script.js`、`resources/swagger_v2.yml`：前端契约与 Fn API 参考。

## 7. 关键流程

### 7.1 启动与初始化

```text
run.sh start
  -> Application.main
  -> FnService.init: registerFnApp()
       GET /v2/apps 按 fn.mcp-app.name 查应用，校验/更新 syslog_url，不存在则创建
  -> DeployDataService.init: 加载 deploy_data.json
  -> McpFnInfoRepository.init: 加载 mcp_data.json
  -> DeployService.init: 创建 upload.path 目录
  -> SyslogService.init: 绑定 UDP 端口，单线程收包
```

证据：`FnService.java:53-56,303-344`、`DeployDataService.java:37-44`、`McpFnInfoRepository.java:37-44`、`DeployService.java:82-94`、`SyslogService.java:54-66`。

### 7.2 部署主链路

```text
DeployController.commitDeploy
  -> DeployService.commitDeploy
       保存 ZIP -> 解压到 /tmp/mcp-deploy/{deployId}
       -> updateConfigFile 覆写 conf/config.properties
       -> 解析 metadata.json（author 必填）
       -> 创建 DeployInfo(NEW) 并落盘 deploy_data.json
       -> 自动 startDeploy(deployId)
  -> DeployService.startDeploy: 提交线程池任务，设置 MDC deployId
  -> DeployService.deploy
       1. DockerService.buildDocker: docker build -t {org}_{author}/{name}:{version} .
       2. FnService.registerFnFunction: GET /v2/fns 后 POST/PUT
       3. 对每个 server: FnService.registerFnTrigger
          source=/{fnId}/{endpoint}, mcpId=触发器 id
          deployUrl=annotations["fnproject.io/trigger/httpEndpoint"]
       4. 组装 McpFnInfo 并保存
       5. 对每个 server 轻量探活，回写 status
       6. 落盘 mcp_data.json，更新 deploy_data.json 为 SUCCESS/FAILED
       finally: 清理 MDC 与 runningTasks
```

证据：`DeployService.java:256-325`、`327-351`、`353-391`、`114-214`；`DockerService.java:32-63,91-153`；`FnService.java:354-405,414-484`。

资源与配置优先级：

- 资源参数：本次上传 > 旧 `McpFnInfo` > `metadata.json` > 平台默认（`DeployService.java:157-172`）。
- 配置：本次 `configMap` > 旧配置 > 空（`DeployService.java:173-181`）。
- 注意：Fn 函数注册时的 memory/timeout/idle_timeout 实际取 `metadataBean` 或平台默认（`FnService.java:382-385`），上传时指定的资源参数只写入本地记录，见第 9 节。

### 7.3 Schema 查询与工具调用

```text
McpController.getMcpSchemaInfo
  -> McpService.getMcpSchemaInfo
       -> 按 fnId/mcpId 定位 ServerInfo
       -> 查 TTL 缓存（key = fnId|mcpId|deployUrl）
       -> jsonRpcHandshake:
            POST initialize（协议版本 2025-06-18）
            读取响应头 mcp-session-id
            POST notifications/initialized
       -> POST tools/list
       -> POST prompts/list（失败按空处理）
       -> POST resources/list（失败按空处理）
       -> 写回 status，落盘 mcp_data.json

McpController.callTool
  -> McpService.callTool
       -> 复用握手
       -> POST tools/call
       -> 转换为 MCP SDK CallToolResult
```

响应同时兼容裸 JSON 与 SSE `data:` 行两种格式（`McpService.java:220-266`）。Schema 缓存逻辑在 `McpService.java:40-47,350-395`。

### 7.4 定时探活

```text
McpMonitorTask.monitorMcpServices
  -> 遍历所有 server
  -> McpService.probeServer
       POST initialize -> notifications/initialized -> tools/list
       短超时 5s/10s，不建立 GET SSE
  -> 回写 status
  -> saveMcpFnData()
```

`/mcp/monitor/trigger` 在守护线程中异步执行同一任务（`McpController.java:138-158`）。

### 7.5 部署日志流

```text
DeployService 设置 MDC("deployId")
  -> logback-spring.xml SiftingAppender
  -> logs/deploy/{deployId}.log
  -> LogService 用 RandomAccessFile 从 offset 0 尾随读取
  -> GET /mcp/deploy/logs/stream（SSE，1s 轮询，300s 超时）
```

注意：`start` 接口会先清空该 deployId 的日志文件（`DeployController.java:120-122`）。

### 7.6 Syslog 运行日志流

```text
FnService.registerFnApp 将 syslog.url 写入 Fn 应用
  -> Fn 容器以 UDP 发日志
  -> SyslogService.receiveSyslogMessages
  -> SyslogMessage.parse 解析 RFC5424/RFC3164
  -> 从 application="app_id=...,fn_id=..." 提取 fnId
  -> MDC("fnId") + fn-syslog logger
  -> logs/fn/{fnId}.log
  -> REST 查询/下载
```

证据：`FnService.java:48-49,329-339`、`SyslogService.java:71-90,119-127`、`SyslogMessage.java:32-85`、`logback-spring.xml:56-75,89-92`。

### 7.7 数据恢复

```text
POST /mcp/fn/recover-from-fn
  -> McpDataRecoveryService.recoverFromFn
       -> FnService.listMcpFunctions/listMcpTriggers: GET /v2/fns, /v2/triggers
       -> 扫描 /tmp/mcp-deploy/{uuid}/metadata.json，按 generateFunctionName 匹配最新元数据
       -> 由触发器重建 ServerInfo（mcpId, endpoint, deployUrl, status=0）
       -> dryRun=true 只返回预览
       -> dryRun=false 归档损坏文件并 replaceAllMcpFnInfos 落盘
       -> probe=true 再触发一轮监控
```

证据：`McpDataRecoveryService.java:79-194,196-238,240-274`。

### 7.8 与 `aip-mcphelper-java` 的交互

二者无编译依赖（`aip-mcphelper-deploy/pom.xml:20-67` 未引用该 artifact）。运行时供应链：

1. java 子工程负责扫描注解、启动 MCP 服务并暴露 Streamable HTTP 端点。
2. 业务方把 java helper + `Dockerfile` + `metadata.json` + `conf/config.properties` 打成 ZIP。
3. 本工程构建镜像、覆写配置、注册 Fn 函数和触发器。
4. Fn 拉起容器后，本工程通过 `deployUrl` 以 MCP JSON-RPC 访问它。
5. 容器运行日志经 Syslog 回流。

部署 ZIP 可由 `aip-mcphelper-maven-plugin` 的 `mcp-package` 自动生成（内置 Dockerfile 与 assembly 描述），并由 `mcp-deploy` 直接提交到本工程；本工程与插件之间同样没有编译依赖，只有 `/mcp/deploy/commit` + `/mcp/deploy/info/{id}` 的 HTTP 契约。可参考示例工程 `mcp-server-datatime` 的 pom 配置与产物结构。

工作区内 `mcp-server-datatime` 是业务工程源码样例，部署包本身由插件在 `package` 阶段生成，细节以代码路径为准。

## 8. 数据模型与持久化

### 8.1 主要 DTO

| DTO | 说明 |
|---|---|
| `DeployInfo` | 一次部署任务：deployId、deployTime、configMap、metadataBean、unzipPath、memory/timeout/idleTime、status、errorMsg |
| `MetadataBean` | 部署包元数据：name/version/author/organization、memory/timeout/idleTimeout、`List<ServerInfo>` |
| `ServerInfo` | MCP 服务：name/endpoint/version/description/type、fnId、mcpId、deployUrl、status |
| `McpFnInfo` | 已部署函数：appId/fnId/imageName/metadataBean/资源参数/createTime/updateTime/config |
| `McpSchemaInfo` | 工具、Prompt、Resource Schema 聚合结果 |
| `ResultBean` | 统一 REST 响应包装 |
| `SyslogMessage` | Syslog 解析结果 |

`ServerInfo.status`：`0=未知`、`1=正常`、`2=异常`。

### 8.2 文件仓储

- `DeployDataService`：`ConcurrentHashMap<deployId, DeployInfo>` + `deploy_data.json`。
- `McpFnInfoRepository`：`ConcurrentHashMap<fnId, McpFnInfo>` + `mcp_data.json`，写时做时间戳与配置清洗。
- `JsonFileStore`：先写临时文件，再替换目标文件，失败时保留 `.bak`，损坏文件归档。

写方法在各自实例内 `synchronized`，但进程级单实例假设仍然成立。

## 9. 注意事项与已知坑

1. **无数据库、单实例假设**：两个仓储都是内存 Map + JSON 文件；多实例共享目录会互相覆盖。重启后若上次状态为 `RUNNING`，可能残留。
2. **`commit` 自动启动**：提交成功即 `startDeploy`；`start` 接口还会清空部署日志。
3. **`stop` 不回滚**：只做 `Future.cancel(true)` 或状态变更，已构建的镜像和已注册的 Fn 资源不会删除，可能留下半成品。
4. **上传校验弱**：仅检查 `.zip` 后缀；`ZipUtil.unzip` 无路径穿越防护；`metadata.json` 强制要求 `author`。
5. **资源参数可能未真正下发到 Fn**：上传的 memory/timeout/idleTime 只写入本地 `McpFnInfo`；Fn 注册用 `metadataBean` 或默认值（`FnService.java:382-385`）。只有后续通过 `saveMcpFnInfo` 默认路径触发 `updateFnFunction` 才会同步到 Fn。
6. **刻意绕开 MCP SDK**：探活、Schema、工具调用均为手写 JSON-RPC。注释明确说明 SDK 0.17.2 / 2.0.x 在 initialize 后无条件开 GET SSE，会占住 Fn 容器并引发冷启动与 FD 泄漏。
7. **探活判定较粗**：`tools/list` 非空即 NORMAL，空工具列表标 ERROR；无工具但合法的服务会被误判。
8. **Schema 缓存**：TTL 60s，缓存同时包含 status。保存/删除/重部署按 fnId 失效；直接在 Fn 侧改配置不会失效。
9. **触发器 URL 拼接脆弱**：更新触发器时响应不带 annotations，代码用旧 URL 字符串替换 source 推导新 URL（`FnService.java:475-481`）。
10. **Docker 依赖本机 CLI**：`docker build/ps/inspect/rm` 全靠 PATH 中的 docker 命令；清理仅针对已知镜像且状态为 `exited/paused`、创建时间早于阈值的容器。`CleanupService.cleanupTempFiles` 用 `Files.deleteIfExists` 删目录，非空目录实际删不掉。
11. **Syslog 解析强假设**：必须从 application 字段解析出恰好 `app_id=...,fn_id=...`，否则丢弃；`syslog.protocol` 配置项实际未被 `SyslogService` 使用；UDP 无鉴权。
12. **SSE 与日志轮转**：SSE emitter 超时 300s，每秒轮询文件偏移；日志按天滚动后偏移不重置，可能丢失后续内容。`getLastFnLogs` 每次读完整个文件再取最后 N 条。
13. **安全与日志**：控制器无认证鉴权；配置和 Fn/Syslog 地址明文落盘并作为函数 config。`JacksonConfig` 是 Hutool `JSONNull` 导致 Schema 接口 500 的补丁，不要随意移除。`com.fh.aip.mcphelper` logger 设了 `additivity=false`，排障要看 `logs/deploy/{deployId}.log`，而不是 `run.log`。

## 10. 相关文档

- [项目总览](../README.md)
- [aip-mcphelper-java 子工程文档](../aip-mcphelper-java/README.md)
- [aip-mcphelper-maven-plugin 子工程文档](../aip-mcphelper-maven-plugin/README.md)
- [mcp-server-datatime 示例工程文档](../mcp-server-datatime/README.md)
