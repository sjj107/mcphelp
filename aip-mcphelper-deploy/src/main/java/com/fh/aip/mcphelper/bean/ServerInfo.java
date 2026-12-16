package com.fh.aip.mcphelper.bean;

/**
 * 服务器信息类，包含MCP服务器的基本信息
 */
public class ServerInfo {
    /**
     * 服务器名称
     */
    private String name;
    
    /**
     * 服务器端点地址
     */
    private String endpoint;
    
    /**
     * 服务器版本
     */
    private String version;
    
    /**
     * 服务器描述信息
     */
    private String description;

    /**
     * 服务器类型
     */
    private String type;
    
    /**
     * 部署URL地址
     */
    private String deployUrl;

    /**
     * 部署云函数ID
     */
    private String fnId;

    /**
     * 部署云函数触发器ID
     */
    private String mcpId;

    /**
     * 状态,0:未知,1:正常,2:异常
     */
    private int status;

    public String getDeployUrl() {
        return deployUrl;
    }

    public void setDeployUrl(String deployUrl) {
        this.deployUrl = deployUrl;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getEndpoint() {
        return endpoint;
    }

    public void setEndpoint(String endpoint) {
        this.endpoint = endpoint;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getVersion() {
        return version;
    }

    public void setVersion(String version) {
        this.version = version;
    }

    public String getFnId() {
        return fnId;
    }

    public void setFnId(String fnId) {
        this.fnId = fnId;
    }

    public String getMcpId() {
        return mcpId;
    }

    public void setMcpId(String mcpId) {
        this.mcpId = mcpId;
    }

    public String getType() {
        return type;
    }

    public void setType(String type) {
        this.type = type;
    }

    public int getStatus() {
        return status;
    }

    public void setStatus(int status) {
        this.status = status;
    }
}