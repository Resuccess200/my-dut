import { webview } from '@kit.ArkWeb';
import { AppearanceStore, KEY_STORAGE_APPEARANCE_REV, KEY_STORAGE_IS_DARK, ThemePalette } from '../data/Appearance';
import { AuthManager, LoginBus } from '../data/AuthManager';
import { Diagnostics } from '../data/Diagnostics';
import { SchoolAppRepository } from '../data/SchoolAppRepository';
import { SessionRefresher } from '../data/SessionRefresher';
import { SportsPlatform } from '../data/SportsPlatform';
import { HttpUtil, WEISHAO_UA_SUFFIX } from '../utils/HttpUtil';
import { KEY_STORAGE_STATUS_BAR, RouterBus, SportsWebRouteParams } from '../utils/RouterBus';
import { buildWebVpnMobileConfigJs } from '../web/WebScripts';

function isSportsLoginUrl(url: string): boolean {
  return url.indexOf('/cas/login') >= 0 || url.indexOf('sso.dlut.edu.cn') >= 0 || url.indexOf('webvpn.dlut.edu.cn/login') >= 0;
}

function isSportsPlatformUrl(url: string): boolean {
  const path = url.split('?')[0].split('#')[0];
  return path.indexOf('/mobilenew/') >= 0 || path.endsWith('/mobilenew') ||
    path.indexOf('/mobile/') >= 0 || path.endsWith('/mobile');
}

function sleepRace(ms: number): Promise<void> {
  return new Promise<void>((resolve) => setTimeout(() => resolve(), ms));
}

@Component
export struct SportsWebPage {
  params: SportsWebRouteParams = new SportsWebRouteParams('view', SportsPlatform.PATH_PHYSIQUE, '体质测评');
  @StorageProp(KEY_STORAGE_STATUS_BAR) statusBarVp: number = 36;
  @StorageProp(KEY_STORAGE_APPEARANCE_REV) rev: number = 0;
  @StorageProp(KEY_STORAGE_IS_DARK) sysDark: boolean = false;

  @State progress: number = 0;
  @State statusText: string = '正在连接体育平台…';
  @State showMenu: boolean = false;

  private controller: webview.WebviewController = new webview.WebviewController();
  private officialUrl: string | null = null;
  private officialType: string | null = null;
  private webVpnMode: boolean = false;
  private targetRequested: boolean = false;
  private targetLoaded: boolean = false;
  private webVpnAuthFailed: boolean = false;
  private targetReloads: number = 0;
  private webVpnIdleChecks: number = 0;
  private watchdogTimer: number = -1;
  private idleTimer: number = -1;
  private disposed: boolean = false;

  private pal(): ThemePalette {
    const _r = this.rev;
    const _d = this.sysDark;
    return AppearanceStore.palette();
  }

  aboutToAppear(): void {
    this.disposed = false;
    RouterBus.setDiagPage('SportsWeb', `mode=${this.params.mode} path=${this.params.path}`);
  }

  aboutToDisappear(): void {
    this.disposed = true;
    this.clearTimers();
  }

  private clearTimers(): void {
    if (this.watchdogTimer >= 0) {
      clearTimeout(this.watchdogTimer);
      this.watchdogTimer = -1;
    }
    if (this.idleTimer >= 0) {
      clearTimeout(this.idleTimer);
      this.idleTimer = -1;
    }
  }

  private async boot(): Promise<void> {
    if (AuthManager.isLoggedIn()) {
      await Promise.race([
        Promise.all([SessionRefresher.ensure(false), SessionRefresher.ensureSkey()]),
        sleepRace(3000)
      ]);
      AuthManager.injectSession();
    }
    const cached = SchoolAppRepository.cached();
    if (cached) {
      this.officialUrl = cached.url;
      this.officialType = cached.type;
    }
    if (!this.disposed) {
      this.loadDirect();
    }
    const fresh = await SchoolAppRepository.resolve(SchoolAppRepository.SPORTS_KEYWORDS, SchoolAppRepository.SPORTS_CACHE, true);
    if (this.disposed || !fresh) {
      return;
    }
    const changed = fresh.url !== this.officialUrl || fresh.type !== this.officialType;
    this.officialUrl = fresh.url;
    this.officialType = fresh.type;
    if (!changed) {
      return;
    }
    if (SportsPlatform.isWebVpn(fresh.url)) {
      this.webVpnMode = true;
      this.targetRequested = false;
      this.targetLoaded = false;
      this.loadTarget();
    } else {
      if (this.webVpnMode) {
        this.loadTarget();
      } else {
        this.loadDirect();
      }
    }
  }

