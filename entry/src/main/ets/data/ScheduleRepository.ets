import { DESKTOP_UA, HttpUtil } from '../utils/HttpUtil';
import { JsonRecord, JsonUtil } from '../utils/JsonUtil';
import { KvStore } from '../utils/KvStore';

const BASE = 'http://jxgl.dlut.edu.cn';
const CTX = `${BASE}/student`;
const TABLE_PAGE = `${CTX}/for-std/course-table`;
const CACHE_STORE = 'schedule_cache';
const CACHE_KEY = 'schedule_json';
const RAW_CACHE_KEY = 'schedule_raw_json';
const PATCH_KEY = 'schedule_custom_patch';

interface SchedulePatchDto {
  added: CourseCacheDto[];
  deletedSigs: string[];
  suppressed: CourseCacheDto[];
}

export class TimeUnit {
  indexNo: number;
  startTime: number;
  endTime: number;

  constructor(indexNo: number, startTime: number, endTime: number) {
    this.indexNo = indexNo;
    this.startTime = startTime;
    this.endTime = endTime;
  }
}

export class TimeSlot {
  indexNo: number;
  start: string;
  end: string;

  constructor(indexNo: number, start: string, end: string) {
    this.indexNo = indexNo;
    this.start = start;
    this.end = end;
  }
}

export class Course {
  name: string;
  weekday: number;
  startUnit: number;
  endUnit: number;
  room: string | null;
  teachers: string | null;
  weeks: number[];
  weeksAll: boolean;

  constructor(
    name: string,
    weekday: number,
    startUnit: number,
    endUnit: number,
    room: string | null,
    teachers: string | null,
    weeks: number[],
    weeksAll: boolean = false
  ) {
    this.name = name;
    this.weekday = weekday;
    this.startUnit = startUnit;
    this.endUnit = endUnit;
    this.room = room;
    this.teachers = teachers;
    this.weeks = weeks;
    this.weeksAll = weeksAll;
  }

  hasWeek(week: number): boolean {
    if (this.weeksAll || this.weeks.length === 0) {
      return true;
    }
    return this.weeks.indexOf(week) >= 0;
  }

  weeksText(): string {
    if (this.weeksAll || this.weeks.length === 0) {
      return '每周';
    }
    const sorted = this.weeks.slice().sort((a: number, b: number) => a - b);
    const parts: string[] = [];
    let start = sorted[0];
    let prev = start;
    for (let i = 1; i < sorted.length; i++) {
      const w = sorted[i];
      if (w === prev) {
        continue;
      }
      if (w === prev + 1) {
        prev = w;
      } else {
        parts.push(start === prev ? `${start}` : `${start}-${prev}`);
        start = w;
        prev = w;
      }
    }
    parts.push(start === prev ? `${start}` : `${start}-${prev}`);
    return `${parts.join('、')} 周`;
  }
}

export class ScheduleData {
  semesterName: string | null;
  courses: Course[];
  currentWeek: number | null;
  timeSlots: TimeSlot[];

  constructor(
    semesterName: string | null,
    courses: Course[],
    currentWeek: number | null,
    timeSlots: TimeSlot[]
  ) {
    this.semesterName = semesterName;
    this.courses = courses;
    this.currentWeek = currentWeek;
    this.timeSlots = timeSlots;
  }

  maxWeek(): number {
    let m = this.currentWeek !== null && this.currentWeek > 0 ? this.currentWeek : 18;
    for (let i = 0; i < this.courses.length; i++) {
      const ws = this.courses[i].weeks;
      for (let j = 0; j < ws.length; j++) {
        if (ws[j] > m) {
          m = ws[j];
        }
      }
    }
    return m;
  }
}

export class ScheduleLoadResult {
  kind: 'ok' | 'need_login' | 'error' = 'error';
  schedule: ScheduleData | null = null;
  message: string = '';
  debug: string = '';
}

interface SemesterOption {
  id: string;
  name: string;
}

interface ParsedPage {
  semesters: SemesterOption[];
  selectedIndex: number;
  stdPersonId: number | null;
  bizTypeId: string;
}

interface SimpleResp {
  code: number;
  body: string;
  finalUrl: string;
}

class ScheduleGroup {
  lessonId: string = '';
  weekday: number = 1;
  startTime: number = 0;
  endTime: number = 0;
  room: string = '';
  weekTeachers: Map<number, string> = new Map<number, string>();
}

interface CourseCacheDto {
  name: string;
  weekday: number;
  startUnit: number;
  endUnit: number;
  room: string;
  teachers: string;
  weeksAll: boolean;
  weeks: number[];
}

interface SlotCacheDto {
  indexNo: number;
  start: string;
  end: string;
}

interface ScheduleCacheDto {
  semesterName: string;
  currentWeek: number;
  timeSlots: SlotCacheDto[];
  courses: CourseCacheDto[];
}

const DEFAULT_UNITS: TimeUnit[] = [
  new TimeUnit(1, 800, 845),
  new TimeUnit(2, 850, 935),
  new TimeUnit(3, 1005, 1050),
  new TimeUnit(4, 1055, 1140),
  new TimeUnit(5, 1330, 1415),
  new TimeUnit(6, 1420, 1505),
  new TimeUnit(7, 1535, 1620),
  new TimeUnit(8, 1625, 1710),
  new TimeUnit(9, 1800, 1845),
  new TimeUnit(10, 1850, 1935),
  new TimeUnit(11, 1940, 2025),
  new TimeUnit(12, 2030, 2115)
];

function pad2(n: number): string {
  return n < 10 ? `0${n}` : `${n}`;
}

function formatClock(hhmm: number): string {
  const hour = Math.max(0, Math.min(23, Math.floor(hhmm / 100)));
  const minute = Math.max(0, Math.min(59, hhmm % 100));
  return `${pad2(hour)}:${pad2(minute)}`;
}

