package com.fh.aip.mcphelper.bean;

import java.util.List;

/**
 * 元数据信息Bean，包含MCP服务器的元数据信息
 */
public class MetadataBean {
    /**
     * MCP服务列表
     */
    private List<ServerInfo> servers;

    /**
     * 项目名称
     */
    private String name;
    
    /**
     * 版本号
     */
    private String version;
    
    /**
     * 作者信息
     */
    private String author;
    
    /**
     * 组织信息
     */
    private String organization;

    /**
     * 函数内存,单位MB
     */
    private Integer memory;

    /**
     * 函数超时时间,单位秒
     */
    private Integer timeout;

    /**
     * 函数闲置超时时间,单位秒
     */
    private Integer idleTimeout;

    public String getAuthor() {
        return author;
    }

    public void setAuthor(String author) {
        this.author = author;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getOrganization() {
        return organization;
    }

    public void setOrganization(String organization) {
        this.organization = organization;
    }

    public List<ServerInfo> getServers() {
        return servers;
    }

    public void setServers(List<ServerInfo> servers) {
        this.servers = servers;
    }

    public String getVersion() {
        return version;
    }

    public void setVersion(String version) {
        this.version = version;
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

    public Integer getIdleTimeout() {
        return idleTimeout;
    }

    public void setIdleTimeout(Integer idleTimeout) {
        this.idleTimeout = idleTimeout;
    }
}