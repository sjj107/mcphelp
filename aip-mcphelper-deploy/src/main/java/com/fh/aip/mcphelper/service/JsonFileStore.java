package com.fh.aip.mcphelper.service;

import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * JSON 数组文件的读写工具。
 *
 * <p>写入采用“同目录临时文件 + 落盘 + 原子替换”的方式，避免进程重启时
 * 直接覆盖目标文件造成 JSON 内容不完整；同时保留一份最近的有效备份。</p>
 */
public final class JsonFileStore {

    private static final Logger LOG = LoggerFactory.getLogger(JsonFileStore.class);

    private static final String BACKUP_SUFFIX = ".bak";

    private static final ConcurrentMap<Path, Object> WRITE_LOCKS = new ConcurrentHashMap<>();

    private JsonFileStore() {
    }

    /**
     * 读取 JSON 数组文件；主文件损坏时回退到备份文件。
     *
     * @return 解析后的数组，主文件和备份文件都不可用时返回 null
     */
    public static JSONArray readJsonArray(Path path) {
        Path normalized = normalize(path);

        JSONArray data = parseArrayIfValid(normalized);
        if (data != null) {
            return data;
        }

        Path backup = backupPath(normalized);
        data = parseArrayIfValid(backup);
        if (data != null) {
            LOG.warn("JSON主文件不可用，使用备份文件恢复数据: {} -> {}", normalized, backup);
            return data;
        }

        if (Files.exists(normalized)) {
            LOG.error("JSON主文件和备份文件均不可用: {}, {}", normalized, backup);
        }
        return null;
    }

    /**
     * 如果目标文件存在但不是有效 JSON 数组，归档为 .corrupt.&lt;timestamp&gt; 文件。
     */
    public static Path archiveIfInvalid(Path target) throws IOException {
        Path normalized = normalize(target);
        if (!Files.isRegularFile(normalized) || parseArrayIfValid(normalized) != null) {
            return null;
        }

        Path archive = normalized.resolveSibling(normalized.getFileName() + ".corrupt." + System.currentTimeMillis());
        Files.copy(normalized, archive, StandardCopyOption.REPLACE_EXISTING);
        LOG.warn("已归档损坏的JSON文件: {} -> {}", normalized, archive);
        return archive;
    }

    /**
     * 原子写入 JSON 数组文件，并保留上一次有效内容作为备份。
     */
    public static void writeJsonArray(Path target, String jsonContent) throws IOException {
        if (jsonContent == null) {
            throw new IOException("JSON内容为空，拒绝写入: " + target);
        }
        try {
            JSONUtil.parseArray(jsonContent);
        } catch (Exception e) {
            throw new IOException("JSON内容不是有效数组，拒绝写入: " + target, e);
        }

        Path normalized = normalize(target);
        Path parent = normalized.getParent();
        if (parent == null) {
            throw new IOException("无法确定JSON文件父目录: " + target);
        }

        Files.createDirectories(parent);
        Object lock = WRITE_LOCKS.computeIfAbsent(normalized, key -> new Object());
        synchronized (lock) {
            Path tempFile = Files.createTempFile(parent, normalized.getFileName() + ".", ".tmp");
            try {
                Files.writeString(tempFile, jsonContent, StandardCharsets.UTF_8);
                forceToDisk(tempFile);

                if (parseArrayIfValid(normalized) != null) {
                    try {
                        Files.copy(normalized, backupPath(normalized), StandardCopyOption.REPLACE_EXISTING);
                    } catch (IOException e) {
                        LOG.warn("备份JSON文件失败，继续写入: {}", normalized, e);
                    }
                }

                try {
                    Files.move(tempFile, normalized, StandardCopyOption.ATOMIC_MOVE,
                            StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException | FileAlreadyExistsException e) {
                    LOG.warn("原子移动不可用，退化为普通移动: {}", normalized, e);
                    Files.move(tempFile, normalized, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(tempFile);
            }
        }
    }

    public static Path backupPath(Path target) {
        Path normalized = normalize(target);
        return normalized.resolveSibling(normalized.getFileName() + BACKUP_SUFFIX);
    }

    private static Path normalize(Path path) {
        return path.toAbsolutePath().normalize();
    }

    private static void forceToDisk(Path file) throws IOException {
        try (FileChannel channel = FileChannel.open(file, StandardOpenOption.WRITE)) {
            channel.force(true);
        }
    }

    private static JSONArray parseArrayIfValid(Path path) {
        if (!Files.isRegularFile(path)) {
            return null;
        }
        try {
            return JSONUtil.parseArray(Files.readString(path, StandardCharsets.UTF_8));
        } catch (Exception e) {
            return null;
        }
    }
}
