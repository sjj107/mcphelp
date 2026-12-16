#!/bin/bash

# 服务名称
APP_NAME="aip-mcphelper-deploy"

# 获取当前目录
CURRENT_DIR=$(cd $(dirname $0); pwd)

# 设置jar包路径
JAR_PATH="${CURRENT_DIR}/${APP_NAME}-*.jar"

# 设置配置文件路径
CONFIG_PATH="${CURRENT_DIR}/conf"

# 设置日志目录
LOG_DIR="${CURRENT_DIR}/logs"

# 读取配置文件中的端口
read_server_port() {
  local config_file="${CONFIG_PATH}/application.properties"
  if [ -f "${config_file}" ]; then
    grep "^server.port=" "${config_file}" | cut -d'=' -f2 | tr -d '[:space:]'
  else
    echo "1080"
  fi
}

# 读取配置文件中的Java路径
read_java_home() {
  local config_file="${CONFIG_PATH}/application.properties"
  if [ -f "${config_file}" ]; then
    local java_home=$(grep "^java.home=" "${config_file}" | cut -d'=' -f2 | tr -d '[:space:]')
    if [ -n "${java_home}" ]; then
      # 移除末尾的斜杠
      java_home=$(echo "${java_home}" | sed 's/\/*$//')
      echo "${java_home}/bin/java"
    else
      echo "java"
    fi
  else
    echo "java"
  fi
}

# 获取服务端口
SERVER_PORT=$(read_server_port)

# 获取Java路径
JAVA_PATH=$(read_java_home)

# 显示帮助信息
show_help() {
  echo "用法: $0 [start|stop|restart|status|deploy|recover]"
  echo ""
  echo "命令说明:"
  echo "  start   - 启动服务"
  echo "  stop    - 停止服务"
  echo "  restart - 重启服务"
  echo "  status  - 查看服务状态"
  echo "  deploy  - 部署MCP服务"
  echo "  recover - 恢复MCP服务数据"
  echo "  help    - 显示此帮助信息"
  echo ""
  echo "示例:"
  echo "  $0 start   # 启动服务"
  echo "  $0 stop    # 停止服务"
  echo "  $0 restart # 重启服务"
  echo "  $0 status  # 查看服务状态"
  echo "  $0 deploy /path/to/mcp.zip # 部署MCP服务"
  echo "  $0 recover # 恢复MCP服务数据"
}

# 获取服务进程ID
get_service_pids() {
  ps -ef | grep java | grep "${APP_NAME}-.*.jar" | grep -v grep | awk '{print $2}'
}

# 检查服务状态
check_status() {
  PIDS=$(get_service_pids)
  if [ -n "${PIDS}" ]; then
    echo "服务正在运行中! PIDs: ${PIDS}"
    return 0
  else
    echo "服务未在运行中!"
    return 1
  fi
}

# 启动服务
start_service() {
  # 检查配置文件是否存在
  if [ ! -f "${CONFIG_PATH}/application.properties" ]; then
    echo "配置文件不存在: ${CONFIG_PATH}/application.properties"
    return 1
  fi

  if [ ! -f "${CONFIG_PATH}/logback-spring.xml" ]; then
    echo "配置文件不存在: ${CONFIG_PATH}/logback-spring.xml"
    return 1
  fi

  # 检查日志目录是否存在
  if [ ! -d "${LOG_DIR}" ]; then
    mkdir -p "${LOG_DIR}"
  fi

  # 检查进程是否已在运行
  PIDS=$(get_service_pids)
  if [ -n "${PIDS}" ]; then
    echo "服务已经在运行中! PIDs: ${PIDS}"
    return 0
  fi

  # 启动参数
  JAVA_OPTS="-Xms512m -Xmx1024m -XX:MetaspaceSize=128m -XX:MaxMetaspaceSize=256m"

  # 启动应用
  nohup ${JAVA_PATH} ${JAVA_OPTS} -jar ${JAR_PATH} --spring.config.location=file:${CONFIG_PATH}/application.properties --logging.config=file:${CONFIG_PATH}/logback-spring.xml > /dev/null 2>&1 &

  # 记录启动日志
  echo "$(date '+%Y-%m-%d %H:%M:%S') - 服务启动" >> ${LOG_DIR}/service.log

  # 检查启动是否成功
sleep 3
PIDS=$(get_service_pids)
if [ -n "${PIDS}" ]; then
  echo "服务启动成功! PIDs: ${PIDS}"
  return 0
else
  echo "服务启动失败，请查看日志: ${LOG_DIR}/run.log"
  return 1
fi
}

