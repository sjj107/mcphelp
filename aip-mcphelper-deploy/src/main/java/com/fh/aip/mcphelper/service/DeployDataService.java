package com.fh.aip.mcphelper.service;

import cn.hutool.json.JSONUtil;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import com.fh.aip.mcphelper.bean.DeployInfo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import jakarta.annotation.PostConstruct;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class DeployDataService {
    
    private static final Logger LOG = LoggerFactory.getLogger(DeployDataService.class);
    
    @Value("${upload.path}")
    private String baseDir;

    @Value("${deploy.data.file}")
    private String deployDataFile;
    
    private Path deployDataFilePath;
    
    // 用于存储部署信息
    private final Map<String, DeployInfo> deployInfos = new ConcurrentHashMap<>();
    
    @PostConstruct
    public void init() {
        // 初始化部署数据文件路径
        deployDataFilePath = Paths.get(baseDir, deployDataFile);
        
        // 加载已保存的部署信息
        loadDeployData();
    }
    
    /**
     * 加载部署数据
     */
    private void loadDeployData() {
        try {
            LOG.info("开始加载部署数据文件: {}", deployDataFilePath);

            JSONArray jsonArray = JsonFileStore.readJsonArray(deployDataFilePath);
            if (jsonArray == null) {
                LOG.warn("未加载到有效的部署数据，跳过本次加载");
                return;
            }
            
            // 转换为DeployInfo对象并放入deployInfos
            for (Object obj : jsonArray) {
                JSONObject jsonObj = (JSONObject) obj;

                // 转换为DeployInfo对象
                DeployInfo deployInfo = jsonObj.toBean(DeployInfo.class);

                deployInfos.put(deployInfo.getDeployId(), deployInfo);
            }
            
            LOG.info("成功加载{}个部署信息记录", deployInfos.size());
        } catch (Exception e) {
            LOG.error("加载部署数据文件失败", e);
        }
    }
    
    /**
     * 保存部署数据
     */
    public synchronized void saveDeployData() {
        try {
            LOG.info("开始保存部署数据到文件: {}", deployDataFilePath);

            // 准备要保存的数据
            List<DeployInfo> deployDataList = new ArrayList<>(deployInfos.values());

            // 转换为JSON字符串
            String jsonContent = JSONUtil.toJsonPrettyStr(deployDataList);
            
            // 原子写入，避免重启时文件被截断
            JsonFileStore.writeJsonArray(deployDataFilePath, jsonContent);
            
            LOG.info("成功保存{}个部署信息记录到文件", deployDataList.size());
        } catch (Exception e) {
            LOG.error("保存部署数据文件失败", e);
        }
    }
    
    /**
     * 获取部署信息
     * 
     * @param deployId 部署ID
     * @return 部署信息
     */
    public DeployInfo getDeployInfo(String deployId) {
        return deployInfos.get(deployId);
    }
    
    /**
     * 添加或更新部署信息
     * 
     * @param deployId 部署ID
     * @param deployInfo 部署信息
     */
    public void putDeployInfo(String deployId, DeployInfo deployInfo) {
        deployInfos.put(deployId, deployInfo);
    }
    
    /**
     * 删除部署信息
     * 
     * @param deployId 部署ID
     */
    public void removeDeployInfo(String deployId) {
        deployInfos.remove(deployId);
    }
    
    /**
     * 获取所有部署信息
     * 
     * @return 所有部署信息
     */
    public Map<String, DeployInfo> getAllDeployInfos() {
        return deployInfos;
    }
}