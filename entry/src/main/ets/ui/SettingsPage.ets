import { common } from '@kit.AbilityKit';
import { photoAccessHelper } from '@kit.MediaLibraryKit';
import { webview } from '@kit.ArkWeb';
import {
  ACCENT_PRESETS,
  AccentPreset,
  AppearanceConfig,
  AppearanceStore,
  BackgroundStyle,
  KEY_STORAGE_APPEARANCE_REV,
  KEY_STORAGE_IS_DARK,
  PatternStyle,
  rgbToHex,
  ThemeMode,
  ThemePalette
} from '../data/Appearance';
import { AppSettings, Campus, campusFromId, campusLabel, KEY_STORAGE_CAMPUS } from '../data/AppSettings';
import { Diagnostics } from '../data/Diagnostics';
import { ExamCache } from '../data/ExamCache';
import { MessageRepository } from '../data/MessageRepository';
import { NetworkRepository } from '../data/NetworkRepository';
import { ScheduleRepository } from '../data/ScheduleRepository';
import { CalendarSyncManager, KEY_STORAGE_CAL_REV } from '../notification/CalendarSyncManager';
import { NotificationHelper, ReminderScheduler } from '../notification/ReminderManager';
import { RouterBus } from '../utils/RouterBus';
import { WidgetUpdater } from '../widget/WidgetUpdater';
import { AppBackgroundLayer, TopBar } from './CommonViews';

@Component
struct SettingChip {
  @StorageProp(KEY_STORAGE_APPEARANCE_REV) rev: number = 0;
  @StorageProp(KEY_STORAGE_IS_DARK) sysDark: boolean = false;
  @Prop label: string = '';
  @Prop selected: boolean = false;
  onTap: () => void = () => {};

  private pal(): ThemePalette {
    const _r = this.rev;
    const _d = this.sysDark;
    return AppearanceStore.palette();
  }

  build() {
    Text(this.label)
      .fontSize(13)
      .fontWeight(this.selected ? 600 : 400)
      .fontColor(this.selected ? this.pal().onPrimaryContainer : this.pal().onSurface)
      .backgroundColor(this.selected ? this.pal().primaryContainer : this.pal().surfaceCardSoft)
      .border({ width: 1, color: this.selected ? this.pal().primary : this.pal().outline })
      .borderRadius(14)
      .padding({ left: 12, right: 12, top: 7, bottom: 7 })
      .onClick(() => this.onTap())
  }
}

@Component
struct SettingAccentChip {
  @StorageProp(KEY_STORAGE_APPEARANCE_REV) rev: number = 0;
  @StorageProp(KEY_STORAGE_IS_DARK) sysDark: boolean = false;
  @Prop label: string = '';
  @Prop swatchColor: string = '#0056A6';
  @Prop selected: boolean = false;
  onTap: () => void = () => {};

  private pal(): ThemePalette {
    const _r = this.rev;
    const _d = this.sysDark;
    return AppearanceStore.palette();
  }

  build() {
    Row({ space: 6 }) {
      Column()
        .width(14)
        .height(14)
        .borderRadius(7)
        .backgroundColor(this.swatchColor)
      Text(this.label)
        .fontSize(12)
        .fontWeight(this.selected ? 600 : 400)
        .fontColor(this.selected ? this.pal().onPrimaryContainer : this.pal().onSurface)
    }
    .padding({ left: 10, right: 10, top: 7, bottom: 7 })
    .borderRadius(14)
    .backgroundColor(this.selected ? this.pal().primaryContainer : this.pal().surfaceCardSoft)
    .border({ width: 1, color: this.selected ? this.pal().primary : this.pal().outline })
    .onClick(() => this.onTap())
  }
}

@Component
struct SettingToggleRow {
  @StorageProp(KEY_STORAGE_APPEARANCE_REV) rev: number = 0;
  @StorageProp(KEY_STORAGE_IS_DARK) sysDark: boolean = false;
  @Prop title: string = '';
  @Prop sub: string = '';
  @Prop checked: boolean = false;
  onChange: (v: boolean) => void = () => {};

  private pal(): ThemePalette {
    const _r = this.rev;
    const _d = this.sysDark;
    return AppearanceStore.palette();
  }

