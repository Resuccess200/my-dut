import {
  AppearanceConfig,
  AppearanceStore,
  BackgroundStyle,
  KEY_STORAGE_APPEARANCE_REV,
  KEY_STORAGE_IS_DARK,
  PatternStyle,
  ThemePalette
} from '../data/Appearance';
import { KEY_STORAGE_DEBUG, KEY_STORAGE_OPTIMIZED_ICONS, KEY_STORAGE_PARTICLES } from '../data/AppSettings';
import { AuthManager } from '../data/AuthManager';
import { OptimizedIcons } from '../data/DefaultOfficialServices';
import { Diagnostics } from '../data/Diagnostics';
import { KEY_STORAGE_UPDATE_REV, UpdateManager } from '../data/UpdateManager';
import {
  KEY_STORAGE_DIAG_EXTRA,
  KEY_STORAGE_DIAG_PAGE,
  KEY_STORAGE_STATUS_BAR,
  RouterBus
} from '../utils/RouterBus';

export interface TextSegment {
  text: string;
  isUrl: boolean;
}

export function splitLinkSegments(raw: string): TextSegment[] {
  const re = /(https?:\/\/[^\s<>"'）)】》]+)/g;
  const out: TextSegment[] = [];
  let last = 0;
  let m = re.exec(raw);
  while (m !== null) {
    if (m.index > last) {
      out.push({ text: raw.substring(last, m.index), isUrl: false });
    }
    out.push({ text: m[1], isUrl: true });
    last = m.index + m[1].length;
    m = re.exec(raw);
  }
  if (last < raw.length) {
    out.push({ text: raw.substring(last), isUrl: false });
  }
  return out;
}

export function formatRelativeDateLabel(timeMillis: number): string {
  if (timeMillis <= 0) {
    return '较早';
  }
  const now = new Date();
  const todayStart = new Date(now.getFullYear(), now.getMonth(), now.getDate()).getTime();
  const d = new Date(timeMillis);
  const targetStart = new Date(d.getFullYear(), d.getMonth(), d.getDate()).getTime();
  const diffDays = Math.round((todayStart - targetStart) / 86400000);
  if (diffDays === 0) {
    return '今天';
  }
  if (diffDays === 1) {
    return '昨天';
  }
  return `${d.getMonth() + 1} 月 ${d.getDate()} 日`;
}

export function formatHm(timeMillis: number): string {
  if (timeMillis <= 0) {
    return '';
  }
  const d = new Date(timeMillis);
  const h = d.getHours();
  const m = d.getMinutes();
  return `${h < 10 ? '0' : ''}${h}:${m < 10 ? '0' : ''}${m}`;
}

export function formatHms(timeMillis: number): string {
  const d = new Date(timeMillis);
  const h = d.getHours();
  const m = d.getMinutes();
  const s = d.getSeconds();
  return `${h < 10 ? '0' : ''}${h}:${m < 10 ? '0' : ''}${m}:${s < 10 ? '0' : ''}${s}`;
}

/** 仅挂载在 4 个主 Tab 下方的背景图层（纯色 / 角落花纹 / 自定义图片）。 */
@Component
export struct AppBackgroundLayer {
  @StorageProp(KEY_STORAGE_APPEARANCE_REV) rev: number = 0;
  @StorageProp(KEY_STORAGE_IS_DARK) sysDark: boolean = false;
  @Prop overrideConfig: AppearanceConfig | null = null;
  @State boxW: number = 360;
  @State boxH: number = 780;

  private cfg(): AppearanceConfig {
    const _r = this.rev;
    return this.overrideConfig ?? AppearanceStore.current();
  }

  private pal(): ThemePalette {
    const _r = this.rev;
    const _d = this.sysDark;
    return AppearanceStore.palette();
  }

  build() {
    Stack({ alignContent: Alignment.TopEnd }) {
      Column()
        .width('100%')
        .height('100%')
        .backgroundColor(this.pal().background)

      if (this.cfg().style === BackgroundStyle.PATTERN) {
        Image(this.cfg().pattern === PatternStyle.DUT ? $r('app.media.pattern_dut') : $r('app.media.pattern_magnolia'))
          .width(this.cfg().pattern === PatternStyle.DUT ? '40%' : '72%')
          .objectFit(ImageFit.Contain)
          .renderMode(ImageRenderMode.Template)
          .fillColor(this.pal().primary)
          .opacity(Math.min(0.82, Math.max(0, (this.cfg().opacity / 100.0) * 1.8)))
          .translate({
            x: this.cfg().pattern === PatternStyle.DUT ? this.boxW * 0.08 : this.boxW * 0.03,
            y: this.cfg().pattern === PatternStyle.DUT ? -this.boxW * 0.14 : -this.boxW * 0.12
          })
      } else if (this.cfg().style === BackgroundStyle.IMAGE && this.cfg().imagePath !== null) {
        Image(`file://${this.cfg().imagePath}`)
          .width('100%')
          .height('100%')
          .objectFit(ImageFit.Contain)
          .opacity(this.cfg().opacity / 100.0)
          .scale({ x: this.cfg().imageScale, y: this.cfg().imageScale })
          .translate({
            x: this.cfg().imageOffsetX * this.boxW,
            y: this.cfg().imageOffsetY * this.boxH
          })
          .blur(this.cfg().blurRadius)
      }

      if (this.overrideConfig === null) {
        AmbientParticleLayer({
          mode: 'page_bg',
          accentColor: this.pal().primary,
          darkBg: this.pal().dark
        })
      }
    }
    .width('100%')
    .height('100%')
    .clip(true)
    .hitTestBehavior(this.overrideConfig === null ? HitTestMode.None : HitTestMode.Default)
    .onAreaChange((_old: Area, next: Area) => {
      this.boxW = Number(next.width) || 360;
      this.boxH = Number(next.height) || 780;
    })
  }
}

/**
 * 鸿蒙原生 Particle 轻光粒特效层（支持全局开关，低粒子数 120fps 顺滑不遮挡交互）。
 */
@Component
export struct AmbientParticleLayer {
  @StorageProp(KEY_STORAGE_PARTICLES) particlesOn: boolean = true;
  @Prop mode: 'page_bg' | 'hero' | 'blue_card' = 'hero';
  @Prop accentColor: string = '#0056A6';
  @Prop darkBg: boolean = false;

  private colorPairPrimary(): [ResourceColor, ResourceColor] {
    if (this.mode === 'blue_card') {
      return ['#FFFFFF', '#9BE2FF'];
    }
    if (this.mode === 'page_bg') {
      return this.darkBg ? ['#6BA8FF', '#B3D4FF'] : [this.accentColor, '#64B5F6'];
    }
    return this.darkBg ? ['#7CC4FF', '#D6EBFF'] : [this.accentColor, '#4FA8FF'];
  }

  private colorPairSpark(): [ResourceColor, ResourceColor] {
    if (this.mode === 'blue_card') {
      return ['#E1F5FE', '#FFFFFF'];
    }
    return this.darkBg ? ['#FFFFFF', '#90CAF9'] : ['#78B9FF', this.accentColor];
  }

  private peakOpacityMain(): number {
    if (this.mode === 'blue_card') {
      return 0.42;
    }
    if (this.mode === 'page_bg') {
      return this.darkBg ? 0.24 : 0.18;
    }
    return this.darkBg ? 0.36 : 0.28;
  }

  private peakOpacitySpark(): number {
    if (this.mode === 'blue_card') {
      return 0.62;
    }
    if (this.mode === 'page_bg') {
      return this.darkBg ? 0.32 : 0.24;
    }
    return this.darkBg ? 0.48 : 0.36;
  }

  build() {
    if (this.particlesOn) {
      Particle({
        particles: [
          {
            emitter: {
              particle: {
                type: ParticleType.POINT,
                config: {
                  radius: this.mode === 'page_bg' ? 3.2 : 3.6
                },
                count: -1,
                lifetime: 4600,
                lifetimeRange: 1400
              },
              emitRate: this.mode === 'page_bg' ? 2 : 3,
              shape: ParticleEmitterShape.RECTANGLE,
              position: [0, 0],
              size: ['100%', '100%']
            },
            color: {
              range: this.colorPairPrimary()
            },
            opacity: {
              range: [0.0, 0.0],
              updater: {
                type: ParticleUpdater.CURVE,
                config: [
                  {
                    from: 0.0,
                    to: this.peakOpacityMain(),
                    startMillis: 0,
                    endMillis: 1400,
                    curve: Curve.EaseInOut
                  },
                  {
                    from: this.peakOpacityMain(),
                    to: 0.0,
                    startMillis: 2000,
                    endMillis: 4600,
                    curve: Curve.EaseInOut
                  }
                ]
              }
            },
            scale: {
              range: [0.55, 1.0],
              updater: {
                type: ParticleUpdater.CURVE,
                config: [
                  {
                    from: 0.55,
                    to: 1.15,
                    startMillis: 0,
                    endMillis: 2400,
                    curve: Curve.EaseOut
                  },
                  {
                    from: 1.15,
                    to: 0.45,
                    startMillis: 2400,
                    endMillis: 4600,
                    curve: Curve.EaseIn
                  }
                ]
              }
            },
            velocity: {
              speed: [6, 15],
              angle: [235, 305]
            }
          },
          {
            emitter: {
              particle: {
                type: ParticleType.POINT,
                config: {
                  radius: 1.7
                },
                count: -1,
                lifetime: 3200,
                lifetimeRange: 1000
              },
              emitRate: this.mode === 'page_bg' ? 2 : 4,
              shape: ParticleEmitterShape.RECTANGLE,
              position: [0, 0],
              size: ['100%', '100%']
            },
            color: {
              range: this.colorPairSpark()
            },
            opacity: {
              range: [0.0, 0.0],
              updater: {
                type: ParticleUpdater.CURVE,
                config: [
                  {
                    from: 0.0,
                    to: this.peakOpacitySpark(),
                    startMillis: 0,
                    endMillis: 1000,
                    curve: Curve.EaseOut
                  },
                  {
                    from: this.peakOpacitySpark(),
                    to: 0.0,
                    startMillis: 1500,
                    endMillis: 3200,
                    curve: Curve.EaseIn
                  }
                ]
              }
            },
            scale: {
              range: [0.6, 1.0],
              updater: {
                type: ParticleUpdater.CURVE,
                config: [
                  {
                    from: 0.6,
                    to: 1.25,
                    startMillis: 0,
                    endMillis: 1600,
                    curve: Curve.EaseInOut
                  },
                  {
                    from: 1.25,
                    to: 0.5,
                    startMillis: 1600,
                    endMillis: 3200,
                    curve: Curve.EaseInOut
                  }
                ]
              }
            },
            velocity: {
              speed: [10, 22],
              angle: [220, 320]
            }
          }
        ]
      })
        .width('100%')
        .height('100%')
        .hitTestBehavior(HitTestMode.None)
    }
  }
}

export function moduleSymbol(key: string): Resource {
  switch (key) {
    case 'calendar':
      return $r('sys.symbol.calendar');
    case 'doc_text':
      return $r('sys.symbol.doc_text');
    case 'calendar_badge_clock':
      return $r('sys.symbol.calendar_badge_clock');
    case 'school':
      return $r('sys.symbol.school');
    case 'sport':
      return $r('sys.symbol.sport');
    case 'creditcard':
      return $r('sys.symbol.creditcard');
    case 'book_pages':
      return $r('sys.symbol.book_pages');
    case 'bookmark_book_closed':
      return $r('sys.symbol.bookmark_book_closed');
    case 'ticket_fill':
      return $r('sys.symbol.ticket_fill');
    case 'wifi':
      return $r('sys.symbol.wifi');
    case 'graduationcap':
      return $r('sys.symbol.graduationcap');
    case 'map':
      return $r('sys.symbol.map');
    case 'building':
      return $r('sys.symbol.building');
    case 'qrcode':
      return $r('sys.symbol.qrcode');
    case 'line_viewfinder':
      return $r('sys.symbol.line_viewfinder');
    case 'yuan_circle':
      return $r('sys.symbol.plus_circle_fill');
    case 'arrow_2_circlepath':
      return $r('sys.symbol.arrow_2_circlepath');
    case 'magnifyingglass':
      return $r('sys.symbol.magnifyingglass');
    case 'list_bullet':
      return $r('sys.symbol.list_bullet');
    case 'bolt_fill':
      return $r('sys.symbol.bolt_fill');
    case 'lock_fill':
      return $r('sys.symbol.lock_fill');
    case 'lock_open_fill':
      return $r('sys.symbol.lock_open_fill');
    case 'slider_horizontal_2':
      return $r('sys.symbol.slider_horizontal_2');
    case 'drop_fill':
      return $r('sys.symbol.drop_fill');
    case 'drop':
      return $r('sys.symbol.drop');
    case 'doc_plaintext':
      return $r('sys.symbol.doc_plaintext');
    case 'camera_fill':
      return $r('sys.symbol.camera_fill');
    case 'chart_bar':
      return $r('sys.symbol.map');
    case 'person_shield':
      return $r('sys.symbol.person_shield');
    case 'shield_checkered':
      return $r('sys.symbol.shield_checkered');
    case 'gearshape':
      return $r('sys.symbol.gearshape');
    case 'bell':
      return $r('sys.symbol.bell');
    case 'bell_badge_clock':
      return $r('sys.symbol.bell_badge_clock');
    case 'globe':
      return $r('sys.symbol.worldclock');
    default:
      return $r('sys.symbol.square_grid_2x2');
  }
}

/** 统一内页顶部栏，自动避让系统状态栏。 */
@Component
export struct TopBar {
  title: string = '';
  onBack: () => void = () => RouterBus.pop();
  showRefresh: boolean = false;
  onRefresh: () => void = () => {};
  actionText: string = '';
  onAction: () => void = () => {};
  @StorageProp(KEY_STORAGE_STATUS_BAR) statusBarVp: number = 36;
  @StorageProp(KEY_STORAGE_APPEARANCE_REV) rev: number = 0;
  @StorageProp(KEY_STORAGE_IS_DARK) sysDark: boolean = false;

  private pal(): ThemePalette {
    const _r = this.rev;
    const _d = this.sysDark;
    return AppearanceStore.palette();
  }

  build() {
    Row({ space: 6 }) {
      Stack({ alignContent: Alignment.Center }) {
        SymbolGlyph($r('sys.symbol.chevron_left'))
          .fontSize(22)
          .fontColor([this.pal().onSurface])
      }
      .width(40)
      .height(40)
      .borderRadius(20)
      .onClick(() => this.onBack())

      Text(this.title)
        .fontSize(19)
        .fontWeight(600)
        .fontColor(this.pal().onSurface)
        .layoutWeight(1)
        .maxLines(1)
        .textOverflow({ overflow: TextOverflow.Ellipsis })

      if (this.showRefresh) {
        Stack({ alignContent: Alignment.Center }) {
          SymbolGlyph($r('sys.symbol.arrow_clockwise'))
            .fontSize(20)
            .fontColor([this.pal().onSurface])
        }
        .width(38)
        .height(38)
        .borderRadius(19)
        .onClick(() => this.onRefresh())
      }
      if (this.actionText.length > 0) {
        Text(this.actionText)
          .fontSize(14)
          .fontWeight(FontWeight.Medium)
          .fontColor(this.pal().primary)
          .padding({ left: 10, right: 10, top: 8, bottom: 8 })
          .borderRadius(16)
          .onClick(() => this.onAction())
      }
    }
    .width('100%')
    .padding({ left: 8, right: 12, top: this.statusBarVp + 6, bottom: 8 })
    .backgroundColor(this.pal().background)
    .alignItems(VerticalAlign.Center)
  }
}

@Component
export struct LoadingView {
  title: string = '正在加载…';
  subtitle: string = '';
  @StorageProp(KEY_STORAGE_APPEARANCE_REV) rev: number = 0;
  @StorageProp(KEY_STORAGE_IS_DARK) sysDark: boolean = false;

  private pal(): ThemePalette {
    const _r = this.rev;
    const _d = this.sysDark;
    return AppearanceStore.palette();
  }

  build() {
    Column({ space: 10 }) {
      LoadingProgress()
        .width(42)
        .height(42)
        .color(this.pal().primary)
      Text(this.title)
        .fontSize(15)
        .fontWeight(FontWeight.Medium)
        .fontColor(this.pal().onSurface)
      if (this.subtitle.length > 0) {
        Text(this.subtitle)
          .fontSize(13)
          .fontColor(this.pal().onSurfaceVariant)
          .textAlign(TextAlign.Center)
      }
    }
    .width('100%')
    .layoutWeight(1)
    .padding(32)
    .justifyContent(FlexAlign.Center)
    .alignItems(HorizontalAlign.Center)
  }
}

@Component
export struct FailureView {
  title: string = '加载失败';
  message: string = '';
  primaryLabel: string = '重试';
  onPrimary: () => void = () => {};
  secondaryLabel: string = '';
  onSecondary: () => void = () => {};
  tertiaryLabel: string = '';
  onTertiary: () => void = () => {};
  @StorageProp(KEY_STORAGE_APPEARANCE_REV) rev: number = 0;
  @StorageProp(KEY_STORAGE_IS_DARK) sysDark: boolean = false;

  private pal(): ThemePalette {
    const _r = this.rev;
    const _d = this.sysDark;
    return AppearanceStore.palette();
  }

  build() {
    Column({ space: 10 }) {
      Text('!')
        .fontSize(24)
        .fontWeight(FontWeight.Bold)
        .fontColor(this.pal().error)
        .width(44)
        .height(44)
        .textAlign(TextAlign.Center)
        .borderRadius(22)
        .backgroundColor(this.pal().errorContainer)
      Text(this.title)
        .fontSize(17)
        .fontWeight(600)
        .fontColor(this.pal().onSurface)
        .textAlign(TextAlign.Center)
      if (this.message.length > 0) {
        Text(this.message)
          .fontSize(13)
          .fontColor(this.pal().onSurfaceVariant)
          .textAlign(TextAlign.Center)
          .lineHeight(19)
      }
      Row({ space: 10 }) {
        Button(this.primaryLabel)
          .backgroundColor(this.pal().primary)
          .fontColor(this.pal().onPrimary)
          .fontSize(14)
          .height(40)
          .onClick(() => this.onPrimary())
        if (this.secondaryLabel.length > 0) {
          Button(this.secondaryLabel)
            .backgroundColor(this.pal().secondaryContainer)
            .fontColor(this.pal().onSecondaryContainer)
            .fontSize(14)
            .height(40)
            .onClick(() => this.onSecondary())
        }
        if (this.tertiaryLabel.length > 0) {
          Text(this.tertiaryLabel)
            .fontSize(14)
            .fontColor(this.pal().primary)
            .padding({ left: 10, right: 10, top: 10, bottom: 10 })
            .onClick(() => this.onTertiary())
        }
      }
      .margin({ top: 8 })
    }
    .width('100%')
    .layoutWeight(1)
    .padding(32)
    .justifyContent(FlexAlign.Center)
    .alignItems(HorizontalAlign.Center)
  }
}

@Component
export struct LinkifiedTextView {
  content: string = '';
  fontSizeVal: number = 14;
  textColor: string = '#191C20';
  linkColor: string = '#0056A6';

  build() {
    Text() {
      ForEach(splitLinkSegments(this.content), (seg: TextSegment) => {
        if (seg.isUrl) {
          Span(seg.text)
            .fontColor(this.linkColor)
            .decoration({ type: TextDecorationType.Underline, color: this.linkColor })
            .onClick(() => {
              AuthManager.injectSession();
              RouterBus.openWeb(seg.text, '网页详情', false, true);
            })
        } else {
          Span(seg.text)
            .fontColor(this.textColor)
        }
      })
    }
    .fontSize(this.fontSizeVal)
    .lineHeight(this.fontSizeVal + 7)
  }
}

@Component
export struct OfficialBadgeIcon {
  @StorageProp(KEY_STORAGE_OPTIMIZED_ICONS) useOptimizedIcons: boolean = true;
  @Prop serviceName: string = '';
  @Prop isOfficial: boolean = false;
  @Prop @Watch('onIconUrlChanged') iconUrl: string | null = null;
  @Prop glyph: string = '服';
  @Prop bgColor: string = '#D6E3FF';
  @Prop fgColor: string = '#0056A6';
  @Prop boxSize: number = 42;
  @State failed: boolean = false;

  onIconUrlChanged(): void {
    this.failed = false;
  }

  private optimizedSymbolKey(): string | null {
    if (!this.isOfficial || !this.useOptimizedIcons || this.serviceName.trim().length === 0) {
      return null;
    }
    return OptimizedIcons.symbolKeyForName(this.serviceName);
  }

  build() {
    Stack({ alignContent: Alignment.Center }) {
      if (this.optimizedSymbolKey() !== null) {
        SymbolGlyph(moduleSymbol(this.optimizedSymbolKey()!))
          .fontSize(Math.round(this.boxSize * 0.52))
          .fontColor([this.fgColor])
      } else if (this.iconUrl && this.iconUrl.length > 0 && !this.failed) {
        Image(this.iconUrl)
          .width(this.boxSize)
          .height(this.boxSize)
          .borderRadius(12)
          .objectFit(ImageFit.Cover)
          .onError(() => {
            this.failed = true;
          })
      } else {
        SymbolGlyph(moduleSymbol(this.glyph))
          .fontSize(Math.round(this.boxSize * 0.52))
          .fontColor([this.fgColor])
      }
    }
    .width(this.boxSize)
    .height(this.boxSize)
    .borderRadius(12)
    .backgroundColor(this.bgColor)
  }
}

@Component
export struct DebugFab {
  @StorageProp(KEY_STORAGE_DEBUG) debugVisible: boolean = false;
  @StorageProp(KEY_STORAGE_DIAG_PAGE) pageName: string = 'Home';
  @StorageProp(KEY_STORAGE_DIAG_EXTRA) extra: string = '';

  build() {
    if (this.debugVisible) {
      Text('诊断')
        .fontSize(13)
        .fontWeight(FontWeight.Medium)
        .fontColor('#FFFFFF')
        .backgroundColor('#1565C0')
        .borderRadius(22)
        .padding({ left: 14, right: 14 })
        .height(42)
        .textAlign(TextAlign.Center)
        .shadow({ radius: 8, color: '#33000000', offsetY: 3 })
        .margin({ right: 16, bottom: 92 })
        .onClick(() => {
          const snap = Diagnostics.buildSnapshot(this.pageName, this.extra, AuthManager.diagLines());
          Diagnostics.copyText(snap);
          RouterBus.toast('诊断信息已复制');
        })
    }
  }
}

@Component
export struct UpdateDialogOverlay {
  @StorageProp(KEY_STORAGE_UPDATE_REV) rev: number = 0;
  @StorageProp(KEY_STORAGE_APPEARANCE_REV) aRev: number = 0;
  @StorageProp(KEY_STORAGE_IS_DARK) sysDark: boolean = false;

  private pal(): ThemePalette {
    const _a = this.aRev;
    const _d = this.sysDark;
    return AppearanceStore.palette();
  }

  build() {
    if (this.rev >= 0 && UpdateManager.dialogState.kind !== 'idle') {
      Stack({ alignContent: Alignment.Center }) {
        Column()
          .width('100%')
          .height('100%')
          .backgroundColor('#66000000')
          .onClick(() => {
            if (UpdateManager.dialogState.kind !== 'checking') {
              UpdateManager.dismissDialog();
            }
          })

        Column({ space: 12 }) {
          if (UpdateManager.dialogState.kind === 'checking') {
            Row({ space: 12 }) {
              LoadingProgress().width(28).height(28).color(this.pal().primary)
              Text('正在检查更新…').fontSize(15).fontColor(this.pal().onSurface)
            }
          } else if (UpdateManager.dialogState.kind === 'available' && UpdateManager.dialogState.info !== null) {
            Text(`发现新版本 ${UpdateManager.dialogState.info.version}`)
              .fontSize(18)
              .fontWeight(600)
              .fontColor(this.pal().onSurface)
            Scroll() {
              Text(UpdateManager.dialogState.info.releaseNotes)
                .fontSize(13)
                .lineHeight(20)
                .fontColor(this.pal().onSurfaceVariant)
            }
            .constraintSize({ maxHeight: 220 })
            Text('HarmonyOS 端暂不支持直接安装 APK，将打开 GitHub Release 页面查看。')
              .fontSize(11)
              .fontColor(this.pal().onSurfaceVariant)
            Row({ space: 10 }) {
              Blank()
              Text('稍后')
                .fontSize(14)
                .fontColor(this.pal().onSurfaceVariant)
                .padding({ left: 12, right: 12, top: 8, bottom: 8 })
                .onClick(() => UpdateManager.dismissDialog())
              Button('前往查看')
                .fontSize(14)
                .height(38)
                .backgroundColor(this.pal().primary)
                .fontColor(this.pal().onPrimary)
                .onClick(() => {
                  const url = UpdateManager.dialogState.info?.releaseUrl;
                  UpdateManager.dismissDialog();
                  UpdateManager.openReleasePage(url);
                })
            }
            .width('100%')
          } else if (UpdateManager.dialogState.kind === 'no_update') {
            Text('已是最新版本')
              .fontSize(17)
              .fontWeight(600)
              .fontColor(this.pal().onSurface)
            Text(`当前上游最新版本：${UpdateManager.dialogState.version}`)
              .fontSize(13)
              .fontColor(this.pal().onSurfaceVariant)
            Row() {
              Blank()
              Button('知道了')
                .fontSize(14)
                .height(36)
                .backgroundColor(this.pal().primary)
                .fontColor(this.pal().onPrimary)
                .onClick(() => UpdateManager.dismissDialog())
            }
            .width('100%')
          } else {
            Text('检查更新失败')
              .fontSize(17)
              .fontWeight(600)
              .fontColor(this.pal().onSurface)
            Text(UpdateManager.dialogState.message)
              .fontSize(13)
              .fontColor(this.pal().onSurfaceVariant)
            Row() {
              Blank()
              Button('关闭')
                .fontSize(14)
                .height(36)
                .backgroundColor(this.pal().primary)
                .fontColor(this.pal().onPrimary)
                .onClick(() => UpdateManager.dismissDialog())
            }
            .width('100%')
          }
        }
        .width('84%')
        .padding(22)
        .borderRadius(24)
        .backgroundColor(this.pal().background)
        .alignItems(HorizontalAlign.Start)
      }
      .width('100%')
      .height('100%')
    }
  }
}
