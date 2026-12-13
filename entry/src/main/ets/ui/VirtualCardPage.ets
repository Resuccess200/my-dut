import { image } from '@kit.ImageKit';
import { window } from '@kit.ArkUI';
import { AppearanceStore, KEY_STORAGE_APPEARANCE_REV, KEY_STORAGE_IS_DARK, ThemePalette } from '../data/Appearance';
import { AuthManager } from '../data/AuthManager';
import { CardRepository, KEY_STORAGE_CARD_REV } from '../data/CardRepository';
import { EcardOrderStatusResult, EcardPlatform, EcardSessionData } from '../data/EcardPlatform';
import { ModuleCatalog } from '../data/ModuleCatalog';
import { CryptoUtil } from '../utils/CryptoUtil';
import { RouterBus } from '../utils/RouterBus';
import { EcardAuthHiddenWeb } from '../web/HiddenWebHost';
import { AmbientParticleLayer, FailureView, LoadingView, TopBar } from './CommonViews';

const QR_REFRESH_SECONDS = 60;

@Component
export struct VirtualCardPage {
  @StorageProp(KEY_STORAGE_APPEARANCE_REV) rev: number = 0;
  @StorageProp(KEY_STORAGE_IS_DARK) sysDark: boolean = false;
  @StorageProp(KEY_STORAGE_CARD_REV) @Watch('onCardCacheChanged') cardRev: number = 0;
  @State mode: 'loading' | 'ready' | 'need_login' | 'failure' | 'paid' | 'pay_fail' = 'loading';
  @State qrPixelMap: image.PixelMap | null = null;
  @State paycode: string = '';
  @State openid: string = '';
  @State balanceText: string = '';
  @State remaining: number = QR_REFRESH_SECONDS;
  @State errorMsg: string = '';
  @State loadingSubtitle: string = '自动调高屏幕亮度方便扫码';
  @State webRecovering: boolean = false;
  @State silentRefreshing: boolean = false;
  @State qrDisabledWarn: boolean = false;
  @State payResult: EcardOrderStatusResult | null = null;
  private tickId: number = -1;
  private pollId: number = -1;
  private deadlineMs: number = 0;
  private disposed: boolean = false;
  private lastBrightness: number = -1;
  private webRecoveredOnce: boolean = false;

  @Builder
  private headerParticleOverlay() {
    AmbientParticleLayer({ mode: 'blue_card', accentColor: '#90E0FF' })
  }

  private pal(): ThemePalette {
    const _r = this.rev;
    const _d = this.sysDark;
    return AppearanceStore.palette();
  }

  onCardCacheChanged(): void {
    const cached = CardRepository.cached();
    if (cached && cached.balance.length > 0) {
      this.balanceText = CardRepository.formatMoney(cached.balance);
    }
  }

  aboutToAppear(): void {
    RouterBus.setDiagPage('VirtualCard');
    this.disposed = false;
    this.onCardCacheChanged();
    this.boostBrightness();
    this.load(false).catch(() => {});
  }

  aboutToDisappear(): void {
    this.disposed = true;
    this.stopTimers();
    this.restoreBrightness();
    this.releasePixelMap();
  }

  private boostBrightness(): void {
    try {
      window.getLastWindow(this.getUIContext().getHostContext()!).then((win: window.Window) => {
        try {
          const props = win.getWindowProperties();
          this.lastBrightness = props.brightness;
          win.setWindowBrightness(0.92).catch(() => {});
        } catch (_e) {
          // ignore
        }
      }).catch(() => {});
    } catch (_e) {
      // ignore
    }
  }

  private restoreBrightness(): void {
    try {
      window.getLastWindow(this.getUIContext().getHostContext()!).then((win: window.Window) => {
        win.setWindowBrightness(this.lastBrightness >= 0 ? this.lastBrightness : -1).catch(() => {});
      }).catch(() => {});
    } catch (_e) {
      // ignore
    }
  }

  private releasePixelMap(): void {
    if (this.qrPixelMap) {
      try {
        this.qrPixelMap.release();
      } catch (_e) {
        // ignore
      }
      this.qrPixelMap = null;
    }
  }

  private stopTimers(): void {
    if (this.tickId >= 0) {
      clearInterval(this.tickId);
      this.tickId = -1;
    }
    if (this.pollId >= 0) {
      clearInterval(this.pollId);
      this.pollId = -1;
    }
  }

  private async decodeQrBitmap(b64: string): Promise<image.PixelMap | null> {
    try {
      const bytes = CryptoUtil.base64Decode(b64);
      const buf = bytes.buffer.slice(bytes.byteOffset, bytes.byteOffset + bytes.byteLength);
      const src = image.createImageSource(buf);
      const pm = await src.createPixelMap();
      src.release().catch(() => {});
      return pm;
    } catch (_e) {
      return null;
    }
  }

