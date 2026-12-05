package com.zhchmmx.idutmaterial.data

import android.content.Context
import android.webkit.CookieManager
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.abs

/**
 * 从大连理工大学综合教学管理系统（jxgl / 树维 supwisdom）读取课表。
 *
 * 这套站点不是 eams5 的 print-data 路线，实测接口为：
 *   1. GET  /student/for-std/course-table
 *        页面内联脚本带 data['stdPersonId'] 和 #allSemesters 下拉（selected 为当前学期）
 *   2. GET  /student/for-std/course-table/get-data?bizTypeId=2&semesterId={id}
 *        返回 lessonIds / timeTableLayoutId / lessonId2Flag / weekIndices / currentWeek
 *   3. POST /student/ws/schedule-table/timetable-layout  {timeTableLayoutId}
 *        返回 result.courseUnitList，startTime/endTime 是 HHmm 整数
 *   4. POST /student/ws/schedule-table/datum  {lessonIds, studentId:null, stdPersonId, weekIndex:null}
 *        返回 result.lessonList 与 result.scheduleList
 *
 * scheduleList 的日期是「周次 + 星期 + 起止 HHmm」，不是 activities 的 startUnit/endUnit，
 * 所以这里先按作息表把 HHmm 映射成第几节，再按「课程/星期/起止/教室」聚合；
 * 同一时段不同周次换老师时按老师拆成多条，合授老师则合并。
 */
object ScheduleRepository {

    private const val BASE = "http://jxgl.dlut.edu.cn"
    private const val CTX = "$BASE/student"
    private const val TABLE_PAGE = "$CTX/for-std/course-table"
    private const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36"

    private val DEFAULT_UNITS = listOf(
        TimeUnit(1, 800, 845),
        TimeUnit(2, 850, 935),
        TimeUnit(3, 1005, 1050),
        TimeUnit(4, 1055, 1140),
        TimeUnit(5, 1330, 1415),
        TimeUnit(6, 1420, 1505),
        TimeUnit(7, 1535, 1620),
        TimeUnit(8, 1625, 1710),
        TimeUnit(9, 1800, 1845),
        TimeUnit(10, 1850, 1935),
        TimeUnit(11, 1940, 2025),
        TimeUnit(12, 2030, 2115)
    )

    data class Course(
        val name: String,
        val weekday: Int,
        val startUnit: Int,
        val endUnit: Int,
        val room: String?,
        val teachers: String?,
        val weeks: Set<Int>,
        val weeksAll: Boolean = false
    ) {
        fun weeksText(): String {
            if (weeksAll || weeks.isEmpty()) return "每周"
            val parts = mutableListOf<String>()
            var start = weeks.min()
            var prev = start
            for (w in weeks.sorted().drop(1)) {
                if (w == prev + 1) {
                    prev = w
                    continue
                }
                parts += if (start == prev) "$start" else "$start-$prev"
                start = w
                prev = w
            }
            parts += if (start == prev) "$start" else "$start-$prev"
            return parts.joinToString("、") + " 周"
        }
    }

    data class TimeSlot(
        val indexNo: Int,
        val start: String,
        val end: String
    )

    data class Schedule(
        val semesterName: String?,
        val courses: List<Course>,
        val currentWeek: Int?,
        val rawJson: String,
        val timeSlots: List<TimeSlot>
    )

    sealed class Result {
        data class Ok(val schedule: Schedule) : Result()
        data class NeedLogin(val message: String) : Result()
        data class Error(val message: String, val debug: String) : Result()
    }

    private const val CACHE = "schedule_cache"
    private const val CACHE_JSON = "schedule_json"

