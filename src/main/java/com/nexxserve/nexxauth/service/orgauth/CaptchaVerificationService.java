package com.nexxserve.nexxauth.service.orgauth;

import com.nexxserve.nexxauth.exception.BadRequestException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

@Component
public class CaptchaVerificationService {
    private static final Logger log = LoggerFactory.getLogger(CaptchaVerificationService.class);

    private final String verifyUrl;
    private final String secret;
    private final HttpClient httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();

    public CaptchaVerificationService(
            @Value("${app.captcha.verify-url:https://challenges.cloudflare.com/turnstile/v0/siteverify}") String verifyUrl,
            @Value("${app.captcha.secret:}") String secret) {
        this.verifyUrl = verifyUrl == null ? "" : verifyUrl.trim();
        this.secret = secret == null ? "" : secret.trim();
    }

    public boolean isConfigured() {
        return !secret.isBlank();
    }

    public void verifyRequired(String token, String remoteIp) {
        if (!isConfigured()) {
            throw new BadRequestException("CAPTCHA is required but not configured on the server");
        }
        if (token == null || token.isBlank()) {
            throw new BadRequestException("CAPTCHA token is required");
        }
        try {
            String body = "secret=" + enc(secret) + "&response=" + enc(token.trim())
                    + (remoteIp == null || remoteIp.isBlank() ? "" : "&remoteip=" + enc(remoteIp));
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(verifyUrl))
                    .timeout(Duration.ofSeconds(3))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200 || response.body() == null || !response.body().contains("\"success\":true")) {
                log.warn("CAPTCHA verification failed status={} body={}", response.statusCode(), safeBody(response.body()));
                throw new BadRequestException("CAPTCHA verification failed");
            }
        } catch (BadRequestException e) {
            throw e;
        } catch (Exception e) {
            log.warn("CAPTCHA verification error: {}", e.toString());
            throw new BadRequestException("CAPTCHA verification failed");
        }
    }

    private static String enc(String v) { return URLEncoder.encode(v, StandardCharsets.UTF_8); }
    private static String safeBody(String b) {
        if (b == null) return "";
        return b.length() > 300 ? b.substring(0, 300) : b;
    }
}