  private async load(forceSession: boolean, allowWebRecovery: boolean = true, silent: boolean = false): Promise<void> {
    const keepVisible = silent && this.mode === 'ready' && this.qrPixelMap !== null;
    this.stopTimers();
    this.webRecovering = false;
    if (keepVisible) {
      this.silentRefreshing = true;
    } else {
      this.silentRefreshing = false;
      this.mode = 'loading';
      this.loadingSubtitle = '自动调高屏幕亮度方便扫码';
    }
    this.qrDisabledWarn = false;
    if (allowWebRecovery) {
      this.webRecoveredOnce = false;
    }
    const res = await EcardPlatform.fetchVirtualCard(forceSession);
    if (this.disposed) {
      return;
    }
    this.silentRefreshing = false;
    if (res.kind === 'ok' && res.imageBase64.length > 0) {
      const pm = await this.decodeQrBitmap(res.imageBase64);
      if (this.disposed) {
        if (pm) {
          pm.release();
        }
        return;
      }
      if (!pm) {
        if (!keepVisible) {
          this.errorMsg = '二维码图片解码失败，请重试';
          this.mode = 'failure';
        }
        return;
      }
      const oldPm = this.qrPixelMap;
      this.qrPixelMap = pm;
      if (oldPm) {
        setTimeout(() => {
          try {
            oldPm.release();
          } catch (_e) {
            // ignore
          }
        }, 120);
      }
      this.paycode = res.paycode;
      this.openid = res.openid;
      const latestBal = CardRepository.cached()?.balance ?? res.balance;
      this.balanceText = latestBal.length > 0 ? CardRepository.formatMoney(latestBal) : '';
      this.remaining = QR_REFRESH_SECONDS;
      this.deadlineMs = Date.now() + QR_REFRESH_SECONDS * 1000;
      this.mode = 'ready';

      EcardPlatform.isQrConsumeEnabled(res.openid, res.idserial).then((enabled: boolean) => {
        if (!this.disposed && !enabled) {
          this.qrDisabledWarn = true;
        }
      }).catch(() => {});

      const activeCode = res.paycode;
      const activeOpenid = res.openid;
      this.tickId = setInterval(() => {
        if (this.disposed || this.mode !== 'ready') {
          this.stopTimers();
          return;
        }
        const left = Math.max(0, Math.ceil((this.deadlineMs - Date.now()) / 1000));
        this.remaining = left;
        if (left <= 0) {
          this.load(false, true, true).catch(() => {});
        }
      }, 1000);

      if (activeCode.length > 0) {
        this.pollId = setInterval(() => {
          if (this.disposed || this.mode !== 'ready') {
            return;
          }
          EcardPlatform.pollVirtualCardOrder(activeCode, activeOpenid).then((st: EcardOrderStatusResult) => {
            if (this.disposed || this.mode !== 'ready') {
              return;
            }
            if (st.kind === 'paid') {
              this.stopTimers();
              this.payResult = st;
              this.mode = 'paid';
              CardRepository.load().catch(() => {});
            } else if (st.kind === 'expired') {
              this.load(false, true, true).catch(() => {});
            } else if (st.kind === 'failed') {
              this.stopTimers();
              this.payResult = st;
              this.mode = 'pay_fail';
            }
          }).catch(() => {});
        }, 3000);
      }
    } else if (res.needWebFallback && allowWebRecovery && !this.webRecoveredOnce) {
      this.webRecoveredOnce = true;
      if (!keepVisible) {
        this.loadingSubtitle = '正在自动恢复玉兰卡会话，请稍候…';
        this.mode = 'loading';
      } else {
        this.silentRefreshing = true;
      }
      this.webRecovering = true;
    } else if (res.kind === 'need_login') {
      this.errorMsg = res.message;
      this.mode = 'need_login';
    } else {
      if (keepVisible) {
        RouterBus.toast('刷新失败，请稍后重试');
      } else {
        this.errorMsg = res.message;
        this.mode = 'failure';
      }
    }
  }