    /** 本地缓存：打开课表先显示上次的结果，网络刷新成功后覆盖。 */
    fun cached(context: Context): Schedule? = runCatching {
        val raw = context.getSharedPreferences(CACHE, Context.MODE_PRIVATE)
            .getString(CACHE_JSON, null) ?: return null
        val json = JSONObject(raw)
        val slotsJson = json.getJSONArray("timeSlots")
        val slots = (0 until slotsJson.length()).map { i ->
            val o = slotsJson.getJSONObject(i)
            TimeSlot(o.getInt("indexNo"), o.getString("start"), o.getString("end"))
        }
        val coursesJson = json.getJSONArray("courses")
        val courses = (0 until coursesJson.length()).map { i ->
            val o = coursesJson.getJSONObject(i)
            val weeksJson = o.getJSONArray("weeks")
            Course(
                name = o.getString("name"),
                weekday = o.getInt("weekday"),
                startUnit = o.getInt("startUnit"),
                endUnit = o.getInt("endUnit"),
                room = o.optString("room").takeIf { it.isNotBlank() },
                teachers = o.optString("teachers").takeIf { it.isNotBlank() },
                weeks = (0 until weeksJson.length()).map { weeksJson.getInt(it) }.toSet(),
                weeksAll = o.optBoolean("weeksAll", false)
            )
        }
        Schedule(
            semesterName = json.optString("semesterName").takeIf { it.isNotBlank() },
            courses = courses,
            currentWeek = json.optInt("currentWeek", 0).takeIf { it > 0 },
            rawJson = "",
            timeSlots = slots
        )
    }.getOrNull()

    fun cache(context: Context, schedule: Schedule) {
        runCatching {
            val json = JSONObject()
            json.put("semesterName", schedule.semesterName ?: "")
            json.put("currentWeek", schedule.currentWeek ?: 0)
            json.put("timeSlots", JSONArray().apply {
                schedule.timeSlots.forEach { slot ->
                    put(JSONObject()
                        .put("indexNo", slot.indexNo)
                        .put("start", slot.start)
                        .put("end", slot.end))
                }
            })
            json.put("courses", JSONArray().apply {
                schedule.courses.forEach { course ->
                    put(JSONObject()
                        .put("name", course.name)
                        .put("weekday", course.weekday)
                        .put("startUnit", course.startUnit)
                        .put("endUnit", course.endUnit)
                        .put("room", course.room ?: "")
                        .put("teachers", course.teachers ?: "")
                        .put("weeksAll", course.weeksAll)
                        .put("weeks", JSONArray(course.weeks.sorted())))
                }
            })
            context.getSharedPreferences(CACHE, Context.MODE_PRIVATE)
                .edit()
                .putString(CACHE_JSON, json.toString())
                .apply()
            com.zhchmmx.idutmaterial.widget.WidgetUpdater.updateSchedule(context)
        }
    }

    /**
     * 只做一次「访问教务页 → CAS 换票」的往返，不解析任何内容。
     *
     * CAS 的 TGC 是滑动过期的：每次拿它换 ST 都会刷新寿命。用户几天不打开
     * App 就没人去换票，TGT 到期后课表和考试一起失效——这是「登录着却读不到」
     * 绕不开服务端有效期的那部分。由后台保活任务定期调用这里把寿命续上。
     */
    fun touchSession(): Boolean = runCatching {
        val jar = CookieJar()
        // 关键：必须主动打 ucas-sso，而不是先访问课表页。jxgl 自己的会话
        // 没死时，访问课表页根本不会经过 CAS，CASTGC 也就不会续期；等 jxgl
        // 会话也过期时，票据早已作废——这正是「后台保活看着在跑，课表还是掉」的原因。
        var page = request("$CTX/ucas-sso/login", jar = jar)
        if (isLoginPage(page)) return@runCatching false
        // 再回课表页确认业务会话确实可用。
        page = request(TABLE_PAGE, jar = jar)
        !isLoginPage(page) && page.code < 400
    }.getOrDefault(false)

