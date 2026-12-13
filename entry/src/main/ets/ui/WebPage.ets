import { common, Want } from '@kit.AbilityKit';
import { window } from '@kit.ArkUI';
import { webview } from '@kit.ArkWeb';
import { connection } from '@kit.NetworkKit';
import { AppearanceStore, KEY_STORAGE_APPEARANCE_REV, KEY_STORAGE_IS_DARK, ThemePalette } from '../data/Appearance';
import { AuthManager, LoginBus } from '../data/AuthManager';
import { Diagnostics } from '../data/Diagnostics';
import { SessionRefresher } from '../data/SessionRefresher';
import { SportsPlatform } from '../data/SportsPlatform';
import { WhistleHttp } from '../data/WhistleHttp';
import { DESKTOP_UA, HttpUtil, WEISHAO_UA_SUFFIX } from '../utils/HttpUtil';
import { JsonUtil } from '../utils/JsonUtil';
import { KvStore } from '../utils/KvStore';
import { KEY_STORAGE_STATUS_BAR, RouterBus, WebRouteParams } from '../utils/RouterBus';
import { ScanHelper } from '../web/ScanHelper';
import { buildThenMatchJs, fetchDeviceLocationGcj02, MAP_GEO_SCRIPT, mapGeoAppliesTo } from '../web/WebScripts';

const WECHAT_PAY_REFERER = 'https://card.m.dlut.edu.cn/';
const SUPPORTED_APIS: string[] = [
  'scanQRCode', 'getVersion', 'checkJsApi', 'notifyUser',
  'httpRequestData', 'startNativePage', 'closeWindow',
  'getNetworkType', 'getDeviceId', 'setOrientation'
];
const EXTERNAL_SCHEMES: string[] = [
  'tel:', 'mailto:', 'sms:', 'alipays:', 'alipay:', 'weixin:', 'mqq:',
  'upwrp:', 'uppay:', 'ccbmobilebank:'
];

function isWeChatPayHost(host: string): boolean {
  return host === 'wx.tenpay.com' || host === 'pay.weixin.qq.com' || host.endsWith('.tenpay.com');
}

function currentNetworkType(): string {
  try {
    const net = connection.getDefaultNetSync();
    if (!net || net.netId === 0) {
      return 'none';
    }
    const caps = connection.getNetCapabilitiesSync(net);
    const types = caps.bearerTypes;
    for (let i = 0; i < types.length; i++) {
      if (types[i] === connection.NetBearType.BEARER_WIFI) {
        return 'wifi';
      }
      if (types[i] === connection.NetBearType.BEARER_ETHERNET) {
        return 'ethernet';
      }
      if (types[i] === connection.NetBearType.BEARER_CELLULAR) {
        return '4G';
      }
    }
    return 'unknown';
  } catch (_e) {
    return 'unknown';
  }
}

class WhistleProxy {
  private handler: (cmdId: string, apiName: string, paras: string) => void;

  constructor(handler: (cmdId: string, apiName: string, paras: string) => void) {
    this.handler = handler;
  }

  configApp(_config: string): boolean {
    return true;
  }

  debugOut(_message: string): void {
    // no-op
  }

  issueCommand(commandId: string, apiName: string, paras: string): void {
    this.handler(commandId ?? '', apiName ?? '', paras ?? '{}');
  }
}

class GeoProxy {
  private onRequest: (id: string) => void;

  constructor(onRequest: (id: string) => void) {
    this.onRequest = onRequest;
  }

  request(id: string): void {
    const safe = (id ?? '').replace(/[^a-zA-Z0-9_]/g, '').substring(0, 32);
    if (safe.length > 0) {
      this.onRequest(safe);
    }
  }
}

function timeoutRace(ms: number): Promise<void> {
  return new Promise<void>((resolve) => setTimeout(() => resolve(), ms));
}

@Component
export struct WebPage {
  params: WebRouteParams = new WebRouteParams('', '网页');
  @StorageProp(KEY_STORAGE_STATUS_BAR) statusBarVp: number = 36;
  @StorageProp(KEY_STORAGE_APPEARANCE_REV) rev: number = 0;
  @StorageProp(KEY_STORAGE_IS_DARK) sysDark: boolean = false;

  @State pageTitle: string = '网页';
  @State progress: number = 0;
  @State desktopMode: boolean = false;
  @State landscape: boolean = false;
  @State showMenu: boolean = false;
  @State errorViewText: string = '';
  @State showPopup: boolean = false;

