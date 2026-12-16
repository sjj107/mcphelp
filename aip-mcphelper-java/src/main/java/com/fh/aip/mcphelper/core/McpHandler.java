package com.fh.aip.mcphelper.core;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fh.aip.mcphelper.annotation.Param;
import com.fh.aip.mcphelper.model.*;
import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.McpStatelessServerFeatures;
import io.modelcontextprotocol.server.transport.HttpServletStatelessServerTransport;
import io.modelcontextprotocol.spec.McpSchema;
import io.modelcontextprotocol.util.DefaultMcpUriTemplateManager;
import jakarta.servlet.Servlet;
import org.apache.commons.collections4.CollectionUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Array;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.time.Duration;
import java.util.*;

public class McpHandler {
    private static final Logger logger = LoggerFactory.getLogger(McpHandler.class);

    private static final ObjectMapper objectMapper = new ObjectMapper();

    /**
     * 创建Stateless类型Transport
     */
    public static Servlet getHttpServletStatelessServerTransport(ServerInfo serverInfo) {
        // 创建 HTTP Servlet 传输
        HttpServletStatelessServerTransport transport = HttpServletStatelessServerTransport.builder()
                .messageEndpoint(serverInfo.getEndpoint())
                .contextExtractor(req -> {
                            Map<String, Object> map = new HashMap<>();
                            Enumeration<String> headerNames = req.getHeaderNames();
                            while (headerNames.hasMoreElements()) {
                                String headerName = headerNames.nextElement();
                                String header = req.getHeader(headerName);
                                map.put(headerName, header);
                            }
                            return map.isEmpty() ? McpTransportContext.EMPTY : new CustomMcpTransportContext(map);
                        }
                )
                .build();

        try {
            Object serverInstance;
            if (serverInfo.getClazz() != null) {
                serverInstance = serverInfo.getClazz().getDeclaredConstructor().newInstance();
            } else {
                serverInstance = serverInfo.getInstance();
            }

            // tool
            List<McpStatelessServerFeatures.SyncToolSpecification> toolSpecifications = getToolSpecifications(serverInfo, serverInstance);

            // resource
            List<McpStatelessServerFeatures.SyncResourceSpecification> resourceSpecifications = getResourceSpecifications(serverInfo, serverInstance);

            // resource template
            List<McpStatelessServerFeatures.SyncResourceTemplateSpecification> resourceTemplateSpecifications = getResourceTemplateSpecifications(serverInfo, serverInstance);

            // prompt
            List<McpStatelessServerFeatures.SyncPromptSpecification> promptSpecifications = getPromptSpecifications(serverInfo, serverInstance);

            // capabilities
            McpSchema.ServerCapabilities capabilities = McpSchema.ServerCapabilities.builder()
                    .tools(true)
                    .resources(true, true)
                    .prompts(true)
                    .build();

            McpServer.sync(transport)
                    .serverInfo(serverInfo.getName(), serverInfo.getVersion())
                    .capabilities(capabilities)
                    .tools(toolSpecifications)
                    .resources(resourceSpecifications)
                    .resourceTemplates(resourceTemplateSpecifications)
                    .prompts(promptSpecifications)
                    .requestTimeout(Duration.ofMinutes(5L))
                    .build();

            return transport;
        } catch (Exception e) {
            logger.error("创建MCP Server Transport失败", e);
            throw new RuntimeException("创建MCP Server Transport失败", e);
        }
    }

