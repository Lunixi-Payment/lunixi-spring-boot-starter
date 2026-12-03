package com.lunixi.spring.wallet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import com.lunixi.sdk.LunixiClient;
import com.lunixi.sdk.auth.Ed25519KeyPair;
import com.lunixi.sdk.wallet.InMemoryWalletCustomerTokenStore;
import com.lunixi.sdk.wallet.WalletCustomerSessionRecord;
import com.lunixi.sdk.wallet.WalletCustomerTokenStore;
import com.lunixi.sdk.wallet.WalletPortalClient;
import com.lunixi.spring.LunixiAutoConfiguration;
import com.lunixi.spring.LunixiProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.cache.CacheManager;
import org.springframework.cache.concurrent.ConcurrentMapCache;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;

class WalletCustomerSessionTest {
    private static final String CUSTOMER = "program-1:customer-42";
    private static final long NOW = 1_900_000_000L;
    private static final Clock CLOCK = Clock.fixed(Instant.ofEpochSecond(NOW), ZoneOffset.UTC);

    @TempDir Path directory;

    private static String key() {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        return Base64.getEncoder().encodeToString(key);
    }

    private static CacheWalletCustomerTokenStore store(ConcurrentMapCache cache, String key) {
        return new CacheWalletCustomerTokenStore(cache, AesGcmWalletCustomerRecordCipher.fromBase64(key), new StripedWalletCustomerSessionLock(4), CLOCK);
    }

