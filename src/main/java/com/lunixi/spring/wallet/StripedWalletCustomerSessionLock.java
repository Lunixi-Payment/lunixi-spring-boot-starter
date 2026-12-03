package com.lunixi.spring.wallet;

import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

/**
 * A {@link WalletCustomerSessionLock} for one JVM: a fixed array of {@link ReentrantLock}s, one chosen per customer
 * key. Two customers may share a stripe (they then refresh one after the other); one customer always maps to the same
 * stripe. It does not exclude other processes: use a distributed lock when several instances share the store.
 */
public final class StripedWalletCustomerSessionLock implements WalletCustomerSessionLock {

    private final ReentrantLock[] stripes;

    /**
     * @param stripes the number of locks (1–4096)
     */
    public StripedWalletCustomerSessionLock(int stripes) {
        if (stripes < 1 || stripes > 4096) {
            throw new IllegalArgumentException("lunixi.wallet.customer-session.lock-stripes must be between 1 and 4096.");
        }
        this.stripes = new ReentrantLock[stripes];
        for (int index = 0; index < stripes; index++) {
            this.stripes[index] = new ReentrantLock();
        }
    }

    @Override
    public <T> T withLock(String customerKey, Supplier<T> work) {
        ReentrantLock lock = stripeOf(customerKey);
        try {
            lock.lockInterruptibly();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for the wallet customer session lock.", interrupted);
        }
        try {
            return work.get();
        } finally {
            lock.unlock();
        }
    }

    ReentrantLock stripeOf(String customerKey) {
        int hash = customerKey.hashCode();
        return stripes[Math.floorMod(hash ^ (hash >>> 16), stripes.length)];
    }
}
