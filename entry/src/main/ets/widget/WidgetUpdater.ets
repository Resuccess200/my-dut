import { formBindingData, formInfo, formProvider } from '@kit.FormKit';
import { Want } from '@kit.AbilityKit';
import { CardRepository } from '../data/CardRepository';
import { ExamCache } from '../data/ExamCache';
import { ExamRecord } from '../data/AcademicModels';
import { Course, defaultTimeSlots, ScheduleData, ScheduleRepository, TimeSlot } from '../data/ScheduleRepository';
import { ExamTimeParser } from '../notification/ReminderManager';
import { KvStore } from '../utils/KvStore';

const STORE = 'widget_forms';
const KEY_CARD_IDS = 'card_ids';
const KEY_SCHEDULE_IDS = 'schedule_ids';
const KEY_DIM_PREFIX = 'dim_';
const REMINDER_STORE = 'reminder_store';
const KEY_SAVED_AT = 'schedule_saved_at';

const WEEKDAY_SHORT: string[] = ['周日', '周一', '周二', '周三', '周四', '周五', '周六'];

export interface WidgetCardData {
  balanceText: string;
  subText: string;
}

export interface WidgetCourseRow {
  dayTag: string;
  timeText: string;
  title: string;
  room: string;
  unitText: string;
  isExam: boolean;
}

export interface WidgetScheduleData {
  dimension: number;
  hasData: boolean;
  dateLabel: string;
  todayCountLabel: string;
  updatedAt: string;
  hasPrimary: boolean;
  primaryBadge: string;
  primaryUrgent: boolean;
  primaryActive: boolean;
  primaryIsExam: boolean;
  primaryCountdown: string;
  primaryTitle: string;
  primaryRoom: string;
  primaryTime: string;
  primaryUnit: string;
  upcoming: WidgetCourseRow[];
}

interface ScheduledSlotItem {
  isExam: boolean;
  isToday: boolean;
  dayTag: string;
  title: string;
  room: string;
  timeText: string;
  unitText: string;
  startMs: number;
  endMs: number;
}

function pad2(n: number): string {
  return n < 10 ? `0${n}` : `${n}`;
}

function formatHm(d: Date): string {
  return `${pad2(d.getHours())}:${pad2(d.getMinutes())}`;
}

function parseHmOnDate(hm: string, base: Date): Date | null {
  const parts = hm.split(':');
  if (parts.length < 2) {
    return null;
  }
  const h = parseInt(parts[0], 10);
  const m = parseInt(parts[1], 10);
  if (Number.isNaN(h) || Number.isNaN(m)) {
    return null;
  }
  return new Date(base.getFullYear(), base.getMonth(), base.getDate(), h, m, 0, 0);
}

function readIds(key: string): string[] {
  const raw = KvStore.getString(STORE, key, '');
  return raw.length > 0 ? raw.split(',').filter((s: string) => s.trim().length > 0) : [];
}

function saveIds(key: string, ids: string[]): void {
  const uniq: string[] = [];
  for (let i = 0; i < ids.length; i++) {
    const id = ids[i].trim();
    if (id.length > 0 && uniq.indexOf(id) < 0) {
      uniq.push(id);
    }
  }
  KvStore.setString(STORE, key, uniq.join(','));
}

function startOfMonday(d: Date): Date {
  const dow = d.getDay() === 0 ? 7 : d.getDay();
  return new Date(d.getFullYear(), d.getMonth(), d.getDate() - (dow - 1), 0, 0, 0, 0);
}

function computeEffectiveWeek(schedule: ScheduleData, now: Date): number {
  const baseWeek = schedule.currentWeek !== null && schedule.currentWeek > 0 ? schedule.currentWeek : 1;
  const savedAt = KvStore.getNumber(REMINDER_STORE, KEY_SAVED_AT, 0);
  if (savedAt <= 0) {
    return baseWeek;
  }
  const savedMonday = startOfMonday(new Date(savedAt));
  const nowMonday = startOfMonday(now);
  const diffDays = Math.round((nowMonday.getTime() - savedMonday.getTime()) / 86400000);
  const deltaWeeks = Math.floor(diffDays / 7);
  return Math.max(1, baseWeek + deltaWeeks);
}

