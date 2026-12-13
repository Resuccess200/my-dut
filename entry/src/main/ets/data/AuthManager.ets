import { KvStore } from '../utils/KvStore';
import { HttpUtil } from '../utils/HttpUtil';
import { JsonUtil } from '../utils/JsonUtil';
import { CryptoUtil } from '../utils/CryptoUtil';
import { formatAgeMinutes } from './Diagnostics';

export const KEY_STORAGE_LOGGED_IN = 'idut_logged_in';
export const KEY_STORAGE_REFRESH = 'idut_refresh_key';

const PREFS = 'idut_auth';
const CRED_PREFS = 'idut_cred';
const KEY_CRED_STUDENT = 'saved_student';
const KEY_CRED_PWD_ENC = 'saved_pwd_enc';
const KEY_CRED_REMEMBER = 'remember_pwd';
const KEY_LOGGED = 'logged_in';
const KEY_SKEY = 'skey';
const KEY_NAME = 'display_name';
const KEY_STUDENT = 'student_number';
const KEY_TGT = 'tgt_json';
const KEY_TGT_AT = 'tgt_saved_at';
const KEY_PWORD = 'pword';
const KEY_VERIFY = 'verify';
const KEY_IDENTITY = 'identity';
const KEY_USER_ID = 'user_id';
const KEY_SKEY_AT = 'skey_saved_at';
const KEY_SKEY_EXPIRES = 'skey_expires_hours';
const KEY_SKEY_STATUS = 'skey_refresh_status';

const CAS_PROBE_URLS: string[] = [
  'https://sso.dlut.edu.cn/cas/login',
  'https://sso.dlut.edu.cn/cas/',
  'https://sso.dlut.edu.cn/',
  'https://portal.dlut.edu.cn/tp/',
  'https://ehall.dlut.edu.cn/',
  'http://jxgl.dlut.edu.cn/student/'
];

const WHISTLE_HOSTS: string[] = [
  'service.m.dlut.edu.cn',
  'apps-xiaoyuan.m.dlut.edu.cn',
  'api.m.dlut.edu.cn',
  'card.m.dlut.edu.cn',
  'lightapp.m.dlut.edu.cn',
  'portal.dlut.edu.cn',
  'ehall.dlut.edu.cn',
  'jxgl.dlut.edu.cn',
  'ecard.dlut.edu.cn',
  'lib.dlut.edu.cn'
];

export interface WhistleSessionPayload {
  skey: string;
  name: string | null;
  studentNumber: string | null;
  tgtJson: string | null;
  verify: string | null;
  identity: string | null;
  userId: string | null;
  pword: string | null;
  skeyExpiresHours: number | null;
}

export class LoginBus {
  static refresh(): void {
    AppStorage.setOrCreate<boolean>(KEY_STORAGE_LOGGED_IN, AuthManager.isLoggedIn());
  }

  static bumpRefreshKey(): void {
    const cur = AppStorage.get<number>(KEY_STORAGE_REFRESH) ?? 0;
    AppStorage.setOrCreate<number>(KEY_STORAGE_REFRESH, cur + 1);
  }
}

export class AuthManager {
  static isLoggedIn(): boolean {
    if (KvStore.getBool(PREFS, KEY_LOGGED, false)) {
      return true;
    }
    if (KvStore.getString(PREFS, KEY_SKEY, '').length > 0) {
      return true;
    }
    return AuthManager.hasCasCookie();
  }

  static hasCasCookie(): boolean {
    const re = /(^|;)\s*(CASTGC|TGC)=/;
    for (let i = 0; i < CAS_PROBE_URLS.length; i++) {
      const cookie = HttpUtil.getCookie(CAS_PROBE_URLS[i]);
      if (cookie.length > 0 && re.test(cookie)) {
        return true;
      }
    }
    return false;
  }

  static hasWhistleKey(): boolean {
    return HttpUtil.getCookie('https://service.m.dlut.edu.cn/').indexOf('whistlekey=') >= 0;
  }

  static markLoggedIn(): void {
    KvStore.setBool(PREFS, KEY_LOGGED, true);
    LoginBus.refresh();
  }

