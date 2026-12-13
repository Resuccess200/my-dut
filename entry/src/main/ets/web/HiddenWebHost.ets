import { webview } from '@kit.ArkWeb';
import { ExamData, GradeData } from '../data/AcademicModels';
import { AuthManager } from '../data/AuthManager';
import { Diagnostics } from '../data/Diagnostics';
import { EcardPlatform, EcardSessionData } from '../data/EcardPlatform';
import { ModuleCatalog } from '../data/ModuleCatalog';
import { NetworkRepository, NetworkStatus } from '../data/NetworkRepository';
import { SessionRefresher } from '../data/SessionRefresher';
import { DESKTOP_UA, HttpUtil, WEISHAO_UA_SUFFIX } from '../utils/HttpUtil';
import { JsonUtil } from '../utils/JsonUtil';
import {
  buildAcademicScript,
  buildPanjinSsoScript,
  CARD_BALANCE_SCRIPT,
  NETWORK_WEB_SCRIPT,
  parseAcademicExam,
  parseAcademicGrade
} from './WebScripts';

/**
 * 离屏玉兰卡余额同步 WebView（对应 CardBalanceWebReader）。
 */
@Component
export struct CardBalanceHiddenWeb {
  onBalance: (balance: string) => void = () => {};
  onFailure: (message: string) => void = () => {};
  private controller: webview.WebviewController = new webview.WebviewController();
  private timerId: number = -1;
  private attempts: number = 0;
  private finished: boolean = false;

  aboutToDisappear(): void {
    this.finished = true;
    this.clearTimer();
  }

  private clearTimer(): void {
    if (this.timerId >= 0) {
      clearTimeout(this.timerId);
      this.timerId = -1;
    }
  }

  private schedule(ms: number): void {
    this.clearTimer();
    if (this.finished) {
      return;
    }
    this.timerId = setTimeout(() => {
      this.timerId = -1;
      this.poll();
    }, ms);
  }

  private poll(): void {
    if (this.finished) {
      return;
    }
    if (this.attempts >= 24) {
      this.finished = true;
      this.onFailure('网页余额同步超时');
      return;
    }
    this.attempts += 1;
    this.controller.runJavaScript(CARD_BALANCE_SCRIPT).then((raw: string) => {
      if (this.finished) {
        return;
      }
      const val = JsonUtil.parseJsString(raw).trim();
      if (/^-?\d+(\.\d{1,2})?$/.test(val)) {
        this.finished = true;
        this.onBalance(val);
      } else {
        this.schedule(700);
      }
    }).catch(() => {
      this.schedule(700);
    });
  }

  build() {
    Web({ src: '', controller: this.controller })
      .width(360)
      .height(640)
      .opacity(0.01)
      .position({ x: -10000, y: 0 })
      .hitTestBehavior(HitTestMode.None)
      .focusable(false)
      .enableAutoFill(false)
      .javaScriptAccess(true)
      .domStorageAccess(true)
      .databaseAccess(true)
      .mixedMode(MixedMode.All)
      .onControllerAttached(() => {
        try {
          AuthManager.injectSession();
          webview.WebCookieManager.putAcceptCookieEnabled(true);
          webview.WebCookieManager.putAcceptThirdPartyCookieEnabled(true);
          this.controller.setCustomUserAgent(this.controller.getUserAgent() + WEISHAO_UA_SUFFIX);
          setTimeout(() => {
            if (!this.finished) {
              this.controller.loadUrl(ModuleCatalog.ECARD_HOME);
            }
          }, 200);
        } catch (_e) {
          this.onFailure('网页组件初始化失败');
        }
      })
      .onPageEnd(() => {
        if (!this.finished) {
          this.schedule(800);
        }
      })
      .onErrorReceive((event) => {
        if (!this.finished && event && event.request.isMainFrame()) {
          this.finished = true;
          this.onFailure(`网页加载失败：${event.error.getErrorInfo()}`);
        }
      })
  }
}

