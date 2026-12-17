package com.fh.aip.mcphelper.maven.plugin;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.plugins.annotations.ResolutionScope;
import org.apache.maven.project.MavenProject;

import java.io.*;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;

/**
 * Maven插件部署类，实现以下功能：
 * 1. 调用 /commit 接口上传ZIP文件
 * 2. 调用 /start 接口启动部署
 */
@Mojo(name = "mcp-deploy", defaultPhase = LifecyclePhase.DEPLOY, requiresProject = true, threadSafe = true, requiresDependencyResolution = ResolutionScope.NONE)
public class McpDeployMojo extends AbstractMojo {

    @Parameter(defaultValue = "${project}", readonly = true, required = true)
    private MavenProject project;

    @Parameter(defaultValue = "${project.build.directory}", readonly = true, required = true)
    private File outputDirectory;

    @Parameter(property = "deployUrl", required = true)
    private String deployUrl;

    @Parameter(property = "deployConfig", required = false)
    private String deployConfig;

    @Override
    public void execute() throws MojoExecutionException, MojoFailureException {
        try {
            getLog().info("开始执行MCP插件部署任务");
            deployToServer();
            getLog().info("MCP插件部署任务完成");
        } catch (Exception e) {
            throw new MojoExecutionException("执行MCP插件部署任务失败", e);
        }
    }

    /**
     * 部署到服务器
     */
    private void deployToServer() throws MojoExecutionException {
        getLog().info("开始部署到服务器: " + deployUrl);

        try {
            // 获取ZIP文件
            String zipFileName = project.getBuild().getFinalName() + ".zip";
            File zipFile = new File(outputDirectory, zipFileName);

            if (!zipFile.exists()) {
                throw new MojoExecutionException("ZIP文件不存在: " + zipFile.getAbsolutePath());
            }

            getLog().info("找到ZIP文件: " + zipFile.getAbsolutePath());

            // 1. 调用 /commit 接口上传ZIP文件
            String deployId = commitDeploy(zipFile);
            getLog().info("部署提交成功，部署ID: " + deployId);

            // 2. 轮询部署状态
            pollDeployStatus(deployId);

            getLog().info("部署到服务器完成");
        } catch (Exception e) {
            throw new MojoExecutionException("部署到服务器失败", e);
        }
    }

    /**
     * 调用 /commit 接口提交部署
     */
    private String commitDeploy(File zipFile) throws Exception {
        String commitUrl = deployUrl + "/mcp/deploy/commit";
        getLog().info("调用 /commit 接口: " + commitUrl);

        String boundary = "----WebKitFormBoundary" + System.currentTimeMillis();
        HttpURLConnection connection = (HttpURLConnection) URI.create(commitUrl).toURL().openConnection();
        connection.setRequestMethod("POST");
        connection.setDoOutput(true);
        connection.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);

