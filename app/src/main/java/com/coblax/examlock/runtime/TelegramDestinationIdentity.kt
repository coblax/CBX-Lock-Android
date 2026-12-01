package com.coblax.examlock.runtime

import java.security.MessageDigest

/** Bind offline reports to their original destination without persisting credentials. */
internal fun telegramDestinationFingerprint(token: String, chatId: String): String =
    MessageDigest.getInstance("SHA-256")
        .digest((token + '\u0000' + chatId).toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it.toInt() and 0xff) }
