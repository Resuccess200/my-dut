import { ExamData, ExamRecord } from '../data/AcademicModels';
import { AppearanceStore, KEY_STORAGE_APPEARANCE_REV, KEY_STORAGE_IS_DARK, ThemePalette } from '../data/Appearance';
import { Campus, campusFromId, KEY_STORAGE_CAMPUS } from '../data/AppSettings';
import { AuthManager, KEY_STORAGE_LOGGED_IN, KEY_STORAGE_REFRESH, LoginBus } from '../data/AuthManager';
import { CardRepository, KEY_STORAGE_CARD_REV } from '../data/CardRepository';
import { ExamCache } from '../data/ExamCache';
import { HomeShortcutStore, KEY_STORAGE_SHORTCUTS_REV } from '../data/HomeShortcutStore';
import { CampusModule, ModuleCatalog } from '../data/ModuleCatalog';
import { KEY_STORAGE_NETWORK_REV, NetworkRepository, NetworkStatus } from '../data/NetworkRepository';
import { KEY_STORAGE_OFFICIAL_REV, OfficialServiceStore } from '../data/OfficialServiceStore';
import { Course, ScheduleData, ScheduleRepository, TimeSlot } from '../data/ScheduleRepository';
import { SessionRefresher } from '../data/SessionRefresher';
import { KEY_STORAGE_UPDATE_REV, UpdateManager } from '../data/UpdateManager';
import { CalendarSyncManager } from '../notification/CalendarSyncManager';
import { ExamTimeParser, ReminderScheduler } from '../notification/ReminderManager';
import { WidgetUpdater } from '../widget/WidgetUpdater';
import { KEY_STORAGE_STATUS_BAR, RouterBus } from '../utils/RouterBus';
import { AcademicHiddenWeb, CardBalanceHiddenWeb, NetworkHiddenWeb, PanjinSsoHiddenWeb } from '../web/HiddenWebHost';
import { AmbientParticleLayer, OfficialBadgeIcon } from './CommonViews';

interface AgendaSummary {
  badge: string;
  title: string;
  subtitle: string;
  emphasize: boolean;
  isExam: boolean;
  hasActive: boolean;
}

const WEEKDAYS_ZH = ['星期日', '星期一', '星期二', '星期三', '星期四', '星期五', '星期六'];

function todayHeaderText(): string {
  const d = new Date();
  return `${d.getMonth() + 1}月${d.getDate()}日  ${WEEKDAYS_ZH[d.getDay()]}`;
}

function parseHmToday(hm: string, now: Date): number | null {
  const parts = hm.split(':');
  if (parts.length < 2) {
    return null;
  }
  const h = parseInt(parts[0], 10);
  const m = parseInt(parts[1], 10);
  if (Number.isNaN(h) || Number.isNaN(m)) {
    return null;
  }
  return new Date(now.getFullYear(), now.getMonth(), now.getDate(), h, m, 0, 0).getTime();
}

function computeAgenda(schedule: ScheduleData | null, exam: ExamData | null, loggedIn: boolean, hint: string): AgendaSummary {
  if (!loggedIn) {
    return { badge: '今日日程', title: '未登录', subtitle: '登录后查看今天课程', emphasize: false, isExam: false, hasActive: false };
  }
  const now = new Date();
  const nowMs = now.getTime();
  const todayStart = new Date(now.getFullYear(), now.getMonth(), now.getDate()).getTime();
  const todayEnd = todayStart + 86400000;

  let runningExam: ExamRecord | null = null;
  let nextExam: ExamRecord | null = null;
  let nextExamMs = Number.MAX_SAFE_INTEGER;
  if (exam) {
    for (let i = 0; i < exam.records.length; i++) {
      const rec = exam.records[i];
      const range = ExamTimeParser.parseRange(rec.examTime, now);
      if (!range) {
        continue;
      }
      const sMs = range.start.getTime();
      const eMs = range.end ? range.end.getTime() : sMs + 7200000;
      if (nowMs >= sMs && nowMs <= eMs) {
        runningExam = rec;
        break;
      }
      if (sMs >= nowMs && sMs < todayEnd && sMs < nextExamMs) {
        nextExamMs = sMs;
        nextExam = rec;
      }
    }
  }
  if (runningExam) {
    return {
      badge: '考试进行中',
      title: runningExam.courseName,
      subtitle: runningExam.seat ? `${runningExam.place} · ${runningExam.seat}号` : runningExam.place,
      emphasize: true,
      isExam: true,
      hasActive: true
    };
  }

  let runningCourse: Course | null = null;
  let runningCourseTime = '';
  let nextCourse: Course | null = null;
  let nextCourseTime = '';
  let nextCourseMs = Number.MAX_SAFE_INTEGER;
  if (schedule) {
    const jsDow = now.getDay();
    const weekday = jsDow === 0 ? 7 : jsDow;
    const week = schedule.currentWeek ?? 1;
    const slotMap: Map<number, TimeSlot> = new Map<number, TimeSlot>();
    for (let i = 0; i < schedule.timeSlots.length; i++) {
      slotMap.set(schedule.timeSlots[i].indexNo, schedule.timeSlots[i]);
    }
    for (let i = 0; i < schedule.courses.length; i++) {
      const c = schedule.courses[i];
      if (c.weekday !== weekday || !c.hasWeek(week)) {
        continue;
      }
      const sSlot = slotMap.get(c.startUnit);
      const eSlot = slotMap.get(c.endUnit);
      const sMs = sSlot ? parseHmToday(sSlot.start, now) : null;
      const eMs = eSlot ? parseHmToday(eSlot.end, now) : (sMs !== null ? sMs + 5400000 : null);
      const label = `${sSlot ? sSlot.start : `第${c.startUnit}节`}${c.room ? ` · ${c.room}` : ''}`;
      if (sMs !== null && eMs !== null && nowMs >= sMs && nowMs <= eMs) {
        runningCourse = c;
        runningCourseTime = label;
        break;
      }
      if (sMs !== null && sMs > nowMs && sMs < nextCourseMs) {
        nextCourseMs = sMs;
        nextCourse = c;
        nextCourseTime = label;
      }
    }
  }
  if (runningCourse) {
    return { badge: '正在上课', title: runningCourse.name, subtitle: runningCourseTime, emphasize: true, isExam: false, hasActive: true };
  }
  if (nextExam) {
    return {
      badge: '今日考试',
      title: nextExam.courseName,
      subtitle: `${nextExam.examTime} · ${nextExam.place}`,
      emphasize: true,
      isExam: true,
      hasActive: true
    };
  }
  if (nextCourse) {
    return { badge: '下一节课', title: nextCourse.name, subtitle: nextCourseTime, emphasize: false, isExam: false, hasActive: true };
  }
  if (schedule) {
    return {
      badge: schedule.currentWeek ? `第 ${schedule.currentWeek} 周` : '今日日程',
      title: '今天没课了',
      subtitle: '点一下查看完整课表',
      emphasize: false,
      isExam: false,
      hasActive: false
    };
  }
  return { badge: '今日日程', title: hint, subtitle: '点一下查看完整课表', emphasize: false, isExam: false, hasActive: false };
}

