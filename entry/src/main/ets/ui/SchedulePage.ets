import { AppearanceStore, KEY_STORAGE_APPEARANCE_REV, KEY_STORAGE_IS_DARK, ThemePalette } from '../data/Appearance';
import { AuthManager } from '../data/AuthManager';
import { ExamCache } from '../data/ExamCache';
import { ModuleCatalog } from '../data/ModuleCatalog';
import { Course, defaultTimeSlots, ScheduleData, ScheduleRepository, TimeSlot } from '../data/ScheduleRepository';
import { SessionRefresher } from '../data/SessionRefresher';
import { ReminderScheduler } from '../notification/ReminderManager';
import { RouterBus } from '../utils/RouterBus';
import { WidgetUpdater } from '../widget/WidgetUpdater';
import { FailureView, LoadingView, TopBar } from './CommonViews';

const PASTEL_COLORS: string[] = [
  '#DCEBFF', '#FFE4D7', '#E1F3D7', '#FBE1F0',
  '#FFF0C7', '#E5E0FF', '#D8F1EF', '#F2E8D8'
];
const DARK_PASTEL_COLORS: string[] = [
  '#1C344D', '#422B22', '#203827', '#3F2436',
  '#3E351B', '#2C2747', '#1B3A38', '#3B3226'
];
const DAY_LABELS: string[] = ['一', '二', '三', '四', '五', '六', '日'];
const DAYS: number[] = [1, 2, 3, 4, 5, 6, 7];
const ROW_H = 58;

function courseColor(name: string, dark: boolean): string {
  let h = 0;
  for (let i = 0; i < name.length; i++) {
    h = ((h << 5) - h + name.charCodeAt(i)) | 0;
  }
  const palette = dark ? DARK_PASTEL_COLORS : PASTEL_COLORS;
  return palette[Math.abs(h) % palette.length];
}

function dayDateLabel(currentWeek: number, displayWeek: number, weekday: number): string {
  const now = new Date();
  const jsDow = now.getDay();
  const todayDow = jsDow === 0 ? 7 : jsDow;
  const diff = (displayWeek - currentWeek) * 7 + (weekday - todayDow);
  const d = new Date(now.getFullYear(), now.getMonth(), now.getDate() + diff);
  return `${d.getMonth() + 1}/${d.getDate()}`;
}

function isTodayCell(currentWeek: number, displayWeek: number, weekday: number): boolean {
  if (currentWeek !== displayWeek) {
    return false;
  }
  const jsDow = new Date().getDay();
  return (jsDow === 0 ? 7 : jsDow) === weekday;
}

@Component
export struct SchedulePage {
  @StorageProp(KEY_STORAGE_APPEARANCE_REV) rev: number = 0;
  @StorageProp(KEY_STORAGE_IS_DARK) sysDark: boolean = false;
  @State loading: boolean = true;
  @State schedule: ScheduleData | null = null;
  @State selectedWeek: number = 1;
  @State errorTitle: string = '';
  @State errorMsg: string = '';
  @State needLogin: boolean = false;
  @State showWeekPicker: boolean = false;
  @State detailCourse: Course | null = null;
  @State showCourseEditor: boolean = false;
  @State editingOriginal: Course | null = null;
  @State editName: string = '';
  @State editWeekday: number = 1;
  @State editStartUnit: number = 1;
  @State editEndUnit: number = 2;
  @State editRoom: string = '';
  @State editTeachers: string = '';
  @State editWeeksText: string = '1-16';
  @State hasCustomEdits: boolean = ScheduleRepository.hasCustomEdits();
  @State scheduleRev: number = 0;

  private pal(): ThemePalette {
    const _r = this.rev;
    const _d = this.sysDark;
    return AppearanceStore.palette();
  }

  aboutToAppear(): void {
    RouterBus.setDiagPage('Schedule');
    this.load().catch(() => {});
  }