  private controller: webview.WebviewController = new webview.WebviewController();
  private popupController: webview.WebviewController = new webview.WebviewController();
  private defaultUa: string = '';
  private jxglFallbackDone: boolean = false;
  private thenNavigated: boolean = false;
  private thenAttempts: number = 0;
  private thenTimerId: number = -1;
  private pendingWebVpnUrl: string = '';
  private geoInjectCount: number = 0;
  private lastWxTenpayUrl: string = '';
  private disposed: boolean = false;

  private pal(): ThemePalette {
    const _r = this.rev;
    const _d = this.sysDark;
    return AppearanceStore.palette();
  }

  aboutToAppear(): void {
    this.disposed = false;
    this.pageTitle = this.params.title || '网页';
    this.desktopMode = this.params.desktop;
    RouterBus.setDiagPage('Web', `url=${Diagnostics.safeUrl(this.params.url)}`);
  }

  aboutToDisappear(): void {
    this.disposed = true;
    this.clearThenTimer();
    if (this.landscape) {
      this.applyOrientation(window.Orientation.UNSPECIFIED);
    }
  }

  private clearThenTimer(): void {
    if (this.thenTimerId >= 0) {
      clearTimeout(this.thenTimerId);
      this.thenTimerId = -1;
    }
  }

  private computedUa(): string {
    if (this.desktopMode) {
      return DESKTOP_UA;
    }
    const base = this.defaultUa.trim();
    if (this.params.weishao) {
      return `${base}${WEISHAO_UA_SUFFIX}`;
    }
    return base.replace('; wv', '').replace(/ Version\/\d+\.\d+/g, '').trim();
  }

  private applyOrientation(orient: window.Orientation): void {
    try {
      const ctx = this.getUIContext().getHostContext() as common.UIAbilityContext;
      window.getLastWindow(ctx).then((win: window.Window) => {
        win.setPreferredOrientation(orient).catch(() => {});
      }).catch(() => {});
    } catch (_e) {
      // ignore
    }
  }

  private dispatchWhistle(target: webview.WebviewController, method: string, cmdId: string, payload: string): void {
    const js = `if(window.Whistle&&Whistle.${method}){Whistle.${method}(${JSON.stringify(cmdId)},${JSON.stringify(payload)});}`;
    target.runJavaScript(js).catch(() => {});
  }