    fun load(): Result {
        return try {
            val jar = CookieJar()

            // 先直接访问课表页：网页登录态还在时就是课表；失效时再走统一身份认证。
            var page = request(TABLE_PAGE, jar = jar)
            if (isLoginPage(page)) {
                val sso = request("$CTX/ucas-sso/login", jar = jar)
                if (isLoginPage(sso)) {
                    return Result.NeedLogin("教务系统登录状态已失效，请重新登录")
                }
                page = request(TABLE_PAGE, jar = jar)
            }
            if (isLoginPage(page)) {
                return Result.NeedLogin("教务系统登录状态已失效，请重新登录")
            }
            if (page.code >= 400) {
                return Result.Error(
                    "教务系统暂时不可用，请稍后重试",
                    "URL=${page.finalUrl}\nHTTP=${page.code}\n\n${page.body.take(4000)}"
                )
            }

            val pageInfo = parseCourseTablePage(page.body)
            if (pageInfo.semesters.isEmpty()) {
                return Result.Error(
                    "课表页面暂时无法识别，请稍后重试",
                    "URL=${page.finalUrl}\n\n${pageDebug(page.body)}"
                )
            }
            val semester = pageInfo.semesters.getOrNull(pageInfo.selectedIndex)
                ?: pageInfo.semesters.first()

            val bizTypeId = Regex("bizTypeId\\s*[:=]\\s*['\"]?(\\d+)")
                .find(page.body)?.groupValues?.get(1) ?: "2"
            val dataUrl = "$CTX/for-std/course-table/get-data" +
                "?bizTypeId=$bizTypeId&semesterId=${encode(semester.id)}"
            val dataRes = request(dataUrl, jar = jar)
            if (isLoginPage(dataRes)) {
                return Result.NeedLogin("教务系统登录状态已失效，请重新登录")
            }
            if (dataRes.code >= 400) {
                if (dataRes.code == 401 || dataRes.code == 403) {
                    return Result.NeedLogin("教务系统登录状态已失效，请重新登录")
                }
                return Result.Error(
                    "课表数据暂时没读到，请稍后重试",
                    "URL=$dataUrl\n\n${dataRes.body.take(4000)}"
                )
            }

            val gdRoot = runCatching { JSONObject(dataRes.body) }.getOrNull()
                ?: return Result.Error(
                    "课表数据暂时没读到，请稍后重试",
                    "URL=$dataUrl\n\n${dataRes.body.take(4000)}"
                )
            // 少数部署会把业务字段包在 data/result 里，优先用带 lessonIds 的那一层。
            val gd = gdRoot.optJSONObject("data")?.takeIf { it.has("lessonIds") }
                ?: gdRoot.optJSONObject("result")?.takeIf { it.has("lessonIds") }
                ?: gdRoot
            val lessonIds = gd.optJSONArray("lessonIds")
                ?: return Result.Error(
                    "课表数据暂时没读到，请稍后重试",
                    "URL=$dataUrl\n\n${dataRes.body.take(4000)}"
                )

            val currentWeek = gd.optInt("currentWeek", 0).takeIf { it > 0 }
            if (lessonIds.length() == 0) {
                return Result.Ok(
                    Schedule(
                        semesterName = semester.name,
                        courses = emptyList(),
                        currentWeek = currentWeek,
                        rawJson = dataRes.body.take(20000),
                        timeSlots = defaultTimeSlots()
                    )
                )
            }

            val layoutId = when (val value = gd.opt("timeTableLayoutId") ?: gd.opt("layoutId")) {
                is Number -> value.toInt()
                is String -> value.toIntOrNull()
                else -> null
            }
            val units = loadUnits(layoutId, jar)

            val datumBody = JSONObject()
                .put("lessonIds", lessonIds)
                .put("studentId", JSONObject.NULL)
                .put("stdPersonId", pageInfo.stdPersonId?.toLongOrNull() ?: JSONObject.NULL)
                .put("weekIndex", JSONObject.NULL)
                .toString()
            val datumRes = request(
                "$CTX/ws/schedule-table/datum",
                method = "POST",
                jsonBody = datumBody,
                jar = jar
            )
            if (isLoginPage(datumRes)) {
                return Result.NeedLogin("教务系统登录状态已失效，请重新登录")
            }
            if (datumRes.code >= 400) {
                if (datumRes.code == 401 || datumRes.code == 403) {
                    return Result.NeedLogin("教务系统登录状态已失效，请重新登录")
                }
                return Result.Error(
                    "课表数据暂时没读到，请稍后重试",
                    "URL=$CTX/ws/schedule-table/datum\n\n${datumRes.body.take(4000)}"
                )
            }

            val courses = parseDatum(datumRes.body, gd, units)
                ?: return Result.Error(
                    "课表数据暂时没读到，请稍后重试",
                    "URL=$CTX/ws/schedule-table/datum\nHTTP=${datumRes.code}\n\n" +
                        "${datumRes.body.take(8000)}\n\n--- get-data ---\n${dataRes.body.take(4000)}"
                )

            if (courses.isEmpty()) {
                return Result.Error(
                    "课表数据暂时没读到，请稍后重试",
                    "URL=$CTX/ws/schedule-table/datum\n\n" +
                        "${datumRes.body.take(8000)}\n\n--- get-data ---\n${dataRes.body.take(4000)}"
                )
            }

            Result.Ok(
                Schedule(
                    semesterName = semester.name,
                    courses = courses,
                    currentWeek = currentWeek,
                    rawJson = buildString {
                        append("--- get-data ---\n")
                        append(dataRes.body.take(12000))
                        append("\n\n--- datum ---\n")
                        append(datumRes.body.take(12000))
                    },
                    timeSlots = units.map { unit ->
                        TimeSlot(
                            indexNo = unit.indexNo,
                            start = formatClock(unit.startTime),
                            end = formatClock(unit.endTime)
                        )
                    }
                )
            )
        } catch (e: Exception) {
            Result.Error("读取课表失败，请稍后重试", "")
        }
    }

