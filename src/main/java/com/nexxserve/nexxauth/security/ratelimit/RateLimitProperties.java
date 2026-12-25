package com.nexxserve.nexxauth.security.ratelimit;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Per-IP rate limits for the auth endpoints ({@code app.rate-limit.*}). Each
 * limit is a token bucket: {@code capacity} requests are allowed immediately,
 * then {@code refillPerMinute} tokens are restored every minute.
 */
@ConfigurationProperties(prefix = "app.rate-limit")
public class RateLimitProperties {

    private boolean enabled = true;

    private Limit login = new Limit(5, 1);

    private Limit register = new Limit(3, 1);

    /** Refresh-token rotation: higher cap than login because legit clients
     * rotate on every access-token expiry (15 min); still throttles token
     * enumeration / replay probing. */
    private Limit refresh = new Limit(10, 2);

    /** Public slug suggestions (register form): debounced as the user types,
     * so the cap is generous; still stops slug-space enumeration per IP. */
    private Limit suggestions = new Limit(60, 30);

    /** Public "send me a code / link" requests (OTP login, address
     * verification, password reset). Each one can cost an SMS or email, so the
     * per-IP budget is small; the per-address resend interval still applies. */
    private Limit verificationRequest = new Limit(5, 2);

    /** Public code checks (verify a code, confirm a password reset, solve a
     * login challenge, delete an account with a code). */
    private Limit verificationVerify = new Limit(10, 5);

    /** Payments created per organisation (not per IP: a tenant's backend
     * calls from few addresses). Each one can prompt a payer's phone. */
    private Limit payments = new Limit(60, 60);

    /** Test webhooks queued per organisation. */
    private Limit webhookTests = new Limit(5, 5);


    /** Backing store: "in-memory" (default) or "redis". */
    private String store = "in-memory";

    private Redis redis = new Redis();

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getStore() {
        return store;
    }

    public void setStore(String store) {
        this.store = store;
    }

    public Redis getRedis() {
        return redis;
    }

    public void setRedis(Redis redis) {
        this.redis = redis;
    }

    public Limit getVerificationRequest() {
        return verificationRequest;
    }

    public void setVerificationRequest(Limit verificationRequest) {
        this.verificationRequest = verificationRequest;
    }

    public Limit getVerificationVerify() {
        return verificationVerify;
    }

    public void setVerificationVerify(Limit verificationVerify) {
        this.verificationVerify = verificationVerify;
    }

    public Limit getPayments() {
        return payments;
    }

    public void setPayments(Limit payments) {
        this.payments = payments;
    }

    public Limit getWebhookTests() {
        return webhookTests;
    }

    public void setWebhookTests(Limit webhookTests) {
        this.webhookTests = webhookTests;
    }

    public Limit getLogin() {
        return login;
    }

    public void setLogin(Limit login) {
        this.login = login;
    }

    public Limit getRegister() {
        return register;
    }

    public void setRegister(Limit register) {
        this.register = register;
    }

    public Limit getRefresh() {
        return refresh;
    }

    public void setRefresh(Limit refresh) {
        this.refresh = refresh;
    }

    public Limit getSuggestions() {
        return suggestions;
    }

    public void setSuggestions(Limit suggestions) {
        this.suggestions = suggestions;
    }


    /** Connection details for the Redis-backed store. */
    public static class Redis {

        /** Full connection URL ({@code redis://} or {@code rediss://}, as
         * Heroku's {@code REDIS_URL}); when set it replaces host/port/password/ssl. */
        private String url;

        /** Verify the server certificate on TLS. Heroku Redis presents a
         * self-signed certificate, so it needs {@code false}. */
        private boolean verifyPeer = true;

        public String getUrl() {
            return url;
        }

        public void setUrl(String url) {
            this.url = url;
        }

        public boolean isVerifyPeer() {
            return verifyPeer;
        }

        public void setVerifyPeer(boolean verifyPeer) {
            this.verifyPeer = verifyPeer;
        }

        private String host = "localhost";

        private int port = 6379;

        private String password;

        private boolean ssl = false;

        public String getHost() {
            return host;
        }

        public void setHost(String host) {
            this.host = host;
        }

        public int getPort() {
            return port;
        }

        public void setPort(int port) {
            this.port = port;
        }

        public String getPassword() {
            return password;
        }

        public void setPassword(String password) {
            this.password = password;
        }

        public boolean isSsl() {
            return ssl;
        }

        public void setSsl(boolean ssl) {
            this.ssl = ssl;
        }
    }

    public static class Limit {

        private int capacity;

        private int refillPerMinute;

        public Limit() {
        }

        public Limit(int capacity, int refillPerMinute) {
            this.capacity = capacity;
            this.refillPerMinute = refillPerMinute;
        }

        public int getCapacity() {
            return capacity;
        }

        public void setCapacity(int capacity) {
            this.capacity = capacity;
        }

        public int getRefillPerMinute() {
            return refillPerMinute;
        }

        public void setRefillPerMinute(int refillPerMinute) {
            this.refillPerMinute = refillPerMinute;
        }
    }
}
