package com.fh.aip.mcphelper.core;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fh.aip.mcphelper.model.ServerInfo;
import jakarta.servlet.Servlet;
import org.apache.catalina.Context;
import org.apache.catalina.LifecycleException;
import org.apache.catalina.connector.Connector;
import org.apache.catalina.startup.Tomcat;
import org.apache.tomcat.util.descriptor.web.FilterDef;
import org.apache.tomcat.util.descriptor.web.FilterMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.util.*;

public class HttpServer {
    private static final Logger logger = LoggerFactory.getLogger(HttpServer.class);
    private static final ObjectMapper objectMapper = new ObjectMapper();

    private final int port;
    private final String host;
    private final ServerRegistry serverRegistry;

    private Tomcat tomcat;

    public HttpServer(String host, int port, ServerRegistry serverRegistry) {
        this.host = host;
        this.port = port;
        this.serverRegistry = serverRegistry;
    }

    public void start() throws Exception {
        try {
            // 创建Tomcat实例
            tomcat = new Tomcat();
            tomcat.setPort(port);
            tomcat.setHostname(host);

            // 设置基础目录
            String baseDir = createTempDir();
            tomcat.setBaseDir(baseDir);

            // 创建连接器
            Connector connector = new Connector();
            connector.setPort(port);
            connector.setProperty("address", host);
            connector.setAsyncTimeout(3000);
            tomcat.getService().addConnector(connector);
            tomcat.setConnector(connector);

            // 创建上下文
            Context context = tomcat.addContext("", new File(".").getAbsolutePath());

            // 初始化MCP处理器
            // initializeMcpHandlers();
            //初始化所有MCP服务
            for (ServerInfo server : serverRegistry.getAllServers()) {
                System.out.println(server);
                Servlet servlet = McpHandler.getHttpServletStatelessServerTransport(server);
                org.apache.catalina.Wrapper wrapper = context.createWrapper();
                wrapper.setName(server.getName());
                wrapper.setServlet(servlet);
                wrapper.setLoadOnStartup(1);
                wrapper.setAsyncSupported(true);
                context.addChild(wrapper);
                context.addServletMappingDecoded(server.getEndpoint(), server.getName());
            }
            //初始化HTTP服务
            FastHttpServlet servlet = new FastHttpServlet(serverRegistry);
            org.apache.catalina.Wrapper wrapper = context.createWrapper();
            wrapper.setName("mcpServlet");
            wrapper.setServlet(servlet);
            wrapper.setLoadOnStartup(1);
            wrapper.setAsyncSupported(true);
            context.addChild(wrapper);
            context.addServletMappingDecoded("/openapi/*", "mcpServlet");

            var filterDef = new FilterDef();
            filterDef.setFilterClass(McpTestServletFilter.class.getName());
            filterDef.setFilterName(McpTestServletFilter.class.getSimpleName());
            context.addFilterDef(filterDef);

            var filterMap = new FilterMap();
            filterMap.setFilterName(McpTestServletFilter.class.getSimpleName());
            filterMap.addURLPattern("/*");
            context.addFilterMap(filterMap);
            // 启动Tomcat
            tomcat.start();
            logger.info("HTTP Server started on {}:{}", host, port);

        } catch (Exception e) {
            logger.error("Failed to start HTTP server", e);
            throw e;
        }
    }

    private String createTempDir() {
        try {
            File tempDir = new File(System.getProperty("java.io.tmpdir"), "fastmcp-" + System.currentTimeMillis());
            if (!tempDir.exists()) {
                tempDir.mkdirs();
            }
            return tempDir.getAbsolutePath();
        } catch (Exception e) {
            return System.getProperty("java.io.tmpdir");
        }
    }

    public void stop() {
        if (tomcat != null) {
            try {
                tomcat.stop();
                tomcat.destroy();
                logger.info("HTTP Server stopped");
            } catch (LifecycleException e) {
                logger.error("Error stopping HTTP server", e);
            }
        }
    }


}
