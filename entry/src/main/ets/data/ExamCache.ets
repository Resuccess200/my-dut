import { KvStore } from '../utils/KvStore';
import { JsonUtil } from '../utils/JsonUtil';
import { ExamData, ExamRecord } from './AcademicModels';

const PREFS = 'exam_cache';
const KEY_JSON = 'exam_json';

interface ExamRecordDto {
  courseName: string;
  courseCode: string;
  examTime: string;
  place: string;
  seat: string;
  type: string;
  status: string;
  remark: string;
}

interface ExamDataDto {
  semesterName: string;
  records: ExamRecordDto[];
}

export class ExamCache {
  static load(): ExamData | null {
    const raw = KvStore.getString(PREFS, KEY_JSON, '');
    const obj = JsonUtil.parseObj(raw);
    if (!obj) {
      return null;
    }
    const sem = JsonUtil.getStr(obj, 'semesterName', '本学期');
    const arr = JsonUtil.getArr(obj, 'records');
    const records: ExamRecord[] = [];
    for (let i = 0; i < arr.length; i++) {
      const item = JsonUtil.asObj(arr[i]);
      if (!item) {
        continue;
      }
      records.push(new ExamRecord(
        JsonUtil.getStr(item, 'courseName', '未知课程'),
        JsonUtil.getOptStr(item, 'courseCode'),
        JsonUtil.getStr(item, 'examTime', '时间待定'),
        JsonUtil.getStr(item, 'place', '地点待定'),
        JsonUtil.getOptStr(item, 'seat'),
        JsonUtil.getOptStr(item, 'type'),
        JsonUtil.getOptStr(item, 'status'),
        JsonUtil.getOptStr(item, 'remark')
      ));
    }
    return new ExamData(sem, records);
  }

  static save(data: ExamData): void {
    const dtos: ExamRecordDto[] = [];
    for (let i = 0; i < data.records.length; i++) {
      const r = data.records[i];
      dtos.push({
        courseName: r.courseName,
        courseCode: r.courseCode ?? '',
        examTime: r.examTime,
        place: r.place,
        seat: r.seat ?? '',
        type: r.type ?? '',
        status: r.status ?? '',
        remark: r.remark ?? ''
      });
    }
    const payload: ExamDataDto = {
      semesterName: data.semesterName,
      records: dtos
    };
    KvStore.setString(PREFS, KEY_JSON, JSON.stringify(payload));
  }

  static clear(): void {
    KvStore.remove(PREFS, KEY_JSON);
  }
}