/**
 * 离屏主校区校园网流量/网费兜底 WebView（对应 NetworkWebReader）。
 */
@Component
export struct NetworkHiddenWeb {
  maxMs: number = 55000;
  onResult: (status: NetworkStatus) => void = () => {};
  onFailure: (message: string) => void = () => {};
  private controller: webview.WebviewController = new webview.WebviewController();
  private timerId: number = -1;
  private deadlineTimerId: number = -1;
  private attempts: number = 0;
  private finished: boolean = false;

  aboutToAppear(): void {
    this.deadlineTimerId = setTimeout(() => {
      if (!this.finished) {
        this.finished = true;
        this.clearTimer();
        this.onFailure('网页数据读取超时');
      }
    }, this.maxMs);
  }

  aboutToDisappear(): void {
    this.finished = true;
    this.clearTimer();
    if (this.deadlineTimerId >= 0) {
      clearTimeout(this.deadlineTimerId);
      this.deadlineTimerId = -1;
    }
  }

  private clearTimer(): void {
    if (this.timerId >= 0) {
      clearTimeout(this.timerId);
      this.timerId = -1;
    }
  }

  private schedule(ms: number): void {
    this.clearTimer();
    if (this.finished) {
      return;
    }
    this.timerId = setTimeout(() => {
      this.timerId = -1;
      this.poll();
    }, ms);
  }

  private poll(): void {
    if (this.finished) {
      return;
    }
    if (this.attempts >= 65) {
      this.finished = true;
      this.onFailure('网页数据读取超时');
      return;
    }
    this.attempts += 1;
    this.controller.runJavaScript(NETWORK_WEB_SCRIPT).then((raw: string) => {
      if (this.finished) {
        return;
      }
      const payload = JsonUtil.parseJsResult(raw);
      const status = payload ? NetworkRepository.buildFromWebPayload(payload) : null;
      if (status) {
        this.finished = true;
        this.clearTimer();
        this.onResult(status);
      } else {
        this.schedule(900);
      }
    }).catch(() => {
      this.schedule(900);
    });
  }

  build() {
    Web({ src: '', controller: this.controller })
      .width(360)
      .height(640)
      .opacity(0.01)
      .position({ x: -10000, y: 0 })
      .hitTestBehavior(HitTestMode.None)
      .focusable(false)
      .enableAutoFill(false)
      .javaScriptAccess(true)
      .domStorageAccess(true)
      .databaseAccess(true)
      .mixedMode(MixedMode.All)
      .onControllerAttached(() => {
        try {
          AuthManager.injectSession();
          webview.WebCookieManager.putAcceptCookieEnabled(true);
          webview.WebCookieManager.putAcceptThirdPartyCookieEnabled(true);
          this.controller.setCustomUserAgent(this.controller.getUserAgent() + WEISHAO_UA_SUFFIX);
          setTimeout(() => {
            if (!this.finished) {
              this.controller.loadUrl(ModuleCatalog.NETWORK_SELF);
            }
          }, 200);
        } catch (_e) {
          this.onFailure('网页组件初始化失败');
        }
      })
      .onPageEnd(() => {
        if (!this.finished) {
          this.schedule(1000);
        }
      })
      .onErrorReceive((event) => {
        if (!this.finished && event && event.request.isMainFrame()) {
          this.finished = true;
          this.onFailure('网页加载失败');
        }
      })
  }
}

/**
 * 盘锦校区锐捷 SAM+ 自动统一认证离屏 WebView（对应 PanjinSsoWebReader）。
 * 打开 /sam-self/ -> 跳 /sam-sso/login -> 自动勾选协议并点击 adapter.svg ->
 * 复用 sso.dlut.edu.cn CAS Cookie 免登回跳 -> 页内探测明文 package/overview。
 */
