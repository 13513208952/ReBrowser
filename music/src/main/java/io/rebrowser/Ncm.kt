package io.rebrowser

import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.security.GeneralSecurityException
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import kotlin.experimental.xor

/** Standard NCM container (CTENFDAM). The payload mask repeats every 256 audio bytes. */
internal class Ncm private constructor(
    private val mask: ByteArray,
    val headerBytes: Long,
    val metadata: String?,
    val cover: ByteArray?
) {
    fun decode(bytes: ByteArray, size: Int, offset: Long) {
        val start = offset.toInt()
        for (i in 0 until size) bytes[i] = bytes[i] xor mask[(start + i) and 255]
    }

    companion object {
        private const val MAGIC = 0x4354454e4644414dL
        private val prefix = "neteasecloudmusic".toByteArray()

        private fun decrypt(bytes: ByteArray, key: String): ByteArray {
            try {
                val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
                cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key.toByteArray(), "AES"))
                return cipher.doFinal(bytes)
            } catch (e: GeneralSecurityException) { throw IOException("NCM 数据无效", e) }
        }

        private fun mask(key: ByteArray): ByteArray {
            if (key.size <= prefix.size || prefix.indices.any { key[it] != prefix[it] }) throw IOException("NCM 密钥块无效")
            val box = IntArray(256) { it }
            var swap = 0
            for (i in box.indices) {
                swap = (swap + box[i] + key[prefix.size + i % (key.size - prefix.size)]) and 255
                val old = box[swap]
                box[swap] = box[i]
                box[i] = old
            }
            return ByteArray(256) { i ->
                val j = (i + 1) and 255
                box[(box[j] + box[(j + box[j]) and 255]) and 255].toByte()
            }
        }

        private fun DataInputStream.length(limit: Int): Int {
            val n = Integer.reverseBytes(readInt())
            if (n !in 0..limit) throw IOException("NCM 字段过长")
            return n
        }
        private fun DataInputStream.skipExact(n: Int) {
            var left = n
            while (left > 0) {
                val skipped = skipBytes(left)
                if (skipped > 0) left -= skipped
                else if (read() < 0) throw EOFException("NCM 头不完整")
                else left--
            }
        }
        private fun DataInputStream.block(size: Int, xor: Int): ByteArray {
            val bytes = ByteArray(size)
            readFully(bytes)
            for (i in bytes.indices) bytes[i] = bytes[i] xor xor.toByte()
            return bytes
        }
        private fun tags(bytes: ByteArray): String? {
            if (bytes.size <= 22) return null
            return try {
                val cipherText = Base64.getDecoder().decode(bytes.copyOfRange(22, bytes.size))
                val text = decrypt(cipherText, "#14ljk_!\\]&0U<'(").decodeToString()
                text.removePrefix("music:").takeIf { it.startsWith('{') }
            } catch (_: IllegalArgumentException) { null } catch (_: IOException) { null }
        }

        /** Leaves ordinary files untouched and NCM streams positioned exactly at the first audio byte. */
        fun open(input: BufferedInputStream, readTags: Boolean): Ncm? {
            val data = DataInputStream(input)
            input.mark(8)
            if (data.readLong() != MAGIC) { input.reset(); return null }
            data.readShort()
            val size = data.length(4096)
            if (size == 0 || size % 16 != 0) throw IOException("NCM 密钥长度无效")
            val mask = mask(decrypt(data.block(size, 0x64), "hzHRAmso5kInbaxW"))
            val meta = data.length(1 shl 20)
            val metadata = if (readTags && meta > 0) tags(data.block(meta, 0x63)) else { data.skipExact(meta); null }
            data.skipExact(5)
            val reserved = data.length(32 shl 20)
            val image = data.length(32 shl 20)
            val frame = if (reserved == 0) image else reserved
            if (frame < image) throw IOException("NCM 封面长度无效")
            val cover = if (readTags && image in 1..(5 shl 20)) ByteArray(image).also(data::readFully) else null
            data.skipExact(frame - (cover?.size ?: 0))
            return Ncm(mask, 31L + size + meta + frame, metadata, cover)
        }
    }
}