  private async load(): Promise<void> {
    const cached = ScheduleRepository.cached();
    if (cached) {
      this.schedule = cached;
      this.selectedWeek = cached.currentWeek ?? 1;
      this.loading = false;
    } else {
      this.loading = true;
    }
    this.errorTitle = '';
    this.errorMsg = '';
    this.needLogin = false;

    await SessionRefresher.ensure(false);
    let res = await ScheduleRepository.load();
    if (res.kind === 'need_login') {
      const renewed = await SessionRefresher.ensure(true);
      if (renewed) {
        res = await ScheduleRepository.load();
      }
    }
    this.loading = false;
    if (res.kind === 'ok' && res.schedule) {
      const merged = ScheduleRepository.cache(res.schedule);
      ReminderScheduler.recordScheduleSaved();
      this.schedule = merged;
      this.scheduleRev += 1;
      this.selectedWeek = merged.currentWeek ?? 1;
      this.hasCustomEdits = ScheduleRepository.hasCustomEdits();
      ReminderScheduler.reschedule(merged, ExamCache.load()).catch(() => {});
      WidgetUpdater.updateSchedule();
    } else if (!this.schedule) {
      this.errorTitle = res.kind === 'need_login' ? '需要重新登录' : '课表读取失败';
      this.errorMsg = res.message;
      this.needLogin = res.kind === 'need_login';
    }
  }

  private openWeb(): void {
    AuthManager.injectSession();
    RouterBus.openWeb(ModuleCatalog.JXGL_COURSE, '我的课表（网页版）', true, false);
  }

  private slots(): TimeSlot[] {
    if (this.schedule && this.schedule.timeSlots.length > 0) {
      return this.schedule.timeSlots;
    }
    return defaultTimeSlots();
  }

  private maxWeek(): number {
    return this.schedule ? this.schedule.maxWeek() : 18;
  }

  private weekList(): number[] {
    const list: number[] = [];
    const max = this.maxWeek();
    for (let i = 1; i <= max; i++) {
      list.push(i);
    }
    return list;
  }

  private coursesForDay(weekday: number): Course[] {
    if (!this.schedule) {
      return [];
    }
    return this.schedule.courses.filter((c: Course) => c.weekday === weekday && c.hasWeek(this.selectedWeek));
  }

  private slotRangeText(c: Course): string {
    const list = this.slots();
    let start = '';
    let end = '';
    for (let i = 0; i < list.length; i++) {
      if (list[i].indexNo === c.startUnit) {
        start = list[i].start;
      }
      if (list[i].indexNo === c.endUnit) {
        end = list[i].end;
      }
    }
    const unitText = `周${DAY_LABELS[c.weekday - 1]} 第 ${c.startUnit}-${c.endUnit} 节`;
    return start.length > 0 && end.length > 0 ? `${unitText}（${start}-${end}）` : unitText;
  }

  private addScheduleWidget(): void {
    const opened = WidgetUpdater.openScheduleWidgetManager();
    if (!opened) {
      RouterBus.toast('长按桌面 My大工 图标 → 服务卡片 → 添加「当前与下节课」');
    }
  }

  private openAddCourse(): void {
    this.editingOriginal = null;
    this.editName = '';
    const jsDow = new Date().getDay();
    this.editWeekday = jsDow === 0 ? 7 : jsDow;
    this.editStartUnit = 1;
    this.editEndUnit = 2;
    this.editRoom = '';
    this.editTeachers = '';
    this.editWeeksText = `1-${this.maxWeek()}`;
    this.detailCourse = null;
    this.showCourseEditor = true;
  }

  private openEditCourse(c: Course): void {
    this.editingOriginal = c;
    this.editName = c.name;
    this.editWeekday = c.weekday;
    this.editStartUnit = c.startUnit;
    this.editEndUnit = c.endUnit;
    this.editRoom = c.room ?? '';
    this.editTeachers = c.teachers ?? '';
    if (c.weeksAll || c.weeks.length === 0) {
      this.editWeeksText = `1-${this.maxWeek()}`;
    } else {
      this.editWeeksText = c.weeksText().replace(/\s*周$/, '').replace(/、/g, ',');
    }
    this.detailCourse = null;
    this.showCourseEditor = true;
  }

  private applyEditedSchedule(next: ScheduleData, toastMsg: string): void {
    this.schedule = next;
    this.scheduleRev += 1;
    this.hasCustomEdits = ScheduleRepository.hasCustomEdits();
    ReminderScheduler.reschedule(next, ExamCache.load()).catch(() => {});
    WidgetUpdater.updateSchedule();
    RouterBus.toast(toastMsg);
  }