  private async handleWhistleCommand(target: webview.WebviewController, cmdId: string, apiName: string, rawParas: string): Promise<void> {
    const p = JsonUtil.parseObj(rawParas);
    if (apiName === 'scanQRCode') {
      const ctx = this.getUIContext().getHostContext() as common.Context;
      const scan = await ScanHelper.scanQr(ctx);
      if (scan.ok) {
        const escaped = scan.rawValue
          .replace(/\n/g, '\\n')
          .replace(/\r/g, '\\r')
          .replace(/\t/g, '\\t')
          .replace(/\\/g, '%5c');
        const encoded = JsonUtil.urlEncodeJava(escaped, false);
        const payload = JSON.stringify({
          resultStr: encoded,
          type: 'raw',
          scanType: 'qrCode',
          errMsg: 'scanQRCode:ok'
        });
        RouterBus.toast('扫描成功');
        this.dispatchWhistle(target, '__onCommandSuccessCallback', cmdId, payload);
        target.runJavaScript(`if(window.Whistle&&Whistle.__onScanCallback){Whistle.__onScanCallback(${JSON.stringify(payload)});}`).catch(() => {});
      } else {
        this.dispatchWhistle(target, '__onCommandCancelCallback', cmdId, JSON.stringify({ errMsg: 'scanQRCode:cancel' }));
      }
      return;
    }
    if (apiName === 'getVersion') {
      this.dispatchWhistle(target, '__onCommandSuccessCallback', cmdId, JSON.stringify({
        whistle_version: '3.3.12',
        version: '3.3.12'
      }));
      return;
    }
    if (apiName === 'checkJsApi') {
      const checkResult: Record<string, boolean> = {};
      const arr = JsonUtil.getArr(p, 'jsApiList');
      if (arr.length > 0) {
        for (let i = 0; i < arr.length; i++) {
          const name = String(arr[i]).trim();
          checkResult[name] = SUPPORTED_APIS.indexOf(name) >= 0;
        }
      } else {
        const csv = JsonUtil.getStr(p, 'jsApiList', '');
        const parts = csv.split(',');
        for (let i = 0; i < parts.length; i++) {
          const name = parts[i].trim();
          if (name.length > 0) {
            checkResult[name] = SUPPORTED_APIS.indexOf(name) >= 0;
          }
        }
      }
      this.dispatchWhistle(target, '__onCommandSuccessCallback', cmdId, JSON.stringify({ checkResult: checkResult }));
      return;
    }
    if (apiName === 'notifyUser') {
      const toastMsg = JsonUtil.getStr(p, 'toast', '').trim();
      if (toastMsg.length > 0) {
        RouterBus.toast(toastMsg);
      }
      if (JsonUtil.getBool(p, 'vibrate', false)) {
        ScanHelper.vibrate(40);
      }
      this.dispatchWhistle(target, '__onCommandSuccessCallback', cmdId, '{}');
      return;
    }
    if (apiName === 'httpRequestData') {
      const reqUrl = JsonUtil.getStr(p, 'requestUrl', '').trim();
      if (reqUrl.length === 0) {
        this.dispatchWhistle(target, '__onCommandFailCallback', cmdId, JSON.stringify({ message: 'requestUrl not found' }));
        return;
      }
      const methodRaw = JsonUtil.getStr(p, 'methodName', 'GET').toUpperCase();
      const method: 'GET' | 'POST' = methodRaw === 'POST' ? 'POST' : 'GET';
      const reqParamsObj = JsonUtil.getObj(p, 'requestParams');
      const paramEntries: Array<Array<string>> = [];
      if (reqParamsObj) {
        const keys = Object.keys(reqParamsObj);
        for (let i = 0; i < keys.length; i++) {
          const k = keys[i];
          paramEntries.push([k, JsonUtil.getStr(reqParamsObj, k, '')]);
        }
      }
      const reqHeadersObj = JsonUtil.getObj(p, 'headers');
      const extraHeaders: Record<string, string> = {};
      if (reqHeadersObj) {
        const keys = Object.keys(reqHeadersObj);
        for (let i = 0; i < keys.length; i++) {
          const k = keys[i];
          extraHeaders[k] = JsonUtil.getStr(reqHeadersObj, k, '');
        }
      }
      const resp = await WhistleHttp.call(reqUrl, paramEntries, method, extraHeaders);
      if (resp.code >= 200 && resp.code < 300) {
        const once = JsonUtil.urlEncodeJava(resp.body, true);
        const twice = JsonUtil.urlEncodeJava(once, false);
        this.dispatchWhistle(target, '__onCommandSuccessCallback', cmdId, JSON.stringify({ responseData: twice }));
      } else {
        this.dispatchWhistle(target, '__onCommandFailCallback', cmdId, JSON.stringify({ message: `HTTP ${resp.code}` }));
      }
      return;
    }
    if (apiName === 'startNativePage') {
      const pageName = JsonUtil.getStr(p, 'pageName', '');
      const activity = JsonUtil.getStr(p, 'activity', '').toLowerCase();
      if (pageName === 'schoolCard' || activity.indexOf('mycardactivity') >= 0) {
        this.dispatchWhistle(target, '__onCommandSuccessCallback', cmdId, '{}');
        RouterBus.push('VirtualCard');
      } else {
        this.dispatchWhistle(target, '__onCommandFailCallback', cmdId, JSON.stringify({ message: '当前版本暂不支持打开这个原生页面' }));
      }
      return;
    }
    if (apiName === 'closeWindow') {
      this.dispatchWhistle(target, '__onCommandSuccessCallback', cmdId, '{}');
      if (this.showPopup) {
        this.showPopup = false;
      } else {
        RouterBus.pop();
      }
      return;
    }
    if (apiName === 'getNetworkType') {
      this.dispatchWhistle(target, '__onCommandSuccessCallback', cmdId, JSON.stringify({ networkType: currentNetworkType() }));
      return;
    }
    if (apiName === 'getDeviceId') {
      const id = KvStore.getDeviceId();
      this.dispatchWhistle(target, '__onCommandSuccessCallback', cmdId, JSON.stringify({ deviceId: id, whistleId: id }));
      return;
    }
    if (apiName === 'setOrientation') {
      const to = Math.trunc(JsonUtil.getNum(p, 'toOrientation', 0));
      if (to === 1) {
        this.applyOrientation(window.Orientation.PORTRAIT);
      } else if (to === 2) {
        this.applyOrientation(window.Orientation.LANDSCAPE);
      } else if (to === 3) {
        this.applyOrientation(window.Orientation.LANDSCAPE_INVERTED);
      } else if (to === 4) {
        this.applyOrientation(window.Orientation.AUTO_ROTATION);
      } else {
        this.applyOrientation(window.Orientation.UNSPECIFIED);
      }
      this.dispatchWhistle(target, '__onCommandSuccessCallback', cmdId, '{}');
      return;
    }
    this.dispatchWhistle(target, '__onCommandFailCallback', cmdId, JSON.stringify({ message: '当前版本暂不支持这个网页能力' }));
  }

