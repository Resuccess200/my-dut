import { AppearanceStore, KEY_STORAGE_APPEARANCE_REV, KEY_STORAGE_IS_DARK, ThemePalette } from '../data/Appearance';
import { AuthManager } from '../data/AuthManager';
import { CardInfo, CardRepository, KEY_STORAGE_CARD_REV } from '../data/CardRepository';
import { ECARD_GRID_APPS, EcardAppItem, EcardPlatform, EcardSessionData } from '../data/EcardPlatform';
import { ModuleCatalog } from '../data/ModuleCatalog';
import { RouterBus } from '../utils/RouterBus';
import { EcardAuthHiddenWeb } from '../web/HiddenWebHost';
import { ScanHelper } from '../web/ScanHelper';
import { AmbientParticleLayer, FailureView, LoadingView, moduleSymbol, TopBar } from './CommonViews';

@Component
export struct CardPage {
  @StorageProp(KEY_STORAGE_APPEARANCE_REV) rev: number = 0;
  @StorageProp(KEY_STORAGE_IS_DARK) sysDark: boolean = false;
  @StorageProp(KEY_STORAGE_CARD_REV) @Watch('onCardCacheChanged') cardRev: number = 0;
  @State loading: boolean = true;
  @State pullRefreshing: boolean = false;
  @State loadingText: string = '正在同步玉兰卡信息…';
  @State info: CardInfo | null = CardRepository.cached();
  @State session: EcardSessionData | null = EcardPlatform.cachedSession();
  @State hideBalance: boolean = false;
  @State webFallback: boolean = false;
  @State failed: boolean = false;
  @State scanBusy: boolean = false;

  @Builder
  private cardParticleOverlay() {
    AmbientParticleLayer({ mode: 'blue_card', accentColor: '#80D8FF' })
  }

  private pal(): ThemePalette {
    const _r = this.rev;
    const _d = this.sysDark;
    return AppearanceStore.palette();
  }

  onCardCacheChanged(): void {
    const cached = CardRepository.cached();
    if (cached) {
      this.info = cached;
    }
  }

  aboutToAppear(): void {
    RouterBus.setDiagPage('Card');
    if (this.info !== null || (this.session !== null && this.session.balance.length > 0)) {
      this.loading = false;
    }
    this.load(false).catch(() => {});
  }

  private async load(forceSession: boolean): Promise<void> {
    this.webFallback = false;
    this.failed = false;
    if (this.info === null && this.session === null) {
      this.loading = true;
      this.loadingText = '正在同步玉兰卡信息…';
    }
    AuthManager.injectSession();

    const results = await Promise.all([
      CardRepository.load().catch(() => null),
      EcardPlatform.ensureSession(forceSession).catch(() => null)
    ]);
    const cardRes = results[0];
    const sess = results[1];

    if (sess) {
      this.session = sess;
      if (sess.balance.length > 0) {
        this.info = new CardInfo(sess.balance, null, '玉兰卡服务平台');
      }
    }
    if (cardRes && cardRes.kind === 'ok' && cardRes.info) {
      this.info = cardRes.info;
    }

    if (this.info !== null || this.session !== null) {
      this.loading = false;
      this.failed = false;
    } else {
      this.loadingText = '正在同步余额，请稍候…';
      this.webFallback = true;
    }
    this.pullRefreshing = false;
  }

  private balanceDisplay(): string {
    const raw = this.info ? this.info.balance : (this.session ? this.session.balance : '');
    if (raw.length === 0) {
      return '¥ —';
    }
    if (this.hideBalance) {
      return '¥ ****';
    }
    return CardRepository.formatMoney(raw);
  }

  private openOfficialHome(): void {
    AuthManager.injectSession();
    const url = this.session && this.session.openid.length > 0
      ? `https://card.m.dlut.edu.cn/home/openHomePage?openid=${encodeURIComponent(this.session.openid)}`
      : ModuleCatalog.ECARD_HOME;
    RouterBus.openWeb(url, '玉兰卡（网页版）', false, true);
  }

