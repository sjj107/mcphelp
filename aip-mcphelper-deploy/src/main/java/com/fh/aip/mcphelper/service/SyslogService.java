package com.fh.aip.mcphelper.service;

import cn.hutool.core.lang.Assert;
import com.fh.aip.mcphelper.bean.SyslogMessage;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Service
public class SyslogService {

    private static final Logger LOG = LoggerFactory.getLogger(SyslogService.class);

    /**
     * fn日志转发专用logger（logback中名为 fn-syslog），只挂 FN_LOG_FILE appender，
     * 避免syslog消息重复写入 base.log / fn.log / CONSOLE
     */
    private static final Logger FN_LOG = LoggerFactory.getLogger("fn-syslog");

    @Value("${syslog.protocol}")
    private String syslogProtocol;

    @Value("${syslog.port:514}")
    private int syslogPort;

    @Value("${syslog.max.packet.size:65536}")
    private int maxPacketSize;

    @Value("${syslog.message.buffer.size:1000}")
    private int messageBufferSize;

    private DatagramSocket socket;
    private ExecutorService executorService;
    private boolean isRunning = false;

    DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /**
     * 初始化syslog服务，启动UDP监听
     */
    @PostConstruct
    public void init() {
        try {
            socket = new DatagramSocket(syslogPort);
            executorService = Executors.newSingleThreadExecutor();
            isRunning = true;

            executorService.submit(this::receiveSyslogMessages);
            LOG.info("Syslog服务已启动，监听端口: {}", syslogPort);
        } catch (SocketException e) {
            LOG.error("启动Syslog服务失败，端口: {}", syslogPort, e);
        }
    }

    /**
     * 接收并处理syslog消息
     */
    private void receiveSyslogMessages() {
        byte[] buffer = new byte[maxPacketSize];

        while (isRunning) {
            try {
                DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                socket.receive(packet);

                // 处理接收到的syslog消息
                String message = new String(packet.getData(), 0, packet.getLength(), StandardCharsets.UTF_8);
                String source = packet.getAddress().getHostAddress();

                processSyslogMessage(source, message);
            } catch (IOException e) {
                if (isRunning) { // 只有在服务运行中发生的异常才记录错误
                    LOG.error("接收Syslog消息失败", e);
                }
            }
        }
    }

    /**
     * 处理syslog消息
     *
     * @param source     消息来源IP
     * @param rawMessage 原始消息内容
     */
    private void processSyslogMessage(String source, String rawMessage) {
        try {
            // 解析syslog消息
            SyslogMessage syslogMessage = SyslogMessage.parse(source, rawMessage);
            String fnId = getFnId(syslogMessage);
            String message = printMessage(syslogMessage);

            // 使用MDC机制将fnId放入上下文，以便日志框架根据fnId路由到不同文件
            MDC.put("fnId", fnId);
            try {
                // 记录syslog消息到对应fn的日志文件
                FN_LOG.info(message);
            } finally {
                // 清理MDC上下文
                MDC.clear();
            }
        } catch (Exception e) {
            LOG.error("处理Syslog消息失败: {}", rawMessage, e);
        }
    }

    private String getFnId(SyslogMessage syslogMessage) {
        // app_id=01K794SZCANG8G00GZJ0000009,fn_id=01K7E39CNDNG8G00GZJ000000D
        String application = syslogMessage.getApplication();
        Assert.notNull(application, "application is null");
        String[] split = application.split(",");
        Assert.isTrue(split.length == 2, "application is invalid");
        String fnId = split[1].split("=")[1];
        return fnId;
    }

    public String printMessage(SyslogMessage syslogMessage) {
//        return String.format("[%s] [来源: %s] [主机: %s] [应用: %s] [级别: %s] %s",
//                receivedTime.format(formatter),
//                sourceIp,
//                hostname != null ? hostname : "unknown",
//                application != null ? application : "unknown",
//                getSeverityText(),
//                message);

        // message 包含换行符时去掉
        String message = syslogMessage.getMessage().replaceAll("\\s+$", "");
//        return String.format("[%s] [%s] %s",
        return String.format("[%s] %s",
                syslogMessage.getReceivedTime().format(formatter),
//                getSeverityText(syslogMessage.getSeverity()),
                message);
    }

    public String getSeverityText(int severity) {
        switch (severity) {
            case 0:
                return "EMERGENCY";
            case 1:
                return "ALERT";
            case 2:
                return "CRITICAL";
            case 3:
                return "ERROR";
            case 4:
                return "WARNING";
            case 5:
                return "NOTICE";
            case 6:
                return "INFO";
            case 7:
                return "DEBUG";
            default:
                return "UNKNOWN";
        }
    }

    /**
     * 停止syslog服务
     */
    @PreDestroy
    public void shutdown() {
        isRunning = false;

        if (socket != null && !socket.isClosed()) {
            socket.close();
        }

        if (executorService != null && !executorService.isShutdown()) {
            executorService.shutdown();
        }

        LOG.info("Syslog服务已停止");
    }

}