package com.fh.aip.mcphelper.core;

import com.fh.aip.mcphelper.annotation.*;
import com.fh.aip.mcphelper.model.*;
import com.fh.aip.mcphelper.util.ReflectionUtil;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.*;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

public class ServerRegistry {
    private static final Logger logger = LoggerFactory.getLogger(ServerRegistry.class);

    private final Map<String, ServerInfo> servers = new ConcurrentHashMap<>();
    private final Map<String, ServerInfo> endpointMap = new ConcurrentHashMap<>();
    private boolean autoScanned = false;

    /**
     * 直接注册ServerInfo（用于动态生成Server，例如从外部文档生成）
     */
    public void registerServerInfo(ServerInfo serverInfo) {
        if (serverInfo == null) {
            throw new IllegalArgumentException("serverInfo is null");
        }
        if (StringUtils.isBlank(serverInfo.getName())) {
            throw new IllegalArgumentException("serverInfo.name is blank");
        }
        if (StringUtils.isBlank(serverInfo.getEndpoint())) {
            throw new IllegalArgumentException("serverInfo.endpoint is blank");
        }

        if (servers.containsKey(serverInfo.getName())) {
            logger.debug("Server already registered: {}", serverInfo.getName());
            return;
        }
        if (endpointMap.containsKey(serverInfo.getEndpoint())) {
            throw new IllegalArgumentException("endpoint already registered: " + serverInfo.getEndpoint());
        }

        servers.put(serverInfo.getName(), serverInfo);
        endpointMap.put(serverInfo.getEndpoint(), serverInfo);
        logger.info("Registered server: {}", serverInfo.getName());
    }

    /**
     * 自动扫描所有带@McpServer注解的类
     */
    public void autoScan() {
        if (autoScanned) {
            return; // 避免重复扫描
        }

        logger.info("Starting auto scan for @McpServer annotated classes...");

        try {
            // 首先尝试从JAR中的SPI文件加载
            if (loadFromSpiFile()) {
                autoScanned = true;
                return;
            }

            logger.info("SPI file not found, falling back to runtime scanning...");

            Set<Class<?>> serverClasses = new HashSet<>();

            // 获取类路径
            String classPath = System.getProperty("java.class.path");
            String[] paths = classPath.split(File.pathSeparator);

            for (String path : paths) {
                if (path.endsWith(".jar")) {
                    scanJarForMcpToolClasses(path, serverClasses);
                } else {
                    scanDirectoryForMcpToolClasses(new File(path), serverClasses);
                }
            }

            for (Class<?> serverClass : serverClasses) {
                registerServer(serverClass);
            }

            autoScanned = true;
            logger.info("Auto scan completed. Registered {} servers", servers.size());

        } catch (Exception e) {
            logger.error("Auto scan failed", e);
            throw new RuntimeException("Auto scan failed", e);
        }
    }

    /**
     * 从JAR中的SPI文件加载服务器信息
     */
    private boolean loadFromSpiFile() {
        try {
            // 尝试从classpath加载SPI文件
            InputStream spiStream = getClass().getClassLoader().getResourceAsStream("META-INF/mcp-servers");
            if (spiStream != null) {
                logger.info("Loading server info from SPI file");
                return parseSpiFile(new BufferedReader(new InputStreamReader(spiStream, StandardCharsets.UTF_8)));
            }
        } catch (Exception e) {
            logger.warn("Failed to load from SPI file, falling back to runtime scanning", e);
        }

        return false;
    }

    /**
     * 解析SPI文件并注册服务器
     */
    private boolean parseSpiFile(BufferedReader reader) throws IOException {
        String line;
        int count = 0;

        while ((line = reader.readLine()) != null) {
            // 跳过空行和注释行
            line = line.trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }

            try {
                // 动态加载类
                Class<?> serverClass = Class.forName(line);

                // 注册服务器
                registerServer(serverClass);
                count++;
            } catch (Exception e) {
                logger.error("Failed to register server from SPI data: " + line, e);
                throw new RuntimeException("Failed to register server from SPI data: " + line, e);
            }
        }

