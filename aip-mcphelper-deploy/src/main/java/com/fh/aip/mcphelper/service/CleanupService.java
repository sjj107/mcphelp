package com.fh.aip.mcphelper.service;

import com.fh.aip.mcphelper.bean.DeployInfo;
import com.fh.aip.mcphelper.bean.McpFnInfo;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.FileTime;
import java.util.*;

@Service
public class CleanupService {
    
    private static final Logger LOG = LoggerFactory.getLogger(CleanupService.class);
    
    @Value("${upload.path}")
    private String baseDir;
    
    @Value("${deploy.retention.days}")
    private int deployRetentionDays;

    @Value("${cleanup.cron}")
    private String cleanupCron;

    // 部署记录保留天数的毫秒数（根据配置动态计算）
    private long retentionDaysMs;

    // MCP 容器清理配置
    @Value("${docker.container.cleanup.enabled:true}")
    private boolean containerCleanupEnabled;

    @Value("${docker.container.cleanup.min-age-hours:24}")
    private long containerCleanupMinAgeHours;

    private final DeployDataService deployDataService;
    private final LogService logService;
    private final DockerService dockerService;
    private final McpFnInfoRepository mcpFnInfoRepository;

    public CleanupService(DeployDataService deployDataService, LogService logService,
                           DockerService dockerService, McpFnInfoRepository mcpFnInfoRepository) {
        this.deployDataService = deployDataService;
        this.logService = logService;
        this.dockerService = dockerService;
        this.mcpFnInfoRepository = mcpFnInfoRepository;
    }


    @PostConstruct
    public void init() {
        // 初始化保留天数的毫秒数
        retentionDaysMs = deployRetentionDays * 24 * 60 * 60 * 1000L;
        LOG.info("部署记录保留天数: {}天 ({}毫秒)", deployRetentionDays, retentionDaysMs);
        LOG.info("清理任务执行时间Cron表达式: {}", cleanupCron);
    }

    /**
     * 根据配置的时间执行清理任务，清理超过保留天数的记录
     */
    @Scheduled(cron = "${cleanup.cron}")
    public void cleanupOldDeployments() {
        LOG.info("开始执行定时清理任务");

        // 重新计算保留天数的毫秒数，确保使用最新配置
        retentionDaysMs = deployRetentionDays * 24 * 60 * 60 * 1000L;

        cleanupOldDeployments(deployDataService.getAllDeployInfos(), retentionDaysMs);

        // 保存清理后的部署信息
        deployDataService.saveDeployData();

        LOG.info("定时清理任务执行完毕");
    }

    /**
     * 定期清理处于 Paused(暂停) / Exited(已退出) 状态、且长期未被 fn 销毁的 MCP 容器。
     * <p>
     * fn 每次处理请求都会拉起 Docker 容器，部分容器在请求结束后未被成功销毁，
     * 通过本任务回收这些泄漏的容器，避免长期堆积占用资源。
     */
    @Scheduled(cron = "${docker.container.cleanup.cron:0 0 2 * * ?}")
    public void cleanupStaleMcpContainers() {
        if (!containerCleanupEnabled) {
            LOG.info("MCP 容器清理未启用，跳过本次执行");
            return;
        }
        // 从已保存的 McpFnInfo 中提取所有 MCP 镜像名称，用于定位 fn 拉起的容器
        Set<String> imageNames = new HashSet<>();
        List<McpFnInfo> allFnInfos = mcpFnInfoRepository.getAllMcpFnInfos();
        if (allFnInfos != null) {
            for (McpFnInfo fnInfo : allFnInfos) {
                if (fnInfo.getImageName() != null && !fnInfo.getImageName().trim().isEmpty()) {
                    imageNames.add(fnInfo.getImageName().trim());
                }
            }
        }
        LOG.info("开始执行 MCP 容器清理任务（镜像数: {}, 最小存活时长: {} 小时）",
                imageNames.size(), containerCleanupMinAgeHours);
        try {
            int count = dockerService.cleanupStaleMcpContainers(imageNames, containerCleanupMinAgeHours, null);
            LOG.info("MCP 容器清理任务执行完毕，共清理 {} 个容器", count);
        } catch (Exception e) {
            LOG.error("MCP 容器清理任务执行失败", e);
        }
    }

    /**
     * 清理临时文件
     *
     * @param deployId 部署ID
     */
    public void cleanupTempFiles(String deployId) {
        try {
            Path unzipPath = Paths.get(baseDir, deployId);
            if (Files.exists(unzipPath)) {
                Files.deleteIfExists(unzipPath);
                LOG.info("清理临时解压目录: {}", unzipPath);
            }
        } catch (IOException e) {
            LOG.warn("清理临时文件失败，部署ID: {}", deployId, e);
        }
    }

    /**
     * 清理过期的部署记录和相关文件
     *
     * @param deployInfos 部署信息映射
     * @param retentionDaysMs 保留天数（毫秒）
     */
    public void cleanupOldDeployments(Map<String, DeployInfo> deployInfos, long retentionDaysMs) {
        long currentTime = System.currentTimeMillis();
        long cutoffTime = currentTime - retentionDaysMs;
        LOG.info("清理截止时间: {} 之前的记录", new Date(cutoffTime));

        // 1. 根据DeployInfo的deployTime清理deployInfos
        List<String> deployIdsToRemove = new ArrayList<>();

        for (Map.Entry<String, DeployInfo> entry : deployInfos.entrySet()) {
            String deployId = entry.getKey();
            DeployInfo deployInfo = entry.getValue();

            // 检查部署时间是否超过指定天数
            if (deployInfo.getDeployTime() < cutoffTime) {
                deployIdsToRemove.add(deployId);
            }
        }

        // 清理符合条件的部署信息
        for (String deployId : deployIdsToRemove) {
            LOG.info("清理过期的部署信息，部署ID: {}", deployId);
            deployInfos.remove(deployId);

            // 同时清理相关的日志文件
            try {
                Path logFilePath = logService.getDeployLogFilePath(deployId);
                if (Files.exists(logFilePath)) {
                    Files.delete(logFilePath);
                    LOG.info("删除日志文件: {}", logFilePath);
                }
            } catch (Exception e) {
                LOG.warn("删除日志文件失败，部署ID: {}", deployId, e);
            }
        }

        // 2. 根据目录修改时间清理unzipPath
        try {
            Path baseDirPath = Paths.get(baseDir);
            if (Files.exists(baseDirPath) && Files.isDirectory(baseDirPath)) {
                Files.list(baseDirPath).forEach(path -> {
                    try {
                        if (Files.isDirectory(path)) {
                            // 检查目录修改时间
                            FileTime lastModifiedTime = Files.getLastModifiedTime(path);
                            long dirLastModified = lastModifiedTime.toMillis();

                            if (dirLastModified < cutoffTime) {
                                // 检查是否为部署目录（目录名应该是UUID格式）
                                String dirName = path.getFileName().toString();
                                try {
                                    UUID.fromString(dirName);  // 验证是否为UUID格式
                                    // 清理目录
                                    cleanupTempFiles(dirName);
                                    LOG.info("清理过期的解压目录: {}", path);
                                } catch (IllegalArgumentException e) {
                                    // 不是UUID格式的目录，跳过
                                    LOG.debug("跳过非部署目录: {}", path);
                                }
                            }
                        }
                    } catch (Exception e) {
                        LOG.warn("检查目录修改时间失败: {}", path, e);
                    }
                });
            }
        } catch (Exception e) {
            LOG.error("清理解压目录失败", e);
        }

        LOG.info("定时清理任务执行完毕，共清理{}条部署记录", deployIdsToRemove.size());
    }


}