  private async openDirectEcardUrl(targetBuilder: (openid: string) => string, title: string, fallbackMatch: string = ''): Promise<void> {
    AuthManager.injectSession();
    let sess = this.session;
    if (!sess || sess.openid.length === 0) {
      RouterBus.toast('正在建立玉兰卡会话…');
      sess = await EcardPlatform.ensureSession(false);
      if (sess) {
        this.session = sess;
      }
    }
    if (sess && sess.openid.length > 0) {
      RouterBus.openWeb(targetBuilder(sess.openid), title, false, true);
    } else {
      RouterBus.openWeb(ModuleCatalog.ECARD_HOME, title, false, true, fallbackMatch.length > 0 ? `https://card.m.dlut.edu.cn${fallbackMatch}` : '', fallbackMatch);
    }
  }

  private handleAppTap(app: EcardAppItem): void {
    if (app.nativeAction === 'recharge') {
      RouterBus.push('CardRecharge');
      return;
    }
    if (app.nativeAction === 'virtual_card') {
      RouterBus.push('VirtualCard');
      return;
    }
    this.openDirectEcardUrl(
      (openid: string) => EcardPlatform.buildAppUrl(app, openid),
      app.title,
      app.path
    ).catch(() => {});
  }

  private async handleScanTap(): Promise<void> {
    if (this.scanBusy) {
      return;
    }
    this.scanBusy = true;
    try {
      const outcome = await ScanHelper.scanQr(this.getUIContext().getHostContext()!);
      if (!outcome.ok || outcome.rawValue.trim().length === 0) {
        return;
      }
      RouterBus.toast('正在处理扫码结果…');
      const res = await EcardPlatform.scanConsume(outcome.rawValue.trim());
      if (res.redirectUrl.length > 0) {
        RouterBus.openWeb(res.redirectUrl, '扫码服务', false, true);
      } else if (res.ok) {
        RouterBus.toast(`${res.title}：${res.message}`);
        this.load(false).catch(() => {});
      } else {
        RouterBus.toast(res.message || '扫码失败');
      }
    } finally {
      this.scanBusy = false;
    }
  }

