package com.fh.aip.mcphelper.service;

import cn.hutool.json.JSONUtil;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import com.fh.aip.mcphelper.bean.McpFnInfo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import jakarta.annotation.PostConstruct;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

@Service
public class McpFnInfoRepository {

    private static final Logger LOG = LoggerFactory.getLogger(McpFnInfoRepository.class);

    @Value("${upload.path}")
    private String baseDir;

    @Value("${mcp.data.file}")
    private String mcpDataFile;

    private Path mcpDataFilePath;

    // 使用ConcurrentHashMap存储McpFnInfo，key为fnId，保证线程安全
    private final ConcurrentMap<String, McpFnInfo> mcpFnInfoMap = new ConcurrentHashMap<>();

    @PostConstruct
    public void init() {
        // 初始化数据文件路径
        mcpDataFilePath = Paths.get(baseDir, mcpDataFile);
        
        // 加载已保存的数据
        loadMcpFnData();
    }

    /**
     * 加载McpFnInfo数据
     */
    private void loadMcpFnData() {
        try {
            LOG.info("开始加载McpFnInfo数据文件: {}", mcpDataFilePath);

            JSONArray jsonArray = JsonFileStore.readJsonArray(mcpDataFilePath);
            if (jsonArray == null) {
                LOG.warn("未加载到有效的McpFnInfo数据，跳过本次加载");
                return;
            }
            
            // 转换为McpFnInfo对象并放入mcpFnInfoMap
            for (Object obj : jsonArray) {
                JSONObject jsonObj = (JSONObject) obj;

                // 转换为McpFnInfo对象
                McpFnInfo mcpFnInfo = jsonObj.toBean(McpFnInfo.class);

                // 使用fnId作为key
                if (mcpFnInfo.getFnId() != null) {
                    mcpFnInfoMap.put(mcpFnInfo.getFnId(), mcpFnInfo);
                }
            }
            
            LOG.info("成功加载{}个McpFnInfo记录", mcpFnInfoMap.size());
        } catch (Exception e) {
            LOG.error("加载McpFnInfo数据文件失败", e);
        }
    }

    /**
     * 保存McpFnInfo数据
     */
    public synchronized void saveMcpFnData() {
        try {
            LOG.info("开始保存McpFnInfo数据到文件: {}", mcpDataFilePath);

            // 准备要保存的数据
            List<McpFnInfo> mcpFnDataList = new ArrayList<>(mcpFnInfoMap.values());

            // 转换为JSON字符串
            String jsonContent = JSONUtil.toJsonPrettyStr(mcpFnDataList);
            
            // 原子写入，避免重启时文件被截断
            JsonFileStore.writeJsonArray(mcpDataFilePath, jsonContent);
            
            LOG.info("成功保存{}个McpFnInfo记录到文件", mcpFnDataList.size());
        } catch (Exception e) {
            LOG.error("保存McpFnInfo数据文件失败", e);
        }
    }

    /**
     * 获取所有McpFnInfo
     * @return McpFnInfo列表
     */
    public List<McpFnInfo> getAllMcpFnInfos() {
        return new ArrayList<>(mcpFnInfoMap.values());
    }

    /**
     * 根据函数ID获取McpFnInfo
     * @param fnId 函数ID
     * @return McpFnInfo对象
     */
    public McpFnInfo getMcpFnInfoByFnId(String fnId) {
        return mcpFnInfoMap.get(fnId);
    }

    /**
     * 保存McpFnInfo
     * @param mcpFnInfo McpFnInfo对象
     */
    public void saveMcpFnInfo(McpFnInfo mcpFnInfo) {
        if (mcpFnInfo != null && mcpFnInfo.getFnId() != null) {
            // 获取当前时间戳（绝对秒）
            long currentTimestamp = System.currentTimeMillis() / 1000;
            
            // 检查是否是新记录
            McpFnInfo existingFnInfo = mcpFnInfoMap.get(mcpFnInfo.getFnId());
            if (existingFnInfo == null) {
                // 新记录，设置创建时间和修改时间
                mcpFnInfo.setCreateTime(currentTimestamp);
                mcpFnInfo.setUpdateTime(currentTimestamp);
            } else {
                // 已有记录，保持创建时间不变，更新修改时间
                mcpFnInfo.setCreateTime(existingFnInfo.getCreateTime());
                mcpFnInfo.setUpdateTime(currentTimestamp);
            }
            
            // 过滤掉值为空的配置项（持久化时不保存），使用 LinkedHashMap 保持配置项顺序
            if (mcpFnInfo.getConfig() != null) {
                java.util.LinkedHashMap<String, Object> filteredConfig = new java.util.LinkedHashMap<>();
                for (java.util.Map.Entry<String, Object> entry : mcpFnInfo.getConfig().entrySet()) {
                    String value = entry.getValue() != null ? entry.getValue().toString() : "";
                    if (!value.isEmpty()) {
                        filteredConfig.put(entry.getKey(), entry.getValue());
                    }
                }
                mcpFnInfo.setConfig(filteredConfig);
            }
            
            mcpFnInfoMap.put(mcpFnInfo.getFnId(), mcpFnInfo);
            saveMcpFnData();
        }
    }

    /**
     * 删除McpFnInfo
     * @param fnId 函数ID
     */
    public void deleteMcpFnInfo(String fnId) {
        mcpFnInfoMap.remove(fnId);
        saveMcpFnData();
    }

    /**
     * 清空所有McpFnInfo
     */
    public void clearAllMcpFnInfos() {
        mcpFnInfoMap.clear();
        saveMcpFnData();
    }

    /**
     * 获取McpFnInfo数量
     * @return 数量
     */
    public int getMcpFnInfoCount() {
        return mcpFnInfoMap.size();
    }

    public Path getMcpDataFilePath() {
        return mcpDataFilePath;
    }

    /**
     * 用恢复出的数据整体替换内存数据并一次性落盘。
     * 恢复场景不使用 saveMcpFnInfo，避免把残缺字段回写 FN Server。
     */
    public synchronized void replaceAllMcpFnInfos(List<McpFnInfo> infos) {
        long now = System.currentTimeMillis() / 1000;
        mcpFnInfoMap.clear();
        if (infos != null) {
            for (McpFnInfo info : infos) {
                if (info == null || info.getFnId() == null || info.getFnId().isEmpty()) {
                    continue;
                }
                if (info.getCreateTime() <= 0) {
                    info.setCreateTime(now);
                }
                info.setUpdateTime(now);
                mcpFnInfoMap.put(info.getFnId(), info);
            }
        }
        saveMcpFnData();
    }
}
