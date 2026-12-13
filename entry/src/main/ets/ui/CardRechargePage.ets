import { common, Want } from '@kit.AbilityKit';
import { webview } from '@kit.ArkWeb';
import { AppearanceStore, KEY_STORAGE_APPEARANCE_REV, KEY_STORAGE_IS_DARK, ThemePalette } from '../data/Appearance';
import { AuthManager } from '../data/AuthManager';
import { CardRepository } from '../data/CardRepository';
import { EcardPlatform, EcardSessionData } from '../data/EcardPlatform';
import { ModuleCatalog } from '../data/ModuleCatalog';
import { HttpUtil, WEISHAO_UA_SUFFIX } from '../utils/HttpUtil';
import { KEY_STORAGE_STATUS_BAR, RouterBus } from '../utils/RouterBus';
import { TopBar } from './CommonViews';

type PayMethodId = 'wechat' | 'alipay' | 'unionpay' | 'ccb';

interface AmountTile {
  id: string;
  label: string;
  amount: string;
}

interface PayOptionItem {
  id: PayMethodId;
  title: string;
  subtitle: string;
  accentColor: string;
  bgTint: string;
  icon: Resource;
}

const AMOUNT_TILES: AmountTile[] = [
  { id: '10', label: '10元', amount: '10' },
  { id: '20', label: '20元', amount: '20' },
  { id: '30', label: '30元', amount: '30' },
  { id: '50', label: '50元', amount: '50' },
  { id: '100', label: '100元', amount: '100' },
  { id: '200', label: '200元', amount: '200' },
  { id: 'custom', label: '自定义', amount: '' },
  { id: 'auto', label: '自动充值', amount: '' }
];

const PAY_OPTIONS: PayOptionItem[] = [
  {
    id: 'wechat',
    title: '微信支付',
    subtitle: '默认推荐 · 一步直达微信收银台',
    accentColor: '#07C160',
    bgTint: '#E6F9EE',
    icon: $r('sys.symbol.message_fill')
  },
  {
    id: 'alipay',
    title: '支付宝支付',
    subtitle: '直接拉起支付宝完成充值',
    accentColor: '#1677FF',
    bgTint: '#E6F1FF',
    icon: $r('sys.symbol.creditcard_fill')
  },
  {
    id: 'unionpay',
    title: '云闪付',
    subtitle: '中国银联云闪付快捷支付',
    accentColor: '#D32F2F',
    bgTint: '#FFEBEE',
    icon: $r('sys.symbol.shield_checkered')
  },
  {
    id: 'ccb',
    title: '建行支付',
    subtitle: '中国建设银行（开放时间 01:00-22:50）',
    accentColor: '#0056A6',
    bgTint: '#E5F0FF',
    icon: $r('sys.symbol.building')
  }
];

const PAY_SCHEMES: string[] = ['weixin:', 'alipays:', 'alipay:', 'upwrp:', 'uppay:', 'ccbmobilebank:'];
const ECARD_REFERER = 'https://card.m.dlut.edu.cn/';

@Component
export struct CardRechargePage {
  @StorageProp(KEY_STORAGE_STATUS_BAR) statusBarVp: number = 36;
  @StorageProp(KEY_STORAGE_APPEARANCE_REV) rev: number = 0;
  @StorageProp(KEY_STORAGE_IS_DARK) sysDark: boolean = false;

  @State balanceText: string = CardRepository.cached() ? CardRepository.formatMoney(CardRepository.cached()!.balance) : '¥ —';
  @State session: EcardSessionData | null = EcardPlatform.cachedSession();
  @State selectedTileId: string = '50';
  @State customAmount: string = '';
  @State payMethod: PayMethodId = 'wechat';
  @State submitting: boolean = false;

  // 支付宝 / 云闪付 / 建行 原生下单后的表单支付收银台
  @State showPayWeb: boolean = false;
  @State payWebTitle: string = '安全支付';
  @State payWebProgress: number = 0;
  private pendingHtml: string = '';
  private pendingUrl: string = '';
  private payWebController: webview.WebviewController = new webview.WebviewController();
  private disposed: boolean = false;

