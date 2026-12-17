# MCP Helper 项目总览

本仓库包含一套把 Java 方法快速暴露为 MCP（Model Context Protocol）服务，并部署到 Fn 云函数平台的工具链。

## 1. 整体功能

项目解决的问题可以概括为：**业务开发者只写带注解的 Java 类，框架负责生成 MCP Schema、处理 MCP 协议请求，部署侧负责打包成镜像、注册云函数与触发器，并提供管理界面和运维能力。**

整体分为四个子工程：

| 子工程 | 产物 | 角色 | 详细文档 |
|---|---|---|---|
| `aip-mcphelper-java` | `aip-mcphelper-java-0.6.3.jar` | MCP Server 运行时框架 / SDK：注解扫描、Schema 生成、MCP JSON-RPC 分发、工具调用 | [子工程文档](./aip-mcphelper-java/README.md) |
| `aip-mcphelper-maven-plugin` | `aip-mcphelper-maven-plugin-0.2.2.jar` | 构建期插件：扫描 `@McpServer` 生成索引与 `metadata.json`，打部署 ZIP，并调用 deploy 服务部署 | [子工程文档](./aip-mcphelper-maven-plugin/README.md) |
| `aip-mcphelper-deploy` | 可执行 Spring Boot fat jar + `bin.zip` | 部署管理面：接收 ZIP、构建 Docker 镜像、注册 Fn 函数/触发器、探活、Schema 查询、工具代理调用、日志与数据恢复 | [子工程文档](./aip-mcphelper-deploy/README.md) |
| `mcp-server-datatime` | `mcp-server-datetime-1.0-SNAPSHOT.jar` / `.zip` | 示例业务工程：日期/时间 MCP Server，演示 SDK 注解用法与插件打包部署流程 | [子工程文档](./mcp-server-datatime/README.md) |

## 2. 子工程之间的关系

`aip-mcphelper-java` 与 `aip-mcphelper-deploy` **没有 Maven 编译依赖**，不是同一个 JVM 应用内的模块调用关系。插件与示例工程把它们串起来：

1. `aip-mcphelper-java` 作为依赖被业务工程（`mcp-server-datatime`）引入，业务工程编写 `@McpServer` / `@McpTool` 等注解类。
2. `aip-mcphelper-maven-plugin` 的 `mcp-package` goal 扫描注解，生成 SDK 运行时索引 `META-INF/mcp-servers` 与 `metadata.json`，并把代码、依赖 jar、内置 `Dockerfile`、`conf/config.properties` 打成部署 ZIP。
3. 插件的 `mcp-deploy` goal 通过 HTTP 把 ZIP 提交给 `aip-mcphelper-deploy`（也可在管理界面手工上传）。
4. deploy 侧解压 ZIP 后用 Docker 构建镜像。
5. deploy 侧调用 Fn Server API 创建/更新函数和 HTTP 触发器；触发器路径规则为 `/{fnId}{endpoint}`。
6. Fn 容器启动镜像，运行 `aip-mcphelper-java` 提供的 `Function.handleRequest` 入口处理 MCP 请求。
7. deploy 侧再通过 MCP JSON-RPC（纯 POST）访问触发器 URL，完成探活、Schema 获取和工具调用。
8. Fn 容器日志通过 Syslog 回流到 deploy 侧，按 `fnId` 落盘并供界面查询。

```mermaid
flowchart LR
    A[mcp-server-datatime\n示例业务工程\n依赖 aip-mcphelper-java] -->|mcp-package| P[aip-mcphelper-maven-plugin]
    P -->|部署 ZIP\nDockerfile + metadata.json + lib + conf| C[aip-mcphelper-deploy\n部署管理面]
    P -->|mcp-deploy: HTTP commit| C
    C -->|docker build| D[Docker 镜像]
    C -->|Fn API: /v2/fns, /v2/triggers| E[Fn Server]
    E --> F[Fn 容器\n运行 aip-mcphelper-java.Function]
    C -->|POST JSON-RPC| F
    F -->|UDP Syslog| C
    C --> G[mcp_data.json / deploy_data.json / 日志]
```

