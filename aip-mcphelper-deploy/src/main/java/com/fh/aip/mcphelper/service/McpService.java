package com.fh.aip.mcphelper.service;

import cn.hutool.http.HttpRequest;
import cn.hutool.http.HttpResponse;
import cn.hutool.http.HttpUtil;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.fh.aip.mcphelper.bean.*;
import io.modelcontextprotocol.spec.McpSchema;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class McpService {

    private static final Logger LOG = LoggerFactory.getLogger(McpService.class);

    /** schema获取/工具调用路径连接超时（秒），默认120s，独立于探活的短超时 */
    @Value("${mcp.client.connect-timeout-seconds:120}")
    private int clientConnectTimeoutSeconds;

    /** schema获取/工具调用路径请求/初始化超时（秒），默认120s */
    @Value("${mcp.client.request-timeout-seconds:120}")
    private int clientRequestTimeoutSeconds;

    /** schema缓存TTL（秒），默认60s；<=0 表示禁用缓存 */
    @Value("${mcp.schema.cache-ttl-seconds:60}")
    private int schemaCacheTtlSeconds;

    /** schema缓存：key = fnId|mcpId|deployUrl，TTL 内重复点击详情不再发起请求 */
    private final Map<String, SchemaCacheEntry> schemaCache = new ConcurrentHashMap<>();

    /**
     * schema缓存条目（status 一并缓存，命中时还原服务器状态，避免空工具列表被误标为正常）
     */
    private record SchemaCacheEntry(McpSchemaInfo schemaInfo, int status, long cachedAt) {
    }

    /**
     * JSON-RPC 会话信息：mcp-session-id 与协商后的协议版本
     */
    private record SessionInfo(String sessionId, String protocolVersion) {
    }

    private final McpFnInfoRepository mcpFnInfoRepository;
    private final FnService fnService;

    public McpService(McpFnInfoRepository mcpFnInfoRepository, FnService fnService) {
        this.mcpFnInfoRepository = mcpFnInfoRepository;
        this.fnService = fnService;
    }

    public PageResponseDto<McpFnInfo> getMcpFnInfoList(PageRequestDto pageRequestDto) {
        List<McpFnInfo> allFnInfos = mcpFnInfoRepository.getAllMcpFnInfos();
        
        String sortField = pageRequestDto.getSortField();
        String sortOrder = pageRequestDto.getSortOrder();
        
        Comparator<McpFnInfo> comparator = buildComparator(sortField);
        if (comparator != null) {
            if ("asc".equalsIgnoreCase(sortOrder)) {
                allFnInfos.sort(comparator);
            } else {
                allFnInfos.sort(comparator.reversed());
            }
        } else {
            allFnInfos.sort(Comparator.comparingLong(McpFnInfo::getCreateTime).reversed());
        }
        
        long total = allFnInfos.size();
        
        int pageNum = pageRequestDto.getPageNum();
        int pageSize = pageRequestDto.getPageSize();
        int startIndex = (pageNum - 1) * pageSize;
        int endIndex = Math.min(startIndex + pageSize, allFnInfos.size());
        
        List<McpFnInfo> pageList;
        if (startIndex >= allFnInfos.size()) {
            pageList = java.util.Collections.emptyList();
        } else {
            pageList = allFnInfos.subList(startIndex, endIndex);
        }
        
        return new PageResponseDto<>(total, pageSize, pageNum, pageList);
    }

    private Comparator<McpFnInfo> buildComparator(String sortField) {
        if (sortField == null || sortField.isEmpty()) {
            return null;
        }
        switch (sortField) {
            case "name":
                return Comparator.comparing(fn -> {
                    MetadataBean meta = fn.getMetadataBean();
                    return meta != null && meta.getName() != null ? meta.getName() : "";
                }, String.CASE_INSENSITIVE_ORDER);
            case "createTime":
                return Comparator.comparingLong(McpFnInfo::getCreateTime);
            case "updateTime":
                return Comparator.comparingLong(McpFnInfo::getUpdateTime);
            case "status":
                return Comparator.comparingInt(fn -> {
                    if (fn.getMetadataBean() == null || fn.getMetadataBean().getServers() == null
                            || fn.getMetadataBean().getServers().isEmpty()) {
                        return 0;
                    }
                    boolean hasError = false;
                    boolean allUnknown = true;
                    for (ServerInfo server : fn.getMetadataBean().getServers()) {
                        if (server.getStatus() == 2) {
                            hasError = true;
                            break;
                        }
                        if (server.getStatus() != 0) {
                            allUnknown = false;
                        }
                    }
                    if (hasError) return 2;
                    if (!allUnknown) return 1;
                    return 0;
                });
            default:
                return null;
        }
    }

    public McpFnInfo getMcpFnInfoByFnId(String fnId) {
        return mcpFnInfoRepository.getMcpFnInfoByFnId(fnId);
    }

    /**
     * 保存McpFnInfo（默认同步更新FN函数）
     * @param mcpFnInfo McpFnInfo对象
     */
    public void saveMcpFnInfo(McpFnInfo mcpFnInfo) {
        saveMcpFnInfo(mcpFnInfo, true);
    }

    /**
     * 保存McpFnInfo
     * @param mcpFnInfo McpFnInfo对象
     * @param syncToFnServer 是否同步更新FN Server上的函数配置
     */
    public void saveMcpFnInfo(McpFnInfo mcpFnInfo, boolean syncToFnServer) {
        mcpFnInfoRepository.saveMcpFnInfo(mcpFnInfo);
        // 函数配置变更后失效对应schema缓存
        evictSchemaCache(mcpFnInfo.getFnId());
        // 根据参数决定是否调用FnService更新FN函数
        if (syncToFnServer) {
            fnService.updateFnFunction(mcpFnInfo);
        }
    }

    public void saveMcpFnData() {
        mcpFnInfoRepository.saveMcpFnData();
    }

    public void deleteMcpFnInfo(String fnId) {
        mcpFnInfoRepository.deleteMcpFnInfo(fnId);
        evictSchemaCache(fnId);
        // 调用FnService删除FN函数
        fnService.deleteFnFunction(fnId);
    }

    /**
     * 轻量探活：原生 JSON-RPC 纯 POST 握手（initialize → notifications/initialized → tools/list）。
     * <p>
     * 不走 MCP SDK 客户端：SDK（0.17.x/2.0.x 已验证）在 initialize 首次成功后会无条件打开
     * 独立 GET SSE 监听流（markInitialized → reconnect(null)，无 Builder 开关可关闭），
     * 该长连接会占住 FN 容器，把后续 tools/list 挤到新容器并引发每 URL 一次的冷启动。
     * 纯 POST 短请求请求结束即释放，8 个 URL 可复用同一个热容器；
     * 超时时间由探活方独立指定（短超时）。
     *
     * @param serverInfo     服务器信息（探活结果写回 status 字段）
     * @param connectTimeout 探活连接超时
     * @param requestTimeout 探活请求/初始化超时
     * @return true 表示服务正常
     */
    public boolean probeServer(ServerInfo serverInfo, Duration connectTimeout, Duration requestTimeout) {
        String url = serverInfo.getDeployUrl();
        if (url == null || url.isEmpty()) {
            LOG.error("服务器部署URL为空: {}", serverInfo.getName());
            serverInfo.setStatus(ServerStatusEnum.ERROR.getCode());
            return false;
        }

        try {
            int connectMs = (int) connectTimeout.toMillis();
            int readMs = (int) requestTimeout.toMillis();

            // 1. initialize → notifications/initialized 握手
            SessionInfo session = jsonRpcHandshake(url, "mcp-helper-probe", connectMs, readMs);

            // 2. tools/list
            JSONArray tools = listJsonRpc(url, "tools/list", "tools", session, connectMs, readMs);

            serverInfo.setStatus(!tools.isEmpty()
                    ? ServerStatusEnum.NORMAL.getCode() : ServerStatusEnum.ERROR.getCode());
            return serverInfo.getStatus() == ServerStatusEnum.NORMAL.getCode();
        } catch (Exception e) {
            LOG.error("MCP服务探活失败: {} [{}]", serverInfo.getName(), url, e);
            serverInfo.setStatus(ServerStatusEnum.ERROR.getCode());
            return false;
        }
    }

    /**
     * 发送 JSON-RPC POST 请求（响应可为 application/json 或 text/event-stream）
     */
    private HttpResponse postJson(String url, String jsonBody, String sessionId,
                                  String protocolVersion, int connectMs, int readMs) {
        HttpRequest request = HttpUtil.createPost(url)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .header("MCP-Protocol-Version", protocolVersion)
                .body(jsonBody)
                .setConnectionTimeout(connectMs)
                .setReadTimeout(readMs);
        if (sessionId != null && !sessionId.isEmpty()) {
            request.header("mcp-session-id", sessionId);
        }
        return request.execute();
    }

    /**
     * 从 JSON-RPC 响应体中解析 result，兼容 application/json 与 text/event-stream（SSE）两种格式
     *
     * @param body 响应体
     * @return result 对象
     * @throws IllegalStateException 响应非法或 JSON-RPC 返回 error
     */
    private JSONObject extractJsonRpcResult(String body) {
        if (body == null || body.isEmpty()) {
            throw new IllegalStateException("响应体为空");
        }

        String trimmed = body.trim();
        if (trimmed.startsWith("{")) {
            return checkedResult(JSONUtil.parseObj(trimmed), trimmed);
        }

        // SSE 格式：取第一个带 result 的 data: 行
        for (String line : trimmed.split("\\r?\\n")) {
            line = line.trim();
            if (line.startsWith("data:")) {
                String data = line.substring(5).trim();
                if (data.startsWith("{")) {
                    JSONObject message = JSONUtil.parseObj(data);
                    if (message.containsKey("result") || message.containsKey("error")) {
                        return checkedResult(message, trimmed);
                    }
                }
            }
        }
        throw new IllegalStateException("SSE响应中未找到JSON-RPC消息");
    }

    /**
     * 校验 JSON-RPC 消息并返回 result
     */
    private JSONObject checkedResult(JSONObject message, String rawBody) {
        JSONObject error = message.getJSONObject("error");
        if (error != null) {
            throw new IllegalStateException("JSON-RPC错误: " + error);
        }
        JSONObject result = message.getJSONObject("result");
        if (result == null) {
            throw new IllegalStateException("响应缺少result: " + rawBody);
        }
        return result;
    }

    /**
     * 原生 JSON-RPC 握手：initialize（协议版本协商）→ notifications/initialized
     * <p>
     * 纯 POST 短请求，请求结束即释放 FN 容器，可复用热容器。
     *
     * @param url        部署URL
     * @param clientName clientInfo.name 标识
     * @param connectMs  连接超时（毫秒）
     * @param readMs     请求超时（毫秒）
     * @return 会话信息（sessionId + 协商后的协议版本）
     */
    private SessionInfo jsonRpcHandshake(String url, String clientName, int connectMs, int readMs) {
        String protocolVersion = "2025-06-18";
        String initRequest = "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{"
                + "\"protocolVersion\":\"" + protocolVersion + "\"," 
                + "\"capabilities\":{},"
                + "\"clientInfo\":{\"name\":\"" + clientName + "\",\"version\":\"1.0.0\"}}}";
        String sessionId;
        try (HttpResponse initResp = postJson(url, initRequest, null, protocolVersion, connectMs, readMs)) {
            if (!initResp.isOk()) {
                throw new IllegalStateException("initialize 响应状态码: " + initResp.getStatus());
            }
            JSONObject initResult = extractJsonRpcResult(initResp.body());
            String negotiated = initResult.getStr("protocolVersion");
            if (negotiated != null && !negotiated.isEmpty()) {
                protocolVersion = negotiated;
            }
            sessionId = initResp.header("mcp-session-id");
        }

        String initializedNotification = "{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}";
        try (HttpResponse notifyResp = postJson(url, initializedNotification, sessionId, protocolVersion, connectMs, readMs)) {
            if (notifyResp.getStatus() < 200 || notifyResp.getStatus() >= 300) {
                throw new IllegalStateException("notifications/initialized 响应状态码: " + notifyResp.getStatus());
            }
        }
        return new SessionInfo(sessionId, protocolVersion);
    }

    /**
     * 发送 list 类 JSON-RPC 请求（tools/list、prompts/list、resources/list）并返回结果数组
     */
    private JSONArray listJsonRpc(String url, String method, String resultField,
                                  SessionInfo session, int connectMs, int readMs) {
        String request = "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"" + method + "\"}";
        try (HttpResponse resp = postJson(url, request, session.sessionId(), session.protocolVersion(), connectMs, readMs)) {
            if (!resp.isOk()) {
                throw new IllegalStateException(method + " 响应状态码: " + resp.getStatus());
            }
            JSONArray arr = extractJsonRpcResult(resp.body()).getJSONArray(resultField);
            return arr != null ? arr : new JSONArray();
        }
    }

    /**
     * 可选能力列表（prompts/resources）：服务器未声明该能力返回 JSON-RPC error 时按空数组处理
     */
    private JSONArray listJsonRpcOptional(String url, String method, String resultField,
                                          SessionInfo session, int connectMs, int readMs) {
        try {
            return listJsonRpc(url, method, resultField, session, connectMs, readMs);
        } catch (Exception e) {
            LOG.warn("获取 {} 未成功（服务器可能未声明该能力），按空处理: {} [{}]", method, url, e.getMessage());
            return new JSONArray();
        }
    }

    private String schemaCacheKey(ServerInfo serverInfo, String url) {
        return serverInfo.getFnId() + "|" + serverInfo.getMcpId() + "|" + url;
    }

    /**
     * 查询未过期的缓存条目（单次查找，避免两次 get 之间条目过期导致的竞态）
     *
     * @return 未过期的缓存条目；无缓存或已过期返回 null
     */
    private SchemaCacheEntry getSchemaCacheEntry(ServerInfo serverInfo, String url) {
        if (schemaCacheTtlSeconds <= 0) {
            return null;
        }
        SchemaCacheEntry entry = schemaCache.get(schemaCacheKey(serverInfo, url));
        if (entry == null) {
            return null;
        }
        if (System.currentTimeMillis() - entry.cachedAt() > schemaCacheTtlSeconds * 1000L) {
            schemaCache.remove(schemaCacheKey(serverInfo, url));
            return null;
        }
        return entry;
    }

    private void putSchemaCache(ServerInfo serverInfo, String url, McpSchemaInfo schemaInfo, int status) {
        if (schemaCacheTtlSeconds <= 0) {
            return;
        }
        // 写入时顺带清理过期条目，避免不再被访问的 key 永久滞留内存
        long now = System.currentTimeMillis();
        schemaCache.values().removeIf(e -> now - e.cachedAt() > schemaCacheTtlSeconds * 1000L);
        schemaCache.put(schemaCacheKey(serverInfo, url),
                new SchemaCacheEntry(schemaInfo, status, now));
    }

    /**
     * 失效指定函数的全部schema缓存（重新部署/更新配置/删除后调用）
     *
     * @param fnId 函数ID
     */
    public void evictSchemaCache(String fnId) {
        if (fnId == null || fnId.isEmpty()) {
            return;
        }
        schemaCache.keySet().removeIf(key -> key.startsWith(fnId + "|"));
    }

    /**
     * 获取服务器的MCP schema信息并更新服务器状态
     * <p>
     * 与 probeServer 一致采用原生 JSON-RPC 纯 POST 握手，不走 MCP SDK 客户端：
     * SDK（0.17.x/2.0.x 已验证）在 initialize 首次成功后会无条件打开独立 GET SSE 监听流，
     * 该长连接会占住 FN 容器，导致连续点详情时每个 URL 各自冷启动一个新容器；
     * 纯 POST 短请求结束即释放，8 个 URL 可复用同一个热容器。
     * 结果按 fnId + mcpId + deployUrl 做短期缓存，TTL 内重复点击不再发起请求。
     *
     * @param serverInfo 服务器信息
     * @return McpSchemaInfo对象
     */
    public McpSchemaInfo getMcpSchemaInfoAndUpdateStatus(ServerInfo serverInfo) {
        // 获取部署URL
        String url = serverInfo.getDeployUrl();
        if (url == null || url.isEmpty()) {
            serverInfo.setStatus(ServerStatusEnum.ERROR.getCode());
            throw new RuntimeException("服务器部署URL为空");
        }

        // 命中缓存直接返回（状态一并还原）
        SchemaCacheEntry entry = getSchemaCacheEntry(serverInfo, url);
        if (entry != null) {
            serverInfo.setStatus(entry.status());
            return entry.schemaInfo();
        }

        try {
            int connectMs = (int) Duration.ofSeconds(clientConnectTimeoutSeconds).toMillis();
            int readMs = (int) Duration.ofSeconds(clientRequestTimeoutSeconds).toMillis();

            SessionInfo session = jsonRpcHandshake(url, "mcp-helper-schema", connectMs, readMs);
            JSONArray tools = listJsonRpc(url, "tools/list", "tools", session, connectMs, readMs);
            JSONArray prompts = listJsonRpcOptional(url, "prompts/list", "prompts", session, connectMs, readMs);
            JSONArray resources = listJsonRpcOptional(url, "resources/list", "resources", session, connectMs, readMs);

            // 更新服务器状态
            int status = !tools.isEmpty() ? ServerStatusEnum.NORMAL.getCode() : ServerStatusEnum.ERROR.getCode();
            serverInfo.setStatus(status);

            McpSchemaInfo schemaInfo = new McpSchemaInfo(tools, prompts, resources);
            putSchemaCache(serverInfo, url, schemaInfo, status);
            return schemaInfo;
        } catch (Exception e) {
            serverInfo.setStatus(ServerStatusEnum.ERROR.getCode());
            throw new RuntimeException("获取MCP schema信息失败: " + e.getMessage(), e);
        }
    }

    public McpSchemaInfo getMcpSchemaInfo(String fnId, String mcpId) {
        // 获取McpFnInfo
        McpFnInfo mcpFnInfo = mcpFnInfoRepository.getMcpFnInfoByFnId(fnId);
        if (mcpFnInfo == null) {
            throw new RuntimeException("找不到指定的函数: " + fnId);
        }
        
        // 获取服务器信息
        if (mcpFnInfo.getMetadataBean() == null) {
            throw new RuntimeException("函数元数据为空: " + fnId);
        }
        
        List<ServerInfo> servers = mcpFnInfo.getMetadataBean().getServers();
        if (servers == null || servers.isEmpty()) {
            throw new RuntimeException("函数服务器信息为空: " + fnId);
        }
        
        // 查找指定MCP ID的服务器
        ServerInfo serverInfo = servers.stream()
                .filter(server -> server.getMcpId().equals(mcpId))
                .findFirst()
                .orElseThrow(() -> new RuntimeException("找不到指定MCP ID的服务器: " + mcpId));
        
        // 获取schema信息并更新服务器状态
        McpSchemaInfo schemaInfo = getMcpSchemaInfoAndUpdateStatus(serverInfo);
        
        // 保存更新后的状态
        mcpFnInfoRepository.saveMcpFnData();
        
        return schemaInfo;
    }

    /**
     * 工具调用：与 probeServer/getMcpSchemaInfo 一致采用原生 JSON-RPC 纯 POST 短请求，不走 MCP SDK 客户端。
     * <p>
     * SDK（0.17.2 已验证）initialize 成功后会无条件打开独立 GET SSE 监听流，且 transport 的
     * exceptionHandler 指向 LifecycleInitializer.handleException 并在 close 后从不清理：
     * FN 容器空闲回收后 session 失效（404），监听流收到 SessionNotFoundException 即触发
     * "re-initializing" 的 fire-and-forget 重连（withInitialization(...).subscribe() 无人取消），
     * 每轮重连冷启动新容器并新开长连接，长连接持续累积直至 FD 耗尽（Too many open files），
     * 进而拖垮探活、schema 获取等所有网络路径。纯 POST 请求结束即释放，无残留。
     *
     * @param fnId      函数ID
     * @param mcpId     MCP ID（触发器ID）
     * @param toolName  工具名
     * @param arguments 工具参数
     * @return 工具调用结果
     */
    public McpSchema.CallToolResult callTool(String fnId, String mcpId, String toolName, java.util.Map<String, Object> arguments) {
        // 获取McpFnInfo
        McpFnInfo mcpFnInfo = mcpFnInfoRepository.getMcpFnInfoByFnId(fnId);
        if (mcpFnInfo == null) {
            throw new RuntimeException("找不到指定的函数: " + fnId);
        }

        // 获取服务器信息
        if (mcpFnInfo.getMetadataBean() == null) {
            throw new RuntimeException("函数元数据为空: " + fnId);
        }

        List<ServerInfo> servers = mcpFnInfo.getMetadataBean().getServers();
        if (servers == null || servers.isEmpty()) {
            throw new RuntimeException("函数服务器信息为空: " + fnId);
        }

        // 查找指定MCP ID的服务器
        ServerInfo serverInfo = servers.stream()
                .filter(server -> server.getMcpId().equals(mcpId))
                .findFirst()
                .orElseThrow(() -> new RuntimeException("找不到指定MCP ID的服务器: " + mcpId));

        String url = serverInfo.getDeployUrl();
        if (url == null || url.isEmpty()) {
            throw new RuntimeException("服务器部署URL为空");
        }

        try {
            int connectMs = (int) Duration.ofSeconds(clientConnectTimeoutSeconds).toMillis();
            // 工具执行可能较慢，读超时使用 schema/调用路径的独立配置
            int readMs = (int) Duration.ofSeconds(clientRequestTimeoutSeconds).toMillis();

            SessionInfo session = jsonRpcHandshake(url, "mcp-helper-tool", connectMs, readMs);

            String request = JSONUtil.createObj()
                    .set("jsonrpc", "2.0")
                    .set("id", 3)
                    .set("method", "tools/call")
                    .set("params", JSONUtil.createObj()
                            .set("name", toolName)
                            .set("arguments", arguments != null ? arguments : Map.of()))
                    .toString();

            try (HttpResponse resp = postJson(url, request, session.sessionId(), session.protocolVersion(),
                    connectMs, readMs)) {
                if (!resp.isOk()) {
                    throw new IllegalStateException("tools/call 响应状态码: " + resp.getStatus());
                }
                return toCallToolResult(extractJsonRpcResult(resp.body()));
            }
        } catch (Exception e) {
            throw new RuntimeException("调用MCP工具失败: " + e.getMessage(), e);
        }
    }

    /**
     * 将 tools/call 的 JSON-RPC result 转换为 CallToolResult；
     * 非 text 类型 content 以原始 JSON 文本保留，避免信息丢失
     */
    private McpSchema.CallToolResult toCallToolResult(JSONObject result) {
        List<McpSchema.Content> contents = new ArrayList<>();
        JSONArray contentArray = result.getJSONArray("content");
        if (contentArray != null) {
            for (Object item : contentArray) {
                if (item instanceof JSONObject itemObj) {
                    String text = "text".equals(itemObj.getStr("type"))
                            ? itemObj.getStr("text")
                            : itemObj.toString();
                    contents.add(new McpSchema.TextContent(text));
                }
            }
        }
        return new McpSchema.CallToolResult(contents, result.getBool("isError"),
                result.get("structuredContent"), null);
    }
}
