package com.fh.aip.mcphelper;

import com.fh.aip.mcphelper.core.HttpServer;
import com.fh.aip.mcphelper.core.ServerRegistry;
import com.fh.aip.mcphelper.model.ServerInfo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Properties;

public class FastMCP {
    private static final Logger logger = LoggerFactory.getLogger(FastMCP.class);

    private final ServerRegistry serverRegistry;
    private HttpServer httpServer;
    private String packageName;
    private boolean autoScanEnabled = true;
    private String host = "0.0.0.0";

    public FastMCP() {
        this.serverRegistry = new ServerRegistry();
    }


    public FastMCP(String packageName) {
        this();
        this.packageName = packageName;
    }

    /**
     * 设置主机地址
     */
    public FastMCP setHost(String host) {
        this.host = host;
        return this;
    }

    /**
     * 启用或禁用自动扫描
     */
    public FastMCP setAutoScan(boolean enabled) {
        this.autoScanEnabled = enabled;
        return this;
    }

    /**
     * 注册指定包名
     */
    public void registerPackage(String packageName) {
        serverRegistry.registerPackage(packageName);
    }

    /**
     * 注册单个服务器类
     */
    public void registerServer(Class<?> serverClass) {
        serverRegistry.registerServer(serverClass);
    }

    /**
     * 运行服务器
     */
    public void run(int port) throws Exception {
        run(host, port);
    }

    /**
     * 运行服务器
     */
    public void run(String host, int port) throws Exception {
        // 执行自动扫描（如果不指定包名）
        if (autoScanEnabled && (packageName == null || packageName.isEmpty())) {
            logger.info("Auto scanning for @McpServer annotated classes...");
            serverRegistry.autoScan();
        } else if (packageName != null && !packageName.isEmpty()) {
            // 注册指定包
            logger.info("Scanning package: {}", packageName);
            serverRegistry.registerPackage(packageName);
        }

        // 检查是否有注册的服务器
        if (serverRegistry.getServerCount() == 0) {
            logger.warn("No servers registered. Please check your @McpServer annotations.");
        } else {
            logger.info("Registered {} servers", serverRegistry.getServerCount());
        }

        // 启动HTTP服务器
        httpServer = new HttpServer(host, port, serverRegistry);

        // 添加关闭钩子
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            logger.info("Shutting down FastMCP...");
            if (httpServer != null) {
                httpServer.stop();
            }
        }));

        logger.info("Starting FastMCP on {}:{}", host, port);

        List<ServerInfo> servers = this.serverRegistry.getAllServers().stream().toList();
        prettyLog(servers,host,port);

        httpServer.start();

        // 保持主线程运行
        //keepRunning();
    }

    private void keepRunning() {
        try {
            Thread.currentThread().join();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * 停止服务器
     */
    public void stop() {
        if (httpServer != null) {
            httpServer.stop();
        }
    }

    /**
     * 获取服务器注册表
     */
    public ServerRegistry getServerRegistry() {
        return serverRegistry;
    }

    private static String getHelperVersion() {
//        Package pkg = TomcatUtil.class.getPackage();
//        String version = pkg.getImplementationVersion();
//        return version != null ? version : "1.0.0";

        try (InputStream input = FastMCP.class.getClassLoader().getResourceAsStream("version.properties")) {
            if (input == null) {
                return "1.0.0";
            }
            Properties prop = new Properties();
            prop.load(input);
            return prop.getProperty("version", "1.0.0");
        } catch (IOException e) {
            e.printStackTrace();
            return "1.0.0";
        }
    }

    public static void prettyLog(List<ServerInfo> servers,String host,int port) {
        System.out.println("╭" + "─" + " " + "MCPHelper " + getHelperVersion() + " " + "─".repeat(105 - 18) + "╮");
        System.out.println("|" + " ".repeat(105 - 2) + "|");
        System.out.println("|" + " ".repeat(105 - 2) + "|");
        System.out.println("|      __  __      ___      ___        _  _      ____      _         ___    ____      ___   \s           |");
        System.out.println("|     F  \\\\/  ]   ,\"___\".   F _ \",     FJ  L]    F ___J    FJ        F _ \", F ___J    F _ \", \\s         |");
        System.out.println("|    J |\\\\__/| L  FJ---L]  J `-' |    J |__| L  J |___:   J |       J `-' |J |___:   J `-'(| \\s         |");
        System.out.println("|    | |`--'| | J |   LJ  |  __/F    |  __  |  | _____|  | |       |  __/F| _____|  |  _  L \\s          |");
        System.out.println("|    F L    J J | \\\\___--. F |__/     F L__J J  F L____:  F L_____  F |__/ F L____:  F |_\\\\  L\\s        |");
        System.out.println("|   J__L    J__LJ\\\\_____/FJ__|       J__L  J__LJ________LJ________LJ__|   J________LJ__| \\\\\\\\__L        |");
        System.out.println("|   |__L    J__| J_____F |__L       |__L  J__||________||________||__L   |________||__|  J__|           |");
        System.out.println("|" + " ".repeat(105 - 2) + "|");
        System.out.println("|" + " ".repeat(105 - 2) + "|");
        System.out.println("|" + " ".repeat(105 - 2) + "|");
        System.out.println("|" + " ".repeat(105 - 2) + "|");
        System.out.println("|" + " ".repeat(105 - 2) + "|");
        for (ServerInfo server : servers) {
            String url = "http://%s:%d%s".formatted(host,port,server.getEndpoint());
            System.out.println("|" + " ".repeat(4) + "🖥️" + " " + "Server name:" + " ".repeat(8) + server.getName() + " ".repeat(105 - 28 - server.getName().length() - 1) + "|");
            System.out.println("|" + " ".repeat(4) + "📦" + " " + "Transport:" + " ".repeat(10) + "Streamable-HTTP" + " ".repeat(105 - 28 - 15 - 1) + "|");
            System.out.println("|" + " ".repeat(4) + "🔗" + " " + "Server URL:" + " ".repeat(9) + url + " ".repeat(105 - 28 - url.length() - 1) + "|");
            System.out.println("|" + " ".repeat(4) + "🤝" + " " + "MCP version:" + " ".repeat(8) + server.getVersion() + " ".repeat(105 - 28 - server.getVersion().length() - 1) + "|");
            System.out.println("|" + " ".repeat(105 - 2) + "|");
        }

        System.out.println("|" + " ".repeat(105 - 2) + "|");
        System.out.println("╰" + "─".repeat(103) + "╯");
    }

}