@Component
export struct HomeTab {
  @StorageProp(KEY_STORAGE_LOGGED_IN) @Watch('onAuthOrRefresh') loggedIn: boolean = false;
  @StorageProp(KEY_STORAGE_REFRESH) @Watch('onAuthOrRefresh') refreshKey: number = 0;
  @StorageProp(KEY_STORAGE_CAMPUS) @Watch('onCampusChanged') campusId: string = Campus.MAIN;
  @StorageProp(KEY_STORAGE_NETWORK_REV) @Watch('onNetworkCacheChanged') networkRev: number = 0;
  @StorageProp(KEY_STORAGE_CARD_REV) @Watch('onCardCacheChanged') cardRev: number = 0;
  @StorageProp(KEY_STORAGE_SHORTCUTS_REV) shortcutRev: number = 0;
  @StorageProp(KEY_STORAGE_OFFICIAL_REV) officialRev: number = 0;
  @StorageProp(KEY_STORAGE_UPDATE_REV) updateRev: number = 0;
  @StorageProp(KEY_STORAGE_APPEARANCE_REV) appearanceRev: number = 0;
  @StorageProp(KEY_STORAGE_IS_DARK) sysDark: boolean = false;
  @StorageProp(KEY_STORAGE_STATUS_BAR) statusBarVp: number = 36;

  @State schedule: ScheduleData | null = null;
  @State scheduleHint: string = '正在读取课表…';
  @State examData: ExamData | null = null;
  @State balance: string | null = null;
  @State balanceHint: string = '正在同步余额…';
  @State networkStatus: NetworkStatus | null = null;
  @State networkHint: string = '正在读取流量…';
  @State needWebBalance: boolean = false;
  @State needMainNetWeb: boolean = false;
  @State panjinSsoSeq: number = 0;
  @State panjinRetriedForce: boolean = false;
  @State needExamWeb: boolean = false;
  @State bannerExpanded: boolean = false;
  @State shortcutEditMode: boolean = false;
  @State pullRefreshing: boolean = false;
  @State showShortcutEditor: boolean = false;
  @State editingIds: string[] = [];

  private netGen: number = 0;
  private acadGen: number = 0;

  private pal(): ThemePalette {
    const _a = this.appearanceRev;
    const _d = this.sysDark;
    return AppearanceStore.palette();
  }

  private campus(): Campus {
    return campusFromId(this.campusId);
  }

  private allModules(): CampusModule[] {
    const _r = this.officialRev;
    return ModuleCatalog.modules.concat(OfficialServiceStore.load());
  }

  private shortcuts(): CampusModule[] {
    const _r = this.shortcutRev;
    const all = this.allModules();
    const ids = HomeShortcutStore.load();
    const out: CampusModule[] = [];
    for (let i = 0; i < ids.length; i++) {
      for (let j = 0; j < all.length; j++) {
        if (all[j].id === ids[i]) {
          out.push(all[j]);
          break;
        }
      }
    }
    return out;
  }

  aboutToAppear(): void {
    this.syncAcademicAndCard();
    this.syncNetwork();
  }

  onAuthOrRefresh(): void {
    this.syncAcademicAndCard();
    this.syncNetwork();
  }

  onCampusChanged(): void {
    this.syncNetwork();
  }

  onCardCacheChanged(): void {
    const cached = CardRepository.cached();
    if (cached && cached.balance.length > 0) {
      this.balance = cached.balance;
      this.balanceHint = '已同步';
    }
  }

  onNetworkCacheChanged(): void {
    const cached = NetworkRepository.cached(this.campus());
    if (cached) {
      this.netGen += 1;
      this.needMainNetWeb = false;
      this.panjinSsoSeq = 0;
      this.networkStatus = cached;
      this.networkHint = cached.source === 'cache' ? '上次同步' : '';
    } else {
      this.networkStatus = null;
      this.networkHint = this.campus() === Campus.PANJIN && !this.loggedIn ? '登录后查看' : '点一下查看详情';
    }
  }

