package com.zhchmmx.idutmaterial.data

import android.content.Context
import android.os.Build
import android.provider.Settings
import android.util.Base64
import android.util.Log
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.KeyFactory
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher

/**
 * 账号登录：复刻官方 APK 的 userLoginCas 流程。
 *
 * 官方实现（b/a/a/b/f/i.java）：
 *   GET  service.m.dlut.edu.cn/whistlenew/index.php?m=user&a=userLoginCas
 *        &student_number=&password=<RSA 加密后 Base64>&client_id=&device_type=android
 *        &verfiy_image_code=&identity=
 *   返回 data.my_info.skey（写 whistlekey Cookie）、data.verify（lightapp 接口令牌）、
 *   data.tgtinfo（各业务域 CAS Cookie）。
 *
 * 密码只在本次请求中使用，不落盘；本机只保存 skey、verify 与 TGT。
 */
object WhistleAuth {

    private const val BASE = "https://service.m.dlut.edu.cn/whistlenew/index.php"

    /**
     * 官方用同一个 Apache HttpClient 发登录与验证码请求，服务端靠 PHP 的
     * PHPSESSID 把验证码会话和登录请求绑在一起。HttpURLConnection 默认不保存
     * Cookie，所以这里手动维护会话 Cookie；否则每次提交都被当成新会话，
     * 表现就是输入验证码后不断刷新新图。
     */
    private var sessionCookie: String = ""

    private fun applyCookie(connection: HttpURLConnection) {
        if (sessionCookie.isNotBlank()) {
            connection.setRequestProperty("Cookie", sessionCookie)
        }
    }

    private fun rememberCookie(connection: HttpURLConnection) {
        val setCookies = connection.headerFields
            ?.entries
            ?.firstOrNull { it.key.equals("Set-Cookie", ignoreCase = true) }
            ?.value
            .orEmpty()
        val pairs = setCookies.mapNotNull { raw ->
            raw.substringBefore(';').trim().takeIf { it.contains('=') }
        }
        if (pairs.isNotEmpty()) {
            sessionCookie = pairs.joinToString("; ")
        }
    }

    /** 与 APK 内硬编码的 RSA 公钥一致（PKCS#1 / X.509 SubjectPublicKeyInfo）。 */
    private const val RSA_PUBLIC_KEY =
        "MIGfMA0GCSqGSIb3DQEBAQUAA4GNADCBiQKBgQC56WdUBaNlw4hSWqmccMHk/1u1L4KGch60ewyB0TdLD80hNfuoP8ddXv" +
            "+Ql5de5fmMrlHoX9+fSlCsO7J0/fcDl2GjpgpgBT1wdEPBis4sGmAGzAJ+prIJxjXVmpJFl3ldzqzqA2LGGS/nASPZP" +
            "/z9zhKDv1Z2BFj62RjNSgXIkQIDAQAB"

    data class LoginResult(
        val skey: String,
        val name: String?,
        val studentNumber: String?,
        val tgtJson: String?,
        val verify: String?,
        val identity: String?,
        val userId: String?,
        val pword: String?,
        /** 登录响应 expires_skey，单位小时。 */
        val skeyExpiresHours: Int?
    )

    class LoginException(message: String) : Exception(message)

    /** 学校要求图片验证码；imageBase64 是服务端直接下发的验证码图片。 */
    class CaptchaRequiredException(val imageBase64: String) : Exception("需要图片验证码")

    /**
     * 官方「换一张」接口：m=user&a=checkVerifyImageCode。
     * 登录响应本身通常已带 image；只有 image 为空时才需要再拉一次。
     */
    fun fetchCaptcha(context: Context, studentNumber: String): String {
        val body = listOf(
            "verfiy_image_code" to "",
            "type" to "1",
            "student_number" to studentNumber,
            "school" to "dlut",
            "device_type" to "android",
            "platform" to "android",
            "uid" to "0",
            "city_id" to "10"
        ).joinToString("&") {
            "${it.first}=${URLEncoder.encode(it.second, "UTF-8")}"
        }
        val connection = (URL("$BASE?m=user&a=checkVerifyImageCode").openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 15_000
            requestMethod = "POST"
            doOutput = true
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            setRequestProperty("User-Agent", "okhttp/4.12.0")
            setRequestProperty("Accept", "application/json")
            applyCookie(this)
            WhistleSigner.apply(this, body)
        }
        val text = try {
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            rememberCookie(connection)
            connection.inputStream.bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            rememberCookie(connection)
            connection.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
        } finally {
            connection.disconnect()
        }
        return try {
            JSONObject(text).optJSONObject("data")?.optString("image").orEmpty()
        } catch (_: Exception) {
            ""
        }
    }

