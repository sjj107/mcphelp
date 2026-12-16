package com.fh.aip.mcphelper.controller;

import com.fh.aip.mcphelper.bean.McpFnInfo;
import com.fh.aip.mcphelper.bean.MetadataBean;
import com.fh.aip.mcphelper.bean.ResultBean;
import com.fh.aip.mcphelper.bean.SyslogMessage;
import com.fh.aip.mcphelper.service.LogService;
import com.fh.aip.mcphelper.service.McpService;
import com.fh.aip.mcphelper.service.SyslogService;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

@RestController
@RequestMapping("/mcp/syslog")
public class SyslogController {

    private static final Logger LOG = LoggerFactory.getLogger(SyslogController.class);

    @Autowired
    private LogService logService;

    @Autowired
    private McpService mcpService;

    /**
     * 获取最近N条mcp运行日志
     *
     * @param fnId  mcp云函数ID
     * @param count 要获取的日志数量
     * @return mcp运行日志列表
     */
    @GetMapping("/last")
    public ResultBean<List<String>> getLastLogs(@RequestParam("fnId") String fnId, @RequestParam("count") int count) {
        LOG.info("接收到获取最近mcp运行日志请求，部署ID：{}, 条数；{}", fnId, count);
        // 限制最大返回数量，避免过多数据传输
        if (count < 0 || count > 1000) {
            return ResultBean.failure("参数错误:日志数量不能大于0小于1000");
        }
        try {
            return ResultBean.success(logService.getLastFnLogs(fnId, count));
        } catch (Exception e) {
            LOG.error("获取最近mcp运行日志失败", e);
            return ResultBean.failure(e.getMessage());
        }
    }

    /**
     * 下载mcp运行日志文件
     *
     * @param fnId mcp云函数ID
     * @return 日志文件的响应实体
     */
    @GetMapping("/download")
    public ResponseEntity<Resource> downloadFnLogs(@RequestParam("fnId") String fnId) {
        LOG.info("接收到下载mcp运行日志请求，部署ID：{}", fnId);
        try {
            Resource resource = logService.downloadFnLogs(fnId);
            if (resource == null || !resource.exists()) {
                return ResponseEntity.notFound().build();
            }
            
            String filename = generateSyslogFilename(fnId);
            
            return ResponseEntity.ok()
                    .contentType(MediaType.APPLICATION_OCTET_STREAM)
                    .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + filename)
                    .body(resource);
        } catch (Exception e) {
            LOG.error("下载mcp运行日志失败", e);
            throw new RuntimeException("下载mcp运行日志失败: " + e.getMessage());
        }
    }
    
    private String generateSyslogFilename(String fnId) {
        String name = "syslog";
        String version = "";
        
        McpFnInfo mcpFnInfo = mcpService.getMcpFnInfoByFnId(fnId);
        if (mcpFnInfo != null && mcpFnInfo.getMetadataBean() != null) {
            MetadataBean metadataBean = mcpFnInfo.getMetadataBean();
            if (StringUtils.isNotBlank(metadataBean.getName())) {
                name = metadataBean.getName();
            }
            if (StringUtils.isNotBlank(metadataBean.getVersion())) {
                version = metadataBean.getVersion();
            }
        }
        
        String timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"));
        
        String filename;
        if (StringUtils.isNotBlank(version)) {
            filename = name + "-" + version + "-运行日志-" + timestamp + ".log";
        } else {
            filename = name + "-运行日志-" + timestamp + ".log";
        }
        
        return URLEncoder.encode(filename, StandardCharsets.UTF_8);
    }
}