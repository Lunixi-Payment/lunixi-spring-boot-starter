package com.lunixi.spring.wallet;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Base64;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;
import com.lunixi.sdk.wallet.WalletCustomerSessionRecord;
import com.lunixi.sdk.wallet.WalletCustomerTokenStore;
import org.springframework.cache.Cache;

/**
 * Keeps wallet customer sessions in a Spring {@link Cache}, sealed by a {@link WalletCustomerRecordCipher} and keyed by
 * the SHA-256 of the customer key (the cache never shows which customers have a session). A record that does not open
 * (another key, another customer, damage) reads as no session; one whose refresh token has expired is evicted.
 *
 * <p>Use a cache that keeps entries until they are evicted and is shared by every instance (for example a Redis
 * {@code CacheManager}): losing the record after a refresh ends the customer's session, because the previous refresh
 * token is dead. Refreshes run under the {@link WalletCustomerSessionLock}.
 */
public final class CacheWalletCustomerTokenStore implements WalletCustomerTokenStore {

    private static final String FORMAT = "1";
    private static final String NO_SESSION_ID = "~";

    private final Cache cache;
    private final WalletCustomerRecordCipher cipher;
    private final WalletCustomerSessionLock lock;
    private final Clock clock;

    /**
     * @param cache  the cache holding the records
     * @param cipher seals the records
     * @param lock   the per-customer refresh lock
     */
    public CacheWalletCustomerTokenStore(Cache cache, WalletCustomerRecordCipher cipher, WalletCustomerSessionLock lock) {
        this(cache, cipher, lock, Clock.systemUTC());
    }

    CacheWalletCustomerTokenStore(Cache cache, WalletCustomerRecordCipher cipher, WalletCustomerSessionLock lock, Clock clock) {
        this.cache = Objects.requireNonNull(cache, "cache");
        this.cipher = Objects.requireNonNull(cipher, "cipher");
        this.lock = Objects.requireNonNull(lock, "lock");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * @param customerKey the customer key
     * @return the cache key of the customer's record
     */
    public static String cacheKey(String customerKey) {
        return "lunixi:wallet:customer-session:" + AesGcmWalletCustomerRecordCipher.customerHash(customerKey);
    }

    @Override
    public Optional<WalletCustomerSessionRecord> get(String customerKey) {
        Cache.ValueWrapper stored = cache.get(cacheKey(customerKey));
        if (stored == null || !(stored.get() instanceof String sealed) || sealed.isEmpty()) {
            return Optional.empty();
        }
        Optional<WalletCustomerSessionRecord> record;
        try {
            record = parse(cipher.open(customerKey, sealed));
        } catch (IllegalArgumentException unreadable) {
            return Optional.empty();
        }
        if (record.isPresent() && record.get().refreshExpiresAt() <= now()) {
            cache.evict(cacheKey(customerKey));
            return Optional.empty();
        }
        return record;
    }

    @Override
    public void set(String customerKey, WalletCustomerSessionRecord record) {
        Objects.requireNonNull(record, "record");
        if (record.refreshExpiresAt() <= now()) {
            cache.evict(cacheKey(customerKey));
            return;
        }
        cache.put(cacheKey(customerKey), cipher.seal(customerKey, serialize(record)));
    }

    @Override
    public void delete(String customerKey) {
        cache.evict(cacheKey(customerKey));
    }

    @Override
    public <T> T withLock(String customerKey, Supplier<T> work) {
        return lock.withLock(customerKey, work);
    }

    private long now() {
        return clock.instant().getEpochSecond();
    }

    private static String serialize(WalletCustomerSessionRecord record) {
        return String.join("|", FORMAT, encode(record.accessToken()), encode(record.refreshToken()),
                record.sessionId() == null ? NO_SESSION_ID : encode(record.sessionId()),
                Long.toString(record.expiresAt()), Long.toString(record.refreshExpiresAt()));
    }

    private static Optional<WalletCustomerSessionRecord> parse(String text) {
        String[] parts = text.split("\\|", -1);
        if (parts.length != 6 || !FORMAT.equals(parts[0])) {
            return Optional.empty();
        }
        try {
            String sessionId = NO_SESSION_ID.equals(parts[3]) ? null : decode(parts[3]);
            return Optional.of(new WalletCustomerSessionRecord(decode(parts[1]), decode(parts[2]), sessionId,
                    Long.parseLong(parts[4]), Long.parseLong(parts[5])));
        } catch (IllegalArgumentException damaged) {
            return Optional.empty();
        }
    }

    private static String encode(String value) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(Objects.requireNonNull(value).getBytes(StandardCharsets.UTF_8));
    }

    private static String decode(String value) {
        return new String(Base64.getUrlDecoder().decode(value), StandardCharsets.UTF_8);
    }
}