  private syncAcademicAndCard(): void {
    this.acadGen += 1;
    const gen = this.acadGen;
    this.needWebBalance = false;
    this.needExamWeb = false;
    if (!this.loggedIn) {
      this.schedule = null;
      this.scheduleHint = '登录后查看今天课程';
      this.examData = null;
      this.balance = null;
      this.balanceHint = '登录后查看';
      return;
    }
    const cachedSched = ScheduleRepository.cached();
    this.schedule = cachedSched;
    this.scheduleHint = cachedSched ? '上次同步 · 正在刷新' : '正在读取课表…';
    this.examData = ExamCache.load();
    const cachedCard = CardRepository.cached();
    this.balance = cachedCard ? cachedCard.balance : null;
    this.balanceHint = cachedCard ? '上次同步' : '正在同步余额…';

    this.runScheduleAndCardAsync(gen).catch(() => {});
  }

  private async runScheduleAndCardAsync(gen: number): Promise<void> {
    await SessionRefresher.ensure(false);
    if (gen !== this.acadGen) {
      return;
    }
    let schedRes = await ScheduleRepository.load();
    if (gen !== this.acadGen) {
      return;
    }
    if (schedRes.kind === 'need_login') {
      const renewed = await SessionRefresher.ensure(true);
      if (renewed && gen === this.acadGen) {
        schedRes = await ScheduleRepository.load();
      }
    }
    if (gen === this.acadGen) {
      if (schedRes.kind === 'ok' && schedRes.schedule) {
        const merged = ScheduleRepository.cache(schedRes.schedule);
        ReminderScheduler.recordScheduleSaved();
        this.schedule = merged;
        ReminderScheduler.reschedule(merged, this.examData).catch(() => {});
        WidgetUpdater.updateSchedule();
      } else if (!this.schedule) {
        this.scheduleHint = schedRes.kind === 'need_login' ? '需要重新登录' : '暂未读到课表';
      }
    }

    const cardRes = await CardRepository.load();
    if (gen !== this.acadGen) {
      return;
    }
    if (cardRes.kind === 'ok' && cardRes.info) {
      this.balance = cardRes.info.balance;
      this.balanceHint = '已同步';
    } else {
      this.needWebBalance = true;
    }
    if (!this.examData) {
      this.needExamWeb = true;
    }
  }

  private syncNetwork(): void {
    this.netGen += 1;
    const gen = this.netGen;
    const activeCampus = this.campus();
    this.needMainNetWeb = false;
    this.panjinSsoSeq = 0;
    this.panjinRetriedForce = false;

    const cached = NetworkRepository.cached(activeCampus);
    this.networkStatus = cached;
    if (cached) {
      this.networkHint = '上次同步';
    } else if (activeCampus === Campus.PANJIN && !this.loggedIn) {
      this.networkHint = '登录后查看';
    } else if (activeCampus === Campus.PANJIN) {
      this.networkHint = '正在同步盘锦校园网…';
    } else {
      this.networkHint = '正在读取流量…';
    }

    if (activeCampus === Campus.PANJIN) {
      this.runPanjinDirect(gen).catch(() => {});
    } else {
      this.runMainDirect(gen).catch(() => {});
    }
  }

  private async runMainDirect(gen: number): Promise<void> {
    const res = await NetworkRepository.loadMain();
    if (gen !== this.netGen) {
      return;
    }
    if (res.kind === 'ok' && res.status) {
      const stable = NetworkRepository.stabilize(res.status);
      NetworkRepository.cache(stable);
      this.networkStatus = stable;
      this.networkHint = stable === res.status ? '' : '上次同步';
    } else {
      if (!this.networkStatus) {
        this.networkHint = '正在从网页同步流量…';
      }
      this.needMainNetWeb = true;
    }
  }

  private async runPanjinDirect(gen: number): Promise<void> {
    const res = await NetworkRepository.loadPanjin();
    if (gen !== this.netGen) {
      return;
    }
    if (res.kind === 'ok' && res.status) {
      NetworkRepository.cache(res.status);
      this.networkStatus = res.status;
      this.networkHint = '';
    } else if (res.kind === 'need_login') {
      if (!this.loggedIn) {
        this.networkHint = this.networkStatus ? '上次同步 · 登录已过期' : '登录后查看';
        return;
      }
      await SessionRefresher.ensure(false);
      if (gen === this.netGen) {
        this.panjinSsoSeq = gen * 10 + 1;
      }
    } else {
      this.networkHint = this.networkStatus ? '上次同步 · 刷新失败' : '流量数据没读到';
    }
  }

  private async handlePanjinAuthenticated(gen: number, overviewJson: string): Promise<void> {
    this.panjinSsoSeq = 0;
    if (gen !== this.netGen) {
      return;
    }
    const refreshed = await NetworkRepository.loadPanjin();
    if (gen !== this.netGen) {
      return;
    }
    const status = refreshed.kind === 'ok' && refreshed.status
      ? refreshed.status
      : NetworkRepository.parsePanjinOverviewJson(overviewJson);
    if (status) {
      NetworkRepository.cache(status);
      this.networkStatus = status;
      this.networkHint = '';
    } else {
      this.networkHint = this.networkStatus ? '上次同步 · 刷新失败' : '流量数据没读到';
    }
  }

  private async handlePanjinNeedLogin(gen: number): Promise<void> {
    this.panjinSsoSeq = 0;
    if (gen !== this.netGen) {
      return;
    }
    if (!this.panjinRetriedForce) {
      this.panjinRetriedForce = true;
      const renewed = await SessionRefresher.ensure(true);
      if (renewed && gen === this.netGen) {
        this.panjinSsoSeq = gen * 10 + 2;
        return;
      }
    }
    this.networkHint = this.networkStatus ? '上次同步 · 登录已过期' : (this.loggedIn ? '点一下重新登录同步' : '登录后查看');
  }

