package com.zhchmmx.idutmaterial.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * 登录状态总线：网页里登录成功、账号登录成功、退出登录、App 回到前台，
 * 都会主动刷新一次，首页 / 我的页面立即跟着变，不用等重启。
 */
object LoginBus {

    private val _state = MutableStateFlow(false)
    val state: StateFlow<Boolean> = _state

    fun refresh(context: Context) {
        _state.value = AuthManager.isLoggedIn(context)
    }
}
