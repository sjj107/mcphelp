# mcp-server-datatime 子工程文档

## 1. 工程定位

`mcp-server-datatime` 是一个**日期/时间 MCP Server 示例工程**，演示如何用 `aip-mcphelper-java` 声明工具、资源和资源模板，并用 `aip-mcphelper-maven-plugin` 打包、部署。

它本身不是框架，而是一套可直接改造的业务模板：源码只有 3 个 Java 类，本地以 Streamable HTTP 运行在 3000 端口，部署到 Fn 后由 `Function.handleRequest` 处理无状态 POST 请求。

| 项 | 值 |
|---|---|
| 坐标 | `com.fh.aip.mcpserver:mcp-server-datetime:1.0-SNAPSHOT`（`pom.xml:6-8`） |
| JDK | 17（`pom.xml:18-19`） |
| 运行依赖 | `com.fh.aip:aip-mcphelper-java:0.6.3`（`pom.xml:24-28`） |
| 构建插件 | `com.fh.aip:aip-mcphelper-maven-plugin:0.2.2`（`pom.xml:42-45`） |
| 开发者 | id=`mcp`、name=`admin`、organization=`fenghuo`（`pom.xml:9-15`，会写入 `metadata.json`） |

注意：目录名 `datatime` 与 artifactId `datetime` 拼写不一致，产物名以 pom 为准：`mcp-server-datetime-1.0-SNAPSHOT.jar` / `.zip`。

## 2. 目录结构

```text
pom.xml
src/main/java/com/fh/aip/mcpserver/
├── Main.java                 # 本地启动入口：FastMCP.run(3000)
├── DateTimeServer.java       # 当前时间工具 + 示例资源/模板
└── TimeConversionServer.java # 秒 ⇄ 日期时间转换工具
src/main/resources/           # 当前为空（实际应放 config.properties）
src/test/java/                # 空，无测试
```

源码树里没有 `Dockerfile`、`metadata.json`、`conf/`：这些由 `mcp-package` goal 在打包阶段生成或从插件资源复制进 ZIP。

## 3. 暴露的 MCP 能力

注解来自 `com.fh.aip.mcphelper.annotation.*`：`@McpServer`、`@McpTool`、`@McpResource`、`@McpResourceTemplate`、`@Param`。工程未使用 `@McpPrompt`。

### 3.1 DateTimeServer

`@McpServer(name="DateTimeServer", endpoint="/mcp/current", description="DateTimeServer")`（`DateTimeServer.java:8`）

| 类型 | 名称 | 说明 |
|---|---|---|
| Tool | `get_current_datetime` | 无参，返回本地时间 `yyyy-MM-dd HH:mm:ss`（`11-18`） |
| Resource | `main.rs` | `uri=file:///project/src/main.rs`，返回固定字符串 `hello world`，**演示用占位内容**，与日期时间无关（`20-27`） |
| ResourceTemplate | `resource` | `uriTemplate=http://resource/{id}`，参数 `id`，原样返回 id（`29-36`） |

### 3.2 TimeConversionServer

`@McpServer(name="TimeConversionServer", endpoint="/mcp/convert", description="TimeConversionServer")`（`TimeConversionServer.java:14`）

| 工具 | 参数 | 返回 | 说明 |
|---|---|---|---|
| `seconds_to_datetime` | `second`（绝对秒数） | `String` | epoch 秒 → 本地日期时间，格式由配置 `dateTimeFormat` 决定（`20-27`） |
| `datetime_to_seconds` | `datetime`（格式 `YYYY-MM-DD HH:MM:SS`） | `long` | 本地日期时间 → epoch 秒（`29-35`） |

两个工具共用静态 `DateTimeFormatter`，在类初始化时读取 `McpConfigUtil.getPropertyString("dateTimeFormat")`（`17-18`）。

## 4. 本地运行

```bash
mvn clean package
mvn dependency:copy-dependencies -DincludeScope=runtime -DoutputDirectory=target/lib
java -cp "target/classes:target/lib/*" com.fh.aip.mcpserver.Main
```

入口 `Main.main()` 调用 `new FastMCP().run(3000)`（`Main.java:5-10`），启动内嵌 Tomcat，扫描 `@McpServer` 并把每个 server 挂到自己的 endpoint：

- `http://localhost:3000/mcp/current`
- `http://localhost:3000/mcp/convert`

传输为 **Streamable HTTP**，不是 stdio。SDK 启动日志会打印端点地址。

**本地运行前必须提供 `config.properties`**：`McpConfigUtil` 静态块要求 classpath 存在该文件，且 `TimeConversionServer` 静态块要求其中有 `dateTimeFormat`。例如放到 `src/main/resources/config.properties`：