  private registerBridges(target: webview.WebviewController, includeGeo: boolean): void {
    const proxy = new WhistleProxy((cid: string, api: string, paras: string) => {
      this.handleWhistleCommand(target, cid, api, paras).catch(() => {});
    });
    const methods = ['configApp', 'debugOut', 'issueCommand'];
    try {
      target.registerJavaScriptProxy(proxy, '__nativeWhistleProxy', methods);
      target.registerJavaScriptProxy(proxy, 'JSNativeProxy', methods);
      if (includeGeo) {
        const geo = new GeoProxy((reqId: string) => {
          fetchDeviceLocationGcj02(9000).then((pt) => {
            if (this.disposed) {
              return;
            }
            const js = pt
              ? `window.__idutGeoResolve&&window.__idutGeoResolve(${JSON.stringify(reqId)},${pt.lat},${pt.lng},${pt.accuracy},null);`
              : `window.__idutGeoResolve&&window.__idutGeoResolve(${JSON.stringify(reqId)},null,null,null,'unavailable');`;
            target.runJavaScript(js).catch(() => {});
          }).catch(() => {});
        });
        target.registerJavaScriptProxy(geo, 'IdutGeo', ['request']);
      }
    } catch (_e) {
      // ignore
    }
  }

  private reloadOrLoadInitial(): void {
    this.errorViewText = '';
    try {
      const cur = this.controller.getUrl() ?? '';
      if ((cur.length === 0 || cur === 'about:blank') && this.params.url.length > 0) {
        this.controller.loadUrl(this.params.url);
      } else {
        this.controller.refresh();
      }
    } catch (_e) {
      if (this.params.url.length > 0) {
        try {
          this.controller.loadUrl(this.params.url);
        } catch (_e2) {
          // ignore
        }
      }
    }
  }

  private async prepareAndLoad(): Promise<void> {
    if (AuthManager.isLoggedIn()) {
      await Promise.race([
        Promise.all([SessionRefresher.ensure(false), SessionRefresher.ensureSkey()]),
        timeoutRace(3000)
      ]);
      AuthManager.injectSession();
    }
    if (!this.disposed && this.params.url.length > 0) {
      if (isWeChatPayHost(HttpUtil.extractHost(this.params.url))) {
        this.controller.loadUrl(this.params.url, [{ headerKey: 'Referer', headerValue: WECHAT_PAY_REFERER }]);
      } else {
        this.controller.loadUrl(this.params.url);
      }
    }
  }

