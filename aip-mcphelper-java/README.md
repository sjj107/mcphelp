# aip-mcphelper-java 子工程文档

## 1. 工程定位

`aip-mcphelper-java` 是 MCP（Model Context Protocol）Server 的 **Java SDK / 运行时库**，产物是普通 jar：

- 坐标：`com.fh.aip:aip-mcphelper-java:0.6.3`
- 本身不是独立业务服务，而是被业务工程依赖。
- 业务工程用注解声明 MCP Server、Tool、Resource、ResourceTemplate、Prompt；本框架负责扫描、生成 Schema、转换参数、反射调用，并把结果封装成 MCP 协议响应。

它提供两种宿主形态：

| 模式 | 入口 | 说明 |
|---|---|---|
| 独立进程模式 | `FastMCP.run(host, port)` | 内嵌 Tomcat，每个 `@McpServer` 挂到自己的 `endpoint`，另有 `/openapi/*` REST 直通路由 |
| Fn 云函数模式 | `Function.handleRequest(String input, HTTPGatewayContext hctx)` | Fn Java FDK 入口，由 `aip-mcphelper-deploy` 打包部署；绕过 Tomcat，直接由 MCP SDK Stateless Handler 处理 JSON-RPC |

生产部署主要使用 Fn 云函数模式；独立模式便于本地开发调试。

## 2. 技术栈与构建

| 项目 | 说明 |
|---|---|
| 坐标 | `com.fh.aip:aip-mcphelper-java:0.6.3` |
| JDK | 17（`pom.xml:18-19`） |
| 构建 | `mvn clean package` |
| 发布仓库 | 内网 Nexus `FH-Galaxy`（`pom.xml:22-31`） |
| 核心依赖 | MCP SDK 0.17.2、Fn Java FDK 1.0.201、Jakarta Servlet 6.1、Tomcat Embed 11.0.2 |
| 辅助依赖 | Reflections 0.10.2、commons-collections4 4.5.0、commons-lang3 3.12.0、Hutool 5.8.16、Jsoup 1.17.2、pinyin4j 2.5.1 |
| 测试依赖 | JUnit 3.8.1 |

构建细节：

- `pom.xml:33-101`：依赖清单。
- `pom.xml:120-125`：`src/main/resources/version.properties` 开启 filtering，注入 `@project.version@`。
- `pom.xml:15` 声明了 `jetty.version`，但没有依赖实际使用。
- 当前工作区 `target/` 只有 classes，没有成品 jar。

## 3. 包结构与关键类

```text
src/main/java/com/fh/aip/mcphelper/
├── FastMCP.java                       # 独立模式门面
├── Function.java                      # Fn 模式入口
├── annotation/
│   ├── McpServer.java
│   ├── McpTool.java
│   ├── McpResource.java
│   ├── McpResourceTemplate.java
│   ├── McpPrompt.java
│   ├── HttpMethod.java
│   └── Param.java
├── core/
│   ├── ServerRegistry.java            # SPI/类路径扫描、注册 Server
│   ├── McpHandler.java                # 构建 MCP Feature，反射调用业务方法
│   ├── HttpServer.java                # 内嵌 Tomcat 装配
│   ├── FastHttpServlet.java           # /openapi/* REST 直通
│   ├── SchemaGenerator.java           # 方法参数 -> JsonSchema
│   ├── McpContext.java                # ThreadLocal 调用上下文
│   ├── CustomMcpTransportContext.java # MCP 传输层上下文
│   └── McpTestServletFilter.java
├── model/
│   ├── ServerInfo.java
│   ├── ToolInfo.java
│   ├── ResourceInfo.java
│   ├── ResourceTemplateInfo.java
│   ├── PromptInfo.java
│   └── MethodInfo.java
└── util/
    ├── ReflectionUtil.java
    └── McpConfigUtil.java
```

### 3.1 关键类职责

