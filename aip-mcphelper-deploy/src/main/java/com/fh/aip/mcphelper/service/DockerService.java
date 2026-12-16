package com.fh.aip.mcphelper.service;

import com.fh.aip.mcphelper.bean.MetadataBean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Service
public class DockerService {

    private static final Logger LOG = LoggerFactory.getLogger(DockerService.class);

    /**
     * 构建Docker镜像
     *
     * @param metadataBean 元数据信息
     * @param unzipPath    解压路径
     * @return 镜像名称
     */
    public String buildDocker(MetadataBean metadataBean, Path unzipPath) {
        String imageName = buildImageName(metadataBean);
        LOG.info("开始构建Docker镜像: {}", imageName);

        Process process = null;
        try {
            // 创建 ProcessBuilder 对象
            ProcessBuilder processBuilder = new ProcessBuilder("docker", "build", "-t", imageName, ".");
            processBuilder.directory(unzipPath.toFile());
            // 合并标准输出和错误输出
            processBuilder.redirectErrorStream(true);

            process = processBuilder.start();

            // 读取输出
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    LOG.info("[Docker] {}", line);
                }
            }

            int exitCode = process.waitFor();
            LOG.info("Docker构建退出码: {}", exitCode);

            if (exitCode != 0) {
                throw new RuntimeException("Docker镜像构建失败，退出码: " + exitCode);
            }