function formatCountdown(diffMs: number, prefixActive: boolean): string {
  const mins = Math.max(1, Math.ceil(diffMs / 60000));
  if (prefixActive) {
    if (mins >= 60) {
      const h = Math.floor(mins / 60);
      const m = mins % 60;
      return m > 0 ? `距下课 ${h}h${m}m` : `距下课 ${h}h`;
    }
    return `距下课 ${mins}分`;
  }
  if (mins < 60) {
    return `${mins}分钟后`;
  }
  const h = Math.floor(mins / 60);
  const m = mins % 60;
  if (h < 12) {
    return m > 0 ? `${h}小时${m}分后` : `${h}小时后`;
  }
  return '';
}

function collectUpcomingSlots(schedule: ScheduleData | null, now: Date): ScheduledSlotItem[] {
  const nowMs = now.getTime();
  const todayStart = new Date(now.getFullYear(), now.getMonth(), now.getDate(), 0, 0, 0, 0).getTime();
  const tomorrowStart = todayStart + 86400000;
  const afterTomorrowStart = todayStart + 2 * 86400000;
  const items: ScheduledSlotItem[] = [];

  if (schedule && schedule.courses.length > 0) {
    const slots = schedule.timeSlots.length > 0 ? schedule.timeSlots : defaultTimeSlots();
    const slotMap: Map<number, TimeSlot> = new Map<number, TimeSlot>();
    for (let i = 0; i < slots.length; i++) {
      slotMap.set(slots[i].indexNo, slots[i]);
    }
    const realWeek = computeEffectiveWeek(schedule, now);
    const todayDow = now.getDay() === 0 ? 7 : now.getDay();

    for (let offset = 0; offset < 14; offset++) {
      const d = new Date(now.getFullYear(), now.getMonth(), now.getDate() + offset, 0, 0, 0, 0);
      const dow = d.getDay() === 0 ? 7 : d.getDay();
      const weekDelta = Math.floor((offset + (todayDow - 1)) / 7);
      const targetWeek = realWeek + weekDelta;
      const dayTag = offset === 0 ? '' : (offset === 1 ? '明天' : (offset === 2 ? '后天' : WEEKDAY_SHORT[d.getDay()]));

      for (let ci = 0; ci < schedule.courses.length; ci++) {
        const c: Course = schedule.courses[ci];
        if (c.weekday !== dow || !c.hasWeek(targetWeek)) {
          continue;
        }
        const sSlot = slotMap.get(c.startUnit);
        const eSlot = slotMap.get(c.endUnit);
        if (!sSlot) {
          continue;
        }
        const sDate = parseHmOnDate(sSlot.start, d);
        if (!sDate) {
          continue;
        }
        const eDate = eSlot ? parseHmOnDate(eSlot.end, d) : null;
        const startMs = sDate.getTime();
        const endMs = eDate && eDate.getTime() > startMs ? eDate.getTime() : startMs + 95 * 60000;
        if (endMs <= nowMs) {
          continue;
        }
        const room = c.room && c.room.trim().length > 0 ? c.room.trim() : '教室待定';
        items.push({
          isExam: false,
          isToday: offset === 0,
          dayTag: dayTag,
          title: c.name,
          room: room,
          timeText: `${sSlot.start}-${eSlot ? eSlot.end : formatHm(new Date(endMs))}`,
          unitText: `第${c.startUnit}-${c.endUnit}节`,
          startMs: startMs,
          endMs: endMs
        });
      }
    }
  }

  const exams = ExamCache.load();
  if (exams && exams.records.length > 0) {
    const horizonMs = nowMs + 14 * 86400000;
    for (let i = 0; i < exams.records.length; i++) {
      const rec: ExamRecord = exams.records[i];
      const range = ExamTimeParser.parseRange(rec.examTime, now);
      if (!range) {
        continue;
      }
      const startMs = range.start.getTime();
      const endMs = range.end && range.end.getTime() > startMs ? range.end.getTime() : startMs + 2 * 3600000;
      if (endMs <= nowMs || startMs > horizonMs) {
        continue;
      }
      const isToday = startMs >= todayStart && startMs < tomorrowStart;
      const dayTag = isToday
        ? ''
        : (startMs >= tomorrowStart && startMs < afterTomorrowStart
          ? '明天'
          : `${range.start.getMonth() + 1}/${range.start.getDate()}`);
      const room = rec.seat && rec.seat.trim().length > 0 ? `${rec.place} ${rec.seat}号` : rec.place;
      items.push({
        isExam: true,
        isToday: isToday,
        dayTag: dayTag,
        title: `考试 · ${rec.courseName}`,
        room: room || '考场待定',
        timeText: `${formatHm(range.start)}-${formatHm(new Date(endMs))}`,
        unitText: '考试',
        startMs: startMs,
        endMs: endMs
      });
    }
  }

  items.sort((a: ScheduledSlotItem, b: ScheduledSlotItem) => a.startMs - b.startMs);
  return items;
}