  private saveEditedCourse(): void {
    const name = this.editName.trim();
    if (name.length === 0) {
      RouterBus.toast('请填写课程名称');
      return;
    }
    const maxSlot = this.slots().length;
    const sUnit = Math.max(1, Math.min(maxSlot, this.editStartUnit));
    const eUnit = Math.max(sUnit, Math.min(maxSlot, this.editEndUnit));
    const parsedWeeks = ScheduleRepository.parseWeekInput(this.editWeeksText);
    const weeksAll = parsedWeeks.length === 0;
    const room = this.editRoom.trim();
    const teachers = this.editTeachers.trim();
    const course = new Course(
      name,
      this.editWeekday,
      sUnit,
      eUnit,
      room.length > 0 ? room : null,
      teachers.length > 0 ? teachers : null,
      parsedWeeks,
      weeksAll
    );
    const base = this.schedule ?? new ScheduleData('自定义课表', [], this.selectedWeek, defaultTimeSlots());
    const next = this.editingOriginal !== null
      ? ScheduleRepository.updateCourse(base, this.editingOriginal, course)
      : ScheduleRepository.addCourse(base, course);
    this.showCourseEditor = false;
    this.editingOriginal = null;
    this.applyEditedSchedule(next, '课程已保存并同步桌面卡片');
  }

  private deleteDetailCourse(c: Course): void {
    if (!this.schedule) {
      return;
    }
    const next = ScheduleRepository.deleteCourse(this.schedule, c);
    this.detailCourse = null;
    this.applyEditedSchedule(next, '已删除课程');
  }

  private resetCustomCourses(): void {
    const restored = ScheduleRepository.resetCustomEdits();
    if (restored) {
      this.applyEditedSchedule(restored, '已恢复为教务原课表');
    }
  }

  private editUnitClockText(): string {
    const list = this.slots();
    let s = '';
    let e = '';
    for (let i = 0; i < list.length; i++) {
      if (list[i].indexNo === this.editStartUnit) {
        s = list[i].start;
      }
      if (list[i].indexNo === this.editEndUnit) {
        e = list[i].end;
      }
    }
    return s.length > 0 && e.length > 0 ? `${s} - ${e}` : '';
  }

  @Builder
  private buildWeekPicker() {
    Stack({ alignContent: Alignment.Center }) {
      Column().width('100%').height('100%').backgroundColor('#66000000').onClick(() => {
        this.showWeekPicker = false;
      })
      Column({ space: 12 }) {
        Text('选择周次')
          .fontSize(17)
          .fontWeight(600)
          .fontColor(this.pal().onSurface)
        GridRow({ columns: 5, gutter: { x: 8, y: 8 } }) {
          ForEach(this.weekList(), (w: number) => {
            GridCol() {
              Text(`${w}`)
                .fontSize(14)
                .fontWeight(w === this.selectedWeek ? FontWeight.Bold : FontWeight.Normal)
                .fontColor(w === this.selectedWeek ? this.pal().onPrimary : this.pal().onSurface)
                .backgroundColor(w === this.selectedWeek ? this.pal().primary
                  : (this.schedule && this.schedule.currentWeek === w ? this.pal().primaryContainer : this.pal().surfaceCardSoft))
                .borderRadius(12)
                .width('100%')
                .height(38)
                .textAlign(TextAlign.Center)
                .onClick(() => {
                  this.selectedWeek = w;
                  this.showWeekPicker = false;
                })
            }
          }, (w: number) => `${w}`)
        }
        .width('100%')
      }
      .width('84%')
      .padding(20)
      .borderRadius(22)
      .backgroundColor(this.pal().background)
    }
    .width('100%')
    .height('100%')
  }

