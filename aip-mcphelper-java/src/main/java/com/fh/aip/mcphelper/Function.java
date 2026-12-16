package com.fh.aip.mcphelper;

import com.fh.aip.mcphelper.core.CustomMcpTransportContext;
import com.fh.aip.mcphelper.core.McpContext;
import com.fh.aip.mcphelper.core.McpHandler;
import com.fh.aip.mcphelper.core.ServerRegistry;
import com.fh.aip.mcphelper.model.*;
import com.fnproject.fn.api.Headers;
import com.fnproject.fn.api.httpgateway.HTTPGatewayContext;
import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.json.McpJsonMapper;
import io.modelcontextprotocol.server.McpStatelessServerHandler;
import io.modelcontextprotocol.spec.McpSchema;
import jakarta.servlet.Servlet;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class Function {


    private static final McpJsonMapper jsonMapper = McpJsonMapper.getDefault();

    /**
     * 容器级单例：ServerRegistry 扫描（类路径扫描+反射+实例化）成本较高，
     * 每个 fn 容器只需执行一次。此前的每请求扫描会显著拉长请求处理耗时，
     * 增大与客户端 GET SSE 并发到达时的碰撞窗口，导致 fn 额外拉起容器。
     */
    private static volatile ServerRegistry serverRegistry;

    /**
     * 容器级缓存：endpoint -> 已构建好的 McpStatelessServerHandler。
     * transport + 工具 Schema 生成 + mcpHandler 反射提取同样只需执行一次。
     * 本模块为无状态 MCP 服务器，handler 跨请求复用是安全的。
     */
    private static final Map<String, McpStatelessServerHandler> handlerCache = new ConcurrentHashMap<>();

    /**
     * 获取容器级单例的 ServerRegistry（首次调用时完成扫描）
     */
    private static ServerRegistry getServerRegistry() {
        ServerRegistry registry = serverRegistry;
        if (registry == null) {
            synchronized (Function.class) {
                if (serverRegistry == null) {
                    registry = new ServerRegistry();
                    registry.autoScan();
                    serverRegistry = registry;
                } else {
                    registry = serverRegistry;
                }
            }
        }
        return registry;
    }

    /**
     * 获取（或构建并缓存）指定 ServerInfo 对应的 McpStatelessServerHandler
     */
    private static McpStatelessServerHandler getMcpHandler(ServerInfo serverInfo) {
        return handlerCache.computeIfAbsent(serverInfo.getEndpoint(), endpoint -> {
            Servlet transport = McpHandler.getHttpServletStatelessServerTransport(serverInfo);
            try {
                // 通过反射从transport获取mcpHandler
                Field handlerField = transport.getClass().getDeclaredField("mcpHandler");
                handlerField.setAccessible(true);
                return (McpStatelessServerHandler) handlerField.get(transport);
            } catch (NoSuchFieldException | IllegalAccessException e) {
                throw new RuntimeException("无法通过反射获取mcpHandler", e);
            }
        });
    }

    /**
     * fn云函数入口
     *
     * @param input http请求body
     * @param hctx  HTTPGatewayContext
     * @return http响应body
     */
    public String handleRequest(String input, HTTPGatewayContext hctx) {
        // MCP Streamable HTTP 规范允许服务端不支持服务端主动推送（server MAY decline）。
        // 对 GET 直接返回 405：客户端（如 Java SDK 会无条件开 GET SSE 监听）收到 405 后
        // 降级为纯请求-响应模式，避免在 FN 平台上形成永不结束的 SSE 长连接占住容器。
        // 本模块为工具型服务器，无服务端主动推送需求，405 无功能损失。
        if ("GET".equalsIgnoreCase(hctx.getMethod())) {
            hctx.setStatusCode(HttpServletResponse.SC_METHOD_NOT_ALLOWED);
            hctx.setResponseHeader("Allow", "POST");
            hctx.setResponseHeader("Content-Type", "text/plain");
            return "Method Not Allowed: server does not support SSE streams";
        }
        System.out.println("input: " + input);

        String requestURL = hctx.getRequestURL();
        System.out.println("requestURL:" + requestURL);

        Headers headers = hctx.getHeaders();
        System.out.println("headers:" + headers);

        Map<String, List<String>> headersMap = headers.asMap();
        Map<String, Object> context = new HashMap<>();
        for (Map.Entry<String, List<String>> entry : headersMap.entrySet()) {
            String key = entry.getKey();
            List<String> values = entry.getValue();
            if (values.size() == 1) {
                context.put(key, values.get(0));
            } else {
                context.put(key, values);
            }
        }
        hctx.getInvocationContext().getRuntimeContext().getConfiguration().forEach((key, value) -> {
            context.put(key, value);
        });
        CustomMcpTransportContext transportContext = new CustomMcpTransportContext(context);

        // 获取所有mcpserver（容器级缓存，仅首个请求执行扫描）
        ServerRegistry serverRegistry = getServerRegistry();
        ServerInfo serverInfo = serverRegistry.getServerByEndpoint(requestURL);
        if (serverInfo == null) {
            Map<String, ServerInfo> endpointMap = serverRegistry.getEndpointMap();
            for (Map.Entry<String, ServerInfo> entry : endpointMap.entrySet()) {
                if (requestURL.endsWith(entry.getKey())) {
                    serverInfo = entry.getValue();
                    break;
                }
            }
        }

        if (serverInfo == null) {
            throw new RuntimeException("找不到MCPServer");
        }
        System.out.println("serverInfo:" + serverInfo.getName());

        // 获取mcpHandler（容器级缓存，仅首个请求构建transport并反射提取）
        McpStatelessServerHandler mcpHandler = getMcpHandler(serverInfo);

        String result = "";
        try {
            McpSchema.JSONRPCMessage message = McpSchema.deserializeJsonRpcMessage(jsonMapper, input);

            if (message instanceof McpSchema.JSONRPCRequest jsonrpcRequest) {

                McpSchema.JSONRPCResponse jsonrpcResponse = mcpHandler
                        .handleRequest(transportContext, jsonrpcRequest)
                        .contextWrite(ctx -> ctx.put(McpTransportContext.KEY, transportContext))
                        .block();
                result = jsonMapper.writeValueAsString(jsonrpcResponse);
            } else if (message instanceof McpSchema.JSONRPCNotification jsonrpcNotification) {

                mcpHandler.handleNotification(transportContext, jsonrpcNotification)
                        .contextWrite(ctx -> ctx.put(McpTransportContext.KEY, transportContext))
                        .block();
                hctx.setStatusCode(HttpServletResponse.SC_ACCEPTED);
            } else {
                throw new RuntimeException("The server accepts either requests or notifications");
            }
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
        System.out.println("result: " + result);
        hctx.setResponseHeader("Content-Type", "application/json");
        return result;
    }

}