@Component
export struct PanjinSsoHiddenWeb {
  maxMs: number = 28000;
  onAuthenticated: (overviewJson: string) => void = () => {};
  onNeedLogin: (message: string) => void = () => {};
  onError: (message: string) => void = () => {};
  private controller: webview.WebviewController = new webview.WebviewController();
  private timerId: number = -1;
  private deadlineTimerId: number = -1;
  private attempts: number = 0;
  private adapterClickCount: number = 0;
  private lastAdapterClickAt: number = 0;
  private noAdapterTicks: number = 0;
  private casLoginTicks: number = 0;
  private selfUnauthTicks: number = 0;
  private finished: boolean = false;

  aboutToAppear(): void {
    this.deadlineTimerId = setTimeout(() => {
      if (!this.finished) {
        this.finished = true;
        this.clearTimer();
        this.onError('盘锦统一认证登录超时，请重试或打开网页版');
      }
    }, this.maxMs);
  }

  aboutToDisappear(): void {
    this.finished = true;
    this.clearTimer();
    if (this.deadlineTimerId >= 0) {
      clearTimeout(this.deadlineTimerId);
      this.deadlineTimerId = -1;
    }
  }

  private clearTimer(): void {
    if (this.timerId >= 0) {
      clearTimeout(this.timerId);
      this.timerId = -1;
    }
  }

  private schedule(ms: number): void {
    this.clearTimer();
    if (this.finished) {
      return;
    }
    this.timerId = setTimeout(() => {
      this.timerId = -1;
      this.poll();
    }, ms);
  }

  private poll(): void {
    if (this.finished) {
      return;
    }
    if (this.attempts >= 36) {
      this.finished = true;
      this.onError('盘锦统一认证登录超时，请重试或打开网页版');
      return;
    }
    this.attempts += 1;
    const canClick = this.adapterClickCount < 3 && (Date.now() - this.lastAdapterClickAt) >= 2500;
    this.controller.runJavaScript(buildPanjinSsoScript(canClick)).then((raw: string) => {
      if (this.finished) {
        return;
      }
      const payload = JsonUtil.parseJsResult(raw);
      if (!payload) {
        this.schedule(750);
        return;
      }
      const stage = JsonUtil.getStr(payload, 'stage', '');
      if (stage === 'self_ok') {
        HttpUtil.flushCookies();
        const ov = JsonUtil.getStr(payload, 'overview', '');
        this.finished = true;
        this.clearTimer();
        this.onAuthenticated(ov);
      } else if (stage === 'self_unauth') {
        this.selfUnauthTicks += 1;
        if (this.selfUnauthTicks >= 4) {
          this.selfUnauthTicks = 0;
          this.controller.loadUrl(ModuleCatalog.PANJIN_NETWORK_SELF);
          this.schedule(1000);
        } else {
          this.schedule(750);
        }
      } else if (stage === 'sso_checked') {
        this.schedule(250);
      } else if (stage === 'sso_clicked') {
        this.adapterClickCount += 1;
        this.lastAdapterClickAt = Date.now();
        this.noAdapterTicks = 0;
        Diagnostics.log(`盘锦SSO已触发其他登录方式（第${this.adapterClickCount}次）`);
        this.schedule(900);
      } else if (stage === 'sso_waiting_adapter') {
        if (JsonUtil.getBool(payload, 'formReady', false)) {
          this.noAdapterTicks += 1;
        }
        const err = JsonUtil.getStr(payload, 'error', '').trim();
        if (this.noAdapterTicks >= 8) {
          Diagnostics.log(`盘锦SSO未找到其他登录方式入口: ${err}`);
          this.finished = true;
          this.onNeedLogin(err.length > 0 ? err : '未检测到统一认证入口，请打开网页版登录');
        } else {
          this.schedule(750);
        }
      } else if (stage === 'sso_cooldown') {
        const err = JsonUtil.getStr(payload, 'error', '').trim();
        if (this.adapterClickCount >= 3 && (Date.now() - this.lastAdapterClickAt) >= 2500) {
          Diagnostics.log(`盘锦SSO跳转未生效: ${err}`);
          this.finished = true;
          this.onNeedLogin(err.length > 0 ? err : '统一认证未能自动跳转，请打开网页版登录');
        } else {
          this.schedule(750);
        }
      } else if (stage === 'cas_login') {
        this.casLoginTicks += 1;
        if (this.casLoginTicks >= 3) {
          this.finished = true;
          this.onNeedLogin('统一身份认证会话已失效，请重新登录');
        } else {
          this.schedule(750);
        }
      } else {
        this.schedule(750);
      }
    }).catch(() => {
      this.schedule(750);
    });
  }

