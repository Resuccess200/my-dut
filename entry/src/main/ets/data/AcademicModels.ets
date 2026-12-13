export class GradeCourse {
  semester: string;
  name: string;
  code: string | null;
  credit: string | null;
  score: string | null;
  gpa: string | null;
  type: string | null;

  constructor(
    semester: string,
    name: string,
    code: string | null,
    credit: string | null,
    score: string | null,
    gpa: string | null,
    type: string | null
  ) {
    this.semester = semester;
    this.name = name;
    this.code = code;
    this.credit = credit;
    this.score = score;
    this.gpa = gpa;
    this.type = type;
  }
}

export function gradePointForScore(scoreText: string | null): number | null {
  if (!scoreText) {
    return null;
  }
  const trimmed = scoreText.trim();
  if (trimmed.length === 0) {
    return null;
  }
  const score = Number(trimmed);
  if (Number.isNaN(score) || score < 0 || score > 100) {
    return null;
  }
  if (score < 60) {
    return 0;
  }
  return Math.min(5.0, 1.0 + (score - 60.0) * 0.1);
}

export class GradeData {
  courses: GradeCourse[];

  constructor(courses: GradeCourse[]) {
    this.courses = courses;
  }

  semesters(): string[] {
    const out: string[] = [];
    for (let i = 0; i < this.courses.length; i++) {
      const s = this.courses[i].semester;
      if (out.indexOf(s) < 0) {
        out.push(s);
      }
    }
    return out;
  }

  gpa(): number | null {
    let weighted = 0;
    let credits = 0;
    for (let i = 0; i < this.courses.length; i++) {
      const c = this.courses[i];
      const credit = c.credit ? Number(c.credit.trim()) : Number.NaN;
      if (Number.isNaN(credit) || credit <= 0) {
        continue;
      }
      const point = gradePointForScore(c.score);
      if (point === null) {
        continue;
      }
      weighted += credit * point;
      credits += credit;
    }
    return credits > 0 ? weighted / credits : null;
  }

  gpaCredits(): number {
    let credits = 0;
    for (let i = 0; i < this.courses.length; i++) {
      const c = this.courses[i];
      const credit = c.credit ? Number(c.credit.trim()) : Number.NaN;
      if (Number.isNaN(credit) || credit <= 0) {
        continue;
      }
      if (gradePointForScore(c.score) !== null) {
        credits += credit;
      }
    }
    return credits;
  }

  totalCredits(): number {
    let credits = 0;
    for (let i = 0; i < this.courses.length; i++) {
      const c = this.courses[i];
      const credit = c.credit ? Number(c.credit.trim()) : Number.NaN;
      if (!Number.isNaN(credit) && credit > 0) {
        credits += credit;
      }
    }
    return credits;
  }

  weightedAverage(): number | null {
    let weighted = 0;
    let credits = 0;
    for (let i = 0; i < this.courses.length; i++) {
      const c = this.courses[i];
      const credit = c.credit ? Number(c.credit.trim()) : Number.NaN;
      const score = c.score ? Number(c.score.trim()) : Number.NaN;
      if (Number.isNaN(credit) || credit <= 0 || Number.isNaN(score) || score < 0 || score > 100) {
        continue;
      }
      weighted += credit * score;
      credits += credit;
    }
    return credits > 0 ? weighted / credits : null;
  }
}

export class ExamRecord {
  courseName: string;
  courseCode: string | null;
  examTime: string;
  place: string;
  seat: string | null;
  type: string | null;
  status: string | null;
  remark: string | null;

  constructor(
    courseName: string,
    courseCode: string | null,
    examTime: string,
    place: string,
    seat: string | null,
    type: string | null,
    status: string | null,
    remark: string | null
  ) {
    this.courseName = courseName;
    this.courseCode = courseCode;
    this.examTime = examTime;
    this.place = place;
    this.seat = seat;
    this.type = type;
    this.status = status;
    this.remark = remark;
  }
}

export class ExamData {
  semesterName: string;
  records: ExamRecord[];

  constructor(semesterName: string, records: ExamRecord[]) {
    this.semesterName = semesterName;
    this.records = records;
  }
}