  private pal(): ThemePalette {
    const _r = this.rev;
    const _d = this.sysDark;
    return AppearanceStore.palette();
  }

  aboutToAppear(): void {
    this.disposed = false;
    RouterBus.setDiagPage('CardRecharge');
    this.refreshInfo().catch(() => {});
  }

  aboutToDisappear(): void {
    this.disposed = true;
  }

  private async refreshInfo(): Promise<void> {
    const sess = await EcardPlatform.ensureSession(false).catch(() => null);
    if (this.disposed) {
      return;
    }
    if (sess) {
      this.session = sess;
      if (sess.balance.length > 0) {
        this.balanceText = CardRepository.formatMoney(sess.balance);
      }
    }
    const cardRes = await CardRepository.load().catch(() => null);
    if (!this.disposed && cardRes && cardRes.kind === 'ok' && cardRes.info) {
      this.balanceText = CardRepository.formatMoney(cardRes.info.balance);
    }
  }

  private currentAmount(): string {
    if (this.selectedTileId === 'custom') {
      return this.customAmount.trim();
    }
    for (let i = 0; i < AMOUNT_TILES.length; i++) {
      if (AMOUNT_TILES[i].id === this.selectedTileId) {
        return AMOUNT_TILES[i].amount;
      }
    }
    return '';
  }

  private payButtonLabel(): string {
    if (this.submitting) {
      return '正在拉起支付…';
    }
    const amt = this.currentAmount();
    const suffix = amt.length > 0 ? ` ¥${amt}` : '';
    switch (this.payMethod) {
      case 'wechat':
        return `微信支付${suffix}`;
      case 'alipay':
        return `支付宝支付${suffix}`;
      case 'unionpay':
        return `云闪付支付${suffix}`;
      case 'ccb':
        return `建行支付${suffix}`;
    }
  }

  private payButtonColor(): string {
    switch (this.payMethod) {
      case 'wechat':
        return '#07C160';
      case 'alipay':
        return '#1677FF';
      case 'unionpay':
        return '#D32F2F';
      case 'ccb':
        return '#0056A6';
    }
  }

  private openAutoRecharge(): void {
    AuthManager.injectSession();
    const openid = this.session ? this.session.openid : '';
    if (openid.length > 0) {
      RouterBus.openWeb(
        `https://card.m.dlut.edu.cn/cardpay/autoRecharge?openid=${encodeURIComponent(openid)}&displayflag=1&id=2025030601`,
        '自动充值',
        false,
        true
      );
    } else {
      RouterBus.openWeb(ModuleCatalog.ECARD_HOME, '自动充值', false, true, 'https://card.m.dlut.edu.cn/cardpay/autoRecharge', 'autoRecharge');
    }
  }

  private launchExternalScheme(uri: string): void {
    try {
      const ctx = this.getUIContext().getHostContext() as common.UIAbilityContext;
      const want: Want = { action: 'ohos.want.action.viewData', uri: uri };
      ctx.startAbility(want).catch(() => {
        RouterBus.toast('未能拉起对应支付应用，请确认已安装');
      });
    } catch (_e) {
      RouterBus.toast('无法拉起外部支付应用');
    }
  }

  private openPayWebWithHtml(title: string, html: string): void {
    this.payWebTitle = title;
    this.pendingHtml = html;
    this.pendingUrl = '';
    this.payWebProgress = 10;
    this.payWebController = new webview.WebviewController();
    this.showPayWeb = true;
  }

  private openPayWebWithUrl(title: string, url: string): void {
    this.payWebTitle = title;
    this.pendingHtml = '';
    this.pendingUrl = url;
    this.payWebProgress = 10;
    this.payWebController = new webview.WebviewController();
    this.showPayWeb = true;
  }

