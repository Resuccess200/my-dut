package com.zhchmmx.idutmaterial.data

import android.os.SystemClock
import org.json.JSONObject
import java.net.HttpURLConnection
import java.util.UUID
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.random.Random

/**
 * 官方 whistlenew 接口的请求签名。
 *
 * 官方 HttpRequest 会给每个请求加 6 个 Header：
 *   nonce、timestamp、local_timestamp、version、a、sign
 * 其中 sign = HMAC-SHA256(请求参数原文 + &timestamp=...&nonce=..., key)。
 *
 * 之前 1.3.7 完全没带这些 Header：学校网关把请求当成无效客户端，
 * 即使密码正确也会返回 94003（用户名或密码有误）。补齐签名后，
 * 同一组账号密码会先正常返回 60061（要求图片验证码）。
 */
object WhistleSigner {

    private const val SIGN_KEY_B64 =
        "MFwwDQYJKoZIhvcNAQEBBQADSwAwSAJBAK6MFlsZVUZkfIqXK34Yp9feL+RQBwc5SpFDV7UlTyTk+H/1dp6rQ+R8jtv4JIODGZO4B0C/dVjSKdbiQKMGskcCAwEAAQ=="
    private const val ALNUM = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"
    private const val SPECIAL = "~;<@#:>%^"

    // 服务端时间校准；官方把响应里的 timestamp 和 elapsedRealtime 存起来复用。
    private var serverTimestamp: Long = 0L
    private var systemClockTimestamp: Long = 0L

    fun apply(connection: HttpURLConnection, rawParams: String) {
        val nonce = UUID.randomUUID().toString().replace("-", "")
        val now = System.currentTimeMillis() / 1000
        val elapsed = SystemClock.elapsedRealtime() / 1000
        val timestamp = if (serverTimestamp <= 0L || elapsed < systemClockTimestamp) {
            now
        } else {
            serverTimestamp + (elapsed - systemClockTimestamp)
        }
        val localTimestamp =
            "$serverTimestamp-$elapsed-$systemClockTimestamp-${System.currentTimeMillis() / 1000}-$timestamp"

        val a = randomA()
        val signKey = mutateA(a)
        val signInput = t(rawParams) + "&timestamp=" + timestamp + "&nonce=" + nonce
        val sign = hmacSha256(signInput, signKey)

        connection.setRequestProperty("nonce", nonce)
        connection.setRequestProperty("timestamp", timestamp.toString())
        connection.setRequestProperty("local_timestamp", localTimestamp)
        connection.setRequestProperty("version", "0.1.0")
        connection.setRequestProperty("a", a)
        connection.setRequestProperty("sign", sign)
    }

    fun updateServerTime(json: JSONObject?) {
        val millis = json?.optLong("timestamp", 0L) ?: 0L
        if (millis > 0L) {
            serverTimestamp = millis / 1000L
            systemClockTimestamp = SystemClock.elapsedRealtime() / 1000L
        }
    }

    /** 生成 7~12 位、至少含一个特殊字符的随机串。 */
    private fun randomA(): String {
        while (true) {
            val total = Random.nextInt(7, 13)
            val specials = Random.nextInt(1, total + 1)
            val chars = ArrayList<Char>(total)
            repeat(total - specials) {
                chars.add(ALNUM[Random.nextInt(ALNUM.length)])
            }
            repeat(specials) {
                chars.add(SPECIAL[Random.nextInt(SPECIAL.length)])
            }
            chars.shuffle()
            val a = chars.joinToString("")
            if (a.any { it in SPECIAL }) return a
        }
    }

    /** 官方把奇数位替换成某段 Base64 的字符，作为 HMAC 的 key。 */
    private fun mutateA(a: String): String {
        val chars = a.toCharArray()
        var i = 1
        while (i < chars.size) {
            chars[i] = SIGN_KEY_B64[chars[i].code % 128]
            i += 2
        }
        return String(chars)
    }

    private fun t(value: String): String =
        value.replace("+", "%20").replace("*", "%2A").replace(".", "%2E")

    private fun hmacSha256(value: String, key: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        return mac.doFinal(value.toByteArray(Charsets.UTF_8)).joinToString("") {
            "%02x".format(it.toInt() and 0xff)
        }
    }
}
