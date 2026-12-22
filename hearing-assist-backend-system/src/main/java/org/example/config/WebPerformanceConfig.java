package org.example.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.web.embedded.tomcat.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.Compression;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.util.unit.DataSize;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * V4.6 传输性能配置（代码内生效，不依赖被 .dockerignore 排除的 application.yml）。
 *
 * <p>两件事：</p>
 * <ol>
 *   <li>开启 Tomcat gzip 压缩：V4.5 实测生产 JS 372KB / CSS 168KB 明文传输且无
 *       Content-Encoding，压缩后约 129KB / 26KB，手机弱网首屏收益最大。</li>
 *   <li>静态资源缓存策略：/assets 下是 Vite 内容哈希产物，可永久 immutable 缓存；
 *       index.html 必须 no-cache，保证发版后用户立刻拿到新的资源引用。</li>
 * </ol>
 */
@Configuration
public class WebPerformanceConfig {

    /** 需要压缩的响应类型（含 Vite 产物的 text/javascript 与 SVG）。 */
    private static final String[] COMPRESSIBLE_MIME_TYPES = {
            "text/html",
            "text/xml",
            "text/plain",
            "text/css",
            "text/javascript",
            "application/javascript",
            "application/json",
            "application/xml",
            "image/svg+xml"
    };

    @Bean
    public WebServerFactoryCustomizer<TomcatServletWebServerFactory> compressionCustomizer() {
        return factory -> {
            Compression compression = new Compression();
            compression.setEnabled(true);
            compression.setMinResponseSize(DataSize.ofKilobytes(2));
            compression.setMimeTypes(COMPRESSIBLE_MIME_TYPES);
            factory.setCompression(compression);
        };
    }

    @Bean
    public FilterRegistrationBean<OncePerRequestFilter> staticCacheHeaderFilter() {
        OncePerRequestFilter filter = new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(HttpServletRequest request,
                                            HttpServletResponse response,
                                            FilterChain filterChain)
                    throws ServletException, IOException {
                String uri = request.getRequestURI();
                if (uri != null) {
                    if (uri.startsWith("/assets/")) {
                        // Vite 文件名带内容哈希：内容变更必然换 URL，可安全强缓存一年
                        response.setHeader("Cache-Control", "public, max-age=31536000, immutable");
                    } else if ("/".equals(uri) || "/index.html".equals(uri)) {
                        // 入口 HTML 每次校验，避免发版后仍引用旧哈希资源
                        response.setHeader("Cache-Control", "no-cache");
                    }
                }
                filterChain.doFilter(request, response);
            }
        };

        FilterRegistrationBean<OncePerRequestFilter> registration = new FilterRegistrationBean<>(filter);
        registration.addUrlPatterns("/*");
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        registration.setName("staticCacheHeaderFilter");
        return registration;
    }
}
