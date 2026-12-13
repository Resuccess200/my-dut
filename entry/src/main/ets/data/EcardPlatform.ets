import { AuthManager } from './AuthManager';
import { CardRepository } from './CardRepository';
import { Diagnostics } from './Diagnostics';
import { ModuleCatalog } from './ModuleCatalog';
import { SessionRefresher } from './SessionRefresher';
import { CryptoUtil } from '../utils/CryptoUtil';
import { HttpUtil, WEISHAO_UA_SUFFIX } from '../utils/HttpUtil';
import { JsonRecord, JsonUtil } from '../utils/JsonUtil';
import { KvStore } from '../utils/KvStore';

const ECARD_ORIGIN = 'https://card.m.dlut.edu.cn';
const ECARD_UA =
  `Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Mobile Safari/537.36${WEISHAO_UA_SUFFIX}`;
const SESSION_STORE = 'ecard_session_cache';
const KEY_OPENID = 'openid';
const KEY_IDSERIAL = 'idserial';
const KEY_HOLDER = 'holder_name';
const KEY_BALANCE = 'balance';
const KEY_STATUS = 'status_text';
const KEY_EXPIRY = 'expiry_text';
const KEY_NOTICE = 'notice_title';
const KEY_FETCHED_AT = 'fetched_at';

const KEY_ALPHABET = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789';

export interface EcardAppItem {
  id: string;
  title: string;
  path: string;
  appId: string;
  iconKey: string;
  accentColor: string;
  bgTint: string;
  nativeAction?: 'recharge' | 'virtual_card';
}

/**
 * 按官方玉兰卡移动服务平台首页（card.m.dlut.edu.cn/home/openHomePage）的顺序与分组完整移植的 18 个服务。
 */
export const ECARD_GRID_APPS: EcardAppItem[] = [
  { id: 'auto_recharge', title: '自动充值', path: '/cardpay/autoRecharge', appId: '2025030601', iconKey: 'arrow_2_circlepath', accentColor: '#1976D2', bgTint: '#E6F0FD' },
  { id: 'card_recharge', title: '玉兰卡充值', path: '/cardpay/openCardPayNew', appId: '28', iconKey: 'yuan_circle', accentColor: '#0056A6', bgTint: '#DCEBFF', nativeAction: 'recharge' },
  { id: 'loss_query', title: '查询遗失卡', path: '/losscard/openLossCard', appId: '21', iconKey: 'magnifyingglass', accentColor: '#E65100', bgTint: '#FFF0E0' },
  { id: 'trade_query', title: '查询流水', path: '/selftrade/openQueryCardSelfTrade', appId: '23', iconKey: 'list_bullet', accentColor: '#00796B', bgTint: '#E0F2F1' },
  { id: 'ele_pay', title: '电费充值', path: '/elepay/openElePay', appId: '30', iconKey: 'bolt_fill', accentColor: '#F57C00', bgTint: '#FFF3E0' },
  { id: 'report_loss', title: '卡片挂失', path: '/losscard/openCardReportLoss', appId: '20', iconKey: 'lock_fill', accentColor: '#C62828', bgTint: '#FFEBEE' },
  { id: 'quota_modify', title: '修改限额', path: '/virtualcard/openQrcodeQuotaModify', appId: '50', iconKey: 'slider_horizontal_2', accentColor: '#5E35B1', bgTint: '#EDE7F6' },
  { id: 'net_pay', title: '网费充值', path: '/netpay/openNetPay', appId: '29', iconKey: 'wifi', accentColor: '#0277BD', bgTint: '#E1F5FE' },
  { id: 'unfreeze', title: '卡片解挂', path: '/losscard/openCardsolutionHang', appId: '26', iconKey: 'lock_open_fill', accentColor: '#2E7D32', bgTint: '#E8F5E9' },
  { id: 'water_code', title: '洗浴用水码', path: '/waterpage/boilingWater', appId: '16', iconKey: 'drop_fill', accentColor: '#00838F', bgTint: '#E0F7FA' },
  { id: 'my_bill', title: '我的账单', path: '/bill/openMyBill', appId: '43', iconKey: 'doc_plaintext', accentColor: '#1565C0', bgTint: '#E3F2FD' },
  { id: 'photo_collect', title: '照片采集', path: '/repair/selfHelpPhoto', appId: '75', iconKey: 'camera_fill', accentColor: '#6A1B9A', bgTint: '#F3E5F5' },
  { id: 'bathroom_ctrl', title: '浴室水控', path: '/waterpage/openMBathroomDevice', appId: '81', iconKey: 'drop', accentColor: '#0288D1', bgTint: '#E1F5FE' },
  { id: 'custom_apps', title: '自定义', path: '/application/openApplicationPage', appId: '34', iconKey: 'square_grid_2x2', accentColor: '#455A64', bgTint: '#ECEFF1' },
  { id: 'campus_locus', title: '场所活跃度', path: '/locus/openLocusPageById', appId: '101', iconKey: 'chart_bar', accentColor: '#283593', bgTint: '#E8EAF6' },
  { id: 'gate_auth', title: '校门通行授权', path: '/locus/openLocusPageById', appId: '103', iconKey: 'person_shield', accentColor: '#00695C', bgTint: '#E0F2F1' },
  { id: 'net_coupon', title: '校园网电子券', path: '/thirdredirect/thirdurl?redirecturi=http://v8Nginx5.dlut.edu.cn/jumpV8toIndex', appId: '2024013110570001', iconKey: 'ticket_fill', accentColor: '#AD1457', bgTint: '#FCE4EC' },
  { id: 'unbind_plate', title: '解除绑盘', path: '/scan/cancelBindPlate', appId: '202208261032010', iconKey: 'shield_checkered', accentColor: '#5D4037', bgTint: '#EFEBE9' }
];

