package com.airline.ticket.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

@Component
public class XssFilter extends OncePerRequestFilter {
    private static final Pattern SCRIPT_PATTERN = Pattern.compile("<\\s*script[^>]*>.*?<\\s*/\\s*script\\s*>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern TAG_PATTERN = Pattern.compile("<[^>]+>");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        filterChain.doFilter(new XssRequestWrapper(request), response);
    }

    public static String sanitize(String input) {
        if (input == null) {
            return null;
        }
        String cleaned = SCRIPT_PATTERN.matcher(input).replaceAll("");
        cleaned = TAG_PATTERN.matcher(cleaned).replaceAll("");
        return cleaned.replace("javascript:", "");
    }

    private static final class XssRequestWrapper extends HttpServletRequestWrapper {
        private XssRequestWrapper(HttpServletRequest request) {
            super(request);
        }

        @Override
        public String getParameter(String name) {
            return sanitize(super.getParameter(name));
        }

        @Override
        public String[] getParameterValues(String name) {
            String[] values = super.getParameterValues(name);
            if (values == null) {
                return null;
            }
            String[] sanitized = new String[values.length];
            for (int i = 0; i < values.length; i++) {
                sanitized[i] = sanitize(values[i]);
            }
            return sanitized;
        }

        @Override
        public Map<String, String[]> getParameterMap() {
            Map<String, String[]> raw = super.getParameterMap();
            Map<String, String[]> sanitized = new LinkedHashMap<>();
            raw.forEach((k, v) -> {
                if (v == null) {
                    sanitized.put(k, null);
                } else {
                    String[] arr = new String[v.length];
                    for (int i = 0; i < v.length; i++) {
                        arr[i] = sanitize(v[i]);
                    }
                    sanitized.put(k, arr);
                }
            });
            return sanitized;
        }
    }
}