# 停止服务
stop_service() {
  # 检查日志目录是否存在
  if [ ! -d "${LOG_DIR}" ]; then
    mkdir -p "${LOG_DIR}"
  fi

  # 检查进程是否在运行
  PIDS=$(get_service_pids)
  if [ -z "${PIDS}" ]; then
    echo "服务未在运行中!"
    return 0
  fi

  # 尝试正常停止服务
echo "开始停止服务，PID: ${PIDS}"
for PID in ${PIDS}; do
  kill -15 ${PID} 2>/dev/null
  # 等待进程终止
  WAIT_TIME=0
  while ps -p ${PID} >/dev/null 2>&1 && [ ${WAIT_TIME} -lt 30 ]; do
    sleep 1
    WAIT_TIME=$((WAIT_TIME + 1))
    echo -n "."
  done
  echo
  
  # 如果进程仍在运行，强制终止
  if ps -p ${PID} >/dev/null 2>&1; then
    echo "服务停止超时，强制终止进程: ${PID}"
    kill -9 ${PID} 2>/dev/null
  else
    echo "服务已成功停止，PID: ${PID}"
  fi
  
  # 记录停止日志
  echo "$(date '+%Y-%m-%d %H:%M:%S') - 服务停止，PID: ${PID}" >> ${LOG_DIR}/service.log

done

# 检查是否还有进程在运行
PIDS=$(get_service_pids)
if [ -n "${PIDS}" ]; then
  echo "警告：仍有部分进程未停止! PIDs: ${PIDS}"
  return 1
else
  echo "所有服务进程已停止"
  return 0
fi
}

# 重启服务
restart_service() {
  # 检查日志目录是否存在
  if [ ! -d "${LOG_DIR}" ]; then
    mkdir -p "${LOG_DIR}"
  fi

  # 记录重启日志
echo "$(date '+%Y-%m-%d %H:%M:%S') - 开始重启服务" >> ${LOG_DIR}/service.log

  # 先停止服务
echo "正在停止服务..."
stop_service
STOP_RESULT=$?

if [ ${STOP_RESULT} -ne 0 ]; then
  echo "服务停止失败，请检查错误"
  echo "$(date '+%Y-%m-%d %H:%M:%S') - 服务停止失败，重启中断" >> ${LOG_DIR}/service.log
  return 1
fi

# 等待2秒
sleep 2

# 再启动服务
echo "正在启动服务..."
start_service
START_RESULT=$?

if [ ${START_RESULT} -ne 0 ]; then
  echo "服务启动失败，请检查错误"
  echo "$(date '+%Y-%m-%d %H:%M:%S') - 服务启动失败，重启失败" >> ${LOG_DIR}/service.log
  return 1
fi

# 记录重启成功日志
echo "$(date '+%Y-%m-%d %H:%M:%S') - 服务重启成功" >> ${LOG_DIR}/service.log

# 显示服务状态
ps -ef | grep java | grep ${APP_NAME} | grep -v grep

if [ $? -eq 0 ]; then
  echo "服务重启成功!"
  return 0
else
  echo "服务重启失败，请检查日志"  
  return 1
fi
}

