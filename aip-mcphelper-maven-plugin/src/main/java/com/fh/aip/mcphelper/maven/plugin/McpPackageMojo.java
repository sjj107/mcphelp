package com.fh.aip.mcphelper.maven.plugin;

import com.fh.aip.mcphelper.annotation.McpServer;
import com.fh.aip.mcphelper.model.ServerInfo;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.BuildPluginManager;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugin.descriptor.PluginDescriptor;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.plugins.annotations.ResolutionScope;
import org.apache.maven.project.MavenProject;
import org.codehaus.plexus.component.repository.exception.ComponentLookupException;
import org.reflections.Reflections;
import org.reflections.scanners.Scanners;
import org.reflections.util.ConfigurationBuilder;

import java.io.*;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;

import static org.twdata.maven.mojoexecutor.MojoExecutor.*;

/**
 * Maven插件主类，实现以下功能：
 * 1. 扫描类注解生成JSON文件
 * 2. 使用现有的Dockerfile
 * 3. 将所有产物文件打包成zip包
 */
@Mojo(name = "mcp-package", defaultPhase = LifecyclePhase.PACKAGE, requiresProject = true, threadSafe = true, requiresDependencyResolution = ResolutionScope.RUNTIME)
public class McpPackageMojo extends AbstractMojo {

    @Parameter(defaultValue = "${project}", readonly = true, required = true)
    private MavenProject project;

    @Parameter(defaultValue = "${plugin}", readonly = true)
    private PluginDescriptor plugin;

    @Parameter(defaultValue = "${session}", readonly = true)
    private org.apache.maven.execution.MavenSession mavenSession;

    @Parameter(defaultValue = "${project.build.directory}", readonly = true, required = true)
    private File outputDirectory;

    @Parameter(defaultValue = "${project.build.outputDirectory}", readonly = true, required = true)
    private File classesDirectory;

    @Parameter(defaultValue = "${project.basedir}", readonly = true, required = true)
    private File basedir;

    /**
     * FN函数内存配置，单位MB
     */
    @Parameter(property = "memory", defaultValue = "256")
    private int memory;

    /**
     * FN函数超时时间配置，单位秒
     */
    @Parameter(property = "timeout", defaultValue = "30")
    private int timeout;

    /**
     * FN函数闲置超时时间配置，单位秒
     */
    @Parameter(property = "idleTimeout", defaultValue = "30")
    private int idleTimeout;

    // 存储扫描到的注解信息
    private static class AnnotationInfo {
        public String className;
        public String annotationName;
        public Map<String, Object> annotationValues;

        public AnnotationInfo(String className, String annotationName, Map<String, Object> annotationValues) {
            this.className = className;
            this.annotationName = annotationName;
            this.annotationValues = annotationValues;
        }
    }

    @Override
    public void execute() throws MojoExecutionException, MojoFailureException {
        try {
            getLog().info("开始执行MCP插件打包任务");

            // 1. 使用maven-compiler-plugin编译项目
            compileProjectWithMavenPlugin();

            // 2. 扫描类注解生成JSON文件
            scanAnnotationsAndGenerateJson();

            // 3. 使用maven-jar-plugin打jar
            packageJarWithMavenPlugin();

            // 4. 使用maven-dependency-plugin复制依赖
            copyDependenciesWithMavenPlugin();

            // 5. 使用maven-assembly-plugin创建ZIP包
            createZipPackageWithAssemblyPlugin();

            getLog().info("MCP插件打包任务完成");
        } catch (Exception e) {
            throw new MojoExecutionException("执行MCP插件任务失败", e);
        }
    }

    /**
     * 使用maven-compiler-plugin编译项目
     */
    private void compileProjectWithMavenPlugin() throws MojoExecutionException {
        getLog().info("开始使用maven-compiler-plugin编译项目");

        // 调用maven-compiler-plugin的compile目标
        executeMojo(
                plugin(
                        groupId("org.apache.maven.plugins"),
                        artifactId("maven-compiler-plugin"),
                        version("3.8.1")
                ),
                goal("compile"),
                configuration(
                        //todo
                        element("source", "17"),
                        element("target", "17"),
                        element("encoding", "UTF-8"),
                        element("compilerArgs",
                                element("arg", "-parameters")
                        )
                ),
                executionEnvironment(
                        project,
                        mavenSession,
                        pluginManager()
                )
        );

        getLog().info("项目编译完成");
    }

    /**
     * 使用maven-jar-plugin打jar
     */
    private void packageJarWithMavenPlugin() throws MojoExecutionException {
        getLog().info("开始使用maven-jar-plugin打jar");

        // 确保输出目录存在
        File libDir = new File(outputDirectory, "lib");
        if (!libDir.exists()) {
            libDir.mkdirs();
        }

        // 调用maven-jar-plugin的jar目标，包含class文件和SPI文件
        executeMojo(
                plugin(
                        groupId("org.apache.maven.plugins"),
                        artifactId("maven-jar-plugin"),
                        version("3.2.0") // 更新到较新版本
                ),
                goal("jar"),
                configuration(
                        // 使用includes参数包含编译后的class文件和SPI文件，排除其他资源文件
                        element("includes",
                                element("include", "**/*.class"),
                                element("include", "META-INF/mcp-servers")
                        ),
                        element("outputDirectory", libDir.getAbsolutePath())
                ),
                executionEnvironment(
                        project,
                        mavenSession,
                        pluginManager()
                )
        );

        getLog().info("Jar包创建完成");
    }

