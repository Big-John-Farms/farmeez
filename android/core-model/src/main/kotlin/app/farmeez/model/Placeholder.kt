package app.farmeez.model

import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.UUID

private val URL_NAMESPACE: UUID = UUID.fromString("6ba7b811-9dad-11d1-80b4-00c04fd430c8")

/** RFC 4122 UUIDv5 (SHA-1) compatible with Python uuid.uuid5(uuid.NAMESPACE_URL, name). */
fun uuid5(namespace: UUID, name: String): UUID {
    val md = MessageDigest.getInstance("SHA-1")
    val nsBytes = ByteBuffer.allocate(16)
        .putLong(namespace.mostSignificantBits)
        .putLong(namespace.leastSignificantBits)
        .array()
    md.update(nsBytes)
    md.update(name.toByteArray(Charsets.UTF_8))
    val hash = md.digest()
    hash[6] = ((hash[6].toInt() and 0x0F) or 0x50).toByte()
    hash[8] = ((hash[8].toInt() and 0x3F) or 0x80).toByte()
    val buf = ByteBuffer.wrap(hash, 0, 16)
    return UUID(buf.long, buf.long)
}

/** Whole-farm placeholder asset id shared with the Hub; never pushed to the Hub. */
fun wholeFarmAssetId(hubId: String): String =
    uuid5(URL_NAMESPACE, "farmeez:$hubId:whole-farm").toString()