# 部署MCP服务
deploy_service() {
  # 检查是否提供了zip文件路径
  if [ $# -eq 0 ]; then
    echo "错误: 请提供要部署的zip文件路径"
    echo "用法: $0 deploy <zip文件路径> [配置文件路径]"
    echo "示例: $0 deploy /path/to/mcp.zip"
    return 1
  fi

  ZIP_FILE="$1"
  CONFIG_FILE="$2"

  # 检查zip文件是否存在
  if [ ! -f "${ZIP_FILE}" ]; then
    echo "错误: 文件不存在: ${ZIP_FILE}"
    return 1
  fi

  # 检查文件是否为zip格式
  if [[ ! "${ZIP_FILE}" =~ \.zip$ ]]; then
    echo "错误: 文件格式错误，请上传zip文件"
    return 1
  fi

  # 检查服务是否在运行
  PIDS=$(get_service_pids)
  if [ -z "${PIDS}" ]; then
    echo "服务未运行，正在启动服务..."
    start_service
    if [ $? -ne 0 ]; then
      echo "服务启动失败，无法进行部署"
      return 1
    fi
    # 等待服务完全启动
    sleep 5
  fi

  # 构建请求URL
  COMMIT_URL="http://localhost:${SERVER_PORT}/mcp/deploy/commit"
  START_URL="http://localhost:${SERVER_PORT}/mcp/deploy/start"
  LOGS_URL="http://localhost:${SERVER_PORT}/mcp/deploy/logs/stream"
  INFO_URL="http://localhost:${SERVER_PORT}/mcp/deploy/info"

  echo "=========================================="
  echo "开始部署MCP服务..."
  echo "=========================================="
  echo "部署文件: ${ZIP_FILE}"

  # 调用部署接口
  if [ -n "${CONFIG_FILE}" ] && [ -f "${CONFIG_FILE}" ]; then
    echo "使用配置文件: ${CONFIG_FILE}"
    RESPONSE=$(curl -s -X POST "${COMMIT_URL}" \
      -F "file=@${ZIP_FILE}" \
      -F "config=$(cat ${CONFIG_FILE})")
  else
    RESPONSE=$(curl -s -X POST "${COMMIT_URL}" \
      -F "file=@${ZIP_FILE}")
  fi

  # 检查响应
  if [ $? -ne 0 ]; then
    echo "错误: 部署请求失败，请检查服务是否正常运行"
    return 1
  fi

  # 解析响应并提取deployId
  DEPLOY_ID=$(echo ${RESPONSE} | grep -o '"data":"[^"]*"' | cut -d'"' -f4)
  CODE=$(echo ${RESPONSE} | grep -o '"code":[^,}]*' | cut -d':' -f2)

  if [ "${CODE}" != "0" ] || [ -z "${DEPLOY_ID}" ]; then
    echo "部署提交失败!"
    echo "响应: ${RESPONSE}"
    return 1
  fi

  echo "部署提交成功!"
  echo "部署ID: ${DEPLOY_ID}"
  echo ""

  echo "部署已启动，正在监控部署进度..."
  echo "=========================================="
  echo "部署状态监控:"
  echo "http://localhost:${SERVER_PORT}/mcp/deploy/info/${DEPLOY_ID}"
  echo "=========================================="

  # 轮询部署状态
  MAX_RETRIES=120
  RETRY_COUNT=0
  DEPLOY_STATUS=""

  while [ ${RETRY_COUNT} -lt ${MAX_RETRIES} ]; do
    INFO_RESPONSE=$(curl -s "${INFO_URL}/${DEPLOY_ID}")
    DEPLOY_STATUS=$(echo ${INFO_RESPONSE} | grep -o '"status":"[^"]*"' | cut -d'"' -f4)
    
    if [ -n "${DEPLOY_STATUS}" ]; then
      echo "[$(date '+%H:%M:%S')] 部署状态: ${DEPLOY_STATUS}"
      
      # 检查是否部署成功
      if [ "${DEPLOY_STATUS}" = "SUCCESS" ]; then
        echo ""
        echo "=========================================="
        echo "部署成功!"
        echo "=========================================="
        echo "部署ID: ${DEPLOY_ID}"
        echo ""
        
        # 提取并打印所有servers中的name与deployUrl
        echo "部署的服务列表:"
        echo "------------------------------------------"
        
        # 创建临时文件存储服务器信息
        TEMP_FILE=$(mktemp)
        
        # 使用sed和grep提取servers数组中的信息
        echo ${INFO_RESPONSE} | sed 's/},{/|/g' | sed 's/\[//g' | sed 's/\]//g' | tr '|' '\n' | while read -r server; do
            name=$(echo "${server}" | grep -o '"name":"[^"]*"' | head -1 | cut -d'"' -f4)
            deployUrl=$(echo "${server}" | grep -o '"deployUrl":"[^"]*"' | head -1 | cut -d'"' -f4)
            
            if [ -n "${name}" ] && [ -n "${deployUrl}" ]; then
                echo "${name}|${deployUrl}" >> "${TEMP_FILE}"
            fi
        done
        
        # 读取并显示服务器信息
        if [ -s "${TEMP_FILE}" ]; then
            while IFS='|' read -r name url; do
                echo "服务名称: ${name}"
                echo "部署URL: ${url}"
                echo "------------------------------------------"
            done < "${TEMP_FILE}"
        else
            echo "未找到服务信息"
        fi
        
        # 删除临时文件
        rm -f "${TEMP_FILE}"

        return 0
      elif [ "${DEPLOY_STATUS}" = "FAILED" ]; then
        echo ""
        echo "=========================================="
        echo "部署失败!"
        echo "=========================================="
        echo "部署ID: ${DEPLOY_ID}"
        echo "失败原因: $(echo ${INFO_RESPONSE} | grep -o '"message":"[^"]*"' | cut -d'"' -f4)"
        echo "MCP URL: http://localhost:${SERVER_PORT}/mcp/deploy/info/${DEPLOY_ID}"
        return 1
      fi
    fi
    
    # 等待3秒后重试
    sleep 3
    RETRY_COUNT=$((RETRY_COUNT + 1))
  done

  # 超时处理
  echo ""
  echo "=========================================="
  echo "部署超时!"
  echo "=========================================="
  echo "部署ID: ${DEPLOY_ID}"
  echo "最终状态: ${DEPLOY_STATUS}"
  echo "MCP URL: http://localhost:${SERVER_PORT}/mcp/deploy/info/${DEPLOY_ID}"
  echo ""
  echo "部署可能仍在进行中，请通过以上URL查看详细状态"
  return 1
}

# 从FN接口恢复mcp_data.json
recover_from_fn_service() {
  local dry_run="true"
  local probe="false"

  while [ $# -gt 0 ]; do
    case "$1" in
      --dry-run)
        dry_run="true"
        ;;
      --force)
        dry_run="false"
        ;;
      --probe)
        probe="true"
        ;;
      *)
        echo "错误: 未知参数: $1"
        echo "用法: $0 recover [--dry-run|--force] [--probe]"
        return 1
        ;;
    esac
    shift
  done

  # 检查服务是否在运行
  PIDS=$(get_service_pids)
  if [ -z "${PIDS}" ]; then
    echo "服务未运行，正在启动服务..."
    start_service
    if [ $? -ne 0 ]; then
      echo "服务启动失败，无法恢复数据"
      return 1
    fi
    sleep 5
  fi

  RECOVER_URL="http://localhost:${SERVER_PORT}/mcp/fn/recover-from-fn?dryRun=${dry_run}&probe=${probe}"

  echo "=========================================="
  if [ "${dry_run}" = "true" ]; then
    echo "开始预览FN数据恢复结果..."
  else
    echo "开始从FN恢复mcp_data.json..."
  fi
  echo "接口: ${RECOVER_URL}"
  echo "=========================================="

  RESPONSE=$(curl -s -X POST "${RECOVER_URL}")
  if [ $? -ne 0 ]; then
    echo "错误: 恢复请求失败，请检查服务是否正常运行"
    return 1
  fi

  CODE=$(echo "${RESPONSE}" | grep -o '"code":[^,}]*' | head -1 | cut -d':' -f2 | tr -d '[:space:]')
  if [ "${CODE}" != "0" ]; then
    echo "从FN恢复数据失败!"
    echo "响应: ${RESPONSE}"
    return 1
  fi

  FN_COUNT=$(echo "${RESPONSE}" | grep -o '"fnCount":[^,}]*' | head -1 | cut -d':' -f2 | tr -d '[:space:]')
  RECOVERED_COUNT=$(echo "${RESPONSE}" | grep -o '"recoveredCount":[^,}]*' | head -1 | cut -d':' -f2 | tr -d '[:space:]')
  TRIGGER_COUNT=$(echo "${RESPONSE}" | grep -o '"triggerCount":[^,}]*' | head -1 | cut -d':' -f2 | tr -d '[:space:]')
  SERVER_COUNT=$(echo "${RESPONSE}" | grep -o '"serverCount":[^,}]*' | head -1 | cut -d':' -f2 | tr -d '[:space:]')

  echo "FN函数数: ${FN_COUNT}"
  echo "可恢复函数数: ${RECOVERED_COUNT}"
  echo "触发器数: ${TRIGGER_COUNT}"
  echo "可恢复Server数: ${SERVER_COUNT}"

  ARCHIVED_FILE=$(echo "${RESPONSE}" | grep -o '"archivedCorruptFile":"[^"]*"' | head -1 | cut -d'"' -f4)
  if [ -n "${ARCHIVED_FILE}" ]; then
    echo "损坏文件已归档: ${ARCHIVED_FILE}"
  fi

  if [ "${dry_run}" = "true" ]; then
    echo ""
    echo "预览完成，未写入文件。"
    echo "如需实际恢复，请执行: $0 recover --force [--probe]"
    return 0
  fi

  WRITTEN=$(echo "${RESPONSE}" | grep -o '"written":[^,}]*' | head -1 | cut -d':' -f2 | tr -d '[:space:]')
  if [ "${WRITTEN}" != "true" ]; then
    echo "恢复接口未确认写入成功!"
    echo "响应: ${RESPONSE}"
    return 1
  fi

  echo "$(date '+%Y-%m-%d %H:%M:%S') - 从FN恢复mcp_data.json成功" >> ${LOG_DIR}/service.log
  echo "恢复完成!"
  return 0
}

# 主函数
main() {
  # 如果没有提供参数，显示帮助信息
  if [ $# -eq 0 ]; then
    show_help
    return 1
  fi

  # 根据参数执行不同的操作
  case "$1" in
    start)
      start_service
      ;;
    stop)
      stop_service
      ;;
    restart)
      restart_service
      ;;
    status)
      check_status
      ;;
    deploy)
      shift
      deploy_service "$@"
      ;;
    recover)
      shift
      recover_from_fn_service "$@"
      ;;
    help)
      show_help
      ;;
    *)
      echo "无效的命令: $1"
      show_help
      return 1
      ;;
  esac
}

# 执行主函数
main "$@"

# 返回主函数的退出码
exit $?