package com.lunixi.spring.wallet;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import com.lunixi.sdk.LunixiClient;
import com.lunixi.sdk.wallet.WalletCustomerSessions;
import com.lunixi.sdk.wallet.WalletCustomerTokenStore;
import com.lunixi.sdk.wallet.WalletPortalClient;
import com.lunixi.sdk.wallet.WalletRoutes;

/**
 * Wallet customer sessions in a Spring application: this installation's {@code clientInstanceId} and
 * {@code clientLabel}, the encrypted token store and a portal client per customer.
 *
 * <pre>{@code
 * Map<String, Object> target = customers.target(programId, externalCustomerId);
 * Map<String, Object> start = customers.sessions().start(customers.startRequest(target, "tr"), idempotencyKey);
 * customers.portal(customerKey).saveSession(customers.sessions().complete(Map.of(...)));
 * Map<String, Object> balances = customers.portal(customerKey).getBalances();
 * }</pre>
 *
 * <p>{@code customerKey} is your own stable id of the signed-in customer (for example
 * {@code programId + ":" + externalCustomerId}), never a value from the request. The starter adds no endpoints; your
 * application builds the customer's screens.
 */
public final class WalletCustomers {

    private final LunixiClient client;
    private final WalletCustomerTokenStore tokenStore;
    private final WalletClientInstanceId clientInstanceId;
    private final String clientLabel;
    private final int refreshSkewSeconds;

    /**
     * @param client             the Lunixi client whose key opens the sessions
     * @param tokenStore         where the sessions are kept
     * @param clientInstanceId   this installation's id
     * @param clientLabel        the store name shown in the code message
     * @param refreshSkewSeconds refresh this many seconds before the access token expires (0–600)
     */
    public WalletCustomers(LunixiClient client, WalletCustomerTokenStore tokenStore, WalletClientInstanceId clientInstanceId,
                           String clientLabel, int refreshSkewSeconds) {
        this.client = Objects.requireNonNull(client, "client");
        this.tokenStore = Objects.requireNonNull(tokenStore, "tokenStore");
        this.clientInstanceId = Objects.requireNonNull(clientInstanceId, "clientInstanceId");
        this.clientLabel = clientLabel == null ? "" : clientLabel.trim();
        if (refreshSkewSeconds < 0 || refreshSkewSeconds > 600) {
            throw new IllegalArgumentException("lunixi.wallet.customer-session.refresh-skew must be between 0 and 600 seconds.");
        }
        this.refreshSkewSeconds = refreshSkewSeconds;
    }

    /** @return the SDK's customer session client ({@code client.wallet().customerSessions()}) */
    public WalletCustomerSessions sessions() {
        return client.wallet().customerSessions();
    }

    /** @return this installation's stable id */
    public String clientInstanceId() {
        return clientInstanceId.get();
    }

    /**
     * @return the store name shown in the code message
     * @throws IllegalStateException when {@code lunixi.wallet.customer-session.client-label} is not set or not valid
     */
    public String clientLabel() {
        if (!WalletRoutes.CLIENT_LABEL_PATTERN.matcher(clientLabel).matches()) {
            throw new IllegalStateException("Set lunixi.wallet.customer-session.client-label: 2-64 characters starting with a letter or digit, without < > { } \" or line breaks.");
        }
        return clientLabel;
    }

    /**
     * @param programId          the wallet program
     * @param externalCustomerId your id of the customer at Lunixi
     * @return {@code programId}, {@code externalCustomerId} and {@code clientInstanceId}: the fields start, resend,
     *         complete and revoke name the customer with (a new, modifiable map)
     */
    public Map<String, Object> target(String programId, String externalCustomerId) {
        Map<String, Object> target = new LinkedHashMap<>();
        target.put("programId", programId);
        target.put("externalCustomerId", externalCustomerId);
        target.put("clientInstanceId", clientInstanceId());
        return target;
    }

    /**
     * @param target from {@link #target}
     * @param locale the customer's language ({@code tr}, {@code en-GB}…)
     * @return the body of {@code sessions().start(...)}: the target, {@code clientLabel} and {@code locale}
     */
    public Map<String, Object> startRequest(Map<String, ?> target, String locale) {
        Map<String, Object> request = new LinkedHashMap<>(target);
        request.put("clientLabel", clientLabel());
        request.put("locale", locale);
        return request;
    }

    /**
     * @param customerKey your stable id of the customer
     * @return the customer's portal client ({@code saveSession}, {@code hasSession}, {@code forgetSession} and the
     *         {@code /me} routes)
     */
    public WalletPortalClient portal(String customerKey) {
        return client.wallet().portal(customerKey, tokenStore, refreshSkewSeconds);
    }

    /** @return the token store */
    public WalletCustomerTokenStore tokenStore() {
        return tokenStore;
    }
}