  private async submitRecharge(): Promise<void> {
    if (this.submitting) {
      return;
    }
    const amt = this.currentAmount();
    const num = Number(amt);
    if (amt.length === 0 || Number.isNaN(num) || num <= 0 || num > 1000) {
      RouterBus.toast('请输入 0.01 ~ 1000 元之间的充值金额');
      return;
    }
    this.submitting = true;
    try {
      if (this.payMethod === 'wechat') {
        const res = await EcardPlatform.requestWeChatRecharge(amt);
        if (res.ok && res.weixinUrl.length > 0) {
          RouterBus.toast('正在拉起微信支付…');
          this.launchExternalScheme(res.weixinUrl);
          return;
        }
        if (res.ok && res.mwebUrl.length > 0) {
          this.openPayWebWithUrl('微信支付', res.mwebUrl);
          return;
        }
        RouterBus.toast(res.message || '微信下单失败，请稍后重试');
        return;
      }

      const methodTitle = this.payMethod === 'alipay'
        ? '支付宝支付'
        : (this.payMethod === 'unionpay' ? '云闪付支付' : '建行支付');
      const res = await EcardPlatform.requestOtherRecharge(amt, this.payMethod);
      if (res.ok && res.htmlPost.length > 0) {
        this.openPayWebWithHtml(methodTitle, res.htmlPost);
      } else {
        RouterBus.toast(res.message || `${methodTitle}下单失败，请重试`);
      }
    } finally {
      this.submitting = false;
    }
  }

  @Builder
  private buildPayWebOverlay() {
    Column() {
      Row({ space: 6 }) {
        Stack({ alignContent: Alignment.Center }) {
          SymbolGlyph($r('sys.symbol.chevron_left'))
            .fontSize(22)
            .fontColor([this.pal().onSurface])
        }
        .width(40)
        .height(40)
        .borderRadius(20)
        .onClick(() => {
          this.showPayWeb = false;
          this.refreshInfo().catch(() => {});
        })
        Text(this.payWebTitle)
          .fontSize(17)
          .fontWeight(600)
          .fontColor(this.pal().onSurface)
          .layoutWeight(1)
        Text('完成')
          .fontSize(14)
          .fontColor(this.pal().primary)
          .padding({ left: 10, right: 12, top: 8, bottom: 8 })
          .onClick(() => {
            this.showPayWeb = false;
            this.refreshInfo().catch(() => {});
          })
      }
      .width('100%')
      .padding({ left: 6, right: 6, top: this.statusBarVp + 4, bottom: 6 })
      .backgroundColor(this.pal().background)

      if (this.payWebProgress > 0 && this.payWebProgress < 100) {
        Progress({ value: this.payWebProgress, total: 100, type: ProgressType.Linear })
          .width('100%')
          .height(3)
          .color(this.pal().primary)
      }

      Web({ src: '', controller: this.payWebController })
        .width('100%')
        .layoutWeight(1)
        .enableAutoFill(false)
        .javaScriptAccess(true)
        .domStorageAccess(true)
        .mixedMode(MixedMode.All)
        .onControllerAttached(() => {
          try {
            webview.WebCookieManager.putAcceptCookieEnabled(true);
            webview.WebCookieManager.putAcceptThirdPartyCookieEnabled(true);
            const baseUa = this.payWebController.getUserAgent();
            this.payWebController.setCustomUserAgent(`${baseUa}${WEISHAO_UA_SUFFIX}`);
            if (this.pendingHtml.length > 0) {
              this.payWebController.loadData(this.pendingHtml, 'text/html', 'UTF-8', ECARD_REFERER, ECARD_REFERER);
            } else if (this.pendingUrl.length > 0) {
              this.payWebController.loadUrl(this.pendingUrl, [{ headerKey: 'Referer', headerValue: ECARD_REFERER }]);
            }
          } catch (_e) {
            RouterBus.toast('支付页面初始化失败');
            this.showPayWeb = false;
          }
        })
        .onProgressChange((event) => {
          if (event) {
            this.payWebProgress = event.newProgress;
          }
        })
        .onLoadIntercept((event) => {
          if (!event || !event.data) {
            return false;
          }
          const url = event.data.getRequestUrl();
          const low = url.toLowerCase();
          for (let i = 0; i < PAY_SCHEMES.length; i++) {
            if (low.startsWith(PAY_SCHEMES[i])) {
              setTimeout(() => {
                if (!this.disposed) {
                  this.launchExternalScheme(url);
                }
              }, 0);
              return true;
            }
          }
          return false;
        })
    }
    .width('100%')
    .height('100%')
    .backgroundColor(this.pal().background)
  }

