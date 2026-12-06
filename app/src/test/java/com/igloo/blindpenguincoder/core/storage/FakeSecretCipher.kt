package com.igloo.blindpenguincoder.core.storage

/**
 * AndroidKeyStore is unavailable on the JVM; reversal, not identity, so a blob differs from its
 * plaintext.
 */
class FakeSecretCipher(
    var failEncrypt: Boolean = false,
    var failDecrypt: Boolean = false,
) : SecretCipher {
    override fun encrypt(plaintext: String): String? =
        if (failEncrypt) null else plaintext.reversed()

    override fun decrypt(blob: String): String? =
        if (failDecrypt) null else blob.reversed()
}