    private static List<McpStatelessServerFeatures.SyncPromptSpecification> getPromptSpecifications(ServerInfo serverInfo, Object serverInstance) {
        List<McpStatelessServerFeatures.SyncPromptSpecification> promptSpecifications = new ArrayList<>();

        if (CollectionUtils.isEmpty(serverInfo.getPromptInfos())) {
            return promptSpecifications;
        }

        for (PromptInfo promptInfo : serverInfo.getPromptInfos()) {
            Method method = promptInfo.getJavaMethod();
            List<McpSchema.PromptArgument> promptArguments = getPromptArguments(method);
            McpSchema.Prompt prompt = new McpSchema.Prompt(promptInfo.getName(), promptInfo.getTitle(), promptInfo.getDescription(), promptArguments);

            McpStatelessServerFeatures.SyncPromptSpecification syncPromptSpecification = new McpStatelessServerFeatures.SyncPromptSpecification(
                    prompt, (content, request) -> {

                Map<String, Object> arguments = request.arguments();
                if (CollectionUtils.isNotEmpty(promptArguments)) {
                    for (McpSchema.PromptArgument promptArgument : promptArguments) {
                        if (promptArgument.required() && !arguments.containsKey(promptArgument.name())) {
                            return new McpSchema.GetPromptResult(promptInfo.getDescription(),
                                    List.of(new McpSchema.PromptMessage(McpSchema.Role.USER, new McpSchema.TextContent("Error: miss required argument - " + promptArgument.name()))));
                        }
                    }
                }

                int length = method.getParameters().length;

                List<McpSchema.PromptMessage> promptMessages = new ArrayList<>();
                try {
                    Object[] args = new Object[length];
                    Parameter[] parameters = method.getParameters();
                    for (int i = 0; i < length; i++) {
                        args[i] = convertToParameterType(parameters[i], arguments);
                    }

                    // 调用注解的方法
                    Object result = method.invoke(serverInstance, args);

                    if (result instanceof String resultStr) {
                        McpSchema.PromptMessage userMessage = new McpSchema.PromptMessage(McpSchema.Role.USER, new McpSchema.TextContent(resultStr));
                        promptMessages.add(userMessage);
                    } else if (result instanceof List list) {
                        if (CollectionUtils.isNotEmpty(list)) {
                            if (list.get(0) instanceof McpSchema.PromptMessage) {
                                promptMessages.addAll(list);
                            }
                        }
                    }
                } catch (Exception e) {
                    logger.error("工具调用失败", e);
                    McpSchema.PromptMessage userMessage = new McpSchema.PromptMessage(McpSchema.Role.USER, new McpSchema.TextContent("Error: " + e.getMessage()));
                    promptMessages.add(userMessage);
                }
                return new McpSchema.GetPromptResult(promptInfo.getDescription(), promptMessages);
            });
            promptSpecifications.add(syncPromptSpecification);
        }
        return promptSpecifications;
    }

    private static List<McpSchema.PromptArgument> getPromptArguments(Method javaMethod) {
        List<McpSchema.PromptArgument> promptArguments = new ArrayList<>();
        Parameter[] parameters = javaMethod.getParameters();
        for (Parameter parameter : parameters) {
            Param paramAnnotation = parameter.getAnnotation(Param.class);
            if (paramAnnotation == null) {
                continue;
            }
            McpSchema.PromptArgument promptArgument = new McpSchema.PromptArgument(paramAnnotation.name(), paramAnnotation.title(), paramAnnotation.description(), paramAnnotation.required());
            promptArguments.add(promptArgument);
        }
        return promptArguments;
    }