  private moveEditing(index: number, delta: number): void {
    const target = index + delta;
    if (target < 0 || target >= this.editingIds.length) {
      return;
    }
    const next = this.editingIds.slice();
    const tmp = next[index];
    next[index] = next[target];
    next[target] = tmp;
    this.editingIds = next;
  }

  @Builder
  private buildUpdateBanner() {
    if (this.updateRev >= 0 && UpdateManager.bannerInfo !== null) {
      Column({ space: 8 }) {
        Row({ space: 8 }) {
          Text(`新版本 ${UpdateManager.bannerInfo.version}`)
            .fontSize(14)
            .fontWeight(600)
            .fontColor(this.pal().onPrimaryContainer)
            .layoutWeight(1)
          Text(this.bannerExpanded ? '收起' : '日志')
            .fontSize(12)
            .fontColor(this.pal().primary)
            .onClick(() => {
              this.bannerExpanded = !this.bannerExpanded;
            })
          Text('查看')
            .fontSize(12)
            .fontWeight(FontWeight.Medium)
            .fontColor(this.pal().onPrimary)
            .backgroundColor(this.pal().primary)
            .borderRadius(12)
            .padding({ left: 10, right: 10, top: 4, bottom: 4 })
            .onClick(() => UpdateManager.openReleasePage(UpdateManager.bannerInfo?.releaseUrl))
        }
        .width('100%')
        if (this.bannerExpanded) {
          Text(UpdateManager.bannerInfo.releaseNotes)
            .fontSize(12)
            .lineHeight(18)
            .fontColor(this.pal().onPrimaryContainer)
            .maxLines(8)
        }
      }
      .width('100%')
      .padding(14)
      .borderRadius(18)
      .backgroundColor(this.pal().primaryContainer)
    }
  }

  @Builder
  private buildShortcutEditor() {
    Stack({ alignContent: Alignment.Bottom }) {
      Column()
        .width('100%')
        .height('100%')
        .backgroundColor('#66000000')
        .onClick(() => {
          this.showShortcutEditor = false;
        })
      Column({ space: 12 }) {
        Row() {
          Text('编辑常用服务')
            .fontSize(17)
            .fontWeight(600)
            .fontColor(this.pal().onSurface)
            .layoutWeight(1)
          Text('恢复默认')
            .fontSize(13)
            .fontColor(this.pal().primary)
            .padding({ left: 8, right: 8 })
            .onClick(() => {
              this.editingIds = HomeShortcutStore.defaultIds();
            })
          Button('保存')
            .height(34)
            .fontSize(13)
            .backgroundColor(this.pal().primary)
            .fontColor(this.pal().onPrimary)
            .onClick(() => {
              HomeShortcutStore.save(this.editingIds);
              this.showShortcutEditor = false;
              RouterBus.toast('已更新常用服务');
            })
        }
        .width('100%')

        Scroll() {
          Column({ space: 8 }) {
            Text('已固定')
              .fontSize(12)
              .fontColor(this.pal().onSurfaceVariant)
              .width('100%')
            ForEach(this.editingIds, (id: string, idx: number) => {
              Row({ space: 8 }) {
                if (this.findModule(id) !== null) {
                  OfficialBadgeIcon({
                    serviceName: this.findModule(id)!.name,
                    isOfficial: this.findModule(id)!.isOfficial,
                    iconUrl: this.findModule(id)!.iconUrl,
                    glyph: this.findModule(id)!.iconGlyph,
                    bgColor: this.pal().primaryContainer,
                    fgColor: this.pal().onPrimaryContainer,
                    boxSize: 30
                  })
                }
                Text(this.findModuleName(id))
                  .fontSize(14)
                  .fontColor(this.pal().onSurface)
                  .layoutWeight(1)
                Text('↑')
                  .fontSize(15)
                  .fontColor(idx > 0 ? this.pal().primary : this.pal().onSurfaceVariant)
                  .padding(6)
                  .onClick(() => this.moveEditing(idx, -1))
                Text('↓')
                  .fontSize(15)
                  .fontColor(idx < this.editingIds.length - 1 ? this.pal().primary : this.pal().onSurfaceVariant)
                  .padding(6)
                  .onClick(() => this.moveEditing(idx, 1))
                Text('移除')
                  .fontSize(12)
                  .fontColor(this.pal().error)
                  .padding(6)
                  .onClick(() => {
                    this.editingIds = this.editingIds.filter((x: string) => x !== id);
                  })
              }
              .width('100%')
              .padding({ left: 12, right: 8, top: 8, bottom: 8 })
              .borderRadius(12)
              .backgroundColor(this.pal().surfaceCardSoft)
            }, (id: string) => id)

            Text('可添加')
              .fontSize(12)
              .fontColor(this.pal().onSurfaceVariant)
              .width('100%')
              .margin({ top: 8 })
            ForEach(this.allModules().filter((m: CampusModule) => this.editingIds.indexOf(m.id) < 0), (mod: CampusModule) => {
              Row({ space: 8 }) {
                OfficialBadgeIcon({
                  serviceName: mod.name,
                  isOfficial: mod.isOfficial,
                  iconUrl: mod.iconUrl,
                  glyph: mod.iconGlyph,
                  bgColor: this.pal().primaryContainer,
                  fgColor: this.pal().onPrimaryContainer,
                  boxSize: 30
                })
                Text(mod.name)
                  .fontSize(14)
                  .fontColor(this.pal().onSurface)
                  .layoutWeight(1)
                Text('+ 添加')
                  .fontSize(13)
                  .fontColor(this.pal().primary)
                  .padding(6)
                  .onClick(() => {
                    const next = this.editingIds.slice();
                    next.push(mod.id);
                    this.editingIds = next;
                  })
              }
              .width('100%')
              .padding({ left: 12, right: 8, top: 8, bottom: 8 })
              .borderRadius(12)
              .backgroundColor(this.pal().surfaceCardSoft)
            }, (m: CampusModule) => `${m.origin}_${m.id}`)
          }
          .width('100%')
        }
        .constraintSize({ maxHeight: 420 })
      }
      .width('100%')
      .padding(20)
      .borderRadius({ topLeft: 24, topRight: 24 })
      .backgroundColor(this.pal().background)
    }
    .width('100%')
    .height('100%')
  }

