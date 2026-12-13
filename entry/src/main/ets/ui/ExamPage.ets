import { common } from '@kit.AbilityKit';
import { ExamData, ExamRecord } from '../data/AcademicModels';
import { AppearanceStore, KEY_STORAGE_APPEARANCE_REV, KEY_STORAGE_IS_DARK, ThemePalette } from '../data/Appearance';
import { AuthManager } from '../data/AuthManager';
import { ExamCache } from '../data/ExamCache';
import { ModuleCatalog } from '../data/ModuleCatalog';
import { ScheduleRepository } from '../data/ScheduleRepository';
import { SessionRefresher } from '../data/SessionRefresher';
import { CalendarSyncManager } from '../notification/CalendarSyncManager';
import { ReminderScheduler } from '../notification/ReminderManager';
import { RouterBus } from '../utils/RouterBus';
import { WidgetUpdater } from '../widget/WidgetUpdater';
import { AcademicHiddenWeb } from '../web/HiddenWebHost';
import { FailureView, LoadingView, TopBar } from './CommonViews';

@Component
export struct ExamPage {
  @StorageProp(KEY_STORAGE_APPEARANCE_REV) rev: number = 0;
  @StorageProp(KEY_STORAGE_IS_DARK) sysDark: boolean = false;
  @State loading: boolean = true;
  @State examData: ExamData | null = null;
  @State readerSeq: number = 0;
  @State errorTitle: string = '';
  @State errorMsg: string = '';
  @State needLogin: boolean = false;
  @State syncingCalendar: boolean = false;
  private autoRetried: boolean = false;

  private pal(): ThemePalette {
    const _r = this.rev;
    const _d = this.sysDark;
    return AppearanceStore.palette();
  }

  aboutToAppear(): void {
    RouterBus.setDiagPage('Exam');
    this.autoRetried = false;
    this.startLoad().catch(() => {});
  }

  private async startLoad(): Promise<void> {
    this.readerSeq = 0;
    const cached = ExamCache.load();
    if (cached) {
      this.examData = cached;
      this.loading = false;
    } else {
      this.loading = true;
    }
    this.errorTitle = '';
    this.errorMsg = '';
    this.needLogin = false;
    await SessionRefresher.ensure(false);
    this.readerSeq = Date.now();
  }

  private async handleNeedLogin(msg: string): Promise<void> {
    this.readerSeq = 0;
    if (!this.autoRetried) {
      this.autoRetried = true;
      const renewed = await SessionRefresher.ensure(true);
      if (renewed) {
        this.readerSeq = Date.now();
        return;
      }
    }
    this.loading = false;
    if (!this.examData) {
      this.errorTitle = '需要重新登录';
      this.errorMsg = msg;
      this.needLogin = true;
    }
  }

  private openWeb(): void {
    AuthManager.injectSession();
    RouterBus.openWeb(ModuleCatalog.EXAM_URL, '考试安排（网页版）', true, false);
  }

  private async syncExamsToCalendar(): Promise<void> {
    if (this.syncingCalendar || !this.examData) {
      return;
    }
    this.syncingCalendar = true;
    try {
      const ctx = this.getUIContext().getHostContext() as common.UIAbilityContext;
      const res = await CalendarSyncManager.syncWithPrompt(ctx, this.examData);
      RouterBus.toast(res.message);
    } finally {
      this.syncingCalendar = false;
    }
  }

  private isWarnStatus(status: string): boolean {
    return status.indexOf('取消') >= 0 || status.indexOf('延期') >= 0;
  }