  build() {
    Web({ src: '', controller: this.controller })
      .width(360)
      .height(640)
      .opacity(0.01)
      .position({ x: -10000, y: 0 })
      .hitTestBehavior(HitTestMode.None)
      .focusable(false)
      .enableAutoFill(false)
      .javaScriptAccess(true)
      .domStorageAccess(true)
      .databaseAccess(true)
      .mixedMode(MixedMode.All)
      .onControllerAttached(() => {
        try {
          AuthManager.injectSession();
          webview.WebCookieManager.putAcceptCookieEnabled(true);
          webview.WebCookieManager.putAcceptThirdPartyCookieEnabled(true);
          this.controller.setCustomUserAgent(DESKTOP_UA);
          setTimeout(() => {
            if (!this.finished) {
              this.controller.loadUrl(ModuleCatalog.PANJIN_NETWORK_SELF);
            }
          }, 300);
        } catch (_e) {
          this.onError('网页组件初始化失败');
        }
      })
      .onPageEnd(() => {
        if (!this.finished) {
          this.casLoginTicks = 0;
          this.selfUnauthTicks = 0;
          this.schedule(500);
        }
      })
      .onErrorReceive((event) => {
        if (!this.finished && event && event.request.isMainFrame()) {
          Diagnostics.log(`盘锦SSO加载失败: ${event.error.getErrorInfo()}`);
          this.finished = true;
          this.onError('无法连接盘锦自助中心，请检查网络后重试');
        }
      })
  }
}

/**
 * 离屏成绩 / 考试安排抓取 WebView（对应 AcademicWebReader）。
 */
@Component
export struct AcademicHiddenWeb {
  kind: 'grade' | 'exam' = 'exam';
  onGrade: (data: GradeData) => void = () => {};
  onExam: (data: ExamData) => void = () => {};
  onNeedLogin: (message: string) => void = () => {};
  onError: (message: string) => void = () => {};
  private controller: webview.WebviewController = new webview.WebviewController();
  private timerId: number = -1;
  private attempts: number = 0;
  private loginCycles: number = 0;
  private loadErrors: number = 0;
  private timeoutCycles: number = 0;
  private navigatedToInfo: boolean = false;
  private finished: boolean = false;

  private targetUrl(): string {
    return this.kind === 'grade' ? ModuleCatalog.GRADE_URL : ModuleCatalog.EXAM_URL;
  }

  aboutToDisappear(): void {
    this.finished = true;
    this.clearTimer();
  }

  private clearTimer(): void {
    if (this.timerId >= 0) {
      clearTimeout(this.timerId);
      this.timerId = -1;
    }
  }

  private schedule(ms: number): void {
    this.clearTimer();
    if (this.finished) {
      return;
    }
    this.timerId = setTimeout(() => {
      this.timerId = -1;
      this.poll();
    }, ms);
  }

  private retryReload(): void {
    this.attempts = 0;
    AuthManager.injectSession();
    this.clearTimer();
    this.timerId = setTimeout(() => {
      this.timerId = -1;
      if (!this.finished) {
        this.controller.loadUrl(this.targetUrl());
      }
    }, 1200);
  }