export class EcardSessionData {
  openid: string = '';
  idserial: string = '';
  holderName: string = '';
  balance: string = '';
  statusText: string = '正常';
  expiryText: string = '';
  noticeTitle: string = '';
  fetchedAt: number = 0;
}

export class EcardVirtualCardResult {
  kind: 'ok' | 'need_login' | 'error' = 'error';
  needWebFallback: boolean = false;
  imageBase64: string = '';
  paycode: string = '';
  openid: string = '';
  idserial: string = '';
  balance: string = '';
  message: string = '';
}

export class EcardOrderStatusResult {
  kind: 'pending' | 'paid' | 'expired' | 'failed' = 'pending';
  amountYuan: string = '';
  paytime: string = '';
  journo: string = '';
  authcode: string = '';
  message: string = '';
}

export class EcardRechargeResult {
  ok: boolean = false;
  weixinUrl: string = '';
  mwebUrl: string = '';
  htmlPost: string = '';
  partnerjourno: string = '';
  returnurl: string = '';
  fallbackPageUrl: string = '';
  message: string = '';
}

export class EcardScanResult {
  ok: boolean = false;
  redirectUrl: string = '';
  title: string = '';
  message: string = '';
}

function genKey16(): string {
  let out = '';
  for (let i = 0; i < 16; i++) {
    out += KEY_ALPHABET.charAt(Math.floor(Math.random() * KEY_ALPHABET.length));
  }
  return out;
}

function reverseStr(s: string): string {
  let out = '';
  for (let i = s.length - 1; i >= 0; i--) {
    out += s.charAt(i);
  }
  return out;
}

/** 对应 card.m.dlut.edu.cn/js/common/my-encryption.js 的 aesUtil.handleKey */
function handleDkywKey(key: string, encode: boolean): string {
  if (encode) {
    const rotated = key.substring(10) + key.substring(0, 10);
    return reverseStr(rotated);
  }
  const rev = reverseStr(key);
  return rev.substring(6) + rev.substring(0, 6);
}

function encodeDkywDataJson(payload: Object): string {
  const key = genKey16();
  const plain = JSON.stringify(payload);
  const encrypted = CryptoUtil.aesEncrypt(CryptoUtil.utf8ToBytes(key), CryptoUtil.utf8ToBytes(plain), 'ECB');
  return handleDkywKey(key, true) + CryptoUtil.base64Encode(encrypted);
}

function decodeDkywDataJson(datajson: string): JsonRecord | null {
  if (datajson.length <= 16) {
    return null;
  }
  try {
    const header = datajson.substring(0, 16);
    const cipherB64 = datajson.substring(16);
    const key = handleDkywKey(header, false);
    const plainBytes = CryptoUtil.aesDecrypt(CryptoUtil.utf8ToBytes(key), CryptoUtil.base64Decode(cipherB64), 'ECB');
    const plainStr = CryptoUtil.bytesToUtf8(plainBytes);
    return JsonUtil.parseObj(plainStr);
  } catch (_e) {
    return null;
  }
}

function extractHiddenInput(html: string, id: string): string {
  const re1 = new RegExp(`<input[^>]*id=["']${id}["'][^>]*value=["']([^"']*)["']`, 'i');
  const m1 = html.match(re1);
  if (m1 && m1[1]) {
    return m1[1].trim();
  }
  const re2 = new RegExp(`<input[^>]*value=["']([^"']*)["'][^>]*id=["']${id}["']`, 'i');
  const m2 = html.match(re2);
  if (m2 && m2[1]) {
    return m2[1].trim();
  }
  return '';
}

function extractQueryParam(url: string, key: string): string {
  const qIdx = url.indexOf('?');
  if (qIdx < 0) {
    return '';
  }
  const qs = url.substring(qIdx + 1).split('#')[0];
  const pairs = qs.split('&');
  for (let i = 0; i < pairs.length; i++) {
    const eq = pairs[i].indexOf('=');
    if (eq > 0 && pairs[i].substring(0, eq) === key) {
      try {
        return decodeURIComponent(pairs[i].substring(eq + 1));
      } catch (_e) {
        return pairs[i].substring(eq + 1);
      }
    }
  }
  return '';
}

function stripTags(raw: string): string {
  return raw.replace(/<[^>]*>/g, ' ').replace(/&nbsp;/gi, ' ').replace(/\s+/g, ' ').trim();
}

function formatFenToYuan(fenRaw: string): string {
  const n = Number(fenRaw);
  if (Number.isNaN(n)) {
    return fenRaw;
  }
  return (n / 100.0).toFixed(2);
}

