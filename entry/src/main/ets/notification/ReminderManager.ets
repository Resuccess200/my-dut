import { notificationManager } from '@kit.NotificationKit';
import { reminderAgentManager } from '@kit.BackgroundTasksKit';
import { common } from '@kit.AbilityKit';
import { JsonUtil } from '../utils/JsonUtil';
import { KvStore } from '../utils/KvStore';
import { ExamData, ExamRecord } from '../data/AcademicModels';
import { AppSettings } from '../data/AppSettings';
import { CampusMessage } from '../data/MessageRepository';
import { Course, ScheduleData, TimeSlot } from '../data/ScheduleRepository';

const REMINDER_STORE = 'reminder_store';
const KEY_SAVED_AT = 'schedule_saved_at';
const KEY_REMINDER_IDS = 'reminder_ids';
const LEAD_MINUTES = 15;
const HORIZON_DAYS = 14;

export interface ParsedExamRange {
  start: Date;
  end: Date | null;
}

function hashCode32(text: string): number {
  let h = 0;
  for (let i = 0; i < text.length; i++) {
    h = ((h << 5) - h + text.charCodeAt(i)) | 0;
  }
  return Math.abs(h % 200000) + 10000;
}

function stripHtml(raw: string): string {
  return raw.replace(/<[^>]*>/g, ' ').replace(/\s+/g, ' ').trim();
}

export class ExamTimeParser {
  static parseRange(raw: string, now: Date = new Date()): ParsedExamRange | null {
    const norm = raw
      .replace(/：/g, ':')
      .replace(/[－—]/g, '-')
      .replace(/\u00A0/g, ' ')
      .replace(/\s+/g, ' ')
      .trim();
    if (norm.length === 0) {
      return null;
    }
    let year = now.getFullYear();
    let month = -1;
    let day = -1;
    const mFull = norm.match(/(\d{4})\s*[年./-]\s*(\d{1,2})\s*[月./-]\s*(\d{1,2})/);
    if (mFull) {
      year = parseInt(mFull[1], 10);
      month = parseInt(mFull[2], 10);
      day = parseInt(mFull[3], 10);
    } else {
      const mShort = norm.match(/(\d{1,2})\s*月\s*(\d{1,2})\s*日/) ?? norm.match(/(\d{1,2})\s*-\s*(\d{1,2})/);
      if (!mShort) {
        return null;
      }
      month = parseInt(mShort[1], 10);
      day = parseInt(mShort[2], 10);
      const probe = new Date(year, month - 1, day);
      const sixMonthsAgo = new Date(now.getFullYear(), now.getMonth() - 6, now.getDate());
      if (probe.getTime() < sixMonthsAgo.getTime()) {
        year += 1;
      }
    }
    if (month < 1 || month > 12 || day < 1 || day > 31) {
      return null;
    }
    const mRange = norm.match(/(\d{1,2})\s*:\s*(\d{2})\s*[-~～至到]\s*(\d{1,2})\s*:\s*(\d{2})/);
    if (mRange) {
      const sh = parseInt(mRange[1], 10);
      const sm = parseInt(mRange[2], 10);
      const eh = parseInt(mRange[3], 10);
      const em = parseInt(mRange[4], 10);
      return {
        start: new Date(year, month - 1, day, sh, sm, 0, 0),
        end: new Date(year, month - 1, day, eh, em, 0, 0)
      };
    }
    const mSingle = norm.match(/(\d{1,2})\s*:\s*(\d{2})/);
    if (mSingle) {
      const sh = parseInt(mSingle[1], 10);
      const sm = parseInt(mSingle[2], 10);
      return {
        start: new Date(year, month - 1, day, sh, sm, 0, 0),
        end: null
      };
    }
    return null;
  }
}

export class NotificationHelper {
  static requestPermission(context: common.UIAbilityContext): void {
    try {
      notificationManager.isNotificationEnabled().then((enabled: boolean) => {
        if (!enabled) {
          notificationManager.requestEnableNotification(context).catch(() => {});
        }
      }).catch(() => {});
    } catch (_e) {
      // ignore
    }
  }

  static async isEnabled(): Promise<boolean> {
    try {
      return await notificationManager.isNotificationEnabled();
    } catch (_e) {
      return false;
    }
  }

  static publishSimple(id: number, title: string, text: string, additional: string = ''): void {
    try {
      const req: notificationManager.NotificationRequest = {
        id: id,
        content: {
          notificationContentType: notificationManager.ContentType.NOTIFICATION_CONTENT_BASIC_TEXT,
          normal: {
            title: title,
            text: text,
            additionalText: additional
          }
        }
      };
      notificationManager.publish(req).catch(() => {});
    } catch (_e) {
      // ignore
    }
  }

  static cancel(id: number): void {
    try {
      notificationManager.cancel(id).catch(() => {});
    } catch (_e) {
      // ignore
    }
  }

  static notifyNewMessage(msg: CampusMessage): void {
    const body = stripHtml(msg.content) || '你有一条新的校园消息';
    NotificationHelper.publishSimple(hashCode32(`msg:${msg.id}`), msg.title || '新消息', body.substring(0, 120), msg.source);
  }