| 类 | 路径 | 主要职责 |
|---|---|---|
| `FastMCP` | `src/main/java/com/fh/aip/mcphelper/FastMCP.java:66-107` | 独立模式门面：扫描注册、启动 Tomcat、关闭钩子、启动横幅 |
| `Function` | `src/main/java/com/fh/aip/mcphelper/Function.java:86-168` | Fn FDK 入口；容器级 Registry/Handler 缓存；GET 405；JSON-RPC 分发 |
| `ServerRegistry` | `src/main/java/com/fh/aip/mcphelper/core/ServerRegistry.java:56-115` | SPI/类路径发现、反射实例化、注解扫描、name/endpoint 双索引 |
| `McpHandler` | `src/main/java/com/fh/aip/mcphelper/core/McpHandler.java:248-457` | 构建 Stateless Transport 与四类 Feature 规格，反射调用业务方法、参数转换 |
| `HttpServer` | `src/main/java/com/fh/aip/mcphelper/core/HttpServer.java:34-90` | 内嵌 Tomcat 装配：每 Server 一个 Servlet + `/openapi/*` + Filter |
| `FastHttpServlet` | `src/main/java/com/fh/aip/mcphelper/core/FastHttpServlet.java:30-226` | REST 直通路由（`@HttpMethod`）、HTTP 参数绑定、JSON 响应 |
| `SchemaGenerator` | `src/main/java/com/fh/aip/mcphelper/core/SchemaGenerator.java:55-140` | 由方法参数生成 `JsonSchema`，包含 required/default |
| `McpContext` / `CustomMcpTransportContext` | `src/main/java/com/fh/aip/mcphelper/core/McpContext.java:13-51`、`CustomMcpTransportContext.java` | ThreadLocal 调用上下文；MCP 传输层上下文载体 |
| `ReflectionUtil` | `src/main/java/com/fh/aip/mcphelper/util/ReflectionUtil.java` | Reflections + 手工双路类扫描 |
| `McpConfigUtil` | `src/main/java/com/fh/aip/mcphelper/util/McpConfigUtil.java:38-63` | 环境变量 → `McpContext` → `config.properties` 三级配置读取 |
| `ServerInfo` / `ToolInfo` | `src/main/java/com/fh/aip/mcphelper/model/ServerInfo.java`、`ToolInfo.java:60-74` | Server 元数据与工具定义，含 `javaMethod` 与 `executor` 两条路径 |

## 4. 对外能力与契约

### 4.1 对外 API

| 入口 | 说明 |
|---|---|
| `FastMCP.setHost`、`setAutoScan`、`registerPackage`、`registerServer`、`run(port)` / `run(host, port)`、`stop`、`getServerRegistry` | 独立模式编程式 API（`FastMCP.java:36-135`） |
| `Function.handleRequest(String input, HTTPGatewayContext hctx)` | Fn 模式入口（`Function.java:86`） |
| `ServerRegistry.registerServerInfo(ServerInfo)` | 动态注册无 Class 的 Server（`ServerRegistry.java:29-51`），扩展点 |
| `ToolInfo.setExecutor(Function<Map<String,Object>,String>)` / `setInputSchema(...)` | 动态工具扩展（`ToolInfo.java:60-74`） |
| `McpContext.setContext/get/getExact/clear` | 调用上下文读写（`McpContext.java:13-51`） |
| `McpConfigUtil.getProperty/getPropertyString` | 三级配置读取（`McpConfigUtil.java:38-63`） |

### 4.2 注解契约

