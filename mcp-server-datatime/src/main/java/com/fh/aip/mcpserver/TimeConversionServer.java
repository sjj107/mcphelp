package com.fh.aip.mcpserver;

import com.fh.aip.mcphelper.annotation.McpServer;
import com.fh.aip.mcphelper.annotation.McpTool;
import com.fh.aip.mcphelper.annotation.Param;
import com.fh.aip.mcphelper.util.McpConfigUtil;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Objects;

@McpServer(name = "TimeConversionServer", endpoint = "/mcp/convert", description = "TimeConversionServer")
public class TimeConversionServer {

    private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ofPattern(
            Objects.requireNonNull(McpConfigUtil.getPropertyString("dateTimeFormat")));

    @McpTool(name = "seconds_to_datetime", description = """
            将绝对秒数转换为年月日格式
            """)
    public String seconds_to_datetime(@Param(name = "second", description = "绝对秒数") long second) {
        Instant instant = Instant.ofEpochSecond(second);
        LocalDateTime localDateTime = LocalDateTime.ofInstant(instant, ZoneId.systemDefault());
        return localDateTime.format(FORMATTER);
    }

    @McpTool(name = "datetime_to_seconds", description = """
            将年月日格式转换为绝对秒数
            """)
    public long datetime_to_seconds(@Param(name = "datetime", description = "日期时间字符串(格式: YYYY-MM-DD HH:MM:SS)") String datetime) {
        LocalDateTime localDateTime = LocalDateTime.parse(datetime, FORMATTER);
        return localDateTime.atZone(ZoneId.systemDefault()).toEpochSecond();
    }

}