  @Builder
  private buildCourseSheet(c: Course) {
    Stack({ alignContent: Alignment.Bottom }) {
      Column().width('100%').height('100%').backgroundColor('#66000000').onClick(() => {
        this.detailCourse = null;
      })
      Column({ space: 10 }) {
        Text(c.name)
          .fontSize(18)
          .fontWeight(FontWeight.Bold)
          .fontColor(this.pal().onSurface)
        Text(`时间：${this.slotRangeText(c)}`)
          .fontSize(14)
          .fontColor(this.pal().onSurfaceVariant)
        Text(`周次：${c.weeksText()}${c.weeks.length > 0 ? `（共 ${c.weeks.length} 周）` : ''}`)
          .fontSize(14)
          .fontColor(this.pal().onSurfaceVariant)
        Text(`教室：${c.room ?? '待定'}`)
          .fontSize(14)
          .fontColor(this.pal().onSurfaceVariant)
        Text(`教师：${c.teachers ?? '待定'}`)
          .fontSize(14)
          .fontColor(this.pal().onSurfaceVariant)
        if (this.schedule && this.schedule.semesterName) {
          Text(`学期：${this.schedule.semesterName}`)
            .fontSize(13)
            .fontColor(this.pal().onSurfaceVariant)
        }
        Row({ space: 10 }) {
          Button('编辑课程')
            .layoutWeight(1)
            .height(42)
            .backgroundColor(this.pal().primary)
            .fontColor(this.pal().onPrimary)
            .onClick(() => {
              this.openEditCourse(c);
            })
          Button('删除')
            .width(86)
            .height(42)
            .backgroundColor(this.pal().errorContainer)
            .fontColor(this.pal().error)
            .onClick(() => {
              this.deleteDetailCourse(c);
            })
          Button('关闭')
            .width(82)
            .height(42)
            .backgroundColor(this.pal().surfaceCardSoft)
            .fontColor(this.pal().onSurface)
            .onClick(() => {
              this.detailCourse = null;
            })
        }
        .width('100%')
        .margin({ top: 8 })
      }
      .width('100%')
      .padding(22)
      .borderRadius({ topLeft: 24, topRight: 24 })
      .backgroundColor(this.pal().background)
      .alignItems(HorizontalAlign.Start)
    }
    .width('100%')
    .height('100%')
  }