    /**
     * 扫描类注解生成JSON文件
     */
    private void scanAnnotationsAndGenerateJson() throws IOException {
        getLog().info("开始扫描类注解并生成JSON文件");

        // 确保输出目录存在
        if (!outputDirectory.exists()) {
            outputDirectory.mkdirs();
        }

        // 添加对项目编译输出目录的扫描
        URL classesUrl = classesDirectory.toURI().toURL();
        URL[] urls = new URL[]{classesUrl};

        // 打印扫描的URL，用于调试
        getLog().info("扫描的URL数量: " + urls.length);
        for (URL url : urls) {
            getLog().info("扫描URL: " + url.toString());
        }
        URLClassLoader classLoader = new URLClassLoader(urls, this.getClass().getClassLoader());

        Reflections reflections = new Reflections(new ConfigurationBuilder()
                .setUrls(urls)
                .setClassLoaders(new ClassLoader[]{classLoader})
                .setScanners(Scanners.TypesAnnotated));

        Set<Class<?>> serverClasses = reflections.getTypesAnnotatedWith(McpServer.class);
        getLog().info("扫描到类数量: " + serverClasses.size());

        // 生成用于打包到JAR中的注解信息文件（只包含类名，SPI格式）
        generateAnnotationInfoFile(serverClasses);
        
        // 生成完整的metadata.json文件（不打包到JAR中）
        generateFullMetadataFile(serverClasses);

        getLog().info("类注解扫描完成");
    }

    /**
     * 生成用于打包到JAR中的注解信息文件
     */
    private void generateAnnotationInfoFile(Set<Class<?>> serverClasses) throws IOException {
        File annotationFile = new File(classesDirectory, "META-INF/mcp-servers");
        if (!annotationFile.getParentFile().exists()) {
            annotationFile.getParentFile().mkdirs();
        }
        
        try (FileWriter writer = new FileWriter(annotationFile)) {
            // 写入类名列表，每行一个类名
            for (Class<?> serverClass : serverClasses) {
                writer.write(serverClass.getName() + "\n");
            }
        }
        
        getLog().info("注解信息文件已生成并放入JAR中: " + annotationFile.getAbsolutePath());
    }

    /**
     * 生成完整的metadata.json文件
     */
    private void generateFullMetadataFile(Set<Class<?>> serverClasses) throws IOException {
        List<ServerInfo> serverInfos = new ArrayList<>();
        for (Class<?> serverClass : serverClasses) {
            McpServer serverAnnotation = serverClass.getAnnotation(McpServer.class);
            if (serverAnnotation == null) {
                continue;
            }
            
            String serverName = serverAnnotation.name().isEmpty() ?
                    serverClass.getSimpleName() : serverAnnotation.name();
            String endpoint = serverAnnotation.endpoint();
            ServerInfo serverInfo = new ServerInfo(
                    serverName,
                    endpoint,
                    serverAnnotation.version(),
                    serverAnnotation.type()
            );
            serverInfo.setDescription(serverAnnotation.description());
            serverInfos.add(serverInfo);
        }
        getLog().info("找到的所有McpServer数量: " + serverInfos.size());

        // 尝试从MavenProject中获取作者信息
        String author = "fh";
        String organization = "fh";
        try {
            // 获取developers信息
            List<?> developers = project.getDevelopers();
            if (developers != null && !developers.isEmpty()) {
                // 假设第一个开发者为主作者
                Object firstDeveloper = developers.get(0);
                // 使用反射获取developer的name属性
                Method getNameMethod = firstDeveloper.getClass().getMethod("getName");
                String developerName = (String) getNameMethod.invoke(firstDeveloper);
                if (developerName != null && !developerName.isEmpty()) {
                    author = developerName;
                } else {
                    getLog().info("无法从Maven项目获取作者信息，使用默认作者: " + author);
                }
                // 使用反射获取developer的organization属性
                Method getOrganizationMethod = firstDeveloper.getClass().getMethod("getOrganization");
                String organizationName = (String) getOrganizationMethod.invoke(firstDeveloper);
                if (organizationName != null && !organizationName.isEmpty()) {
                    organization = organizationName;
                } else {
                    getLog().info("无法从Maven项目获取组织信息，使用默认组织: " + organization);
                }
            } else {
                getLog().info("无法从Maven项目获取作者信息，使用默认作者: " + author);
                getLog().info("无法从Maven项目获取组织信息，使用默认组织: " + organization);
            }
        } catch (Exception e) {
            getLog().info("无法从Maven项目获取作者信息，使用默认作者: " + author);
            getLog().info("无法从Maven项目获取组织信息，使用默认组织: " + organization);
        }

        Map<String, Object> result = new HashMap<>();
        result.put("name", project.getArtifactId());
        result.put("version", project.getVersion());
        result.put("author", author);
        result.put("organization", organization);
        result.put("servers", serverInfos);
        // 添加FN函数配置
        result.put("memory", memory);
        result.put("timeout", timeout);
        result.put("idle_timeout", idleTimeout);

        // 转换为JSON并写入文件
        Gson gson = new GsonBuilder().setPrettyPrinting().create();
        String json = gson.toJson(result);

        File jsonFile = new File(outputDirectory, "metadata.json");
        try (FileWriter writer = new FileWriter(jsonFile)) {
            writer.write(json);
        }

        getLog().info("类注解扫描完成，JSON文件已生成: " + jsonFile.getAbsolutePath());
    }

