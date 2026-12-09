package com.quge.kuaidi.core

import java.security.MessageDigest

/** 稳定的正文哈希（用于 dedupeKey），与平台无关。 */
object Hashing {

    fun sha256(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        val builder = StringBuilder(digest.size * 2)
        for (byte in digest) {
            builder.append("%02x".format(byte.toInt() and 0xFF))
        }
        return builder.toString()
    }
}
