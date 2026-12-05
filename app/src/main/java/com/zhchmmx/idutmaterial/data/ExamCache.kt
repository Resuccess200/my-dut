package com.zhchmmx.idutmaterial.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** 考试安排本地缓存：进页面先显示上次结果，网络刷新成功后覆盖。 */
object ExamCache {

    private const val CACHE = "exam_cache"
    private const val KEY_JSON = "exam_json"

    fun load(context: Context): ExamData? = runCatching {
        val raw = context.getSharedPreferences(CACHE, Context.MODE_PRIVATE)
            .getString(KEY_JSON, null) ?: return null
        val json = JSONObject(raw)
        val recordsJson = json.getJSONArray("records")
        val records = (0 until recordsJson.length()).map { i ->
            val o = recordsJson.getJSONObject(i)
            ExamRecord(
                courseName = o.getString("courseName"),
                courseCode = o.optString("courseCode").takeIf { it.isNotBlank() },
                examTime = o.getString("examTime"),
                place = o.getString("place"),
                seat = o.optString("seat").takeIf { it.isNotBlank() },
                type = o.optString("type").takeIf { it.isNotBlank() },
                status = o.optString("status").takeIf { it.isNotBlank() },
                remark = o.optString("remark").takeIf { it.isNotBlank() }
            )
        }
        ExamData(
            semesterName = json.optString("semesterName"),
            records = records
        )
    }.getOrNull()

    fun save(context: Context, data: ExamData) {
        runCatching {
            val json = JSONObject()
            json.put("semesterName", data.semesterName)
            json.put("records", JSONArray().apply {
                data.records.forEach { record ->
                    put(JSONObject()
                        .put("courseName", record.courseName)
                        .put("courseCode", record.courseCode ?: "")
                        .put("examTime", record.examTime)
                        .put("place", record.place)
                        .put("seat", record.seat ?: "")
                        .put("type", record.type ?: "")
                        .put("status", record.status ?: "")
                        .put("remark", record.remark ?: ""))
                }
            })
            context.getSharedPreferences(CACHE, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_JSON, json.toString())
                .apply()
        }
    }
}