  private handleWeChatMwebUrl(url: string): void {
    const headers: Record<string, string> = {};
    headers['User-Agent'] = this.computedUa();
    headers['Referer'] = WECHAT_PAY_REFERER;
    headers['Accept'] = 'text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8';
    HttpUtil.request({
      url: url,
      method: 'GET',
      headers: headers,
      connectTimeout: 12000,
      readTimeout: 15000,
      followRedirects: false
    }).then((resp) => {
      if (this.disposed) {
        return;
      }
      if (resp.location && resp.location.toLowerCase().startsWith('weixin://')) {
        this.openExternal(resp.location);
        return;
      }
      const m = resp.body.match(/weixin:\/\/wap\/pay[^"'<>\s\\]+/i);
      if (m && m[0]) {
        const wxUri = m[0].replace(/\\u0026/g, '&').replace(/&amp;/g, '&');
        this.openExternal(wxUri);
        return;
      }
      try {
        this.controller.loadUrl(url, [{ headerKey: 'Referer', headerValue: WECHAT_PAY_REFERER }]);
      } catch (_e) {
        // ignore
      }
    }).catch(() => {
      if (!this.disposed) {
        try {
          this.controller.loadUrl(url, [{ headerKey: 'Referer', headerValue: WECHAT_PAY_REFERER }]);
        } catch (_e) {
          // ignore
        }
      }
    });
  }

  private openExternal(uri: string): void {
    try {
      const ctx = this.getUIContext().getHostContext() as common.UIAbilityContext;
      const want: Want = { action: 'ohos.want.action.viewData', uri: uri };
      ctx.startAbility(want).catch(() => {
        RouterBus.toast('未找到可打开该链接的应用');
      });
    } catch (_e) {
      RouterBus.toast('无法拉起外部应用');
    }
  }

  private openViaWebVpn(): void {
    const cur = this.controller.getUrl() || this.params.url;
    if (SportsPlatform.isWebVpn(cur)) {
      RouterBus.toast('当前已在 WebVPN 中');
      return;
    }
    const wrapped = SportsPlatform.wrap(cur);
    const cookie = HttpUtil.getCookie(SportsPlatform.WEBVPN_ORIGIN);
    const hasTicket = /wengine_vpn_ticket=[^;\s]+/.test(cookie);
    if (hasTicket) {
      this.controller.loadUrl(wrapped);
    } else {
      this.pendingWebVpnUrl = wrapped;
      this.controller.loadUrl(SportsPlatform.WEBVPN_LOGIN);
    }
  }

  private pollThenTarget(): void {
    if (this.disposed || this.thenNavigated || this.params.thenUrl.length === 0) {
      return;
    }
    const cur = this.controller.getUrl() ?? '';
    if (HttpUtil.extractHost(cur) !== 'card.m.dlut.edu.cn') {
      return;
    }
    if (this.thenAttempts >= 8) {
      this.thenNavigated = true;
      this.controller.loadUrl(this.params.thenUrl);
      return;
    }
    this.thenAttempts += 1;
    const js = buildThenMatchJs(this.params.thenMatch);
    this.controller.runJavaScript(js).then((raw: string) => {
      if (this.disposed || this.thenNavigated) {
        return;
      }
      const found = JsonUtil.parseJsString(raw).trim();
      if (found.startsWith('http')) {
        this.thenNavigated = true;
        this.controller.loadUrl(found);
      } else {
        this.clearThenTimer();
        this.thenTimerId = setTimeout(() => {
          this.thenTimerId = -1;
          this.pollThenTarget();
        }, 700);
      }
    }).catch(() => {
      this.thenNavigated = true;
      this.controller.loadUrl(this.params.thenUrl);
    });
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
            .onClick(() => {
              if (this.showPopup) {
                this.showPopup = false;
              } else if (this.controller.accessBackward()) {
                this.controller.backward();
              } else {
                RouterBus.pop();
              }
            })
            Text(this.pageTitle)
              .fontSize(17)
              .fontWeight(600)
              .fontColor(this.pal().onSurface)
              .layoutWeight(1)
              .maxLines(1)
              .textOverflow({ overflow: TextOverflow.Ellipsis })
            Stack({ alignContent: Alignment.Center }) {
              SymbolGlyph($r('sys.symbol.arrow_clockwise'))
                .fontSize(19)
                .fontColor([this.pal().onSurface])
            }
            .width(36)
            .height(36)
            .borderRadius(18)
            .onClick(() => {
              this.reloadOrLoadInitial();
            })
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
          .alignItems(VerticalAlign.Center)

          if (this.progress > 0 && this.progress < 100) {
            Progress({ value: this.progress, total: 100, type: ProgressType.Linear })
              .width('100%')
              .height(3)
              .color(this.pal().primary)
          }

          Stack() {
            Web({ src: '', controller: this.controller })
              .width('100%')
              .height('100%')
              .enableAutoFill(!this.params.weishao)
              .javaScriptAccess(true)
              .domStorageAccess(true)
              .databaseAccess(true)
              .mixedMode(MixedMode.All)
              .zoomAccess(true)
              .multiWindowAccess(true)
              .allowWindowOpenMethod(true)
              .geolocationAccess(true)
              .overviewModeAccess(true)
              .onControllerAttached(() => {
                try {
                  webview.WebCookieManager.putAcceptCookieEnabled(true);
                  webview.WebCookieManager.putAcceptThirdPartyCookieEnabled(true);
                  this.defaultUa = this.controller.getUserAgent();
                  this.controller.setCustomUserAgent(this.computedUa());
                  this.registerBridges(this.controller, mapGeoAppliesTo(this.params.url));
                  this.prepareAndLoad().catch((e: Object) => {
                    Diagnostics.log(`网页加载启动失败: ${String(e)}`);
                  });
                } catch (_e) {
                  this.errorViewText = '网页组件初始化失败';
                }
              })
              .onTitleReceive((event) => {
                if (event && event.title && event.title.trim().length > 0 && event.title !== 'about:blank') {
                  this.pageTitle = event.title.trim();
                }
              })
              .onProgressChange((event) => {
                if (event) {
                  this.progress = event.newProgress;
                  const cur = this.controller.getUrl() ?? '';
                  if (mapGeoAppliesTo(cur) && this.geoInjectCount < 2) {
                    this.geoInjectCount += 1;
                    this.controller.runJavaScript(MAP_GEO_SCRIPT).catch(() => {});
                  }
                }
              })
              .onPageBegin((event) => {
                const url = event ? event.url : '';
                this.geoInjectCount = 0;
                this.errorViewText = '';
                if (url.indexOf('ticket=ST-') >= 0) {
                  AuthManager.markLoggedIn();
                }
                if (mapGeoAppliesTo(url)) {
                  this.controller.runJavaScript(MAP_GEO_SCRIPT).catch(() => {});
                }
              })
              .onPageEnd((event) => {
                const url = event ? event.url : (this.controller.getUrl() ?? '');
                this.progress = 100;
                HttpUtil.flushCookies();
                LoginBus.refresh();
                RouterBus.setDiagPage('Web', `url=${Diagnostics.safeUrl(url)}`);
                this.controller.runJavaScript('if(window.Whistle&&Whistle.__onReady){Whistle.__onReady();}').catch(() => {});
                if (HttpUtil.extractHost(url) === 'card.m.dlut.edu.cn' && url.indexOf('openCardPayNew') >= 0) {
                  this.controller.runJavaScript(
                    '(function(){try{setTimeout(function(){var el=document.getElementById("pay1");if(el&&el.parentElement){el.parentElement.click();}},260);}catch(e){}})();'
                  ).catch(() => {});
                }
                if (mapGeoAppliesTo(url)) {
                  this.controller.runJavaScript(MAP_GEO_SCRIPT).catch(() => {});
                }
                if (this.pendingWebVpnUrl.length > 0 &&
                  url.startsWith(SportsPlatform.WEBVPN_ORIGIN) &&
                  url.indexOf('webvpn.dlut.edu.cn/login') < 0 &&
                  url.indexOf('/cas/login') < 0 &&
                  url.indexOf('sso.dlut.edu.cn') < 0) {
                  const target = this.pendingWebVpnUrl;
                  this.pendingWebVpnUrl = '';
                  this.controller.loadUrl(target);
                  return;
                }
                if (this.params.thenUrl.length > 0 && !this.thenNavigated &&
                  HttpUtil.extractHost(url) === 'card.m.dlut.edu.cn' &&
                  url.indexOf('errorPage') < 0) {
                  this.clearThenTimer();
                  this.thenTimerId = setTimeout(() => {
                    this.thenTimerId = -1;
                    this.pollThenTarget();
                  }, 700);
                }
              })
              .onLoadIntercept((event) => {
                if (!event || !event.data) {
                  return false;
                }
                const url = event.data.getRequestUrl();
                if (event.data.isMainFrame() && event.data.getRequestMethod().toUpperCase() === 'GET') {
                  const host = HttpUtil.extractHost(url);
                  if (isWeChatPayHost(host)) {
                    if (this.lastWxTenpayUrl === url) {
                      return false;
                    }
                    const hdrs = event.data.getRequestHeader();
                    let hasRef = false;
                    for (let i = 0; i < hdrs.length; i++) {
                      if (hdrs[i].headerKey.toLowerCase() === 'referer' &&
                        hdrs[i].headerValue.startsWith(WECHAT_PAY_REFERER)) {
                        hasRef = true;
                      }
                    }
                    if (!hasRef) {
                      this.lastWxTenpayUrl = url;
                      setTimeout(() => {
                        if (!this.disposed) {
                          this.handleWeChatMwebUrl(url);
                        }
                      }, 0);
                      return true;
                    }
                  }
                }
                const low = url.toLowerCase();
                for (let i = 0; i < EXTERNAL_SCHEMES.length; i++) {
                  if (low.startsWith(EXTERNAL_SCHEMES[i])) {
                    setTimeout(() => {
                      if (!this.disposed) {
                        this.openExternal(url);
                      }
                    }, 0);
                    return true;
                  }
                }
                return false;
              })
              .onHttpErrorReceive((event) => {
                if (!event || !event.request.isMainFrame()) {
                  return;
                }
                const code = event.response.getResponseCode();
                const url = event.request.getRequestUrl();
                if (code === 404 && HttpUtil.extractHost(url).indexOf('jxgl') >= 0 && !this.jxglFallbackDone) {
                  this.jxglFallbackDone = true;
                  this.controller.loadUrl('http://jxgl.dlut.edu.cn/student/');
                  return;
                }
                if (code >= 500) {
                  this.errorViewText = '学校服务器暂时不可用，请稍后重试。';
                }
              })
              .onGeolocationShow((event) => {
                if (event) {
                  event.geolocation.invoke(event.origin, true, true);
                }
              })
              .onWindowNew((event) => {
                if (event) {
                  this.popupController = new webview.WebviewController();
                  this.showPopup = true;
                  event.handler.setWebController(this.popupController);
                }
              })

            if (this.errorViewText.length > 0) {
              Column({ space: 12 }) {
                Text(this.errorViewText).fontSize(15).fontColor(this.pal().onSurface)
                Button('重试')
                  .backgroundColor(this.pal().primary)
                  .fontColor(this.pal().onPrimary)
                  .onClick(() => {
                    this.reloadOrLoadInitial();
                  })
              }
              .width('100%')
              .height('100%')
              .justifyContent(FlexAlign.Center)
              .backgroundColor(this.pal().background)
            }

            if (this.showPopup) {
              Stack({ alignContent: Alignment.TopEnd }) {
                Web({ src: '', controller: this.popupController })
                  .width('100%')
                  .height('100%')
                  .javaScriptAccess(true)
                  .domStorageAccess(true)
                  .mixedMode(MixedMode.All)
                  .onControllerAttached(() => {
                    this.registerBridges(this.popupController, false);
                  })
                  .onWindowExit(() => {
                    this.showPopup = false;
                  })
                Text('关闭')
                  .fontSize(13)
                  .fontColor('#FFFFFF')
                  .backgroundColor('#AA000000')
                  .borderRadius(16)
                  .padding({ left: 12, right: 12, top: 6, bottom: 6 })
                  .margin(12)
                  .onClick(() => {
                    this.showPopup = false;
                  })
              }
              .width('100%')
              .height('100%')
              .backgroundColor(this.pal().background)
            }
          }
          .width('100%')
          .layoutWeight(1)
        }
        .width('100%')
        .height('100%')

        if (this.showMenu) {
          Stack({ alignContent: Alignment.TopEnd }) {
            Column().width('100%').height('100%').backgroundColor('#22000000').onClick(() => {
              this.showMenu = false;
            })
            Column() {
              this.menuItem('刷新', () => this.reloadOrLoadInitial())
              this.menuItem(this.desktopMode ? '切换为手机版' : '切换为桌面版', () => {
                this.desktopMode = !this.desktopMode;
                this.controller.setCustomUserAgent(this.computedUa());
                this.controller.refresh();
              })
              this.menuItem(this.landscape ? '切换为竖屏' : '切换为横屏', () => {
                this.landscape = !this.landscape;
                this.applyOrientation(this.landscape ? window.Orientation.LANDSCAPE : window.Orientation.PORTRAIT);
              })
              this.menuItem('在浏览器打开', () => this.openExternal(this.controller.getUrl() || this.params.url))
              this.menuItem('用 WebVPN 打开', () => this.openViaWebVpn())
              this.menuItem('直接返回', () => RouterBus.pop())
            }
            .width(172)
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
      if (this.showMenu) {
        this.showMenu = false;
        return true;
      }
      if (this.showPopup) {
        this.showPopup = false;
        return true;
      }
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

  @Builder
  private menuItem(label: string, onTap: () => void) {
    Text(label)
      .fontSize(14)
      .fontColor(this.pal().onSurface)
      .width('100%')
      .padding({ left: 16, right: 16, top: 12, bottom: 12 })
      .onClick(() => {
        this.showMenu = false;
        onTap();
      })
  }
}