```properties
dateTimeFormat=yyyy-MM-dd HH:mm:ss
```

配置读取优先级（SDK `McpConfigUtil`）：环境变量 → `McpContext`（请求头 / Fn runtime config）→ classpath `config.properties`。

## 5. 打包与部署

`pom.xml` 已把插件绑定到生命周期：

| 阶段 | goal | 作用 |
|---|---|---|
| `package` | `mcp-package` | 编译、扫描 `@McpServer`、生成 `META-INF/mcp-servers` 与 `metadata.json`、打部署 ZIP |
| `deploy` | `mcp-deploy` | 上传 ZIP 到 deploy 服务并轮询部署结果 |

命令：

```bash
mvn clean package     # 只打包，产物 target/mcp-server-datetime-1.0-SNAPSHOT.zip
mvn clean deploy      # 打包 + 部署（需 deploy 服务可达）
```

`mcp-deploy` 当前配置的 `deployUrl` 是：

```xml
<deployUrl>http://172.17.54.64:1080</deployUrl>
```

使用时要按实际 deploy 服务地址修改。按本工作区当前部署，`deploy` 服务默认端口是 `18081`，即应改为 `http://10.1.9.49:18081`。

生成的部署 ZIP 结构：

```text
mcp-server-datetime-1.0-SNAPSHOT.zip
├── Dockerfile
├── metadata.json
├── conf/                 # 来自本工程 src/main/resources
│   └── config.properties
└── lib/*.jar
```

`metadata.json` 关键字段：`name=mcp-server-datetime`、`version=1.0-SNAPSHOT`、`author=admin`、`organization=fenghuo`、`servers[]`（两个 server 的 name/endpoint/version/type/description）、`memory=256`、`timeout=30`、`idle_timeout=30`。

部署到 Fn 后，`Function.handleRequest` 对 GET 一律返回 405，只处理无状态 POST；触发器 URL 规则为 `/{fnId}{endpoint}`，即 `/{fnId}/mcp/current` 与 `/{fnId}/mcp/convert`。

## 6. 验证方法

以本机当前部署（deploy `10.1.9.49:18081`、Fn Server `10.1.9.49:18080`）为例：

```bash
# 1. 确认两个服务在线
curl http://10.1.9.49:18080/v2/apps
curl http://10.1.9.49:18081/mcp/config

# 2. 打包并部署（deployUrl 已改对的前提下）
cd /home/xk/data/work/LLM/mcphelp/mcp-server-datatime
mvn clean deploy

# 3. 查已部署函数列表（从 deploy 服务）
curl -X POST http://10.1.9.49:18081/mcp/fn/list \
  -H 'Content-Type: application/json' -d '{}'

# 4. 查 Schema：从返回的 fnId / mcpId 代入
curl http://10.1.9.49:18081/mcp/schema/{fnId}/{mcpId}

# 5. 调用工具
curl -X POST http://10.1.9.49:18081/mcp/tool/call/{fnId}/{mcpId}/get_current_datetime \
  -H 'Content-Type: application/json' -d '{}'

curl -X POST http://10.1.9.49:18081/mcp/tool/call/{fnId}/{mcpId}/seconds_to_datetime \
  -H 'Content-Type: application/json' -d '{"second":0}'
```

管理前端 `http://10.1.9.49:18081/` 也能直接查看函数列表、Schema、调用工具和日志。

## 7. 注意事项与已知坑

1. **必须提供 `config.properties`**：`McpConfigUtil` 静态块 `Objects.requireNonNull` 要求 classpath 存在该文件；`dateTimeFormat` 缺失会使 `TimeConversionServer` 静态初始化失败。当前 `src/main/resources` 为空，本地直接跑 `Main` 会失败。
2. **目录名与 artifactId 不一致**：`datatime` vs `datetime`，产物名以 pom 为准。
3. **`mvn deploy` 会真实部署**：pom 中硬编码了 `deployUrl`，仅本地验证请用 `mvn clean package`。
4. **资源是占位示例**：`DateTimeServer.resource()` 的 Rust 资源与实际能力无关，实际项目应删除或替换。
5. **本地与 Fn 模式行为不同**：本地走 Tomcat + Streamable HTTP（支持 GET）；Fn 模式 GET 返回 405、仅处理 POST，发布前应按 Fn 链路回归验证。
6. 工具方法都加了 `@Param`，避免依赖编译参数名；新增方法时也应加。

## 8. 相关文档

- [项目总览](../README.md)
- [aip-mcphelper-java 子工程文档](../aip-mcphelper-java/README.md)
- [aip-mcphelper-maven-plugin 子工程文档](../aip-mcphelper-maven-plugin/README.md)
- [aip-mcphelper-deploy 子工程文档](../aip-mcphelper-deploy/README.md)