  build() {
    Row({ space: 10 }) {
      Column({ space: 2 }) {
        Text(this.title).fontSize(15).fontColor(this.pal().onSurface)
        Text(this.sub).fontSize(12).fontColor(this.pal().onSurfaceVariant)
      }
      .alignItems(HorizontalAlign.Start)
      .layoutWeight(1)
      Toggle({ type: ToggleType.Switch, isOn: this.checked })
        .selectedColor(this.pal().primary)
        .onChange((v: boolean) => this.onChange(v))
    }
    .width('100%')
    .padding({ left: 16, right: 16, top: 12, bottom: 12 })
  }
}

@Component
struct SettingActionRow {
  @StorageProp(KEY_STORAGE_APPEARANCE_REV) rev: number = 0;
  @StorageProp(KEY_STORAGE_IS_DARK) sysDark: boolean = false;
  @Prop title: string = '';
  @Prop sub: string = '';
  onTap: () => void = () => {};

  private pal(): ThemePalette {
    const _r = this.rev;
    const _d = this.sysDark;
    return AppearanceStore.palette();
  }

  build() {
    Row() {
      Column({ space: 2 }) {
        Text(this.title).fontSize(15).fontColor(this.pal().onSurface)
        Text(this.sub).fontSize(12).fontColor(this.pal().onSurfaceVariant)
      }
      .alignItems(HorizontalAlign.Start)
      .layoutWeight(1)
      Text('›').fontSize(20).fontColor(this.pal().onSurfaceVariant)
    }
    .width('100%')
    .padding({ left: 16, right: 16, top: 13, bottom: 13 })
    .onClick(() => this.onTap())
  }
}

@Component
export struct SettingsPage {
  @StorageProp(KEY_STORAGE_CAMPUS) campusId: string = Campus.MAIN;
  @StorageProp(KEY_STORAGE_APPEARANCE_REV) rev: number = 0;
  @StorageProp(KEY_STORAGE_IS_DARK) sysDark: boolean = false;
  @StorageProp(KEY_STORAGE_CAL_REV) calRev: number = 0;

  @State cfg: AppearanceConfig = AppearanceStore.current();
  @State customHex: string = rgbToHex(AppearanceStore.current().customAccent);
  @State showCustomColor: boolean = false;
  @State showBgEditor: boolean = false;
  @State editorDraft: AppearanceConfig = AppearanceStore.current();
  @State courseReminder: boolean = AppSettings.isCourseReminderEnabled();
  @State examReminder: boolean = AppSettings.isExamReminderEnabled();
  @State courseLeadMin: number = AppSettings.courseReminderLeadMinutes();
  @State examLeadMin: number = AppSettings.examReminderLeadMinutes();
  @State examCalendarSync: boolean = AppSettings.isExamCalendarSyncEnabled();
  @State syncingCalendar: boolean = false;
  @State messageNotify: boolean = AppSettings.isMessageNotifyEnabled();
  @State messageBg: boolean = AppSettings.isMessageBackgroundEnabled();
  @State optimizedIcons: boolean = AppSettings.isOptimizedIconsEnabled();
  @State particleEffects: boolean = AppSettings.isParticleEffectsEnabled();
  @State debugMode: boolean = Diagnostics.enabled();
  private dragStartX: number = 0;
  private dragStartY: number = 0;
  private editorW: number = 360;
  private editorH: number = 780;

  private calSummaryText(): string {
    const _r = this.calRev;
    return CalendarSyncManager.lastSummary();
  }

  private async runCalendarSyncWithPrompt(): Promise<void> {
    if (this.syncingCalendar) {
      return;
    }
    this.syncingCalendar = true;
    try {
      const ctx = this.getUIContext().getHostContext() as common.UIAbilityContext;
      const res = await CalendarSyncManager.syncWithPrompt(ctx, ExamCache.load());
      this.examCalendarSync = AppSettings.isExamCalendarSyncEnabled();
      RouterBus.toast(res.message);
    } finally {
      this.syncingCalendar = false;
    }
  }

  private updateCourseLead(minutes: number): void {
    this.courseLeadMin = minutes;
    AppSettings.setCourseReminderLeadMinutes(minutes);
    ReminderScheduler.reschedule(ScheduleRepository.cached(), ExamCache.load()).catch(() => {});
    RouterBus.toast(`已设为上课前 ${minutes} 分钟本地提醒`);
  }