  static skey(): string | null {
    return KvStore.getOptString(PREFS, KEY_SKEY);
  }

  static skeySavedAt(): number {
    return KvStore.getNumber(PREFS, KEY_SKEY_AT, 0);
  }

  static skeyExpiresHours(): number {
    const raw = KvStore.getString(PREFS, KEY_SKEY_EXPIRES, '');
    const parsed = parseInt(raw, 10);
    return !Number.isNaN(parsed) && parsed > 0 ? parsed : 7;
  }

  static skeyRefreshStatus(): string {
    return KvStore.getOptString(PREFS, KEY_SKEY_STATUS) ?? '尚未续期过';
  }

  static skeyRefreshDue(): boolean {
    if (!AuthManager.skey()) {
      return false;
    }
    const savedAt = AuthManager.skeySavedAt();
    if (savedAt <= 0) {
      return true;
    }
    const halfLife = AuthManager.skeyExpiresHours() * 3600000 / 2;
    return Date.now() - savedAt >= halfLife;
  }

  static updateSkey(skey: string, expiresHours: number | null): void {
    KvStore.setString(PREFS, KEY_SKEY, skey);
    KvStore.setNumber(PREFS, KEY_SKEY_AT, Date.now());
    if (expiresHours !== null && expiresHours > 0) {
      KvStore.setString(PREFS, KEY_SKEY_EXPIRES, `${expiresHours}`);
    }
    AuthManager.injectSession();
  }

  static markSkeyStatus(status: string): void {
    KvStore.setString(PREFS, KEY_SKEY_STATUS, status);
  }

  static displayName(): string | null {
    return KvStore.getOptString(PREFS, KEY_NAME);
  }

  static studentNumber(): string | null {
    return KvStore.getOptString(PREFS, KEY_STUDENT);
  }

  static verify(): string | null {
    return KvStore.getOptString(PREFS, KEY_VERIFY);
  }

  static tgtJson(): string | null {
    return KvStore.getOptString(PREFS, KEY_TGT);
  }

  static pword(): string | null {
    return KvStore.getOptString(PREFS, KEY_PWORD);
  }

  static tgtSavedAt(): number {
    return KvStore.getNumber(PREFS, KEY_TGT_AT, 0);
  }

  static identity(): string | null {
    return KvStore.getOptString(PREFS, KEY_IDENTITY);
  }

  static userId(): string | null {
    return KvStore.getOptString(PREFS, KEY_USER_ID);
  }

  static saveWhistleSession(payload: WhistleSessionPayload): void {
    KvStore.setString(PREFS, KEY_SKEY, payload.skey);
    KvStore.setNumber(PREFS, KEY_SKEY_AT, Date.now());
    const exp = payload.skeyExpiresHours !== null && payload.skeyExpiresHours > 0 ? payload.skeyExpiresHours : 7;
    KvStore.setString(PREFS, KEY_SKEY_EXPIRES, `${exp}`);
    KvStore.setString(PREFS, KEY_SKEY_STATUS, '登录时下发');
    KvStore.setString(PREFS, KEY_NAME, payload.name);
    KvStore.setString(PREFS, KEY_STUDENT, payload.studentNumber);
    KvStore.setString(PREFS, KEY_TGT, payload.tgtJson);
    KvStore.setString(PREFS, KEY_PWORD, payload.pword);
    KvStore.setNumber(PREFS, KEY_TGT_AT, payload.tgtJson ? Date.now() : 0);
    KvStore.setString(PREFS, KEY_VERIFY, payload.verify);
    KvStore.setString(PREFS, KEY_IDENTITY, payload.identity);
    KvStore.setString(PREFS, KEY_USER_ID, payload.userId);
    KvStore.setBool(PREFS, KEY_LOGGED, true);
    KvStore.clear('ecard_session_cache');
    AuthManager.injectSession();
    LoginBus.refresh();
  }

  private static credAesKeyBytes(): Uint8Array {
    const seed = `mydut_cred_k1:${KvStore.getDeviceId()}`;
    return CryptoUtil.utf8ToBytes(CryptoUtil.md5Hex(seed).substring(0, 16));
  }