  @Builder
  private buildCourseEditor() {
    Stack({ alignContent: Alignment.Bottom }) {
      Column().width('100%').height('100%').backgroundColor('#66000000').onClick(() => {
        this.showCourseEditor = false;
      })
      Scroll() {
        Column({ space: 12 }) {
          Row() {
            Text(this.editingOriginal !== null ? '编辑课程' : '添加课程')
              .fontSize(18)
              .fontWeight(FontWeight.Bold)
              .fontColor(this.pal().onSurface)
              .layoutWeight(1)
            Text('取消')
              .fontSize(14)
              .fontColor(this.pal().onSurfaceVariant)
              .padding(6)
              .onClick(() => {
                this.showCourseEditor = false;
              })
          }
          .width('100%')

          Column({ space: 5 }) {
            Text('课程名称 *').fontSize(12).fontColor(this.pal().onSurfaceVariant)
            TextInput({ text: this.editName, placeholder: '例如：高等数学 / 体育自习' })
              .height(42)
              .borderRadius(12)
              .backgroundColor(this.pal().surfaceCardSoft)
              .fontColor(this.pal().onSurface)
              .onChange((v: string) => {
                this.editName = v;
              })
          }
          .width('100%')
          .alignItems(HorizontalAlign.Start)

          Column({ space: 6 }) {
            Text('星期').fontSize(12).fontColor(this.pal().onSurfaceVariant)
            Row({ space: 6 }) {
              ForEach(DAYS, (d: number) => {
                Text(`周${DAY_LABELS[d - 1]}`)
                  .fontSize(12)
                  .fontWeight(this.editWeekday === d ? FontWeight.Bold : FontWeight.Normal)
                  .fontColor(this.editWeekday === d ? this.pal().onPrimary : this.pal().onSurface)
                  .backgroundColor(this.editWeekday === d ? this.pal().primary : this.pal().surfaceCardSoft)
                  .borderRadius(10)
                  .height(32)
                  .layoutWeight(1)
                  .textAlign(TextAlign.Center)
                  .onClick(() => {
                    this.editWeekday = d;
                  })
              }, (d: number) => `ed_${d}`)
            }
            .width('100%')
          }
          .width('100%')
          .alignItems(HorizontalAlign.Start)

          Column({ space: 6 }) {
            Row() {
              Text('节次').fontSize(12).fontColor(this.pal().onSurfaceVariant)
              Blank()
              Text(this.editUnitClockText())
                .fontSize(12)
                .fontColor(this.pal().primary)
                .fontWeight(FontWeight.Medium)
            }
            .width('100%')

            Row({ space: 12 }) {
              Row({ space: 6 }) {
                Text('开始').fontSize(12).fontColor(this.pal().onSurfaceVariant)
                Text('−')
                  .fontSize(16)
                  .fontColor(this.pal().onSurface)
                  .backgroundColor(this.pal().surfaceCardSoft)
                  .borderRadius(8)
                  .width(30)
                  .height(30)
                  .textAlign(TextAlign.Center)
                  .onClick(() => {
                    if (this.editStartUnit > 1) {
                      this.editStartUnit -= 1;
                    }
                  })
                Text(`第${this.editStartUnit}节`)
                  .fontSize(13)
                  .fontWeight(600)
                  .fontColor(this.pal().onSurface)
                  .width(46)
                  .textAlign(TextAlign.Center)
                Text('+')
                  .fontSize(16)
                  .fontColor(this.pal().onSurface)
                  .backgroundColor(this.pal().surfaceCardSoft)
                  .borderRadius(8)
                  .width(30)
                  .height(30)
                  .textAlign(TextAlign.Center)
                  .onClick(() => {
                    const max = this.slots().length;
                    if (this.editStartUnit < max) {
                      this.editStartUnit += 1;
                      if (this.editEndUnit < this.editStartUnit) {
                        this.editEndUnit = this.editStartUnit;
                      }
                    }
                  })
              }
              .layoutWeight(1)

              Row({ space: 6 }) {
                Text('结束').fontSize(12).fontColor(this.pal().onSurfaceVariant)
                Text('−')
                  .fontSize(16)
                  .fontColor(this.pal().onSurface)
                  .backgroundColor(this.pal().surfaceCardSoft)
                  .borderRadius(8)
                  .width(30)
                  .height(30)
                  .textAlign(TextAlign.Center)
                  .onClick(() => {
                    if (this.editEndUnit > this.editStartUnit) {
                      this.editEndUnit -= 1;
                    }
                  })
                Text(`第${this.editEndUnit}节`)
                  .fontSize(13)
                  .fontWeight(600)
                  .fontColor(this.pal().onSurface)
                  .width(46)
                  .textAlign(TextAlign.Center)
                Text('+')
                  .fontSize(16)
                  .fontColor(this.pal().onSurface)
                  .backgroundColor(this.pal().surfaceCardSoft)
                  .borderRadius(8)
                  .width(30)
                  .height(30)
                  .textAlign(TextAlign.Center)
                  .onClick(() => {
                    const max = this.slots().length;
                    if (this.editEndUnit < max) {
                      this.editEndUnit += 1;
                    }
                  })
              }
              .layoutWeight(1)
            }
            .width('100%')
          }
          .width('100%')
          .alignItems(HorizontalAlign.Start)

          Row({ space: 10 }) {
            Column({ space: 5 }) {
              Text('上课教室').fontSize(12).fontColor(this.pal().onSurfaceVariant)
              TextInput({ text: this.editRoom, placeholder: '例如：研教楼 201' })
                .height(40)
                .borderRadius(12)
                .backgroundColor(this.pal().surfaceCardSoft)
                .fontColor(this.pal().onSurface)
                .onChange((v: string) => {
                  this.editRoom = v;
                })
            }
            .layoutWeight(1)
            .alignItems(HorizontalAlign.Start)

            Column({ space: 5 }) {
              Text('任课教师').fontSize(12).fontColor(this.pal().onSurfaceVariant)
              TextInput({ text: this.editTeachers, placeholder: '可选' })
                .height(40)
                .borderRadius(12)
                .backgroundColor(this.pal().surfaceCardSoft)
                .fontColor(this.pal().onSurface)
                .onChange((v: string) => {
                  this.editTeachers = v;
                })
            }
            .layoutWeight(1)
            .alignItems(HorizontalAlign.Start)
          }
          .width('100%')

          Column({ space: 6 }) {
            Text('上课周次（支持 1-16、1-16单、2-16双、1,3,5-8）')
              .fontSize(12)
              .fontColor(this.pal().onSurfaceVariant)
            TextInput({ text: this.editWeeksText, placeholder: '例如：1-16' })
              .height(40)
              .borderRadius(12)
              .backgroundColor(this.pal().surfaceCardSoft)
              .fontColor(this.pal().onSurface)
              .onChange((v: string) => {
                this.editWeeksText = v;
              })
            Row({ space: 8 }) {
              Text(`1-${this.maxWeek()}周`)
                .fontSize(11)
                .fontColor(this.pal().onPrimaryContainer)
                .backgroundColor(this.pal().primaryContainer)
                .borderRadius(10)
                .padding({ left: 8, right: 8, top: 4, bottom: 4 })
                .onClick(() => {
                  this.editWeeksText = `1-${this.maxWeek()}`;
                })
              Text(`仅第${this.selectedWeek}周`)
                .fontSize(11)
                .fontColor(this.pal().onSurface)
                .backgroundColor(this.pal().surfaceCardSoft)
                .borderRadius(10)
                .padding({ left: 8, right: 8, top: 4, bottom: 4 })
                .onClick(() => {
                  this.editWeeksText = `${this.selectedWeek}`;
                })
              Text('单周')
                .fontSize(11)
                .fontColor(this.pal().onSurface)
                .backgroundColor(this.pal().surfaceCardSoft)
                .borderRadius(10)
                .padding({ left: 8, right: 8, top: 4, bottom: 4 })
                .onClick(() => {
                  this.editWeeksText = `1-${this.maxWeek()}单`;
                })
              Text('双周')
                .fontSize(11)
                .fontColor(this.pal().onSurface)
                .backgroundColor(this.pal().surfaceCardSoft)
                .borderRadius(10)
                .padding({ left: 8, right: 8, top: 4, bottom: 4 })
                .onClick(() => {
                  this.editWeeksText = `2-${this.maxWeek()}双`;
                })
            }
          }
          .width('100%')
          .alignItems(HorizontalAlign.Start)

          Button('保存课程')
            .width('100%')
            .height(44)
            .margin({ top: 4 })
            .backgroundColor(this.pal().primary)
            .fontColor(this.pal().onPrimary)
            .borderRadius(14)
            .onClick(() => {
              this.saveEditedCourse();
            })
        }
        .width('100%')
        .padding(20)
        .alignItems(HorizontalAlign.Start)
      }
      .width('100%')
      .constraintSize({ maxHeight: '86%' })
      .borderRadius({ topLeft: 24, topRight: 24 })
      .backgroundColor(this.pal().background)
    }
    .width('100%')
    .height('100%')
  }

