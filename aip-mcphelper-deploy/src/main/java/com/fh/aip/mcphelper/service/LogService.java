package com.fh.aip.mcphelper.service;

import com.fh.aip.mcphelper.bean.DeployInfo;
import com.fh.aip.mcphelper.bean.DeployStatusEnum;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileUrlResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.util.Assert;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

@Service
public class LogService {

    private static final Logger LOG = LoggerFactory.getLogger(LogService.class);

    @Value("${log.deploy.path}")
    private String deployLogPath;

    @Value("${log.fn.path}")
    private String fnLogPath;

    private final DeployDataService deployDataService;

    public LogService(DeployDataService deployDataService) {
        this.deployDataService = deployDataService;
    }

    public SseEmitter getDeployLogsStream(String deployId) {
        SseEmitter emitter = new SseEmitter(300 * 1000L);
        CompletableFuture.runAsync(() -> {
            try {
                Assert.hasText(deployId, "部署ID不能为空");

                Path logFilePath = getDeployLogFilePath(deployId);
                if (logFilePath == null || !Files.exists(logFilePath)) {
                    emitter.send(SseEmitter.event().data("日志文件不存在"));
                    emitter.complete();
                    return;
                }

                // 用于记录已读取的位置
                long lastPosition = 0;

                // 持续读取日志文件
                while (!Thread.currentThread().isInterrupted()) {
                    try (RandomAccessFile file = new RandomAccessFile(logFilePath.toFile(), "r")) {
                        // 跳过已读取的部分
                        file.seek(lastPosition);

                        String line;
                        while ((line = file.readLine()) != null) {
                            // 使用UTF-8编码解决中文乱码问题
                            String decodedLine = new String(line.getBytes(StandardCharsets.ISO_8859_1), StandardCharsets.UTF_8);
                            emitter.send(SseEmitter.event().data(decodedLine));
                            lastPosition = file.getFilePointer();
                        }
                    }

                    // 检查部署是否已完成
                    DeployInfo deployInfo = deployDataService.getDeployInfo(deployId);
                    if (deployInfo == null) {
                        emitter.complete();
                        break;
                    }
                    if (deployInfo.getStatus() == DeployStatusEnum.SUCCESS ||
                            deployInfo.getStatus() == DeployStatusEnum.FAILED ||
                            deployInfo.getStatus() == DeployStatusEnum.STOP) {
                        emitter.send(SseEmitter.event().data("[部署已完成，状态: " + deployInfo.getStatus() + "]"));
                        emitter.complete();
                        break;
                    }

                    // 等待一段时间再继续读取
                    Thread.sleep(1000);
                }
            } catch (Exception e) {
                LOG.error("实时查看部署日志失败", e);
                try {
                    emitter.send(SseEmitter.event().data("Error: " + e.getMessage()));
                } catch (IOException ignore) {
                }
                emitter.completeWithError(e);
            }
        });
        return emitter;
    }

    public Resource downloadDeployLogs(String deployId) {
        Path logFilePath = getDeployLogFilePath(deployId);
        return getLogResource(deployId, logFilePath);
    }

    private FileUrlResource getLogResource(String id, Path logFilePath) {
        if (!Files.exists(logFilePath)) {
            return null;
        }

        try {
            return new FileUrlResource(logFilePath.toUri().toURL());
        } catch (Exception e) {
            LOG.error("创建日志文件资源失败，ID: {}", id, e);
            return null;
        }
    }

    public Resource downloadFnLogs(String fnId) {
        Path logFilePath = getFnLogFilePath(fnId);
        return getLogResource(fnId, logFilePath);
    }

    private Path getFnLogFilePath(String fnId) {
        return Paths.get(fnLogPath, fnId + ".log");
    }

    /**
     * 获取日志文件路径
     *
     * @param deployId 部署ID
     * @return 日志文件路径
     */
    public Path getDeployLogFilePath(String deployId) {
        return Paths.get(deployLogPath, deployId + ".log");
    }

    /**
     * 清空指定deployId的日志文件内容
     *
     * @param deployId 部署ID
     */
    public void clearDeployLogFile(String deployId) {
        try {
            Path logFilePath = getDeployLogFilePath(deployId);
            if (Files.exists(logFilePath)) {
                // 截断文件，相当于清空内容
                try (RandomAccessFile file = new RandomAccessFile(logFilePath.toFile(), "rw")) {
                    file.setLength(0);
                }
                LOG.info("已清空部署日志文件内容，部署ID: {}", deployId);
            }
        } catch (Exception e) {
            LOG.warn("清空部署日志文件内容失败，部署ID: {}", deployId, e);
        }
    }

    public List<String> getLastFnLogs(String fnId, int count) {
        Path logFilePath = getFnLogFilePath(fnId);
        LOG.debug("日志路径：{}", logFilePath);
        if (Files.exists(logFilePath)) {
            try {
                // 使用BufferedReader并指定UTF-8编码
                try (BufferedReader reader = Files.newBufferedReader(logFilePath, StandardCharsets.UTF_8)) {
                    // 用于存储读取的行
                    LinkedList<String> lines = new LinkedList<>();
                    String line;
                    
                    // 读取所有行
                    while ((line = reader.readLine()) != null) {
                        lines.add(line);
                        // 如果超过了需要的行数，移除最前面的行
                        if (lines.size() > count) {
                            lines.removeFirst();
                        }
                    }
                    
                    return lines;
                }
            } catch (Exception e) {
                LOG.warn("获取函数日志失败，ID: {}", fnId, e);
                throw new RuntimeException("获取函数日志失败: " + e.getMessage());
            }
        } else {
            LOG.warn("函数日志文件不存在，ID: {}，路径：{}", fnId, logFilePath);
        }
        return null;
    }
}