export function defaultTimeSlots(): TimeSlot[] {
  return DEFAULT_UNITS.map((u: TimeUnit) => new TimeSlot(u.indexNo, formatClock(u.startTime), formatClock(u.endTime)));
}

function cleanHtmlText(raw: string): string {
  return raw
    .replace(/<[^>]+>/g, ' ')
    .replace(/&nbsp;/g, ' ')
    .replace(/&amp;/g, '&')
    .replace(/&lt;/g, '<')
    .replace(/&gt;/g, '>')
    .replace(/&quot;/g, '"')
    .replace(/&#39;/g, '\'')
    .replace(/\s+/g, ' ')
    .trim();
}

function cleanTeacher(raw: string): string {
  return raw.replace(/[(（]\d+[)）]/g, '').trim();
}

function mergeTeachers(existing: string, incoming: string): string {
  const out: string[] = [];
  const eat = (src: string): void => {
    const parts = src.split(/[,，]/);
    for (let i = 0; i < parts.length; i++) {
      const p = parts[i].trim();
      if (p.length > 0 && out.indexOf(p) < 0) {
        out.push(p);
      }
    }
  };
  eat(existing);
  eat(incoming);
  return out.join(',');
}

function parseIntVal(v: Object | null | undefined): number | null {
  if (typeof v === 'number' && !Number.isNaN(v)) {
    return Math.trunc(v);
  }
  if (typeof v === 'string') {
    const n = parseInt(v.trim(), 10);
    return Number.isNaN(n) ? null : n;
  }
  return null;
}

function parseHhmm(v: Object | null | undefined): number | null {
  if (typeof v === 'number' && !Number.isNaN(v)) {
    return Math.trunc(v);
  }
  if (typeof v === 'string') {
    const s = v.trim();
    const colon = s.indexOf(':');
    if (colon > 0) {
      const h = parseInt(s.substring(0, colon), 10);
      const m = parseInt(s.substring(colon + 1), 10);
      if (!Number.isNaN(h) && !Number.isNaN(m)) {
        return h * 100 + m;
      }
    }
    const n = parseInt(s, 10);
    return Number.isNaN(n) ? null : n;
  }
  return null;
}

function parseWeekString(raw: string): number[] {
  const cleaned = raw.replace(/[周第]/g, '');
  const single = cleaned.indexOf('单') >= 0;
  const dbl = cleaned.indexOf('双') >= 0;
  const set: Set<number> = new Set<number>();
  const rangeRe = /(\d+)\s*[-~至]\s*(\d+)/g;
  let m = rangeRe.exec(cleaned);
  let foundRange = false;
  while (m !== null) {
    const s = parseInt(m[1], 10);
    const e = parseInt(m[2], 10);
    if (s >= 1 && e >= s && e <= 40) {
      foundRange = true;
      for (let w = s; w <= e; w++) {
        set.add(w);
      }
    }
    m = rangeRe.exec(cleaned);
  }
  if (!foundRange) {
    const numRe = /\d+/g;
    let nm = numRe.exec(cleaned);
    while (nm !== null) {
      const w = parseInt(nm[0], 10);
      if (w >= 1 && w <= 40) {
        set.add(w);
      }
      nm = numRe.exec(cleaned);
    }
  }
  const out: number[] = [];
  set.forEach((w: number) => {
    if (single && !dbl && w % 2 === 0) {
      return;
    }
    if (dbl && !single && w % 2 !== 0) {
      return;
    }
    out.push(w);
  });
  return out.sort((a: number, b: number) => a - b);
}

function parseWeeks(v: Object | null | undefined): number[] {
  if (v === null || v === undefined) {
    return [];
  }
  if (typeof v === 'number' && !Number.isNaN(v)) {
    const w = Math.trunc(v);
    return w >= 1 && w <= 40 ? [w] : [];
  }
  if (Array.isArray(v)) {
    const arr = v as Array<Object>;
    const set: Set<number> = new Set<number>();
    for (let i = 0; i < arr.length; i++) {
      const w = parseIntVal(arr[i]);
      if (w !== null && w >= 1 && w <= 40) {
        set.add(w);
      }
    }
    return Array.from(set).sort((a: number, b: number) => a - b);
  }
  return parseWeekString(String(v));
}

function isPublished(flags: JsonRecord | null, lessonId: string): boolean {
  if (!flags || !JsonUtil.has(flags, lessonId)) {
    return true;
  }
  const val = flags[lessonId];
  if (typeof val === 'string') {
    return val.toLowerCase() === 'publish';
  }
  if (typeof val === 'boolean') {
    return val;
  }
  const obj = JsonUtil.asObj(val);
  if (obj) {
    return JsonUtil.getBool(obj, 'publish', true);
  }
  return true;
}

function timeToUnit(units: TimeUnit[], hhmm: number, isEnd: boolean): number | null {
  for (let i = 0; i < units.length; i++) {
    const target = isEnd ? units[i].endTime : units[i].startTime;
    if (target === hhmm) {
      return units[i].indexNo;
    }
  }
  for (let i = 0; i < units.length; i++) {
    if (hhmm >= units[i].startTime && hhmm <= units[i].endTime) {
      return units[i].indexNo;
    }
  }
  let bestUnit: number | null = null;
  let bestDiff = 91;
  for (let i = 0; i < units.length; i++) {
    const target = isEnd ? units[i].endTime : units[i].startTime;
    const diff = Math.abs(target - hhmm);
    if (diff < bestDiff) {
      bestDiff = diff;
      bestUnit = units[i].indexNo;
    }
  }
  if (bestUnit !== null) {
    return bestUnit;
  }
  if (hhmm >= 1 && hhmm <= units.length) {
    return hhmm;
  }
  return null;
}

function lessonName(lesson: JsonRecord | null, gdLesson: JsonRecord | null): string {
  return (
    JsonUtil.getOptStr(lesson, 'courseName') ??
    JsonUtil.getOptStr(lesson, 'name') ??
    JsonUtil.getOptStr(JsonUtil.getObj(lesson, 'course'), 'nameZh') ??
    JsonUtil.getOptStr(JsonUtil.getObj(gdLesson, 'course'), 'nameZh') ??
    JsonUtil.getOptStr(gdLesson, 'name') ??
    ''
  );
}

function teacherOf(lesson: JsonRecord | null): string {
  const list = JsonUtil.getArr(lesson, 'teacherAssignmentList');
  const names: string[] = [];
  for (let i = 0; i < list.length; i++) {
    const item = JsonUtil.asObj(list[i]);
    const raw = JsonUtil.getOptStr(item, 'name') ?? JsonUtil.getOptStr(JsonUtil.getObj(item, 'person'), 'nameZh') ?? '';
    const cleaned = cleanTeacher(raw);
    if (cleaned.length > 0 && names.indexOf(cleaned) < 0) {
      names.push(cleaned);
    }
  }
  return names.join(',');
}

export class ScheduleRepository {
  static onScheduleCached: (() => void) | null = null;

  static courseSignature(c: Course): string {
    const ws = c.weeksAll ? 'ALL' : c.weeks.slice().sort((a: number, b: number) => a - b).join(',');
    return `${c.name}|${c.weekday}|${c.startUnit}|${c.endUnit}|${c.room ?? ''}|${c.teachers ?? ''}|${ws}`;
  }

  static parseWeekInput(raw: string): number[] {
    const trimmed = raw.trim();
    if (trimmed.length === 0 || trimmed === '每周' || trimmed === '全周') {
      return [];
    }
    const set: Set<number> = new Set<number>();
    const segments = trimmed.split(/[,，、;\s]+/);
    for (let i = 0; i < segments.length; i++) {
      const seg = segments[i].trim();
      if (seg.length === 0) {
        continue;
      }
      const ws = parseWeekString(seg);
      for (let j = 0; j < ws.length; j++) {
        set.add(ws[j]);
      }
    }
    return Array.from(set).sort((a: number, b: number) => a - b);
  }

  private static toCourseDto(c: Course): CourseCacheDto {
    return {
      name: c.name,
      weekday: c.weekday,
      startUnit: c.startUnit,
      endUnit: c.endUnit,
      room: c.room ?? '',
      teachers: c.teachers ?? '',
      weeksAll: c.weeksAll,
      weeks: c.weeks.slice().sort((a: number, b: number) => a - b)
    };
  }

  private static fromCourseObj(c: JsonRecord): Course {
    const wArr = JsonUtil.getArr(c, 'weeks');
    const weeks: number[] = [];
    for (let j = 0; j < wArr.length; j++) {
      const w = parseIntVal(wArr[j]);
      if (w !== null) {
        weeks.push(w);
      }
    }
    return new Course(
      JsonUtil.getStr(c, 'name', ''),
      JsonUtil.getNum(c, 'weekday', 1),
      JsonUtil.getNum(c, 'startUnit', 1),
      JsonUtil.getNum(c, 'endUnit', 1),
      JsonUtil.getOptStr(c, 'room'),
      JsonUtil.getOptStr(c, 'teachers'),
      weeks,
      JsonUtil.getBool(c, 'weeksAll', false)
    );
  }

  private static loadPatch(): SchedulePatchDto {
    const obj = JsonUtil.parseObj(KvStore.getString(CACHE_STORE, PATCH_KEY, ''));
    if (!obj) {
      return { added: [], deletedSigs: [], suppressed: [] };
    }
    const addedArr = JsonUtil.getArr(obj, 'added');
    const added: CourseCacheDto[] = [];
    for (let i = 0; i < addedArr.length; i++) {
      const item = JsonUtil.asObj(addedArr[i]);
      if (item) {
        added.push(ScheduleRepository.toCourseDto(ScheduleRepository.fromCourseObj(item)));
      }
    }
    const delArr = JsonUtil.getArr(obj, 'deletedSigs');
    const deletedSigs: string[] = [];
    for (let i = 0; i < delArr.length; i++) {
      const s = String(delArr[i] ?? '').trim();
      if (s.length > 0 && deletedSigs.indexOf(s) < 0) {
        deletedSigs.push(s);
      }
    }
    const supArr = JsonUtil.getArr(obj, 'suppressed');
    const suppressed: CourseCacheDto[] = [];
    for (let i = 0; i < supArr.length; i++) {
      const item = JsonUtil.asObj(supArr[i]);
      if (item) {
        suppressed.push(ScheduleRepository.toCourseDto(ScheduleRepository.fromCourseObj(item)));
      }
    }
    return { added: added, deletedSigs: deletedSigs, suppressed: suppressed };
  }

  private static savePatch(patch: SchedulePatchDto): void {
    KvStore.setString(CACHE_STORE, PATCH_KEY, JSON.stringify(patch));
  }

  static hasCustomEdits(): boolean {
    const p = ScheduleRepository.loadPatch();
    return p.added.length > 0 || p.deletedSigs.length > 0 || p.suppressed.length > 0;
  }

  private static parseScheduleJson(rawJson: string): ScheduleData | null {
    const obj = JsonUtil.parseObj(rawJson);
    if (!obj) {
      return null;
    }
    const sem = JsonUtil.getOptStr(obj, 'semesterName');
    const rawWeek = JsonUtil.getNum(obj, 'currentWeek', 0);
    const currentWeek = rawWeek > 0 ? Math.trunc(rawWeek) : null;
    const rawSlots = JsonUtil.getArr(obj, 'timeSlots');
    const slots: TimeSlot[] = [];
    for (let i = 0; i < rawSlots.length; i++) {
      const s = JsonUtil.asObj(rawSlots[i]);
      if (s) {
        slots.push(new TimeSlot(JsonUtil.getNum(s, 'indexNo', i + 1), JsonUtil.getStr(s, 'start', ''), JsonUtil.getStr(s, 'end', '')));
      }
    }
    const rawCourses = JsonUtil.getArr(obj, 'courses');
    const courses: Course[] = [];
    for (let i = 0; i < rawCourses.length; i++) {
      const c = JsonUtil.asObj(rawCourses[i]);
      if (c) {
        courses.push(ScheduleRepository.fromCourseObj(c));
      }
    }
    return new ScheduleData(sem, courses, currentWeek, slots.length > 0 ? slots : defaultTimeSlots());
  }

  private static serializeSchedule(schedule: ScheduleData): string {
    const slotDtos: SlotCacheDto[] = schedule.timeSlots.map((s: TimeSlot): SlotCacheDto => ({
      indexNo: s.indexNo,
      start: s.start,
      end: s.end
    }));
    const courseDtos: CourseCacheDto[] = schedule.courses.map((c: Course): CourseCacheDto => ScheduleRepository.toCourseDto(c));
    const dto: ScheduleCacheDto = {
      semesterName: schedule.semesterName ?? '',
      currentWeek: schedule.currentWeek ?? 0,
      timeSlots: slotDtos,
      courses: courseDtos
    };
    return JSON.stringify(dto);
  }

  private static effectiveWeeks(c: Course, fallbackMaxWeek: number): number[] {
    if (!c.weeksAll && c.weeks.length > 0) {
      return c.weeks.slice().sort((a: number, b: number) => a - b);
    }
    const maxW = Math.max(fallbackMaxWeek, 20);
    const all: number[] = [];
    for (let w = 1; w <= maxW; w++) {
      all.push(w);
    }
    return all;
  }

  private static unitsOverlap(a: Course, b: Course): boolean {
    return a.weekday === b.weekday && a.startUnit <= b.endUnit && a.endUnit >= b.startUnit;
  }

  /**
   * 用新课程 incoming 覆盖已有列表中的冲突部分：
   * - 同星期、节次有重叠、周次有交集的旧课程：扣掉冲突周次，保留非冲突周次（及非冲突节次）；
   * - 无冲突课程保持原样不变。
   */
  private static subtractConflict(existing: Course[], incoming: Course, fallbackMaxWeek: number): Course[] {
    const incWeeks = ScheduleRepository.effectiveWeeks(incoming, fallbackMaxWeek);
    const incWeekSet: Set<number> = new Set<number>(incWeeks);
    const out: Course[] = [];

    for (let i = 0; i < existing.length; i++) {
      const e = existing[i];
      if (!ScheduleRepository.unitsOverlap(e, incoming)) {
        out.push(e);
        continue;
      }
      const eWeeks = ScheduleRepository.effectiveWeeks(e, fallbackMaxWeek);
      const nonConflictWeeks: number[] = [];
      const conflictWeeks: number[] = [];
      for (let wi = 0; wi < eWeeks.length; wi++) {
        const w = eWeeks[wi];
        if (incWeekSet.has(w)) {
          conflictWeeks.push(w);
        } else {
          nonConflictWeeks.push(w);
        }
      }
      if (conflictWeeks.length === 0) {
        out.push(e);
        continue;
      }
      // 保留该课程在不冲突周次的完整排课
      if (nonConflictWeeks.length > 0) {
        out.push(new Course(
          e.name,
          e.weekday,
          e.startUnit,
          e.endUnit,
          e.room,
          e.teachers,
          nonConflictWeeks,
          false
        ));
      }
      // 如果旧课跨节次更长，在冲突周次里保留不重叠的前/后节次
      if (e.startUnit < incoming.startUnit) {
        out.push(new Course(
          e.name,
          e.weekday,
          e.startUnit,
          incoming.startUnit - 1,
          e.room,
          e.teachers,
          conflictWeeks.slice(),
          false
        ));
      }
      if (e.endUnit > incoming.endUnit) {
        out.push(new Course(
          e.name,
          e.weekday,
          incoming.endUnit + 1,
          e.endUnit,
          e.room,
          e.teachers,
          conflictWeeks.slice(),
          false
        ));
      }
    }
    return out;
  }

  private static applyPatch(raw: ScheduleData, patch: SchedulePatchDto): ScheduleData {
    const delSet: Set<string> = new Set<string>(patch.deletedSigs);
    const fallbackMax = raw.maxWeek();
    let merged: Course[] = [];
    for (let i = 0; i < raw.courses.length; i++) {
      const c = raw.courses[i];
      if (!delSet.has(ScheduleRepository.courseSignature(c))) {
        merged.push(c);
      }
    }
    for (let i = 0; i < patch.suppressed.length; i++) {
      const s = patch.suppressed[i];
      const supCourse = new Course(
        s.name, s.weekday, s.startUnit, s.endUnit,
        s.room.length > 0 ? s.room : null,
        s.teachers.length > 0 ? s.teachers : null,
        s.weeks.slice(), s.weeksAll
      );
      merged = ScheduleRepository.subtractConflict(merged, supCourse, fallbackMax);
    }
    for (let i = 0; i < patch.added.length; i++) {
      const d = patch.added[i];
      const incoming = new Course(
        d.name,
        d.weekday,
        d.startUnit,
        d.endUnit,
        d.room.length > 0 ? d.room : null,
        d.teachers.length > 0 ? d.teachers : null,
        d.weeks.slice(),
        d.weeksAll
      );
      merged = ScheduleRepository.subtractConflict(merged, incoming, fallbackMax);
      merged.push(incoming);
    }
    merged.sort((a: Course, b: Course) => {
      if (a.weekday !== b.weekday) {
        return a.weekday - b.weekday;
      }
      if (a.startUnit !== b.startUnit) {
        return a.startUnit - b.startUnit;
      }
      return a.name.localeCompare(b.name);
    });
    return new ScheduleData(raw.semesterName, merged, raw.currentWeek, raw.timeSlots);
  }

  private static commitEffective(effective: ScheduleData): ScheduleData {
    KvStore.setString(CACHE_STORE, CACHE_KEY, ScheduleRepository.serializeSchedule(effective));
    if (ScheduleRepository.onScheduleCached) {
      ScheduleRepository.onScheduleCached();
    }
    return effective;
  }

  private static rawOrFallback(current: ScheduleData): ScheduleData {
    const raw = ScheduleRepository.parseScheduleJson(KvStore.getString(CACHE_STORE, RAW_CACHE_KEY, ''));
    if (raw) {
      return raw;
    }
    KvStore.setString(CACHE_STORE, RAW_CACHE_KEY, ScheduleRepository.serializeSchedule(current));
    return current;
  }

  static cached(): ScheduleData | null {
    return ScheduleRepository.parseScheduleJson(KvStore.getString(CACHE_STORE, CACHE_KEY, ''));
  }

  static cache(schedule: ScheduleData): ScheduleData {
    KvStore.setString(CACHE_STORE, RAW_CACHE_KEY, ScheduleRepository.serializeSchedule(schedule));
    const patch = ScheduleRepository.loadPatch();
    const effective = ScheduleRepository.applyPatch(schedule, patch);
    return ScheduleRepository.commitEffective(effective);
  }

  static addCourse(current: ScheduleData, course: Course): ScheduleData {
    const raw = ScheduleRepository.rawOrFallback(current);
    const patch = ScheduleRepository.loadPatch();
    const maxW = Math.max(raw.maxWeek(), current.maxWeek());
    // 清理 patch.added 中与新课程冲突的旧自定义项，保留不冲突周次/节次
    const existingAdded: Course[] = patch.added.map((a: CourseCacheDto) => new Course(
      a.name, a.weekday, a.startUnit, a.endUnit, a.room || null, a.teachers || null, a.weeks, a.weeksAll
    ));
    const trimmedAdded = ScheduleRepository.subtractConflict(existingAdded, course, maxW);
    trimmedAdded.push(course);
    patch.added = trimmedAdded.map((c: Course) => ScheduleRepository.toCourseDto(c));
    ScheduleRepository.savePatch(patch);
    return ScheduleRepository.commitEffective(ScheduleRepository.applyPatch(raw, patch));
  }

  static updateCourse(current: ScheduleData, original: Course, updated: Course): ScheduleData {
    const raw = ScheduleRepository.rawOrFallback(current);
    const patch = ScheduleRepository.loadPatch();
    const origSig = ScheduleRepository.courseSignature(original);
    const maxW = Math.max(raw.maxWeek(), current.maxWeek());

    // 先从自定义列表移除原课程（若原课程来自教务则记入 deletedSigs）
    const remainingAdded: Course[] = [];
    let removedFromAdded = false;
    for (let i = 0; i < patch.added.length; i++) {
      const a = patch.added[i];
      const aCourse = new Course(a.name, a.weekday, a.startUnit, a.endUnit, a.room || null, a.teachers || null, a.weeks, a.weeksAll);
      if (!removedFromAdded && ScheduleRepository.courseSignature(aCourse) === origSig) {
        removedFromAdded = true;
        continue;
      }
      remainingAdded.push(aCourse);
    }
    if (!removedFromAdded) {
      if (patch.deletedSigs.indexOf(origSig) < 0) {
        patch.deletedSigs.push(origSig);
      }
      patch.suppressed.push(ScheduleRepository.toCourseDto(original));
    }
    // 新修改的课程如果与其他自定义课程冲突，同样按周次/节次覆盖冲突部分
    const trimmedAdded = ScheduleRepository.subtractConflict(remainingAdded, updated, maxW);
    trimmedAdded.push(updated);
    patch.added = trimmedAdded.map((c: Course) => ScheduleRepository.toCourseDto(c));
    ScheduleRepository.savePatch(patch);
    return ScheduleRepository.commitEffective(ScheduleRepository.applyPatch(raw, patch));
  }

  static deleteCourse(current: ScheduleData, target: Course): ScheduleData {
    const raw = ScheduleRepository.rawOrFallback(current);
    const patch = ScheduleRepository.loadPatch();
    const sig = ScheduleRepository.courseSignature(target);
    let removedFromAdded = false;
    for (let i = 0; i < patch.added.length; i++) {
      const a = patch.added[i];
      const aCourse = new Course(a.name, a.weekday, a.startUnit, a.endUnit, a.room || null, a.teachers || null, a.weeks, a.weeksAll);
      if (ScheduleRepository.courseSignature(aCourse) === sig) {
        patch.added.splice(i, 1);
        removedFromAdded = true;
        break;
      }
    }
    if (!removedFromAdded) {
      if (patch.deletedSigs.indexOf(sig) < 0) {
        patch.deletedSigs.push(sig);
      }
      patch.suppressed.push(ScheduleRepository.toCourseDto(target));
    }
    ScheduleRepository.savePatch(patch);
    return ScheduleRepository.commitEffective(ScheduleRepository.applyPatch(raw, patch));
  }

  static resetCustomEdits(): ScheduleData | null {
    ScheduleRepository.savePatch({ added: [], deletedSigs: [], suppressed: [] });
    const raw = ScheduleRepository.parseScheduleJson(KvStore.getString(CACHE_STORE, RAW_CACHE_KEY, ''));
    if (!raw) {
      return ScheduleRepository.cached();
    }
    return ScheduleRepository.commitEffective(raw);
  }

  private static isLoginPage(resp: SimpleResp): boolean {
    return resp.finalUrl.indexOf('sso.dlut.edu.cn') >= 0 ||
      resp.finalUrl.indexOf('/student/login') >= 0 ||
      resp.body.indexOf('<title>统一身份认证') >= 0 ||
      resp.body.indexOf('统一身份认证平台') >= 0 ||
      resp.body.indexOf('<title>登入页面') >= 0;
  }

  private static async send(
    url: string,
    method: 'GET' | 'POST',
    jar: Map<string, Map<string, string>>,
    jsonBody?: string
  ): Promise<SimpleResp> {
    let currentUrl = url;
    let currentMethod: 'GET' | 'POST' = method;
    let body = jsonBody;
    for (let hop = 0; hop < 8; hop++) {
      const host = HttpUtil.extractHost(currentUrl);
      const merged: Map<string, string> = new Map<string, string>();
      const webCookie = HttpUtil.getCookie(currentUrl);
      if (webCookie.length > 0) {
        const parts = webCookie.split(';');
        for (let i = 0; i < parts.length; i++) {
          const p = parts[i].trim();
          const eq = p.indexOf('=');
          if (eq > 0) {
            merged.set(p.substring(0, eq).trim(), p.substring(eq + 1).trim());
          }
        }
      }
      const hostJar = jar.get(host);
      if (hostJar) {
        hostJar.forEach((v: string, k: string) => merged.set(k, v));
      }
      const cookiePairs: string[] = [];
      merged.forEach((v: string, k: string) => cookiePairs.push(`${k}=${v}`));

      const headers: Record<string, string> = {};
      headers['User-Agent'] = DESKTOP_UA;
      headers['Accept'] = 'application/json, text/html, */*';
      if (cookiePairs.length > 0) {
        headers['Cookie'] = cookiePairs.join('; ');
      }
      if (body !== undefined) {
        headers['Content-Type'] = 'application/json;charset=UTF-8';
        headers['Origin'] = BASE;
        headers['Referer'] = TABLE_PAGE;
        headers['X-Requested-With'] = 'XMLHttpRequest';
      }
      const resp = await HttpUtil.request({
        url: currentUrl,
        method: currentMethod,
        headers: headers,
        body: body,
        connectTimeout: 20000,
        readTimeout: 25000,
        followRedirects: false
      });
      if (resp.setCookies.length > 0) {
        let targetJar = jar.get(host);
        if (!targetJar) {
          targetJar = new Map<string, string>();
          jar.set(host, targetJar);
        }
        for (let i = 0; i < resp.setCookies.length; i++) {
          const raw = resp.setCookies[i];
          const first = raw.split(';')[0].trim();
          const eq = first.indexOf('=');
          if (eq > 0) {
            targetJar.set(first.substring(0, eq).trim(), first.substring(eq + 1).trim());
          }
          if (host === 'sso.dlut.edu.cn' &&
            raw.toLowerCase().indexOf('max-age=0') < 0 &&
            (first.startsWith('CASTGC=') || first.startsWith('TGC='))) {
            HttpUtil.setCookie('https://sso.dlut.edu.cn/cas/', `${first}; Path=/cas; Max-Age=1209600`);
            HttpUtil.flushCookies();
          }
        }
      }
      if (resp.code >= 300 && resp.code < 400) {
        if (resp.location.trim().length === 0) {
          return { code: resp.code, body: '', finalUrl: currentUrl };
        }
        currentUrl = HttpUtil.resolveUrl(currentUrl, resp.location);
        currentMethod = 'GET';
        body = undefined;
        continue;
      }
      return { code: resp.code, body: resp.body, finalUrl: currentUrl };
    }
    return { code: 508, body: '', finalUrl: currentUrl };
  }

  private static parseCourseTablePage(html: string): ParsedPage {
    const semesters: SemesterOption[] = [];
    let selectedIndex = -1;
    const selectMatch = html.match(/<select[^>]*id\s*=\s*["']?(?:allSemesters|semesters)["']?[^>]*>([\s\S]*?)<\/select>/i);
    if (selectMatch) {
      const inner = selectMatch[1];
      const optRe = /<option([^>]*)>([\s\S]*?)<\/option>/gi;
      let m = optRe.exec(inner);
      while (m !== null) {
        const attrs = m[1];
        const name = cleanHtmlText(m[2]);
        const valMatch = attrs.match(/value\s*=\s*["']?([^"'\s>]+)/i);
        const id = valMatch && valMatch[1].trim().length > 0 ? valMatch[1].trim() : name;
        if (name.length > 0 && id.toLowerCase() !== 'all') {
          if (/\bselected\b/i.test(attrs)) {
            selectedIndex = semesters.length;
          }
          semesters.push({ id: id, name: name });
        }
        m = optRe.exec(inner);
      }
    }
    if (selectedIndex < 0 || selectedIndex >= semesters.length) {
      const semIdMatch = html.match(/semesterId\s*[:=]\s*['"]?(\d+)/i);
      if (semIdMatch) {
        for (let i = 0; i < semesters.length; i++) {
          if (semesters[i].id === semIdMatch[1]) {
            selectedIndex = i;
            break;
          }
        }
      }
      if (selectedIndex < 0) {
        selectedIndex = 0;
      }
    }
    let stdPersonId: number | null = null;
    const stdMatch =
      html.match(/stdPersonId['"]?\s*\]?\s*[:=]\s*['"]?(\d+)/i) ??
      html.match(/stdPersonId\s*[:=]\s*['"]?(\d+)/i) ??
      html.match(/std_person_id\s*[:=]\s*['"]?(\d+)/i);
    if (stdMatch) {
      const n = parseInt(stdMatch[1], 10);
      if (!Number.isNaN(n)) {
        stdPersonId = n;
      }
    }
    const bizMatch = html.match(/bizTypeId\s*[:=]\s*['"]?(\d+)/i);
    const bizTypeId = bizMatch ? bizMatch[1] : '2';
    return {
      semesters: semesters,
      selectedIndex: selectedIndex,
      stdPersonId: stdPersonId,
      bizTypeId: bizTypeId
    };
  }

  private static async loadUnits(layoutId: number | null, jar: Map<string, Map<string, string>>): Promise<TimeUnit[]> {
    if (layoutId === null) {
      return DEFAULT_UNITS;
    }
    const resp = await ScheduleRepository.send(
      `${CTX}/ws/schedule-table/timetable-layout`,
      'POST',
      jar,
      `{"timeTableLayoutId":${layoutId}}`
    );
    if (resp.code < 200 || resp.code >= 300) {
      return DEFAULT_UNITS;
    }
    const root = JsonUtil.parseObj(resp.body);
    const result = JsonUtil.getObj(root, 'result') ?? JsonUtil.getObj(JsonUtil.getObj(root, 'data'), 'result');
    let list = JsonUtil.getArr(result, 'courseUnitList');
    if (list.length === 0) {
      list = JsonUtil.getArr(result, 'units');
    }
    if (list.length === 0) {
      list = JsonUtil.getArr(root, 'courseUnitList');
    }
    if (list.length === 0) {
      list = JsonUtil.getArr(root, 'units');
    }
    const units: TimeUnit[] = [];
    for (let i = 0; i < list.length; i++) {
      const item = JsonUtil.asObj(list[i]);
      if (!item) {
        continue;
      }
      const idx = JsonUtil.getOptNum(item, 'indexNo');
      const st = parseHhmm(item['startTime']);
      const et = parseHhmm(item['endTime']);
      if (idx !== null && st !== null && et !== null) {
        units.push(new TimeUnit(Math.trunc(idx), st, et));
      }
    }
    return units.length > 0 ? units.sort((a: TimeUnit, b: TimeUnit) => a.indexNo - b.indexNo) : DEFAULT_UNITS;
  }

  static async load(): Promise<ScheduleLoadResult> {
    const out = new ScheduleLoadResult();
    const jar: Map<string, Map<string, string>> = new Map<string, Map<string, string>>();
    let page = await ScheduleRepository.send(TABLE_PAGE, 'GET', jar);
    if (page.code === 0) {
      out.message = '连接教务系统失败，请检查网络后重试';
      return out;
    }
    if (ScheduleRepository.isLoginPage(page)) {
      const sso = await ScheduleRepository.send(`${CTX}/ucas-sso/login`, 'GET', jar);
      if (ScheduleRepository.isLoginPage(sso)) {
        out.kind = 'need_login';
        out.message = '教务系统登录状态已失效，请重新登录';
        return out;
      }
      page = await ScheduleRepository.send(TABLE_PAGE, 'GET', jar);
    }
    if (ScheduleRepository.isLoginPage(page)) {
      out.kind = 'need_login';
      out.message = '教务系统登录状态已失效，请重新登录';
      return out;
    }
    if (page.code >= 400) {
      out.message = '教务系统暂时不可用，请稍后重试';
      out.debug = `page http=${page.code}`;
      return out;
    }
    const parsed = ScheduleRepository.parseCourseTablePage(page.body);
    if (parsed.semesters.length === 0) {
      out.message = '课表页面暂时无法识别，请稍后重试';
      return out;
    }
    const semester = parsed.semesters[parsed.selectedIndex];
    const gdResp = await ScheduleRepository.send(
      `${CTX}/for-std/course-table/get-data?bizTypeId=${parsed.bizTypeId}&semesterId=${JsonUtil.urlEncodeJava(semester.id, false)}`,
      'GET',
      jar
    );
    if (ScheduleRepository.isLoginPage(gdResp) || gdResp.code === 401 || gdResp.code === 403) {
      out.kind = 'need_login';
      out.message = '教务系统登录状态已失效，请重新登录';
      return out;
    }
    const gdRoot = JsonUtil.parseObj(gdResp.body);
    if (gdResp.code >= 400 || !gdRoot) {
      out.message = '课表数据暂时没读到，请稍后重试';
      out.debug = `get-data http=${gdResp.code}`;
      return out;
    }
    const dataObj = JsonUtil.getObj(gdRoot, 'data');
    const resObj = JsonUtil.getObj(gdRoot, 'result');
    const gd = (dataObj && JsonUtil.has(dataObj, 'lessonIds'))
      ? dataObj
      : ((resObj && JsonUtil.has(resObj, 'lessonIds')) ? resObj : gdRoot);
    if (!JsonUtil.has(gd, 'lessonIds')) {
      out.message = '课表数据暂时没读到，请稍后重试';
      return out;
    }
    const lessonIds = JsonUtil.getArr(gd, 'lessonIds');
    const rawWeek = JsonUtil.getNum(gd, 'currentWeek', 0);
    const currentWeek = rawWeek > 0 ? Math.trunc(rawWeek) : null;
    if (lessonIds.length === 0) {
      out.kind = 'ok';
      out.schedule = new ScheduleData(semester.name, [], currentWeek, defaultTimeSlots());
      return out;
    }
    const layoutId = parseIntVal(gd['timeTableLayoutId']) ?? parseIntVal(gd['layoutId']);
    const units = await ScheduleRepository.loadUnits(layoutId, jar);
    const stdPart = parsed.stdPersonId !== null ? `${parsed.stdPersonId}` : 'null';
    const datumBody = `{"lessonIds":${JSON.stringify(lessonIds)},"studentId":null,"stdPersonId":${stdPart},"weekIndex":null}`;
    const datumResp = await ScheduleRepository.send(`${CTX}/ws/schedule-table/datum`, 'POST', jar, datumBody);
    if (ScheduleRepository.isLoginPage(datumResp) || datumResp.code === 401 || datumResp.code === 403) {
      out.kind = 'need_login';
      out.message = '教务系统登录状态已失效，请重新登录';
      return out;
    }
    const datumRoot = JsonUtil.parseObj(datumResp.body);
    if (datumResp.code >= 400 || !datumRoot) {
      out.message = '课表数据暂时没读到，请稍后重试';
      out.debug = `datum http=${datumResp.code}`;
      return out;
    }
    const courses = ScheduleRepository.parseDatum(datumRoot, gd, units);
    if (courses === null) {
      out.message = '课表数据解析失败，请稍后重试';
      return out;
    }
    const slots = units.map((u: TimeUnit) => new TimeSlot(u.indexNo, formatClock(u.startTime), formatClock(u.endTime)));
    out.kind = 'ok';
    out.schedule = new ScheduleData(semester.name, courses, currentWeek, slots);
    return out;
  }

  private static parseDatum(root: JsonRecord, gd: JsonRecord, units: TimeUnit[]): Course[] | null {
    const result = JsonUtil.getObj(root, 'result') ?? JsonUtil.getObj(JsonUtil.getObj(root, 'data'), 'result') ?? root;
    let schedules = JsonUtil.getArr(result, 'scheduleList');
    if (schedules.length === 0) {
      schedules = JsonUtil.getArr(result, 'schedules');
    }
    let lessonArr = JsonUtil.getArr(result, 'lessonList');
    if (lessonArr.length === 0) {
      lessonArr = JsonUtil.getArr(result, 'lessons');
    }
    const lessonMap: Map<string, JsonRecord> = new Map<string, JsonRecord>();
    for (let i = 0; i < lessonArr.length; i++) {
      const l = JsonUtil.asObj(lessonArr[i]);
      const id = JsonUtil.getOptStr(l, 'id');
      if (l && id) {
        lessonMap.set(id, l);
      }
    }
    const gdLessons = JsonUtil.getArr(gd, 'lessons');
    const gdLessonMap: Map<string, JsonRecord> = new Map<string, JsonRecord>();
    for (let i = 0; i < gdLessons.length; i++) {
      const l = JsonUtil.asObj(gdLessons[i]);
      const id = JsonUtil.getOptStr(l, 'id');
      if (l && id) {
        gdLessonMap.set(id, l);
      }
    }
    const flags = JsonUtil.getObj(gd, 'lessonId2Flag');
    const groups: Map<string, ScheduleGroup> = new Map<string, ScheduleGroup>();

    for (let i = 0; i < schedules.length; i++) {
      const obj = JsonUtil.asObj(schedules[i]);
      if (!obj) {
        continue;
      }
      const lessonId = JsonUtil.getOptStr(obj, 'lessonId') ?? JsonUtil.getOptStr(obj, 'id') ?? '';
      if (lessonId.length === 0 || !isPublished(flags, lessonId)) {
        continue;
      }
      const weekday = parseIntVal(obj['weekday']);
      if (weekday === null || weekday < 1 || weekday > 7) {
        continue;
      }
      const start = parseHhmm(obj['startTime']) ?? parseIntVal(obj['startUnit']);
      if (start === null) {
        continue;
      }
      const end = parseHhmm(obj['endTime']) ?? parseIntVal(obj['endUnit']) ?? start;
      const roomObj = JsonUtil.asObj(obj['room']);
      let room = roomObj
        ? (JsonUtil.getOptStr(roomObj, 'nameZh') ?? JsonUtil.getOptStr(roomObj, 'name') ?? '')
        : JsonUtil.getStr(obj, 'room', '').trim();
      if (room.length === 0) {
        room = JsonUtil.getStr(obj, 'customPlace', '').trim();
      }
      const weeks = parseWeeks(obj['weekIndex'] ?? obj['weekIndexes'] ?? obj['weeks']);
      if (weeks.length === 0) {
        continue;
      }
      const teacher = cleanTeacher(JsonUtil.getStr(obj, 'personName', ''));
      const key = `${lessonId}|${weekday}|${start}|${end}|${room}`;
      let group = groups.get(key);
      if (!group) {
        group = new ScheduleGroup();
        group.lessonId = lessonId;
        group.weekday = weekday;
        group.startTime = start;
        group.endTime = end;
        group.room = room;
        groups.set(key, group);
      }
      for (let wIdx = 0; wIdx < weeks.length; wIdx++) {
        const w = weeks[wIdx];
        const prev = group.weekTeachers.get(w) ?? '';
        group.weekTeachers.set(w, mergeTeachers(prev, teacher));
      }
    }

    const courses: Course[] = [];
    groups.forEach((group: ScheduleGroup) => {
      const lesson = lessonMap.get(group.lessonId) ?? null;
      const gdLesson = gdLessonMap.get(group.lessonId) ?? null;
      const name = lessonName(lesson, gdLesson);
      if (name.length === 0) {
        return;
      }
      const startUnit = timeToUnit(units, group.startTime, false);
      const endUnit = timeToUnit(units, group.endTime, true);
      if (startUnit === null || endUnit === null || endUnit < startUnit) {
        return;
      }
      const fallbackTeacher = teacherOf(lesson) || teacherOf(gdLesson);
      const byTeacher: Map<string, number[]> = new Map<string, number[]>();
      group.weekTeachers.forEach((t: string, w: number) => {
        const label = t.length > 0 ? t : (fallbackTeacher.length > 0 ? fallbackTeacher : '未知');
        const list = byTeacher.get(label) ?? [];
        list.push(w);
        byTeacher.set(label, list);
      });
      byTeacher.forEach((ws: number[], label: string) => {
        ws.sort((a: number, b: number) => a - b);
        courses.push(new Course(
          name,
          group.weekday,
          startUnit,
          endUnit,
          group.room.length > 0 ? group.room : null,
          label === '未知' ? null : label,
          ws,
          false
        ));
      });
    });

    if (schedules.length > 0 && courses.length === 0) {
      return null;
    }
    courses.sort((a: Course, b: Course) => {
      if (a.weekday !== b.weekday) {
        return a.weekday - b.weekday;
      }
      if (a.startUnit !== b.startUnit) {
        return a.startUnit - b.startUnit;
      }
      return a.name.localeCompare(b.name);
    });
    const deduped: Course[] = [];
    const seen: Set<string> = new Set<string>();
    for (let i = 0; i < courses.length; i++) {
      const c = courses[i];
      const sig = `${c.name}|${c.weekday}|${c.startUnit}|${c.endUnit}|${c.room ?? ''}|${c.teachers ?? ''}|${c.weeks.join(',')}`;
      if (!seen.has(sig)) {
        seen.add(sig);
        deduped.push(c);
      }
    }
    return deduped;
  }
}