function countTodayCoursesTotal(schedule: ScheduleData | null, now: Date): number {
  if (!schedule || schedule.courses.length === 0) {
    return 0;
  }
  const realWeek = computeEffectiveWeek(schedule, now);
  const dow = now.getDay() === 0 ? 7 : now.getDay();
  let count = 0;
  for (let i = 0; i < schedule.courses.length; i++) {
    const c = schedule.courses[i];
    if (c.weekday === dow && c.hasWeek(realWeek)) {
      count += 1;
    }
  }
  return count;
}

export class WidgetUpdater {
  static registerForm(formName: string, formId: string, dimension: number = 3): void {
    const key = formName === 'schedule_overview' ? KEY_SCHEDULE_IDS : KEY_CARD_IDS;
    const ids = readIds(key);
    ids.push(formId);
    saveIds(key, ids);
    if (dimension > 0) {
      KvStore.setNumber(STORE, `${KEY_DIM_PREFIX}${formId}`, dimension);
    }
  }

  static unregisterForm(formId: string): void {
    saveIds(KEY_CARD_IDS, readIds(KEY_CARD_IDS).filter((id: string) => id !== formId));
    saveIds(KEY_SCHEDULE_IDS, readIds(KEY_SCHEDULE_IDS).filter((id: string) => id !== formId));
    KvStore.remove(STORE, `${KEY_DIM_PREFIX}${formId}`);
  }

  static getFormDimension(formId: string, fallback: number = 3): number {
    const v = KvStore.getNumber(STORE, `${KEY_DIM_PREFIX}${formId}`, fallback);
    return v > 0 ? v : fallback;
  }

  static openScheduleWidgetManager(): boolean {
    try {
      const want: Want = {
        bundleName: 'com.leoleo66.mydut',
        abilityName: 'EntryFormAbility',
        parameters: {
          'ohos.extra.param.key.form_dimension': 3,
          'ohos.extra.param.key.form_name': 'schedule_overview',
          'ohos.extra.param.key.module_name': 'entry'
        }
      };
      formProvider.openFormManager(want);
      return true;
    } catch (_e) {
      return false;
    }
  }

  private static reloadCrossProcessStores(): void {
    KvStore.reloadStore('schedule_cache');
    KvStore.reloadStore(REMINDER_STORE);
    KvStore.reloadStore('exam_cache');
    KvStore.reloadStore('card_cache');
    KvStore.reloadStore(STORE);
  }

  static buildCardData(freshReload: boolean = false): WidgetCardData {
    if (freshReload) {
      WidgetUpdater.reloadCrossProcessStores();
    }
    const cached = CardRepository.cached();
    if (!cached) {
      return { balanceText: '¥ —', subText: '打开 App 同步余额' };
    }
    return {
      balanceText: CardRepository.formatMoney(cached.balance),
      subText: `更新 ${formatHm(new Date())} · 点击刷新`
    };
  }

