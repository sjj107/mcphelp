package com.fh.aip.mcphelper.service;

import cn.hutool.http.HttpRequest;
import cn.hutool.http.HttpResponse;
import cn.hutool.http.HttpUtil;
import cn.hutool.json.JSONUtil;
import com.fh.aip.mcphelper.bean.MetadataBean;
import com.fh.aip.mcphelper.bean.ServerInfo;
import com.fh.aip.mcphelper.bean.McpFnInfo;
import jakarta.annotation.PostConstruct;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class FnService {

    private static final Logger LOG = LoggerFactory.getLogger(FnService.class);

    public static final String FNPROJECT_IO_TRIGGER_HTTP_ENDPOINT = "fnproject.io/trigger/httpEndpoint";

    @Value("${fn.server-url}")
    private String fnServerUrl;

    @Value("${fn.mcp-app.name}")
    private String fnMcpAppName;

    @Value("${fn.func.memory}")
    private int fnFuncMemory;

    @Value("${fn.func.timeout}")
    private int fnFuncTimeout;

    @Value("${fn.func.max-timeout}")
    private int fnFuncMaxTimeout;

    @Value("${fn.func.idleTimeout}")
    private int fnFuncIdleTimeout;

    @Value("${syslog.url}")
    private String syslogUrl;

    private String fnMcpAppId;

    @PostConstruct
    public void init() {
        this.fnMcpAppId = registerFnApp();
    }

    /**
     * 获取FN应用ID
     * @return FN应用ID
     */
    public String getFnMcpAppId() {
        return fnMcpAppId;
    }

    /**
     * 查询 MCP 应用下的全部 FN 函数，用于本地数据恢复。
     */
    public List<Map<String, Object>> listMcpFunctions() {
        if (StringUtils.isBlank(fnMcpAppId)) {
            throw new RuntimeException("FN应用ID为空，无法查询函数列表");
        }
        Map<String, Object> params = new HashMap<>();
        params.put("app_id", fnMcpAppId);
        HttpResponse response = executeGetRequest(fnServerUrl + "/v2/fns", params, "获取FN函数列表失败");
        Map<String, Object> json = JSONUtil.parseObj(response.body());
        List<Map<String, Object>> items = (List<Map<String, Object>>) json.get("items");
        return items != null ? items : Collections.emptyList();
    }

    /**
     * 查询 MCP 应用下的全部触发器，用于本地数据恢复。
     */
    public List<Map<String, Object>> listMcpTriggers() {
        if (StringUtils.isBlank(fnMcpAppId)) {
            throw new RuntimeException("FN应用ID为空，无法查询触发器列表");
        }
        Map<String, Object> params = new HashMap<>();
        params.put("app_id", fnMcpAppId);
        HttpResponse response = executeGetRequest(fnServerUrl + "/v2/triggers", params, "获取FN触发器列表失败");
        Map<String, Object> json = JSONUtil.parseObj(response.body());
        List<Map<String, Object>> items = (List<Map<String, Object>>) json.get("items");
        return items != null ? items : Collections.emptyList();
    }

    /**
     * 获取函数内存
     * @return 函数内存，单位MB
     */
    public int getFnFuncMemory() {
        return fnFuncMemory;
    }

    /**
     * 获取函数超时时间
     * @return 函数超时时间，单位秒
     */
    public int getFnFuncTimeout() {
        return fnFuncTimeout;
    }

    /**
     * 获取函数最大超时时间
     * @return 函数最大超时时间，单位秒
     */
    public int getFnFuncMaxTimeout() {
        return fnFuncMaxTimeout;
    }

    /**
     * 获取函数闲置超时时间
     * @return 函数闲置超时时间，单位秒
     */
    public int getFnFuncIdleTimeout() {
        return fnFuncIdleTimeout;
    }

    /**
     * 根据元数据生成函数名
     *
     * @param metadataBean 元数据信息
     * @return 函数名
     */
    public String generateFunctionName(MetadataBean metadataBean) {
        String name = metadataBean.getOrganization() + "_" + metadataBean.getAuthor() + "_" + metadataBean.getName() + "_" + metadataBean.getVersion();
        
        // FN函数名只能包含字母数字、下划线和连字符，转义掉非法的字符（如中文或特殊符号等）
        String sanitized = name.replaceAll("[^a-zA-Z0-9_-]", "_");
        // 去除首尾可能的下划线
        sanitized = sanitized.replaceAll("^_+|_+$", "");
        // 替换连续的多个下划线为单个下划线
        sanitized = sanitized.replaceAll("_{2,}", "_");
        
        if (sanitized.isEmpty()) {
            return "fn_function_" + Math.abs(name.hashCode());
        }
        
        return sanitized;
    }

    /**
     * 构建触发器source路径
     *
     * @param fnId     函数ID
     * @param endpoint 端点路径
     * @return source路径
     */
    private String buildTriggerSource(String fnId, String endpoint) {
        StringBuilder source = new StringBuilder("/");
        source.append(fnId);

        if (endpoint != null && !endpoint.isEmpty()) {
            if (!endpoint.startsWith("/")) {
                source.append("/");
            }
            source.append(endpoint);
        }

        return source.toString();
    }

    /**
     * 执行GET请求
     *
     * @param url          请求URL
     * @param params       请求参数
     * @param errorMessage 错误信息前缀
     * @return HttpResponse 响应对象
     */
    private HttpResponse executeGetRequest(String url, Map<String, Object> params, String errorMessage) {
        try {
            HttpRequest request = HttpUtil.createGet(url);
            if (params != null) {
                request.form(params);
            }
            HttpResponse response = request.execute();

            if (!response.isOk()) {
                String message = errorMessage + "，HTTP状态码: " + response.getStatus() +
                        ", 响应内容: " + response.body();
                LOG.error(message);
                throw new RuntimeException(message);
            }

            // 预读body触发底层流关闭（hutool会缓存，调用方再次body()不受影响），避免FD泄漏
            response.body();
            return response;
        } catch (Exception e) {
            String message = errorMessage + ": " + e.getMessage();
            LOG.error(message, e);
            throw new RuntimeException(message, e);
        }
    }

    /**
     * 执行POST请求
     *
     * @param url          请求URL
     * @param jsonData     JSON数据
     * @param errorMessage 错误信息前缀
     * @return HttpResponse 响应对象
     */
    private HttpResponse executePostRequest(String url, String jsonData, String errorMessage) {
        try {
            HttpResponse response = HttpUtil.createPost(url)
                    .header("Content-Type", "application/json")
                    .body(jsonData)
                    .execute();

            if (!response.isOk()) {
                String message = errorMessage + "，HTTP状态码: " + response.getStatus() +
                        ", 响应内容: " + response.body();
                LOG.error(message);
                throw new RuntimeException(message);
            }

            // 预读body触发底层流关闭（hutool会缓存，调用方再次body()不受影响），避免FD泄漏
            response.body();
            return response;
        } catch (Exception e) {
            String message = errorMessage + ": " + e.getMessage();
            LOG.error(message, e);
            throw new RuntimeException(message, e);
        }
    }

    /**
     * 执行PUT请求
     *
     * @param url          请求URL
     * @param jsonData     JSON数据
     * @param errorMessage 错误信息前缀
     * @return HttpResponse 响应对象
     */
    private HttpResponse executePutRequest(String url, String jsonData, String errorMessage) {
        try {
            HttpResponse response = HttpRequest.put(url)
                    .header("Content-Type", "application/json")
                    .body(jsonData)
                    .execute();

            if (!response.isOk()) {
                String message = errorMessage + "，HTTP状态码: " + response.getStatus() +
                        ", 响应内容: " + response.body();
                LOG.error(message);
                throw new RuntimeException(message);
            }

            // 预读body触发底层流关闭（hutool会缓存，调用方再次body()不受影响），避免FD泄漏
            response.body();
            return response;
        } catch (Exception e) {
            String message = errorMessage + ": " + e.getMessage();
            LOG.error(message, e);
            throw new RuntimeException(message, e);
        }
    }

    /**
     * 执行DELETE请求
     *
     * @param url          请求URL
     * @param errorMessage 错误信息前缀
     * @return HttpResponse 响应对象
     */
    private HttpResponse executeDeleteRequest(String url, String errorMessage) {
        try {
            HttpResponse response = HttpRequest.delete(url).execute();

            // 204-删除成功,404-资源未找到
            if (response.getStatus() != 204 && response.getStatus() != 404) {
                String message = errorMessage + "，HTTP状态码: " + response.getStatus() +
                        ", 响应内容: " + response.body();
                LOG.error(message);
                throw new RuntimeException(message);
            }

            // 预读body触发底层流关闭（204无body也需消费以释放连接），避免FD泄漏
            response.body();
            return response;
        } catch (Exception e) {
            String message = errorMessage + ": " + e.getMessage();
            LOG.error(message, e);
            throw new RuntimeException(message, e);
        }
    }

    /**
     * 注册FN应用
     *
     * @return 应用ID
     */
    public String registerFnApp() {
        LOG.info("开始注册FN应用: {}", fnMcpAppName);
        String fnAppId = null;
        // 获取应用列表
        String getFnAppsUrl = fnServerUrl + "/v2/apps";
        HttpResponse response = executeGetRequest(getFnAppsUrl, null, "获取FN应用信息失败");

        LOG.debug("获取应用信息成功");
        Map<String, Object> json = JSONUtil.parseObj(response.body());
        List<Map<String, Object>> funInfos = (List<Map<String, Object>>) json.get("items");
        if (CollectionUtils.isNotEmpty(funInfos)) {
            for (Map<String, Object> funInfo : funInfos) {
                String appName = (String) funInfo.get("name");
                if (fnMcpAppName.equals(appName)) {
                    fnAppId = (String) funInfo.get("id");
                    if (funInfo.get("syslog_url") != null) {
                        if (syslogUrl.equals(funInfo.get("syslog_url"))) {
                            LOG.info("FN应用已存在: {}, ID: {}", appName, fnAppId);
                            return fnAppId;
                        }
                    }
                }
            }
        }

        // 应用不存在则创建
        Map<String, Object> fnRawData = new HashMap<>();
        fnRawData.put("name", fnMcpAppName);
        fnRawData.put("syslog_url", syslogUrl);
        String fnJson = JSONUtil.toJsonStr(fnRawData);
        LOG.debug("发送FN应用注册请求: {}", fnJson);

        if (StringUtils.isNoneBlank(fnAppId)) {
            response = executePutRequest(fnServerUrl + "/v2/apps/" + fnAppId, fnJson, "更新FN应用失败");
        } else {
            response = executePostRequest(getFnAppsUrl, fnJson, "注册FN应用失败");
        }
        Map<String, Object> fnResult = JSONUtil.parseObj(response.body());
        fnAppId = (String) fnResult.get("id");
        LOG.info("注册FN应用成功，应用名称: {}, 应用ID: {}", fnMcpAppName, fnAppId);
        return fnAppId;
    }

    /**
     * 注册FN函数
     *
     * @param metadataBean 元数据信息
     * @param imageName    镜像名称
     * @param configMap    配置信息
     * @return 函数ID
     */
    public String registerFnFunction(MetadataBean metadataBean, String imageName, Map<String, Object> configMap) {
        String fnId = null;
        // 获取fn函数
        String name = generateFunctionName(metadataBean);
        LOG.info("开始注册FN函数: {}", name);

        String getFnsUrl = fnServerUrl + "/v2/fns";
        Map<String, Object> getFnsParams = new HashMap<>();
        getFnsParams.put("app_id", fnMcpAppId);
        getFnsParams.put("name", name);

        HttpResponse response = executeGetRequest(getFnsUrl, getFnsParams, "获取FN函数信息失败");

        LOG.debug("获取函数信息成功");
        Map<String, Object> json = JSONUtil.parseObj(response.body());
        List<Map<String, Object>> funInfos = (List<Map<String, Object>>) json.get("items");

        if (CollectionUtils.isNotEmpty(funInfos)) {
            fnId = (String) funInfos.get(0).get("id");
            LOG.info("函数已存在:{}", fnId);
        }

        // 注册函数
        String fnRegisterUrl = fnServerUrl + "/v2/fns";
        Map<String, Object> fnRawData = new HashMap<>();
        fnRawData.put("name", name);
        fnRawData.put("app_id", fnMcpAppId);
        fnRawData.put("image", imageName);
        // 从metadataBean获取配置，如果没有则使用默认值
        fnRawData.put("memory", metadataBean.getMemory() != null ? metadataBean.getMemory() : fnFuncMemory);
        fnRawData.put("timeout", metadataBean.getTimeout() != null ? metadataBean.getTimeout() : fnFuncTimeout);
        fnRawData.put("idle_timeout", metadataBean.getIdleTimeout() != null ? metadataBean.getIdleTimeout() : fnFuncIdleTimeout);
        
        // 添加配置信息到fnRawData
        if (configMap != null && !configMap.isEmpty()) {
            fnRawData.put("config", configMap);
        }

        String fnJson = JSONUtil.toJsonStr(fnRawData);
        LOG.debug("发送FN函数注册请求: {}", fnJson);

        if (StringUtils.isNoneBlank(fnId)) {
            response = executePutRequest(fnRegisterUrl + "/" + fnId, fnJson, "更新FN函数失败");
        } else {
            response = executePostRequest(fnRegisterUrl, fnJson, "注册FN函数失败");
        }

        Map<String, Object> fnResult = JSONUtil.parseObj(response.body());
        fnId = (String) fnResult.get("id");
        LOG.info("注册FN云函数成功，函数名称: {}, 函数ID: {}", name, fnId);
        return fnId;
    }

    /**
     * 注册或修改FN触发器
     *
     * @param serverInfo 服务器信息
     * @param fnId       函数ID
     * @return 部署URL
     */
    public String registerFnTrigger(ServerInfo serverInfo, String fnId) {
        LOG.info("开始注册或修改FN触发器，函数ID: {}, 触发器名称: {}", fnId, serverInfo.getName());

        String triggerUrl = fnServerUrl + "/v2/triggers";
        String source = buildTriggerSource(fnId, serverInfo.getEndpoint());
        Map<String, Object> triggerRawData = new HashMap<>();
        triggerRawData.put("app_id", fnMcpAppId);
        triggerRawData.put("fn_id", fnId);

        // 获取触发器
        HttpResponse response = executeGetRequest(triggerUrl, triggerRawData, "获取触发器失败");
        Map<String, Object> json = JSONUtil.parseObj(response.body());
        LOG.debug("获取触发器成功");
        String triggerId = null;
        boolean isUpdate = false;
        String existingDeployUrl = null;
        String existingSource = null;
        List<Map<String, Object>> triggerInfos = (List<Map<String, Object>>) json.get("items");
        if (CollectionUtils.isNotEmpty(triggerInfos)) {
            for (Map<String, Object> triggerInfo : triggerInfos) {
                String triggerName = (String) triggerInfo.get("name");
                if (triggerName.equals(serverInfo.getName())) {
                    triggerId = (String) triggerInfo.get("id");
                    serverInfo.setMcpId(triggerId);
                    String triggerSource = (String) triggerInfo.get("source");
                    if (triggerSource.equals(source)) {
                        // 名称和source都一致，触发器已存在，直接返回
                        String deployUrl = (String) ((Map<String, Object>) triggerInfo.get("annotations"))
                                .get(FNPROJECT_IO_TRIGGER_HTTP_ENDPOINT);
                        LOG.info("触发器已存在，函数ID: {}, 触发器名称: {}, 部署URL: {}", fnId, serverInfo.getName(), deployUrl);
                        return deployUrl;
                    }
                    // 名称一致但source不一致，需要修改触发器
                    isUpdate = true;
                    existingSource = triggerSource;
                    existingDeployUrl = (String) ((Map<String, Object>) triggerInfo.get("annotations"))
                            .get(FNPROJECT_IO_TRIGGER_HTTP_ENDPOINT);
                    LOG.info("触发器名称一致但source不一致，将修改触发器，函数ID: {}, 触发器名称: {}, 原source: {}, 新source: {}", fnId, serverInfo.getName(), triggerSource, source);
                    break;
                }
            }
        }

        // 注册或修改触发器
        triggerRawData.put("name", serverInfo.getName());
        triggerRawData.put("type", "http");
        triggerRawData.put("source", source);
        triggerRawData.put("annotations", new HashMap<>());
        String triggerJson = JSONUtil.toJsonStr(triggerRawData);
        LOG.debug("发送触发器注册请求: {}", triggerJson);

        if (StringUtils.isNoneBlank(triggerId)) {
            response = executePutRequest(triggerUrl + "/" + triggerId, triggerJson, "更新触发器失败");
        } else {
            response = executePostRequest(triggerUrl, triggerJson, "注册触发器失败");
        }
        LOG.debug("注册或修改触发器成功");
        Map<String, Object> triggerResult = JSONUtil.parseObj(response.body());
        triggerId = (String) triggerResult.get("id");
        serverInfo.setMcpId(triggerId);
        String deployUrl;
        if (isUpdate && existingDeployUrl != null && existingSource != null) {
            // 更新触发器时响应没有annotations，从已有的deployUrl中替换source得到新的deployUrl
            deployUrl = existingDeployUrl.substring(0, existingDeployUrl.lastIndexOf(existingSource)) + source;
        } else {
            deployUrl = (String) ((Map<String, Object>) triggerResult.get("annotations"))
                    .get(FNPROJECT_IO_TRIGGER_HTTP_ENDPOINT);
        }
        LOG.info("注册或修改FN触发器成功，函数ID: {}, 触发器名称: {}, 部署URL: {}", fnId, serverInfo.getName(), deployUrl);
        return deployUrl;
    }

    /**
     * 更新FN函数
     *
     * @param mcpFnInfo   McpFnInfo对象
     */
    public void updateFnFunction(McpFnInfo mcpFnInfo) {
        String fnId = mcpFnInfo.getFnId();
        LOG.info("开始更新FN函数: {}", fnId);

        String fnUpdateUrl = fnServerUrl + "/v2/fns/" + fnId;
        Map<String, Object> fnRawData = new HashMap<>();
        fnRawData.put("image", mcpFnInfo.getImageName());
        fnRawData.put("memory", mcpFnInfo.getMemory());
        fnRawData.put("timeout", mcpFnInfo.getTimeout());
        fnRawData.put("idle_timeout", mcpFnInfo.getIdleTimeout());
        
        // 添加配置信息到fnRawData（包括值为空的配置项，用于删除）
        if (mcpFnInfo.getConfig() != null) {
            fnRawData.put("config", mcpFnInfo.getConfig());
        }

        String fnJson = JSONUtil.toJsonStr(fnRawData);
        LOG.debug("发送FN函数更新请求: {}", fnJson);

        executePutRequest(fnUpdateUrl, fnJson, "更新FN函数失败");
        LOG.info("更新FN函数成功: {}", fnId);
    }

    /**
     * 删除FN函数
     *
     * @param fnId 函数ID
     */
    public void deleteFnFunction(String fnId) {
        LOG.info("开始删除FN函数: {}", fnId);

        String fnDeleteUrl = fnServerUrl + "/v2/fns/" + fnId;
        executeDeleteRequest(fnDeleteUrl, "删除FN函数失败");
        LOG.info("删除FN函数成功: {}", fnId);
    }
}