    private ApplicationContextRunner runner() {
        return new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(LunixiAutoConfiguration.class, LunixiWalletCustomerSessionAutoConfiguration.class))
            .withPropertyValues("lunixi.base-url=https://gateway.invalid", "lunixi.allowed-origins[0]=https://gateway.invalid", "lunixi.key-id=test-key",
                "lunixi.private-key=" + Ed25519KeyPair.generate().privateKeyPem());
    }

    private ApplicationContextRunner enabled() {
        return runner().withBean(CacheManager.class, ConcurrentMapCacheManager::new).withPropertyValues(
            "lunixi.wallet.customer-session.enabled=true", "lunixi.wallet.customer-session.client-label=Example Store",
            "lunixi.wallet.customer-session.encryption-key=" + key(),
            "lunixi.wallet.customer-session.client-instance-id-file=" + directory.resolve("client-instance-id"));
    }

    @Test void storeRoundTripIsEncryptedAndKeyedByHash() {
        ConcurrentMapCache cache = new ConcurrentMapCache("sessions");
        CacheWalletCustomerTokenStore store = store(cache, key());
        WalletCustomerSessionRecord record = new WalletCustomerSessionRecord("at_cust_round_trip", "at_custr_round_trip", "sess-1", NOW + 900, NOW + 86_400);
        store.set(CUSTOMER, record);

        assertThat(cache.getNativeCache()).hasSize(1).containsOnlyKeys(CacheWalletCustomerTokenStore.cacheKey(CUSTOMER));
        assertThat(CacheWalletCustomerTokenStore.cacheKey(CUSTOMER)).doesNotContain(CUSTOMER);
        String raw = (String) cache.getNativeCache().get(CacheWalletCustomerTokenStore.cacheKey(CUSTOMER));
        assertThat(raw).startsWith("v1.").doesNotContain("at_cust_round_trip").doesNotContain("at_custr_round_trip");
        assertThat(store.get(CUSTOMER)).contains(record);

        WalletCustomerSessionRecord withoutSession = new WalletCustomerSessionRecord("at_cust_x", "at_custr_x", null, NOW + 900, NOW + 86_400);
        store.set(CUSTOMER, withoutSession);
        assertThat(store.get(CUSTOMER)).contains(withoutSession);

        store.delete(CUSTOMER);
        assertThat(store.get(CUSTOMER)).isEmpty();
    }

    @Test void recordsOfAnotherCustomerOrKeyAndDamagedRecordsReadAsNoSession() {
        ConcurrentMapCache cache = new ConcurrentMapCache("sessions");
        String key = key();
        store(cache, key).set(CUSTOMER, new WalletCustomerSessionRecord("at_cust_a", "at_custr_a", "sess-1", NOW + 900, NOW + 86_400));
        Object sealed = cache.getNativeCache().get(CacheWalletCustomerTokenStore.cacheKey(CUSTOMER));

        cache.put(CacheWalletCustomerTokenStore.cacheKey("program-1:someone-else"), sealed);
        assertThat(store(cache, key).get("program-1:someone-else")).isEmpty();
        assertThat(store(cache, key()).get(CUSTOMER)).isEmpty();

        cache.put(CacheWalletCustomerTokenStore.cacheKey(CUSTOMER), "v1.damaged");
        assertThat(store(cache, key).get(CUSTOMER)).isEmpty();
    }

    @Test void expiredRefreshTokenIsNotKeptAndIsEvicted() {
        ConcurrentMapCache cache = new ConcurrentMapCache("sessions");
        String key = key();
        store(cache, key).set(CUSTOMER, new WalletCustomerSessionRecord("at_cust_a", "at_custr_a", "sess-1", NOW - 60, NOW));
        assertThat(cache.getNativeCache()).isEmpty();

        store(cache, key).set(CUSTOMER, new WalletCustomerSessionRecord("at_cust_a", "at_custr_a", "sess-1", NOW + 60, NOW + 120));
        CacheWalletCustomerTokenStore later = new CacheWalletCustomerTokenStore(cache, AesGcmWalletCustomerRecordCipher.fromBase64(key),
            new StripedWalletCustomerSessionLock(4), Clock.fixed(Instant.ofEpochSecond(NOW + 120), ZoneOffset.UTC));
        assertThat(later.get(CUSTOMER)).isEmpty();
        assertThat(cache.getNativeCache()).isEmpty();
    }

    @Test void lockIsSingleFlightPerCustomer() throws Exception {
        StripedWalletCustomerSessionLock lock = new StripedWalletCustomerSessionLock(16);
        AtomicInteger inside = new AtomicInteger();
        AtomicInteger widest = new AtomicInteger();
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Future<Integer>> results = new ArrayList<>();
            for (int index = 0; index < 8; index++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return lock.withLock(CUSTOMER, () -> {
                        widest.accumulateAndGet(inside.incrementAndGet(), Math::max);
                        try { Thread.sleep(20); } catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
                        inside.decrementAndGet();
                        return 1;
                    });
                }));
            }
            start.countDown();
            for (Future<Integer> result : results) { assertThat(result.get(10, TimeUnit.SECONDS)).isEqualTo(1); }
        } finally {
            pool.shutdownNow();
        }
        assertThat(widest.get()).isEqualTo(1);
        assertThat(lock.stripeOf(CUSTOMER)).isSameAs(lock.stripeOf(CUSTOMER));
        assertThatThrownBy(() -> new StripedWalletCustomerSessionLock(0)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test void storeRunsRefreshUnderTheConfiguredLock() {
        AtomicInteger locked = new AtomicInteger();
        WalletCustomerSessionLock counting = new WalletCustomerSessionLock() {
            @Override public <T> T withLock(String customerKey, java.util.function.Supplier<T> work) { locked.incrementAndGet(); return work.get(); }
        };
        CacheWalletCustomerTokenStore store = new CacheWalletCustomerTokenStore(new ConcurrentMapCache("sessions"), AesGcmWalletCustomerRecordCipher.fromBase64(key()), counting, CLOCK);
        assertThat(store.withLock(CUSTOMER, () -> "refreshed")).isEqualTo("refreshed");
        assertThat(locked).hasValue(1);
    }

    @Test void clientInstanceIdIsGeneratedOncePersistedAndConfiguredIdWins() throws Exception {
        Path file = directory.resolve("nested/client-instance-id");
        String first = new WalletClientInstanceId(null, file).get();
        assertThat(first).matches("[a-f0-9]{32}");
        assertThat(Files.readString(file, StandardCharsets.US_ASCII)).isEqualTo(first + "\n");
        assertThat(new WalletClientInstanceId("  ", file).get()).isEqualTo(first);

        Path other = directory.resolve("other");
        assertThat(new WalletClientInstanceId("shop-eu-1.primary", other).get()).isEqualTo("shop-eu-1.primary");
        assertThat(other).doesNotExist();
        assertThatThrownBy(() -> new WalletClientInstanceId("bad id", other)).isInstanceOf(IllegalArgumentException.class);

        Files.writeString(directory.resolve("edited"), "edited by hand\n");
        assertThat(new WalletClientInstanceId(null, directory.resolve("edited")).get()).matches("[a-f0-9]{32}");
    }

    @Test void propertiesDefaults() {
        LunixiProperties.CustomerSession session = new LunixiProperties().getWallet().getCustomerSession();
        assertThat(session.isEnabled()).isFalse();
        assertThat(session.getClientInstanceId()).isNull();
        assertThat(session.getClientInstanceIdFile()).isEqualTo("lunixi/wallet-client-instance-id");
        assertThat(session.getRefreshSkew()).hasSeconds(30);
        assertThat(session.getCacheName()).isEqualTo("lunixi-wallet-customer-sessions");
        assertThat(session.getLockStripes()).isEqualTo(64);
        session.setEncryptionKey("fixture-only-key");
        assertThat(session.toString()).doesNotContain("fixture-only-key");
    }

    @Test void disabledByDefault() {
        runner().withBean(CacheManager.class, ConcurrentMapCacheManager::new).run(context -> assertThat(context)
            .hasSingleBean(LunixiClient.class).doesNotHaveBean(WalletCustomers.class).doesNotHaveBean(WalletCustomerTokenStore.class));
    }

    @Test void enabledWiresEncryptedCacheStoreLockAndPortal() {
        enabled().withPropertyValues("lunixi.wallet.customer-session.refresh-skew=90s").run(context -> {
            assertThat(context).hasSingleBean(CacheWalletCustomerTokenStore.class).hasSingleBean(StripedWalletCustomerSessionLock.class)
                .hasSingleBean(AesGcmWalletCustomerRecordCipher.class).hasSingleBean(WalletClientInstanceId.class).hasSingleBean(WalletCustomers.class);
            WalletCustomers customers = context.getBean(WalletCustomers.class);
            assertThat(customers.clientLabel()).isEqualTo("Example Store");
            assertThat(customers.clientInstanceId()).matches("[a-f0-9]{32}");
            assertThat(customers.target("p", "c")).containsEntry("clientInstanceId", customers.clientInstanceId()).containsEntry("programId", "p");
            assertThat(customers.startRequest(customers.target("p", "c"), "tr")).containsEntry("clientLabel", "Example Store").containsEntry("locale", "tr");
            WalletPortalClient portal = customers.portal(CUSTOMER);
            assertThat(portal.refreshSkewSeconds()).isEqualTo(90);
            assertThat(portal.customerKey()).isEqualTo(CUSTOMER);
            assertThat(customers.sessions()).isSameAs(context.getBean(LunixiClient.class).wallet().customerSessions());
        });
    }

    @Test void applicationBeansWinAndMissingPrerequisitesFailAtStartup() {
        InMemoryWalletCustomerTokenStore own = new InMemoryWalletCustomerTokenStore();
        enabled().withBean(WalletCustomerTokenStore.class, () -> own).run(context ->
            assertThat(context.getBean(WalletCustomers.class).tokenStore()).isSameAs(own));
        WalletCustomerSessionLock distributed = new WalletCustomerSessionLock() {
            @Override public <T> T withLock(String customerKey, java.util.function.Supplier<T> work) { return work.get(); }
        };
        enabled().withBean(WalletCustomerSessionLock.class, () -> distributed).run(context ->
            assertThat(context).doesNotHaveBean(StripedWalletCustomerSessionLock.class).hasSingleBean(CacheWalletCustomerTokenStore.class));
        enabled().withPropertyValues("lunixi.wallet.customer-session.encryption-key=").run(context -> assertThat(context).hasFailed());
        runner().withPropertyValues("lunixi.wallet.customer-session.enabled=true", "lunixi.wallet.customer-session.encryption-key=" + key())
            .run(context -> assertThat(context).hasFailed());
        enabled().withPropertyValues("lunixi.wallet.customer-session.client-instance-id=bad id").run(context -> assertThat(context).hasFailed());
    }
}