  private static credAesIvBytes(): Uint8Array {
    const seed = `mydut_cred_iv1:${KvStore.getDeviceId()}`;
    return CryptoUtil.utf8ToBytes(CryptoUtil.md5Hex(seed).substring(16, 32));
  }

  static isRememberPassword(): boolean {
    return KvStore.getBool(CRED_PREFS, KEY_CRED_REMEMBER, true);
  }

  static setRememberPassword(enabled: boolean): void {
    KvStore.setBool(CRED_PREFS, KEY_CRED_REMEMBER, enabled);
    if (!enabled) {
      KvStore.remove(CRED_PREFS, KEY_CRED_PWD_ENC);
    }
  }

  static saveCredentials(studentNumber: string, password: string, remember: boolean): void {
    const stu = studentNumber.trim();
    if (stu.length > 0) {
      KvStore.setString(CRED_PREFS, KEY_CRED_STUDENT, stu);
    }
    KvStore.setBool(CRED_PREFS, KEY_CRED_REMEMBER, remember);
    if (!remember || password.length === 0) {
      KvStore.remove(CRED_PREFS, KEY_CRED_PWD_ENC);
      return;
    }
    try {
      const cipher = CryptoUtil.aesEncrypt(
        AuthManager.credAesKeyBytes(),
        CryptoUtil.utf8ToBytes(password),
        'CBC',
        AuthManager.credAesIvBytes()
      );
      KvStore.setString(CRED_PREFS, KEY_CRED_PWD_ENC, CryptoUtil.base64Encode(cipher));
    } catch (_e) {
      // ignore encryption error
    }
  }

  static savedStudentNumber(): string {
    const current = AuthManager.studentNumber();
    if (current && current.trim().length > 0) {
      return current.trim();
    }
    return KvStore.getString(CRED_PREFS, KEY_CRED_STUDENT, '').trim();
  }

  static savedPassword(): string {
    if (!AuthManager.isRememberPassword()) {
      return '';
    }
    const enc = KvStore.getString(CRED_PREFS, KEY_CRED_PWD_ENC, '');
    if (enc.length === 0) {
      return '';
    }
    try {
      const plain = CryptoUtil.aesDecrypt(
        AuthManager.credAesKeyBytes(),
        CryptoUtil.base64Decode(enc),
        'CBC',
        AuthManager.credAesIvBytes()
      );
      return CryptoUtil.bytesToUtf8(plain);
    } catch (_e) {
      return '';
    }
  }

  static hasSavedCredentials(): boolean {
    return AuthManager.savedStudentNumber().length > 0 && AuthManager.savedPassword().length > 0;
  }

  static injectSession(): void {
    const key = AuthManager.skey();
    if (key && key.trim().length > 0) {
      HttpUtil.setCookie('https://dlut.edu.cn/', `whistlekey=${key}; Domain=.dlut.edu.cn; Path=/; Max-Age=1209600`);
      for (let i = 0; i < WHISTLE_HOSTS.length; i++) {
        HttpUtil.setCookie(`https://${WHISTLE_HOSTS[i]}/`, `whistlekey=${key}; Max-Age=1209600`);
      }
    }

    const tgt = AuthManager.tgtJson();
    if (tgt && tgt.length > 0) {
      const array = JsonUtil.parseArr(tgt);
      if (array) {
        for (let i = 0; i < array.length; i++) {
          const item = JsonUtil.asObj(array[i]);
          if (!item) {
            continue;
          }
          const name = JsonUtil.getStr(item, 'name', '').trim();
          const value = JsonUtil.getStr(item, 'value', '').trim();
          if (name.length === 0 || value.length === 0) {
            continue;
          }
          let domain = JsonUtil.getStr(item, 'domain', '').trim();
          if (domain.length === 0) {
            domain = '.dlut.edu.cn';
          }
          const host = domain.startsWith('.') ? domain.substring(1) : domain;
          const cookieHost = host === 'dlut.edu.cn' ? 'sso.dlut.edu.cn' : host;
          AuthManager.clearTgtCookie(name, cookieHost, domain);
          let maxAge = 7200;
          const expNum = JsonUtil.getOptNum(item, 'expires');
          if (expNum !== null && expNum > 0) {
            maxAge = Math.floor(expNum / 2);
          }
          const domainAttr = domain.startsWith('.') ? `; Domain=${domain}` : '';
          HttpUtil.setCookie(`https://${cookieHost}/`, `${name}=${value}${domainAttr}; Path=/; Max-Age=${maxAge}`);
        }
      }
    }
    HttpUtil.flushCookies();
  }

