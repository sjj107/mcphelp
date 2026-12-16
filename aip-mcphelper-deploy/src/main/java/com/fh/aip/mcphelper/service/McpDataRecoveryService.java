package com.fh.aip.mcphelper.service;

import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.fh.aip.mcphelper.bean.McpFnInfo;
import com.fh.aip.mcphelper.bean.MetadataBean;
import com.fh.aip.mcphelper.bean.ServerInfo;
import com.fh.aip.mcphelper.task.McpMonitorTask;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 从 FN Server 和本地部署目录重建本地 mcp_data.json。
 *
 * <p>本地 {@code /tmp/mcp-deploy/{uuid}/metadata.json} 可以还原原始 metadata；
 * FN 接口用于确定当前仍在使用的函数、配置、触发器和部署 URL。</p>
 */
@Service
public class McpDataRecoveryService {

    private static final Logger LOG = LoggerFactory.getLogger(McpDataRecoveryService.class);

    private static final List<String> UNRECOVERABLE_FIELDS = List.of(
            "McpFnInfo.createTime",
            "McpFnInfo.updateTime",
            "ServerInfo.status"
    );

    private static final List<String> WARNINGS = List.of(
            "createTime/updateTime 无法恢复，已重置为当前时间",
            "MetadataBean 优先从本地 /tmp/mcp-deploy/{uuid}/metadata.json 解析；没有本地匹配时才由Docker镜像名反推",
            "ServerInfo.version/description/type 来自匹配到的最新本地metadata；status 初始为0，可用 probe=true 重新探活",
            "config 来自FN接口的当前配置，可能与本地上传包中的config.properties不同",
            "deployUrl 来自触发器 annotations，若 FN 未返回则该字段为空"
    );

    @Value("${upload.path}")
    private String uploadPath;

    @Value("${metadata.file}")
    private String metadataFile;

    private final FnService fnService;
    private final McpFnInfoRepository mcpFnInfoRepository;
    private final McpMonitorTask mcpMonitorTask;

    public McpDataRecoveryService(FnService fnService,
                                  McpFnInfoRepository mcpFnInfoRepository,
                                  McpMonitorTask mcpMonitorTask) {
        this.fnService = fnService;
        this.mcpFnInfoRepository = mcpFnInfoRepository;
        this.mcpMonitorTask = mcpMonitorTask;
    }

    private record LocalDeployment(Path directory, MetadataBean metadataBean, long lastModified) {
    }