  build() {
    NavDestination() {
      Stack() {
        Column() {
          TopBar({
            title: '玉兰卡充值',
            showRefresh: true,
            onRefresh: () => {
              this.refreshInfo().catch(() => {});
            }
          })

          Scroll() {
            Column({ space: 14 }) {
              // 顶部账户与当前余额信息卡
              Row({ space: 12 }) {
                Stack({ alignContent: Alignment.Center }) {
                  SymbolGlyph($r('sys.symbol.creditcard_fill'))
                    .fontSize(22)
                    .fontColor(['#FFFFFF'])
                }
                .width(44)
                .height(44)
                .borderRadius(15)
                .backgroundColor('#0056A6')

                Column({ space: 2 }) {
                  Text(AuthManager.displayName() ?? (this.session?.holderName || '已登录用户'))
                    .fontSize(15)
                    .fontWeight(600)
                    .fontColor(this.pal().onSurface)
                  if (AuthManager.studentNumber()) {
                    Text(`学号 ${AuthManager.studentNumber()!}`)
                      .fontSize(12)
                      .fontColor(this.pal().onSurfaceVariant)
                  }
                }
                .alignItems(HorizontalAlign.Start)
                .layoutWeight(1)

                Column({ space: 2 }) {
                  Text('当前余额')
                    .fontSize(11)
                    .fontColor(this.pal().onSurfaceVariant)
                  Text(this.balanceText)
                    .fontSize(20)
                    .fontWeight(FontWeight.Bold)
                    .fontColor('#0056A6')
                }
                .alignItems(HorizontalAlign.End)
              }
              .width('100%')
              .padding(16)
              .borderRadius(20)
              .backgroundColor(this.pal().surfaceCard)

              // 金额选择（完全复刻原网页 4×2 排布：10/20/30/50/100/200/自定义/自动充值）
              Column({ space: 12 }) {
                Text('选择充值金额')
                  .fontSize(14)
                  .fontWeight(600)
                  .fontColor(this.pal().onSurface)
                  .width('100%')

                GridRow({ columns: 4, gutter: { x: 8, y: 10 } }) {
                  ForEach(AMOUNT_TILES, (tile: AmountTile) => {
                    GridCol() {
                      Column() {
                        Text(tile.label)
                          .fontSize(tile.id === 'auto' ? 13 : 15)
                          .fontWeight(this.selectedTileId === tile.id ? FontWeight.Bold : FontWeight.Medium)
                          .fontColor(
                            tile.id === 'auto'
                              ? this.pal().primary
                              : (this.selectedTileId === tile.id ? '#FFFFFF' : this.pal().onSurface)
                          )
                          .maxLines(1)
                      }
                      .width('100%')
                      .height(46)
                      .justifyContent(FlexAlign.Center)
                      .borderRadius(14)
                      .backgroundColor(
                        tile.id === 'auto'
                          ? this.pal().primaryContainer
                          : (this.selectedTileId === tile.id ? '#0056A6' : this.pal().surfaceCardSoft)
                      )
                      .border({
                        width: 1,
                        color: this.selectedTileId === tile.id ? '#0056A6' : this.pal().outline
                      })
                      .onClick(() => {
                        if (tile.id === 'auto') {
                          this.openAutoRecharge();
                          return;
                        }
                        this.selectedTileId = tile.id;
                      })
                    }
                  }, (t: AmountTile) => t.id)
                }
                .width('100%')

                if (this.selectedTileId === 'custom') {
                  Row({ space: 8 }) {
                    Text('¥')
                      .fontSize(18)
                      .fontWeight(FontWeight.Bold)
                      .fontColor('#0056A6')
                    TextInput({ text: this.customAmount, placeholder: '请输入充值金额（0.01 ~ 1000 元）' })
                      .type(InputType.NUMBER_DECIMAL)
                      .layoutWeight(1)
                      .height(42)
                      .borderRadius(12)
                      .backgroundColor(this.pal().surfaceCardSoft)
                      .fontColor(this.pal().onSurface)
                      .onChange((v: string) => {
                        let cleaned = v.replace(/[^0-9.]/g, '');
                        const dot = cleaned.indexOf('.');
                        if (dot >= 0) {
                          cleaned = cleaned.substring(0, dot + 1) + cleaned.substring(dot + 1).replace(/\./g, '').substring(0, 2);
                        }
                        if (Number(cleaned) > 1000) {
                          cleaned = '1000';
                        }
                        this.customAmount = cleaned;
                      })
                  }
                  .width('100%')
                  .alignItems(VerticalAlign.Center)
                }
              }
              .width('100%')
              .padding(16)
              .borderRadius(20)
              .backgroundColor(this.pal().surfaceCard)
              .alignItems(HorizontalAlign.Start)

              // 支付方式选择（全部 4 种原网页方式，默认选中微信支付）
              Column({ space: 4 }) {
                Text('选择支付方式')
                  .fontSize(14)
                  .fontWeight(600)
                  .fontColor(this.pal().onSurface)
                  .width('100%')
                  .padding({ left: 16, right: 16, top: 14, bottom: 6 })

                ForEach(PAY_OPTIONS, (opt: PayOptionItem, idx: number) => {
                  Column() {
                    if (idx > 0) {
                      Divider().color(this.pal().outline).opacity(0.3).margin({ left: 16, right: 16 })
                    }
                    Row({ space: 12 }) {
                      Stack({ alignContent: Alignment.Center }) {
                        SymbolGlyph(opt.icon)
                          .fontSize(20)
                          .fontColor([opt.accentColor])
                      }
                      .width(38)
                      .height(38)
                      .borderRadius(12)
                      .backgroundColor(opt.bgTint)

                      Column({ space: 2 }) {
                        Text(opt.title)
                          .fontSize(15)
                          .fontWeight(FontWeight.Medium)
                          .fontColor(this.pal().onSurface)
                        Text(opt.subtitle)
                          .fontSize(11)
                          .fontColor(this.pal().onSurfaceVariant)
                      }
                      .alignItems(HorizontalAlign.Start)
                      .layoutWeight(1)

                      if (this.payMethod === opt.id) {
                        SymbolGlyph($r('sys.symbol.checkmark_circle_fill'))
                          .fontSize(22)
                          .fontColor([opt.accentColor])
                      } else {
                        Column()
                          .width(20)
                          .height(20)
                          .borderRadius(10)
                          .border({ width: 1.5, color: this.pal().outline })
                      }
                    }
                    .width('100%')
                    .padding({ left: 16, right: 16, top: 12, bottom: 12 })
                    .onClick(() => {
                      this.payMethod = opt.id;
                    })
                  }
                }, (opt: PayOptionItem) => opt.id)
              }
              .width('100%')
              .padding({ bottom: 6 })
              .borderRadius(20)
              .backgroundColor(this.pal().surfaceCard)

              Button(this.payButtonLabel())
                .width('100%')
                .height(48)
                .fontSize(16)
                .fontWeight(FontWeight.Bold)
                .borderRadius(16)
                .backgroundColor(this.payButtonColor())
                .fontColor('#FFFFFF')
                .enabled(!this.submitting)
                .onClick(() => {
                  this.submitRecharge().catch(() => {});
                })
            }
            .width('100%')
            .padding({ left: 16, right: 16, top: 10, bottom: 30 })
          }
          .width('100%')
          .layoutWeight(1)
          .align(Alignment.TopStart)
          .scrollBar(BarState.Off)
        }
        .width('100%')
        .height('100%')
        .backgroundColor(this.pal().background)

        if (this.showPayWeb) {
          this.buildPayWebOverlay()
        }
      }
      .width('100%')
      .height('100%')
    }
    .hideTitleBar(true)
    .onBackPressed(() => {
      if (this.showPayWeb) {
        this.showPayWeb = false;
        this.refreshInfo().catch(() => {});
        return true;
      }
      return false;
    })
    .onShown(() => {
      if (!this.showPayWeb) {
        this.refreshInfo().catch(() => {});
      }
    })
  }
}