| 注解 | 关键属性 | 说明 |
|---|---|---|
| `@McpServer` | `name`、`endpoint` 默认 `/mcp`、`description`、`version`、`type` 默认 `streamableHttp`、`yapiBaseUrl`、`yapiApiBaseUrl` | 标记 MCP Server 类（`annotation/McpServer.java:10-24`） |
| `@McpTool` | `name`、`description` | 标记工具方法 |
| `@McpResource` | `uri`、`name`、`title`、`description`、`mimeType` | 静态资源 |
| `@McpResourceTemplate` | `uriTemplate` 等 | URI 模板资源 |
| `@McpPrompt` | `name`、`title`、`description` | Prompt |
| `@HttpMethod` | `method` 默认 GET、`path`、`produces` | REST 直通路由（`annotation/HttpMethod.java:10-14`） |
| `@Param` | `name`、`title`、`description`、`required` 默认 true、`defaultValue` | 同时驱动 JSON Schema 生成、参数映射与必填校验 |

> `yapiBaseUrl` / `yapiApiBaseUrl` 目前是预留字段，全工程只有声明处，未参与运行逻辑。

### 4.3 HTTP 路由

- 每个 Server 的 `endpoint` 承载 MCP 协议请求。
- `/openapi/*` 为 REST 直通路由，由 `@HttpMethod` 声明。
- `/openapi/health` 为健康检查（`FastHttpServlet.java:58,61-63`），不是根 `/health`。

### 4.4 配置优先级

`McpConfigUtil.getProperty` 的读取顺序：

1. 环境变量 `System.getenv(key)`
2. `McpContext.get(key)`，即请求头或 Fn runtime configuration
3. classpath 中的 `config.properties`

证据：`McpConfigUtil.java:38-52`、`Function.java:105-119`。

注意：`McpConfigUtil` 静态块用 `Objects.requireNonNull(...)` 要求 classpath 必须有 `config.properties`；本子工程 resources 里只有 `version.properties`，所以配置文件必须由使用方工程提供。

### 4.5 Server 发现机制

`ServerRegistry.autoScan()`：

1. 优先读取 `META-INF/mcp-servers` SPI 文件。
2. 文件不存在则扫描整个 classpath（jar + 目录），查找 `@McpServer`。
3. 对每个类调用 `registerServer`：无参构造实例，扫描注解方法，建立 name/endpoint 索引。

证据：`ServerRegistry.java:56-115`、`102-146`、`235-369`。

`META-INF/mcp-servers` 通常由 `aip-mcphelper-maven-plugin` 的 `mcp-package` goal 在打包时扫描 `@McpServer` 自动生成（每行一个全限定类名）；业务工程若不接插件，也可手工提供该文件，或依赖 SDK 的全 classpath 扫描兜底。

## 5. 推荐代码阅读顺序

1. `pom.xml` + `version.properties`：依赖与产物形态。
2. `annotation/` 下 7 个注解：先看“契约”。
3. `model/ServerInfo` → `model/ToolInfo`：数据载体，注意 `executor` 扩展位。
4. `FastMCP` → `core/ServerRegistry` → `core/HttpServer` → `core/McpHandler`：独立模式主线。
5. `Function`：Fn 模式主线及容器级缓存设计。
6. `core/FastHttpServlet` → `core/SchemaGenerator` → `core/McpContext` / `CustomMcpTransportContext` / `McpConfigUtil`。
7. `util/ReflectionUtil`：扫描细节，可后读。
8. 对照 deploy：`DeployService.deploy()` → `FnService.registerFnFunction/registerFnTrigger` → `McpService.probeServer` → `McpMonitorTask`。

## 6. 关键流程

### 6.1 独立模式启动

```text
FastMCP.run(host, port)
  -> autoScan() / registerPackage()
  -> ServerRegistry.autoScan()
       -> 优先 loadFromSpiFile()
       -> 否则遍历 classpath，扫描 jar/目录
       -> registerServer():
            无参构造实例
            scanAnnotations(): @McpTool/@McpResource/@McpResourceTemplate/@McpPrompt/@HttpMethod
  -> new HttpServer(...)
  -> HttpServer.start()
       -> 每个 Server 通过 McpHandler.getHttpServletStatelessServerTransport()
          注册到 endpoint
       -> FastHttpServlet 注册到 /openapi/*
       -> McpTestServletFilter 注册到 /*
       -> tomcat.start()
  -> prettyLog(): 打印 Streamable HTTP 端点
```

