package com.fh.aip.mcphelper.bean;

/**
 * MCP schema 信息
 * <p>
 * tools/prompts/resources 为 JSON-RPC 原始结果数组（元素含 name/description/inputSchema 等字段），
 * 字段名与 MCP SDK 序列化结果一致，前端无需改动。
 */
public class McpSchemaInfo {
    private Object tools;
    private Object prompts;
    private Object resources;

    public McpSchemaInfo(Object tools, Object prompts, Object resources) {
        this.tools = tools;
        this.prompts = prompts;
        this.resources = resources;
    }

    public Object getPrompts() {
        return prompts;
    }

    public void setPrompts(Object prompts) {
        this.prompts = prompts;
    }

    public Object getResources() {
        return resources;
    }

    public void setResources(Object resources) {
        this.resources = resources;
    }

    public Object getTools() {
        return tools;
    }

    public void setTools(Object tools) {
        this.tools = tools;
    }
}
