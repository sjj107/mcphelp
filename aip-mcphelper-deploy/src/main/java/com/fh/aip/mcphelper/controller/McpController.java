package com.fh.aip.mcphelper.controller;

import com.fh.aip.mcphelper.bean.*;
import com.fh.aip.mcphelper.service.FnService;
import com.fh.aip.mcphelper.service.McpDataRecoveryService;
import com.fh.aip.mcphelper.service.McpService;
import com.fh.aip.mcphelper.task.McpMonitorTask;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.*;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.NotEmpty;

import java.util.HashMap;
import java.util.Map;

@RestController
@RequestMapping("/mcp")
public class McpController {

    private static final Logger LOG = LoggerFactory.getLogger(McpController.class);

    private final McpService mcpService;
    private final FnService fnService;
    private final McpMonitorTask mcpMonitorTask;
    private final McpDataRecoveryService mcpDataRecoveryService;

    public McpController(McpService mcpService, FnService fnService, McpMonitorTask mcpMonitorTask,
                         McpDataRecoveryService mcpDataRecoveryService) {
        this.mcpService = mcpService;
        this.fnService = fnService;
        this.mcpMonitorTask = mcpMonitorTask;
        this.mcpDataRecoveryService = mcpDataRecoveryService;
    }

    @GetMapping("/config")
    public ResultBean<Map<String, Object>> getConfig() {
        Map<String, Object> config = new HashMap<>();
        config.put("maxTimeout", fnService.getFnFuncMaxTimeout());
        return ResultBean.success(config);
    }

    /**
     * 分页获取McpFnInfo列表
     * @param pageRequestDto 分页请求参数
     * @return 分页响应
     */
    @PostMapping("/fn/list")
    public ResultBean<PageResponseDto<McpFnInfo>> getMcpFnInfoList(@RequestBody PageRequestDto pageRequestDto) {
        PageResponseDto<McpFnInfo> pageResponseDto = mcpService.getMcpFnInfoList(pageRequestDto);
        return ResultBean.success(pageResponseDto);
    }

    /**
     * 从FN Server重建本地mcp_data.json。
     *
     * @param dryRun true 时只预览恢复结果，不写文件
     * @param probe  true 时写入后重新探活并刷新ServerInfo.status
     */
    @PostMapping("/fn/recover-from-fn")
    public ResultBean<Map<String, Object>> recoverFromFn(
            @RequestParam(value = "dryRun", defaultValue = "false") boolean dryRun,
            @RequestParam(value = "probe", defaultValue = "false") boolean probe) {
        try {
            LOG.info("从FN恢复MCP数据, dryRun: {}, probe: {}", dryRun, probe);
            Map<String, Object> result = mcpDataRecoveryService.recoverFromFn(dryRun, probe);
            return ResultBean.success(result);
        } catch (Exception e) {
            LOG.error("从FN恢复MCP数据失败", e);
            return ResultBean.failure("从FN恢复MCP数据失败: " + e.getMessage());
        }
    }

    /**
     * 获取McpFnInfo详情
     * @param fnId 函数ID
     * @return McpFnInfo对象
     */
    @GetMapping("/fn/{fnId}")
    public ResultBean<McpFnInfo> getMcpFnInfoByFnId(@PathVariable String fnId) {
        McpFnInfo mcpFnInfo = mcpService.getMcpFnInfoByFnId(fnId);
        return ResultBean.success(mcpFnInfo);
    }

    /**
     * 保存McpFnInfo
     * @param mcpFnInfo McpFnInfo对象
     * @return 操作结果
     */
    @PostMapping("/fn/save")
    public ResultBean<McpFnInfo> saveMcpFnInfo(@RequestBody McpFnInfo mcpFnInfo) {
        if (mcpFnInfo == null) {
            return ResultBean.failure("McpFnInfo对象不能为空");
        }
        if (mcpFnInfo.getFnId() == null || mcpFnInfo.getFnId().isEmpty()) {
            return ResultBean.failure("函数ID不能为空");
        }
        try {
            mcpService.saveMcpFnInfo(mcpFnInfo);
            // 返回保存后的对象
            McpFnInfo savedMcpFnInfo = mcpService.getMcpFnInfoByFnId(mcpFnInfo.getFnId());
            return ResultBean.success(savedMcpFnInfo);
        } catch (Exception e) {
            return ResultBean.failure("保存McpFnInfo失败: " + e.getMessage());
        }
    }

    /**
     * 删除McpFnInfo
     * @param fnId 函数ID
     * @return 操作结果
     */
    @DeleteMapping("/fn/{fnId}")
    public ResultBean<Boolean> deleteMcpFnInfo(@PathVariable String fnId) {
        try {
            mcpService.deleteMcpFnInfo(fnId);
            return ResultBean.success(true);
        } catch (Exception e) {
            return ResultBean.failure("删除McpFnInfo失败: " + e.getMessage());
        }
    }

    @GetMapping(value = "/schema/{fnId}/{mcpId}")
    public ResultBean<McpSchemaInfo> getMcpSchemaInfo(@PathVariable @NotNull @NotEmpty String fnId, @PathVariable @NotNull @NotEmpty String mcpId) {
        try {
            LOG.info("获取MCP schema信息, fnId:{}, mcpId: {}", fnId, mcpId);
            McpSchemaInfo mcpSchemaInfo = mcpService.getMcpSchemaInfo(fnId, mcpId);
            return ResultBean.success(mcpSchemaInfo);
        } catch (Exception e) {
            return ResultBean.failure("获取MCP schema信息失败: " + e.getMessage());
        }
    }

    /**
     * 手动触发MCP服务监控任务
     * @return 操作结果
     */
    @GetMapping("/monitor/trigger")
    public ResultBean<String> triggerMonitor() {
        try {
            LOG.info("手动触发MCP服务监控任务");
            // 在新线程中异步执行监控任务，避免阻塞HTTP响应
            Thread monitorThread = new Thread(() -> {
                try {
                    mcpMonitorTask.monitorMcpServices();
                } catch (Exception e) {
                    LOG.error("执行MCP服务监控任务时发生异常", e);
                }
            }, "manual-monitor-task");
            // 设置为守护线程，确保应用关闭时自动终止
            monitorThread.setDaemon(true);
            monitorThread.start();
            return ResultBean.success("MCP服务监控任务已启动");
        } catch (Exception e) {
            LOG.error("触发MCP服务监控任务失败", e);
            return ResultBean.failure("触发MCP服务监控任务失败: " + e.getMessage());
        }
    }

    @PostMapping("/tool/call/{fnId}/{mcpId}/{toolName}")
    public ResultBean<io.modelcontextprotocol.spec.McpSchema.CallToolResult> callTool(
            @PathVariable @NotNull @NotEmpty String fnId,
            @PathVariable @NotNull @NotEmpty String mcpId,
            @PathVariable @NotNull @NotEmpty String toolName,
            @RequestBody Map<String, Object> arguments) {
        try {
            LOG.info("调用MCP工具, fnId:{}, mcpId: {}, toolName: {}", fnId, mcpId, toolName);
            io.modelcontextprotocol.spec.McpSchema.CallToolResult result = mcpService.callTool(fnId, mcpId, toolName, arguments);
            return ResultBean.success(result);
        } catch (Exception e) {
            LOG.error("调用MCP工具失败", e);
            return ResultBean.failure("调用MCP工具失败: " + e.getMessage());
        }
    }
}
