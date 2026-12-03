package com.lunixi.spring;

import java.time.Duration;
import java.util.Set;
import com.lunixi.sdk.LunixiConfig;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Server configuration. Credential values are never included in diagnostics. */
@ConfigurationProperties("lunixi")
public final class LunixiProperties {
    private String baseUrl;
    private Set<String> allowedOrigins = Set.of();
    private String keyId;
    private String privateKey;
    private String webhookSecret;
    private String storageKey;
    private LunixiConfig.Environment environment = LunixiConfig.Environment.TEST;
    private Duration timeout = Duration.ofSeconds(30);
    private boolean jdbcLedgerEnabled;
    private String tablePrefix = "lunixi_";
    private final Wallet wallet = new Wallet();
    public String getBaseUrl() { return baseUrl; }
    public void setBaseUrl(String value) { baseUrl = value; }
    public Set<String> getAllowedOrigins() { return allowedOrigins; }
    public void setAllowedOrigins(Set<String> value) { allowedOrigins = value; }
    public String getKeyId() { return keyId; }
    public void setKeyId(String value) { keyId = value; }
    public String getPrivateKey() { return privateKey; }
    public void setPrivateKey(String value) { privateKey = value; }
    public String getWebhookSecret() { return webhookSecret; }
    public void setWebhookSecret(String value) { webhookSecret = value; }
    public String getStorageKey() { return storageKey; }
    public void setStorageKey(String value) { storageKey = value; }
    public LunixiConfig.Environment getEnvironment() { return environment; }
    public void setEnvironment(LunixiConfig.Environment value) { environment = value; }
    public Duration getTimeout() { return timeout; }
    public void setTimeout(Duration value) { timeout = value; }
    public boolean isJdbcLedgerEnabled() { return jdbcLedgerEnabled; }
    public void setJdbcLedgerEnabled(boolean value) { jdbcLedgerEnabled = value; }
    public String getTablePrefix() { return tablePrefix; }
    public void setTablePrefix(String value) { tablePrefix = value; }
    public Wallet getWallet() { return wallet; }
    @Override public String toString() { return "LunixiProperties[credentials=[REDACTED]]"; }

    /** {@code lunixi.wallet.*} */
    public static final class Wallet {
        private final CustomerSession customerSession = new CustomerSession();
        public CustomerSession getCustomerSession() { return customerSession; }
    }

    /**
     * {@code lunixi.wallet.customer-session.*}: merchant-vouched wallet customer sessions. Off unless
     * {@code enabled}; the encryption key is never included in diagnostics.
     */
    public static final class CustomerSession {
        private boolean enabled;
        private String clientInstanceId;
        private String clientInstanceIdFile = "lunixi/wallet-client-instance-id";
        private String clientLabel;
        private Duration refreshSkew = Duration.ofSeconds(30);
        private String cacheName = "lunixi-wallet-customer-sessions";
        private String encryptionKey;
        private int lockStripes = 64;
        /** @return whether the wallet customer session beans are created */
        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean value) { enabled = value; }
        /** @return this installation's stable id; blank creates one once in {@link #getClientInstanceIdFile()} */
        public String getClientInstanceId() { return clientInstanceId; }
        public void setClientInstanceId(String value) { clientInstanceId = value; }
        /** @return where a generated client instance id is kept (relative to the working directory unless absolute) */
        public String getClientInstanceIdFile() { return clientInstanceIdFile; }
        public void setClientInstanceIdFile(String value) { clientInstanceIdFile = value; }
        /** @return the store name shown in the code message (2–64 characters) */
        public String getClientLabel() { return clientLabel; }
        public void setClientLabel(String value) { clientLabel = value; }
        /** @return how long before expiry the access token is refreshed (0–600 seconds) */
        public Duration getRefreshSkew() { return refreshSkew; }
        public void setRefreshSkew(Duration value) { refreshSkew = value; }
        /** @return the name of the cache (of the application's {@code CacheManager}) that keeps the sessions */
        public String getCacheName() { return cacheName; }
        public void setCacheName(String value) { cacheName = value; }
        /** @return a base64-encoded random 32-byte AES-256-GCM key for the stored sessions */
        public String getEncryptionKey() { return encryptionKey; }
        public void setEncryptionKey(String value) { encryptionKey = value; }
        /** @return the number of in-JVM refresh locks */
        public int getLockStripes() { return lockStripes; }
        public void setLockStripes(int value) { lockStripes = value; }
        @Override public String toString() { return "CustomerSession[enabled=" + enabled + ", encryptionKey=[REDACTED]]"; }
    }
}