  private findModule(id: string): CampusModule | null {
    const all = this.allModules();
    for (let i = 0; i < all.length; i++) {
      if (all[i].id === id) {
        return all[i];
      }
    }
    return null;
  }

  private findModuleName(id: string): string {
    const mod = this.findModule(id);
    return mod ? mod.name : id;
  }

  private agenda(): AgendaSummary {
    return computeAgenda(this.schedule, this.examData, this.loggedIn, this.scheduleHint);
  }

  private timeGreetingPrefix(): string {
    const h = new Date().getHours();
    if (h < 6) {
      return '夜深了';
    }
    if (h < 11) {
      return '早上好';
    }
    if (h < 14) {
      return '中午好';
    }
    if (h < 18) {
      return '下午好';
    }
    return '晚上好';
  }

  private greeting(): string {
    if (this.loggedIn) {
      const name = AuthManager.displayName();
      if (name) {
        return `${this.timeGreetingPrefix()}，${name}`;
      }
    }
    return 'My大工';
  }

  private semesterWeekText(): string {
    if (this.schedule && this.schedule.currentWeek !== null && this.schedule.currentWeek > 0) {
      return `第 ${this.schedule.currentWeek} 周 · ${todayHeaderText()}`;
    }
    return todayHeaderText();
  }

  private reorderShortcut(fromIdx: number, toIdx: number): void {
    const list = this.shortcuts();
    if (fromIdx < 0 || toIdx < 0 || fromIdx >= list.length || toIdx >= list.length || fromIdx === toIdx) {
      return;
    }
    const ids = list.map((m: CampusModule) => m.id);
    const moved = ids.splice(fromIdx, 1)[0];
    ids.splice(toIdx, 0, moved);
    HomeShortcutStore.save(ids);
  }

  private shortcutGridHeight(count: number): number {
    if (count <= 0) {
      return 0;
    }
    const rows = Math.ceil(count / 4);
    return rows * 92 + Math.max(0, rows - 1) * 10;
  }

  @Builder
  private dragShortcutGhost(mod: CampusModule) {
    Column({ space: 6 }) {
      OfficialBadgeIcon({
        serviceName: mod.name,
        isOfficial: mod.isOfficial,
        iconUrl: mod.iconUrl,
        glyph: mod.iconGlyph,
        bgColor: this.pal().primaryContainer,
        fgColor: this.pal().onPrimaryContainer,
        boxSize: 48
      })
      Text(mod.name)
        .fontSize(12)
        .fontWeight(600)
        .fontColor(this.pal().onSurface)
        .maxLines(1)
    }
    .width(82)
    .height(92)
    .padding({ top: 10, bottom: 10, left: 4, right: 4 })
    .borderRadius(16)
    .backgroundColor(this.pal().surfaceCard)
    .shadow({ radius: 14, color: '#33000000', offsetY: 6 })
    .justifyContent(FlexAlign.Center)
    .alignItems(HorizontalAlign.Center)
  }

  @Builder
  private heroParticleOverlay() {
    AmbientParticleLayer({
      mode: 'hero',
      accentColor: this.pal().primary,
      darkBg: this.pal().dark
    })
  }

  private semesterProgressPct(): number {
    if (!this.schedule || this.schedule.currentWeek === null || this.schedule.currentWeek <= 0) {
      return 0;
    }
    const maxW = Math.max(this.schedule.maxWeek(), this.schedule.currentWeek, 1);
    return Math.min(100, Math.round((this.schedule.currentWeek * 100) / maxW));
  }

