import { abilityAccessCtrl, bundleManager, common, Permissions } from '@kit.AbilityKit';
import { calendarManager } from '@kit.CalendarKit';
import { BusinessError } from '@kit.BasicServicesKit';
import { ExamData, ExamRecord } from '../data/AcademicModels';
import { AppSettings } from '../data/AppSettings';
import { Diagnostics } from '../data/Diagnostics';
import { KvStore } from '../utils/KvStore';
import { ExamTimeParser } from './ReminderManager';

const CAL_ACCOUNT_NAME = 'com.leoleo66.mydut.academic';
const CAL_DISPLAY_NAME = 'My大工考试日程';
const CAL_STORE = 'calendar_sync_store';
const KEY_LAST_SUMMARY = 'last_summary';
const KEY_LAST_SYNC_AT = 'last_sync_at';

export const KEY_STORAGE_CAL_REV = 'idut_calendar_sync_rev';

const CAL_PERMS: Array<Permissions> = [
  'ohos.permission.READ_CALENDAR',
  'ohos.permission.WRITE_CALENDAR'
];

export class CalendarSyncResult {
  ok: boolean = false;
  permissionDenied: boolean = false;
  examCount: number = 0;
  message: string = '';
}

function pad2(n: number): string {
  return n < 10 ? `0${n}` : `${n}`;
}

function formatSyncTime(ts: number): string {
  const d = new Date(ts);
  return `${d.getMonth() + 1}月${d.getDate()}日 ${pad2(d.getHours())}:${pad2(d.getMinutes())}`;
}

/**
 * 仅将考试安排同步到华为日历专属本地账户（My大工考试日程），不写入普通课程日程，也不影响用户个人日程。
 */
export class CalendarSyncManager {
  private static inflight: Promise<CalendarSyncResult> | null = null;

  private static bumpRev(): void {
    const rev = AppStorage.get<number>(KEY_STORAGE_CAL_REV) ?? 0;
    AppStorage.setOrCreate<number>(KEY_STORAGE_CAL_REV, rev + 1);
  }

  static lastSummary(): string {
    const summary = KvStore.getString(CAL_STORE, KEY_LAST_SUMMARY, '');
    const ts = KvStore.getNumber(CAL_STORE, KEY_LAST_SYNC_AT, 0);
    if (summary.length === 0) {
      return '尚未同步考试到华为日历';
    }
    return ts > 0 ? `${summary}（${formatSyncTime(ts)}）` : summary;
  }

  static async hasPermissions(): Promise<boolean> {
    try {
      const atManager = abilityAccessCtrl.createAtManager();
      const flags = bundleManager.BundleFlag.GET_BUNDLE_INFO_WITH_APPLICATION;
      const info = await bundleManager.getBundleInfoForSelf(flags);
      const tokenId = info.appInfo.accessTokenId;
      for (let i = 0; i < CAL_PERMS.length; i++) {
        const status = atManager.checkAccessTokenSync(tokenId, CAL_PERMS[i]);
        if (status !== abilityAccessCtrl.GrantStatus.PERMISSION_GRANTED) {
          return false;
        }
      }
      return true;
    } catch (_e) {
      return false;
    }
  }

  static async requestPermissions(context: common.UIAbilityContext): Promise<boolean> {
    if (await CalendarSyncManager.hasPermissions()) {
      return true;
    }
    try {
      const atManager = abilityAccessCtrl.createAtManager();
      const res = await atManager.requestPermissionsFromUser(context, CAL_PERMS);
      for (let i = 0; i < res.authResults.length; i++) {
        if (res.authResults[i] !== 0) {
          return false;
        }
      }
      return res.authResults.length === CAL_PERMS.length;
    } catch (e) {
      const err = e as BusinessError;
      Diagnostics.log(`日历权限请求失败: ${err.code ?? ''} ${err.message ?? String(e)}`);
      return false;
    }
  }

  private static async getOrCreateCalendar(ctx: common.Context): Promise<calendarManager.Calendar> {
    const mgr = calendarManager.getCalendarManager(ctx);
    const account: calendarManager.CalendarAccount = {
      name: CAL_ACCOUNT_NAME,
      type: calendarManager.CalendarType.LOCAL,
      displayName: CAL_DISPLAY_NAME
    };
    let cal: calendarManager.Calendar | null = null;
    try {
      cal = await mgr.getCalendar(account);
    } catch (_e) {
      cal = null;
    }
    if (!cal) {
      cal = await mgr.createCalendar(account);
    }
    try {
      const config: calendarManager.CalendarConfig = {
        enableReminder: true,
        color: '#0056A6'
      };
      await cal.setConfig(config);
    } catch (_e) {
      // ignore optional config error
    }
    return cal;
  }