  private updateExamLead(minutes: number): void {
    this.examLeadMin = minutes;
    AppSettings.setExamReminderLeadMinutes(minutes);
    ReminderScheduler.reschedule(ScheduleRepository.cached(), ExamCache.load()).catch(() => {});
    if (this.examCalendarSync) {
      CalendarSyncManager.syncIfPermitted(ExamCache.load()).catch(() => {});
    }
    RouterBus.toast(`已设为考试前 ${minutes} 分钟提醒`);
  }

  private pal(): ThemePalette {
    const _r = this.rev;
    const _d = this.sysDark;
    return AppearanceStore.palette();
  }

  aboutToAppear(): void {
    RouterBus.setDiagPage('Settings');
    this.cfg = AppearanceStore.current();
    this.customHex = rgbToHex(this.cfg.customAccent);
  }

  private commitCfg(next: AppearanceConfig): void {
    AppearanceStore.save(next);
    this.cfg = AppearanceStore.current();
  }

  private async pickBackgroundImage(): Promise<void> {
    try {
      const picker = new photoAccessHelper.PhotoViewPicker();
      const opts = new photoAccessHelper.PhotoSelectOptions();
      opts.MIMEType = photoAccessHelper.PhotoViewMIMETypes.IMAGE_TYPE;
      opts.maxSelectNumber = 1;
      const result = await picker.select(opts);
      if (result.photoUris.length === 0) {
        return;
      }
      const saved = AppearanceStore.copyPickedImage(result.photoUris[0]);
      if (!saved) {
        RouterBus.toast('图片读取失败');
        return;
      }
      const next = this.cfg.clone();
      next.style = BackgroundStyle.IMAGE;
      next.imagePath = saved;
      next.imageScale = 1.0;
      next.imageOffsetX = 0;
      next.imageOffsetY = 0;
      this.commitCfg(next);
      this.editorDraft = next.clone();
      this.showBgEditor = true;
    } catch (_e) {
      RouterBus.toast('已取消或无法打开相册');
    }
  }

