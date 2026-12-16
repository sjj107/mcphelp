package com.fh.aip.mcphelper.bean;

public class ResultBean<T> {

    private static final int CODE_SUCCESS = 0;

    private static final int CODE_ERROR = -1;

    private static final String MSG_SUCCESS = "操作成功";

    private static final String MSG_ERROR = "操作失败";

    /**
     * 状态码
     * 0-成功
     * -1-失败
     */
    private int code;

    /**
     * 消息
     */
    private String message;

    /**
     * 数据
     */
    private T data;

    public ResultBean() {
    }

    public ResultBean(int code, String message, T data) {
        this.code = code;
        this.message = message;
        this.data = data;
    }

    // 成功响应
    public static <T> ResultBean<T> success() {
        return new ResultBean<>(CODE_SUCCESS, MSG_SUCCESS, null);
    }

    public static <T> ResultBean<T> success(T data) {
        return new ResultBean<>(CODE_SUCCESS, MSG_SUCCESS, data);
    }

    public static <T> ResultBean<T> success(String message, T data) {
        return new ResultBean<>(CODE_SUCCESS, message, data);
    }

    public static <T> ResultBean<T> success(int code, T data) {
        return new ResultBean<>(code, MSG_SUCCESS, data);
    }

    public static <T> ResultBean<T> success(int code, String message, T data) {
        return new ResultBean<>(code, message, data);
    }

    // 失败响应
    public static <T> ResultBean<T> failure() {
        return new ResultBean<>(CODE_ERROR, MSG_ERROR, null);
    }

    public static <T> ResultBean<T> failure(String message) {
        return new ResultBean<>(CODE_ERROR, message, null);
    }

    public static <T> ResultBean<T> failure(int code, String message) {
        return new ResultBean<>(code, message, null);
    }

    public static <T> ResultBean<T> failure(int code, String message, T data) {
        return new ResultBean<>(code, message, data);
    }

    public int getCode() {
        return code;
    }

    public void setCode(int code) {
        this.code = code;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public T getData() {
        return data;
    }

    public void setData(T data) {
        this.data = data;
    }
}
