package com.zhchmmx.idutmaterial.data

/** 一条成绩记录，成绩可能是分数，也可能是“优秀/通过”等等级。 */
data class GradeCourse(
    val semester: String,
    val name: String,
    val code: String?,
    val credit: String?,
    val score: String?,
    val gpa: String?,
    val type: String?
)

data class GradeData(
    val courses: List<GradeCourse>
) {
    val semesters: List<String>
        get() = courses.map { it.semester }.distinct()

    /** 大工 5.0 制平均学分绩点：只计百分制课程，等级制课程不参与。 */
    val gpa: Double?
        get() {
            var weighted = 0.0
            var credits = 0.0
            courses.forEach { course ->
                val credit = course.credit?.trim()?.toDoubleOrNull() ?: return@forEach
                val point = gradePointForScore(course.score) ?: return@forEach
                if (credit <= 0.0) return@forEach
                weighted += credit * point
                credits += credit
            }
            return if (credits > 0.0) weighted / credits else null
        }

    val gpaCredits: Double
        get() = courses.sumOf { course ->
            val credit = course.credit?.trim()?.toDoubleOrNull() ?: 0.0
            if (gradePointForScore(course.score) != null && credit > 0.0) credit else 0.0
        }
}

/** 大连理工大学 5.0 制绩点：60 分 1.0，往上每 1 分 0.1，100 分 5.0；60 分以下 0。 */
fun gradePointForScore(scoreText: String?): Double? {
    val score = scoreText?.trim()?.toDoubleOrNull() ?: return null
    if (score !in 0.0..100.0) return null
    return if (score < 60.0) 0.0 else minOf(5.0, 1.0 + (score - 60.0) * 0.1)
}

/** 一条考试安排。 */
data class ExamRecord(
    val courseName: String,
    val courseCode: String?,
    val examTime: String,
    val place: String,
    val seat: String?,
    val type: String?,
    val status: String?,
    val remark: String?
)

data class ExamData(
    val semesterName: String,
    val records: List<ExamRecord>
)
