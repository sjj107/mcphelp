package com.fh.aip.mcphelper.controller;

import cn.hutool.json.JSONUtil;
import com.fh.aip.mcphelper.service.DeployService;
import com.fh.aip.mcphelper.bean.DeployInfo;
import com.fh.aip.mcphelper.bean.MetadataBean;
import com.fh.aip.mcphelper.bean.ResultBean;
import com.fh.aip.mcphelper.service.DeployDataService;
import com.fh.aip.mcphelper.service.LogService;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 部署控制器，提供MCP服务部署相关的REST API接口
 */
@RestController
@RequestMapping("/mcp/deploy")
public class DeployController {

    private static final Logger LOG = LoggerFactory.getLogger(DeployController.class);

    private final DeployService deployService;

    private final LogService logService;

    private final DeployDataService deployDataService;

    public DeployController(DeployService deployService, LogService logService, DeployDataService deployDataService) {
        this.deployService = deployService;
        this.logService = logService;
        this.deployDataService = deployDataService;
    }

    /**
     * 预览ZIP包中的配置文件
     *
     * @param multipartFile 包含MCP服务的ZIP文件
     * @return 返回配置项列表
     */
    @PostMapping("/preview-config")
    public ResultBean<List<Map<String, String>>> previewConfig(@RequestParam("file") MultipartFile multipartFile) {
        LOG.info("接收到预览配置请求");
        if (multipartFile == null || multipartFile.isEmpty()) {
            return ResultBean.failure("上传的文件为空");
        }
        if (!Objects.requireNonNull(multipartFile.getOriginalFilename()).toLowerCase().endsWith(".zip")) {
            return ResultBean.failure("上传的文件格式错误，请上传zip文件");
        }
        try {
            return deployService.previewConfig(multipartFile);
        } catch (Exception e) {
            LOG.error("预览配置失败", e);
            return ResultBean.failure(e.getMessage());
        }
    }

    /**
     * 提交部署
     *
     * @param multipartFile 包含MCP服务的ZIP文件
     * @param configJson    配置信息的JSON字符串（可选）
     * @return 返回包含部署ID的结果对象
     */
    @PostMapping("/commit")
    public ResultBean<String> commitDeploy(@RequestParam("file") MultipartFile multipartFile,
                                           @RequestParam(name = "config", required = false) String configJson,
                                           @RequestParam(name = "memory", required = false) Integer memory,
                                           @RequestParam(name = "timeout", required = false) Integer timeout,
                                           @RequestParam(name = "idleTime", required = false) Integer idleTime) {
        LOG.info("接收到部署MCP Server请求");
        if (multipartFile == null || multipartFile.isEmpty()) {
            return ResultBean.failure("上传的文件为空");
        }
        if (!Objects.requireNonNull(multipartFile.getOriginalFilename()).toLowerCase().endsWith(".zip")) {
            return ResultBean.failure("上传的文件格式错误，请上传zip文件");
        }
        Map<String, Object> configMap = null;
        if (StringUtils.isNoneBlank(configJson)) {
            try {
                configMap = JSONUtil.parseObj(configJson).toBean(Map.class);
            } catch (Exception e) {
                LOG.error("无效的json格式", e);
                return ResultBean.failure("无效的json格式：" + e.getMessage());
            }
        }
        try {
            return deployService.commitDeploy(multipartFile, configMap, memory, timeout, idleTime);
        } catch (Exception e) {
            LOG.error("部署失败", e);
            return ResultBean.failure(e.getMessage());
        }
    }

    /**
     * 启动指定ID的部署任务
     *
     * @param deployId 部署任务ID
     * @return 启动结果，成功返回true，失败返回false
     */
    @PostMapping("/start")
    public ResultBean<Boolean> startDeploy(@RequestParam("deployId") String deployId) {
        LOG.info("接收到启动部署请求，部署ID：{}", deployId);
        try {
            // 清空之前部署的日志文件内容（如果存在）
            logService.clearDeployLogFile(deployId);
            return deployService.startDeploy(deployId);
        } catch (Exception e) {
            LOG.error("启动部署失败", e);
            return ResultBean.failure(e.getMessage());
        }
    }

    /**
     * 停止指定ID的部署任务
     *
     * @param deployId 部署任务ID
     * @return 停止结果，成功返回true，失败返回false
     */
    @PostMapping("/stop")
    public ResultBean<Boolean> stopDeploy(@RequestParam("deployId") String deployId) {
        LOG.info("接收到停止部署请求，部署ID：{}", deployId);
        try {
            return deployService.stopDeploy(deployId);
        } catch (Exception e) {
            LOG.error("停止部署失败", e);
            return ResultBean.failure(e.getMessage());
        }
    }

    /**
     * 获取指定部署ID的信息
     *
     * @param deployId 部署任务ID
     * @return 包含部署信息的结果对象
     */
    @GetMapping("/info/{deployId}")
    public ResultBean<DeployInfo> getDeployInfo(@PathVariable("deployId") String deployId) {
        LOG.info("接收到查看部署信息请求，部署ID：{}", deployId);
        try {
            DeployInfo deployInfo = deployService.getDeployInfo(deployId);
            if (deployInfo == null) {
                return ResultBean.failure("部署信息不存在");
            }
            return ResultBean.success(deployInfo);
        } catch (Exception e) {
            LOG.error("查看部署信息失败", e);
            return ResultBean.failure(e.getMessage());
        }
    }

    /**
     * 实时获取部署日志流（通过SSE技术）
     *
     * @param deployId 部署任务ID
     * @return SSE emitter对象，用于发送实时日志数据
     */
    @GetMapping(value = "/logs/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter getDeployLogsStream(@RequestParam("deployId") String deployId) {
        LOG.info("接收到实时查看部署日志请求，部署ID：{}", deployId);
        return logService.getDeployLogsStream(deployId);
    }

    /**
     * 下载指定部署任务的日志文件
     *
     * @param deployId 部署任务ID
     * @return 日志文件的响应实体
     */
    @GetMapping("/logs/download")
    public ResponseEntity<Resource> downloadDeployLogs(@RequestParam("deployId") String deployId) {
        LOG.info("接收到下载部署日志请求，部署ID：{}", deployId);
        try {
            Resource resource = logService.downloadDeployLogs(deployId);
            if (resource == null || !resource.exists()) {
                return ResponseEntity.notFound().build();
            }
            
            String filename = generateDeployLogFilename(deployId);
            
            return ResponseEntity.ok()
                    .contentType(MediaType.APPLICATION_OCTET_STREAM)
                    .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + filename)
                    .body(resource);
        } catch (Exception e) {
            LOG.error("下载部署日志失败", e);
            throw new RuntimeException("下载部署日志失败: " + e.getMessage());
        }
    }
    
    private String generateDeployLogFilename(String deployId) {
        String name = "deploy";
        String version = "";
        
        DeployInfo deployInfo = deployDataService.getDeployInfo(deployId);
        if (deployInfo != null && deployInfo.getMetadataBean() != null) {
            MetadataBean metadataBean = deployInfo.getMetadataBean();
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
            filename = name + "-" + version + "-部署日志-" + timestamp + ".log";
        } else {
            filename = name + "-部署日志-" + timestamp + ".log";
        }
        
        return URLEncoder.encode(filename, StandardCharsets.UTF_8);
    }
}