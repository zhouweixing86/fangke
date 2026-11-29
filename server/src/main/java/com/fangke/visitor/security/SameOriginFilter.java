package com.fangke.visitor.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.net.URI;
import java.util.Collections;
import java.util.Enumeration;

/**
 * 同源请求跳过 CORS 校验。
 *
 * <p>为什么需要：浏览器发 POST/PUT/DELETE 时**即使同源也会带 {@code Origin} 头**，
 * 而 Spring 的 CORS 处理只看白名单（`fangke.cors-allowed-origins`），
 * 于是管理端用域名打开后登录就报 `403 Invalid CORS request`（响应体正好 20 字节）。
 *
 * <p>做法：当 Origin 与当前请求的 Host + 协议一致（同源）时，把 Origin 头摘掉再往下走，
 * Spring 便不会把它当跨域请求；只有**真正的跨域**才走白名单校验。
 * 协议用 nginx 传来的 `X-Forwarded-Proto`，Host 用 `X-Forwarded-Host`（nginx 默认只设 Host）。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class SameOriginFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String origin = request.getHeader("Origin");
        if (origin != null && isSameOrigin(origin, request)) {
            chain.doFilter(new OriginStrippedRequest(request), response);
            return;
        }
        chain.doFilter(request, response);
    }

    /** Origin 与请求自身的主机 + 协议是否一致（端口忽略：nginx 反代后端口已经变了）。 */
    static boolean isSameOrigin(String origin, HttpServletRequest request) {
        try {
            URI uri = URI.create(origin);
            String originHost = uri.getHost();
            String originScheme = uri.getScheme();
            if (originHost == null || originScheme == null) {
                return false;
            }
            String host = firstValue(request.getHeader("X-Forwarded-Host"));
            if (host == null) {
                host = firstValue(request.getHeader("Host"));
            }
            if (host == null) {
                host = request.getServerName();
            }
            if (host == null) {
                return false;
            }
            int colon = host.indexOf(':');
            if (colon > 0) {
                host = host.substring(0, colon);
            }
            String scheme = firstValue(request.getHeader("X-Forwarded-Proto"));
            if (scheme == null) {
                scheme = request.getScheme();
            }
            return originHost.equalsIgnoreCase(host) && originScheme.equalsIgnoreCase(scheme);
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static String firstValue(String header) {
        if (header == null || header.isBlank()) {
            return null;
        }
        int comma = header.indexOf(',');
        String value = (comma > 0 ? header.substring(0, comma) : header).trim();
        return value.isEmpty() ? null : value;
    }

    /** 摘掉 Origin 相关头的请求包装（其余原样透传）。 */
    private static final class OriginStrippedRequest extends HttpServletRequestWrapper {

        private OriginStrippedRequest(HttpServletRequest request) {
            super(request);
        }

        @Override
        public String getHeader(String name) {
            return isOrigin(name) ? null : super.getHeader(name);
        }

        @Override
        public Enumeration<String> getHeaders(String name) {
            return isOrigin(name) ? Collections.emptyEnumeration() : super.getHeaders(name);
        }

        private boolean isOrigin(String name) {
            return name != null && "Origin".equalsIgnoreCase(name);
        }
    }
}
