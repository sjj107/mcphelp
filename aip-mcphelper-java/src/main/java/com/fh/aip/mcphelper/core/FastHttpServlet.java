package com.fh.aip.mcphelper.core;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fh.aip.mcphelper.annotation.Param;
import com.fh.aip.mcphelper.model.MethodInfo;
import com.fh.aip.mcphelper.model.ServerInfo;
import com.fh.aip.mcphelper.model.ToolInfo;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.HashMap;
import java.util.Map;

public class FastHttpServlet extends HttpServlet {
    private static final Logger logger = LoggerFactory.getLogger(FastHttpServlet.class);
    private static final ObjectMapper objectMapper = new ObjectMapper();
    private final ServerRegistry serverRegistry;

    public FastHttpServlet(ServerRegistry serverRegistry) {
        this.serverRegistry = serverRegistry;
    }

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        handleRequest(request, response);
    }

    @Override
    protected void doPost(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        handleRequest(request, response);
    }

    @Override
    protected void doPut(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        handleRequest(request, response);
    }

    @Override
    protected void doDelete(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        handleRequest(request, response);
    }

    private void handleRequest(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        try {
            String uri = request.getRequestURI();
            uri = uri.substring("openapi".length() + 1);
            String method = request.getMethod();
            // 健康检查端点
            if ("/health".equals(uri)) {
                sendJsonResponse(response, HttpServletResponse.SC_OK, "{\"status\":\"healthy\"}");
                return;
            }

            // 路由请求
            routeRequest(request, response, uri, method);

        } catch (Exception e) {
            logger.error("Error handling HTTP request", e);
            sendErrorResponse(response, HttpServletResponse.SC_INTERNAL_SERVER_ERROR,
                    "Internal Server Error: " + e.getMessage());
        }
    }

    private void routeRequest(HttpServletRequest request, HttpServletResponse response,
                              String uri, String httpMethod) throws IOException {

        // 查找匹配的服务器
        ServerInfo serverInfo = findServerByPath(uri);
        if (serverInfo == null) {
            sendErrorResponse(response, HttpServletResponse.SC_NOT_FOUND, "Server not found");
            return;
        }

        // 提取工具路径
        String toolPath = extractToolPath(uri, serverInfo.getEndpoint());
        if (toolPath == null) {
            sendErrorResponse(response, HttpServletResponse.SC_NOT_FOUND, "Server method path not found");
            return;
        }

        String accept = request.getHeader("Accept");
        // 查找匹配的工具
        ToolInfo toolInfo = findToolByPath(serverInfo, toolPath, httpMethod, accept);
        if (toolInfo == null) {
            sendErrorResponse(response, HttpServletResponse.SC_NOT_FOUND, "Server method not found");
            return;
        }

        // 执行工具方法
        executeMethod(request, response, serverInfo, toolInfo);
    }

    private ServerInfo findServerByPath(String path) {
        // 精确匹配
        ServerInfo serverInfo = serverRegistry.getServerByEndpoint(path);
        if (serverInfo != null) {
            return serverInfo;
        }

        // 前缀匹配
        for (ServerInfo info : serverRegistry.getAllServers()) {
            if (!info.getEndpoint().isEmpty() && path.startsWith(info.getEndpoint())) {
                return info;
            }
        }

        return null;
    }

    private String extractToolPath(String fullPath, String endpoint) {
        if (fullPath.equals(endpoint)) {
            return "";
        }
        if (fullPath.startsWith(endpoint + "/")) {
            return fullPath.substring(endpoint.length());
        }
        return null;
    }

    private ToolInfo findToolByPath(ServerInfo serverInfo, String toolPath, String httpMethod, String accept) {
        if (serverInfo.getTools() == null) {
            return null;
        }

        for (ToolInfo toolInfo : serverInfo.getTools()) {
            if (toolInfo.getMethod() != null) {
                MethodInfo methodInfo = toolInfo.getMethod();
                if (methodInfo.getMethod().equalsIgnoreCase(httpMethod)) {
                    String methodPath = methodInfo.getPath();
                    if (toolPath.isEmpty() && methodPath.isEmpty()) {
                        return toolInfo;
                    }
                    if (toolPath.equals(methodPath)) {
                        return toolInfo;
                    }
                }
            }
        }

        return null;
    }

    private void executeMethod(HttpServletRequest request, HttpServletResponse response,
                               ServerInfo serverInfo, ToolInfo toolInfo) throws IOException {
        try {
            Method method = toolInfo.getJavaMethod();
            Object instance = serverInfo.getInstance();

            // 准备参数
            Object[] args = prepareHttpArguments(method, request);

            // 调用方法
            Object result = method.invoke(instance, args);

            // 处理结果
            String resultString = convertResultToString(result);

            sendJsonResponse(response, HttpServletResponse.SC_OK, resultString);

        } catch (Exception e) {
            logger.error("Error executing tool: " + toolInfo.getName(), e);
            sendErrorResponse(response, HttpServletResponse.SC_INTERNAL_SERVER_ERROR,
                    "Error executing tool: " + e.getMessage());
        }
    }

    private Object[] prepareHttpArguments(Method method, HttpServletRequest request)
            throws IOException {
        Parameter[] parameters = method.getParameters();
        Object[] args = new Object[parameters.length];

        // 解析查询参数
        Map<String, String> queryParams = new HashMap<>();
        request.getParameterMap().forEach((key, values) -> {
            if (values != null && values.length > 0) {
                queryParams.put(key, values[0]);
            }
        });

        // 解析请求体（对于POST等方法）
        String requestBody = null;
        if ("POST".equalsIgnoreCase(request.getMethod()) ||
                "PUT".equalsIgnoreCase(request.getMethod())) {
            requestBody = getRequestBody(request);
        }

        for (int i = 0; i < parameters.length; i++) {
            Parameter param = parameters[i];
            Param paramAnnotation = param.getAnnotation(Param.class);

            String paramName = paramAnnotation != null && !paramAnnotation.name().isEmpty() ? paramAnnotation.name() : param.getName();

            // 从查询参数中获取
            if (queryParams.containsKey(paramName)) {
                args[i] = convertStringToType(queryParams.get(paramName), param.getType());
            }
            // 从请求体中获取（如果是POST/PUT等）
            else if (requestBody != null && !requestBody.isEmpty() && isRequestBodyParameter(param)) {
                try {
                    args[i] = objectMapper.readValue(requestBody, param.getType());
                } catch (Exception e) {
                    args[i] = requestBody;
                }
            }
            // 使用默认值
            else if (paramAnnotation != null && !paramAnnotation.defaultValue().isEmpty()) {
                args[i] = convertStringToType(paramAnnotation.defaultValue(), param.getType());
            } else {
                args[i] = getDefaultValue(param.getType());
            }
        }

        return args;
    }

    private String getRequestBody(HttpServletRequest request) throws IOException {
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = request.getReader().readLine()) != null) {
            sb.append(line);
        }
        return sb.toString();
    }

    private boolean isRequestBodyParameter(Parameter param) {
        return !param.getType().isPrimitive() &&
                !param.getType().getName().startsWith("java.lang");
    }

    private Object convertStringToType(String value, Class<?> type) {
        if (value == null) {
            return null;
        }

        if (type == String.class) {
            return value;
        } else if (type == Integer.class || type == int.class) {
            return Integer.parseInt(value);
        } else if (type == Long.class || type == long.class) {
            return Long.parseLong(value);
        } else if (type == Double.class || type == double.class) {
            return Double.parseDouble(value);
        } else if (type == Boolean.class || type == boolean.class) {
            return Boolean.parseBoolean(value);
        } else if (type == Float.class || type == float.class) {
            return Float.parseFloat(value);
        }
        return value;
    }

    private Object getDefaultValue(Class<?> type) {
        if (type == String.class) {
            return "";
        } else if (type == Integer.class || type == int.class) {
            return 0;
        } else if (type == Long.class || type == long.class) {
            return 0L;
        } else if (type == Double.class || type == double.class) {
            return 0.0;
        } else if (type == Boolean.class || type == boolean.class) {
            return false;
        } else if (type == Float.class || type == float.class) {
            return 0.0f;
        }
        return null;
    }

    private String convertResultToString(Object result) {
        if (result == null) {
            return "";
        }
        if (result instanceof String) {
            return (String) result;
        }
        try {
            return objectMapper.writeValueAsString(result);
        } catch (Exception e) {
            return result.toString();
        }
    }

    private void sendJsonResponse(HttpServletResponse response, int status, String content)
            throws IOException {
        response.setStatus(status);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write(content);
    }

    private void sendErrorResponse(HttpServletResponse response, int status, String message)
            throws IOException {
        String content = String.format("{\"error\":\"%s\"}", message);
        sendJsonResponse(response, status, content);
    }
}
