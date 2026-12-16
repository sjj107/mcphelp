package com.fh.aip.mcphelper.model;

import java.util.List;

/**
 * Http server and MCP Server object
 */
public class ServerInfo {
    private String name;
    private String endpoint;
    private String version;
    private String description;
    private String type;
    private List<ToolInfo> tools;
    private List<ResourceInfo> resources;
    private List<ResourceTemplateInfo> resourceTemplates;
    private List<PromptInfo> promptInfos;
    private Object instance;
    private Class<?> clazz;
    private List<MethodInfo> methods;

    public ServerInfo() {
    }

    public ServerInfo(String name, String endpoint, String version, String type) {
        this.name = name;
        this.endpoint = endpoint;
        this.version = version;
        this.type = type;
    }

    // Getters and Setters
    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getEndpoint() {
        return endpoint;
    }

    public void setEndpoint(String endpoint) {
        this.endpoint = endpoint;
    }

    public String getVersion() {
        return version;
    }

    public void setVersion(String version) {
        this.version = version;
    }

    public List<ToolInfo> getTools() {
        return tools;
    }

    public void setTools(List<ToolInfo> tools) {
        this.tools = tools;
    }

    public Object getInstance() {
        return instance;
    }

    public void setInstance(Object instance) {
        this.instance = instance;
    }

    public Class<?> getClazz() {
        return clazz;
    }

    public void setClazz(Class<?> clazz) {
        this.clazz = clazz;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public List<ResourceInfo> getResources() {
        return resources;
    }

    public void setResources(List<ResourceInfo> resources) {
        this.resources = resources;
    }

    public List<ResourceTemplateInfo> getResourceTemplates() {
        return resourceTemplates;
    }

    public void setResourceTemplates(List<ResourceTemplateInfo> resourceTemplates) {
        this.resourceTemplates = resourceTemplates;
    }

    public List<MethodInfo> getMethods() {
        return methods;
    }

    public void setMethods(List<MethodInfo> methods) {
        this.methods = methods;
    }

    public List<PromptInfo> getPromptInfos() {
        return promptInfos;
    }

    public void setPromptInfos(List<PromptInfo> promptInfos) {
        this.promptInfos = promptInfos;
    }

    public String getType() {
        return type;
    }

    public void setType(String type) {
        this.type = type;
    }

    @Override
    public String toString() {
        return "ServerInfo{" +
                "name='" + name + '\'' +
                ", endpoint='" + endpoint + '\'' +
                ", version='" + version + '\'' +
                ", description='" + description + '\'' +
                ", tools=" + tools +
                ", resources=" + resources +
                ", resourceTemplates=" + resourceTemplates +
                ", promptInfos=" + promptInfos +
                ", instance=" + instance +
                ", clazz=" + clazz +
                ", methods=" + methods +
                '}';
    }
}