  private poll(): void {
    if (this.finished) {
      return;
    }
    if (this.attempts >= 60) {
      if (this.timeoutCycles < 2 && AuthManager.isLoggedIn()) {
        this.timeoutCycles += 1;
        this.retryReload();
      } else {
        this.finished = true;
        this.onError('页面读取超时，请重试或打开网页版');
      }
      return;
    }
    this.attempts += 1;
    this.controller.runJavaScript(buildAcademicScript(this.kind)).then((raw: string) => {
      if (this.finished) {
        return;
      }
      const payload = JsonUtil.parseJsResult(raw);
      if (!payload) {
        this.schedule(800);
        return;
      }
      if (JsonUtil.getBool(payload, 'apiFailed', false)) {
        this.finished = true;
        this.onError('成绩暂时没读到，请稍后重试');
        return;
      }
      if (JsonUtil.getBool(payload, 'needLogin', false)) {
        if (this.attempts <= 2) {
          this.schedule(900);
        } else if (this.loginCycles < 2 && AuthManager.isLoggedIn()) {
          this.loginCycles += 1;
          this.retryReload();
        } else {
          this.finished = true;
          this.onNeedLogin('登录状态已失效，请重新登录');
        }
        return;
      }
      if (JsonUtil.getBool(payload, 'ready', false)) {
        this.finished = true;
        this.clearTimer();
        if (this.kind === 'grade') {
          this.onGrade(parseAcademicGrade(payload));
        } else {
          this.onExam(parseAcademicExam(payload));
        }
        return;
      }
      const nextUrl = JsonUtil.getStr(payload, 'nextUrl', '').trim();
      const curUrl = this.controller.getUrl() ?? '';
      if (!this.navigatedToInfo && this.attempts >= 3 && nextUrl.length > 0 && nextUrl !== curUrl) {
        this.navigatedToInfo = true;
        this.attempts = 0;
        this.controller.loadUrl(nextUrl);
        return;
      }
      this.schedule(800);
    }).catch(() => {
      this.schedule(800);
    });
  }

  build() {
    Web({ src: '', controller: this.controller })
      .width(360)
      .height(640)
      .opacity(0.01)
      .position({ x: -10000, y: 0 })
      .hitTestBehavior(HitTestMode.None)
      .focusable(false)
      .enableAutoFill(false)
      .javaScriptAccess(true)
      .domStorageAccess(true)
      .databaseAccess(true)
      .mixedMode(MixedMode.All)
      .onControllerAttached(() => {
        try {
          AuthManager.injectSession();
          webview.WebCookieManager.putAcceptCookieEnabled(true);
          webview.WebCookieManager.putAcceptThirdPartyCookieEnabled(true);
          this.controller.setCustomUserAgent(DESKTOP_UA);
          setTimeout(() => {
            if (!this.finished) {
              this.controller.loadUrl(this.targetUrl());
            }
          }, 300);
        } catch (_e) {
          this.onError('网页组件初始化失败');
        }
      })
      .onPageEnd(() => {
        if (!this.finished) {
          this.attempts = 0;
          this.schedule(650);
        }
      })
      .onErrorReceive((event) => {
        if (!this.finished && event && event.request.isMainFrame()) {
          if (this.loadErrors < 2 && AuthManager.isLoggedIn()) {
            this.loadErrors += 1;
            this.retryReload();
          } else {
            this.finished = true;
            this.onError('页面没能加载出来，请检查网络后重试');
          }
        }
      })
  }
}