  private loadDirect(): void {
    const raw = this.officialUrl ?? SportsPlatform.directUrl(this.params.path);
    const url = SportsPlatform.officialUrl(raw, this.officialType, AuthManager.verify());
    if (SportsPlatform.isWebVpn(url)) {
      this.webVpnMode = true;
      this.targetRequested = true;
      this.controller.loadUrl(url);
    } else {
      this.webVpnMode = false;
      this.targetRequested = true;
      this.controller.loadUrl(url);
      this.armDirectWatchdog(5000, false);
    }
  }

  private loadTarget(): void {
    if (this.disposed) {
      return;
    }
    this.targetRequested = true;
    const raw = this.officialUrl ?? SportsPlatform.directUrl(this.params.path);
    const url = SportsPlatform.officialUrl(raw, this.officialType, AuthManager.verify());
    const target = (!this.webVpnMode || SportsPlatform.isWebVpn(url)) ? url : SportsPlatform.wrap(url);
    this.controller.loadUrl(target);
    if (this.webVpnMode) {
      this.scheduleWebVpnIdleCheck();
    }
  }

  private armDirectWatchdog(delayMs: number, force: boolean): void {
    if (this.watchdogTimer >= 0) {
      clearTimeout(this.watchdogTimer);
    }
    this.watchdogTimer = setTimeout(() => {
      this.watchdogTimer = -1;
      if (this.disposed || this.webVpnMode || this.targetLoaded) {
        return;
      }
      if (!force && this.progress >= 25) {
        this.armDirectWatchdog(15000, true);
      } else {
        this.statusText = '校园网直连响应慢，正在切换校园网关…';
        this.switchToWebVpn();
      }
    }, delayMs);
  }

  private switchToWebVpn(): void {
    if (this.watchdogTimer >= 0) {
      clearTimeout(this.watchdogTimer);
      this.watchdogTimer = -1;
    }
    if (this.webVpnMode) {
      this.statusText = '网页打不开，请检查网络后重试。';
      return;
    }
    this.statusText = '校园网直连不可用，正在切换校园网关…';
    setTimeout(() => {
      if (this.disposed) {
        return;
      }
      this.webVpnMode = true;
      this.targetRequested = false;
      this.targetLoaded = false;
      this.controller.loadUrl(SportsPlatform.WEBVPN_LOGIN);
    }, 400);
  }

  private scheduleWebVpnIdleCheck(): void {
    if (this.idleTimer >= 0) {
      clearTimeout(this.idleTimer);
    }
    this.idleTimer = setTimeout(() => {
      this.idleTimer = -1;
      if (this.disposed || !this.webVpnMode) {
        return;
      }
      const cur = this.controller.getUrl() ?? '';
      if (isSportsLoginUrl(cur) || this.progress < 100) {
        this.webVpnIdleChecks = 0;
        this.scheduleWebVpnIdleCheck();
        return;
      }
      if (isSportsPlatformUrl(cur)) {
        return;
      }
      this.webVpnIdleChecks += 1;
      if (this.webVpnIdleChecks >= 8) {
        if (this.targetReloads >= 2) {
          this.statusText = '页面没有停在体育平台，点右上角刷新重试';
        } else {
          this.targetReloads += 1;
          this.targetRequested = false;
          this.webVpnIdleChecks = 0;
          this.loadTarget();
        }
      } else {
        this.scheduleWebVpnIdleCheck();
      }
    }, 1500);
  }