    private static List<McpStatelessServerFeatures.SyncResourceTemplateSpecification> getResourceTemplateSpecifications(ServerInfo serverInfo, Object serverInstance) {
        List<McpStatelessServerFeatures.SyncResourceTemplateSpecification> resourceTemplateSpecifications = new ArrayList<>();

        if (CollectionUtils.isEmpty(serverInfo.getResourceTemplates())) {
            return resourceTemplateSpecifications;
        }

        for (ResourceTemplateInfo resourceTemplateInfo : serverInfo.getResourceTemplates()) {
            McpSchema.ResourceTemplate template = McpSchema.ResourceTemplate.builder()
                    .uriTemplate(resourceTemplateInfo.getUriTemplate())
                    .name(resourceTemplateInfo.getName())
                    .title(resourceTemplateInfo.getTitle())
                    .description(resourceTemplateInfo.getDescription())
                    .mimeType(resourceTemplateInfo.getMimeType())
                    .build();

            McpStatelessServerFeatures.SyncResourceTemplateSpecification syncResourceTemplateSpecification = new McpStatelessServerFeatures.SyncResourceTemplateSpecification(
                    template, (exchange, req) -> {
                String resourceResult = null;
                DefaultMcpUriTemplateManager uriTemplateManager = new DefaultMcpUriTemplateManager(resourceTemplateInfo.getUriTemplate());
                Map<String, String> variableValues = uriTemplateManager.extractVariableValues(req.uri());
                Method method = resourceTemplateInfo.getJavaMethod();
                if (method != null) {
                    int length = method.getParameters().length;
                    Object[] args = new Object[length];
                    for (int i = 0; i < length; i++) {
                        Parameter parameter = method.getParameters()[i];
                        Param parameterAnnotation = parameter.getAnnotation(Param.class);
                        String name = parameterAnnotation != null && !parameterAnnotation.name().isEmpty() ? parameterAnnotation.name() : parameter.getName();
                        args[i] = convertToParameterType(variableValues.get(name), parameter.getType());
                    }
                    try {
                        Object result = method.invoke(serverInstance, args);
                        resourceResult = convertResultToString(result);
                    } catch (Exception e) {
                        resourceResult = "Error: " + e.getMessage();
                        logger.error(resourceResult, e);
                    }
                }
                return new McpSchema.ReadResourceResult(List.of(new McpSchema.TextResourceContents(resourceTemplateInfo.getUriTemplate(), resourceTemplateInfo.getMimeType(), resourceResult)));
            });
            resourceTemplateSpecifications.add(syncResourceTemplateSpecification);
        }
        return resourceTemplateSpecifications;
    }

    private static List<McpStatelessServerFeatures.SyncResourceSpecification> getResourceSpecifications(ServerInfo serverInfo, Object serverInstance) {
        List<McpStatelessServerFeatures.SyncResourceSpecification> resourceSpecifications = new ArrayList<>();

        if (CollectionUtils.isEmpty(serverInfo.getResources())) {
            return resourceSpecifications;
        }

        for (ResourceInfo resourceInfo : serverInfo.getResources()) {
            McpSchema.Resource resource = McpSchema.Resource.builder()
                    .uri(resourceInfo.getUri())
                    .name(resourceInfo.getName())
                    .title(resourceInfo.getTitle())
                    .description(resourceInfo.getDescription())
                    .mimeType(resourceInfo.getMimeType())
                    .build();
            McpStatelessServerFeatures.SyncResourceSpecification resourceSpecification = new McpStatelessServerFeatures.SyncResourceSpecification(
                    resource, (exchange, req) -> {
                String resourceResult = "";
                Method method = resourceInfo.getJavaMethod();
                if (method != null) {
                    Object[] args = new Object[method.getParameters().length];
                    try {
                        Object result = method.invoke(serverInstance, args);
                        resourceResult = convertResultToString(result);
                    } catch (Exception e) {
                        resourceResult = "Error: " + e.getMessage();
                        logger.error(resourceResult, e);
                    }
                }
                return new McpSchema.ReadResourceResult(List.of(new McpSchema.TextResourceContents(resourceInfo.getUri(), resourceInfo.getMimeType(), resourceResult)));
            });
            resourceSpecifications.add(resourceSpecification);
        }
        return resourceSpecifications;
    }