证据：`FastMCP.java:73-105,155-182`、`ServerRegistry.java:56-115,235-369`、`HttpServer.java:34-90`。

### 6.2 Fn 模式 MCP 请求处理（主链路）

```text
Fn HTTP 触发器
  -> Function.handleRequest(input, hctx)
       -> GET 直接 405，拒绝 SSE，Allow: POST
       -> headers + Fn runtime configuration 汇总为 CustomMcpTransportContext
       -> getServerRegistry() DCL 单例，首次完成类路径扫描
       -> getServerByEndpoint(requestURL)
            未命中则用 requestURL.endsWith(endpoint) 后缀匹配
       -> getMcpHandler(serverInfo) 按 endpoint 缓存
            首次构建 transport，反射取私有字段 mcpHandler
       -> McpSchema.deserializeJsonRpcMessage(input)
       -> JSONRPCRequest:
            mcpHandler.handleRequest(...).contextWrite(...).block()
            序列化为 JSON 响应
          JSONRPCNotification:
            mcpHandler.handleNotification(...).block()
            返回 202
```

证据：`Function.java:86-168`，特别是 `91-96`（GET 405）、`102-119`（上下文）、`122-140`（Server/Handler 缓存）、`144-158`（JSON-RPC 分发）。

后缀匹配是为了适配 deploy 侧的触发器 source 规则 `/{fnId}{endpoint}`。

### 6.3 工具调用 / Resource / Prompt

工具调用：

```text
McpHandler.getToolSpecifications()
  -> SchemaGenerator.generateSchema(method)
  -> createToolSpecification()
  -> 必填参数校验
  -> McpContext.setContext(...)
  -> convertToParameterType 逐参转换
  -> method.invoke(instance, args)
  -> convertResultToString()
  -> CallToolResult
```

证据：`McpHandler.java:248-457`。

动态工具路径（无 `javaMethod`，例如从外部文档生成）：`getToolSpecifications()` 的 else 分支调用 `toolInfo.getExecutor().apply(arguments)`（`McpHandler.java:277-303`）。

Resource / Template / Prompt 分别在 `McpHandler.java:212-246`、`166-210`、`92-150`。模板 URI 变量通过 `DefaultMcpUriTemplateManager.extractVariableValues()` 提取。

能力位固定开启 tools/resources/prompts，`requestTimeout` 固定 5 分钟（`McpHandler.java:69-82`）。

### 6.4 REST 直通 `/openapi/*`

```text
FastHttpServlet.doGet/doPost/doPut/doDelete
  -> handleRequest(): 去 /openapi 前缀，判断 /health
  -> routeRequest()
       -> findServerByPath(): 精确/前缀匹配
       -> extractToolPath()
       -> findToolByPath(): 按 @HttpMethod.method/path 匹配
  -> executeMethod()
       -> prepareHttpArguments(): query/body/default 绑定
       -> method.invoke(serverInfo.getInstance())
       -> JSON 响应
```

证据：`FastHttpServlet.java:30-226`。

### 6.5 与 `aip-mcphelper-deploy` 的协作

```text
业务工程（依赖本 jar）
  -> 打成 ZIP（含 Dockerfile、metadata.json、conf/config.properties）
  -> aip-mcphelper-deploy:
       DeployService.deploy()
         -> DockerService.buildDocker()
         -> FnService.registerFnFunction()
         -> 每个 endpoint: FnService.registerFnTrigger()
              source=/{fnId}{endpoint}
         -> 保存 mcp_data.json
  -> Fn 容器运行本工程 Function.handleRequest
  -> deploy 侧通过 deployUrl 发送 POST JSON-RPC:
       initialize -> notifications/initialized -> tools/list / tools/call
  -> deploy 侧定时探活，状态回写 mcp_data.json
```

关键设计是一体两面：

