package com.zhchmmx.idutmaterial.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.Image
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.ui.window.Dialog
import com.zhchmmx.idutmaterial.data.AuthManager
import com.zhchmmx.idutmaterial.data.WhistleAuth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginScreen(
    onBack: () -> Unit,
    onWebLogin: () -> Unit,
    onSuccess: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var studentNumber by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var captchaImage by remember { mutableStateOf<String?>(null) }
    var captchaStudent by remember { mutableStateOf("") }
    var captchaError by remember { mutableStateOf<String?>(null) }

    fun submitLogin(code: String = "") {
        val student = studentNumber.trim()
        if (student.isBlank() || password.isBlank()) {
            error = "请输入学号和密码"
            return
        }
        error = null
        loading = true
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    WhistleAuth.login(context, student, password, code)
                }
                AuthManager.saveWhistleSession(
                    context,
                    result.skey,
                    result.name,
                    result.studentNumber,
                    result.tgtJson,
                    result.verify,
                    result.identity,
                    result.userId,
                    result.pword,
                    result.skeyExpiresHours
                )
                password = ""
                captchaImage = null
                captchaError = null
                onSuccess()
            } catch (e: WhistleAuth.CaptchaRequiredException) {
                val image = e.imageBase64.ifBlank {
                    withContext(Dispatchers.IO) {
                        WhistleAuth.fetchCaptcha(context, student)
                    }
                }
                val hadCaptcha = captchaImage != null
                captchaStudent = student
                captchaImage = image
                captchaError = if (hadCaptcha) "验证码不正确，已换一张，请重试" else null
                error = null
            } catch (e: Exception) {
                error = e.message ?: "登录失败，请稍后重试"
            } finally {
                loading = false
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("登录") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Outlined.Close, contentDescription = "关闭")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = "登录 My大工",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "登录后可访问课表、成绩和玉兰卡；两种登录方式的能力不同，见下方说明。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Card(
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "两种登录方式，先选适合自己的",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "· 账号密码登录：可以解锁全部功能，但不能与官方 i大工 同时登录。",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(Modifier.height(5.dp))
                    Text(
                        text = "· 网页登录：可以与官方 i大工 同时登录，但部分功能（包括校园跑、体质测评等）可能无法使用。",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "如果还要继续用官方 i大工，就选网页登录；想用全部功能，就选账号密码登录。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            OutlinedTextField(
                value = studentNumber,
                onValueChange = { studentNumber = it.trim() },
                label = { Text("学号 / 一卡通号") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text("统一身份认证密码") },
                singleLine = true,
                visualTransformation = if (passwordVisible) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                trailingIcon = {
                    IconButton(onClick = { passwordVisible = !passwordVisible }) {
                        Icon(
                            imageVector = if (passwordVisible) {
                                Icons.Outlined.VisibilityOff
                            } else {
                                Icons.Outlined.Visibility
                            },
                            contentDescription = if (passwordVisible) "隐藏密码" else "显示密码"
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )

            error?.let { message ->
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            Button(
                onClick = { submitLogin() },
                enabled = !loading,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                if (loading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(Modifier.width(10.dp))
                    Text("正在登录…")
                } else {
                    Text("登录")
                }
            }

            Card(
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(modifier = Modifier.padding(16.dp)) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "密码只用于这一次换令牌，不会保存在本机。",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "如果学校要求图片验证码，会弹出验证码输入框；输入后即可继续登录。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            TextButton(
                onClick = onWebLogin,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("网页登录（可与官方 i大工共存）")
            }

            Spacer(Modifier.height(8.dp))
        }
    }

    captchaImage?.let { image ->
        CaptchaDialog(
            imageBase64 = image,
            studentNumber = captchaStudent,
            onDismiss = { captchaImage = null },
            onConfirm = { code -> submitLogin(code) },
            onRefresh = {
                scope.launch {
                    captchaError = null
                    val newImage = withContext(Dispatchers.IO) {
                        WhistleAuth.fetchCaptcha(context, captchaStudent)
                    }
                    if (newImage.isNotBlank()) captchaImage = newImage
                }
            },
            error = captchaError,
            loading = loading
        )
    }
}

@Composable
private fun CaptchaDialog(
    imageBase64: String,
    studentNumber: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
    onRefresh: () -> Unit,
    error: String?,
    loading: Boolean
) {
    // 图片刷新后必须清空上一次输入，否则用户会拿旧验证码反复提交。
    var code by remember(imageBase64) { mutableStateOf("") }
    val bitmap = remember(imageBase64) {
        try {
            val raw = imageBase64.substringAfter("base64,", imageBase64)
            val bytes = Base64.decode(raw, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (_: Exception) {
            null
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            tonalElevation = 6.dp
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "输入图片验证码",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "学号 $studentNumber",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = "验证码",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(88.dp)
                    )
                } else {
                    Text("验证码图片加载失败，请点「换一张」")
                }
                OutlinedTextField(
                    value = code,
                    onValueChange = { value ->
                        // 官方 PinView 没有数字过滤，验证码可能是字母+数字；
                        // 只允许数字会让用户永远输不对。
                        code = value.filter {
                            it in '0'..'9' || it in 'a'..'z' || it in 'A'..'Z'
                        }.take(4)
                    },
                    label = { Text("4 位验证码") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                    modifier = Modifier.fillMaxWidth()
                )
                error?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onRefresh, enabled = !loading) {
                        Text("换一张")
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = { onConfirm(code) },
                        enabled = code.length == 4 && !loading
                    ) {
                        if (loading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("验证中…")
                        } else {
                            Text("验证并登录")
                        }
                    }
                }
            }
        }
    }
}