    private data class Semester(val id: String, val name: String)

    private fun defaultTimeSlots(): List<TimeSlot> = DEFAULT_UNITS.map { unit ->
        TimeSlot(unit.indexNo, formatClock(unit.startTime), formatClock(unit.endTime))
    }

    private fun formatClock(hhmm: Int): String {
        val hour = (hhmm / 100).coerceIn(0, 23)
        val minute = (hhmm % 100).coerceIn(0, 59)
        return "%02d:%02d".format(hour, minute)
    }

    private data class CourseTablePage(
        val semesters: List<Semester>,
        val selectedIndex: Int,
        val stdPersonId: String?
    )

    private fun parseCourseTablePage(html: String): CourseTablePage {
        val semesters = mutableListOf<Semester>()
        var selectedIndex = 0

        val select = Regex(
            "<select[^>]*id\\s*=\\s*[\"']?(?:allSemesters|semesters)[\"']?[^>]*>([\\s\\S]*?)</select>",
            RegexOption.IGNORE_CASE
        ).find(html)?.groupValues?.get(1)

        if (select != null) {
            val optionRe = Regex("<option([^>]*)>([\\s\\S]*?)</option>", RegexOption.IGNORE_CASE)
            for (match in optionRe.findAll(select)) {
                val attrs = match.groupValues[1]
                val name = cleanHtmlText(match.groupValues[2])
                val value = Regex("value\\s*=\\s*[\"']?([^\"'\\s>]+)", RegexOption.IGNORE_CASE)
                    .find(attrs)?.groupValues?.get(1)?.trim()
                if (name.isBlank()) continue
                val id = value?.takeIf { it.isNotBlank() } ?: name
                if (id.equals("all", ignoreCase = true)) continue
                if (Regex("\\bselected\\b", RegexOption.IGNORE_CASE).containsMatchIn(attrs)) {
                    selectedIndex = semesters.size
                }
                semesters += Semester(id, name)
            }
        }

        // 页面里没有 selected 时，退回 JS 变量 semesterId，再退回下拉第一项（通常是最新学期）。
        if (semesters.isNotEmpty() && selectedIndex !in semesters.indices) {
            val jsSemester = Regex("semesterId\\s*[:=]\\s*['\"]?(\\d+)")
                .find(html)?.groupValues?.get(1)
            val index = semesters.indexOfFirst { it.id == jsSemester }
            selectedIndex = if (index >= 0) index else 0
        }

        val stdPersonId = Regex(
            "stdPersonId['\"]?\\s*\\]?\\s*[:=]\\s*['\"]?(\\d+)",
            RegexOption.IGNORE_CASE
        ).find(html)?.groupValues?.get(1)
            ?: Regex("stdPersonId\\s*[:=]\\s*['\"]?(\\d+)", RegexOption.IGNORE_CASE)
                .find(html)?.groupValues?.get(1)
            ?: Regex("std_person_id\\s*[:=]\\s*['\"]?(\\d+)", RegexOption.IGNORE_CASE)
                .find(html)?.groupValues?.get(1)

        return CourseTablePage(semesters, selectedIndex, stdPersonId)
    }