    fun encryptPassword(password: String): String {
        val keyBytes = Base64.decode(RSA_PUBLIC_KEY, Base64.DEFAULT)
        val publicKey = KeyFactory.getInstance("RSA")
            .generatePublic(X509EncodedKeySpec(keyBytes))
        val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(Cipher.ENCRYPT_MODE, publicKey)
        return Base64.encodeToString(
            cipher.doFinal(password.toByteArray(Charsets.UTF_8)),
            Base64.NO_WRAP
        )
    }

    fun login(
        context: Context,
        studentNumber: String,
        password: String,
        captchaCode: String = ""
    ): LoginResult {
        val clientId = Settings.Secure.getString(
            context.contentResolver, Settings.Secure.ANDROID_ID
        ) ?: ""

        val params = linkedMapOf(
            "m" to "user",
            "a" to "userLoginCas",
            // 学校代码是必须参数：缺了会报 60080「获取学校信息错误」
            "school" to "dlut",
            "student_number" to studentNumber,
            "password" to encryptPassword(password),
            "client_id" to clientId,
            "device_type" to "android",
            // 官方 b3.a 会在每个请求上补这些公共参数；登录接口也走同一套。
            // app_version 只有在补齐官方签名 Header 后才可用；1.3.6 没有签名，
            // 网关看到 >=10 的版本号会直接返回 401「a is empty」。
            "app_version" to "3.3.12",
            "uid" to "0",
            "platform" to "android",
            "city_id" to "10",
            "equipment_type" to "phone",
            "os_version" to Build.VERSION.RELEASE.orEmpty(),
            "phone_type" to Build.MODEL.orEmpty(),
            "stu_identity" to "",
            "verfiy_image_code" to captchaCode,
            "identity" to ""
        )
        val query = params.entries.joinToString("&") {
            "${it.key}=${URLEncoder.encode(it.value, "UTF-8").replace("+", "%20")}"
        }

        val connection = (URL("$BASE?$query").openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 25_000
            requestMethod = "GET"
            setRequestProperty("User-Agent", "Android/${Build.VERSION.RELEASE}")
            setRequestProperty("Accept", "application/json")
            applyCookie(this)
            // 学校网关要求官方签名；没有它会把正确密码也判成 94003。
            WhistleSigner.apply(this, query)
        }

        val body = try {
            rememberCookie(connection)
            connection.inputStream.bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            rememberCookie(connection)
            val errorBody = connection.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
            Log.e("WhistleAuth", "login http ${connection.responseCode}: ${errorBody.take(200)}")
            throw LoginException("连接学校服务器失败，请检查网络后重试")
        } finally {
            connection.disconnect()
        }

        val json = try {
            JSONObject(body)
        } catch (_: Exception) {
            throw LoginException("服务器返回异常：${body.take(120)}")
        }
        WhistleSigner.updateServerTime(json)

        val code = json.optInt("errcode", json.optInt("status", -1))
        if (code != 0) {
            val image = json.optJSONObject("data")?.optString("image").orEmpty()
            // 官方只在 60061 且带 image 时弹验证码；94003 等服务端
            // 也会顺手返回一张图，不能因此把“密码错误”误判成验证码。
            if (code == 60061) {
                throw CaptchaRequiredException(image)
            }
            val message = json.optString("errmsg").takeIf { it.isNotBlank() }
                ?: when (code) {
                    94003 -> "用户名或密码有误，请重新输入"
                    60080 -> "学校代码识别失败（dlut），请稍后重试"
                    401 -> "账号或密码不正确"
                    404 -> "学校服务器暂时不可用，请稍后再试"
                    else -> "登录失败（错误码 $code）"
                }
            throw LoginException(message)
        }

        val data = json.optJSONObject("data") ?: throw LoginException("登录失败：返回数据为空")
        val info = data.optJSONObject("my_info") ?: data
        val skey = info.optString("skey")
        if (skey.isBlank()) throw LoginException("登录失败：没有拿到 skey")

        val verify = data.optString("verify").takeIf { it.isNotBlank() }
            ?: info.optString("verify").takeIf { it.isNotBlank() }

        return LoginResult(
            skey = skey,
            name = info.optString("name").takeIf { it.isNotBlank() },
            studentNumber = info.optString("student_number").takeIf { it.isNotBlank() }
                ?: studentNumber,
            tgtJson = data.optJSONArray("tgtinfo")?.toString(),
            verify = verify,
            identity = info.optString("identity").takeIf { it.isNotBlank() },
            userId = info.optString("user_id").takeIf { it.isNotBlank() },
            // 官方 checkCasService 换票用的令牌，登录时随 tgtinfo 一起下发。
            pword = data.optString("pword").takeIf { it.isNotBlank() }
                ?: info.optString("pword").takeIf { it.isNotBlank() },
            skeyExpiresHours = data.optString("expires_skey").trim().toIntOrNull()
                ?: info.optString("expires_skey").trim().toIntOrNull()
        )
    }
}