  build() {
    NavDestination() {
      Stack() {
        Column() {
          TopBar({
            title: '考试安排',
            showRefresh: true,
            onRefresh: () => {
              this.autoRetried = false;
              this.startLoad().catch(() => {});
            },
            actionText: '网页版',
            onAction: () => this.openWeb()
          })

          if (this.loading) {
            LoadingView({ title: '正在读取考试安排…', subtitle: '从教务系统同步本学期考场信息' })
          } else if (this.examData === null) {
            FailureView({
              title: this.errorTitle || '考试安排读取失败',
              message: this.errorMsg,
              primaryLabel: this.needLogin ? '去登录' : '重试',
              onPrimary: () => {
                if (this.needLogin) {
                  RouterBus.openLogin();
                } else {
                  this.autoRetried = false;
                  this.startLoad().catch(() => {});
                }
              },
              secondaryLabel: '打开网页版',
              onSecondary: () => this.openWeb()
            })
          } else {
            Scroll() {
              Column({ space: 12 }) {
                Column({ space: 8 }) {
                  Row() {
                    Column({ space: 4 }) {
                      Text(`${this.examData.records.length} 场考试`)
                        .fontSize(24)
                        .fontWeight(FontWeight.Bold)
                        .fontColor(this.pal().onPrimaryContainer)
                      Text(this.examData.semesterName)
                        .fontSize(13)
                        .fontColor(this.pal().onPrimaryContainer)
                    }
                    .alignItems(HorizontalAlign.Start)
                    .layoutWeight(1)

                    Row({ space: 5 }) {
                      SymbolGlyph($r('sys.symbol.calendar_badge_clock'))
                        .fontSize(14)
                        .fontColor([this.pal().onPrimary])
                      Text(this.syncingCalendar ? '同步中…' : '同步日历')
                        .fontSize(12)
                        .fontWeight(FontWeight.Medium)
                        .fontColor(this.pal().onPrimary)
                    }
                    .padding({ left: 10, right: 10, top: 7, bottom: 7 })
                    .borderRadius(16)
                    .backgroundColor(this.pal().primary)
                    .onClick(() => {
                      this.syncExamsToCalendar().catch(() => {});
                    })
                  }
                  .width('100%')
                  .alignItems(VerticalAlign.Center)
                }
                .width('100%')
                .padding(18)
                .borderRadius(22)
                .backgroundColor(this.pal().primaryContainer)
                .alignItems(HorizontalAlign.Start)

                if (this.examData.records.length === 0) {
                  Text('本学期暂无已公布的考试安排。')
                    .fontSize(14)
                    .fontColor(this.pal().onSurfaceVariant)
                    .padding(32)
                } else {
                  ForEach(this.examData.records, (rec: ExamRecord) => {
                    Column({ space: 6 }) {
                      Row({ space: 8 }) {
                        Text(rec.courseName)
                          .fontSize(16)
                          .fontWeight(600)
                          .fontColor(this.pal().onSurface)
                          .layoutWeight(1)
                        if (rec.status) {
                          Text(rec.status)
                            .fontSize(11)
                            .fontColor(this.isWarnStatus(rec.status) ? this.pal().onErrorContainer : this.pal().onSecondaryContainer)
                            .backgroundColor(this.isWarnStatus(rec.status) ? this.pal().errorContainer : this.pal().secondaryContainer)
                            .borderRadius(10)
                            .padding({ left: 8, right: 8, top: 3, bottom: 3 })
                        }
                      }.width('100%')
                      if (rec.courseCode) {
                        Text(rec.courseCode)
                          .fontSize(11)
                          .fontColor(this.pal().onSurfaceVariant)
                      }
                      Text(rec.examTime)
                        .fontSize(14)
                        .fontWeight(FontWeight.Medium)
                        .fontColor(this.pal().primary)
                      Text(rec.seat ? `${rec.place} · 座位 ${rec.seat}` : rec.place)
                        .fontSize(13)
                        .fontColor(this.pal().onSurface)
                      if (rec.type || rec.remark) {
                        Text([rec.type, rec.remark].filter((x) => x !== null).join(' · '))
                          .fontSize(12)
                          .fontColor(this.pal().onSurfaceVariant)
                      }
                    }
                    .width('100%')
                    .padding(16)
                    .borderRadius(18)
                    .backgroundColor(this.pal().surfaceCard)
                    .alignItems(HorizontalAlign.Start)
                  })
                }
              }
              .width('100%')
              .padding({ left: 18, right: 18, top: 8, bottom: 24 })
            }
            .width('100%')
            .layoutWeight(1)
            .align(Alignment.TopStart)
          }
        }
        .width('100%')
        .height('100%')
        .backgroundColor(this.pal().background)

        if (this.readerSeq > 0) {
          AcademicHiddenWeb({
            kind: 'exam',
            onExam: (data: ExamData) => {
              this.readerSeq = 0;
              this.examData = data;
              this.loading = false;
              ExamCache.save(data);
              ReminderScheduler.reschedule(ScheduleRepository.cached(), data).catch(() => {});
              CalendarSyncManager.syncIfPermitted(data).catch(() => {});
              WidgetUpdater.updateSchedule();
            },
            onNeedLogin: (msg: string) => {
              this.handleNeedLogin(msg).catch(() => {});
            },
            onError: (msg: string) => {
              this.readerSeq = 0;
              this.loading = false;
              if (!this.examData) {
                this.errorTitle = '考试安排读取失败';
                this.errorMsg = msg;
              }
            }
          })
        }
      }
      .width('100%')
      .height('100%')
    }
    .hideTitleBar(true)
  }
}