  build() {
    Stack() {
      Refresh({ refreshing: $$this.pullRefreshing }) {
        Scroll() {
          Column({ space: 14 }) {
          // 顶部轻栏：左侧日期周次，右侧刷新按钮
          Row({ space: 8 }) {
            Text(this.semesterWeekText())
              .fontSize(13)
              .fontWeight(FontWeight.Medium)
              .fontColor(this.pal().onSurfaceVariant)
              .layoutWeight(1)
              .maxLines(1)
              .textOverflow({ overflow: TextOverflow.Ellipsis })

            Stack({ alignContent: Alignment.Center }) {
              SymbolGlyph($r('sys.symbol.arrow_clockwise'))
                .fontSize(19)
                .fontColor([this.pal().onSurface])
            }
            .width(38)
            .height(38)
            .borderRadius(19)
            .backgroundColor(this.pal().surfaceCardSoft)
            .onClick(() => {
              LoginBus.bumpRefreshKey();
            })
          }
          .width('100%')
          .alignItems(VerticalAlign.Center)

          this.buildUpdateBanner()

          // 顶部问候与学期进度头卡（融合鸿蒙原生粒子流光）
          Column({ space: 10 }) {
            Row({ space: 8 }) {
              Text(this.greeting())
                .fontSize(26)
                .fontWeight(FontWeight.Bold)
                .fontColor(this.pal().onSurface)
                .maxLines(1)
                .textOverflow({ overflow: TextOverflow.Ellipsis })
                .layoutWeight(1)

              Text(this.campus() === Campus.PANJIN ? '盘锦校区' : '主校区')
                .fontSize(11)
                .fontWeight(FontWeight.Medium)
                .fontColor(this.pal().onPrimaryContainer)
                .padding({ left: 9, right: 9, top: 4, bottom: 4 })
                .borderRadius(11)
                .backgroundColor(this.pal().primaryContainer)
            }
            .width('100%')
            .alignItems(VerticalAlign.Center)

            if (this.schedule && this.schedule.currentWeek !== null && this.schedule.currentWeek > 0) {
              Row({ space: 10 }) {
                Progress({ value: this.semesterProgressPct(), total: 100, type: ProgressType.Linear })
                  .layoutWeight(1)
                  .height(5)
                  .color(this.pal().primary)
                  .backgroundColor(this.pal().surfaceCardSoft)
                Text(`第 ${this.schedule.currentWeek} / ${this.schedule.maxWeek()} 周`)
                  .fontSize(12)
                  .fontWeight(FontWeight.Medium)
                  .fontColor(this.pal().onSurfaceVariant)
              }
              .width('100%')
              .alignItems(VerticalAlign.Center)
            } else {
              Text(this.loggedIn ? '大连理工大学校园助手' : '登录统一身份认证，同步课表与玉兰卡')
                .fontSize(12)
                .fontColor(this.pal().onSurfaceVariant)
            }
          }
          .width('100%')
          .padding({ left: 18, right: 18, top: 18, bottom: 18 })
          .margin({ top: 10, bottom: 4 })
          .borderRadius(22)
          .clip(true)
          .backgroundColor(this.pal().surfaceCard)
          .border({ width: 0.8, color: this.pal().outline })
          .overlay(this.heroParticleOverlay())
          .alignItems(HorizontalAlign.Start)

          // 顶部双卡：今日日程 + 玉兰卡余额（无课时自动紧凑排版）
          Row({ space: 12 }) {
            Column({ space: 6 }) {
              Row({ space: 6 }) {
                SymbolGlyph(this.agenda().isExam ? $r('sys.symbol.calendar_badge_clock') : $r('sys.symbol.calendar'))
                  .fontSize(16)
                  .fontColor([this.agenda().emphasize ? this.pal().onPrimaryContainer : this.pal().primary])
                Text(this.agenda().badge)
                  .fontSize(12)
                  .fontWeight(FontWeight.Medium)
                  .fontColor(this.agenda().emphasize ? this.pal().onPrimaryContainer : this.pal().primary)
                  .maxLines(1)
              }
              .alignItems(VerticalAlign.Center)

              Text(this.agenda().title)
                .fontSize(17)
                .fontWeight(FontWeight.Bold)
                .fontColor(this.agenda().emphasize ? this.pal().onPrimaryContainer : this.pal().onSurface)
                .maxLines(2)
                .textOverflow({ overflow: TextOverflow.Ellipsis })
                .margin({ top: 2 })
              Text(this.agenda().subtitle)
                .fontSize(12)
                .fontColor(this.agenda().emphasize ? this.pal().onPrimaryContainer : this.pal().onSurfaceVariant)
                .maxLines(2)
                .textOverflow({ overflow: TextOverflow.Ellipsis })
            }
            .layoutWeight(1.25)
            .constraintSize({ minHeight: this.agenda().hasActive ? 124 : 100 })
            .padding(14)
            .borderRadius(20)
            .alignItems(HorizontalAlign.Start)
            .justifyContent(FlexAlign.SpaceBetween)
            .backgroundColor(this.agenda().emphasize ? this.pal().primaryContainer : this.pal().surfaceCard)
            .onClick(() => {
              if (!this.loggedIn) {
                RouterBus.openLogin();
              } else {
                RouterBus.push(this.agenda().isExam ? 'Exam' : 'Schedule');
              }
            })

            Column({ space: 6 }) {
              Row({ space: 6 }) {
                SymbolGlyph($r('sys.symbol.creditcard'))
                  .fontSize(16)
                  .fontColor([this.pal().primary])
                Text('玉兰卡')
                  .fontSize(12)
                  .fontColor(this.pal().onSurfaceVariant)
              }
              .alignItems(VerticalAlign.Center)

              Text(this.balance !== null ? CardRepository.formatMoney(this.balance) : '—')
                .fontSize(22)
                .fontWeight(FontWeight.Bold)
                .fontColor(this.pal().onSurface)
                .maxLines(1)
                .margin({ top: 2 })
              Text(this.balanceHint)
                .fontSize(11)
                .fontColor(this.pal().onSurfaceVariant)
                .maxLines(1)
            }
            .layoutWeight(0.9)
            .constraintSize({ minHeight: this.agenda().hasActive ? 124 : 100 })
            .padding(14)
            .borderRadius(20)
            .alignItems(HorizontalAlign.Start)
            .justifyContent(FlexAlign.SpaceBetween)
            .backgroundColor(this.pal().surfaceCard)
            .onClick(() => RouterBus.push('Card'))
          }
          .width('100%')
          .alignItems(VerticalAlign.Top)

          // 校园网流量与余额卡片（支持主校区 + 盘锦校区）
          Row({ space: 12 }) {
            Stack({ alignContent: Alignment.Center }) {
              SymbolGlyph($r('sys.symbol.wifi'))
                .fontSize(20)
                .fontColor([this.pal().primary])
            }
            .width(40)
            .height(40)
            .borderRadius(20)
            .backgroundColor(this.pal().primaryContainer)
            Column({ space: 3 }) {
              Text(this.campus() === Campus.PANJIN ? '校园网流量 · 盘锦' : '校园网流量')
                .fontSize(12)
                .fontColor(this.pal().onSurfaceVariant)
              Text(this.networkStatus !== null
                ? (this.networkStatus.totalBytes > 0
                  ? `剩余 ${NetworkRepository.formatBytes(this.networkStatus.remainingBytes(), 'GB')}`
                  : `已用 ${NetworkRepository.formatBytes(this.networkStatus.usedBytes, 'GB')}`)
                : this.networkHint)
                .fontSize(16)
                .fontWeight(FontWeight.Bold)
                .fontColor(this.pal().onSurface)
                .maxLines(1)
              Text(this.networkStatus !== null
                ? (this.networkStatus.totalBytes > 0
                  ? `已用 ${NetworkRepository.formatBytes(this.networkStatus.usedBytes, 'GB')} · 网费 ${this.networkStatus.feeDisplayText()}`
                  : `网费 ${this.networkStatus.feeDisplayText()}`)
                : (this.campus() === Campus.PANJIN && !this.loggedIn ? '登录后自动通过统一认证同步' : '点一下查看详情'))
                .fontSize(12)
                .fontColor(this.pal().onSurfaceVariant)
                .maxLines(1)
            }
            .alignItems(HorizontalAlign.Start)
            .layoutWeight(1)
            SymbolGlyph($r('sys.symbol.chevron_right'))
              .fontSize(16)
              .fontColor([this.pal().onSurfaceVariant])
          }
          .width('100%')
          .padding({ left: 16, right: 16, top: 14, bottom: 14 })
          .borderRadius(20)
          .backgroundColor(this.pal().surfaceCard)
          .onClick(() => RouterBus.push('Network'))

          if (!this.loggedIn) {
            Column({ space: 8 }) {
              Text('先登录，再查数据')
                .fontSize(16)
                .fontWeight(600)
                .fontColor(this.pal().onPrimaryContainer)
              Text('使用学号和统一身份认证密码，登录一次，课表、成绩、玉兰卡与盘锦校园网都会自动放行。')
                .fontSize(12)
                .lineHeight(18)
                .fontColor(this.pal().onPrimaryContainer)
              Button('去登录')
                .height(38)
                .fontSize(14)
                .backgroundColor(this.pal().primary)
                .fontColor(this.pal().onPrimary)
                .margin({ top: 4 })
                .onClick(() => RouterBus.openLogin())
            }
            .width('100%')
            .padding(18)
            .borderRadius(22)
            .alignItems(HorizontalAlign.Start)
            .backgroundColor(this.pal().primaryContainer)
          }

          Row({ space: 10 }) {
            Text('常用服务')
              .fontSize(16)
              .fontWeight(600)
              .fontColor(this.pal().onSurface)
              .layoutWeight(1)
            if (this.shortcutEditMode) {
              Text('+ 添加')
                .fontSize(13)
                .fontColor(this.pal().primary)
                .padding({ left: 8, right: 6, top: 4, bottom: 4 })
                .onClick(() => {
                  this.editingIds = HomeShortcutStore.load();
                  this.showShortcutEditor = true;
                })
              Text('完成')
                .fontSize(13)
                .fontWeight(600)
                .fontColor(this.pal().onPrimary)
                .backgroundColor(this.pal().primary)
                .borderRadius(12)
                .padding({ left: 10, right: 10, top: 4, bottom: 4 })
                .onClick(() => {
                  this.shortcutEditMode = false;
                })
            } else {
              Text('编辑')
                .fontSize(13)
                .fontColor(this.pal().primary)
                .padding({ left: 8, right: 4, top: 4, bottom: 4 })
                .onClick(() => {
                  if (this.shortcuts().length > 0) {
                    this.shortcutEditMode = true;
                  } else {
                    this.editingIds = HomeShortcutStore.load();
                    this.showShortcutEditor = true;
                  }
                })
            }
          }
          .width('100%')
          .padding({ top: 4 })

          if (this.shortcuts().length === 0) {
            Column({ space: 6 }) {
              Text('首页还没有常用服务')
                .fontSize(14)
                .fontWeight(FontWeight.Medium)
                .fontColor(this.pal().onSurface)
              Text('去「服务」页长按任意服务可加入首页，或点右上角「编辑」挑选。')
                .fontSize(12)
                .fontColor(this.pal().onSurfaceVariant)
            }
            .width('100%')
            .padding(18)
            .borderRadius(18)
            .backgroundColor(this.pal().surfaceCardSoft)
            .alignItems(HorizontalAlign.Start)
          } else {
            Grid() {
              ForEach(this.shortcuts(), (mod: CampusModule) => {
                GridItem() {
                  Stack({ alignContent: Alignment.TopEnd }) {
                    Column({ space: 6 }) {
                      OfficialBadgeIcon({
                        serviceName: mod.name,
                        isOfficial: mod.isOfficial,
                        iconUrl: mod.iconUrl,
                        glyph: mod.iconGlyph,
                        bgColor: this.pal().primaryContainer,
                        fgColor: this.pal().onPrimaryContainer,
                        boxSize: 46
                      })
                      Text(mod.name)
                        .fontSize(12)
                        .fontColor(this.pal().onSurface)
                        .maxLines(1)
                        .textOverflow({ overflow: TextOverflow.Ellipsis })
                    }
                    .width('100%')
                    .height(92)
                    .justifyContent(FlexAlign.Center)
                    .padding({ top: 8, bottom: 8, left: 4, right: 4 })
                    .borderRadius(16)
                    .backgroundColor(this.pal().surfaceCardSoft)
                    .border({
                      width: this.shortcutEditMode ? 1 : 0,
                      color: this.shortcutEditMode ? this.pal().primary : Color.Transparent
                    })
                    .onClick(() => {
                      if (!this.shortcutEditMode) {
                        RouterBus.openModule(mod);
                      }
                    })
                    .gesture(
                      LongPressGesture({ duration: 380 })
                        .onAction(() => {
                          if (!this.shortcutEditMode) {
                            this.shortcutEditMode = true;
                          }
                        })
                    )

                    if (this.shortcutEditMode) {
                      Stack({ alignContent: Alignment.Center }) {
                        SymbolGlyph($r('sys.symbol.xmark'))
                          .fontSize(10)
                          .fontColor(['#FFFFFF'])
                      }
                      .width(20)
                      .height(20)
                      .borderRadius(10)
                      .backgroundColor(this.pal().error)
                      .margin({ top: 4, right: 4 })
                      .onClick(() => {
                        HomeShortcutStore.remove(mod.id);
                        if (this.shortcuts().length === 0) {
                          this.shortcutEditMode = false;
                        }
                      })
                    }
                  }
                  .width('100%')
                  .height(92)
                }
              }, (m: CampusModule) => `${m.origin}_${m.id}_${this.shortcutEditMode ? 'e' : 'n'}`)
            }
            .columnsTemplate('1fr 1fr 1fr 1fr')
            .columnsGap(10)
            .rowsGap(10)
            .width('100%')
            .height(this.shortcutGridHeight(this.shortcuts().length))
            .scrollBar(BarState.Off)
            .editMode(this.shortcutEditMode)
            .supportAnimation(true)
            .onItemDragStart((_event: ItemDragInfo, itemIndex: number) => {
              const list = this.shortcuts();
              if (itemIndex >= 0 && itemIndex < list.length) {
                return this.dragShortcutGhost(list[itemIndex]);
              }
              return undefined;
            })
            .onItemDrop((_event: ItemDragInfo, itemIndex: number, insertIndex: number, isSuccess: boolean) => {
              if (!isSuccess || insertIndex < 0) {
                return;
              }
              this.reorderShortcut(itemIndex, insertIndex);
            })

            if (this.shortcutEditMode) {
              Text('长按拖动图标可调序，点右上角红叉可移除；在「服务」页长按任意入口也可加到首页。')
                .fontSize(11)
                .fontColor(this.pal().onSurfaceVariant)
                .width('100%')
            }
          }

          Blank().height(20)
        }
        .width('100%')
        .padding({ left: 18, right: 18, top: this.statusBarVp + 8, bottom: 16 })
      }
      .width('100%')
      .height('100%')
      .align(Alignment.TopStart)
      .scrollBar(BarState.Off)
      }
      .width('100%')
      .height('100%')
      .onRefreshing(() => {
        LoginBus.bumpRefreshKey();
        setTimeout(() => {
          this.pullRefreshing = false;
        }, 700);
      })

      if (this.needWebBalance) {
        CardBalanceHiddenWeb({
          onBalance: (val: string) => {
            CardRepository.cache(val);
            this.balance = val;
            this.balanceHint = '已同步';
            this.needWebBalance = false;
          },
          onFailure: () => {
            if (this.balance === null) {
              this.balanceHint = '打开玉兰卡同步';
            }
            this.needWebBalance = false;
          }
        })
      }

      if (this.needMainNetWeb) {
        NetworkHiddenWeb({
          maxMs: 25000,
          onResult: (st: NetworkStatus) => {
            const stable = NetworkRepository.stabilize(st);
            NetworkRepository.cache(stable);
            this.networkStatus = stable;
            this.networkHint = stable === st ? '' : '上次同步';
            this.needMainNetWeb = false;
          },
          onFailure: () => {
            this.networkHint = this.networkStatus ? '上次同步 · 刷新失败' : '流量数据没读到';
            this.needMainNetWeb = false;
          }
        })
      }

      if (this.panjinSsoSeq > 0) {
        PanjinSsoHiddenWeb({
          maxMs: 25000,
          onAuthenticated: (ov: string) => {
            this.handlePanjinAuthenticated(this.netGen, ov).catch(() => {});
          },
          onNeedLogin: () => {
            this.handlePanjinNeedLogin(this.netGen).catch(() => {});
          },
          onError: () => {
            this.panjinSsoSeq = 0;
            this.networkHint = this.networkStatus ? '上次同步 · 刷新失败' : '流量数据没读到';
          }
        })
      }

      if (this.needExamWeb) {
        AcademicHiddenWeb({
          kind: 'exam',
          onExam: (data: ExamData) => {
            this.needExamWeb = false;
            this.examData = data;
            ExamCache.save(data);
            ReminderScheduler.reschedule(this.schedule, data).catch(() => {});
            CalendarSyncManager.syncIfPermitted(data).catch(() => {});
            WidgetUpdater.updateSchedule();
          },
          onNeedLogin: () => {
            this.needExamWeb = false;
          },
          onError: () => {
            this.needExamWeb = false;
          }
        })
      }

      if (this.showShortcutEditor) {
        this.buildShortcutEditor()
      }
    }
    .width('100%')
    .height('100%')
  }
}