const ECARD_SESSION_WEB_SCRIPT = `(function() {
  try {
    var href = String(location.href || '');
    var host = String(location.hostname || '');
    var bodyText = (document.body && document.body.innerText) ? document.body.innerText : '';
    var title = String(document.title || '');
    var needLogin = false;
    if (host.indexOf('sso.dlut.edu.cn') >= 0 && (document.querySelector('input[type="password"]') || bodyText.indexOf('统一身份认证') >= 0)) {
      needLogin = true;
    }
    var openidEl = document.getElementById('openid') || document.querySelector('input[name="openid"]');
    var openid = openidEl ? String(openidEl.value || '').trim() : '';
    if (!openid && href.indexOf('openid=') >= 0) {
      var mOpen = href.match(/[?&]openid=([^&#]+)/i);
      if (mOpen && mOpen[1]) {
        openid = decodeURIComponent(mOpen[1]);
      }
    }
    var idEl = document.getElementById('idserial') || document.querySelector('input[name="idserial"]');
    var idserial = idEl ? String(idEl.value || '').trim() : '';
    var bal = '';
    var balEl = document.getElementById('hidebalanceid');
    if (balEl) {
      var mB = String(balEl.textContent || '').replace(/,/g, '').match(/-?\\d+(?:\\.\\d{1,2})?/);
      if (mB) bal = mB[0];
    }
    if (!bal && bodyText) {
      var mB2 = bodyText.match(/余额\\s*[：:]\\s*[¥￥]?\\s*([0-9,]+(?:\\.[0-9]{1,2})?)/);
      if (mB2 && mB2[1]) bal = mB2[1].replace(/,/g, '');
    }
    var statusText = '正常';
    var mSt = bodyText.match(/账户状态\\s*[：:]\\s*([^\\s\\n]+)/);
    if (mSt && mSt[1]) statusText = mSt[1].trim();
    var expiryText = '';
    var mEx = bodyText.match(/有效期\\s*[：:]\\s*([0-9-]{6,20})/);
    if (mEx && mEx[1]) expiryText = mEx[1].trim();
    var noticeTitle = '';
    var noticeA = document.querySelector('a[href*="openMessageNoticeList"]');
    if (noticeA) noticeTitle = String(noticeA.textContent || '').replace(/\\s+/g, ' ').trim();
    return JSON.stringify({
      href: href,
      host: host,
      title: title,
      needLogin: needLogin,
      openid: openid,
      idserial: idserial,
      balance: bal,
      statusText: statusText,
      expiryText: expiryText,
      noticeTitle: noticeTitle
    });
  } catch (e) {
    return JSON.stringify({ error: String(e) });
  }
})()`;

/**
 * 离屏玉兰卡 OAuth 会话自动恢复 WebView：
 * 当纯 HTTP 跟随跳转未能完成玉兰卡 OAuth（例如 JS/Cookie 跳转或会话过期）时，
 * 静默在后台跑完官方玉兰卡首页登录链，自动提取 openid + Cookie 并写回 EcardPlatform，
 * 避免虚拟卡弹出“会话失效，请重新登录”死循环。
 */
@Component
export struct EcardAuthHiddenWeb {
  maxMs: number = 24000;
  onSession: (session: EcardSessionData) => void = () => {};
  onNeedLogin: (message: string) => void = () => {};
  onFailure: (message: string) => void = () => {};
  private controller: webview.WebviewController = new webview.WebviewController();
  private timerId: number = -1;
  private deadlineTimerId: number = -1;
  private attempts: number = 0;
  private loginStuckCount: number = 0;
  private triedSilentRelogin: boolean = false;
  private finished: boolean = false;

  aboutToAppear(): void {
    this.deadlineTimerId = setTimeout(() => {
      if (!this.finished) {
        this.finished = true;
        this.clearTimer();
        Diagnostics.log('玉兰卡离屏会话恢复超时');
        this.onFailure('玉兰卡会话恢复超时，请稍后重试');
      }
    }, this.maxMs);
  }

  aboutToDisappear(): void {
    this.finished = true;
    this.clearTimer();
    if (this.deadlineTimerId >= 0) {
      clearTimeout(this.deadlineTimerId);
      this.deadlineTimerId = -1;
    }
  }

  private clearTimer(): void {
    if (this.timerId >= 0) {
      clearTimeout(this.timerId);
      this.timerId = -1;
    }
  }

  private schedule(ms: number): void {
    this.clearTimer();
    if (this.finished) {
      return;
    }
    this.timerId = setTimeout(() => {
      this.timerId = -1;
      this.poll();
    }, ms);
  }