    private fun cleanHtmlText(raw: String): String {
        return raw.replace(Regex("<[^>]+>"), " ")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private data class TimeUnit(val indexNo: Int, val startTime: Int, val endTime: Int)

    private fun loadUnits(layoutId: Int?, jar: CookieJar): List<TimeUnit> {
        if (layoutId == null) return DEFAULT_UNITS
        val body = JSONObject().put("timeTableLayoutId", layoutId).toString()
        val response = request(
            "$CTX/ws/schedule-table/timetable-layout",
            method = "POST",
            jsonBody = body,
            jar = jar
        )
        if (response.code !in 200..299) return DEFAULT_UNITS
        return parseUnits(response.body) ?: DEFAULT_UNITS
    }

    private fun parseUnits(text: String): List<TimeUnit>? {
        val root = runCatching { JSONObject(text) }.getOrNull() ?: return null
        val result = root.optJSONObject("result")
            ?: root.optJSONObject("data")?.optJSONObject("result")
        val list = result?.optJSONArray("courseUnitList")
            ?: result?.optJSONArray("units")
            ?: root.optJSONArray("courseUnitList")
            ?: root.optJSONArray("units")
            ?: return null
        if (list.length() == 0) return null
        val units = mutableListOf<TimeUnit>()
        for (i in 0 until list.length()) {
            val obj = list.optJSONObject(i) ?: continue
            val index = parseInt(obj.opt("indexNo")) ?: continue
            val start = parseHhmm(obj.opt("startTime")) ?: continue
            val end = parseHhmm(obj.opt("endTime")) ?: continue
            units += TimeUnit(index, start, end)
        }
        return units.takeIf { it.isNotEmpty() }
    }

    private fun parseDatum(text: String, gd: JSONObject, units: List<TimeUnit>): List<Course>? {
        val root = runCatching { JSONObject(text) }.getOrNull() ?: return null
        val result = root.optJSONObject("result")
            ?: root.optJSONObject("data")?.optJSONObject("result")
            ?: root
        val schedules = result.optJSONArray("scheduleList")
            ?: result.optJSONArray("schedules")
            ?: return null
        val lessonArray = result.optJSONArray("lessonList")
            ?: result.optJSONArray("lessons")

        val lessons = mutableMapOf<String, JSONObject>()
        lessonArray?.let { list ->
            for (i in 0 until list.length()) {
                val obj = list.optJSONObject(i) ?: continue
                val id = obj.optString("id")
                if (id.isNotBlank()) lessons[id] = obj
            }
        }

        val gdLessons = mutableMapOf<String, JSONObject>()
        gd.optJSONArray("lessons")?.let { list ->
            for (i in 0 until list.length()) {
                val obj = list.optJSONObject(i) ?: continue
                val id = obj.optString("id")
                if (id.isNotBlank()) gdLessons[id] = obj
            }
        }
        val flags = gd.optJSONObject("lessonId2Flag")

        data class Group(
            val lessonId: String,
            val weekday: Int,
            val startTime: Int,
            val endTime: Int,
            val room: String,
            val weekTeachers: MutableMap<Int, String> = mutableMapOf()
        )

        val groups = linkedMapOf<String, Group>()

        for (i in 0 until schedules.length()) {
            val obj = schedules.optJSONObject(i) ?: continue
            val lessonId = obj.optString("lessonId").ifBlank { obj.optString("id") }
            if (lessonId.isBlank()) continue
            if (!isPublished(flags, lessonId)) continue

            val weekday = parseInt(obj.opt("weekday")) ?: continue
            if (weekday !in 1..7) continue

            val start = parseHhmm(obj.opt("startTime"))
                ?: parseInt(obj.opt("startUnit"))
                ?: continue
            val end = parseHhmm(obj.opt("endTime"))
                ?: parseInt(obj.opt("endUnit"))
                ?: start

            val rawRoom = obj.opt("room")
            val room = if (rawRoom == null || rawRoom == JSONObject.NULL) {
                ""
            } else {
                when (rawRoom) {
                    is JSONObject -> rawRoom.optString("nameZh").ifBlank { rawRoom.optString("name") }
                    else -> rawRoom.toString()
                }
            }.trim().ifBlank {
                val custom = obj.opt("customPlace")
                if (custom == null || custom == JSONObject.NULL) "" else custom.toString().trim()
            }

            val weeks = parseWeeks(
                obj.opt("weekIndex") ?: obj.opt("weekIndexes") ?: obj.opt("weeks")
            )
            if (weeks.isEmpty()) continue

            val rawTeacher = obj.opt("personName")
            val teacher = cleanTeacher(
                if (rawTeacher == null || rawTeacher == JSONObject.NULL) "" else rawTeacher.toString()
            )
            val key = listOf(lessonId, weekday, start, end, room).joinToString("|")
            val group = groups.getOrPut(key) {
                Group(lessonId, weekday, start, end, room)
            }
            for (week in weeks) {
                group.weekTeachers[week] = mergeTeachers(group.weekTeachers[week].orEmpty(), teacher)
            }
        }

        val courses = mutableListOf<Course>()
        for (group in groups.values) {
            val lesson = lessons[group.lessonId]
            val gdLesson = gdLessons[group.lessonId]
            val name = lessonName(lesson, gdLesson)
            if (name.isBlank()) continue

            val startUnit = timeToUnit(units, group.startTime, isEnd = false) ?: continue
            val endUnit = timeToUnit(units, group.endTime, isEnd = true) ?: continue
            if (endUnit < startUnit) continue

            val fallbackTeacher = teacherOf(lesson).ifBlank { teacherOf(gdLesson) }
            val byTeacher = linkedMapOf<String, MutableSet<Int>>()
            for ((week, teacher) in group.weekTeachers) {
                val key = teacher.ifBlank { fallbackTeacher }.ifBlank { "未知" }
                byTeacher.getOrPut(key) { mutableSetOf() }.add(week)
            }
            if (byTeacher.isEmpty()) continue

            for ((teacher, weeks) in byTeacher) {
                courses += Course(
                    name = name,
                    weekday = group.weekday,
                    startUnit = startUnit,
                    endUnit = endUnit,
                    room = group.room.takeIf { it.isNotBlank() },
                    teachers = teacher.takeIf { it.isNotBlank() && it != "未知" },
                    weeks = weeks.toSet(),
                    weeksAll = false
                )
            }
        }

        if (schedules.length() > 0 && courses.isEmpty()) return null

        return courses
            .sortedWith(compareBy({ it.weekday }, { it.startUnit }, { it.name }))
            .distinctBy {
                listOf(
                    it.name, it.weekday, it.startUnit, it.endUnit,
                    it.room.orEmpty(), it.teachers.orEmpty(), it.weeks
                ).joinToString("|")
            }
    }

    private fun isPublished(flags: JSONObject?, lessonId: String): Boolean {
        if (flags == null || !flags.has(lessonId)) return true
        return when (val value = flags.opt(lessonId)) {
            is String -> value.equals("publish", ignoreCase = true)
            is Boolean -> value
            is JSONObject -> value.optBoolean("publish", true)
            else -> true
        }
    }

    private fun lessonName(lesson: JSONObject?, gdLesson: JSONObject?): String {
        var name = optText(lesson, "courseName")
        if (name.isBlank()) name = optText(lesson, "name")
        if (name.isBlank()) name = optText(lesson?.optJSONObject("course"), "nameZh")
        if (name.isBlank()) name = optText(gdLesson?.optJSONObject("course"), "nameZh")
        if (name.isBlank()) name = optText(gdLesson, "name")
        return name
    }

    private fun teacherOf(lesson: JSONObject?): String {
        val list = lesson?.optJSONArray("teacherAssignmentList") ?: return ""
        val names = mutableListOf<String>()
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val name = optText(item, "name")
                .ifBlank { optText(item.optJSONObject("person"), "nameZh") }
            val clean = cleanTeacher(name)
            if (clean.isNotBlank() && clean !in names) names += clean
        }
        return names.joinToString(",")
    }

