package com.lunixi.spring.wallet;

import java.nio.file.Path;
import com.lunixi.sdk.LunixiClient;
import com.lunixi.sdk.wallet.WalletCustomerTokenStore;
import com.lunixi.spring.LunixiAutoConfiguration;
import com.lunixi.spring.LunixiProperties;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.context.annotation.Bean;

/**
 * Wallet customer sessions ({@code lunixi.wallet.customer-session.enabled=true}): an encrypted
 * {@link WalletCustomerTokenStore} on the application's {@link CacheManager}, a per-customer refresh lock, this
 * installation's client id and {@link WalletCustomers}. Every bean backs off when the application declares its own.
 * No endpoints are registered.
 */
@AutoConfiguration(after = LunixiAutoConfiguration.class)
@EnableConfigurationProperties(LunixiProperties.class)
@ConditionalOnProperty(name = "lunixi.wallet.customer-session.enabled", havingValue = "true")
public class LunixiWalletCustomerSessionAutoConfiguration {

    @Bean @ConditionalOnMissingBean
    public WalletCustomerSessionLock lunixiWalletCustomerSessionLock(LunixiProperties properties) {
        return new StripedWalletCustomerSessionLock(session(properties).getLockStripes());
    }

    @Bean @ConditionalOnMissingBean
    public WalletCustomerRecordCipher lunixiWalletCustomerRecordCipher(LunixiProperties properties) {
        return AesGcmWalletCustomerRecordCipher.fromBase64(session(properties).getEncryptionKey());
    }

    @Bean @ConditionalOnMissingBean
    public WalletCustomerTokenStore lunixiWalletCustomerTokenStore(LunixiProperties properties, ObjectProvider<CacheManager> cacheManagers,
                                                                   WalletCustomerRecordCipher cipher, WalletCustomerSessionLock lock) {
        CacheManager cacheManager = cacheManagers.getIfUnique();
        if (cacheManager == null) {
            throw new IllegalStateException("Wallet customer sessions need one CacheManager bean (for example Redis), or declare your own WalletCustomerTokenStore bean.");
        }
        String name = session(properties).getCacheName();
        Cache cache = cacheManager.getCache(name);
        if (cache == null) {
            throw new IllegalStateException("The CacheManager has no cache named '" + name + "' (lunixi.wallet.customer-session.cache-name).");
        }
        return new CacheWalletCustomerTokenStore(cache, cipher, lock);
    }

    @Bean @ConditionalOnMissingBean
    public WalletClientInstanceId lunixiWalletClientInstanceId(LunixiProperties properties) {
        LunixiProperties.CustomerSession session = session(properties);
        return new WalletClientInstanceId(session.getClientInstanceId(), Path.of(session.getClientInstanceIdFile()));
    }

    @Bean @ConditionalOnMissingBean
    public WalletCustomers lunixiWalletCustomers(LunixiClient client, WalletCustomerTokenStore tokenStore,
                                                 WalletClientInstanceId clientInstanceId, LunixiProperties properties) {
        LunixiProperties.CustomerSession session = session(properties);
        return new WalletCustomers(client, tokenStore, clientInstanceId, session.getClientLabel(),
                Math.toIntExact(session.getRefreshSkew().toSeconds()));
    }

    private static LunixiProperties.CustomerSession session(LunixiProperties properties) {
        return properties.getWallet().getCustomerSession();
    }
}