- Java 侧 `Function` 对 GET 返回 405。
- Deploy 侧 `McpService` 手写纯 POST JSON-RPC，注释明确说明是为了规避 SDK 客户端无条件开 GET SSE 长连接占用 Fn 容器、引发冷启动与 FD 泄漏。

## 7. 注意事项与已知坑

1. **两套 HTTP 栈、两种实例**：独立模式走 Tomcat（`HttpServer`），Fn 模式绕过 Tomcat 直接由 SDK Handler 处理。Server 实例会被创建两次：`ServerRegistry.registerServer` 的实例供 REST 直通使用，`McpHandler` 又 `newInstance` 一份供 MCP 工具使用，状态不共享。不要在 `@McpServer` 类里用实例字段保存跨请求状态。
2. **强耦合 SDK 内部结构**：`Function.java:70-72` 反射读取 transport 私有字段 `mcpHandler`；MCP SDK 升级（当前 0.17.2）可能导致字段改名而启动失败。
3. **GET 一律 405**（`Function.java:91-96`）：不支持服务端推送和有状态会话；客户端需能降级为纯请求-响应。
4. **`McpContext` 是 ThreadLocal**：工具调用前 `set`（`McpHandler.java:327`），全流程未 `clear`；线程池复用下有泄漏/串值风险。REST 直通路径未设置该上下文。
5. **`McpConfigUtil` 初始化陷阱**：classpath 缺 `config.properties` 会在静态块 `Objects.requireNonNull` 处抛 NPE；使用方工程必须提供。
6. **参数名依赖编译选项**：未加 `@Param` 时用 `Parameter.getName()`（`McpHandler.java:360`、`SchemaGenerator.java:55`、`FastHttpServlet.java:203`），而本工程 `pom.xml` 未开启 `<parameters>true</parameters>`；使用方若也未开启，会拿到 `arg0`，导致 schema 与取值错位。
7. **参数转换能力有限**：`convertToParameterType`（`McpHandler.java:368-457`）只覆盖基本类型、String、数组、List/Collection；复杂 POJO 直接返回 Map，`method.invoke` 会类型不匹配。`SchemaGenerator` 对复杂类型统一返回 `"object"`。
8. **扫描与注册严格**：`scanAnnotations` 只用 `getDeclaredMethods`（`ServerRegistry.java:293`），父类继承的注解方法不扫描；`endpoint` 重复直接抛异常中断整批扫描；SPI 文件任一行 `Class.forName` 失败即终止；SPI 文件存在即短路跳过全类路径扫描；处理器类必须有 public 无参构造。
9. **健康检查路径**：实际是 `/openapi/health`，不是根 `/health`；`uri.substring("openapi".length()+1)` 硬编码前缀，仅适用于 `/openapi/*` 映射。
10. **部署侧耦合方式**：一个 Fn 函数可挂多个 HTTP trigger，每个 endpoint 一个；java 侧靠 `requestURL.endsWith(endpoint)` 兜底匹配。两子工程没有 Maven 依赖关系，耦合方式是“部署包 + HTTP 触发器 + 配置文件”。
11. **可观测性**：Fn 入口大量使用 `System.out.println`（`Function.java:97,100,103,137,165`）而非 slf4j；本地启动横幅同理。线上排障主要依赖 deploy 侧 Syslog 日志。
12. **发布依赖内网 Nexus**：离线环境需提前准备依赖。
13. **双模式行为差异**：独立模式支持 Tomcat Servlet 体系与 REST 直通；Fn 模式不支持。本地能跑通不代表 Fn 模式一定一致，发布前应按 Fn 链路回归验证。

## 8. 相关文档

- [项目总览](../README.md)
- [aip-mcphelper-maven-plugin 子工程文档](../aip-mcphelper-maven-plugin/README.md)
- [aip-mcphelper-deploy 子工程文档](../aip-mcphelper-deploy/README.md)
- [mcp-server-datatime 示例工程文档](../mcp-server-datatime/README.md)