    private fun optText(obj: JSONObject?, key: String): String {
        if (obj == null) return ""
        val value = obj.opt(key)
        return if (value == null || value == JSONObject.NULL) "" else value.toString().trim()
    }

    private fun cleanTeacher(raw: String): String {
        return raw.replace(Regex("[(（]\\d+[)）]"), "").trim()
    }

    private fun mergeTeachers(a: String, b: String): String {
        val result = mutableListOf<String>()
        for (part in "$a,$b".split(',', '，')) {
            val name = part.trim()
            if (name.isNotBlank() && name !in result) result += name
        }
        return result.joinToString(",")
    }

    private fun timeToUnit(units: List<TimeUnit>, hhmm: Int, isEnd: Boolean): Int? {
        if (units.isEmpty()) return null
        for (unit in units) {
            if ((if (isEnd) unit.endTime else unit.startTime) == hhmm) return unit.indexNo
        }
        for (unit in units) {
            if (hhmm in unit.startTime..unit.endTime) return unit.indexNo
        }
        // 接口没拿到作息表、或学校临时调整时间时，按最近的上/下课时间兜底。
        val nearest = units.minByOrNull {
            abs((if (isEnd) it.endTime else it.startTime) - hhmm)
        }
        if (nearest != null && abs((if (isEnd) nearest.endTime else nearest.startTime) - hhmm) <= 90) {
            return nearest.indexNo
        }
        // 兼容直接返回小节号的数据（正常 jxgl 返回 HHmm，不会走到这里）。
        if (hhmm in 1..units.size) return hhmm
        return null
    }

