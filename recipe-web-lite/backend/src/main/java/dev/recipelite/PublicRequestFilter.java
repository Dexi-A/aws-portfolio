package dev.recipelite;

import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
class PublicRequestFilter extends OncePerRequestFilter {
    private static final Logger log = LoggerFactory.getLogger(PublicRequestFilter.class);
    private final String release;

    PublicRequestFilter(@Value("${recipe.release}") String release) {
        this.release = release;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String requestId = UUID.randomUUID().toString();
        long started = System.nanoTime();
        response.setHeader("X-Request-Id", requestId);
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setHeader("Referrer-Policy", "no-referrer");
        response.setHeader("Content-Security-Policy",
                "default-src 'self'; object-src 'none'; frame-ancestors 'none'; base-uri 'none'");
        response.setHeader("Cache-Control", "no-store");

        try (var context = MDC.putCloseable("requestId", requestId)) {
            if ("GET".equals(request.getMethod()) || "HEAD".equals(request.getMethod())) {
                chain.doFilter(request, response);
            } else {
                response.setHeader("Allow", "GET, HEAD");
                response.setStatus(HttpServletResponse.SC_METHOD_NOT_ALLOWED);
            }
            // Successful internal probes would otherwise dominate a short learning run's logs.
            if (!"/health/ready".equals(request.getRequestURI()) || response.getStatus() >= 400) {
                log.atInfo().addKeyValue("status", response.getStatus())
                        .addKeyValue("durationMs", TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started))
                        .addKeyValue("release", release).log("http_request");
            }
        }
    }
}
