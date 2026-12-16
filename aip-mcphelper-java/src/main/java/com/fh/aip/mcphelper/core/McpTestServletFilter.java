package com.fh.aip.mcphelper.core;

import jakarta.servlet.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Simple {@link Filter} which sets a value in a thread local. Used to verify whether MCP
 * executions happen on the thread processing the request or are offloaded.
 *
 * @author Daniel Garnier-Moiroux
 */
public class McpTestServletFilter implements Filter {

    public static final String THREAD_LOCAL_VALUE = McpTestServletFilter.class.getName();

    private static final ThreadLocal<String> holder = new ThreadLocal<>();

    @Override
    public void doFilter(ServletRequest servletRequest, ServletResponse servletResponse, FilterChain filterChain)
            throws IOException, ServletException {
        servletRequest.setCharacterEncoding(StandardCharsets.UTF_8);
        servletResponse.setCharacterEncoding(StandardCharsets.UTF_8);
        holder.set(THREAD_LOCAL_VALUE);
        try {
            filterChain.doFilter(servletRequest, servletResponse);
        }
        finally {
            holder.remove();
        }
    }

    public static String getThreadLocalValue() {
        return holder.get();
    }

}