  build() {
    NavDestination() {
      Stack() {
        Column() {
          TopBar({
            title: '玉兰卡',
            showRefresh: true,
            onRefresh: () => {
              this.load(true).catch(() => {});
            },
            actionText: '网页版',
            onAction: () => this.openOfficialHome()
          })

          if (this.loading && this.info === null && this.session === null) {
            LoadingView({ title: this.loadingText })
          } else if (this.failed && this.info === null && this.session === null) {
            FailureView({
              title: '玉兰卡信息读取失败',
              message: '余额暂时没有读到，请重试，或打开官方网页版查看。',
              primaryLabel: '去登录',
              onPrimary: () => RouterBus.openLogin(),
              secondaryLabel: '重试',
              onSecondary: () => {
                this.load(true).catch(() => {});
              },
              tertiaryLabel: '网页版',
              onTertiary: () => this.openOfficialHome()
            })
          } else {
            Refresh({ refreshing: $$this.pullRefreshing }) {
              Scroll() {
              Column({ space: 14 }) {
                // 1. 复刻官方玉兰卡蓝卡主视觉 + 鸿蒙原生粒子流光
                Column({ space: 14 }) {
                  Row({ space: 10 }) {
                    Stack({ alignContent: Alignment.Center }) {
                      SymbolGlyph($r('sys.symbol.creditcard_fill'))
                        .fontSize(22)
                        .fontColor(['#FFFFFF'])
                    }
                    .width(42)
                    .height(42)
                    .borderRadius(21)
                    .backgroundColor('#28FFFFFF')

                    Column({ space: 2 }) {
                      Text('大连理工大学')
                        .fontSize(13)
                        .fontColor('#D6E9FF')
                      Text(AuthManager.displayName() ?? (this.session?.holderName || '已登录用户'))
                        .fontSize(17)
                        .fontWeight(FontWeight.Bold)
                        .fontColor('#FFFFFF')
                        .maxLines(1)
                        .textOverflow({ overflow: TextOverflow.Ellipsis })
                    }
                    .alignItems(HorizontalAlign.Start)
                    .layoutWeight(1)

                    Row({ space: 4 }) {
                      Text('个人中心')
                        .fontSize(12)
                        .fontWeight(FontWeight.Medium)
                        .fontColor('#FFFFFF')
                      SymbolGlyph($r('sys.symbol.chevron_right'))
                        .fontSize(12)
                        .fontColor(['#D6E9FF'])
                    }
                    .padding({ left: 10, right: 8, top: 6, bottom: 6 })
                    .borderRadius(16)
                    .backgroundColor('#2AFFFFFF')
                    .onClick(() => {
                      this.openDirectEcardUrl(
                        (openid: string) => EcardPlatform.buildAccountUrl(openid),
                        '个人中心',
                        '/myaccount/openMyAccount'
                      ).catch(() => {});
                    })
                  }
                  .width('100%')

                  Row({ space: 10 }) {
                    Text(this.balanceDisplay())
                      .fontSize(38)
                      .fontWeight(FontWeight.Bold)
                      .fontColor('#FFFFFF')
                      .maxLines(1)
                    Stack({ alignContent: Alignment.Center }) {
                      SymbolGlyph(this.hideBalance ? $r('sys.symbol.eye_slash') : $r('sys.symbol.eye'))
                        .fontSize(19)
                        .fontColor(['#D6E9FF'])
                    }
                    .width(34)
                    .height(34)
                    .borderRadius(17)
                    .backgroundColor('#1EFFFFFF')
                    .onClick(() => {
                      this.hideBalance = !this.hideBalance;
                    })
                  }
                  .width('100%')
                  .justifyContent(FlexAlign.Center)
                  .padding({ top: 4, bottom: 4 })

                  Row() {
                    Text(`账户状态：${this.session?.statusText || '正常'}`)
                      .fontSize(12)
                      .fontColor('#D6E9FF')
                    Blank()
                    if (this.session && this.session.expiryText.length > 0) {
                      Text(`有效期：${this.session.expiryText}`)
                        .fontSize(12)
                        .fontColor('#D6E9FF')
                    } else if (AuthManager.studentNumber()) {
                      Text(`学号：${AuthManager.studentNumber()!}`)
                        .fontSize(12)
                        .fontColor('#D6E9FF')
                    }
                  }
                  .width('100%')
                }
                .width('100%')
                .padding({ left: 20, right: 20, top: 18, bottom: 18 })
                .clip(true)
                .borderRadius(24)
                .linearGradient({
                  angle: 135,
                  colors: [['#004B97', 0.0], ['#0A6FD0', 1.0]]
                })
                .overlay(this.cardParticleOverlay())
                .shadow({ radius: 14, color: '#260056A6', offsetY: 5 })

                // 2. 双核心大入口：左「扫一扫」 | 右「虚拟卡」
                Row({ space: 12 }) {
                  Column({ space: 6 }) {
                    Stack({ alignContent: Alignment.Center }) {
                      SymbolGlyph($r('sys.symbol.line_viewfinder'))
                        .fontSize(26)
                        .fontColor(['#0056A6'])
                    }
                    .width(46)
                    .height(46)
                    .borderRadius(16)
                    .backgroundColor('#E5F0FF')
                    Text(this.scanBusy ? '扫码中…' : '扫一扫')
                      .fontSize(14)
                      .fontWeight(600)
                      .fontColor(this.pal().onSurface)
                  }
                  .layoutWeight(1)
                  .padding({ top: 14, bottom: 14 })
                  .borderRadius(20)
                  .backgroundColor(this.pal().surfaceCard)
                  .alignItems(HorizontalAlign.Center)
                  .onClick(() => {
                    this.handleScanTap().catch(() => {});
                  })

                  Column({ space: 6 }) {
                    Stack({ alignContent: Alignment.Center }) {
                      SymbolGlyph($r('sys.symbol.qrcode'))
                        .fontSize(26)
                        .fontColor(['#FFFFFF'])
                    }
                    .width(46)
                    .height(46)
                    .borderRadius(16)
                    .backgroundColor('#0056A6')
                    Text('虚拟卡')
                      .fontSize(14)
                      .fontWeight(600)
                      .fontColor(this.pal().onSurface)
                  }
                  .layoutWeight(1)
                  .padding({ top: 14, bottom: 14 })
                  .borderRadius(20)
                  .backgroundColor(this.pal().surfaceCard)
                  .alignItems(HorizontalAlign.Center)
                  .onClick(() => {
                    RouterBus.push('VirtualCard');
                  })
                }
                .width('100%')

                // 3. 通知栏
                Row({ space: 10 }) {
                  Stack({ alignContent: Alignment.Center }) {
                    SymbolGlyph($r('sys.symbol.bell_fill'))
                      .fontSize(15)
                      .fontColor(['#E65100'])
                  }
                  .width(28)
                  .height(28)
                  .borderRadius(10)
                  .backgroundColor('#FFF0E0')

                  Text(this.session && this.session.noticeTitle.length > 0 ? this.session.noticeTitle : '玉兰卡公告通知')
                    .fontSize(13)
                    .fontColor(this.pal().onSurface)
                    .maxLines(1)
                    .textOverflow({ overflow: TextOverflow.Ellipsis })
                    .layoutWeight(1)

                  SymbolGlyph($r('sys.symbol.chevron_right'))
                    .fontSize(14)
                    .fontColor([this.pal().onSurfaceVariant])
                }
                .width('100%')
                .padding({ left: 14, right: 12, top: 11, bottom: 11 })
                .borderRadius(16)
                .backgroundColor(this.pal().surfaceCard)
                .onClick(() => {
                  this.openDirectEcardUrl(
                    (openid: string) => EcardPlatform.buildNoticeUrl(openid),
                    '玉兰卡通知',
                    '/notice/openMessageNoticeList'
                  ).catch(() => {});
                })

                // 4. 4 列服务宫格（全部 18 项功能）
                Column({ space: 12 }) {
                  Text('玉兰卡服务')
                    .fontSize(14)
                    .fontWeight(600)
                    .fontColor(this.pal().onSurface)
                    .width('100%')

                  GridRow({ columns: 4, gutter: { x: 6, y: 14 } }) {
                    ForEach(ECARD_GRID_APPS, (app: EcardAppItem) => {
                      GridCol() {
                        Column({ space: 6 }) {
                          Stack({ alignContent: Alignment.Center }) {
                            SymbolGlyph(moduleSymbol(app.iconKey))
                              .fontSize(22)
                              .fontColor([app.accentColor])
                          }
                          .width(46)
                          .height(46)
                          .borderRadius(15)
                          .backgroundColor(app.bgTint)

                          Text(app.title)
                            .fontSize(11)
                            .fontColor(this.pal().onSurface)
                            .maxLines(1)
                            .textOverflow({ overflow: TextOverflow.Ellipsis })
                            .textAlign(TextAlign.Center)
                        }
                        .width('100%')
                        .alignItems(HorizontalAlign.Center)
                        .onClick(() => this.handleAppTap(app))
                      }
                    }, (app: EcardAppItem) => app.id)
                  }
                  .width('100%')
                }
                .width('100%')
                .padding({ left: 14, right: 14, top: 16, bottom: 18 })
                .borderRadius(22)
                .backgroundColor(this.pal().surfaceCard)
              }
              .width('100%')
              .padding({ left: 16, right: 16, top: 8, bottom: 28 })
            }
            .width('100%')
            .height('100%')
            .align(Alignment.TopStart)
            .scrollBar(BarState.Off)
            }
            .width('100%')
            .layoutWeight(1)
            .onRefreshing(() => {
              this.load(true).catch(() => {
                this.pullRefreshing = false;
              });
            })
          }
        }
        .width('100%')
        .height('100%')
        .backgroundColor(this.pal().background)

        if (this.webFallback) {
          EcardAuthHiddenWeb({
            onSession: (sess: EcardSessionData) => {
              this.webFallback = false;
              this.session = sess;
              if (sess.balance.length > 0) {
                CardRepository.cache(sess.balance);
                this.info = new CardInfo(sess.balance, null, '官方玉兰卡网页');
              }
              this.loading = false;
              this.failed = false;
            },
            onNeedLogin: () => {
              this.webFallback = false;
              this.loading = false;
              this.failed = true;
            },
            onFailure: () => {
              this.webFallback = false;
              this.loading = false;
              this.failed = true;
            }
          })
        }
      }
      .width('100%')
      .height('100%')
    }
    .hideTitleBar(true)
    .onShown(() => {
      if (!this.loading && !this.webFallback) {
        this.load(false).catch(() => {});
      }
    })
  }
}