  static notifyTestReminder(): void {
    const lead = AppSettings.courseReminderLeadMinutes();
    NotificationHelper.publishSimple(7001, '提醒功能测试', `通知通道正常，课程将在上课前 ${lead} 分钟提醒。`, 'My大工');
  }
}

export class ReminderScheduler {
  static recordScheduleSaved(): void {
    KvStore.setNumber(REMINDER_STORE, KEY_SAVED_AT, Date.now());
  }

  static async cancelAll(): Promise<void> {
    const raw = KvStore.getString(REMINDER_STORE, KEY_REMINDER_IDS, '');
    const arr = JsonUtil.parseArr(raw);
    if (arr) {
      for (let i = 0; i < arr.length; i++) {
        const id = Number(arr[i]);
        if (!Number.isNaN(id)) {
          try {
            await reminderAgentManager.cancelReminder(id);
          } catch (_e) {
            // ignore
          }
        }
      }
    }
    KvStore.setString(REMINDER_STORE, KEY_REMINDER_IDS, '[]');
  }

  static async reschedule(schedule: ScheduleData | null, exams: ExamData | null): Promise<void> {
    await ReminderScheduler.cancelAll();
    if (!AppSettings.anyReminderEnabled()) {
      return;
    }
    const publishedIds: number[] = [];
    const now = new Date();
    const nowMs = now.getTime();
    const horizonMs = nowMs + HORIZON_DAYS * 86400000;

    if (AppSettings.isCourseReminderEnabled() && schedule && schedule.currentWeek !== null && schedule.currentWeek > 0) {
      const courseLead = AppSettings.courseReminderLeadMinutes();
      const savedAt = KvStore.getNumber(REMINDER_STORE, KEY_SAVED_AT, nowMs);
      const savedDate = new Date(savedAt);
      const dow = savedDate.getDay() === 0 ? 7 : savedDate.getDay();
      const baseMonday = new Date(
        savedDate.getFullYear(),
        savedDate.getMonth(),
        savedDate.getDate() - (dow - 1) - (schedule.currentWeek - 1) * 7
      );
      const slotMap: Map<number, TimeSlot> = new Map<number, TimeSlot>();
      for (let i = 0; i < schedule.timeSlots.length; i++) {
        slotMap.set(schedule.timeSlots[i].indexNo, schedule.timeSlots[i]);
      }
      for (let w = 1; w <= 40 && publishedIds.length < 25; w++) {
        for (let ci = 0; ci < schedule.courses.length && publishedIds.length < 25; ci++) {
          const course: Course = schedule.courses[ci];
          if (!course.hasWeek(w)) {
            continue;
          }
          const slot = slotMap.get(course.startUnit);
          if (!slot || slot.start.indexOf(':') < 0) {
            continue;
          }
          const hm = slot.start.split(':');
          const startDate = new Date(
            baseMonday.getFullYear(),
            baseMonday.getMonth(),
            baseMonday.getDate() + (w - 1) * 7 + (course.weekday - 1),
            parseInt(hm[0], 10),
            parseInt(hm[1], 10),
            0,
            0
          );
          const triggerMs = startDate.getTime() - courseLead * 60000;
          if (triggerMs <= nowMs || triggerMs > horizonMs) {
            continue;
          }
          const detail = course.room ?? '教室待定';
          const rid = await ReminderScheduler.publishCalendarReminder(
            new Date(triggerMs),
            `上课提醒 · ${course.name}`,
            `${courseLead} 分钟后上课 · ${slot.start} · ${detail}`
          );
          if (rid !== null) {
            publishedIds.push(rid);
          }
        }
      }
    }

    if (AppSettings.isExamReminderEnabled() && exams) {
      const examLead = AppSettings.examReminderLeadMinutes();
      for (let i = 0; i < exams.records.length && publishedIds.length < 30; i++) {
        const rec: ExamRecord = exams.records[i];
        const parsed = ExamTimeParser.parseRange(rec.examTime, now);
        if (!parsed) {
          continue;
        }
        const triggerMs = parsed.start.getTime() - examLead * 60000;
        if (triggerMs <= nowMs || triggerMs > horizonMs) {
          continue;
        }
        const detail = rec.seat ? `${rec.place} ${rec.seat}号` : rec.place;
        const rid = await ReminderScheduler.publishCalendarReminder(
          new Date(triggerMs),
          `考试提醒 · ${rec.courseName}`,
          `${examLead} 分钟后考试 · ${rec.examTime} · ${detail}`
        );
        if (rid !== null) {
          publishedIds.push(rid);
        }
      }
    }
    KvStore.setString(REMINDER_STORE, KEY_REMINDER_IDS, JSON.stringify(publishedIds));
  }

  private static async publishCalendarReminder(at: Date, title: string, content: string): Promise<number | null> {
    try {
      const req: reminderAgentManager.ReminderRequestCalendar = {
        reminderType: reminderAgentManager.ReminderType.REMINDER_TYPE_CALENDAR,
        dateTime: {
          year: at.getFullYear(),
          month: at.getMonth() + 1,
          day: at.getDate(),
          hour: at.getHours(),
          minute: at.getMinutes(),
          second: 0
        },
        title: title,
        content: content
      };
      return await reminderAgentManager.publishReminder(req);
    } catch (_e) {
      return null;
    }
  }
}
