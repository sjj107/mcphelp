package com.fh.aip.mcphelper.core;

import com.fh.aip.mcphelper.annotation.Param;
import io.modelcontextprotocol.spec.McpSchema.JsonSchema;

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.*;

/**
 * 基于方法参数自动生成JSON Schema的工具类
 */
public class SchemaGenerator {

    // 空Schema常量
    private static final JsonSchema EMPTY_SCHEMA = new JsonSchema("object", new HashMap<>(), null, false, null, null);

    /**
     * 基于方法参数自动生成JSON Schema
     *
     * @param method 要分析的方法
     * @return JsonSchema对象
     */
    public static JsonSchema generateSchema(Method method) {
        Parameter[] parameters = method.getParameters();

        if (parameters.length == 0) {
            return EMPTY_SCHEMA;
        }

        // 检查是否只有一个Map<String, Object>参数
        if (parameters.length == 1 && isMapParameter(parameters[0])) {
            // 对于Map参数，我们无法推断具体的schema结构，返回通用object
            return EMPTY_SCHEMA;
        }

        // 对于具体类型参数，生成对应的schema
        return buildSchemaFromParameters(parameters);
    }

    /**
     * 根据参数构建JSON Schema
     */
    private static JsonSchema buildSchemaFromParameters(Parameter[] parameters) {
        Map<String, Object> properties = new LinkedHashMap<>();

        // 构建required列表
        List<String> required = new ArrayList<>();

        // 为每个参数构建属性
        for (Parameter param : parameters) {
            String paramType = getJsonType(param.getType());

            Param paramAnnotation = param.getAnnotation(Param.class);
            String paramName = paramAnnotation != null && !paramAnnotation.name().isEmpty() ? paramAnnotation.name() : param.getName();
            // 直接创建JsonSchema对象，而不是嵌套结构
            Map<String, Object> paramProperties = new HashMap<>();
            paramProperties.put("type", paramType);
            if (paramAnnotation == null) {
                // 每个参数都设为required
                required.add(paramName);
                paramProperties.put("description", "Parameter " + paramName);
            } else {
                paramProperties.put("description", paramAnnotation.description());
                if (paramAnnotation.required()) {
                    required.add(paramName);
                }
                if (!paramAnnotation.defaultValue().isEmpty()) {
                    paramProperties.put("default", convertDefaultValue(paramAnnotation.defaultValue(), param.getType()));
                }
            }


            properties.put(paramName, paramProperties);
        }

        // 返回完整的JsonSchema对象
        return new JsonSchema("object", properties, required, false, null, null);
    }

    private static Object convertDefaultValue(String defaultValue, Class<?> type) {
        if (type == String.class) {
            return defaultValue;
        } else if (type == Integer.class || type == int.class) {
            return Integer.parseInt(defaultValue);
        } else if (type == Long.class || type == long.class) {
            return Long.parseLong(defaultValue);
        } else if (type == Double.class || type == double.class) {
            return Double.parseDouble(defaultValue);
        } else if (type == Boolean.class || type == boolean.class) {
            return Boolean.parseBoolean(defaultValue);
        }
        return defaultValue;
    }

    /**
     * 检查参数是否为Map<String, Object>类型
     */
    private static boolean isMapParameter(Parameter parameter) {
        // 更安全的检查方式
        if (!parameter.getType().equals(Map.class)) {
            return false;
        }

        // 检查泛型参数
        try {
            java.lang.reflect.ParameterizedType paramType =
                    (java.lang.reflect.ParameterizedType) parameter.getParameterizedType();
            java.lang.reflect.Type[] typeArgs = paramType.getActualTypeArguments();

            if (typeArgs.length != 2) {
                return false;
            }

            return typeArgs[0].equals(String.class) &&
                    typeArgs[1].equals(Object.class);
        } catch (Exception e) {
            // 如果无法获取泛型信息，则假设不是我们需要的Map类型
            return false;
        }
    }

    /**
     * 将Java类型转换为JSON类型
     */
    private static String getJsonType(Class<?> javaType) {
        if (javaType == String.class) {
            return "string";
        } else if (isIntegerType(javaType)) {
            return "integer";
        } else if (isFloatingPointType(javaType)) {
            return "number";
        } else if (isBooleanType(javaType)) {
            return "boolean";
        } else if (isArrayOrListType(javaType)) {
            return "array";
        } else {
            // 默认作为字符串处理
            return "object";
        }
    }

    /**
     * 检查是否为整数类型
     */
    private static boolean isIntegerType(Class<?> type) {
        return type == int.class || type == Integer.class ||
                type == long.class || type == Long.class ||
                type == short.class || type == Short.class ||
                type == byte.class || type == Byte.class;
    }

    /**
     * 检查是否为浮点数类型
     */
    private static boolean isFloatingPointType(Class<?> type) {
        return type == double.class || type == Double.class ||
                type == float.class || type == Float.class;
    }

    /**
     * 检查是否为布尔类型
     */
    private static boolean isBooleanType(Class<?> type) {
        return type == boolean.class || type == Boolean.class;
    }

    /**
     * 检查是否为数组或列表类型
     */
    private static boolean isArrayOrListType(Class<?> type) {
        return type.isArray() || type == List.class || type == ArrayList.class;
    }
}