            LOG.info("Docker镜像构建成功: {}", imageName);
            return imageName;
        } catch (Exception e) {
            LOG.error("Docker镜像构建失败: {}", imageName, e);
            throw new RuntimeException("Docker镜像构建失败: " + e.getMessage(), e);
        } finally {
            // 确保 Process 资源被释放
            if (process != null && process.isAlive()) {
                process.destroy();
                try {
                    // 等待进程终止，最多等待5秒
                    if (!process.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)) {
                        // 如果进程仍未终止，强制终止
                        process.destroyForcibly();
                    }
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    process.destroyForcibly();
                }
            }
        }
    }

    /**
     * 构建Docker镜像名称
     *
     * @param metadataBean 元数据信息
     * @return 镜像名称
     */
    private String buildImageName(MetadataBean metadataBean) {
        String organization = sanitizeComponent(metadataBean.getOrganization(), "org");
        String author = sanitizeComponent(metadataBean.getAuthor(), "author");
        String name = sanitizeComponent(metadataBean.getName(), "name");
        String version = sanitizeTag(metadataBean.getVersion());
        
        return organization + "_" + author + "/" + name + ":" + version;
    }

    /**
     * 清理和规范化镜像名称组件(organization, author, name)
     *
     * @param component 原始组件
     * @param fallbackPrefix 如果清理后为空，使用的后备前缀
     * @return 清理后的组件
     */
    private String sanitizeComponent(String component, String fallbackPrefix) {
        if (component == null || component.trim().isEmpty()) {
            return fallbackPrefix + "-default";
        }
        
        // 转换为小写
        String sanitized = component.toLowerCase();
        
        // 替换非法字符为连字符(只保留小写字母、数字、连字符、下划线、点)
        sanitized = sanitized.replaceAll("[^a-z0-9._-]", "-");
        
        // 去除首尾的分隔符
        sanitized = sanitized.replaceAll("^[._-]+|[._-]+$", "");
        
        // 替换连续的多个分隔符为单个连字符
        sanitized = sanitized.replaceAll("[._-]{2,}", "-");
        
        if (sanitized.isEmpty()) {
            return fallbackPrefix + "-" + Math.abs(component.hashCode());
        }
        
        return sanitized;
    }

    /**
     * 清理和规范化镜像标签(tag)
     *
     * @param tag 原始标签
     * @return 清理后的标签
     */
    private String sanitizeTag(String tag) {
        if (tag == null || tag.trim().isEmpty()) {
            return "latest";
        }
        
        // 标签只能包含字母、数字、点、连字符、下划线
        String sanitized = tag.replaceAll("[^a-zA-Z0-9._-]", "-");
        
        // 去除首尾的分隔符
        sanitized = sanitized.replaceAll("^[._-]+|[._-]+$", "");
        
        if (sanitized.isEmpty()) {
            return "latest";
        }
        
        return sanitized;
    }

    /**
     * 默认需要清理的容器状态：已退出(Exited) 与 暂停中(Paused)
     */
    private static final Set<String> DEFAULT_STALE_STATUSES = Set.of("exited", "paused");

    /**
     * 清理处于指定状态的、且创建时间超过最小存活时长的 MCP 容器。
     * <p>
     * fn 每次处理请求都会基于 MCP 镜像拉起 Docker 容器，部分容器在请求结束后未被成功销毁，
     * 长期堆积为 {@code Paused} 或 {@code Exited} 状态。本方法根据已保存的 McpFnInfo 中的镜像名称，
     * 通过 {@code ancestor} 过滤仅清理这些 MCP 镜像对应的容器，避免误删宿主机上其它无关容器；
     * 并附加“最小存活时长”过滤，避免误删 fn 正在复用的热容器，仅回收确实泄漏的旧容器。
     *
     * @param imageNames  MCP 镜像名称集合（来自已保存的 McpFnInfo）
     * @param minAgeHours 最小存活时长（小时），仅清理创建时间早于 {@code now - minAgeHours} 的容器；<=0 表示不限制
     * @param statuses    需要清理的容器状态集合，为空则使用默认的 exited/paused
     * @return 实际清理的容器数量
     */
    public int cleanupStaleMcpContainers(Set<String> imageNames, long minAgeHours, Set<String> statuses) {
        if (imageNames == null || imageNames.isEmpty()) {
            LOG.info("没有可用的 MCP 镜像信息，跳过容器清理");
            return 0;
        }
        Set<String> useStatuses = (statuses == null || statuses.isEmpty()) ? DEFAULT_STALE_STATUSES : statuses;

        int removed = 0;
        Set<String> processed = new HashSet<>();
        for (String imageName : imageNames) {
            if (imageName == null || imageName.trim().isEmpty()) {
                continue;
            }
            List<String> containerIds = listStaleContainerIdsByImage(imageName.trim(), minAgeHours, useStatuses);
            for (String containerId : containerIds) {
                if (!processed.add(containerId)) {
                    continue;
                }
                try {
                    removeContainer(containerId);
                    removed++;
                    LOG.info("已清理 MCP 容器: {} (镜像: {})", containerId, imageName);
                } catch (Exception e) {
                    LOG.warn("清理 MCP 容器失败（容器ID: {}），已跳过", containerId, e);
                }
            }
        }
        LOG.info("MCP 容器清理完成，共清理 {} 个容器", removed);
        return removed;
    }

    /**
     * 列出基于指定镜像、处于指定状态、且创建时间超过最小存活时长的容器ID。
     */
    private List<String> listStaleContainerIdsByImage(String imageName, long minAgeHours, Set<String> statuses) {
        List<String> cmd = new ArrayList<>();
        cmd.add("docker");
        cmd.add("ps");
        cmd.add("-a");
        cmd.add("--filter");
        cmd.add("ancestor=" + imageName);
        for (String status : statuses) {
            cmd.add("--filter");
            cmd.add("status=" + status);
        }
        cmd.add("-q");

        LOG.debug("执行容器查询命令: {}", String.join(" ", cmd));
        List<String> ids = new ArrayList<>();
        Process process = null;
        try {
            ProcessBuilder processBuilder = new ProcessBuilder(cmd);
            processBuilder.redirectErrorStream(true);
            process = processBuilder.start();

            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (!line.trim().isEmpty()) {
                        ids.add(line.trim());
                    }
                }
            }

            int exitCode = process.waitFor();
            if (exitCode != 0) {
                LOG.warn("查询待清理容器失败，退出码: {}", exitCode);
            }
        } catch (IOException e) {
            LOG.error("执行 docker ps 命令失败", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            LOG.error("查询待清理容器被中断", e);
        } finally {
            if (process != null && process.isAlive()) {
                process.destroyForcibly();
            }
        }
        
        if (minAgeHours > 0 && !ids.isEmpty()) {
            List<String> staleIds = new ArrayList<>();
            Instant threshold = Instant.now().minus(minAgeHours, ChronoUnit.HOURS);
            for (String id : ids) {
                if (isContainerOlderThan(id, threshold)) {
                    staleIds.add(id);
                }
            }
            return staleIds;
        }

        return ids;
    }

    /**
     * 检查容器的创建时间是否早于指定的时间阈值
     */
    private boolean isContainerOlderThan(String containerId, Instant threshold) {
        Process process = null;
        try {
            ProcessBuilder pb = new ProcessBuilder("docker", "inspect", "-f", "{{.Created}}", containerId);
            pb.redirectErrorStream(true);
            process = pb.start();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line = reader.readLine();
                if (line != null && !line.trim().isEmpty()) {
                    // docker inspect 输出的 Created 格式如: 2023-10-23T15:00:00.000000000Z
                    // 兼容带有偏移量的 RFC3339 格式
                    Instant created = java.time.OffsetDateTime.parse(line.trim()).toInstant();
                    return created.isBefore(threshold);
                }
            }
            process.waitFor();
        } catch (Exception e) {
            LOG.warn("检查容器创建时间失败: {}", containerId, e);
        } finally {
            if (process != null && process.isAlive()) {
                process.destroyForcibly();
            }
        }
        return false;
    }

    /**
     * 强制删除指定容器（对 Paused / Exited 状态的容器均适用）。
     */
    private void removeContainer(String containerId) throws IOException, InterruptedException {
        ProcessBuilder processBuilder = new ProcessBuilder("docker", "rm", "-f", containerId);
        processBuilder.redirectErrorStream(true);
        Process process = null;
        try {
            process = processBuilder.start();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    LOG.debug("[Docker rm] {}", line);
                }
            }
            int exitCode = process.waitFor();
            if (exitCode != 0) {
                throw new RuntimeException("删除容器失败，容器ID: " + containerId + "，退出码: " + exitCode);
            }
        } finally {
            if (process != null && process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }

}
