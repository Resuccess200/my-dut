package com.zhchmmx.idutmaterial.data

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Assessment
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.ConfirmationNumber
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.DirectionsRun
import androidx.compose.material.icons.outlined.EventNote
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.ui.graphics.vector.ImageVector

enum class ModuleCategory(val label: String) {
    STUDY("学习"),
    LIFE("生活"),
    CAMPUS("校园")
}

/**
 * 一个功能入口。url 指向学校原有网页系统，原生模块用 id 在路由里拦截。
 */
data class CampusModule(
    val id: String,
    val name: String,
    val description: String,
    val url: String,
    val category: ModuleCategory,
    val icon: ImageVector,
    val needsLogin: Boolean = true,
    val desktopMode: Boolean = false,
    val note: String? = null,
    val iconUrl: String? = null,
    val officialType: String? = null,
    val officialAppId: String? = null,
    val isOfficial: Boolean = false
)

object ModuleCatalog {

    const val SSO_LOGIN = "https://sso.dlut.edu.cn/cas/login"
    const val JXGL = "http://jxgl.dlut.edu.cn/student/ucas-sso/login"
    const val JXGL_MOBILE = "http://jxgl.dlut.edu.cn/cas-auth/jasig/cas/login?from=rj"
    const val JXGL_HOME = "http://jxgl.dlut.edu.cn/student/"
    const val JXGL_COURSE = "http://jxgl.dlut.edu.cn/student/for-std/course-table"
    const val GRADE_URL = "http://jxgl.dlut.edu.cn/student/for-std/grade/sheet"
    const val PROGRAM_URL = "http://jxgl.dlut.edu.cn/student/for-std/program"
    const val EXAM_URL = "http://jxgl.dlut.edu.cn/student/for-std/exam-arrange"
    const val EHALL = "https://ehall.dlut.edu.cn/"
    const val LIBRARY_BORROW =
        "https://sso.dlut.edu.cn/cas/login?service=" +
            "https%3A%2F%2Fopac.lib.dlut.edu.cn%3A443%2Fmeta-local%2Fopac%2Fcas%2Frosetta&from=rj"
    const val ACTIVITY_SIGNUP =
        "https://api.m.dlut.edu.cn/oauth/authorize?client_id=9qXqHnRQuhhViycC" +
            "&redirect_uri=https%3a%2f%2flightapp.m.dlut.edu.cn%2fcheck%2fticketonline" +
            "&response_type=code&scope=base_api&state=dlut"
    const val NETWORK_SELF =
        "https://api.m.dlut.edu.cn/oauth/authorize?client_id=9qXqHnRQuhhViycC" +
            "&redirect_uri=https%3a%2f%2flightapp.m.dlut.edu.cn%2fcheck%2fnethelp" +
            "&response_type=code&scope=base_api&state=dlut"
    const val PANJIN_NETWORK_SELF = "http://pjrz.dlut.edu.cn/sam-self/"
    const val PANJIN_NETWORK_INDEX = "http://pjrz.dlut.edu.cn/sam-self/index"
    const val SMART_XUEGONG = ""
    /**
     * 校园地图。原站是 http，浏览器会直接拒掉 geolocation，
     * 所以走 WebVPN 的 https 入口，让页面处在安全上下文里。
     */
    const val CAMPUS_MAP =
        "https://webvpn.dlut.edu.cn/http/57787a7876706e323032336b6579402475191256f80f865ae449fe2ddfb88b"

    const val ECARD_HOME =
        "https://api.m.dlut.edu.cn/oauth/authorize" +
            "?client_id=19b32196decf419a" +
            "&redirect_uri=https%3A%2F%2Fcard.m.dlut.edu.cn%2Fhomerj%2FopenRjOAuthPage" +
            "&response_type=code&scope=base_api&state=weishao"

    const val ECARD_RECHARGE =
        "https://card.m.dlut.edu.cn/cardpay/openCardPayNew?displayflag&id&openid"

    const val ECARD_TRANSACTIONS =
        "https://card.m.dlut.edu.cn/selftrade/openQueryCardSelfTrade?displayflag&id&openid"

    const val ECARD_NETPAY =
        "https://card.m.dlut.edu.cn/netpay/openNetPay?displayflag&id&openid"

