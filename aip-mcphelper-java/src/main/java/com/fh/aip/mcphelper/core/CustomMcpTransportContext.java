package com.fh.aip.mcphelper.core;

import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.util.Assert;

import java.util.Map;

public class CustomMcpTransportContext implements McpTransportContext {
    private final Map<String, Object> context;

    public CustomMcpTransportContext(Map<String, Object> context) {
        Assert.notNull(context, "The context cannot be null");
        this.context = context;
    }

    public Map<String, Object> getContext() {
        return context;
    }

    public Object get(String key) {
        return this.context.get(key);
    }

    public boolean equals(Object o) {
        if (o != null && this.getClass() == o.getClass()) {
            CustomMcpTransportContext that = (CustomMcpTransportContext)o;
            return this.context.equals(that.context);
        } else {
            return false;
        }
    }

    public int hashCode() {
        return this.context.hashCode();
    }
}
