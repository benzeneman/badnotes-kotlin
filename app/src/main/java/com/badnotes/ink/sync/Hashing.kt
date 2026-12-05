package com.badnotes.ink.sync

import java.io.File
import java.io.InputStream
import java.security.MessageDigest

/** MD5 (what Google Drive reports as md5Checksum), as lower-case hex. */
object Hashing {
    private val DIGITS = "0123456789abcdef".toCharArray()

    fun hex(b: ByteArray): String {
        val out = CharArray(b.size * 2)
        for (i in b.indices) {
            val v = b[i].toInt() and 0xFF
            out[i * 2] = DIGITS[v ushr 4]
            out[i * 2 + 1] = DIGITS[v and 0x0F]
        }
        return String(out)
    }

    fun md5(): MessageDigest = MessageDigest.getInstance("MD5")

    fun md5(bytes: ByteArray): String = hex(md5().digest(bytes))

    fun md5(input: InputStream): String {
        val d = md5()
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            d.update(buf, 0, n)
        }
        return hex(d.digest())
    }

    fun md5(f: File): String = f.inputStream().use { md5(it) }
}
