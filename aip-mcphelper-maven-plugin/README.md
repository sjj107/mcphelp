# aip-mcphelper-maven-plugin 子工程文档

## 1. 工程定位

`aip-mcphelper-maven-plugin` 是把业务工程**打包并部署成 MCP Server** 的 Maven 插件。

它把原先需要手工完成的几件事自动化了：扫描 `@McpServer` 注解类、生成 SDK 运行时需要的 SPI 索引、生成 `metadata.json`、用内置 `Dockerfile` + `assembly.xml` 打成部署 ZIP，并可直接把 ZIP 上传给 `aip-mcphelper-deploy` 服务完成部署。

| 项 | 值 |
|---|---|
| 坐标 | `com.fh.aip:aip-mcphelper-maven-plugin:0.2.2` |
| packaging | `maven-plugin` |
| JDK | 17（`pom.xml:14-17`） |
| goalPrefix | `mcp`（`pom.xml:102-109`），可按 `mcp:mcp-package`、`mcp:mcp-deploy` 调用 |
| 核心依赖 | `aip-mcphelper-java:0.6.3`、Reflections 0.10.2、Gson 2.8.9、mojo-executor 2.3.0 |
| 发布仓库 | 内网 Nexus `FH-Galaxy` / `FH-Galaxy-snapshot`（`pom.xml:20-29`） |

它在整套工具链中的位置：

```text
业务工程（依赖 aip-mcphelper-java，写 @McpServer/@McpTool）
   │
   ├─ mcp-package  ──> target/<finalName>.zip（Dockerfile + metadata.json + lib/*.jar + conf/）
   │
   └─ mcp-deploy   ──> HTTP: POST {deployUrl}/mcp/deploy/commit → 轮询 /mcp/deploy/info/{id}
                              │
                              └─> aip-mcphelper-deploy → docker build → Fn 函数/触发器
```

与另外两个子工程的关系：

- **对 `aip-mcphelper-java` 是编译依赖**：直接 import `McpServer`、`ServerInfo`（`McpPackageMojo.java:3-4`），并生成 SDK 运行时读取的 `META-INF/mcp-servers` 索引（`ServerRegistry.java:102-108`）。
- **对 `aip-mcphelper-deploy` 只有 HTTP 契约**：无 Maven 依赖，仅调用其 `/mcp/deploy/commit` 与 `/mcp/deploy/info/{id}` 接口。

## 2. 代码结构

```text
src/main/java/com/fh/aip/mcphelper/maven/plugin/
├── McpPackageMojo.java    # goal mcp-package：扫描 + 生成 + 打包 ZIP
└── McpDeployMojo.java     # goal mcp-deploy：上传 ZIP + 轮询部署结果
src/main/resources/
├── Dockerfile             # 打进部署 ZIP 的镜像定义
└── assembly.xml           # 打进部署 ZIP 的装配描述
pom.xml
```

插件自身没有测试代码，也没有 assembly/shade 绑定；工作区根目录的 `aip-mcphelper-maven-plugin.zip` 是分发包（pom 中未声明其生成规则，推断内容为插件 jar + plugin.xml + pom）。

## 3. Goal 说明

### 3.1 `mcp-package`

声明（`McpPackageMojo.java:38`）：

```java
@Mojo(name = "mcp-package", defaultPhase = LifecyclePhase.PACKAGE,
      requiresProject = true, threadSafe = true,
      requiresDependencyResolution = ResolutionScope.RUNTIME)
```

参数：

| 参数 | 默认值 | 必填 | 说明 |
|---|---|---|---|
| `project` | `${project}` | 是 | Maven 项目对象 |
| `outputDirectory` | `${project.build.directory}` | 是 | 产物目录，默认 `target` |
| `classesDirectory` | `${project.build.outputDirectory}` | 是 | 扫描目录，默认 `target/classes` |
| `basedir` | `${project.basedir}` | 是 | 声明但未使用 |
| `memory` | `256` | 否 | 写入 `metadata.json` 的函数内存（MB） |
| `timeout` | `30` | 否 | 写入 `metadata.json` 的超时（秒） |
| `idleTimeout` | `30` | 否 | 写入 `metadata.json` 的空闲超时（秒） |