  static buildScheduleData(dimension: number = 3, freshReload: boolean = false): WidgetScheduleData {
    if (freshReload) {
      WidgetUpdater.reloadCrossProcessStores();
    }
    const now = new Date();
    const nowMs = now.getTime();
    const cached = ScheduleRepository.cached();
    const dateBase = `${now.getMonth() + 1}月${now.getDate()}日 ${WEEKDAY_SHORT[now.getDay()]}`;

    if (!cached || cached.courses.length === 0) {
      return {
        dimension: dimension,
        hasData: false,
        dateLabel: dateBase,
        todayCountLabel: '待同步',
        updatedAt: formatHm(now),
        hasPrimary: false,
        primaryBadge: '',
        primaryUrgent: false,
        primaryActive: false,
        primaryIsExam: false,
        primaryCountdown: '',
        primaryTitle: '',
        primaryRoom: '',
        primaryTime: '',
        primaryUnit: '',
        upcoming: []
      };
    }

    const week = computeEffectiveWeek(cached, now);
    const dateLabel = `${dateBase} · 第${week}周`;
    const allItems = collectUpcomingSlots(cached, now);
    const todayTotal = countTodayCoursesTotal(cached, now);
    let todayRemaining = 0;
    for (let i = 0; i < allItems.length; i++) {
      if (allItems[i].isToday) {
        todayRemaining += 1;
      }
    }
    const todayCountLabel = todayRemaining > 0
      ? `今日余 ${todayRemaining} 节`
      : (todayTotal > 0 ? '今日已完课' : '今日无课');

    if (allItems.length === 0) {
      return {
        dimension: dimension,
        hasData: true,
        dateLabel: dateLabel,
        todayCountLabel: todayCountLabel,
        updatedAt: formatHm(now),
        hasPrimary: false,
        primaryBadge: todayTotal > 0 ? '今日已下课' : '近期无课',
        primaryUrgent: false,
        primaryActive: false,
        primaryIsExam: false,
        primaryCountdown: '',
        primaryTitle: '接下来两周暂无课程',
        primaryRoom: '好好休息一下',
        primaryTime: '',
        primaryUnit: '',
        upcoming: []
      };
    }

    const primary = allItems[0];
    const isActive = nowMs >= primary.startMs && nowMs < primary.endMs;
    const diffStartMs = primary.startMs - nowMs;
    const isUrgent = !isActive && primary.isToday && diffStartMs <= 30 * 60000;

    let badge = '';
    let countdown = '';
    if (isActive) {
      badge = primary.isExam ? '正在考试' : '正在上课';
      countdown = formatCountdown(primary.endMs - nowMs, true);
    } else if (primary.isToday) {
      badge = isUrgent ? (primary.isExam ? '即将考试' : '即将上课') : (primary.isExam ? '今日考试' : '下节课');
      countdown = formatCountdown(diffStartMs, false);
    } else {
      badge = todayTotal > 0 ? '下节 · 明日/后续' : '下节课';
      countdown = primary.dayTag.length > 0 ? `${primary.dayTag} ${primary.timeText.split('-')[0]}` : '';
    }

    const primaryTimeText = primary.dayTag.length > 0
      ? `${primary.dayTag} ${primary.timeText}`
      : primary.timeText;

    const upcoming: WidgetCourseRow[] = [];
    for (let i = 1; i < allItems.length && upcoming.length < 4; i++) {
      const it = allItems[i];
      upcoming.push({
        dayTag: it.dayTag,
        timeText: it.timeText,
        title: it.title,
        room: it.room,
        unitText: it.unitText,
        isExam: it.isExam
      });
    }

    return {
      dimension: dimension,
      hasData: true,
      dateLabel: dateLabel,
      todayCountLabel: todayCountLabel,
      updatedAt: formatHm(now),
      hasPrimary: true,
      primaryBadge: badge,
      primaryUrgent: isUrgent,
      primaryActive: isActive,
      primaryIsExam: primary.isExam,
      primaryCountdown: countdown,
      primaryTitle: primary.title,
      primaryRoom: primary.room,
      primaryTime: primaryTimeText,
      primaryUnit: primary.unitText,
      upcoming: upcoming
    };
  }