  build() {
    NavDestination() {
      Stack() {
        Column() {
          TopBar({
            title: '我的课表',
            showRefresh: true,
            onRefresh: () => {
              this.load().catch(() => {});
            },
            actionText: '网页版',
            onAction: () => this.openWeb()
          })

          if (this.loading) {
            LoadingView({ title: '正在读取课表…', subtitle: '首次加载会同步教务节次表' })
          } else if (this.schedule === null) {
            FailureView({
              title: this.errorTitle || '课表读取失败',
              message: this.errorMsg,
              primaryLabel: this.needLogin ? '去登录' : '重试',
              onPrimary: () => {
                if (this.needLogin) {
                  RouterBus.openLogin();
                } else {
                  this.load().catch(() => {});
                }
              },
              secondaryLabel: this.needLogin ? '重试' : '打开网页版',
              onSecondary: () => {
                if (this.needLogin) {
                  this.load().catch(() => {});
                } else {
                  this.openWeb();
                }
              },
              tertiaryLabel: this.needLogin ? '网页版' : '',
              onTertiary: () => this.openWeb()
            })
          } else {
            // 顶部周次切换栏
            Row({ space: 8 }) {
              Column({ space: 2 }) {
                Text(this.schedule.semesterName ?? '当前学期')
                  .fontSize(13)
                  .fontWeight(FontWeight.Medium)
                  .fontColor(this.pal().onSurface)
                Text(`${this.schedule.courses.length} 条排课 · 共 ${this.maxWeek()} 周`)
                  .fontSize(11)
                  .fontColor(this.pal().onSurfaceVariant)
              }
              .alignItems(HorizontalAlign.Start)
              .layoutWeight(1)

              if (this.schedule.currentWeek !== null && this.selectedWeek !== this.schedule.currentWeek) {
                Text('本周')
                  .fontSize(12)
                  .fontColor(this.pal().primary)
                  .padding({ left: 8, right: 8, top: 5, bottom: 5 })
                  .borderRadius(12)
                  .backgroundColor(this.pal().primaryContainer)
                  .onClick(() => {
                    this.selectedWeek = this.schedule?.currentWeek ?? 1;
                  })
              }
              Text('‹')
                .fontSize(20)
                .fontColor(this.pal().onSurface)
                .width(30)
                .height(30)
                .textAlign(TextAlign.Center)
                .onClick(() => {
                  if (this.selectedWeek > 1) {
                    this.selectedWeek -= 1;
                  }
                })
              Text(`第 ${this.selectedWeek} 周 ▾`)
                .fontSize(14)
                .fontWeight(600)
                .fontColor(this.pal().onPrimaryContainer)
                .backgroundColor(this.pal().primaryContainer)
                .borderRadius(14)
                .padding({ left: 10, right: 10, top: 5, bottom: 5 })
                .onClick(() => {
                  this.showWeekPicker = true;
                })
              Text('›')
                .fontSize(20)
                .fontColor(this.pal().onSurface)
                .width(30)
                .height(30)
                .textAlign(TextAlign.Center)
                .onClick(() => {
                  if (this.selectedWeek < this.maxWeek()) {
                    this.selectedWeek += 1;
                  }
                })
            }
            .width('100%')
            .padding({ left: 14, right: 10, top: 4, bottom: 6 })
            .alignItems(VerticalAlign.Center)

            // 快捷工具栏：添加课程 / 添加桌面课程卡片 / 恢复教务课表
            Row({ space: 8 }) {
              Row({ space: 4 }) {
                SymbolGlyph($r('sys.symbol.plus'))
                  .fontSize(13)
                  .fontColor([this.pal().onPrimary])
                Text('添加课程')
                  .fontSize(12)
                  .fontWeight(FontWeight.Medium)
                  .fontColor(this.pal().onPrimary)
              }
              .padding({ left: 10, right: 10, top: 6, bottom: 6 })
              .borderRadius(14)
              .backgroundColor(this.pal().primary)
              .onClick(() => {
                this.openAddCourse();
              })

              Row({ space: 5 }) {
                SymbolGlyph($r('sys.symbol.square_grid_2x2'))
                  .fontSize(14)
                  .fontColor([this.pal().onPrimaryContainer])
                Text('桌面卡片')
                  .fontSize(12)
                  .fontWeight(FontWeight.Medium)
                  .fontColor(this.pal().onPrimaryContainer)
              }
              .padding({ left: 10, right: 10, top: 6, bottom: 6 })
              .borderRadius(14)
              .backgroundColor(this.pal().primaryContainer)
              .onClick(() => {
                this.addScheduleWidget();
              })

              if (this.hasCustomEdits) {
                Text('恢复教务课表')
                  .fontSize(12)
                  .fontColor(this.pal().onSurfaceVariant)
                  .padding({ left: 10, right: 10, top: 6, bottom: 6 })
                  .borderRadius(14)
                  .backgroundColor(this.pal().surfaceCardSoft)
                  .onClick(() => {
                    this.resetCustomCourses();
                  })
              }
            }
            .width('100%')
            .padding({ left: 14, right: 14, bottom: 6 })

            // 星期表头
            Row() {
              Blank().width(38)
              ForEach(DAYS, (day: number) => {
                Column({ space: 2 }) {
                  Text(DAY_LABELS[day - 1])
                    .fontSize(12)
                    .fontWeight(isTodayCell(this.schedule?.currentWeek ?? this.selectedWeek, this.selectedWeek, day)
                      ? FontWeight.Bold : FontWeight.Medium)
                    .fontColor(isTodayCell(this.schedule?.currentWeek ?? this.selectedWeek, this.selectedWeek, day)
                      ? this.pal().primary : this.pal().onSurface)
                  Text(dayDateLabel(this.schedule?.currentWeek ?? this.selectedWeek, this.selectedWeek, day))
                    .fontSize(10)
                    .fontColor(isTodayCell(this.schedule?.currentWeek ?? this.selectedWeek, this.selectedWeek, day)
                      ? this.pal().primary : this.pal().onSurfaceVariant)
                }
                .layoutWeight(1)
                .padding({ top: 4, bottom: 6 })
                .borderRadius(10)
                .backgroundColor(isTodayCell(this.schedule?.currentWeek ?? this.selectedWeek, this.selectedWeek, day)
                  ? this.pal().primaryContainer : Color.Transparent)
              }, (d: number) => `${d}_${this.selectedWeek}`)
            }
            .width('100%')
            .padding({ left: 4, right: 4 })

            // 节次时间轴 + 7 列课表
            Scroll() {
              Row() {
                Column() {
                  ForEach(this.slots(), (slot: TimeSlot) => {
                    Column() {
                      Text(`${slot.indexNo}`)
                        .fontSize(11)
                        .fontWeight(600)
                        .fontColor(this.pal().onSurface)
                      Text(slot.start)
                        .fontSize(8)
                        .fontColor(this.pal().onSurfaceVariant)
                      Text(slot.end)
                        .fontSize(8)
                        .fontColor(this.pal().onSurfaceVariant)
                    }
                    .width(38)
                    .height(ROW_H)
                    .justifyContent(FlexAlign.Center)
                  }, (s: TimeSlot) => `${s.indexNo}`)
                }
                .width(38)

                ForEach(DAYS, (day: number) => {
                  Stack({ alignContent: Alignment.TopStart }) {
                    Column() {
                      ForEach(this.slots(), (slot: TimeSlot) => {
                        Column()
                          .width('100%')
                          .height(ROW_H)
                          .border({ width: { bottom: 0.5, left: 0.5 }, color: this.pal().outline })
                          .opacity(0.28)
                      }, (s: TimeSlot) => `${day}_${s.indexNo}`)
                    }
                    .width('100%')

                    ForEach(this.coursesForDay(day), (course: Course) => {
                      Column({ space: 2 }) {
                        Text(course.name)
                          .fontSize(10)
                          .fontWeight(600)
                          .fontColor(this.pal().dark ? '#EBF2FA' : '#23313F')
                          .maxLines(Math.max(2, (course.endUnit - course.startUnit + 1) * 2 - 1))
                          .textOverflow({ overflow: TextOverflow.Ellipsis })
                        if (course.room) {
                          Text(`@${course.room}`)
                            .fontSize(9)
                            .fontColor(this.pal().dark ? '#B8C8DA' : '#4A5B6B')
                            .maxLines(2)
                            .textOverflow({ overflow: TextOverflow.Ellipsis })
                        }
                      }
                      .width('94%')
                      .height(Math.max(1, course.endUnit - course.startUnit + 1) * ROW_H - 4)
                      .padding(4)
                      .borderRadius(8)
                      .backgroundColor(courseColor(course.name, this.pal().dark))
                      .position({ x: '3%', y: (course.startUnit - 1) * ROW_H + 2 })
                      .alignItems(HorizontalAlign.Start)
                      .onClick(() => {
                        this.detailCourse = course;
                      })
                    }, (c: Course, idx: number) => `${this.scheduleRev}_${this.pal().dark ? 'd' : 'l'}_${this.selectedWeek}_${idx}_${c.weekday}_${c.startUnit}_${c.endUnit}_${c.name}_${c.room ?? ''}_${c.teachers ?? ''}_${c.weeks.join(',')}`)
                  }
                  .layoutWeight(1)
                  .height(this.slots().length * ROW_H)
                }, (d: number) => `col_${d}_${this.selectedWeek}_${this.scheduleRev}`)
              }
              .width('100%')
              .padding({ left: 4, right: 4, bottom: 24 })
            }
            .width('100%')
            .layoutWeight(1)
            .scrollBar(BarState.Off)
            .gesture(
              SwipeGesture({ direction: SwipeDirection.Horizontal })
                .onAction((event: GestureEvent) => {
                  if (event.angle > -45 && event.angle < 45) {
                    if (this.selectedWeek > 1) {
                      this.selectedWeek -= 1;
                    }
                  } else if (this.selectedWeek < this.maxWeek()) {
                    this.selectedWeek += 1;
                  }
                })
            )
          }
        }
        .width('100%')
        .height('100%')
        .backgroundColor(this.pal().background)

        if (this.showWeekPicker) {
          this.buildWeekPicker()
        }
        if (this.detailCourse !== null) {
          this.buildCourseSheet(this.detailCourse)
        }
        if (this.showCourseEditor) {
          this.buildCourseEditor()
        }
      }
      .width('100%')
      .height('100%')
    }
    .hideTitleBar(true)
  }
}