依赖方向：

- `mcp-server-datatime` → `aip-mcphelper-java`（运行依赖）+ `aip-mcphelper-maven-plugin`（构建插件）。
- `aip-mcphelper-maven-plugin` → `aip-mcphelper-java`（编译依赖）。
- `aip-mcphelper-maven-plugin` → `aip-mcphelper-deploy`（**仅 HTTP 契约**，无编译依赖）。

关键边界：

- `aip-mcphelper-java` 负责“**服务端内部怎么把 Java 方法变成 MCP 能力**”。
- `aip-mcphelper-maven-plugin` 负责“**怎么把业务工程自动变成可部署的 ZIP 并送上去**”。
- `aip-mcphelper-deploy` 负责“**怎么把这样一个服务部署上线，并作为管理端/代理端观察和使用它**”。
- 双方共同遵守的契约是：ZIP 目录结构、`metadata.json`、`config.properties`、`endpoint`、Fn 触发器 URL、MCP Streamable HTTP 的无状态请求-响应模式。

## 3. 端到端主流程

1. 在 deploy 管理界面上传 ZIP，并填写配置、内存、超时、空闲超时。
2. `DeployController.commitDeploy` 保存并解压 ZIP，覆写 `conf/config.properties`，解析 `metadata.json`。
3. 创建 `DeployInfo(NEW)` 后立即自动启动部署任务。
4. `DockerService.buildDocker` 在解压目录执行 `docker build`。
5. `FnService.registerFnFunction` 创建/更新 Fn 函数；`registerFnTrigger` 为每个 `@McpServer` 的 `endpoint` 创建 HTTP 触发器。
6. 保存 `McpFnInfo` 到 `mcp_data.json`，并做一次轻量探活。
7. 用户可在界面查看部署状态、Schema、调用工具、查看日志；定时任务每 30 分钟探活一次。

## 4. 关键契约

### 4.1 部署 ZIP 约定

从代码路径可确认的约定结构：

```text
mcp-service.zip
├── metadata.json
├── Dockerfile
├── conf/
│   └── config.properties
├── pom.xml / build.gradle
└── src/ 或编译产物、依赖 jar 等
```

- `metadata.json` 对应 deploy 侧 `MetadataBean`：
  - `name`、`version`、`author`、`organization`
  - `memory`、`timeout`、`idleTimeout`
  - `servers[]`：`name`、`endpoint`、`version`、`description`、`type`
  - 其中 `author` 必填。
- `conf/config.properties` 会被上传参数覆写，同时上传参数也会作为 Fn 函数 `config` 下发。
- 每个 server 的 `endpoint` 会生成一个 Fn HTTP 触发器。

### 4.2 MCP 协议约定

两端刻意采用**无状态、纯 POST 的 MCP 请求-响应模式**：

- `aip-mcphelper-java.Function` 对 GET 直接返回 405，避免 MCP SDK 客户端建立 GET SSE 长连接占住 Fn 容器。
- `aip-mcphelper-deploy.McpService` 手写 JSON-RPC：
  - `initialize`
  - `notifications/initialized`
  - `tools/list` / `prompts/list` / `resources/list` / `tools/call`
- 协议版本使用 `2025-06-18`，session id 从 `initialize` 响应头读取。

> 这套手写协议是为了绕开 SDK 0.17.2 / 2.0.x 在 initialize 后无条件开 GET SSE 的问题。改动前务必阅读两个子工程文档中的“注意事项”。

### 4.3 本地数据

deploy 侧不使用数据库，状态保存在运行目录：

- `deploy_data.json`：部署任务记录。
- `mcp_data.json`：已部署 MCP 函数、触发器、Schema 探活状态。
- `logs/deploy/{deployId}.log`：部署过程日志。
- `logs/fn/{fnId}.log`：Fn 容器 Syslog 运行日志。

因此 deploy 服务当前是**单实例假设**；多实例共享同一份目录会互相覆盖。

