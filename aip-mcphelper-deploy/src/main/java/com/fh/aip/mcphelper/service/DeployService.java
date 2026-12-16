package com.fh.aip.mcphelper.service;

import cn.hutool.core.io.FileUtil;
import cn.hutool.core.lang.Assert;
import cn.hutool.core.util.ZipUtil;
import cn.hutool.crypto.SecureUtil;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import cn.hutool.setting.Setting;
import com.fh.aip.mcphelper.bean.*;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.apache.commons.collections4.MapUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.Date;

@Service
public class DeployService {

    private static final Logger LOG = LoggerFactory.getLogger(DeployService.class);

    @Value("${upload.path}")
    private String baseDir;

    @Value("${metadata.file}")
    private String metadataFile;

    @Value("${config.file}")
    private String configFile;

    /** 探活连接超时（秒），与监控任务共用配置 */
    @Value("${mcp.monitor.connect-timeout-seconds:5}")
    private int connectTimeoutSeconds;

    /** 探活请求/初始化超时（秒） */
    @Value("${mcp.monitor.request-timeout-seconds:10}")
    private int requestTimeoutSeconds;

    // 用于存储部署任务的线程池
    private ExecutorService executorService;

    // 用于存储正在运行的部署任务
    private final Map<String, Future<?>> runningTasks = new ConcurrentHashMap<>();

    // 注入其他服务
    private final DockerService dockerService;
    private final FnService fnService;
    private final DeployDataService deployDataService;
    private final CleanupService cleanupService;
    private final McpService mcpService;

    public DeployService(DockerService dockerService,
                         FnService fnService,
                         DeployDataService deployDataService,
                         CleanupService cleanupService,
                         McpService mcpService) {
        this.dockerService = dockerService;
        this.fnService = fnService;
        this.deployDataService = deployDataService;
        this.cleanupService = cleanupService;
        this.mcpService = mcpService;
        // 使用固定大小的线程池替代无限扩展的缓存线程池，避免资源耗尽
        this.executorService = Executors.newFixedThreadPool(
                Math.max(5, Runtime.getRuntime().availableProcessors())
        );
    }

    @PostConstruct
    public void init() {
        // 初始化部署文件路径
        Path path = Paths.get(baseDir);
        if (!Files.exists(path)) {
            try {
                Files.createDirectories(path);
                LOG.info("创建目录: {}", path);
            } catch (IOException e) {
                LOG.error("无法创建目录: {}", path, e);
            }
        }
    }

    @PreDestroy
    public void destroy() {
        // 保存部署信息到文件
        deployDataService.saveDeployData();

        if (executorService != null) {
            executorService.shutdown();
            try {
                if (!executorService.awaitTermination(60, TimeUnit.SECONDS)) {
                    executorService.shutdownNow();
                }
            } catch (InterruptedException e) {
                executorService.shutdownNow();
                Thread.currentThread().interrupt();
            }
        }
    }

