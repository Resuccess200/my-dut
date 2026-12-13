import { KvStore } from '../utils/KvStore';

export enum Campus {
  MAIN = 'main',
  PANJIN = 'panjin'
}

export function campusLabel(campus: Campus): string {
  return campus === Campus.PANJIN ? '盘锦校区' : '主校区';
}

export function campusFromId(id: string | null | undefined): Campus {
  return id === Campus.PANJIN ? Campus.PANJIN : Campus.MAIN;
}

export const KEY_STORAGE_CAMPUS = 'idut_campus';
export const KEY_STORAGE_DEBUG = 'idut_debug_mode';
export const KEY_STORAGE_PARTICLES = 'idut_particle_effects';
export const KEY_STORAGE_OPTIMIZED_ICONS = 'idut_optimized_icons';

const PREFS = 'app_settings';
const KEY_CAMPUS = 'campus';
const KEY_COURSE_REMINDER = 'course_reminder';
const KEY_EXAM_REMINDER = 'exam_reminder';
const KEY_COURSE_LEAD_MIN = 'course_reminder_lead_min';
const KEY_EXAM_LEAD_MIN = 'exam_reminder_lead_min';
const KEY_EXAM_CALENDAR_SYNC = 'exam_calendar_sync_enabled';
const KEY_MESSAGE_NOTIFY = 'message_notify';
const KEY_MESSAGE_BACKGROUND = 'message_background';
const KEY_PARTICLE_EFFECTS = 'particle_effects_enabled';
const KEY_OPTIMIZED_ICONS = 'use_optimized_icons';

export class AppSettings {
  static syncToStorage(): void {
    AppStorage.setOrCreate<string>(KEY_STORAGE_CAMPUS, AppSettings.campus());
    AppStorage.setOrCreate<boolean>(KEY_STORAGE_PARTICLES, AppSettings.isParticleEffectsEnabled());
    AppStorage.setOrCreate<boolean>(KEY_STORAGE_OPTIMIZED_ICONS, AppSettings.isOptimizedIconsEnabled());
  }

  static isOptimizedIconsEnabled(): boolean {
    return KvStore.getBool(PREFS, KEY_OPTIMIZED_ICONS, true);
  }

  static setOptimizedIconsEnabled(enabled: boolean): void {
    KvStore.setBool(PREFS, KEY_OPTIMIZED_ICONS, enabled);
    AppStorage.setOrCreate<boolean>(KEY_STORAGE_OPTIMIZED_ICONS, enabled);
  }

  static isParticleEffectsEnabled(): boolean {
    return KvStore.getBool(PREFS, KEY_PARTICLE_EFFECTS, true);
  }

  static setParticleEffectsEnabled(enabled: boolean): void {
    KvStore.setBool(PREFS, KEY_PARTICLE_EFFECTS, enabled);
    AppStorage.setOrCreate<boolean>(KEY_STORAGE_PARTICLES, enabled);
  }

  static campus(): Campus {
    return campusFromId(KvStore.getString(PREFS, KEY_CAMPUS, Campus.MAIN));
  }

  /**
   * 切换校区。主校区与盘锦校区的网络状态缓存按 status_main / status_panjin 分键独立存放，
   * 切换时不再抹掉另一校区的历史缓存，确保主校区 Dr.COM 偶发返回 0 时仍有历史非零值可回退。
   */
  static setCampus(campus: Campus, onChanged?: () => void): void {
    const changed = AppSettings.campus() !== campus;
    KvStore.setString(PREFS, KEY_CAMPUS, campus);
    AppStorage.setOrCreate<string>(KEY_STORAGE_CAMPUS, campus);
    if (changed && onChanged) {
      onChanged();
    }
  }

  static isCourseReminderEnabled(): boolean {
    return KvStore.getBool(PREFS, KEY_COURSE_REMINDER, true);
  }

  static setCourseReminderEnabled(enabled: boolean): void {
    KvStore.setBool(PREFS, KEY_COURSE_REMINDER, enabled);
  }

  static isExamReminderEnabled(): boolean {
    return KvStore.getBool(PREFS, KEY_EXAM_REMINDER, true);
  }

  static setExamReminderEnabled(enabled: boolean): void {
    KvStore.setBool(PREFS, KEY_EXAM_REMINDER, enabled);
  }

  static courseReminderLeadMinutes(): number {
    const v = KvStore.getNumber(PREFS, KEY_COURSE_LEAD_MIN, 15);
    return v >= 1 && v <= 180 ? Math.trunc(v) : 15;
  }

  static setCourseReminderLeadMinutes(minutes: number): void {
    const clamped = Math.max(1, Math.min(180, Math.trunc(minutes)));
    KvStore.setNumber(PREFS, KEY_COURSE_LEAD_MIN, clamped);
  }

  static examReminderLeadMinutes(): number {
    const v = KvStore.getNumber(PREFS, KEY_EXAM_LEAD_MIN, 30);
    return v >= 5 && v <= 1440 ? Math.trunc(v) : 30;
  }

  static setExamReminderLeadMinutes(minutes: number): void {
    const clamped = Math.max(5, Math.min(1440, Math.trunc(minutes)));
    KvStore.setNumber(PREFS, KEY_EXAM_LEAD_MIN, clamped);
  }

  static isExamCalendarSyncEnabled(): boolean {
    return KvStore.getBool(PREFS, KEY_EXAM_CALENDAR_SYNC, false);
  }

  static setExamCalendarSyncEnabled(enabled: boolean): void {
    KvStore.setBool(PREFS, KEY_EXAM_CALENDAR_SYNC, enabled);
  }

  static isMessageNotifyEnabled(): boolean {
    return KvStore.getBool(PREFS, KEY_MESSAGE_NOTIFY, true);
  }

  static setMessageNotifyEnabled(enabled: boolean): void {
    KvStore.setBool(PREFS, KEY_MESSAGE_NOTIFY, enabled);
  }

  static isMessageBackgroundEnabled(): boolean {
    return KvStore.getBool(PREFS, KEY_MESSAGE_BACKGROUND, true);
  }

  static setMessageBackgroundEnabled(enabled: boolean): void {
    KvStore.setBool(PREFS, KEY_MESSAGE_BACKGROUND, enabled);
  }

  static anyReminderEnabled(): boolean {
    return AppSettings.isCourseReminderEnabled() || AppSettings.isExamReminderEnabled();
  }
}