  build() {
    NavDestination() {
      Stack() {
        Column() {
          TopBar({
            title: '虚拟卡',
            showRefresh: true,
            onRefresh: () => {
              this.load(false, true, true).catch(() => {});
            },
            actionText: '玉兰卡',
            onAction: () => {
              RouterBus.push('Card');
            }
          })

          if (this.mode === 'loading') {
            LoadingView({ title: '正在生成虚拟卡付款码…', subtitle: this.loadingSubtitle })
        } else if (this.mode === 'need_login' || this.mode === 'failure') {
          FailureView({
            title: this.mode === 'need_login' ? '需要重新登录' : '虚拟卡加载失败',
            message: this.errorMsg,
            primaryLabel: this.mode === 'need_login' ? '去登录' : '重试',
            onPrimary: () => {
              if (this.mode === 'need_login') {
                RouterBus.openLogin();
              } else {
                this.load(true).catch(() => {});
              }
            },
            secondaryLabel: '打开网页版',
            onSecondary: () => {
              AuthManager.injectSession();
              const url = this.openid.length > 0
                ? `https://card.m.dlut.edu.cn/virtualcard/openVirtualcard?openid=${encodeURIComponent(this.openid)}&displayflag=1&id=19`
                : ModuleCatalog.ECARD_HOME;
              RouterBus.openWeb(url, '虚拟卡（网页版）', false, true);
            }
          })
        } else if (this.mode === 'paid' && this.payResult !== null) {
          Column({ space: 12 }) {
            SymbolGlyph($r('sys.symbol.checkmark_circle_fill'))
              .fontSize(64)
              .fontColor(['#2E7D32'])
            Text('消费成功')
              .fontSize(22)
              .fontWeight(FontWeight.Bold)
              .fontColor(this.pal().onSurface)
            if (this.payResult.amountYuan.length > 0) {
              Text(`¥${this.payResult.amountYuan}`)
                .fontSize(32)
                .fontWeight(FontWeight.Bold)
                .fontColor(this.pal().primary)
            }
            if (this.payResult.paytime.length > 0) {
              Text(`时间：${this.payResult.paytime}`)
                .fontSize(13)
                .fontColor(this.pal().onSurfaceVariant)
            }
            if (this.payResult.journo.length > 0) {
              Text(`流水号：${this.payResult.journo}`)
                .fontSize(12)
                .fontColor(this.pal().onSurfaceVariant)
            }
            Row({ space: 12 }) {
              Button('完成')
                .height(44)
                .backgroundColor(this.pal().primary)
                .fontColor(this.pal().onPrimary)
                .borderRadius(14)
                .onClick(() => RouterBus.pop())
              Button('再出示一次')
                .height(44)
                .backgroundColor(this.pal().secondaryContainer)
                .fontColor(this.pal().onSecondaryContainer)
                .borderRadius(14)
                .onClick(() => {
                  this.load(false).catch(() => {});
                })
            }.margin({ top: 10 })
          }
          .width('100%')
          .layoutWeight(1)
          .justifyContent(FlexAlign.Center)
          .padding(24)
        } else if (this.mode === 'pay_fail' && this.payResult !== null) {
          Column({ space: 12 }) {
            SymbolGlyph($r('sys.symbol.xmark_circle_fill'))
              .fontSize(60)
              .fontColor([this.pal().error])
            Text('付款码异常')
              .fontSize(20)
              .fontWeight(FontWeight.Bold)
              .fontColor(this.pal().onSurface)
            Text(this.payResult.message || '请刷新二维码重试')
              .fontSize(14)
              .fontColor(this.pal().onSurfaceVariant)
              .textAlign(TextAlign.Center)
            Row({ space: 12 }) {
              Button('刷新付款码')
                .height(44)
                .backgroundColor(this.pal().primary)
                .fontColor(this.pal().onPrimary)
                .borderRadius(14)
                .onClick(() => {
                  this.load(false).catch(() => {});
                })
              Button('去充值')
                .height(44)
                .backgroundColor(this.pal().primaryContainer)
                .fontColor(this.pal().onPrimaryContainer)
                .borderRadius(14)
                .onClick(() => {
                  RouterBus.push('Card');
                })
            }.margin({ top: 10 })
          }
          .width('100%')
          .layoutWeight(1)
          .justifyContent(FlexAlign.Center)
          .padding(24)
        } else if (this.qrPixelMap !== null) {
          Scroll() {
            Column({ space: 16 }) {
              if (this.qrDisabledWarn) {
                Row({ space: 8 }) {
                  SymbolGlyph($r('sys.symbol.bell_fill'))
                    .fontSize(16)
                    .fontColor(['#C62828'])
                  Text('检测到「允许刷码消费」未开启，请到玉兰卡个人中心开启')
                    .fontSize(12)
                    .fontColor('#C62828')
                    .layoutWeight(1)
                }
                .width('100%')
                .padding(12)
                .borderRadius(14)
                .backgroundColor('#FFEBEE')
              }

              Column() {
                Row() {
                  Column({ space: 3 }) {
                    Text('大连理工大学 · 虚拟卡')
                      .fontSize(16)
                      .fontWeight(FontWeight.Bold)
                      .fontColor('#FFFFFF')
                    Text('向食堂/超市/门禁机具出示此付款码')
                      .fontSize(11)
                      .fontColor('#D8EBFF')
                  }
                  .alignItems(HorizontalAlign.Start)
                  .layoutWeight(1)

                  if (this.balanceText.length > 0) {
                    Column({ space: 1 }) {
                      Text('当前余额')
                        .fontSize(10)
                        .fontColor('#D8EBFF')
                      Text(this.balanceText)
                        .fontSize(15)
                        .fontWeight(FontWeight.Bold)
                        .fontColor('#FFFFFF')
                    }
                    .alignItems(HorizontalAlign.End)
                  }
                }
                .width('100%')
                .padding({ left: 20, right: 20, top: 16, bottom: 16 })
                .clip(true)
                .linearGradient({
                  angle: 135,
                  colors: [['#004B97', 0.0], ['#0A6FD0', 1.0]]
                })
                .overlay(this.headerParticleOverlay())
                .borderRadius({ topLeft: 24, topRight: 24 })

                Column({ space: 14 }) {
                  Image(this.qrPixelMap)
                    .width(248)
                    .height(248)
                    .objectFit(ImageFit.Contain)
                    .backgroundColor('#FFFFFF')
                    .onClick(() => {
                      this.load(false, true, true).catch(() => {});
                    })

                  Row({ space: 6 }) {
                    SymbolGlyph($r('sys.symbol.arrow_clockwise'))
                      .fontSize(13)
                      .fontColor(['#0056A6'])
                    Text(this.silentRefreshing
                      ? '正在静默更新付款码…'
                      : `${this.remaining} 秒后自动刷新 · 点击二维码立即更新`)
                      .fontSize(12)
                      .fontColor('#5A616A')
                  }

                  Divider().color('#E8EDF4')

                  Row() {
                    Column({ space: 2 }) {
                      Text(AuthManager.displayName() ?? '已登录用户')
                        .fontSize(15)
                        .fontWeight(600)
                        .fontColor('#1A1E24')
                      if (AuthManager.studentNumber()) {
                        Text(AuthManager.studentNumber()!)
                          .fontSize(12)
                          .fontColor('#7A828C')
                      }
                    }
                    .alignItems(HorizontalAlign.Start)
                    .layoutWeight(1)

                    Text('实时监测扣款中')
                      .fontSize(11)
                      .fontColor('#00796B')
                      .backgroundColor('#E0F2F1')
                      .borderRadius(10)
                      .padding({ left: 8, right: 8, top: 4, bottom: 4 })
                  }
                  .width('100%')
                }
                .width('100%')
                .padding({ left: 22, right: 22, top: 22, bottom: 20 })
                .alignItems(HorizontalAlign.Center)
              }
              .width('100%')
              .borderRadius(24)
              .backgroundColor('#FFFFFF')
              .shadow({ radius: 16, color: '#22000000', offsetY: 4 })

              Button(this.silentRefreshing ? '正在刷新付款码…' : '付款码刷新')
                .width('100%')
                .height(46)
                .fontSize(15)
                .fontWeight(600)
                .borderRadius(16)
                .backgroundColor('#0056A6')
                .fontColor('#FFFFFF')
                .enabled(!this.silentRefreshing)
                .onClick(() => {
                  this.load(false, true, true).catch(() => {});
                })
            }
            .width('100%')
            .padding({ left: 20, right: 20, top: 14, bottom: 28 })
          }
          .width('100%')
          .layoutWeight(1)
          .align(Alignment.TopStart)
          .scrollBar(BarState.Off)
        }
        }
        .width('100%')
        .height('100%')
        .backgroundColor(this.pal().background)

        if (this.webRecovering) {
          EcardAuthHiddenWeb({
            onSession: (_sess: EcardSessionData) => {
              this.webRecovering = false;
              if (!this.disposed) {
                this.load(false, false, this.mode === 'ready').catch(() => {});
              }
            },
            onNeedLogin: (msg: string) => {
              this.webRecovering = false;
              if (!this.disposed) {
                this.errorMsg = msg;
                this.mode = 'need_login';
              }
            },
            onFailure: (msg: string) => {
              this.webRecovering = false;
              if (!this.disposed) {
                this.errorMsg = msg;
                this.mode = 'failure';
              }
            }
          })
        }
      }
      .width('100%')
      .height('100%')
    }
    .hideTitleBar(true)
    .onShown(() => {
      if (this.mode === 'need_login' || this.mode === 'failure') {
        this.load(true, true).catch(() => {});
      }
    })
  }
}
