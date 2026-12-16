package com.fh.aip.mcphelper.task;

import com.fh.aip.mcphelper.bean.McpFnInfo;
import com.fh.aip.mcphelper.bean.ServerInfo;
import com.fh.aip.mcphelper.service.McpFnInfoRepository;
import com.fh.aip.mcphelper.service.McpService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;

@Component
public class McpMonitorTask {

    private static final Logger LOG = LoggerFactory.getLogger(McpMonitorTask.class);

    @Autowired
    private McpFnInfoRepository mcpFnInfoRepository;

    @Autowired
    private McpService mcpService;

    /** 探活连接超时（秒），与部署后状态检查共用配置 */
    @Value("${mcp.monitor.connect-timeout-seconds:5}")
    private int connectTimeoutSeconds;

    /** 探活请求/初始化超时（秒） */
    @Value("${mcp.monitor.request-timeout-seconds:10}")
    private int requestTimeoutSeconds;

    @Scheduled(cron = "${mcp.monitor.cron}")
    public void monitorMcpServices() {
        LOG.info("开始执行MCP服务监控任务");
        // 获取所有MCP函数信息
        List<McpFnInfo> allFnInfos = mcpFnInfoRepository.getAllMcpFnInfos();
        
        if (allFnInfos == null || allFnInfos.isEmpty()) {
            LOG.info("没有需要监控的MCP服务");
            return;
        }

        for (McpFnInfo mcpFnInfo : allFnInfos) {
            if (mcpFnInfo.getMetadataBean() != null) {
                List<ServerInfo> servers = mcpFnInfo.getMetadataBean().getServers();
                if (servers != null && !servers.isEmpty()) {
                    for (ServerInfo server : servers) {
                        // 监控每个服务器的状态
                        monitorServerStatus(server);
                    }
                }
            }
        }
        // 保存更新后的状态
        mcpFnInfoRepository.saveMcpFnData();
        LOG.info("MCP服务监控任务执行完毕");
    }

    /**
     * 轻量探活：仅 initialize + tools/list 两个短请求，不走 GET SSE 长连接，
     * 超时使用探活专用配置（mcp.monitor.*-timeout-seconds）
     */
    private void monitorServerStatus(ServerInfo server) {
        long start = System.currentTimeMillis();
        boolean healthy = mcpService.probeServer(server,
                Duration.ofSeconds(connectTimeoutSeconds),
                Duration.ofSeconds(requestTimeoutSeconds));
        LOG.info("MCP服务探活完成: {} [{}], 状态: {}, 耗时: {}ms",
                server.getName(), server.getDeployUrl(),
                healthy ? "正常" : "异常",
                System.currentTimeMillis() - start);
    }

}