    public void deploy(DeployInfo deployInfo) {
        deployInfo.setDeployTime(System.currentTimeMillis());
        String deployId = deployInfo.getDeployId();
        // 将deployId放入MDC，以便logback为每个部署任务创建独立的日志文件
        MDC.put("deployId", deployId);

        LOG.info("开始部署任务，部署ID: {}", deployId);

        deployInfo.setStatus(DeployStatusEnum.RUNNING);
        // 状态变更后保存数据
        deployDataService.saveDeployData();

        try {
            Path unzipPath = Paths.get(deployInfo.getUnzipPath());
            if (!Files.exists(unzipPath)) {
                throw new RuntimeException("未找到解压目录: " + unzipPath);
            }

            MetadataBean metadataBean = deployInfo.getMetadataBean();

            // 构建docker镜像
            String imageName = dockerService.buildDocker(metadataBean, unzipPath);

            // 注册fn云函数
            String fnId = fnService.registerFnFunction(metadataBean, imageName, deployInfo.getConfigMap());

            // 加载已存在的 McpFnInfo（升级场景：同名 fn 复用时 fnId 已存在），用于沿用上一次配置
            McpFnInfo oldMcpFnInfo = mcpService.getMcpFnInfoByFnId(fnId);

            List<ServerInfo> servers = metadataBean.getServers();
            for (ServerInfo serverInfo : servers) {
                // 注册fn云函数触发器
                String deployUrl = fnService.registerFnTrigger(serverInfo, fnId);
                serverInfo.setDeployUrl(deployUrl);
                serverInfo.setFnId(fnId);
            }
            
            // 更新McpFnInfo信息
            McpFnInfo mcpFnInfo = new McpFnInfo();
            mcpFnInfo.setAppId(fnService.getFnMcpAppId());
            mcpFnInfo.setFnId(fnId);
            mcpFnInfo.setMetadataBean(metadataBean);
            mcpFnInfo.setImageName(imageName);
            // 资源参数优先级：上传时用户显式指定 > 已存在 fnId 的上一次值 > metadataBean配置 > 平台默认值
            Integer userMemory = deployInfo.getMemory();
            Integer userTimeout = deployInfo.getTimeout();
            Integer userIdleTime = deployInfo.getIdleTime();
            Integer oldMemory = oldMcpFnInfo != null ? oldMcpFnInfo.getMemory() : null;
            Integer oldTimeout = oldMcpFnInfo != null ? oldMcpFnInfo.getTimeout() : null;
            Integer oldIdleTimeout = oldMcpFnInfo != null ? oldMcpFnInfo.getIdleTimeout() : null;
            mcpFnInfo.setMemory(userMemory != null ? userMemory
                    : (oldMemory != null ? oldMemory
                    : (metadataBean.getMemory() != null ? metadataBean.getMemory() : fnService.getFnFuncMemory())));
            mcpFnInfo.setTimeout(userTimeout != null ? userTimeout
                    : (oldTimeout != null ? oldTimeout
                    : (metadataBean.getTimeout() != null ? metadataBean.getTimeout() : fnService.getFnFuncTimeout())));
            mcpFnInfo.setIdleTimeout(userIdleTime != null ? userIdleTime
                    : (oldIdleTimeout != null ? oldIdleTimeout
                    : (metadataBean.getIdleTimeout() != null ? metadataBean.getIdleTimeout() : fnService.getFnFuncIdleTimeout())));
            // 设置配置信息（使用 LinkedHashMap 保持上传时的配置项顺序）
            // 优先级：本次上传的 configMap > 已存在 fnId 的上一次配置 > 空
            if (deployInfo.getConfigMap() != null && !deployInfo.getConfigMap().isEmpty()) {
                mcpFnInfo.setConfig(new LinkedHashMap<>(deployInfo.getConfigMap()));
            } else if (oldMcpFnInfo != null && oldMcpFnInfo.getConfig() != null) {
                mcpFnInfo.setConfig(new LinkedHashMap<>(oldMcpFnInfo.getConfig()));
            } else {
                mcpFnInfo.setConfig(new LinkedHashMap<>());
            }
            mcpService.saveMcpFnInfo(mcpFnInfo, false);
            LOG.info("保存McpFnInfo信息成功，appId: {}, fnId: {}", fnService.getFnMcpAppId(), fnId);

            // 部署成功后轻量探活（仅 initialize + tools/list 短请求，不走 GET SSE 长连接）
            for (ServerInfo serverInfo : servers) {
                if (mcpService.probeServer(serverInfo,
                        Duration.ofSeconds(connectTimeoutSeconds),
                        Duration.ofSeconds(requestTimeoutSeconds))) {
                    LOG.info("MCP服务器状态检查完成，mcpId: {}, status: {}", serverInfo.getMcpId(), serverInfo.getStatus());
                } else {
                    LOG.warn("MCP服务器探活失败，mcpId: {}", serverInfo.getMcpId());
                }
            }
            mcpService.saveMcpFnData();

            deployInfo.setStatus(DeployStatusEnum.SUCCESS);
            deployInfo.setErrorMsg(null);
            LOG.info("部署任务完成，部署ID: {}", deployId);

            // 状态变更后保存数据
            deployDataService.saveDeployData();
        } catch (Exception e) {
            LOG.error("部署过程中发生错误，部署ID: {}", deployId, e);
            deployInfo.setStatus(DeployStatusEnum.FAILED);
            deployInfo.setErrorMsg(e.getMessage());
            // 状态变更后保存数据
            deployDataService.saveDeployData();
        } finally {
            // 清理MDC
            MDC.remove("deployId");
            runningTasks.remove(deployId);
        }
    }

    public ResultBean<List<Map<String, String>>> previewConfig(MultipartFile multipartFile) {
        String tempDir = null;
        try {
            Path tempPath = Files.createTempDirectory("mcp-preview-");
            tempDir = tempPath.toString();
            LOG.info("创建临时目录: {}", tempDir);
            
            Path zipPath = tempPath.resolve("preview.zip");
            multipartFile.transferTo(zipPath);
            
            ZipUtil.unzip(zipPath.toString(), tempPath.toString());
            
            Path configFilePath = tempPath.resolve("conf").resolve(configFile);
            
            List<Map<String, String>> configList = new ArrayList<>();
            
            if (Files.exists(configFilePath)) {
                // 使用 Hutool Setting,内部使用 LinkedHashMap 保持配置文件中的原始顺序
                Setting setting = new Setting(configFilePath.toString());
                
                // 按原始顺序构建结果列表
                for (Map.Entry<String, String> entry : setting.entrySet()) {
                    Map<String, String> configItem = new HashMap<>();
                    configItem.put("key", entry.getKey());
                    configItem.put("value", entry.getValue());
                    configList.add(configItem);
                }
            }
            
            return ResultBean.success(configList);
        } catch (Exception e) {
            LOG.error("预览配置文件失败", e);
            return ResultBean.failure("预览配置文件失败: " + e.getMessage());
        } finally {
            if (tempDir != null) {
                FileUtil.del(tempDir);
            }
        }
    }