    /**
     * 使用maven-dependency-plugin复制依赖
     */
    private void copyDependenciesWithMavenPlugin() throws MojoExecutionException {
        getLog().info("开始使用maven-dependency-plugin复制依赖");

        // 确保输出目录存在
        File libDir = new File(outputDirectory, "lib");
        if (!libDir.exists()) {
            libDir.mkdirs();
        }

        try {
            // 调用maven-dependency-plugin的copy-dependencies目标
            getLog().info("使用maven-dependency-plugin的copy-dependencies目标复制依赖");
            executeMojo(
                    plugin(
                            groupId("org.apache.maven.plugins"),
                            artifactId("maven-dependency-plugin"),
                            version("2.8")
                    ),
                    goal("copy-dependencies"),
                    configuration(
                            element("outputDirectory", libDir.getAbsolutePath()),
                            element("overWriteReleases", "false"),
                            element("overWriteSnapshots", "false"),
                            element("overWriteIfNewer", "true")
                    ),
                    executionEnvironment(
                            project,
                            mavenSession,
                            pluginManager()
                    )
            );
            getLog().info("依赖复制完成，输出目录: " + libDir.getAbsolutePath());
        } catch (Exception e) {
            getLog().error("复制依赖时发生错误: " + e.getMessage(), e);
            throw new MojoExecutionException("复制依赖失败", e);
        }
    }

    /**
     * 使用maven-assembly-plugin创建ZIP包
     */
    private void createZipPackageWithAssemblyPlugin() throws MojoExecutionException {
        getLog().info("开始使用maven-assembly-plugin创建ZIP包");

        // 复制Dockerfile到输出目录
        File dockerFile = new File(outputDirectory, "Dockerfile");
        try (InputStream is = getClass().getClassLoader().getResourceAsStream("Dockerfile")) {
            if (is == null) {
                throw new MojoExecutionException("无法从插件资源中找到Dockerfile文件");
            }
            String content = new String(readAllBytes(is), StandardCharsets.UTF_8);
            Files.write(dockerFile.toPath(), content.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new MojoExecutionException("无法复制DockerFile文件到临时目录", e);
        }

        // 创建临时assembly.xml文件
        File assemblyFile = new File(outputDirectory, "assembly.xml");
        try (InputStream is = getClass().getClassLoader().getResourceAsStream("assembly.xml")) {
            if (is == null) {
                throw new MojoExecutionException("无法从插件资源中找到assembly.xml文件");
            }
            // 读取assembly.xml内容并替换Maven属性
            String content = new String(readAllBytes(is), StandardCharsets.UTF_8);
            content = content.replace("${project.build.directory}", project.getBuild().getDirectory());
            content = content.replace("${project.build.finalName}", project.getBuild().getFinalName());

            // 写入修改后的内容到临时文件
            Files.write(assemblyFile.toPath(), content.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new MojoExecutionException("无法复制assembly.xml文件到临时目录", e);
        }

        // 调用maven-assembly-plugin
        executeMojo(
                plugin(
                        groupId("org.apache.maven.plugins"),
                        artifactId("maven-assembly-plugin"),
                        version("3.3.0")
                ),
                goal("single"),
                configuration(
                        element("descriptors",
                                element("descriptor", assemblyFile.getAbsolutePath())
                        ),
                        element("appendAssemblyId", "false")
                ),
                executionEnvironment(
                        project,
                        mavenSession,
                        pluginManager()
                )
        );

        getLog().info("ZIP包创建完成");
    }

    /**
     * 获取BuildPluginManager实例
     */
    private BuildPluginManager pluginManager() throws MojoExecutionException {
        try {
            return (BuildPluginManager) mavenSession.lookup(BuildPluginManager.class.getName());
        } catch (ComponentLookupException e) {
            throw new MojoExecutionException("无法获取BuildPluginManager实例", e);
        }
    }

    /**
     * Java 8兼容的readAllBytes方法
     */
    private byte[] readAllBytes(InputStream inputStream) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        int nRead;
        byte[] data = new byte[1024];
        while ((nRead = inputStream.read(data, 0, data.length)) != -1) {
            buffer.write(data, 0, nRead);
        }
        return buffer.toByteArray();
    }
}