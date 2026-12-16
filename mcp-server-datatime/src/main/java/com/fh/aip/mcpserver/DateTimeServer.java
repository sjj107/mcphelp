package com.fh.aip.mcpserver;

import com.fh.aip.mcphelper.annotation.*;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

@McpServer(name = "DateTimeServer", endpoint = "/mcp/current", description = "DateTimeServer")
public class DateTimeServer {

    @McpTool(name = "get_current_datetime", description = """
            get current datetime
            """)
    public String now() {
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
        LocalDateTime now = LocalDateTime.now();
        return now.format(formatter);
    }

    @McpResource(uri = "file:///project/src/main.rs",
            name = "main.rs",
            title = "Rust Software Application Main File",
            description = "Primary application entry point",
            mimeType = "text/x-rust")
    public String resource() {
        return "hello world";
    }

    @McpResourceTemplate(uriTemplate = "http://resource/{id}",
            name = "resource",
            title = "resource",
            description = "resource template",
            mimeType = "text/htm")
    public String resourceTemplate(@Param(name = "id") String id) {
        return id;
    }

}