  static computeNextRefreshMinutes(freshReload: boolean = false): number {
    if (freshReload) {
      WidgetUpdater.reloadCrossProcessStores();
    }
    const now = new Date();
    const nowMs = now.getTime();
    const cached = ScheduleRepository.cached();
    const allItems = collectUpcomingSlots(cached, now);
    if (allItems.length === 0) {
      return 30;
    }
    const first = allItems[0];
    let targetMs = 0;
    if (nowMs >= first.startMs && nowMs < first.endMs) {
      // 正在上课：下课时立刻切换下一节
      targetMs = first.endMs + 15000;
    } else if (first.isToday) {
      const preClassMs = first.startMs - 15 * 60000;
      if (preClassMs > nowMs + 5 * 60000) {
        // 距课前 15 分钟还有 5 分钟以上：先在课前 15 分钟刷一次进入「即将上课」态
        targetMs = preClassMs;
      } else {
        // 即将上课：到上课点切换为「正在上课」
        targetMs = first.startMs + 15000;
      }
    } else {
      return 30;
    }
    const deltaMin = Math.ceil((targetMs - nowMs) / 60000);
    return Math.max(5, Math.min(30, deltaMin));
  }

  static scheduleNextRefresh(formId: string, freshReload: boolean = false): void {
    const mins = WidgetUpdater.computeNextRefreshMinutes(freshReload);
    formProvider.setFormNextRefreshTime(formId, mins).catch(() => {});
  }

  static updateCard(freshReload: boolean = false): void {
    const binding = formBindingData.createFormBindingData(WidgetUpdater.buildCardData(freshReload));
    const ids = readIds(KEY_CARD_IDS);
    for (let i = 0; i < ids.length; i++) {
      formProvider.updateForm(ids[i], binding).catch(() => {});
    }
  }

  static updateSchedule(freshReload: boolean = false): void {
    const knownIds = readIds(KEY_SCHEDULE_IDS);
    const updatedSet: Set<string> = new Set<string>();
    const nextMin = WidgetUpdater.computeNextRefreshMinutes(freshReload);

    for (let i = 0; i < knownIds.length; i++) {
      const id = knownIds[i];
      updatedSet.add(id);
      const dim = WidgetUpdater.getFormDimension(id, 3);
      const binding = formBindingData.createFormBindingData(WidgetUpdater.buildScheduleData(dim, false));
      formProvider.updateForm(id, binding).catch(() => {});
      formProvider.setFormNextRefreshTime(id, nextMin).catch(() => {});
    }

    // 兜底查询系统当前已上桌面的所有运行中卡片，防止覆盖安装后丢失 formId
    try {
      formProvider.getPublishedRunningFormInfos().then((infos: Array<formInfo.RunningFormInfo>) => {
        for (let i = 0; i < infos.length; i++) {
          const info = infos[i];
          if (info.formName === 'schedule_overview' && info.formId && !updatedSet.has(info.formId)) {
            const dim = info.dimension ? Number(info.dimension) : 3;
            WidgetUpdater.registerForm('schedule_overview', info.formId, dim);
            const binding = formBindingData.createFormBindingData(WidgetUpdater.buildScheduleData(dim, false));
            formProvider.updateForm(info.formId, binding).catch(() => {});
            formProvider.setFormNextRefreshTime(info.formId, nextMin).catch(() => {});
          }
        }
      }).catch(() => {});
    } catch (_e) {
      // ignore if unsupported
    }
  }

  static refreshAll(): void {
    WidgetUpdater.updateSchedule(false);
    WidgetUpdater.updateCard(false);
  }

  static updateById(formId: string, freshReload: boolean = true): void {
    if (freshReload) {
      WidgetUpdater.reloadCrossProcessStores();
    }
    const cardIds = readIds(KEY_CARD_IDS);
    if (cardIds.indexOf(formId) >= 0) {
      formProvider.updateForm(formId, formBindingData.createFormBindingData(WidgetUpdater.buildCardData(false))).catch(() => {});
    } else {
      const dim = WidgetUpdater.getFormDimension(formId, 3);
      formProvider.updateForm(formId, formBindingData.createFormBindingData(WidgetUpdater.buildScheduleData(dim, false))).catch(() => {});
      WidgetUpdater.scheduleNextRefresh(formId, false);
    }
  }
}