        try (OutputStream outputStream = connection.getOutputStream()) {
            // 写入文件部分
            outputStream.write(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
            outputStream.write(("Content-Disposition: form-data; name=\"file\"; filename=\"" + zipFile.getName() + "\"\r\n").getBytes(StandardCharsets.UTF_8));
            outputStream.write(("Content-Type: application/zip\r\n\r\n").getBytes(StandardCharsets.UTF_8));

            try (FileInputStream fileInputStream = new FileInputStream(zipFile)) {
                byte[] buffer = new byte[8192];
                int bytesRead;
                while ((bytesRead = fileInputStream.read(buffer)) != -1) {
                    outputStream.write(buffer, 0, bytesRead);
                }
            }

            // 如果有配置信息，写入配置部分
            if (deployConfig != null && !deployConfig.isEmpty()) {
                outputStream.write(("\r\n--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
                outputStream.write(("Content-Disposition: form-data; name=\"config\"\r\n\r\n").getBytes(StandardCharsets.UTF_8));
                outputStream.write(deployConfig.getBytes(StandardCharsets.UTF_8));
            }

            outputStream.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        }

        int responseCode = connection.getResponseCode();
        getLog().info("/commit 接口响应码: " + responseCode);

        if (responseCode == HttpURLConnection.HTTP_OK) {
            String response = readResponse(connection.getInputStream());
            getLog().info("/commit 接口响应: " + response);
            return parseDeployId(response);
        } else {
            String errorResponse = readResponse(connection.getErrorStream());
            throw new Exception("/commit 接口调用失败，响应码: " + responseCode + ", 响应: " + errorResponse);
        }
    }

    /**
     * 轮询部署状态
     */
    private void pollDeployStatus(String deployId) throws Exception {
        String infoUrl = deployUrl + "/mcp/deploy/info/" + deployId;
        getLog().info("开始轮询部署状态，URL: " + infoUrl);

        int maxRetries = 120;
        int retryCount = 0;
        String deployStatus = "";

        while (retryCount < maxRetries) {
            HttpURLConnection connection = (HttpURLConnection) URI.create(infoUrl).toURL().openConnection();
            connection.setRequestMethod("GET");

            int responseCode = connection.getResponseCode();
            
            if (responseCode == HttpURLConnection.HTTP_OK) {
                String response = readResponse(connection.getInputStream());
                JsonObject json = parseResponse(response);
                deployStatus = parseStatus(json);
                
                if (deployStatus != null) {
                    getLog().info("部署状态: " + deployStatus);
                    
                    if ("SUCCESS".equals(deployStatus)) {
                        getLog().info("部署成功!");
                        printServerInfo(json);
                        return;
                    } else if ("FAILED".equals(deployStatus)) {
                        String message = parseMessage(json);
                        throw new Exception("部署失败: " + message);
                    }
                }
            } else {
                String errorResponse = readResponse(connection.getErrorStream());
                getLog().warn("获取部署状态失败，响应码: " + responseCode + ", 响应: " + errorResponse);
            }

            retryCount++;
            Thread.sleep(3000);
        }

        throw new Exception("部署超时，最终状态: " + deployStatus);
    }

    /**
     * 解析响应为JsonObject
     */
    private JsonObject parseResponse(String response) {
        return new Gson().fromJson(response, JsonObject.class);
    }

    /**
     * 解析部署状态
     */
    private String parseStatus(JsonObject json) {
        try {
            if (json.has("data") && json.get("data").isJsonObject()) {
                JsonObject data = json.get("data").getAsJsonObject();
                if (data.has("status")) {
                    return data.get("status").getAsString();
                }
            }
            return null;
        } catch (Exception e) {
            getLog().warn("解析部署状态失败: " + e.getMessage());
            return null;
        }
    }

    /**
     * 解析错误消息
     */
    private String parseMessage(JsonObject json) {
        try {
            // 首先尝试从 data.errorMsg 获取错误信息
            if (json.has("data") && json.get("data").isJsonObject()) {
                JsonObject data = json.get("data").getAsJsonObject();
                if (data.has("errorMsg") && !data.get("errorMsg").isJsonNull()) {
                    return data.get("errorMsg").getAsString();
                }
            }
            
            // 退回使用顶层的 message
            if (json.has("message") && !json.get("message").isJsonNull()) {
                return json.get("message").getAsString();
            }
            return "未知错误";
        } catch (Exception e) {
            return "未知错误";
        }
    }

    /**
     * 打印服务器信息
     */
    private void printServerInfo(JsonObject json) {
        try {
            if (json.has("data") && json.get("data").isJsonObject()) {
                JsonObject data = json.get("data").getAsJsonObject();
                if (data.has("metadataBean") && data.get("metadataBean").isJsonObject()) {
                    JsonObject metadataBean = data.get("metadataBean").getAsJsonObject();
                    if (metadataBean.has("servers") && metadataBean.get("servers").isJsonArray()) {
                        JsonArray servers = metadataBean.get("servers").getAsJsonArray();
                        getLog().info("\n部署的服务列表:");
                        getLog().info("------------------------------------------");
                        
                        for (int i = 0; i < servers.size(); i++) {
                            JsonObject server = servers.get(i).getAsJsonObject();
                            if (server.has("name") && server.has("deployUrl")) {
                                String name = server.get("name").getAsString();
                                String deployUrl = server.get("deployUrl").getAsString();
                                getLog().info("服务名称: " + name);
                                getLog().info("部署URL: " + deployUrl);
                                getLog().info("------------------------------------------");
                            }
                        }
                    }
                }
            }
        } catch (Exception e) {
            getLog().warn("解析服务器信息失败: " + e.getMessage());
        }
    }

    /**
     * 读取HTTP响应
     */
    private String readResponse(InputStream inputStream) throws IOException {
        if (inputStream == null) {
            return "";
        }
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(inputStream, StandardCharsets.UTF_8))) {
            StringBuilder response = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                response.append(line);
            }
            return response.toString();
        }
    }

    /**
     * 从响应中解析部署ID
     */
    private String parseDeployId(JsonObject json) throws Exception {
        try {
            if (json.has("data") && json.get("data").isJsonPrimitive()) {
                return json.get("data").getAsString();
            }
            throw new Exception("无法从响应中解析部署ID");
        } catch (Exception e) {
            throw new Exception("解析响应失败", e);
        }
    }

    /**
     * 从响应中解析部署ID
     */
    private String parseDeployId(String response) throws Exception {
        try {
            return parseDeployId(parseResponse(response));
        } catch (Exception e) {
            throw new Exception("解析响应失败: " + response, e);
        }
    }

}