    private fun parseInt(value: Any?): Int? {
        return when (value) {
            is Number -> value.toInt()
            is String -> value.trim().toIntOrNull()
            else -> null
        }
    }

    private fun parseHhmm(value: Any?): Int? {
        return when (value) {
            is Number -> value.toInt()
            is String -> {
                val text = value.trim()
                if (text.contains(":")) {
                    val parts = text.split(":")
                    val hour = parts.getOrNull(0)?.toIntOrNull()
                    val minute = parts.getOrNull(1)?.toIntOrNull()
                    if (hour != null && minute != null) hour * 100 + minute else null
                } else {
                    text.toIntOrNull()
                }
            }

            else -> null
        }
    }

    private fun parseWeeks(value: Any?): Set<Int> {
        val result = mutableSetOf<Int>()
        when (value) {
            is JSONArray -> {
                for (i in 0 until value.length()) {
                    val item = value.opt(i)
                    if (item is Number) {
                        item.toInt().takeIf { it > 0 }?.let { result += it }
                    } else if (item is String) {
                        result += parseWeekString(item)
                    }
                }
            }

            is Number -> value.toInt().takeIf { it > 0 }?.let { result += it }
            is String -> result += parseWeekString(value)
        }
        return result
    }

    private fun parseWeekString(text: String): Set<Int> {
        val normalized = text.replace("周", "").replace("第", "")
        val single = normalized.contains("单")
        val double = normalized.contains("双")
        val result = mutableSetOf<Int>()

        Regex("(\\d+)\\s*[-~至]\\s*(\\d+)").findAll(normalized).forEach { match ->
            val start = match.groupValues[1].toInt()
            val end = match.groupValues[2].toInt()
            if (start in 1..40 && end in start..40) {
                for (week in start..end) result += week
            }
        }
        if (result.isEmpty()) {
            Regex("\\d+").findAll(normalized).forEach { match ->
                match.value.toIntOrNull()?.takeIf { it in 1..40 }?.let { result += it }
            }
        }
        if (single && !double) result.retainAll { it % 2 == 1 }
        if (double && !single) result.retainAll { it % 2 == 0 }
        return result
    }

    private fun pageDebug(body: String): String {
        val keys = listOf("allSemesters", "stdPersonId", "semesterId", "bizTypeId", "course-table")
        val lines = body.lineSequence()
            .filter { line -> keys.any { line.contains(it, ignoreCase = true) } }
            .take(30)
            .joinToString("\n")
        if (lines.isNotBlank()) return lines.take(5000)
        val bodyStart = body.indexOf("<body")
        return if (bodyStart >= 0) body.substring(bodyStart).take(4000) else body.take(4000)
    }

