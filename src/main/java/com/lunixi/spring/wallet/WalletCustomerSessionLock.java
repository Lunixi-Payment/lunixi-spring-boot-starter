package com.lunixi.spring.wallet;

import java.util.function.Supplier;

/**
 * Per-customer mutual exclusion for refreshing a wallet customer session. A refresh token is single-use and a reused
 * one ends the session, so two refreshes of one customer must never run at once.
 *
 * <p>The starter's default, {@link StripedWalletCustomerSessionLock}, excludes threads of one JVM. When several
 * application instances share the token store, declare a bean of this type backed by a distributed lock (a database
 * row, Redis, ShedLock, Spring Integration's {@code LockRegistry}…); the starter then uses it instead.
 */
@FunctionalInterface
public interface WalletCustomerSessionLock {

    /**
     * Runs {@code work} while holding the customer's lock.
     *
     * @param customerKey the customer key
     * @param work        the refresh to run
     * @param <T>         the result type
     * @return {@code work}'s result
     */
    <T> T withLock(String customerKey, Supplier<T> work);
}
