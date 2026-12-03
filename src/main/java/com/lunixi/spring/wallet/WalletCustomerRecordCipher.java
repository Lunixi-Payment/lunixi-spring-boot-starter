package com.lunixi.spring.wallet;

/**
 * Encrypts the stored wallet customer session records. The starter's default is
 * {@link AesGcmWalletCustomerRecordCipher} with {@code lunixi.wallet.customer-session.encryption-key}; declare a bean
 * of this type to use your key management (KMS, Vault transit…) instead.
 */
public interface WalletCustomerRecordCipher {

    /**
     * @param customerKey the customer the record belongs to; bind it to the ciphertext
     * @param plaintext   the serialized record
     * @return the sealed text
     */
    String seal(String customerKey, String plaintext);

    /**
     * @param customerKey the customer the record is read for
     * @param sealed      a value written by {@link #seal}
     * @return the serialized record
     * @throws IllegalArgumentException when the value cannot be opened for this customer (wrong key, another
     *                                  customer's record, damage)
     */
    String open(String customerKey, String sealed);
}