  private static buildExamEvents(exams: ExamData | null, leadMin: number): calendarManager.Event[] {
    const out: calendarManager.Event[] = [];
    if (!exams || exams.records.length === 0) {
      return out;
    }
    const now = new Date();
    const minKeepMs = now.getTime() - 7 * 86400000;
    for (let i = 0; i < exams.records.length; i++) {
      const rec: ExamRecord = exams.records[i];
      const range = ExamTimeParser.parseRange(rec.examTime, now);
      if (!range) {
        continue;
      }
      const startMs = range.start.getTime();
      if (startMs < minKeepMs) {
        continue;
      }
      const endMs = range.end && range.end.getTime() > startMs ? range.end.getTime() : startMs + 2 * 3600000;
      const loc = rec.seat && rec.seat.trim().length > 0 ? `${rec.place} · ${rec.seat}号` : rec.place;
      const descParts: string[] = [`考试时间：${rec.examTime}`, `考场：${loc}`];
      if (rec.type) {
        descParts.push(`类型：${rec.type}`);
      }
      if (rec.status) {
        descParts.push(`状态：${rec.status}`);
      }
      if (rec.remark) {
        descParts.push(`备注：${rec.remark}`);
      }
      const ev: calendarManager.Event = {
        type: calendarManager.EventType.NORMAL,
        title: `考试：${rec.courseName}`,
        location: { location: loc },
        startTime: startMs,
        endTime: endMs,
        reminderTime: [leadMin],
        description: descParts.join('\n'),
        identifier: `mydut_e_${i}_${startMs}`
      };
      out.push(ev);
    }
    return out;
  }

  static async syncIfPermitted(exams: ExamData | null): Promise<CalendarSyncResult> {
    const out = new CalendarSyncResult();
    if (!AppSettings.isExamCalendarSyncEnabled()) {
      out.message = '未开启考试日历同步';
      return out;
    }
    const ctx = KvStore.context();
    if (!ctx) {
      out.message = '应用上下文未就绪';
      return out;
    }
    if (!(await CalendarSyncManager.hasPermissions())) {
      out.permissionDenied = true;
      out.message = '未授予日历权限';
      return out;
    }
    return await CalendarSyncManager.runSync(ctx, exams);
  }

  static async syncWithPrompt(
    context: common.UIAbilityContext,
    exams: ExamData | null
  ): Promise<CalendarSyncResult> {
    const granted = await CalendarSyncManager.requestPermissions(context);
    if (!granted) {
      const out = new CalendarSyncResult();
      out.permissionDenied = true;
      out.message = '未授予华为日历读写权限，请在系统设置中允许';
      return out;
    }
    AppSettings.setExamCalendarSyncEnabled(true);
    return await CalendarSyncManager.runSync(context, exams);
  }

  private static async runSync(ctx: common.Context, exams: ExamData | null): Promise<CalendarSyncResult> {
    if (CalendarSyncManager.inflight !== null) {
      return await CalendarSyncManager.inflight;
    }
    const task = CalendarSyncManager.doSync(ctx, exams);
    CalendarSyncManager.inflight = task;
    try {
      return await task;
    } finally {
      if (CalendarSyncManager.inflight === task) {
        CalendarSyncManager.inflight = null;
      }
    }
  }

  private static async doSync(ctx: common.Context, exams: ExamData | null): Promise<CalendarSyncResult> {
    const res = new CalendarSyncResult();
    try {
      const cal = await CalendarSyncManager.getOrCreateCalendar(ctx);
      const existing = await cal.getEvents();
      const oldIds: number[] = [];
      for (let i = 0; i < existing.length; i++) {
        const id = existing[i].id;
        if (id !== undefined && id > 0) {
          oldIds.push(id);
        }
      }
      if (oldIds.length > 0) {
        await cal.deleteEvents(oldIds);
      }

      const examLead = AppSettings.examReminderLeadMinutes();
      const examEvents = CalendarSyncManager.buildExamEvents(exams, examLead);
      const BATCH = 40;
      for (let i = 0; i < examEvents.length; i += BATCH) {
        const chunk = examEvents.slice(i, i + BATCH);
        await cal.addEvents(chunk);
      }

      res.ok = true;
      res.examCount = examEvents.length;
      res.message = examEvents.length > 0
        ? `已同步 ${examEvents.length} 场考试到华为日历（考前 ${examLead} 分钟提醒）`
        : '当前暂无近期考试可同步到日历';
      KvStore.setString(CAL_STORE, KEY_LAST_SUMMARY,
        examEvents.length > 0 ? `已同步 ${examEvents.length} 场考试` : '暂无近期考试');
      KvStore.setNumber(CAL_STORE, KEY_LAST_SYNC_AT, Date.now());
      CalendarSyncManager.bumpRev();
      Diagnostics.log(`华为日历考试同步成功: ${examEvents.length}场 lead=${examLead}m`);
      return res;
    } catch (e) {
      const err = e as BusinessError;
      res.ok = false;
      res.message = `华为日历同步失败：${err.message ?? String(e)}${err.code ? ` (${err.code})` : ''}`;
      Diagnostics.log(res.message);
      return res;
    }
  }
}
