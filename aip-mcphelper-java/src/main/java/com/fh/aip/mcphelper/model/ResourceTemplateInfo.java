package com.fh.aip.mcphelper.model;

import java.lang.reflect.Method;

public class ResourceTemplateInfo {

    /**
     * 唯一标识符
     */
    private String uriTemplate;

    /**
     * 名称
     */
    private String name;

    /**
     * 标题
     */
    private String title;

    /**
     * 描述
     */
    private String description;

    /**
     * MIME类型
     */
    private String mimeType;

    private Method javaMethod;

    public ResourceTemplateInfo(String uriTemplate, String name, String title, String description, String mimeType) {
        this.uriTemplate = uriTemplate;
        this.name = name;
        this.title = title;
        this.description = description;
        this.mimeType = mimeType;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getMimeType() {
        return mimeType;
    }

    public void setMimeType(String mimeType) {
        this.mimeType = mimeType;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getUriTemplate() {
        return uriTemplate;
    }

    public void setUriTemplate(String uriTemplate) {
        this.uriTemplate = uriTemplate;
    }

    public Method getJavaMethod() {
        return javaMethod;
    }

    public void setJavaMethod(Method javaMethod) {
        this.javaMethod = javaMethod;
    }

}
