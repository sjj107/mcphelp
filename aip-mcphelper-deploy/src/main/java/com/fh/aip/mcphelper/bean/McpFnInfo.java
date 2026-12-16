package com.fh.aip.mcphelper.bean;

import java.util.LinkedHashMap;

public class McpFnInfo {

    /**
     * 元数据信息
     */
    private MetadataBean metadataBean;

    /**
     * 应用ID
     */
    private String appId;

    /**
     * 函数ID
     */
    private String fnId;

    /**
     * 镜像名称
     */
    private String imageName;

    /**
     * 函数内存,单位MB
     */
    private int memory;

    /**
     * 函数超时时间,单位秒
     */
    private int timeout;

    /**
     * 函数闲置超时时间,单位秒
     */
    private int idleTimeout;

    /**
     * 创建时间,单位秒
     */
    private long createTime;

    /**
     * 修改时间,单位秒
     */
    private long updateTime;

    /**
     * 配置信息
     */
    private LinkedHashMap<String, Object> config;

    public String getAppId() {
        return appId;
    }

    public void setAppId(String appId) {
        this.appId = appId;
    }

    public String getFnId() {
        return fnId;
    }

    public void setFnId(String fnId) {
        this.fnId = fnId;
    }

    public MetadataBean getMetadataBean() {
        return metadataBean;
    }

    public void setMetadataBean(MetadataBean metadataBean) {
        this.metadataBean = metadataBean;
    }

    public int getIdleTimeout() {
        return idleTimeout;
    }

    public void setIdleTimeout(int idleTimeout) {
        this.idleTimeout = idleTimeout;
    }

    public String getImageName() {
        return imageName;
    }

    public void setImageName(String imageName) {
        this.imageName = imageName;
    }

    public int getMemory() {
        return memory;
    }

    public void setMemory(int memory) {
        this.memory = memory;
    }

    public int getTimeout() {
        return timeout;
    }

    public void setTimeout(int timeout) {
        this.timeout = timeout;
    }

    public long getCreateTime() {
        return createTime;
    }

    public void setCreateTime(long createTime) {
        this.createTime = createTime;
    }

    public long getUpdateTime() {
        return updateTime;
    }

    public void setUpdateTime(long updateTime) {
        this.updateTime = updateTime;
    }

    public LinkedHashMap<String, Object> getConfig() {
        return config;
    }

    public void setConfig(LinkedHashMap<String, Object> config) {
        this.config = config;
    }
}