  build() {
    NavDestination() {
      Stack() {
        Column() {
          Row({ space: 4 }) {
            Stack({ alignContent: Alignment.Center }) {
              SymbolGlyph($r('sys.symbol.chevron_left'))
                .fontSize(22)
                .fontColor([this.pal().onSurface])
            }
            .width(40)
            .height(40)
            .borderRadius(20)
            .onClick(() => RouterBus.pop())
            Text(this.params.title || '体质测评')
              .fontSize(17)
              .fontWeight(600)
              .fontColor(this.pal().onSurface)
              .layoutWeight(1)
              .maxLines(1)
            Stack({ alignContent: Alignment.Center }) {
              SymbolGlyph($r('sys.symbol.dot_grid_1x2'))
                .fontSize(20)
                .fontColor([this.pal().onSurface])
            }
            .width(36)
            .height(36)
            .borderRadius(18)
            .onClick(() => {
              this.showMenu = !this.showMenu;
            })
          }
          .width('100%')
          .padding({ left: 6, right: 6, top: this.statusBarVp + 4, bottom: 6 })
          .backgroundColor(this.pal().background)

          if (this.progress > 0 && this.progress < 100) {
            Progress({ value: this.progress, total: 100, type: ProgressType.Linear })
              .width('100%')
              .height(3)
              .color(this.pal().primary)
          }
          if (this.statusText.length > 0) {
            Text(this.statusText)
              .fontSize(12)
              .fontColor(this.pal().onSecondaryContainer)
              .backgroundColor(this.pal().secondaryContainer)
              .width('100%')
              .padding({ left: 16, right: 16, top: 8, bottom: 8 })
          }

          Web({ src: '', controller: this.controller })
            .width('100%')
            .layoutWeight(1)
            .javaScriptAccess(true)
            .domStorageAccess(true)
            .databaseAccess(true)
            .mixedMode(MixedMode.All)
            .zoomAccess(true)
            .geolocationAccess(true)
            .overviewModeAccess(true)
            .onControllerAttached(() => {
              webview.WebCookieManager.putAcceptCookieEnabled(true);
              webview.WebCookieManager.putAcceptThirdPartyCookieEnabled(true);
              this.controller.setCustomUserAgent(this.controller.getUserAgent().trim() + WEISHAO_UA_SUFFIX);
              this.boot().catch(() => {});
            })
            .onProgressChange((event) => {
              if (event) {
                this.progress = event.newProgress;
              }
            })
            .onPageBegin((event) => {
              const url = event ? event.url : '';
              if (url.indexOf('ticket=ST-') >= 0) {
                AuthManager.markLoggedIn();
              }
            })
            .onPageEnd((event) => {
              if (this.watchdogTimer >= 0) {
                clearTimeout(this.watchdogTimer);
                this.watchdogTimer = -1;
              }
              this.progress = 100;
              HttpUtil.flushCookies();
              LoginBus.refresh();
              const url = event ? event.url : (this.controller.getUrl() ?? '');
              if (this.webVpnMode) {
                if (isSportsLoginUrl(url)) {
                  this.statusText = '请完成统一身份认证登录…';
                } else if (isSportsPlatformUrl(url)) {
                  this.targetLoaded = true;
                  this.statusText = '';
                } else if (!this.targetRequested && url.startsWith(SportsPlatform.WEBVPN_ORIGIN)) {
                  this.statusText = '校园网关已连通，正在进入体育平台…';
                  this.loadTarget();
                } else {
                  this.scheduleWebVpnIdleCheck();
                }
              } else {
                if (isSportsLoginUrl(url)) {
                  this.statusText = '请完成统一身份认证登录…';
                } else if (isSportsPlatformUrl(url)) {
                  this.targetLoaded = true;
                  this.statusText = '';
                }
              }
            })
            .onInterceptRequest((event) => {
              if (!event || !event.request) {
                return null;
              }
              const url = event.request.getRequestUrl();
              if (this.webVpnMode && url.startsWith(SportsPlatform.WEBVPN_ORIGIN) && url.indexOf('mobile-server-config.js') >= 0) {
                const resp = new WebResourceResponse();
                resp.setResponseData(buildWebVpnMobileConfigJs());
                resp.setResponseEncoding('utf-8');
                resp.setResponseMimeType('application/javascript');
                resp.setResponseCode(200);
                resp.setReasonMessage('OK');
                resp.setResponseIsReady(true);
                return resp;
              }
              return null;
            })
            .onErrorReceive((event) => {
              if (!event || !event.request.isMainFrame() || event.error.getErrorCode() === -3) {
                return;
              }
              if (!this.webVpnMode) {
                this.switchToWebVpn();
              } else {
                this.statusText = '网页打不开，请检查网络后重试。';
              }
            })
            .onHttpErrorReceive((event) => {
              if (!event || !event.request.isMainFrame()) {
                return;
              }
              const code = event.response.getResponseCode();
              if (code === 401 || code === 403) {
                if (!this.webVpnMode) {
                  this.switchToWebVpn();
                } else if (!this.webVpnAuthFailed) {
                  this.webVpnAuthFailed = true;
                  HttpUtil.setCookie(SportsPlatform.WEBVPN_ORIGIN, 'wengine_vpn_ticket=; Path=/; Max-Age=0');
                  this.statusText = '需要重新登录校园网关，正在跳转…';
                  setTimeout(() => {
                    if (!this.disposed) {
                      this.controller.loadUrl(SportsPlatform.WEBVPN_LOGIN);
                    }
                  }, 300);
                } else {
                  this.statusText = '校园网关拒绝了体育平台访问，请检查网络后重试。';
                }
              } else if (code === 404 || code >= 500) {
                if (!this.webVpnMode) {
                  this.switchToWebVpn();
                } else {
                  Diagnostics.log(`体育平台 WebVPN HTTP ${code}`);
                  this.statusText = '体育平台暂时不可用，请稍后重试。';
                }
              }
            })
            .onGeolocationShow((event) => {
              if (event) {
                event.geolocation.invoke(event.origin, true, true);
              }
            })
        }
        .width('100%')
        .height('100%')

        if (this.showMenu) {
          Stack({ alignContent: Alignment.TopEnd }) {
            Column().width('100%').height('100%').backgroundColor('#22000000').onClick(() => {
              this.showMenu = false;
            })
            Column() {
              Text('刷新')
                .fontSize(14)
                .fontColor(this.pal().onSurface)
                .width('100%')
                .padding({ left: 16, right: 16, top: 12, bottom: 12 })
                .onClick(() => {
                  this.showMenu = false;
                  this.webVpnAuthFailed = false;
                  if (this.webVpnMode) {
                    if (this.targetRequested) {
                      this.loadTarget();
                    } else {
                      this.controller.loadUrl(SportsPlatform.WEBVPN_LOGIN);
                    }
                  } else {
                    this.loadDirect();
                  }
                })
              Text('进入平台')
                .fontSize(14)
                .fontColor(this.pal().onSurface)
                .width('100%')
                .padding({ left: 16, right: 16, top: 12, bottom: 12 })
                .onClick(() => {
                  this.showMenu = false;
                  this.loadTarget();
                })
              Text('切换 WebVPN')
                .fontSize(14)
                .fontColor(this.pal().onSurface)
                .width('100%')
                .padding({ left: 16, right: 16, top: 12, bottom: 12 })
                .onClick(() => {
                  this.showMenu = false;
                  this.switchToWebVpn();
                })
            }
            .width(156)
            .borderRadius(16)
            .backgroundColor(this.pal().background)
            .shadow({ radius: 14, color: '#33000000', offsetY: 4 })
            .margin({ top: this.statusBarVp + 48, right: 12 })
          }
          .width('100%')
          .height('100%')
        }
      }
      .width('100%')
      .height('100%')
    }
    .hideTitleBar(true)
    .onBackPressed(() => {
      try {
        if (this.controller.accessBackward()) {
          this.controller.backward();
          return true;
        }
      } catch (_e) {
        // ignore
      }
      return false;
    })
  }
}
