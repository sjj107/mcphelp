package com.fh.aip.mcpserver;

import com.fh.aip.mcphelper.FastMCP;

public class Main {
    public static void main(String[] args) throws Exception {
        // 本地启动
        FastMCP fastMCP = new FastMCP();
        fastMCP.run(3000);
    }
}