执行链（`McpPackageMojo.java:91-113`）：

```text
1. maven-compiler-plugin:3.8.1:compile
      硬编码 source/target=17、UTF-8、-parameters
2. 扫描 @McpServer（Reflections，URL 仅 target/classes）
   ├─ 生成 target/classes/META-INF/mcp-servers（每行一个全限定类名）
   └─ 生成 target/metadata.json
3. maven-jar-plugin:3.2.0:jar
      仅打包 **/*.class 与 META-INF/mcp-servers，输出到 target/lib
4. maven-dependency-plugin:2.8:copy-dependencies
      runtime 依赖复制到 target/lib
5. maven-assembly-plugin:3.3.0:single
      用内置 assembly.xml 打 target/<finalName>.zip（appendAssemblyId=false）
```

`metadata.json` 字段（`McpPackageMojo.java:304-322`）：

- 顶层：`name`（artifactId）、`version`、`author`、`organization`、`memory`、`timeout`、`idle_timeout`、`servers`。
- `servers[]`：每个 `@McpServer` 的 `name`（空则取类 simpleName）、`endpoint`、`version`、`type`、`description`。
- `author` / `organization` 取 pom 中第一个 developer，缺失则回退 `fh` / `fh`。

只扫描 `@McpServer`，**不扫描 `@McpTool`**；工具方法由 SDK 在运行时基于加载到的 server 类继续处理。

### 3.2 `mcp-deploy`

声明（`McpDeployMojo.java:25`）：

```java
@Mojo(name = "mcp-deploy", defaultPhase = LifecyclePhase.DEPLOY,
      requiresProject = true, threadSafe = true,
      requiresDependencyResolution = ResolutionScope.NONE)
```

参数：

| 参数 | 默认值 | 必填 | 说明 |
|---|---|---|---|
| `project` | `${project}` | 是 | Maven 项目对象 |
| `outputDirectory` | `${project.build.directory}` | 是 | ZIP 所在目录 |
| `deployUrl` | 无 | **是** | deploy 服务根地址，如 `http://10.1.9.49:18081` |
| `deployConfig` | 无 | 否 | 部署配置 JSON，作为 multipart 字段 `config` 原样发送 |

执行内容（`McpDeployMojo.java:54-175`）：

```text
1. 查找 target/${project.build.finalName}.zip
2. POST {deployUrl}/mcp/deploy/commit
      multipart/form-data：file=<zip>，可选 config=<deployConfig>
3. 从响应 data 取 deployId
4. 每 3 秒轮询 GET {deployUrl}/mcp/deploy/info/{deployId}，最多 120 次
      SUCCESS：打印各 server 的 name 与 deployUrl
      FAILED / 超时：抛异常
```

注意：类注释提到调用 `/start`，但实现只调 `/commit` 并轮询 `/info`；deploy 侧 `commit` 本身会自动启动部署。

## 4. 业务工程接入方式

以 `mcp-server-datatime` 的 `pom.xml` 为例：

```xml
<dependencies>
    <dependency>
        <groupId>com.fh.aip</groupId>
        <artifactId>aip-mcphelper-java</artifactId>
        <version>0.6.3</version>
    </dependency>
</dependencies>

<build>
    <plugins>
        <!-- 跳过默认 maven-deploy-plugin -->
        <plugin>
            <groupId>org.apache.maven.plugins</groupId>
            <artifactId>maven-deploy-plugin</artifactId>
            <configuration><skip>true</skip></configuration>
        </plugin>

        <plugin>
            <groupId>com.fh.aip</groupId>
            <artifactId>aip-mcphelper-maven-plugin</artifactId>
            <version>0.2.2</version>
            <executions>
                <execution>
                    <id>mcp-package</id>
                    <phase>package</phase>
                    <goals><goal>mcp-package</goal></goals>
                </execution>
                <execution>
                    <id>mcp-deploy</id>
                    <phase>deploy</phase>
                    <goals><goal>mcp-deploy</goal></goals>
                    <configuration>
                        <deployUrl>http://10.1.9.49:18081</deployUrl>
                        <!-- <deployConfig>{"key":"value"}</deployConfig> -->
                    </configuration>
                </execution>
            </executions>
        </plugin>
    </plugins>
</build>
```