function mergeCookiesFromSetCookie(jar: Map<string, Map<string, string>>, url: string, setCookies: string[]): void {
  const host = HttpUtil.extractHost(url);
  if (host.length === 0) {
    return;
  }
  let hostMap = jar.get(host);
  if (!hostMap) {
    hostMap = new Map<string, string>();
    jar.set(host, hostMap);
  }
  const originUrl = url.startsWith('http://') ? `http://${host}/` : `https://${host}/`;
  for (let i = 0; i < setCookies.length; i++) {
    const raw = setCookies[i];
    const first = raw.split(';')[0].trim();
    const eq = first.indexOf('=');
    if (eq > 0) {
      const k = first.substring(0, eq).trim();
      const v = first.substring(eq + 1).trim();
      hostMap.set(k, v);
      HttpUtil.setCookie(originUrl, `${first}; Path=/`);
    }
  }
}

function mergeCookieStringInto(target: Map<string, string>, raw: string): void {
  if (raw.length === 0) {
    return;
  }
  const parts = raw.split(';');
  for (let i = 0; i < parts.length; i++) {
    const p = parts[i].trim();
    const eq = p.indexOf('=');
    if (eq > 0) {
      target.set(p.substring(0, eq).trim(), p.substring(eq + 1).trim());
    }
  }
}

function buildCookieHeader(jar: Map<string, Map<string, string>>, url: string): string {
  const host = HttpUtil.extractHost(url);
  const merged: Map<string, string> = new Map<string, string>();
  mergeCookieStringInto(merged, HttpUtil.getCookie(url));
  if (host === 'sso.dlut.edu.cn') {
    mergeCookieStringInto(merged, HttpUtil.getCookie('https://sso.dlut.edu.cn/'));
    mergeCookieStringInto(merged, HttpUtil.getCookie('https://sso.dlut.edu.cn/cas/'));
    mergeCookieStringInto(merged, HttpUtil.getCookie('https://sso.dlut.edu.cn/cas/login'));
  } else if (host.endsWith('.dlut.edu.cn')) {
    mergeCookieStringInto(merged, HttpUtil.getCookie(`https://${host}/`));
  }
  const hostMap = jar.get(host);
  if (hostMap) {
    hostMap.forEach((v: string, k: string) => merged.set(k, v));
  }
  const pairs: string[] = [];
  merged.forEach((v: string, k: string) => pairs.push(`${k}=${v}`));
  return pairs.join('; ');
}

