package com.igloo.blindpenguincoder.core.storage

/** Implementations must never log plaintext or ciphertext. */
interface SecretCipher {
    fun encrypt(plaintext: String): String?

    fun decrypt(blob: String): String?
}