    private static List<McpStatelessServerFeatures.SyncToolSpecification> getToolSpecifications(ServerInfo serverInfo, Object instance) {
        List<McpStatelessServerFeatures.SyncToolSpecification> specifications = new ArrayList<>();

        if (CollectionUtils.isEmpty(serverInfo.getTools())) {
            return specifications;
        }

        for (ToolInfo toolInfo : serverInfo.getTools()) {
            String toolName = toolInfo.getName();
            Method method = toolInfo.getJavaMethod();
            if (method != null) {
                // 从方法名获取tool名称
                if (toolName.isEmpty()) {
                    toolName = method.getName();
                }

                // 自动生成JSON Schema
                var inputSchema = SchemaGenerator.generateSchema(method);

                // 创建Tool对象
                McpSchema.Tool tool = McpSchema.Tool.builder()
                        .name(toolName)
                        .description(toolInfo.getDescription())
                        .inputSchema(inputSchema)
                        .build();

                // 创建SyncToolSpecification
                McpStatelessServerFeatures.SyncToolSpecification specification = createToolSpecification(instance, toolInfo, tool, method);
                specifications.add(specification);
            } else {
                var inputSchema = toolInfo.getInputSchema();
                if (inputSchema == null) {
                    inputSchema = new McpSchema.JsonSchema("object", new HashMap<>(), null, false, null, null);
                }

                McpSchema.Tool tool = McpSchema.Tool.builder()
                        .name(toolName)
                        .description(toolInfo.getDescription())
                        .inputSchema(inputSchema)
                        .build();

                specifications.add(new McpStatelessServerFeatures.SyncToolSpecification(tool, (mcpTransportContext, callToolRequest) -> {
                    if (mcpTransportContext instanceof CustomMcpTransportContext customMcpTransportContext) {
                        McpContext.setContext(customMcpTransportContext.getContext());
                    }
                    try {
                        if (toolInfo.getExecutor() == null) {
                            return new McpSchema.CallToolResult(List.of(new McpSchema.TextContent("Error: tool executor is not configured")), true);
                        }
                        String result = toolInfo.getExecutor().apply(callToolRequest.arguments());
                        return new McpSchema.CallToolResult(List.of(new McpSchema.TextContent(convertResultToString(result))), false);
                    } catch (Exception e) {
                        logger.error("工具调用失败", e);
                        return new McpSchema.CallToolResult(List.of(new McpSchema.TextContent("Error: " + e.getMessage())), true);
                    }
                }));
            }

        }

        return specifications;
    }

    private static McpStatelessServerFeatures.SyncToolSpecification createToolSpecification(Object instance, ToolInfo toolInfo, McpSchema.Tool tool, Method method) {
        return new McpStatelessServerFeatures.SyncToolSpecification(tool, (mcpTransportContext, callToolRequest) -> {

            // 参数校验
            List<String> requireds = tool.inputSchema().required();

            Map<String, Object> arguments = callToolRequest.arguments();
            if (CollectionUtils.isNotEmpty(requireds)) {
                for (String required : requireds) {
                    if (!arguments.containsKey(required)) {
                        return new McpSchema.CallToolResult(List.of(new McpSchema.TextContent("Error: miss required argument - " + required)), true);
                    }
                }
            }

            if (mcpTransportContext instanceof CustomMcpTransportContext customMcpTransportContext) {
                McpContext.setContext(customMcpTransportContext.getContext());
            }

            int length = method.getParameters().length;

            try {
                Object[] args = new Object[length];
//                                    arguments.values().toArray(args);
                Parameter[] parameters = method.getParameters();
                for (int i = 0; i < length; i++) {
                    args[i] = convertToParameterType(parameters[i], arguments);
                }

                // 调用注解的方法
                Object result = method.invoke(instance, args);

                return new McpSchema.CallToolResult(List.of(new McpSchema.TextContent(convertResultToString(result))), false);
            } catch (Exception e) {
                logger.error("工具调用失败", e);
                return new McpSchema.CallToolResult(List.of(new McpSchema.TextContent("Error: " + e.getMessage())), true);
            }
        });
    }

    private static Object convertToParameterType(Parameter parameter, Map<String, Object> arguments) {
        Param paramAnnotation = parameter.getAnnotation(Param.class);
        if (paramAnnotation != null) {
            Object object = arguments.get(paramAnnotation.name());
            if (object == null) {
                object = paramAnnotation.defaultValue();
            }
            return convertToParameterType(object, parameter.getType());
        } else {
            Object object = arguments.get(parameter.getName());
            if (object != null) {
                return convertToParameterType(object, parameter.getType());
            }
        }
        return null;
    }