function extractClientRedirectUrl(html: string, baseUrl: string): string {
  if (html.length === 0 || html.length > 60000) {
    return '';
  }
  const metaMatch = html.match(/<meta[^>]*http-equiv=["']?refresh["']?[^>]*content=["'][^"']*url\s*=\s*([^"'\s>]+)/i);
  if (metaMatch && metaMatch[1]) {
    return HttpUtil.resolveUrl(baseUrl, metaMatch[1].replace(/&amp;/g, '&'));
  }
  const jsMatch = html.match(/(?:window\.|top\.|self\.)?location(?:\.href)?\s*=\s*["']([^"']+)["']/i)
    ?? html.match(/location\.replace\(\s*["']([^"']+)["']\s*\)/i);
  if (jsMatch && jsMatch[1] && !jsMatch[1].startsWith('#') && !jsMatch[1].startsWith('javascript:')) {
    return HttpUtil.resolveUrl(baseUrl, jsMatch[1].replace(/&amp;/g, '&'));
  }
  return '';
}

export class EcardPlatform {
  private static memSession: EcardSessionData | null = null;
  private static inflightSession: Promise<EcardSessionData | null> | null = null;

  static invalidateMemoryCache(): void {
    EcardPlatform.memSession = null;
  }

  static saveSessionFromWeb(
    openid: string,
    idserial: string,
    balance: string,
    statusText: string,
    expiryText: string,
    noticeTitle: string,
    holderName: string
  ): EcardSessionData {
    const s = new EcardSessionData();
    s.openid = openid.trim();
    s.idserial = idserial.trim() || (AuthManager.studentNumber() ?? '');
    s.balance = balance.trim();
    s.statusText = statusText.trim() || '正常';
    s.expiryText = expiryText.trim();
    s.noticeTitle = noticeTitle.trim();
    s.holderName = holderName.trim() || (AuthManager.displayName() ?? '');
    s.fetchedAt = Date.now();
    EcardPlatform.saveSession(s);
    return s;
  }

  static cachedSession(): EcardSessionData | null {
    if (EcardPlatform.memSession && EcardPlatform.memSession.openid.length > 0) {
      return EcardPlatform.memSession;
    }
    const openid = KvStore.getString(SESSION_STORE, KEY_OPENID, '');
    if (openid.length === 0) {
      return null;
    }
    const s = new EcardSessionData();
    s.openid = openid;
    s.idserial = KvStore.getString(SESSION_STORE, KEY_IDSERIAL, '');
    s.holderName = KvStore.getString(SESSION_STORE, KEY_HOLDER, '');
    s.balance = KvStore.getString(SESSION_STORE, KEY_BALANCE, '');
    s.statusText = KvStore.getString(SESSION_STORE, KEY_STATUS, '正常');
    s.expiryText = KvStore.getString(SESSION_STORE, KEY_EXPIRY, '');
    s.noticeTitle = KvStore.getString(SESSION_STORE, KEY_NOTICE, '');
    s.fetchedAt = KvStore.getNumber(SESSION_STORE, KEY_FETCHED_AT, 0);
    EcardPlatform.memSession = s;
    return s;
  }

  private static saveSession(s: EcardSessionData): void {
    EcardPlatform.memSession = s;
    KvStore.setString(SESSION_STORE, KEY_OPENID, s.openid);
    KvStore.setString(SESSION_STORE, KEY_IDSERIAL, s.idserial);
    KvStore.setString(SESSION_STORE, KEY_HOLDER, s.holderName);
    KvStore.setString(SESSION_STORE, KEY_BALANCE, s.balance);
    KvStore.setString(SESSION_STORE, KEY_STATUS, s.statusText);
    KvStore.setString(SESSION_STORE, KEY_EXPIRY, s.expiryText);
    KvStore.setString(SESSION_STORE, KEY_NOTICE, s.noticeTitle);
    KvStore.setNumber(SESSION_STORE, KEY_FETCHED_AT, s.fetchedAt);
    if (s.balance.length > 0) {
      CardRepository.cache(s.balance);
    }
  }

  static buildAppUrl(app: EcardAppItem, openid: string): string {
    const sep = app.path.indexOf('?') >= 0 ? '&' : '?';
    let url = `${ECARD_ORIGIN}${app.path}${sep}openid=${encodeURIComponent(openid)}&displayflag=1`;
    if (app.appId.length > 0) {
      url += `&id=${encodeURIComponent(app.appId)}`;
    }
    return url;
  }

  static buildAccountUrl(openid: string): string {
    return `${ECARD_ORIGIN}/myaccount/openMyAccount?openid=${encodeURIComponent(openid)}`;
  }

  static buildNoticeUrl(openid: string): string {
    return `${ECARD_ORIGIN}/notice/openMessageNoticeList?openid=${encodeURIComponent(openid)}`;
  }

  static buildRechargeUrl(openid: string): string {
    return `${ECARD_ORIGIN}/cardpay/openCardPayNew?openid=${encodeURIComponent(openid)}&displayflag=1&id=28`;
  }

  static async ensureSession(forceRefresh: boolean = false): Promise<EcardSessionData | null> {
    const cached = EcardPlatform.cachedSession();
    if (!forceRefresh && cached && cached.openid.length > 0 && Date.now() - cached.fetchedAt < 30 * 60 * 1000) {
      const cardCookie = HttpUtil.getCookie(`${ECARD_ORIGIN}/`);
      if (cardCookie.length > 0) {
        return cached;
      }
    }
    if (EcardPlatform.inflightSession !== null) {
      return await EcardPlatform.inflightSession;
    }
    const task = EcardPlatform.doEnsureSession(forceRefresh);
    EcardPlatform.inflightSession = task;
    try {
      return await task;
    } finally {
      if (EcardPlatform.inflightSession === task) {
        EcardPlatform.inflightSession = null;
      }
    }
  }

  private static async doEnsureSession(forceRefresh: boolean): Promise<EcardSessionData | null> {
    if (forceRefresh) {
      await SessionRefresher.ensureSkey().catch(() => {});
      await SessionRefresher.ensure(false).catch(() => {});
    }
    AuthManager.injectSession();

    const first = await EcardPlatform.followOAuthToHome();
    if (first) {
      return first;
    }
    // 尝试强制续期后再走一次 OAuth
    const renewed = await SessionRefresher.ensure(true).catch(() => false);
    if (renewed) {
      AuthManager.injectSession();
      const second = await EcardPlatform.followOAuthToHome();
      if (second) {
        return second;
      }
    }
    // 若已记住密码，自动静默重新获取全新票据再试一次
    if (AuthManager.hasSavedCredentials()) {
      const relogged = await SessionRefresher.silentRelogin(false).catch(() => false);
      if (relogged) {
        AuthManager.injectSession();
        return await EcardPlatform.followOAuthToHome();
      }
    }
    return null;
  }

  private static async followOAuthToHome(): Promise<EcardSessionData | null> {
    const jar: Map<string, Map<string, string>> = new Map<string, Map<string, string>>();
    let current = ModuleCatalog.ECARD_HOME;
    let lastCode = 0;
    let lastBody = '';
    for (let hop = 0; hop < 14; hop++) {
      const headers: Record<string, string> = {};
      headers['User-Agent'] = ECARD_UA;
      headers['Accept'] = 'text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8';
      headers['Accept-Language'] = 'zh-CN,zh;q=0.9';
      const cookie = buildCookieHeader(jar, current);
      if (cookie.length > 0) {
        headers['Cookie'] = cookie;
      }
      const resp = await HttpUtil.request({
        url: current,
        method: 'GET',
        headers: headers,
        connectTimeout: 15000,
        readTimeout: 20000,
        followRedirects: false
      });
      if (resp.setCookies.length > 0) {
        mergeCookiesFromSetCookie(jar, current, resp.setCookies);
      }
      lastCode = resp.code;
      lastBody = resp.body;
      if (resp.code >= 300 && resp.code < 400 && resp.location.length > 0) {
        current = HttpUtil.resolveUrl(current, resp.location);
        continue;
      }
      if (resp.code >= 200 && resp.code < 300) {
        const hasOpenid = extractHiddenInput(resp.body, 'openid').length > 0 || extractQueryParam(current, 'openid').length > 0;
        if (!hasOpenid) {
          const clientNext = extractClientRedirectUrl(resp.body, current);
          if (clientNext.length > 0 && clientNext !== current) {
            current = clientNext;
            continue;
          }
        }
      }
      break;
    }
    HttpUtil.flushCookies();

    if (lastCode < 200 || lastCode >= 300 || HttpUtil.extractHost(current) !== 'card.m.dlut.edu.cn') {
      Diagnostics.log(`玉兰卡会话获取失败: http=${lastCode} url=${Diagnostics.safeUrl(current)}`);
      return null;
    }
    const openid = extractHiddenInput(lastBody, 'openid') || extractQueryParam(current, 'openid');
    if (openid.length === 0) {
      Diagnostics.log(`玉兰卡首页未提取到 openid: url=${Diagnostics.safeUrl(current)}`);
      return null;
    }
    const s = new EcardSessionData();
    s.openid = openid;
    s.idserial = extractHiddenInput(lastBody, 'idserial') || (AuthManager.studentNumber() ?? '');
    s.fetchedAt = Date.now();

    const balEl = lastBody.match(/id=["']hidebalanceid["'][^>]*>([^<]+)</i);
    if (balEl && balEl[1]) {
      const m = balEl[1].replace(/,/g, '').match(/-?\d+(?:\.\d{1,2})?/);
      if (m) {
        s.balance = m[0];
      }
    }
    if (s.balance.length === 0) {
      const balTxt = lastBody.match(/余额\s*[：:]\s*[¥￥]?\s*([0-9,]+(?:\.[0-9]{1,2})?)/);
      if (balTxt && balTxt[1]) {
        s.balance = balTxt[1].replace(/,/g, '');
      }
    }
    const stMatch = lastBody.match(/账户状态\s*[：:]\s*([^\s<]+)/);
    if (stMatch && stMatch[1]) {
      s.statusText = stMatch[1].trim();
    }
    const expMatch = lastBody.match(/有效期\s*[：:]\s*([0-9-]{6,20})/);
    if (expMatch && expMatch[1]) {
      s.expiryText = expMatch[1].trim();
    }
    const noticeMatch = lastBody.match(/href=["'][^"']*openMessageNoticeList[^"']*["'][^>]*>([\s\S]*?)<\/a>/i);
    if (noticeMatch && noticeMatch[1]) {
      s.noticeTitle = stripTags(noticeMatch[1]);
    }
    s.holderName = AuthManager.displayName() ?? '';
    EcardPlatform.saveSession(s);
    return s;
  }

  /** 按 card.m.dlut.edu.cn/js/common/dkyw.js 加密协议发起 POST 请求并解密返回 JSON。 */
  static async dkywPost(path: string, openid: string, payload: Object): Promise<JsonRecord | null> {
    const cleanPath = path.startsWith('/') ? path : `/${path}`;
    const sep = cleanPath.indexOf('?') >= 0 ? '&' : '?';
    const url = `${ECARD_ORIGIN}${cleanPath}${sep}openid=${encodeURIComponent(openid)}&connect_redirect=1`;
    const bodyObj: Record<string, string> = {};
    bodyObj['datajson'] = encodeDkywDataJson(payload);

    const headers: Record<string, string> = {};
    headers['User-Agent'] = ECARD_UA;
    headers['Content-Type'] = 'application/json';
    headers['Accept'] = 'application/json, text/javascript, */*; q=0.01';
    headers['X-Requested-With'] = 'XMLHttpRequest';
    headers['Origin'] = ECARD_ORIGIN;
    headers['Referer'] = `${ECARD_ORIGIN}/home/openHomePage?openid=${encodeURIComponent(openid)}`;
    const cookie = HttpUtil.getCookie(`${ECARD_ORIGIN}/`);
    if (cookie.length > 0) {
      headers['Cookie'] = cookie;
    }

    const resp = await HttpUtil.request({
      url: url,
      method: 'POST',
      headers: headers,
      body: JSON.stringify(bodyObj),
      connectTimeout: 15000,
      readTimeout: 20000,
      followRedirects: false
    });
    if (resp.code < 200 || resp.code >= 300 || resp.body.length === 0) {
      return null;
    }
    const outer = JsonUtil.parseObj(resp.body);
    if (!outer) {
      return null;
    }
    const dj = JsonUtil.getStr(outer, 'datajson', '');
    if (dj.length > 16) {
      return decodeDkywDataJson(dj);
    }
    return outer;
  }

  /**
   * 原生获取玉兰卡网页版「虚拟卡」动态付款二维码（/virtualcard/openVirtualcard），
   * 不走网页跳转，直接返回纯净 PNG Base64 与 paycode（用于每 3 秒轮询消费结果）。
   */
  static async fetchVirtualCard(forceSession: boolean = false): Promise<EcardVirtualCardResult> {
    const out = new EcardVirtualCardResult();
    if (!AuthManager.isLoggedIn()) {
      if (AuthManager.hasSavedCredentials()) {
        await SessionRefresher.silentRelogin(false).catch(() => false);
      }
      if (!AuthManager.isLoggedIn()) {
        out.kind = 'need_login';
        out.message = '请先登录大工账号后再使用虚拟卡';
        return out;
      }
    }
    let session: EcardSessionData | null = null;
    if (!forceSession) {
      const cached = EcardPlatform.cachedSession();
      if (cached && cached.openid.length > 0 && HttpUtil.getCookie(`${ECARD_ORIGIN}/`).length > 0) {
        session = cached;
      }
    }
    if (!session) {
      session = await EcardPlatform.ensureSession(forceSession);
    }
    if (!session) {
      out.kind = 'error';
      out.needWebFallback = true;
      out.message = '正在自动恢复玉兰卡会话…';
      return out;
    }

    const qrJar: Map<string, Map<string, string>> = new Map<string, Map<string, string>>();
    for (let attempt = 0; attempt < 2; attempt++) {
      const url = `${ECARD_ORIGIN}/virtualcard/openVirtualcard?openid=${encodeURIComponent(session.openid)}&displayflag=1&id=19`;
      const headers: Record<string, string> = {};
      headers['User-Agent'] = ECARD_UA;
      headers['Accept'] = 'text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8';
      headers['Referer'] = `${ECARD_ORIGIN}/home/openHomePage?openid=${encodeURIComponent(session.openid)}`;
      const cookie = HttpUtil.getCookie(`${ECARD_ORIGIN}/`);
      if (cookie.length > 0) {
        headers['Cookie'] = cookie;
      }
      const resp = await HttpUtil.request({
        url: url,
        method: 'GET',
        headers: headers,
        connectTimeout: 15000,
        readTimeout: 20000,
        followRedirects: false
      });
      if (resp.setCookies.length > 0) {
        mergeCookiesFromSetCookie(qrJar, url, resp.setCookies);
        HttpUtil.flushCookies();
      }
      if (resp.code >= 200 && resp.code < 300) {
        const imgMatch = resp.body.match(/id=["']qrcode["'][^>]*src=["']data:image\/[^;]+;base64,([^"']+)["']/i)
          ?? resp.body.match(/src=["']data:image\/[^;]+;base64,([^"']+)["'][^>]*id=["']qrcode["']/i)
          ?? resp.body.match(/data:image\/png;base64,([A-Za-z0-9+/=%\r\n\s]+)/i);
        const paycode = extractHiddenInput(resp.body, 'code');
        const idserial = extractHiddenInput(resp.body, 'idserial') || session.idserial;
        if (imgMatch && imgMatch[1]) {
          session.fetchedAt = Date.now();
          if (idserial.length > 0) {
            session.idserial = idserial;
          }
          EcardPlatform.saveSession(session);
          const cleanB64 = imgMatch[1]
            .replace(/%0[aAdD]/g, '')
            .replace(/%2[bB]/g, '+')
            .replace(/%2[fF]/g, '/')
            .replace(/%3[dD]/g, '=')
            .replace(/\s+/g, '');
          out.kind = 'ok';
          out.imageBase64 = cleanB64;
          out.paycode = paycode;
          out.openid = session.openid;
          out.idserial = idserial;
          out.balance = session.balance || (CardRepository.cached()?.balance ?? '');
          return out;
        }
      }
      if (attempt === 0) {
        const refreshed = await EcardPlatform.ensureSession(true);
        if (!refreshed) {
          out.kind = 'error';
          out.needWebFallback = true;
          out.message = '正在自动恢复玉兰卡会话…';
          return out;
        }
        session = refreshed;
      }
    }

    out.kind = 'error';
    out.needWebFallback = true;
    out.message = '虚拟卡二维码获取失败，请检查网络后重试';
    return out;
  }

  /** 检查用户是否关闭了「允许刷码消费」开关（与 qrcode.js queryLastQrcodeFlag 一致）。 */
  static async isQrConsumeEnabled(openid: string, idserial: string): Promise<boolean> {
    try {
      const payload: Record<string, string> = {};
      payload['idserial'] = idserial;
      payload['openid'] = openid;
      const res = await EcardPlatform.dkywPost('/myaccount/querywechatUserLastInfo', openid, payload);
      if (!res || !JsonUtil.getBool(res, 'success', false)) {
        return true;
      }
      const rd = JsonUtil.getObj(res, 'resultData');
      const raw = JsonUtil.getStr(rd, 'messagelastbind', '');
      if (raw.length === 0) {
        return true;
      }
      const parsed = JsonUtil.parseObj(raw);
      return JsonUtil.getStr(parsed, 'qrcodeflag', '1') !== '0';
    } catch (_e) {
      return true;
    }
  }

  /** 每 3 秒轮询虚拟卡付款码状态（/virtualcard/queryOrderStatus）。 */
  static async pollVirtualCardOrder(paycode: string, openid: string): Promise<EcardOrderStatusResult> {
    const out = new EcardOrderStatusResult();
    if (paycode.length === 0 || openid.length === 0) {
      return out;
    }
    const payload: Record<string, string> = {};
    payload['paycode'] = paycode;
    payload['openid'] = openid;
    const res = await EcardPlatform.dkywPost('/virtualcard/queryOrderStatus', openid, payload);
    if (!res || !JsonUtil.getBool(res, 'success', false)) {
      return out;
    }
    const data = JsonUtil.getObj(res, 'resultData');
    if (!data) {
      return out;
    }
    const usertypeflag = JsonUtil.getStr(data, 'usertypeflag', '');
    const status = JsonUtil.getStr(data, 'status', '');
    if (usertypeflag === '2') {
      if (status === '2') {
        out.kind = 'paid';
        out.message = '二维码已使用';
      }
      return out;
    }
    if (status === '1') {
      out.kind = 'paid';
      out.journo = JsonUtil.getStr(data, 'journo', '');
      out.paytime = JsonUtil.getStr(data, 'paytime', '');
      out.amountYuan = formatFenToYuan(JsonUtil.getStr(data, 'txamt', '0'));
      out.authcode = JsonUtil.getStr(data, 'authcode', '');
      out.message = '支付成功';
    } else if (status === '3') {
      out.kind = 'expired';
      out.message = '付款码已过期，正在自动刷新';
    } else if (status === '2' || status === '4' || status === '6' || status === '7') {
      out.kind = 'failed';
      out.message = JsonUtil.getStr(data, 'message', status === '6' ? '余额不足' : '付款码支付失败');
    }
    return out;
  }

  /**
   * 玉兰卡原生微信充值（方案 A）：
   * 直接调用 /wxpay/transferFromWx2Card 拿 mweb_url，再带 Referer 请求 mweb_url 提取 weixin://wap/pay 一步拉起微信支付。
   */
  static async requestWeChatRecharge(txamt: string): Promise<EcardRechargeResult> {
    const out = new EcardRechargeResult();
    const session = await EcardPlatform.ensureSession(false);
    if (!session) {
      out.message = '玉兰卡会话未就绪，请先登录或刷新';
      return out;
    }
    out.fallbackPageUrl = EcardPlatform.buildRechargeUrl(session.openid);

    const amtNum = Number(txamt);
    if (Number.isNaN(amtNum) || amtNum <= 0 || amtNum > 1000) {
      out.message = '充值金额需在 0.01 ~ 1000 元之间';
      return out;
    }
    const normalizedAmt = amtNum % 1 === 0 ? `${Math.trunc(amtNum)}` : amtNum.toFixed(2);

    const payload: Record<string, Object> = {};
    payload['txamt'] = normalizedAmt;
    payload['payWay'] = '1';
    payload['openid'] = session.openid;
    payload['idserial'] = session.idserial;
    payload['tradetype'] = 'WAP';
    payload['type'] = 0;

    let res = await EcardPlatform.dkywPost('/wxpay/transferFromWx2Card', session.openid, payload);
    if (!res) {
      const refreshed = await EcardPlatform.ensureSession(true);
      if (refreshed) {
        out.fallbackPageUrl = EcardPlatform.buildRechargeUrl(refreshed.openid);
        payload['openid'] = refreshed.openid;
        payload['idserial'] = refreshed.idserial;
        res = await EcardPlatform.dkywPost('/wxpay/transferFromWx2Card', refreshed.openid, payload);
      }
    }
    if (!res) {
      out.message = '无法连接微信支付下单接口，将打开官方充值页';
      return out;
    }
    if (!JsonUtil.getBool(res, 'success', false)) {
      out.message = JsonUtil.getStr(res, 'message', '微信下单失败');
      return out;
    }
    const rd = JsonUtil.getObj(res, 'resultData');
    const mwebUrl = JsonUtil.getStr(rd, 'mweb_url', '').trim();
    if (mwebUrl.length === 0) {
      out.message = '未获取到微信支付链接';
      return out;
    }
    out.ok = true;
    out.mwebUrl = mwebUrl;
    out.partnerjourno = JsonUtil.getStr(rd, 'partnerjourno', '');
    out.returnurl = JsonUtil.getStr(rd, 'returnurl', '');

    // 尝试直接带 Referer 请求 wx.tenpay.com 中转页，提取 weixin://wap/pay 一步拉起微信，彻底省去二次跳转
    try {
      const headers: Record<string, string> = {};
      headers['User-Agent'] = ECARD_UA;
      headers['Referer'] = `${ECARD_ORIGIN}/`;
      headers['Accept'] = 'text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8';
      const wxResp = await HttpUtil.request({
        url: mwebUrl,
        method: 'GET',
        headers: headers,
        connectTimeout: 12000,
        readTimeout: 15000,
        followRedirects: false
      });
      if (wxResp.location && wxResp.location.toLowerCase().startsWith('weixin://')) {
        out.weixinUrl = wxResp.location;
        return out;
      }
      const m = wxResp.body.match(/weixin:\/\/wap\/pay[^"'<>\s\\]+/i);
      if (m && m[0]) {
        out.weixinUrl = m[0].replace(/\\u0026/g, '&').replace(/&amp;/g, '&');
        return out;
      }
    } catch (e) {
      Diagnostics.log(`提取 weixin:// 直链失败，将走 mweb_url 跳转: ${String(e)}`);
    }
    return out;
  }

  /**
   * 玉兰卡原生支付宝 / 云闪付 / 建行支付下单，返回可直接在支付 Web 容器提交的 HTML 表单。
   * payMethod: 'alipay' (payWay=4) | 'unionpay' (payWay='05') | 'ccb' (payWay=2)
   */
  static async requestOtherRecharge(
    txamt: string,
    payMethod: 'alipay' | 'unionpay' | 'ccb'
  ): Promise<EcardRechargeResult> {
    const out = new EcardRechargeResult();
    const session = await EcardPlatform.ensureSession(false);
    if (!session) {
      out.message = '玉兰卡会话未就绪，请先登录或刷新';
      return out;
    }
    out.fallbackPageUrl = EcardPlatform.buildRechargeUrl(session.openid);

    const amtNum = Number(txamt);
    if (Number.isNaN(amtNum) || amtNum <= 0 || amtNum > 1000) {
      out.message = '充值金额需在 0.01 ~ 1000 元之间';
      return out;
    }
    const normalizedAmt = amtNum % 1 === 0 ? `${Math.trunc(amtNum)}` : amtNum.toFixed(2);

    if (payMethod === 'ccb') {
      const now = new Date();
      const mins = now.getHours() * 60 + now.getMinutes();
      // 与 cardrechargeNew.js 一致：建行开放时间 01:00 - 22:50
      if (mins < 60 || mins > 22 * 60 + 50) {
        out.message = '建行支付开放时间为每日 01:00 - 22:50';
        return out;
      }
      const esc = (s: string): string => s.replace(/&/g, '&amp;').replace(/"/g, '&quot;').replace(/</g, '&lt;');
      out.ok = true;
      out.htmlPost =
        `<!DOCTYPE html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"></head>` +
        `<body><form id="ccbForm" method="post" action="${ECARD_ORIGIN}/ccbpay/transferFromCcb2Card">` +
        `<input type="hidden" name="txamt" value="${esc(normalizedAmt)}"/>` +
        `<input type="hidden" name="payWay" value="2"/>` +
        `<input type="hidden" name="openid" value="${esc(session.openid)}"/>` +
        `<input type="hidden" name="idserial" value="${esc(session.idserial)}"/>` +
        `</form><script>document.getElementById('ccbForm').submit();</script></body></html>`;
      return out;
    }

    const endpoint = payMethod === 'alipay' ? '/alipay/transferFromAlipay2Card' : '/alipay/transferFromUnionPayCard';
    const payWayVal = payMethod === 'alipay' ? '4' : '05';
    const payload: Record<string, Object> = {};
    payload['txamt'] = normalizedAmt;
    payload['idserial'] = session.idserial;
    payload['payWay'] = payWayVal;
    payload['openid'] = session.openid;

    let res = await EcardPlatform.dkywPost(endpoint, session.openid, payload);
    if (!res) {
      const refreshed = await EcardPlatform.ensureSession(true);
      if (refreshed) {
        out.fallbackPageUrl = EcardPlatform.buildRechargeUrl(refreshed.openid);
        payload['openid'] = refreshed.openid;
        payload['idserial'] = refreshed.idserial;
        res = await EcardPlatform.dkywPost(endpoint, refreshed.openid, payload);
      }
    }
    if (!res) {
      out.message = '无法连接支付下单接口，请稍后重试';
      return out;
    }
    if (!JsonUtil.getBool(res, 'success', false)) {
      out.message = JsonUtil.getStr(res, 'message', '支付下单失败');
      return out;
    }
    const rd = JsonUtil.getObj(res, 'resultData');
    const htmlPost = JsonUtil.getStr(rd, 'htmlpost', '').trim();
    if (htmlPost.length === 0) {
      out.message = '未获取到支付跳转表单';
      return out;
    }
    out.ok = true;
    out.htmlPost =
      `<!DOCTYPE html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"></head>` +
      `<body style="margin:0;padding:24px;font-family:sans-serif;text-align:center;color:#555">` +
      `<p>正在跳转到支付收银台…</p>${htmlPost}</body></html>`;
    out.partnerjourno = JsonUtil.getStr(rd, 'partnerjourno', '');
    out.returnurl = JsonUtil.getStr(rd, 'returnurl', '');
    return out;
  }

  /** 原生扫一扫消费（对应 index.js scanQRCodeConsume）。 */
  static async scanConsume(qrcode: string): Promise<EcardScanResult> {
    const out = new EcardScanResult();
    const session = await EcardPlatform.ensureSession(false);
    if (!session) {
      out.message = '玉兰卡会话未就绪，请先刷新';
      return out;
    }
    if (qrcode.indexOf('http') >= 0 && qrcode.indexOf('qrcode') >= 0) {
      const sep = qrcode.indexOf('?') >= 0 ? '&' : '?';
      out.ok = true;
      out.redirectUrl = `${qrcode}${sep}openid=${encodeURIComponent(session.openid)}`;
      return out;
    }
    const payload: Record<string, Object> = {};
    payload['openid'] = session.openid;
    payload['qrcode'] = qrcode;
    payload['paytime'] = Date.now();
    const res = await EcardPlatform.dkywPost('/scan/scanningConsume', session.openid, payload);
    if (!res) {
      out.message = '扫码请求失败，请稍后重试';
      return out;
    }
    const ok = JsonUtil.getBool(res, 'success', false);
    const rd = JsonUtil.getObj(res, 'resultData');
    if (ok && rd) {
      out.ok = true;
      const type = JsonUtil.getStr(rd, 'type', '');
      if (type === 'bindTray') {
        out.title = JsonUtil.getStr(rd, 'title', '绑盘成功');
        out.message = JsonUtil.getStr(rd, 'message', '操作已完成');
      } else if (type === 'opendevice') {
        out.title = '扫码开水成功';
        out.message = '设备已开启';
      } else {
        const amt = JsonUtil.getStr(rd, 'txamt', '');
        out.title = '扫码成功';
        out.message = amt.length > 0 ? `消费金额：¥${amt}` : JsonUtil.getStr(res, 'message', '消费完成');
      }
    } else {
      out.ok = false;
      out.message = JsonUtil.getStr(res, 'message', '扫码消费失败');
    }
    return out;
  }
}
