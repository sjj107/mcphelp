package com.fh.aip.mcphelper.bean;

import java.time.LocalDateTime;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 表示Syslog消息的模型类
 */
public class SyslogMessage {

    private String sourceIp;
    private String timestamp;
    private String hostname;
    private String application;
    private String message;
    private int severity;
    private int facility;
    private LocalDateTime receivedTime;

    public SyslogMessage() {
        this.receivedTime = LocalDateTime.now();
    }

    /**
     * 从原始syslog消息字符串解析SyslogMessage对象
     *
     * @param sourceIp   消息来源IP
     * @param rawMessage 原始消息字符串
     * @return 解析后的SyslogMessage对象
     */
    public static SyslogMessage parse(String sourceIp, String rawMessage) {
        SyslogMessage syslogMessage = new SyslogMessage();
        syslogMessage.setSourceIp(sourceIp);
        syslogMessage.setMessage(rawMessage);

        // 尝试解析常见的syslog格式
        try {
            // 改进的RFC5424格式解析: <PRI>VERSION TIMESTAMP HOSTNAME APP-NAME PROCID MSGID MSG
            // 支持时间戳中的时区信息，以及更灵活的结构
            String regex = "<(\\d+)>(\\d+)\\s+([^\\s]+)\\s+(\\S+)\\s+(\\S+)\\s+(\\S+)\\s+(\\S+)\\s+(.*)";
            Pattern rfc5424Pattern = Pattern.compile(regex, Pattern.DOTALL);
            Matcher rfc5424Matcher = rfc5424Pattern.matcher(rawMessage);
            if (rfc5424Matcher.matches()) {
                int priority = Integer.parseInt(rfc5424Matcher.group(1));
                syslogMessage.setFacility(priority / 8);
                syslogMessage.setSeverity(priority % 8);
                syslogMessage.setTimestamp(rfc5424Matcher.group(3));
                syslogMessage.setHostname(rfc5424Matcher.group(4));
                syslogMessage.setApplication(rfc5424Matcher.group(5));
                syslogMessage.setMessage(rfc5424Matcher.group(8));
                return syslogMessage;
            }

            // 简单的RFC3164格式解析: <PRI>TIMESTAMP HOSTNAME APPLICATION: MESSAGE
            Pattern rfc3164Pattern = Pattern.compile("<(\\d+)>(\\S+\\s+\\d+\\s+\\d+:\\d+:\\d+)\\s+(\\S+)\\s+(.*?):\\s+(.*)");
            Matcher rfc3164Matcher = rfc3164Pattern.matcher(rawMessage);
            if (rfc3164Matcher.matches()) {
                int priority = Integer.parseInt(rfc3164Matcher.group(1));
                syslogMessage.setFacility(priority / 8);
                syslogMessage.setSeverity(priority % 8);
                syslogMessage.setTimestamp(rfc3164Matcher.group(2));
                syslogMessage.setHostname(rfc3164Matcher.group(3));
                syslogMessage.setApplication(rfc3164Matcher.group(4));
                syslogMessage.setMessage(rfc3164Matcher.group(5));
                return syslogMessage;
            }

            // 处理特殊的自定义格式，至少提取优先级和基本消息
            // 匹配格式如: <11>1 2025-10-14T11:08:05+08:00 ...
            Pattern customPattern = Pattern.compile("<(\\d+)>(.*)");
            Matcher customMatcher = customPattern.matcher(rawMessage);
            if (customMatcher.matches()) {
                int priority = Integer.parseInt(customMatcher.group(1));
                syslogMessage.setFacility(priority / 8);
                syslogMessage.setSeverity(priority % 8);
                syslogMessage.setMessage(customMatcher.group(2));
                return syslogMessage;
            }
        } catch (Exception e) {
            // 解析失败时，保持原始消息
        }

        return syslogMessage;
    }

    public String getSourceIp() {
        return sourceIp;
    }

    public void setSourceIp(String sourceIp) {
        this.sourceIp = sourceIp;
    }

    public String getTimestamp() {
        return timestamp;
    }

    public void setTimestamp(String timestamp) {
        this.timestamp = timestamp;
    }

    public String getHostname() {
        return hostname;
    }

    public void setHostname(String hostname) {
        this.hostname = hostname;
    }

    public String getApplication() {
        return application;
    }

    public void setApplication(String application) {
        this.application = application;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public int getSeverity() {
        return severity;
    }

    public void setSeverity(int severity) {
        this.severity = severity;
    }

    public int getFacility() {
        return facility;
    }

    public void setFacility(int facility) {
        this.facility = facility;
    }

    public LocalDateTime getReceivedTime() {
        return receivedTime;
    }

    public void setReceivedTime(LocalDateTime receivedTime) {
        this.receivedTime = receivedTime;
    }

}