  private trySilentReloginAndReload(): void {
    this.triedSilentRelogin = true;
    this.loginStuckCount = 0;
    SessionRefresher.silentRelogin(true).then((ok: boolean) => {
      if (this.finished) {
        return;
      }
      if (ok) {
        AuthManager.injectSession();
        this.attempts = 0;
        try {
          this.controller.loadUrl(ModuleCatalog.ECARD_HOME);
        } catch (_e) {
          this.onFailure('网页组件重载失败');
        }
      } else {
        this.finished = true;
        this.clearTimer();
        this.onNeedLogin('登录凭证已过期，请重新登录一次');
      }
    }).catch(() => {
      if (!this.finished) {
        this.finished = true;
        this.clearTimer();
        this.onNeedLogin('登录凭证已过期，请重新登录一次');
      }
    });
  }

  private poll(): void {
    if (this.finished) {
      return;
    }
    if (this.attempts >= 35) {
      this.finished = true;
      this.onFailure('玉兰卡会话恢复超时，请稍后重试');
      return;
    }
    this.attempts += 1;
    this.controller.runJavaScript(ECARD_SESSION_WEB_SCRIPT).then((raw: string) => {
      if (this.finished) {
        return;
      }
      const payload = JsonUtil.parseJsResult(raw);
      if (!payload) {
        this.schedule(650);
        return;
      }
      const host = JsonUtil.getStr(payload, 'host', '');
      const openid = JsonUtil.getStr(payload, 'openid', '').trim();
      const needLogin = JsonUtil.getBool(payload, 'needLogin', false);

      if (host === 'card.m.dlut.edu.cn' && openid.length > 0) {
        this.finished = true;
        this.clearTimer();
        HttpUtil.flushCookies();
        const sess = EcardPlatform.saveSessionFromWeb(
          openid,
          JsonUtil.getStr(payload, 'idserial', ''),
          JsonUtil.getStr(payload, 'balance', ''),
          JsonUtil.getStr(payload, 'statusText', '正常'),
          JsonUtil.getStr(payload, 'expiryText', ''),
          JsonUtil.getStr(payload, 'noticeTitle', ''),
          AuthManager.displayName() ?? ''
        );
        Diagnostics.log('玉兰卡离屏会话自动恢复成功');
        this.onSession(sess);
        return;
      }

      if (needLogin) {
        this.loginStuckCount += 1;
        if (this.loginStuckCount >= 3) {
          if (!this.triedSilentRelogin && AuthManager.hasSavedCredentials()) {
            this.trySilentReloginAndReload();
            return;
          }
          this.finished = true;
          this.clearTimer();
          this.onNeedLogin('登录状态已过期，请重新登录一次');
          return;
        }
      } else {
        this.loginStuckCount = 0;
      }
      this.schedule(650);
    }).catch(() => {
      this.schedule(650);
    });
  }

  build() {
    Web({ src: '', controller: this.controller })
      .width(360)
      .height(640)
      .opacity(0.01)
      .position({ x: -10000, y: 0 })
      .hitTestBehavior(HitTestMode.None)
      .focusable(false)
      .enableAutoFill(false)
      .javaScriptAccess(true)
      .domStorageAccess(true)
      .databaseAccess(true)
      .mixedMode(MixedMode.All)
      .onControllerAttached(() => {
        try {
          AuthManager.injectSession();
          webview.WebCookieManager.putAcceptCookieEnabled(true);
          webview.WebCookieManager.putAcceptThirdPartyCookieEnabled(true);
          this.controller.setCustomUserAgent(this.controller.getUserAgent() + WEISHAO_UA_SUFFIX);
          setTimeout(() => {
            if (!this.finished) {
              this.controller.loadUrl(ModuleCatalog.ECARD_HOME);
            }
          }, 150);
        } catch (_e) {
          this.onFailure('玉兰卡会话组件初始化失败');
        }
      })
      .onPageEnd(() => {
        if (!this.finished) {
          this.schedule(500);
        }
      })
      .onErrorReceive((event) => {
        if (!this.finished && event && event.request.isMainFrame()) {
          this.finished = true;
          this.clearTimer();
          this.onFailure(`玉兰卡会话恢复失败：${event.error.getErrorInfo()}`);
        }
      })
  }
}
