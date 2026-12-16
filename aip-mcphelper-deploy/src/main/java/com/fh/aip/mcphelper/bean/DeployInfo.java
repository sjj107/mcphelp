package com.fh.aip.mcphelper.bean;

import java.util.Map;

/**
 * 部署信息类，包含一次部署任务的详细信息
 */
public class DeployInfo {

    /**
     * 部署ID
     */
    private String deployId;

    /**
     * 提交部署时间，单位毫秒
     */
    private long deployTime;

    /**
     * 配置映射
     */
    private Map<String, Object> configMap;

    /**
     * 元数据信息
     */
    private MetadataBean metadataBean;

    /**
     * 解压路径
     */
    private String unzipPath;

    /**
     * 内存大小（MB），上传时用户指定的资源参数，优先于元数据配置
     */
    private Integer memory;

    /**
     * 超时时间（秒），上传时用户指定的资源参数，优先于元数据配置
     */
    private Integer timeout;

    /**
     * 空闲时间（秒），上传时用户指定的资源参数，优先于元数据配置
     */
    private Integer idleTime;

    /**
     * 部署状态
     */
    private DeployStatusEnum status;

    /**
     * 错误信息
     */
    private String errorMsg;

    /**
     * 构造函数，创建一个新的部署信息对象
     *
     * @param deployId      部署ID
     * @param metadataBean  元数据信息
     * @param configMap     配置映射
     * @param unzipPath     解压路径
     */
    public DeployInfo(String deployId, MetadataBean metadataBean, Map<String, Object> configMap, String unzipPath) {
        this.deployId = deployId;
        this.metadataBean = metadataBean;
        this.configMap = configMap;
        this.unzipPath = unzipPath;
        this.deployTime = System.currentTimeMillis();
    }

    public Map<String, Object> getConfigMap() {
        return configMap;
    }

    public void setConfigMap(Map<String, Object> configMap) {
        this.configMap = configMap;
    }

    public String getDeployId() {
        return deployId;
    }

    public void setDeployId(String deployId) {
        this.deployId = deployId;
    }

    public long getDeployTime() {
        return deployTime;
    }

    public void setDeployTime(long deployTime) {
        this.deployTime = deployTime;
    }

    public String getErrorMsg() {
        return errorMsg;
    }

    public void setErrorMsg(String errorMsg) {
        this.errorMsg = errorMsg;
    }

    public MetadataBean getMetadataBean() {
        return metadataBean;
    }

    public void setMetadataBean(MetadataBean metadataBean) {
        this.metadataBean = metadataBean;
    }

    public DeployStatusEnum getStatus() {
        return status;
    }

    public void setStatus(DeployStatusEnum status) {
        this.status = status;
    }

    public String getUnzipPath() {
        return unzipPath;
    }

    public void setUnzipPath(String unzipPath) {
        this.unzipPath = unzipPath;
    }

    public Integer getMemory() {
        return memory;
    }

    public void setMemory(Integer memory) {
        this.memory = memory;
    }

    public Integer getTimeout() {
        return timeout;
    }

    public void setTimeout(Integer timeout) {
        this.timeout = timeout;
    }

    public Integer getIdleTime() {
        return idleTime;
    }

    public void setIdleTime(Integer idleTime) {
        this.idleTime = idleTime;
    }
}