    private static Object convertToParameterType(Object object, Class<?> targetType) {
        if (object == null) {
            return getDefaultValueForType(targetType);
        }
        // 类型匹配
        if (targetType.isInstance(object)) {
            return object;
        }
        // 基本类型、包装类型转换
        if (targetType == int.class || targetType == Integer.class) {
            if (object instanceof Number) {
                return ((Number) object).intValue();
            } else if (object instanceof String) {
                try {
                    return Integer.parseInt((String) object);
                } catch (NumberFormatException e) {
                    return targetType == int.class ? 0 : null;
                }
            }
        } else if (targetType == long.class || targetType == Long.class) {
            if (object instanceof Number) {
                return ((Number) object).longValue();
            } else if (object instanceof String) {
                try {
                    return Long.parseLong((String) object);
                } catch (NumberFormatException e) {
                    return targetType == long.class ? 0L : null;
                }
            }
        } else if (targetType == double.class || targetType == Double.class) {
            if (object instanceof Number) {
                return ((Number) object).doubleValue();
            } else if (object instanceof String) {
                try {
                    return Double.parseDouble((String) object);
                } catch (NumberFormatException e) {
                    return targetType == double.class ? 0.0 : null;
                }
            }
        } else if (targetType == float.class || targetType == Float.class) {
            if (object instanceof Number) {
                return ((Number) object).floatValue();
            } else if (object instanceof String) {
                try {
                    return Float.parseFloat((String) object);
                } catch (NumberFormatException e) {
                    return targetType == float.class ? 0.0f : null;
                }
            }
        } else if (targetType == boolean.class || targetType == Boolean.class) {
            if (object instanceof Boolean) {
                return object;
            } else if (object instanceof String) {
                return Boolean.parseBoolean((String) object);
            }
        } else if (targetType == String.class) {
            return object.toString();
        } else if (targetType.isArray()) {
            if (object instanceof Collection<?> collection) {
                Class<?> componentType = targetType.getComponentType();
                Object[] array = (Object[]) Array.newInstance(componentType, collection.size());
                int index = 0;
                for (Object item : collection) {
                    array[index++] = convertToParameterType(item, componentType);
                }
                return array;
            } else if (object.getClass().isArray()) {
                Class<?> componentType = targetType.getComponentType();
                Object[] sourceArray = (Object[]) object;
                Object[] destArray = (Object[]) Array.newInstance(componentType, sourceArray.length);
                for (int i = 0; i < sourceArray.length; i++) {
                    destArray[i] = convertToParameterType(sourceArray[i], componentType);
                }
                return destArray;
            }
        } else if (List.class.isAssignableFrom(targetType)) {
            if (object instanceof Collection<?> collection) {
                List<Object> list = new ArrayList<>();
                list.addAll(collection);
                return list;
            } else if (object.getClass().isArray()) {
                List<Object> list = new ArrayList<>();
                Object[] sourceArray = (Object[]) object;
                list.addAll(Arrays.asList(sourceArray));
                return list;
            }
        }
        // 默认返回原值
        return object;
    }

    private static Object getDefaultValueForType(Class<?> type) {
        if (!type.isPrimitive()) {
            return null;
        }
        if (type == int.class) {
            return 0;
        }
        if (type == long.class) {
            return 0L;
        }
        if (type == double.class) {
            return 0.0;
        }
        if (type == float.class) {
            return 0.0f;
        }
        if (type == boolean.class) {
            return false;
        }
        if (type == char.class) {
            return '\0';
        }
        if (type == byte.class) {
            return (byte) 0;
        }
        if (type == short.class) {
            return (short) 0;
        }
        return null;
    }

    private static String convertResultToString(Object result) {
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
}