## 5. 快速开始

### 5.1 构建 SDK 与插件

```bash
cd aip-mcphelper-java && mvn clean install
cd ../aip-mcphelper-maven-plugin && mvn clean install
```

SDK 产物被业务工程依赖；插件需先安装到本地仓库（或发布到内网 Nexus），业务工程才能引用。

### 5.2 构建并启动 deploy 子工程

```bash
cd aip-mcphelper-deploy
mvn clean package
unzip target/aip-mcphelper-deploy-0.2.8-bin.zip
cd aip-mcphelper-deploy-0.2.8
./run.sh start
```

默认端口为 `18081`。生产配置通过 `conf/application.properties` 外置，主要需要改：

- `fn.server-url`（Fn Server 地址，启动前必须可达，否则 `FnService` 初始化失败导致进程退出）
- `fn.mcp-app.name`
- `syslog.host` / `syslog.port`
- `upload.path`
- 日志与清理相关配置

`run.sh` 支持 `start|stop|restart|status|deploy|recover`。

deploy 服务强依赖 Fn Server 与本机 Docker CLI；Fn Server 不可用时服务会在启动阶段退出。Fn Server 可用 Docker 起：

```bash
docker run -d --name fnserver --restart unless-stopped \
  -p 18080:8080 \
  -v /var/run/docker.sock:/var/run/docker.sock \
  fnproject/fnserver:latest
curl http://<host>:18080/v2/apps
```

### 5.3 用示例工程走通全流程

```bash
cd mcp-server-datatime
# 按实际地址修改 pom.xml 里的 deployUrl（默认 18081）
mvn clean deploy
```

该命令会依次完成打包、上传部署、轮询结果。仅本地验证用 `mvn clean package`，产物为 `target/mcp-server-datetime-1.0-SNAPSHOT.zip`。本地直接运行示例时注意补 `src/main/resources/config.properties`（至少含 `dateTimeFormat`）。

### 5.4 主要入口

- 管理前端：`http://<deploy-host>:18081/`
- 部署预览：`POST /mcp/deploy/preview-config`
- 提交部署：`POST /mcp/deploy/commit`
- MCP 函数列表：`POST /mcp/fn/list`
- Schema：`GET /mcp/schema/{fnId}/{mcpId}`
- 工具调用：`POST /mcp/tool/call/{fnId}/{mcpId}/{toolName}`
- 运行日志：`GET /mcp/syslog/last?fnId=...`

接口完整说明见 [deploy 子工程文档](./aip-mcphelper-deploy/README.md)。

## 6. 接手时优先关注的点

1. SDK 与 deploy 没有编译依赖，排查问题时要按“打包期”“部署期”“运行期”三段分别看。
2. deploy 侧无数据库、无鉴权，且文件仓储按单实例设计。
3. 提交部署会自动启动；`stop` 只取消任务，不回滚 Docker 镜像和 Fn 资源。
4. 上传校验只检查 `.zip` 后缀，解压未做路径穿越防护。
5. `McpConfigUtil` 要求业务工程 classpath 中必须有 `config.properties`，示例工程当前 `src/main/resources` 为空，本地直接跑会失败。
6. 插件 `mcp-package` 内部再次执行 compile 且硬编码 Java 17 / `-parameters`，与业务方 compiler 配置可能不一致。
7. Java 侧 `Function` 反射读取 SDK 私有字段 `mcpHandler`，升级 MCP SDK 需回归验证。
8. 两边都围绕“避免 GET SSE 长连接”做了特殊设计，不要单独改动其中一侧。

## 7. 文档导航

- [项目总览（本文）](./README.md)
- [aip-mcphelper-java 子工程文档](./aip-mcphelper-java/README.md)
- [aip-mcphelper-maven-plugin 子工程文档](./aip-mcphelper-maven-plugin/README.md)
- [aip-mcphelper-deploy 子工程文档](./aip-mcphelper-deploy/README.md)
- [mcp-server-datatime 示例工程文档](./mcp-server-datatime/README.md)
