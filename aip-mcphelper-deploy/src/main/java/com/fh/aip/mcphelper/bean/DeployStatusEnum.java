package com.fh.aip.mcphelper.bean;

public enum DeployStatusEnum {

    /**
     * 新建
     */
    NEW(0),

    /**
     * 运行中
     */
    RUNNING(1),

    /**
     * 成功
     */
    SUCCESS(2),

    /**
     * 失败
     */
    FAILED(3),

    /**
     * 停止
     */
    STOP(4);

    /**
     * 状态码
     */
    private final int status;

    DeployStatusEnum(int status) {
        this.status = status;
    }

    public int getStatus() {
        return status;
    }
}