常用命令：

```bash
mvn clean package                        # 只生成 target/<finalName>.zip
mvn deploy                               # 打包 + 上传部署 + 轮询结果
mvn mcp:mcp-package                      # 直接调用 goal
mvn mcp:mcp-deploy -DdeployUrl=http://10.1.9.49:18081
```

## 5. 部署 ZIP 结构

由内置 `assembly.xml` 决定（`src/main/resources/assembly.xml`），产物 `target/<finalName>.zip`：

```text
<finalName>.zip
├── Dockerfile          # 来自插件资源，基础镜像 fnproject/fn-java-fdk:jre17-1.0.201
├── metadata.json       # 插件生成
├── conf/               # 业务工程 src/main/resources/**（文本转 Unix LF）
│   └── config.properties
└── lib/
    ├── <artifactId>-<version>.jar
    └── <runtime 依赖>.jar
```

Dockerfile 的 `CMD` 是 `com.fh.aip.mcphelper.Function::handleRequest`，即部署到 Fn 后走 SDK 的 Fn 入口，而非独立 Tomcat 模式。

这与 `aip-mcphelper-deploy` 的约定完全对齐：deploy 侧解压 ZIP、读取 `conf/config.properties`、在根目录 `docker build .`、按 `metadata.json` 注册函数与触发器。

两个容易混淆的 ZIP：

- 本文第 5 节的 ZIP：**业务 MCP Server 的部署包**，由插件生成，交给 deploy 服务。
- `aip-mcphelper-deploy-0.2.8-bin.zip`：deploy **管理面**自身的分发包（fat jar + `run.sh` + `conf/`）。

## 6. 构建与发布

```bash
mvn clean install       # 本地安装插件
mvn clean deploy        # 发布到内网 Nexus（distributionManagement）
```

插件内部固定调用：compiler 3.8.1、jar 3.2.0、dependency 2.8、assembly 3.3.0。

## 7. 注意事项与已知坑

1. `mcp-package` 内部会再次执行 compile，且硬编码 Java 17 与 `-parameters`，可能与业务方 pom 的 compiler 配置不一致。
2. `metadata.json` 用 `FileWriter` 写出，未显式指定 UTF-8。
3. `deployUrl` 必填且无默认值；`deployConfig` 作为 multipart 字段 `config` 原样发送，需为合法 JSON。
4. 部署轮询未设置 HTTP connect/read timeout，最坏情况约 6 分钟。
5. 插件只生成 `META-INF/mcp-servers` 索引，不校验 `config.properties` 是否存在；但 SDK 的 `McpConfigUtil` 静态块要求 classpath 必须有该文件，业务工程需自行提供。
6. 示例工程 `mcp-server-datatime` 的 pom 中 `deployUrl` 端口为 `1080`，而 deploy 服务默认端口是 `18081`，实际使用请按部署地址修改。
7. deploy 侧无鉴权、单实例文件仓储、上传仅校验 `.zip` 后缀且解压无路径穿越防护，公网环境请勿直接暴露。

## 8. 相关文档

- [项目总览](../README.md)
- [aip-mcphelper-java 子工程文档](../aip-mcphelper-java/README.md)
- [aip-mcphelper-deploy 子工程文档](../aip-mcphelper-deploy/README.md)
- [示例业务工程 mcp-server-datatime](../mcp-server-datatime/README.md)