    private fun isLoginPage(response: HttpResponse): Boolean {
        return response.finalUrl.contains("sso.dlut.edu.cn") ||
            response.finalUrl.contains("/student/login") ||
            response.body.contains("<title>统一身份认证") ||
            response.body.contains("统一身份认证平台") ||
            response.body.contains("<title>登入页面")
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    private data class HttpResponse(
        val code: Int,
        val body: String,
        val finalUrl: String
    )

    private class CookieJar {
        val hosts = mutableMapOf<String, MutableMap<String, String>>()
    }

    private fun request(
        url: String,
        method: String = "GET",
        jsonBody: String? = null,
        jar: CookieJar = CookieJar()
    ): HttpResponse {
        var currentUrl = url
        var currentMethod = method
        var body = jsonBody

        repeat(8) {
            val parsed = URL(currentUrl)
            val connection = (parsed.openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 25_000
                instanceFollowRedirects = false
                requestMethod = currentMethod
                setRequestProperty("User-Agent", UA)
                setRequestProperty("Accept", "application/json, text/html, */*")
                val cookie = cookieHeader(parsed, jar)
                if (cookie.isNotBlank()) setRequestProperty("Cookie", cookie)
                if (body != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json;charset=UTF-8")
                    setRequestProperty("Origin", BASE)
                    setRequestProperty("Referer", TABLE_PAGE)
                    setRequestProperty("X-Requested-With", "XMLHttpRequest")
                }
            }

            val payload = body
            if (payload != null) {
                connection.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            }

            val code = connection.responseCode
            collectCookies(connection, parsed.host, jar)

            if (code in 300..399) {
                val location = connection.getHeaderField("Location")
                connection.disconnect()
                if (location.isNullOrBlank()) return HttpResponse(code, "", currentUrl)
                currentUrl = URL(parsed, location).toString()
                currentMethod = "GET"
                body = null
                return@repeat
            }

            val text = (if (code in 200..299) {
                connection.inputStream
            } else {
                connection.errorStream
            })?.bufferedReader()?.use { it.readText() }.orEmpty()
            connection.disconnect()
            return HttpResponse(code, text, currentUrl)
        }

        return HttpResponse(508, "", currentUrl)
    }

    private fun cookieHeader(url: URL, jar: CookieJar): String {
        val merged = linkedMapOf<String, String>()
        runCatching {
            CookieManager.getInstance().getCookie(url.toString())
        }.getOrNull()?.split(";")?.forEach { part ->
            val pair = part.trim().split("=", limit = 2)
            if (pair.size == 2 && pair[0].isNotBlank()) merged[pair[0]] = pair[1]
        }
        jar.hosts[url.host]?.let { merged.putAll(it) }
        return merged.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    private fun collectCookies(
        connection: HttpURLConnection,
        host: String,
        jar: CookieJar
    ) {
        val setCookies = connection.headerFields.entries
            .firstOrNull { it.key.equals("Set-Cookie", ignoreCase = true) }
            ?.value ?: return
        val store = jar.hosts.getOrPut(host) { mutableMapOf() }
        for (raw in setCookies) {
            val first = raw.substringBefore(";")
            val index = first.indexOf('=')
            if (index > 0) {
                store[first.substring(0, index).trim()] = first.substring(index + 1).trim()
            }
            // CAS 的 TGC 是滑动过期的：每次用它换 ST，服务端都会续期并重新下发。
            // 只存进 jar 的话，续期后的新值会随本次请求结束一起丢掉，
            // 下次就只能用登录时那一张旧票，过期即失效——这正是「网页登录态
            // 莫名其妙过期」的第二个原因。这里把新票同步回 CookieManager。
            if (host == "sso.dlut.edu.cn" &&
                !raw.contains("Max-Age=0", ignoreCase = true) &&
                (first.startsWith("CASTGC=") || first.startsWith("TGC="))
            ) {
                runCatching {
                    CookieManager.getInstance().setCookie(
                        "https://sso.dlut.edu.cn/cas/",
                        "$first; Path=/cas; Max-Age=1209600"
                    )
                }
            }
        }
    }
}