    public ResultBean<String> commitDeploy(MultipartFile multipartFile, Map<String, Object> configMap,
                                         Integer memory, Integer timeout, Integer idleTime) {
        String deployId = UUID.randomUUID().toString();
        // 将deployId放入MDC
        MDC.put("deployId", deployId);

        LOG.info("开始提交部署任务，部署ID: {}", deployId);

        String dirName = deployId;
        String fileName = dirName + ".zip";
        Path path = Paths.get(baseDir, fileName);

        try {
            // 保存为zip
            LOG.info("保存上传文件到: {}", path);
            multipartFile.transferTo(path);

            // 解压zip
            Path unzipPath = Paths.get(baseDir, dirName);
            LOG.info("解压文件到: {}", unzipPath);
            ZipUtil.unzip(path.toString(), unzipPath.toString());

            // 更新配置文件
            Path configFilePath = Paths.get(baseDir, dirName, "conf", configFile);
            updateConfigFile(configFilePath, configMap);

            // 解析metadata文件
            Path metadataFilePath = Paths.get(baseDir, dirName, metadataFile);
            if (!Files.exists(metadataFilePath)) {
                LOG.error("未找到元数据文件: {}", metadataFilePath);
                MDC.remove("deployId");
                return ResultBean.failure("未找到元数据文件: " + metadataFile);
            }

            JSONObject jsonObject = JSONUtil.readJSONObject(metadataFilePath.toFile(), StandardCharsets.UTF_8);
            MetadataBean metadataBean = jsonObject.toBean(MetadataBean.class);
            String author = metadataBean.getAuthor();
            Assert.notNull(author, metadataFile + "中未配置author");

            // 创建部署任务
            DeployInfo deployInfo = new DeployInfo(deployId, metadataBean, configMap, unzipPath.toString());
            deployInfo.setStatus(DeployStatusEnum.NEW);
            // 设置上传时用户指定的资源参数（优先于元数据配置）
            deployInfo.setMemory(memory);
            deployInfo.setTimeout(timeout);
            deployInfo.setIdleTime(idleTime);
            deployDataService.putDeployInfo(deployId, deployInfo);
            // 添加新部署任务后保存数据
            deployDataService.saveDeployData();

            LOG.info("部署任务创建成功，准备启动，部署ID: {}", deployId);
            MDC.remove("deployId");
            startDeploy(deployId);
            return ResultBean.success(deployId);
        } catch (Exception e) {
            LOG.error("服务内部错误，部署ID: {}", deployId, e);
            // 清理可能已经创建的临时文件
            cleanupService.cleanupTempFiles(deployId);
            MDC.remove("deployId");
            return ResultBean.failure("服务内部错误: " + e.getMessage());
        } finally {
            // 删除上传的ZIP文件
            try {
                Files.deleteIfExists(path);
                LOG.info("删除临时ZIP文件: {}", path);
            } catch (IOException ignored) {
                LOG.warn("无法删除临时ZIP文件: {}", path);
            }
        }
    }

    private void updateConfigFile(Path configFilePath, Map<String, Object> configMap) {
        if (MapUtils.isEmpty(configMap)) {
            LOG.info("配置映射为空，跳过配置文件更新");
            return;
        }

        Properties properties = new Properties();
        properties.putAll(configMap);

        // 写入配置文件（手动写入以避免 Properties.store() 自动转义冒号等特殊字符）
        try (BufferedWriter writer = Files.newBufferedWriter(configFilePath, StandardCharsets.UTF_8)) {
            writer.write("# Updated by MCP Helper at " + new Date());
            writer.newLine();
            for (Map.Entry<Object, Object> entry : properties.entrySet()) {
                String key = entry.getKey().toString();
                String value = entry.getValue().toString();
                writer.write(key + "=" + value);
                writer.newLine();
            }
            LOG.info("成功更新配置文件: {}", configFilePath);
        } catch (Exception e) {
            LOG.error("更新配置文件失败: {}", configFilePath, e);
            throw new RuntimeException("更新配置文件" + configFile + "失败: " + e.getMessage(), e);
        }
    }