    val modules: List<CampusModule> = listOf(
        // 学习
        CampusModule(
            id = "schedule",
            name = "我的课表",
            description = "按周查看课程、教室与老师",
            url = JXGL_COURSE,
            category = ModuleCategory.STUDY,
            icon = Icons.Outlined.CalendarMonth,
            desktopMode = true
        ),
        CampusModule(
            id = "score",
            name = "成绩查询",
            description = "历年成绩、学分与绩点",
            url = GRADE_URL,
            category = ModuleCategory.STUDY,
            icon = Icons.Outlined.Assessment,
            desktopMode = true
        ),
        CampusModule(
            id = "exam",
            name = "考试安排",
            description = "期末考试时间、考场与座位",
            url = EXAM_URL,
            category = ModuleCategory.STUDY,
            icon = Icons.Outlined.EventNote,
            desktopMode = true
        ),
        CampusModule(
            id = "jxgl",
            name = "大工教务",
            description = "教务系统移动版，课表成绩考试兜底入口",
            url = JXGL_MOBILE,
            category = ModuleCategory.STUDY,
            icon = Icons.Outlined.School,
            note = "网页"
        ),
        CampusModule(
            id = "physique",
            name = "体质测评",
            description = "体测安排、成绩与免测申请",
            url = "",
            category = ModuleCategory.STUDY,
            icon = Icons.Outlined.FitnessCenter,
            note = "体育平台"
        ),

        // 生活
        CampusModule(
            id = "ecard",
            name = "玉兰卡",
            description = "余额、充值与交易流水",
            url = ECARD_HOME,
            category = ModuleCategory.LIFE,
            icon = Icons.Outlined.CreditCard
        ),
        CampusModule(
            id = "smart_library",
            name = "智慧图书馆",
            description = "座位、研修间、存包柜预约",
            url = "https://smart.lib.dlut.edu.cn/",
            category = ModuleCategory.LIFE,
            icon = Icons.Outlined.MenuBook
        ),
        CampusModule(
            id = "library_borrow",
            name = "图书借阅",
            description = "借阅、委托、账目与遗失赔偿查询",
            url = LIBRARY_BORROW,
            category = ModuleCategory.LIFE,
            icon = Icons.Outlined.MenuBook,
            note = "网页"
        ),
        CampusModule(
            id = "activity_signup",
            name = "活动报名",
            description = "校内活动报名与领票",
            url = ACTIVITY_SIGNUP,
            category = ModuleCategory.LIFE,
            icon = Icons.Outlined.ConfirmationNumber,
            note = "网页"
        ),
        CampusModule(
            id = "campus_run",
            name = "校园跑",
            description = "健身长跑状态、距离与打卡倒计时",
            url = "",
            category = ModuleCategory.LIFE,
            icon = Icons.Outlined.DirectionsRun,
            note = "原生"
        ),
        CampusModule(
            id = "network",
            name = "网络自助",
            description = "校园网流量、网费与自助服务",
            url = NETWORK_SELF,
            category = ModuleCategory.LIFE,
            icon = Icons.Outlined.Wifi,
            needsLogin = false,
            note = "原生"
        ),

        // 校园
        CampusModule(
            id = "smart_xuegong",
            name = "智慧学工",
            description = "学工应用、荣誉称号、勤工助学与调退宿",
            url = SMART_XUEGONG,
            category = ModuleCategory.CAMPUS,
            icon = Icons.Outlined.School,
            note = "网页"
        ),
        CampusModule(
            id = "campus_map",
            name = "校园地图",
            description = "教学楼、食堂、场馆位置与导航",
            url = CAMPUS_MAP,
            category = ModuleCategory.CAMPUS,
            icon = Icons.Outlined.Map,
            needsLogin = false,
            note = "网页"
        ),
        CampusModule(
            id = "ehall",
            name = "办事大厅",
            description = "80+ 项线上办事与审批服务",
            url = EHALL,
            category = ModuleCategory.CAMPUS,
            icon = Icons.Outlined.Apps
        )
    )

    val quickAccess: List<CampusModule> = modules.filter {
        it.id in setOf(
            "schedule", "ecard", "score", "ehall", "physique", "campus_run",
            "smart_library", "smart_xuegong"
        )
    }

    fun byId(id: String): CampusModule? = modules.firstOrNull { it.id == id }
}
