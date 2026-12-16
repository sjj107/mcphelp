package com.fh.aip.mcphelper.bean;

/**
 * 服务器状态枚举
 */
public enum ServerStatusEnum {
    /**
     * 未知
     */
    UNKNOWN(0, "未知"),
    /**
     * 正常
     */
    NORMAL(1, "正常"),
    /**
     * 异常
     */
    ERROR(2, "异常");

    private final int code;
    private final String name;

    ServerStatusEnum(int code, String name) {
        this.code = code;
        this.name = name;
    }

    public int getCode() {
        return code;
    }

    public String getName() {
        return name;
    }

    /**
     * 根据代码获取状态枚举
     * @param code 状态代码
     * @return 状态枚举
     */
    public static ServerStatusEnum fromCode(int code) {
        for (ServerStatusEnum status : ServerStatusEnum.values()) {
            if (status.code == code) {
                return status;
            }
        }
        return UNKNOWN;
    }
}