        logger.info("Loaded {} servers from SPI file", count);
        return count > 0;
    }

    private static void scanJarForMcpToolClasses(String jarPath, Set<Class<?>> toolClasses) {
        try (JarFile jarFile = new JarFile(jarPath)) {
            jarFile.stream()
                    .filter(entry -> entry.getName().endsWith(".class"))
                    .map(JarEntry::getName)
                    .map(name -> name.replace("/", ".").replace(".class", ""))
                    .forEach(className -> {
                        tryLoadAndAddClass(className, toolClasses);
                    });
        } catch (IOException e) {
            // 忽略无法读取的JAR文件
        }
    }

    /**
     * 尝试加载类并添加到toolClasses集合中
     */
    private static void tryLoadAndAddClass(String className, Set<Class<?>> toolClasses) {
        try {
            Class<?> clazz = Class.forName(className);
            if (hasMcpServerAnnotation(clazz)) {
                toolClasses.add(clazz);
            }
        } catch (Throwable ignored) {
            // 忽略无法加载的类
        }
    }

    /**
     * 检查类是否有@McpTool注解的方法
     */
    private static boolean hasMcpServerAnnotation(Class<?> clazz) {
        try {
            if (clazz.isAnnotationPresent(McpServer.class)) {
                return true;
            }
        } catch (Exception e) {
            // 忽略无法访问的方法
        }
        return false;
    }

    /**
     * 扫描目录中的类
     */
    private static void scanDirectoryForMcpToolClasses(File directory, Set<Class<?>> toolClasses) {
        if (!directory.exists() || !directory.isDirectory()) {
            return;
        }

        scanDirectoryRecursively(directory, "", toolClasses);
    }

    /**
     * 递归扫描目录
     */
    private static void scanDirectoryRecursively(File directory, String packageName, Set<Class<?>> toolClasses) {
        File[] files = directory.listFiles();
        if (files == null) {
            return;
        }


        for (File file : files) {
            if (file.isDirectory()) {
                String newPackage = packageName.isEmpty() ? file.getName() : packageName + "." + file.getName();
                scanDirectoryRecursively(file, newPackage, toolClasses);
            } else if (file.getName().endsWith(".class")) {
                String className = packageName + "." + file.getName().replace(".class", "");
                tryLoadAndAddClass(className, toolClasses);
            }
        }
    }

    /**
     * 扫描指定包名
     */
    public void registerPackage(String packageName) {
        Set<Class<?>> serverClasses = ReflectionUtil.scanWithReflections(packageName, McpServer.class);
        for (Class<?> serverClass : serverClasses) {
            registerServer(serverClass);
        }
    }

    /**
     * 注册单个服务器类
     */
    public void registerServer(Class<?> serverClass) {
        try {
            McpServer serverAnnotation = serverClass.getAnnotation(McpServer.class);
            if (serverAnnotation == null) {
                return;
            }

            String serverName = serverAnnotation.name().isEmpty() ?
                    serverClass.getSimpleName() : serverAnnotation.name();
            String endpoint = serverAnnotation.endpoint();

            // 检查是否已注册
            if (servers.containsKey(serverName)) {
                logger.debug("Server already registered: {}", serverName);
                return;
            }

            // 检查endpoint是否重复
            if (endpointMap.containsKey(endpoint)) {
                throw new IllegalArgumentException("endpoint already registered: " + endpoint);
            }

            ServerInfo serverInfo = new ServerInfo(
                    serverName,
                    endpoint,
                    serverAnnotation.version(),
                    serverAnnotation.type()
            );

            // 创建实例
            Object instance = serverClass.getDeclaredConstructor().newInstance();
            serverInfo.setInstance(instance);
            serverInfo.setClazz(serverClass);

            // 扫描工具、资源、资源模版
            scanAnnotations(serverClass, serverInfo);

            // 注册服务器
            servers.put(serverName, serverInfo);
            endpointMap.put(endpoint, serverInfo);

            logger.info("Registered server: {}", serverName);

        } catch (Exception e) {
            logger.error("Failed to register server: " + serverClass.getName(), e);
            throw new RuntimeException("Failed to register server: " + serverClass.getName(), e);
        }
    }

    /**
     * 扫描工具、资源、资源模版
     */
    private void scanAnnotations(Class<?> serverClass, ServerInfo serverInfo) {
        List<ToolInfo> tools = new ArrayList<>();
        List<ResourceInfo> resources = new ArrayList<>();
        List<ResourceTemplateInfo> resourceTemplateInfos = new ArrayList<>();
        List<PromptInfo> promptInfos = new ArrayList<>();

        Method[] methods = serverClass.getDeclaredMethods();

        for (Method method : methods) {
            McpTool toolAnnotation = method.getAnnotation(McpTool.class);
            if (toolAnnotation != null) {
                ToolInfo toolInfo = new ToolInfo(
                        toolAnnotation.name().isEmpty() ? method.getName() : toolAnnotation.name(),
                        toolAnnotation.description()
                );

                toolInfo.setJavaMethod(method);

                HttpMethod httpAnnotation = method.getAnnotation(HttpMethod.class);
                if (httpAnnotation != null) {
                    MethodInfo methodInfo = new MethodInfo(
                            httpAnnotation.method(),
                            httpAnnotation.path(),
                            httpAnnotation.produces()
                    );
                    toolInfo.setMethod(methodInfo);
                }

                tools.add(toolInfo);
                continue;
            }

            McpResource resourceAnnotation = method.getAnnotation(McpResource.class);
            if (resourceAnnotation != null) {
                ResourceInfo resourceInfo = new ResourceInfo(
                        resourceAnnotation.uri(),
                        resourceAnnotation.name(),
                        resourceAnnotation.title().isEmpty() ? resourceAnnotation.name() : resourceAnnotation.title(),
                        resourceAnnotation.description(),
                        resourceAnnotation.mimeType()
                );
                resourceInfo.setJavaMethod(method);
                resources.add(resourceInfo);
                continue;
            }

            McpResourceTemplate resourceTemplateAnnotation = method.getAnnotation(McpResourceTemplate.class);
            if (resourceTemplateAnnotation != null) {
                ResourceTemplateInfo resourceTemplateInfo = new ResourceTemplateInfo(
                        resourceTemplateAnnotation.uriTemplate(),
                        resourceTemplateAnnotation.name(),
                        resourceTemplateAnnotation.title().isEmpty() ? resourceTemplateAnnotation.name() : resourceTemplateAnnotation.title(),
                        resourceTemplateAnnotation.description(),
                        resourceTemplateAnnotation.mimeType()
                );
                resourceTemplateInfo.setJavaMethod(method);
                resourceTemplateInfos.add(resourceTemplateInfo);
            }

            McpPrompt promptAnnotation = method.getAnnotation(McpPrompt.class);
            if (promptAnnotation != null) {
                PromptInfo promptInfo = new PromptInfo(
                        promptAnnotation.name(),
                        promptAnnotation.title(),
                        promptAnnotation.description()
                );
                promptInfo.setJavaMethod(method);
                promptInfos.add(promptInfo);
            }
        }
        if (CollectionUtils.isNotEmpty(tools)) {
            serverInfo.setTools(tools);
        }
        if (CollectionUtils.isNotEmpty(resources)) {
            serverInfo.setResources(resources);
        }
        if (CollectionUtils.isNotEmpty(resourceTemplateInfos)) {
            serverInfo.setResourceTemplates(resourceTemplateInfos);
        }
        if (CollectionUtils.isNotEmpty(promptInfos)) {
            serverInfo.setPromptInfos(promptInfos);
        }
    }

    public ServerInfo getServerByName(String name) {
        return servers.get(name);
    }

    public ServerInfo getServerByEndpoint(String endpoint) {
        return endpointMap.get(endpoint);
    }

    public Collection<ServerInfo> getAllServers() {
        return servers.values();
    }

    public Map<String, ServerInfo> getEndpointMap() {
        return endpointMap;
    }

    public int getServerCount() {
        return servers.size();
    }

    public void clear() {
        servers.clear();
        endpointMap.clear();
        autoScanned = false;
    }

}