  private applyCustomHex(): void {
    const cleaned = this.customHex.trim().replace(/^#/, '');
    if (!/^[0-9a-fA-F]{6}$/.test(cleaned)) {
      RouterBus.toast('请输入 6 位十六进制颜色，例如 0056A6');
      return;
    }
    const next = this.cfg.clone();
    next.accentId = 'CUSTOM';
    next.customAccent = parseInt(cleaned, 16) & 0xFFFFFF;
    this.commitCfg(next);
    this.showCustomColor = false;
  }

  private clearWebCache(): void {
    try {
      const c = new webview.WebviewController();
      c.removeCache(true);
    } catch (_e) {
      // ignore unattached controller
    }
    RouterBus.toast('网页缓存已请求清除');
  }

  @Builder
  private buildBgEditor() {
    Stack({ alignContent: Alignment.Bottom }) {
      AppBackgroundLayer({ overrideConfig: this.editorDraft })
        .onAreaChange((_o: Area, n: Area) => {
          this.editorW = Number(n.width) || 360;
          this.editorH = Number(n.height) || 780;
        })
        .gesture(
          PanGesture()
            .onActionStart(() => {
              this.dragStartX = this.editorDraft.imageOffsetX;
              this.dragStartY = this.editorDraft.imageOffsetY;
            })
            .onActionUpdate((e: GestureEvent) => {
              const next = this.editorDraft.clone();
              next.imageOffsetX = Math.max(-3, Math.min(3, this.dragStartX + e.offsetX / Math.max(1, this.editorW)));
              next.imageOffsetY = Math.max(-3, Math.min(3, this.dragStartY + e.offsetY / Math.max(1, this.editorH)));
              this.editorDraft = next;
            })
        )

      Column({ space: 10 }) {
        Text('拖动屏幕可调整背景图片位置')
          .fontSize(12)
          .fontColor(this.pal().onSurfaceVariant)
        Row() {
          Text(`缩放 ${this.editorDraft.imageScale.toFixed(2)}x`).fontSize(12).fontColor(this.pal().onSurface).width(84)
          Slider({ value: this.editorDraft.imageScale * 100, min: 30, max: 300, step: 5 })
            .layoutWeight(1)
            .selectedColor(this.pal().primary)
            .onChange((v: number) => {
              const next = this.editorDraft.clone();
              next.imageScale = v / 100.0;
              this.editorDraft = next;
            })
        }.width('100%')
        Row() {
          Text(`透明度 ${this.editorDraft.opacity}%`).fontSize(12).fontColor(this.pal().onSurface).width(84)
          Slider({ value: this.editorDraft.opacity, min: 0, max: 100, step: 1 })
            .layoutWeight(1)
            .selectedColor(this.pal().primary)
            .onChange((v: number) => {
              const next = this.editorDraft.clone();
              next.opacity = Math.round(v);
              this.editorDraft = next;
            })
        }.width('100%')
        Row() {
          Text(`模糊 ${this.editorDraft.blurRadius}vp`).fontSize(12).fontColor(this.pal().onSurface).width(84)
          Slider({ value: this.editorDraft.blurRadius, min: 0, max: 30, step: 1 })
            .layoutWeight(1)
            .selectedColor(this.pal().primary)
            .onChange((v: number) => {
              const next = this.editorDraft.clone();
              next.blurRadius = Math.round(v);
              this.editorDraft = next;
            })
        }.width('100%')
        Row({ space: 10 }) {
          Text('重置位置')
            .fontSize(13)
            .fontColor(this.pal().primary)
            .padding(8)
            .onClick(() => {
              const next = this.editorDraft.clone();
              next.imageScale = 1.0;
              next.imageOffsetX = 0;
              next.imageOffsetY = 0;
              this.editorDraft = next;
            })
          Blank()
          Button('取消')
            .height(36)
            .backgroundColor(this.pal().secondaryContainer)
            .fontColor(this.pal().onSecondaryContainer)
            .onClick(() => {
              this.showBgEditor = false;
            })
          Button('保存')
            .height(36)
            .backgroundColor(this.pal().primary)
            .fontColor(this.pal().onPrimary)
            .onClick(() => {
              this.commitCfg(this.editorDraft);
              this.showBgEditor = false;
              RouterBus.toast('背景已保存');
            })
        }.width('100%')
      }
      .width('100%')
      .padding(18)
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
          TopBar({ title: '设置' })
          Scroll() {
            Column({ space: 14 }) {
              Text('外观')
                .fontSize(13)
                .fontWeight(600)
                .fontColor(this.pal().onSurfaceVariant)
                .width('100%')
              Column({ space: 12 }) {
                Text('主题模式').fontSize(14).fontWeight(FontWeight.Medium).fontColor(this.pal().onSurface)
                Row({ space: 8 }) {
                  SettingChip({
                    label: '跟随系统',
                    selected: this.cfg.mode === ThemeMode.SYSTEM,
                    onTap: () => {
                      const n = this.cfg.clone();
                      n.mode = ThemeMode.SYSTEM;
                      this.commitCfg(n);
                    }
                  })
                  SettingChip({
                    label: '亮色',
                    selected: this.cfg.mode === ThemeMode.LIGHT,
                    onTap: () => {
                      const n = this.cfg.clone();
                      n.mode = ThemeMode.LIGHT;
                      this.commitCfg(n);
                    }
                  })
                  SettingChip({
                    label: '暗色',
                    selected: this.cfg.mode === ThemeMode.DARK,
                    onTap: () => {
                      const n = this.cfg.clone();
                      n.mode = ThemeMode.DARK;
                      this.commitCfg(n);
                    }
                  })
                }

                Divider().color(this.pal().outline).opacity(0.35)
                Text('强调色').fontSize(14).fontWeight(FontWeight.Medium).fontColor(this.pal().onSurface)
                Scroll() {
                  Row({ space: 8 }) {
                    ForEach(ACCENT_PRESETS, (preset: AccentPreset) => {
                      SettingAccentChip({
                        label: preset.label,
                        swatchColor: rgbToHex(preset.id === 'CUSTOM' ? this.cfg.customAccent : preset.rgb),
                        selected: this.cfg.accentId === preset.id,
                        onTap: () => {
                          if (preset.id === 'CUSTOM') {
                            this.customHex = rgbToHex(this.cfg.customAccent);
                            this.showCustomColor = true;
                          } else {
                            const n = this.cfg.clone();
                            n.accentId = preset.id;
                            this.commitCfg(n);
                          }
                        }
                      })
                    }, (p: AccentPreset) => p.id)
                  }
                }
                .scrollable(ScrollDirection.Horizontal)
                .scrollBar(BarState.Off)
                .width('100%')

                if (this.showCustomColor) {
                  Row({ space: 8 }) {
                    TextInput({ placeholder: '#0056A6', text: this.customHex })
                      .layoutWeight(1)
                      .height(40)
                      .fontSize(14)
                      .fontColor(this.pal().onSurface)
                      .backgroundColor(this.pal().surfaceCardSoft)
                      .borderRadius(10)
                      .padding({ left: 10, right: 10 })
                      .onChange((v: string) => {
                        this.customHex = v;
                      })
                    Button('应用')
                      .height(38)
                      .fontSize(13)
                      .backgroundColor(this.pal().primary)
                      .fontColor(this.pal().onPrimary)
                      .onClick(() => this.applyCustomHex())
                  }.width('100%')
                }

                Divider().color(this.pal().outline).opacity(0.35)
                Text('主页背景').fontSize(14).fontWeight(FontWeight.Medium).fontColor(this.pal().onSurface)
                Row({ space: 8 }) {
                  SettingChip({
                    label: '无',
                    selected: this.cfg.style === BackgroundStyle.NONE,
                    onTap: () => {
                      const n = this.cfg.clone();
                      n.style = BackgroundStyle.NONE;
                      this.commitCfg(n);
                    }
                  })
                  SettingChip({
                    label: '花纹',
                    selected: this.cfg.style === BackgroundStyle.PATTERN,
                    onTap: () => {
                      const n = this.cfg.clone();
                      n.style = BackgroundStyle.PATTERN;
                      this.commitCfg(n);
                    }
                  })
                  SettingChip({
                    label: '图片',
                    selected: this.cfg.style === BackgroundStyle.IMAGE,
                    onTap: () => {
                      if (this.cfg.imagePath) {
                        const n = this.cfg.clone();
                        n.style = BackgroundStyle.IMAGE;
                        this.commitCfg(n);
                      } else {
                        this.pickBackgroundImage().catch(() => {});
                      }
                    }
                  })
                }

                if (this.cfg.style === BackgroundStyle.PATTERN) {
                  Row({ space: 8 }) {
                    SettingChip({
                      label: '玉兰花纹',
                      selected: this.cfg.pattern === PatternStyle.MAGNOLIA,
                      onTap: () => {
                        const n = this.cfg.clone();
                        n.pattern = PatternStyle.MAGNOLIA;
                        this.commitCfg(n);
                      }
                    })
                    SettingChip({
                      label: '大工花纹',
                      selected: this.cfg.pattern === PatternStyle.DUT,
                      onTap: () => {
                        const n = this.cfg.clone();
                        n.pattern = PatternStyle.DUT;
                        this.commitCfg(n);
                      }
                    })
                  }
                }

                Divider().color(this.pal().outline).opacity(0.35)
                Row({ space: 10 }) {
                  Column({ space: 2 }) {
                    Text('使用优化图标').fontSize(14).fontWeight(FontWeight.Medium).fontColor(this.pal().onSurface)
                    Text('仅部分服务有优化图标；关闭后显示学校下发的原版图标').fontSize(12).fontColor(this.pal().onSurfaceVariant)
                  }
                  .alignItems(HorizontalAlign.Start)
                  .layoutWeight(1)
                  Toggle({ type: ToggleType.Switch, isOn: this.optimizedIcons })
                    .selectedColor(this.pal().primary)
                    .onChange((v: boolean) => {
                      this.optimizedIcons = v;
                      AppSettings.setOptimizedIconsEnabled(v);
                    })
                }
                .width('100%')

                Divider().color(this.pal().outline).opacity(0.35)
                Row({ space: 10 }) {
                  Column({ space: 2 }) {
                    Text('鸿蒙粒子特效').fontSize(14).fontWeight(FontWeight.Medium).fontColor(this.pal().onSurface)
                    Text('在主页、玉兰卡与虚拟卡卡片展示原生流光粒子动效').fontSize(12).fontColor(this.pal().onSurfaceVariant)
                  }
                  .alignItems(HorizontalAlign.Start)
                  .layoutWeight(1)
                  Toggle({ type: ToggleType.Switch, isOn: this.particleEffects })
                    .selectedColor(this.pal().primary)
                    .onChange((v: boolean) => {
                      this.particleEffects = v;
                      AppSettings.setParticleEffectsEnabled(v);
                    })
                }
                .width('100%')

                if (this.cfg.style !== BackgroundStyle.NONE) {
                  Row() {
                    Text(`不透明度 ${this.cfg.opacity}%`).fontSize(12).fontColor(this.pal().onSurfaceVariant).width(92)
                    Slider({ value: this.cfg.opacity, min: 0, max: 100, step: 1 })
                      .layoutWeight(1)
                      .selectedColor(this.pal().primary)
                      .onChange((v: number) => {
                        const n = this.cfg.clone();
                        n.opacity = Math.round(v);
                        this.commitCfg(n);
                      })
                  }.width('100%')
                }

                if (this.cfg.style === BackgroundStyle.IMAGE) {
                  Row({ space: 10 }) {
                    Button('更换图片')
                      .height(34)
                      .fontSize(12)
                      .backgroundColor(this.pal().secondaryContainer)
                      .fontColor(this.pal().onSecondaryContainer)
                      .onClick(() => {
                        this.pickBackgroundImage().catch(() => {});
                      })
                    if (this.cfg.imagePath) {
                      Button('调整位置/模糊')
                        .height(34)
                        .fontSize(12)
                        .backgroundColor(this.pal().primaryContainer)
                        .fontColor(this.pal().onPrimaryContainer)
                        .onClick(() => {
                          this.editorDraft = this.cfg.clone();
                          this.showBgEditor = true;
                        })
                    }
                    Text('清除')
                      .fontSize(12)
                      .fontColor(this.pal().error)
                      .padding(6)
                      .onClick(() => {
                        AppearanceStore.clearBackgroundImages();
                        const n = this.cfg.clone();
                        n.style = BackgroundStyle.NONE;
                        n.imagePath = null;
                        this.commitCfg(n);
                      })
                  }
                }
              }
              .width('100%')
              .padding(16)
              .borderRadius(20)
              .backgroundColor(this.pal().surfaceCard)
              .alignItems(HorizontalAlign.Start)

              // 校区切换（含盘锦校区）
              Text('校区')
                .fontSize(13)
                .fontWeight(600)
                .fontColor(this.pal().onSurfaceVariant)
                .width('100%')
              Column({ space: 10 }) {
                Text('校园网校区').fontSize(15).fontWeight(FontWeight.Medium).fontColor(this.pal().onSurface)
                Text(campusFromId(this.campusId) === Campus.PANJIN
                  ? '盘锦校区：锐捷自助中心（自动走统一认证 SSO）'
                  : '主校区：Dr.COM 接口与微哨网络自助')
                  .fontSize(12)
                  .fontColor(this.pal().onSurfaceVariant)
                Row({ space: 10 }) {
                  SettingChip({
                    label: '主校区',
                    selected: campusFromId(this.campusId) === Campus.MAIN,
                    onTap: () => {
                      if (campusFromId(this.campusId) !== Campus.MAIN) {
                        AppSettings.setCampus(Campus.MAIN);
                        RouterBus.toast(`已切换到${campusLabel(Campus.MAIN)}`);
                      }
                    }
                  })
                  SettingChip({
                    label: '盘锦校区',
                    selected: campusFromId(this.campusId) === Campus.PANJIN,
                    onTap: () => {
                      if (campusFromId(this.campusId) !== Campus.PANJIN) {
                        AppSettings.setCampus(Campus.PANJIN);
                        RouterBus.toast(`已切换到${campusLabel(Campus.PANJIN)}`);
                      }
                    }
                  })
                }
              }
              .width('100%')
              .padding(16)
              .borderRadius(20)
              .backgroundColor(this.pal().surfaceCard)
              .alignItems(HorizontalAlign.Start)

              // 桌面卡片、提醒与考试日历
              Text('桌面卡片、提醒与考试日历')
                .fontSize(13)
                .fontWeight(600)
                .fontColor(this.pal().onSurfaceVariant)
                .width('100%')
              Column() {
                SettingActionRow({
                  title: '添加桌面课程卡片',
                  sub: '在桌面显示当前课程、教室与接下来的课程（自动定时刷新）',
                  onTap: () => {
                    if (!WidgetUpdater.openScheduleWidgetManager()) {
                      RouterBus.toast('长按桌面 My大工 图标 → 服务卡片 → 添加「当前与下节课」');
                    }
                  }
                })
                Divider().color(this.pal().outline).opacity(0.35).margin({ left: 16, right: 16 })
                SettingToggleRow({
                  title: '考试日程同步华为日历',
                  sub: '自动将期末考试时间、考场和座位号写入「My大工考试日程」',
                  checked: this.examCalendarSync,
                  onChange: (v: boolean) => {
                    if (v) {
                      this.examCalendarSync = true;
                      this.runCalendarSyncWithPrompt().catch(() => {});
                    } else {
                      this.examCalendarSync = false;
                      AppSettings.setExamCalendarSyncEnabled(false);
                      RouterBus.toast('已关闭考试自动同步到日历');
                    }
                  }
                })
                Divider().color(this.pal().outline).opacity(0.35).margin({ left: 16, right: 16 })
                SettingActionRow({
                  title: this.syncingCalendar ? '正在同步考试到华为日历…' : '立即同步考试到华为日历',
                  sub: this.calSummaryText(),
                  onTap: () => {
                    this.runCalendarSyncWithPrompt().catch(() => {});
                  }
                })
                Divider().color(this.pal().outline).opacity(0.35).margin({ left: 16, right: 16 })
                Column({ space: 8 }) {
                  Text(`上课提前提醒：${this.courseLeadMin} 分钟`)
                    .fontSize(15)
                    .fontWeight(FontWeight.Medium)
                    .fontColor(this.pal().onSurface)
                  Text('作用于课前系统代理通知提醒')
                    .fontSize(12)
                    .fontColor(this.pal().onSurfaceVariant)
                  Flex({ wrap: FlexWrap.Wrap }) {
                    ForEach([5, 10, 15, 20, 30, 60], (m: number) => {
                      Row() {
                        SettingChip({
                          label: `${m}分`,
                          selected: this.courseLeadMin === m,
                          onTap: () => this.updateCourseLead(m)
                        })
                      }.margin({ right: 8, bottom: 8 })
                    }, (m: number) => `c_${m}`)
                  }
                }
                .width('100%')
                .padding({ left: 16, right: 16, top: 12, bottom: 6 })
                .alignItems(HorizontalAlign.Start)

                Divider().color(this.pal().outline).opacity(0.35).margin({ left: 16, right: 16 })
                Column({ space: 8 }) {
                  Text(`考试提前提醒：${this.examLeadMin} 分钟`)
                    .fontSize(15)
                    .fontWeight(FontWeight.Medium)
                    .fontColor(this.pal().onSurface)
                  Text('同时作用于华为日历考试日程与本地代理提醒')
                    .fontSize(12)
                    .fontColor(this.pal().onSurfaceVariant)
                  Flex({ wrap: FlexWrap.Wrap }) {
                    ForEach([15, 30, 60, 120], (m: number) => {
                      Row() {
                        SettingChip({
                          label: `${m}分`,
                          selected: this.examLeadMin === m,
                          onTap: () => this.updateExamLead(m)
                        })
                      }.margin({ right: 8, bottom: 8 })
                    }, (m: number) => `e_${m}`)
                  }
                }
                .width('100%')
                .padding({ left: 16, right: 16, top: 12, bottom: 6 })
                .alignItems(HorizontalAlign.Start)

                Divider().color(this.pal().outline).opacity(0.35).margin({ left: 16, right: 16 })
                SettingToggleRow({
                  title: '课程本地提醒',
                  sub: `上课前 ${this.courseLeadMin} 分钟发系统代理提醒`,
                  checked: this.courseReminder,
                  onChange: (v: boolean) => {
                    this.courseReminder = v;
                    AppSettings.setCourseReminderEnabled(v);
                    ReminderScheduler.reschedule(ScheduleRepository.cached(), ExamCache.load()).catch(() => {});
                  }
                })
                Divider().color(this.pal().outline).opacity(0.35).margin({ left: 16, right: 16 })
                SettingToggleRow({
                  title: '考试本地提醒',
                  sub: `考试前 ${this.examLeadMin} 分钟发系统代理提醒`,
                  checked: this.examReminder,
                  onChange: (v: boolean) => {
                    this.examReminder = v;
                    AppSettings.setExamReminderEnabled(v);
                    ReminderScheduler.reschedule(ScheduleRepository.cached(), ExamCache.load()).catch(() => {});
                  }
                })
                Divider().color(this.pal().outline).opacity(0.35).margin({ left: 16, right: 16 })
                SettingActionRow({
                  title: '发送测试提醒',
                  sub: '检查系统通知是否已允许展示',
                  onTap: () => {
                    NotificationHelper.notifyTestReminder();
                    RouterBus.toast('已发送测试提醒');
                  }
                })
              }
              .width('100%')
              .borderRadius(20)
              .backgroundColor(this.pal().surfaceCard)

              // 消息与监测
              Text('消息与监测')
                .fontSize(13)
                .fontWeight(600)
                .fontColor(this.pal().onSurfaceVariant)
                .width('100%')
              Column() {
                SettingToggleRow({
                  title: '新消息系统通知',
                  sub: '消息到达时在通知栏提醒',
                  checked: this.messageNotify,
                  onChange: (v: boolean) => {
                    this.messageNotify = v;
                    AppSettings.setMessageNotifyEnabled(v);
                  }
                })
                Divider().color(this.pal().outline).opacity(0.35).margin({ left: 16, right: 16 })
                SettingToggleRow({
                  title: '定时消息同步',
                  sub: '应用存活期间定期轮询新消息',
                  checked: this.messageBg,
                  onChange: (v: boolean) => {
                    this.messageBg = v;
                    AppSettings.setMessageBackgroundEnabled(v);
                  }
                })
              }
              .width('100%')
              .borderRadius(20)
              .backgroundColor(this.pal().surfaceCard)

              // 数据清理
              Text('数据')
                .fontSize(13)
                .fontWeight(600)
                .fontColor(this.pal().onSurfaceVariant)
                .width('100%')
              Column() {
                SettingActionRow({
                  title: '清除网页缓存',
                  sub: '清理登录态以外的网页缓存',
                  onTap: () => this.clearWebCache()
                })
                Divider().color(this.pal().outline).opacity(0.35).margin({ left: 16, right: 16 })
                SettingActionRow({
                  title: '清除消息缓存',
                  sub: '下次同步会重新建立消息基线',
                  onTap: () => {
                    MessageRepository.clearCache();
                    RouterBus.toast('消息缓存已清除');
                  }
                })
                Divider().color(this.pal().outline).opacity(0.35).margin({ left: 16, right: 16 })
                SettingActionRow({
                  title: '清除网络流量缓存',
                  sub: '下次打开网络自助会重新读取',
                  onTap: () => {
                    NetworkRepository.clearCache();
                    RouterBus.toast('网络缓存已清除');
                  }
                })
              }
              .width('100%')
              .borderRadius(20)
              .backgroundColor(this.pal().surfaceCard)

              // 开发者
              Text('开发者')
                .fontSize(13)
                .fontWeight(600)
                .fontColor(this.pal().onSurfaceVariant)
                .width('100%')
              Column() {
                SettingToggleRow({
                  title: '调试模式',
                  sub: '右下角显示「诊断」按钮，一键复制脱敏诊断快照',
                  checked: this.debugMode,
                  onChange: (v: boolean) => {
                    this.debugMode = v;
                    Diagnostics.setEnabled(v);
                  }
                })
              }
              .width('100%')
              .borderRadius(20)
              .backgroundColor(this.pal().surfaceCard)
            }
            .width('100%')
            .padding({ left: 18, right: 18, top: 8, bottom: 28 })
          }
          .width('100%')
          .layoutWeight(1)
          .align(Alignment.TopStart)
        }
        .width('100%')
        .height('100%')
        .backgroundColor(this.pal().background)

        if (this.showBgEditor) {
          this.buildBgEditor()
        }
      }
      .width('100%')
      .height('100%')
    }
    .hideTitleBar(true)
  }
}