    public ResultBean<Boolean> startDeploy(String deployId) {
        LOG.info("收到启动部署请求，部署ID: {}", deployId);

        // 检查部署ID是否存在
        DeployInfo deployInfo = deployDataService.getDeployInfo(deployId);
        if (deployInfo == null) {
            LOG.warn("未找到部署任务: {}", deployId);
            return ResultBean.failure("未找到部署任务: " + deployId);
        }

        // 检查任务状态，不能重复启动已经运行的任务
        if (deployInfo.getStatus() == DeployStatusEnum.RUNNING) {
            LOG.warn("部署任务已在运行中: {}", deployId);
            return ResultBean.failure("部署任务已在运行中");
        }

        try {
            // 提交部署任务到线程池执行
            Future<?> future = executorService.submit(() -> {
                String threadName = Thread.currentThread().getName();
                MDC.put("deployId", deployId);
                LOG.info("部署任务开始执行，部署ID: {}", deployId);
                deploy(deployInfo);
                LOG.info("部署任务执行完毕，部署ID: {}", deployId);
                MDC.remove("deployId");
            });

            // 保存任务引用，以便后续可以取消任务
            runningTasks.put(deployId, future);
            LOG.info("部署任务已提交到线程池，部署ID: {}", deployId);
            return ResultBean.success(true);
        } catch (RejectedExecutionException e) {
            LOG.error("线程池拒绝执行部署任务，部署ID: {}", deployId, e);
            return ResultBean.failure("系统繁忙，无法执行部署任务，请稍后重试");
        } catch (Exception e) {
            LOG.error("启动部署任务失败，部署ID: {}", deployId, e);
            return ResultBean.failure("启动部署任务失败: " + e.getMessage());
        }
    }

    public ResultBean<Boolean> stopDeploy(String deployId) {
        LOG.info("收到停止部署请求，部署ID: {}", deployId);

        // 检查部署ID是否存在
        DeployInfo deployInfo = deployDataService.getDeployInfo(deployId);
        if (deployInfo == null) {
            LOG.warn("未找到部署任务: {}", deployId);
            return ResultBean.failure("未找到部署任务: " + deployId);
        }

        // 检查任务是否正在运行
        if (deployInfo.getStatus() != DeployStatusEnum.RUNNING &&
                deployInfo.getStatus() != DeployStatusEnum.NEW) {
            LOG.info("部署任务未在运行状态，当前状态: {}, 部署ID: {}", deployInfo.getStatus(), deployId);
            return ResultBean.success(true);
        }

        if (deployInfo.getStatus() == DeployStatusEnum.NEW) {
            deployInfo.setStatus(DeployStatusEnum.STOP);
            LOG.info("设置部署任务为停止状态，部署ID: {}", deployId);
            // 状态变更后保存数据
            deployDataService.saveDeployData();
            return ResultBean.success(true);
        }

        try {
            // 从运行任务中获取Future并尝试取消
            Future<?> future = runningTasks.get(deployId);
            if (future != null) {
                if (future.isDone()) {
                    // 任务已完成
                    runningTasks.remove(deployId);
                    LOG.info("部署任务已完成，无需停止，部署ID: {}", deployId);
                    return ResultBean.success(true);
                } else {
                    boolean cancelled = future.cancel(true);
                    if (cancelled) {
                        deployInfo.setStatus(DeployStatusEnum.STOP);
                        runningTasks.remove(deployId);
                        LOG.info("成功停止部署任务，部署ID: {}", deployId);
                        // 状态变更后保存数据
                        deployDataService.saveDeployData();
                        return ResultBean.success(true);
                    } else {
                        LOG.warn("停止部署任务失败，部署ID: {}", deployId);
                        return ResultBean.failure("停止部署任务失败");
                    }
                }
            } else {
                LOG.warn("未找到正在运行的部署任务，部署ID: {}", deployId);
                return ResultBean.success(true);
            }
        } catch (Exception e) {
            LOG.error("停止部署任务失败，部署ID: {}", deployId, e);
            return ResultBean.failure("停止部署任务失败: " + e.getMessage());
        }
    }

    public DeployInfo getDeployInfo(String deployId) {
        return deployDataService.getDeployInfo(deployId);
    }

    // 生成 UUID
    public static String nameToUUID(String name) {
        String hash = SecureUtil.sha256(name);
        return hash.substring(0, 8) + "-" +
                hash.substring(8, 12) + "-" +
                hash.substring(12, 16) + "-" +
                hash.substring(16, 20) + "-" +
                hash.substring(20, 32);
    }

}
