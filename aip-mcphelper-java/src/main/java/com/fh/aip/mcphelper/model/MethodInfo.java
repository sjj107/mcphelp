package com.fh.aip.mcphelper.model;

import java.util.Arrays;

/**
 * HTTP Method Info
 */
public class MethodInfo {
    private String method;
    private String path;
    private String[] produces;

    public MethodInfo() {}

    public MethodInfo(String method, String path, String[] produces) {
        this.method = method;
        this.path = path;
        this.produces = produces;
    }

    // Getters and Setters
    public String getMethod() { return method; }
    public void setMethod(String method) { this.method = method; }

    public String getPath() { return path; }
    public void setPath(String path) { this.path = path; }

    public String[] getProduces() { return produces; }
    public void setProduces(String[] produces) { this.produces = produces; }

    @Override
    public String toString() {
        return "MethodInfo{" +
                "method='" + method + '\'' +
                ", path='" + path + '\'' +
                ", produces=" + Arrays.toString(produces) +
                '}';
    }
}