  private static clearTgtCookie(name: string, host: string, domain: string): void {
    const rawDomains: string[] = ['', 'Domain=.dlut.edu.cn', 'Domain=dlut.edu.cn', `Domain=${domain}`];
    const domains: string[] = [];
    for (let i = 0; i < rawDomains.length; i++) {
      if (domains.indexOf(rawDomains[i]) < 0) {
        domains.push(rawDomains[i]);
      }
    }
    const paths: string[] = ['/', '/cas', '/cas/'];
    for (let i = 0; i < domains.length; i++) {
      const attr = domains[i].length > 0 ? `; ${domains[i]}` : '';
      for (let j = 0; j < paths.length; j++) {
        HttpUtil.setCookie(`https://${host}/`, `${name}=${attr}; Path=${paths[j]}; Max-Age=0`);
      }
    }
    for (let i = 0; i < WHISTLE_HOSTS.length; i++) {
      const other = WHISTLE_HOSTS[i];
      if (other === host) {
        continue;
      }
      HttpUtil.setCookie(`https://${other}/`, `${name}=; Path=/; Max-Age=0`);
      HttpUtil.setCookie(`https://${other}/`, `${name}=; Domain=.dlut.edu.cn; Path=/; Max-Age=0`);
    }
  }

  static casRefreshDue(): boolean {
    const savedAt = AuthManager.tgtSavedAt();
    if (savedAt <= 0) {
      return true;
    }
    if (!AuthManager.hasCasCookie()) {
      return true;
    }
    let expires = 28800;
    const raw = AuthManager.tgtJson();
    if (raw) {
      const arr = JsonUtil.parseArr(raw);
      if (arr && arr.length > 0) {
        const first = JsonUtil.asObj(arr[0]);
        const val = JsonUtil.getOptNum(first, 'expires');
        if (val !== null && val > 0) {
          expires = val;
        }
      }
    }
    const ageSeconds = (Date.now() - savedAt) / 1000;
    return ageSeconds > expires / 2;
  }

  static updateCasSession(tgtJson: string, pword: string | null): void {
    KvStore.setString(PREFS, KEY_TGT, tgtJson);
    KvStore.setNumber(PREFS, KEY_TGT_AT, Date.now());
    if (pword && pword.trim().length > 0) {
      KvStore.setString(PREFS, KEY_PWORD, pword);
    }
    AuthManager.injectSession();
  }

  static diagLines(): string[] {
    const hasSkey = AuthManager.skey() !== null;
    return [
      `登录方式：${hasSkey ? '账号登录' : '网页登录'}`,
      `skey：${hasSkey ? '有' : '无'}，${formatAgeMinutes(AuthManager.skeySavedAt())}拿到，有效期${AuthManager.skeyExpiresHours()}h`,
      `skey续期：${AuthManager.skeyRefreshStatus()}`,
      `verify：${AuthManager.verify() !== null ? '有' : '无'}`,
      `tgtinfo：${AuthManager.tgtJson() !== null ? '有' : '无'}，${formatAgeMinutes(AuthManager.tgtSavedAt())}拿到`,
      `pword：${AuthManager.pword() !== null ? '有' : '无'}`
    ];
  }

  static clear(): void {
    KvStore.clear(PREFS);
    KvStore.clear('ecard_session_cache');
    HttpUtil.clearAllCookies();
    LoginBus.refresh();
    LoginBus.bumpRefreshKey();
  }
}