    /**
     * 从FN接口恢复本地数据。
     *
     * @param dryRun true 时只返回将要写入的数据，不覆盖本地文件
     * @param probe  true 时写入后触发一次 MCP 探活，用于刷新 ServerInfo.status
     */
    public Map<String, Object> recoverFromFn(boolean dryRun, boolean probe) {
        String appId = fnService.getFnMcpAppId();
        if (StringUtils.isBlank(appId)) {
            throw new RuntimeException("FN应用ID为空，请检查 fn.mcp-app.name 配置及 FN Server 连通性");
        }

        List<Map<String, Object>> fnItems = fnService.listMcpFunctions();
        List<Map<String, Object>> triggerItems = fnService.listMcpTriggers();

        Map<String, List<Map<String, Object>>> triggersByFn = new HashMap<>();
        int unmatchedTriggerCount = 0;
        for (Map<String, Object> trigger : triggerItems) {
            String fnId = asString(trigger.get("fn_id"));
            if (StringUtils.isBlank(fnId)) {
                fnId = fnIdFromSource(asString(trigger.get("source")));
            }
            if (StringUtils.isBlank(fnId)) {
                unmatchedTriggerCount++;
                continue;
            }
            triggersByFn.computeIfAbsent(fnId, key -> new ArrayList<>()).add(trigger);
        }

        Map<String, LocalDeployment> latestLocalDeployments = latestLocalDeploymentsByFunctionName();

        List<McpFnInfo> recovered = new ArrayList<>();
        int serverCount = 0;
        int localMetadataMatchedCount = 0;
        for (Map<String, Object> fnItem : fnItems) {
            String fnId = asString(fnItem.get("id"));
            String fnName = asString(fnItem.get("name"));
            if (StringUtils.isBlank(fnId)) {
                continue;
            }

            McpFnInfo info = new McpFnInfo();
            info.setAppId(appId);
            info.setFnId(fnId);
            info.setImageName(asString(fnItem.get("image")));
            info.setMemory(intValue(fnItem.get("memory"), fnService.getFnFuncMemory()));
            info.setTimeout(intValue(fnItem.get("timeout"), fnService.getFnFuncTimeout()));
            info.setIdleTimeout(intValue(fnItem.get("idle_timeout"), fnService.getFnFuncIdleTimeout()));
            info.setConfig(toLinkedHashMap(fnItem.get("config")));

            MetadataBean metadata;
            LocalDeployment localDeployment = latestLocalDeployments.get(fnName);
            if (localDeployment != null) {
                metadata = localDeployment.metadataBean();
                localMetadataMatchedCount++;
            } else {
                metadata = new MetadataBean();
                fillMetadataFromImage(metadata, info.getImageName(), fnName);
                metadata.setMemory(integerValue(fnItem.get("memory")));
                metadata.setTimeout(integerValue(fnItem.get("timeout")));
                metadata.setIdleTimeout(integerValue(fnItem.get("idle_timeout")));
            }

            List<Map<String, Object>> fnTriggers = triggersByFn.getOrDefault(fnId, Collections.emptyList());
            List<ServerInfo> servers = buildServers(metadata, fnTriggers, fnId);
            serverCount += servers.size();
            metadata.setServers(servers);
            info.setMetadataBean(metadata);
            recovered.add(info);
        }

        if (recovered.isEmpty()) {
            throw new RuntimeException("FN接口未查询到可恢复的函数，拒绝写入空数据");
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("dryRun", dryRun);
        result.put("appId", appId);
        result.put("fnCount", fnItems.size());
        result.put("triggerCount", triggerItems.size());
        result.put("recoveredCount", recovered.size());
        result.put("serverCount", serverCount);
        result.put("localMetadataMatchedCount", localMetadataMatchedCount);
        result.put("unmatchedTriggerCount", unmatchedTriggerCount);
        result.put("unrecoverableFields", UNRECOVERABLE_FIELDS);
        result.put("warnings", WARNINGS);

        if (dryRun) {
            result.put("written", false);
            result.put("data", recovered);
            return result;
        }

        Path dataFilePath = mcpFnInfoRepository.getMcpDataFilePath();
        String archivedCorruptFile = null;
        if (dataFilePath != null) {
            try {
                Path archived = JsonFileStore.archiveIfInvalid(dataFilePath);
                if (archived != null) {
                    archivedCorruptFile = archived.toString();
                }
            } catch (Exception e) {
                LOG.warn("归档损坏的mcp数据文件失败，继续恢复: {}", dataFilePath, e);
            }
        }

        mcpFnInfoRepository.replaceAllMcpFnInfos(recovered);

        result.put("written", true);
        result.put("archivedCorruptFile", archivedCorruptFile);
        result.put("mcpDataFile", dataFilePath == null ? null : dataFilePath.toString());

        if (probe) {
            mcpMonitorTask.monitorMcpServices();
            result.put("probeTriggered", true);
        } else {
            result.put("probeTriggered", false);
        }

        LOG.info("从FN恢复MCP数据完成: 函数{}, 触发器{}, Server{}", recovered.size(), triggerItems.size(), serverCount);
        return result;
    }

    private Map<String, LocalDeployment> latestLocalDeploymentsByFunctionName() {
        Path root = Paths.get(uploadPath);
        if (!Files.isDirectory(root)) {
            return Map.of();
        }

        Map<String, LocalDeployment> latestByFunctionName = new HashMap<>();
        try (var directories = Files.list(root)) {
            directories.filter(Files::isDirectory).forEach(directory -> {
                String directoryName = directory.getFileName().toString();
                if (!isUuid(directoryName)) {
                    return;
                }

                Path metadataPath = directory.resolve(metadataFile);
                if (!Files.isRegularFile(metadataPath)) {
                    return;
                }

                try {
                    JSONObject jsonObject = JSONUtil.parseObj(
                            Files.readString(metadataPath, StandardCharsets.UTF_8));
                    MetadataBean metadataBean = jsonObject.toBean(MetadataBean.class);
                    String functionName = fnService.generateFunctionName(metadataBean);
                    if (StringUtils.isBlank(functionName)) {
                        return;
                    }

                    long lastModified = Files.getLastModifiedTime(directory).toMillis();
                    LocalDeployment deployment = new LocalDeployment(directory, metadataBean, lastModified);
                    latestByFunctionName.merge(functionName, deployment,
                            (previous, candidate) -> candidate.lastModified() > previous.lastModified()
                                    ? candidate : previous);
                } catch (Exception e) {
                    LOG.warn("解析本地部署metadata失败，跳过目录: {}", directory, e);
                }
            });
        } catch (Exception e) {
            LOG.error("扫描本地部署目录失败: {}", root, e);
        }

        return latestByFunctionName;
    }

    private static List<ServerInfo> buildServers(MetadataBean metadata,
                                                 List<Map<String, Object>> triggers,
                                                 String fnId) {
        Map<String, ServerInfo> localServersByName = new HashMap<>();
        if (metadata != null && metadata.getServers() != null) {
            for (ServerInfo server : metadata.getServers()) {
                if (server != null && StringUtils.isNotBlank(server.getName())) {
                    localServersByName.put(server.getName(), server);
                }
            }
        }

        List<ServerInfo> servers = new ArrayList<>();
        for (Map<String, Object> trigger : triggers) {
            String triggerName = asString(trigger.get("name"));
            ServerInfo server = triggerName == null ? null : localServersByName.get(triggerName);
            if (server != null) {
                String endpoint = extractEndpoint(asString(trigger.get("source")), fnId);
                if (StringUtils.isNotBlank(endpoint)) {
                    server.setEndpoint(endpoint);
                }
                server.setFnId(fnId);
                server.setMcpId(asString(trigger.get("id")));
                server.setDeployUrl(deployUrl(trigger));
                server.setStatus(0);
                servers.add(server);
            } else {
                ServerInfo fallback = buildServerInfo(trigger, fnId);
                if (fallback != null) {
                    servers.add(fallback);
                }
            }
        }
        return servers;
    }

    private static boolean isUuid(String value) {
        if (value == null || value.isEmpty()) {
            return false;
        }
        try {
            UUID.fromString(value);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private record ImageNameParts(String organization, String author, String name, String version) {
    }

    /**
     * Docker镜像命名规则为 {@code organization_author/name:version}。
     * 这里反推的是Docker清洗后的值，不是原始metadata文本。
     */
    private static void fillMetadataFromImage(MetadataBean metadata, String imageName, String fallbackName) {
        ImageNameParts parts = parseImageName(imageName);
        if (parts != null) {
            metadata.setOrganization(parts.organization());
            metadata.setAuthor(parts.author());
            metadata.setName(parts.name());
            metadata.setVersion(parts.version());
            return;
        }

        if (StringUtils.isNotBlank(fallbackName)) {
            metadata.setName(fallbackName);
        }
    }

    private static ImageNameParts parseImageName(String imageName) {
        String value = asString(imageName);
        if (StringUtils.isBlank(value)) {
            return null;
        }

        int slashIndex = value.lastIndexOf('/');
        int tagIndex = value.lastIndexOf(':');
        if (slashIndex <= 0 || tagIndex <= slashIndex) {
            return null;
        }

        String owner = value.substring(0, slashIndex);
        String name = value.substring(slashIndex + 1, tagIndex);
        String version = value.substring(tagIndex + 1);
        if (StringUtils.isBlank(owner) || StringUtils.isBlank(name)) {
            return null;
        }

        String organization = null;
        String author = null;
        int ownerSeparator = owner.indexOf('_');
        if (ownerSeparator > 0 && ownerSeparator < owner.length() - 1) {
            organization = owner.substring(0, ownerSeparator);
            author = owner.substring(ownerSeparator + 1);
        } else {
            organization = owner;
        }

        return new ImageNameParts(organization, author, name, version);
    }

    private static ServerInfo buildServerInfo(Map<String, Object> trigger, String fnId) {
        String name = asString(trigger.get("name"));
        if (StringUtils.isBlank(name)) {
            return null;
        }

        ServerInfo server = new ServerInfo();
        server.setName(name);
        server.setEndpoint(extractEndpoint(asString(trigger.get("source")), fnId));
        server.setFnId(fnId);
        server.setMcpId(asString(trigger.get("id")));
        server.setDeployUrl(deployUrl(trigger));
        server.setStatus(0);
        return server;
    }

    private static String deployUrl(Map<String, Object> trigger) {
        if (!(trigger.get("annotations") instanceof Map<?, ?> annotations)) {
            return null;
        }
        Object url = annotations.get(FnService.FNPROJECT_IO_TRIGGER_HTTP_ENDPOINT);
        return url == null ? null : url.toString();
    }

    private static String extractEndpoint(String source, String fnId) {
        if (StringUtils.isBlank(source) || StringUtils.isBlank(fnId)) {
            return null;
        }
        String prefix = "/" + fnId;
        if (!source.startsWith(prefix)) {
            return null;
        }
        String endpoint = source.substring(prefix.length());
        while (endpoint.startsWith("/")) {
            endpoint = endpoint.substring(1);
        }
        return endpoint.isEmpty() ? null : "/" + endpoint;
    }

    private static String fnIdFromSource(String source) {
        if (StringUtils.isBlank(source) || !source.startsWith("/")) {
            return null;
        }
        String rest = source.substring(1);
        int index = rest.indexOf('/');
        return index > 0 ? rest.substring(0, index) : rest;
    }

    private static String asString(Object value) {
        if (value == null) {
            return null;
        }
        String text = value.toString().trim();
        return text.isEmpty() ? null : text;
    }

    private static Integer integerValue(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return number.intValue();
        }
        try {
            return Integer.valueOf(value.toString());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static int intValue(Object value, int defaultValue) {
        Integer result = integerValue(value);
        return result == null ? defaultValue : result;
    }

    private static LinkedHashMap<String, Object> toLinkedHashMap(Object value) {
        if (!(value instanceof Map<?, ?> source)) {
            return null;
        }
        LinkedHashMap<String, Object> result = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : source.entrySet()) {
            if (entry.getKey() != null) {
                result.put(entry.getKey().toString(), entry.getValue());
            }
        }
        return result;
    }
}
