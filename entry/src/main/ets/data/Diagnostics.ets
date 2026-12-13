import { bundleManager } from '@kit.AbilityKit';
import { deviceInfo, pasteboard } from '@kit.BasicServicesKit';
import { KvStore } from '../utils/KvStore';
import { HttpUtil } from '../utils/HttpUtil';
import { KEY_STORAGE_DEBUG } from './AppSettings';

const PREFS = 'idut_diag';
const KEY_ENABLED = 'debug_mode';
const KEY_EVENTS = 'events';
const KEY_LAST_ENTRY = 'last_entry';
const MAX_EVENTS = 30;

export const APP_VERSION_NAME = '1.9.1';
export const APP_VERSION_CODE = 1000901;

let cachedVersionName: string = '';
let cachedVersionCode: number = 0;

export function getAppVersionName(): string {
  if (cachedVersionName.length > 0) {
    return cachedVersionName;
  }
  try {
    const info = bundleManager.getBundleInfoForSelfSync(bundleManager.BundleFlag.GET_BUNDLE_INFO_DEFAULT);
    if (info && info.versionName && info.versionName.trim().length > 0) {
      cachedVersionName = info.versionName.trim();
      cachedVersionCode = info.versionCode || APP_VERSION_CODE;
      return cachedVersionName;
    }
  } catch (_e) {
    // fallback to compile-time constant
  }
  return APP_VERSION_NAME;
}

export function getAppVersionCode(): number {
  if (cachedVersionCode > 0) {
    return cachedVersionCode;
  }
  getAppVersionName();
  return cachedVersionCode > 0 ? cachedVersionCode : APP_VERSION_CODE;
}

function pad2(n: number): string {
  return n < 10 ? `0${n}` : `${n}`;
}

function formatDiagTime(now: number = Date.now()): string {
  const d = new Date(now);
  return `${pad2(d.getMonth() + 1)}-${pad2(d.getDate())} ${pad2(d.getHours())}:${pad2(d.getMinutes())}:${pad2(d.getSeconds())}`;
}

export function formatAgeMinutes(savedAt: number): string {
  if (savedAt <= 0) {
    return '无记录';
  }
  return `${Math.floor((Date.now() - savedAt) / 60000)}分钟前`;
}

export class Diagnostics {
  static syncToStorage(): void {
    AppStorage.setOrCreate<boolean>(KEY_STORAGE_DEBUG, Diagnostics.enabled());
  }

  static enabled(): boolean {
    return KvStore.getBool(PREFS, KEY_ENABLED, false);
  }

  static setEnabled(enabled: boolean): void {
    KvStore.setBool(PREFS, KEY_ENABLED, enabled);
    AppStorage.setOrCreate<boolean>(KEY_STORAGE_DEBUG, enabled);
  }

  static log(message: string): void {
    const raw = KvStore.getString(PREFS, KEY_EVENTS, '');
    const lines = raw.length > 0 ? raw.split('\n').filter((l: string) => l.trim().length > 0) : [];
    lines.push(`${formatDiagTime()}  ${message}`);
    const trimmed = lines.length > MAX_EVENTS ? lines.slice(lines.length - MAX_EVENTS) : lines;
    KvStore.setString(PREFS, KEY_EVENTS, trimmed.join('\n'));
  }

  static recordEntry(name: string, type: string, url: string, openWith: string | null): void {
    const host = HttpUtil.extractHost(url);
    const hasToken = url.indexOf('verify=') >= 0 || url.indexOf('token=') >= 0;
    const typeLabel = type.trim().length > 0 ? type : '无';
    const info = `「${name}」type=${typeLabel} 域名=${host} open_with=${openWith ?? '无'} 带verify=${hasToken}`;
    KvStore.setString(PREFS, KEY_LAST_ENTRY, `${formatDiagTime()}  ${info}`);
  }

  static lastEntry(): string | null {
    return KvStore.getOptString(PREFS, KEY_LAST_ENTRY);
  }

  /** URL 脱敏：只保留协议、主机、路径与参数名。 */
  static safeUrl(rawUrl: string | null | undefined): string {
    if (!rawUrl || rawUrl.trim().length === 0) {
      return '无';
    }
    try {
      const hashParts = rawUrl.split('#');
      const noHash = hashParts[0];
      const qIdx = noHash.indexOf('?');
      const base = qIdx >= 0 ? noHash.substring(0, qIdx) : noHash;
      const query = qIdx >= 0 ? noHash.substring(qIdx + 1) : '';
      let out = base;
      if (query.length > 0) {
        const names: string[] = [];
        const pairs = query.split('&');
        for (let i = 0; i < pairs.length; i++) {
          const k = pairs[i].split('=')[0].trim();
          if (k.length > 0 && names.indexOf(k) < 0) {
            names.push(k);
          }
        }
        names.sort();
        if (names.length > 0) {
          out += `?${names.join('&')}`;
        }
      }
      if (hashParts.length > 1) {
        const frag = hashParts[1].split('?')[0];
        if (frag.length > 0) {
          out += `#${frag}`;
        }
      }
      return out;
    } catch (_e) {
      return '无法解析';
    }
  }

  static cookieNames(url: string): string {
    const cookie = HttpUtil.getCookie(url);
    if (cookie.trim().length === 0) {
      return '无';
    }
    const parts = cookie.split(';');
    const names: string[] = [];
    for (let i = 0; i < parts.length; i++) {
      const name = parts[i].trim().split('=')[0];
      if (name.length > 0) {
        names.push(name);
      }
    }
    return names.length > 0 ? names.join(', ') : '无';
  }

  static buildSnapshot(pageName: string, extraBlock: string, authLines: string[]): string {
    const lines: string[] = [];
    lines.push(`My大工 HarmonyOS ${getAppVersionName()} (${getAppVersionCode()})`);
    lines.push(`系统 ${deviceInfo.osFullName} / ${deviceInfo.marketName}`);
    lines.push(`时间 ${formatDiagTime()}`);
    lines.push(`页面 ${pageName}`);
    lines.push('');
    for (let i = 0; i < authLines.length; i++) {
      lines.push(authLines[i]);
    }
    lines.push(`CAS Cookie：${Diagnostics.cookieNames('https://sso.dlut.edu.cn/cas/login')}`);
    lines.push(`service.m Cookie：${Diagnostics.cookieNames('https://service.m.dlut.edu.cn/')}`);
    lines.push(`pjrz Cookie：${Diagnostics.cookieNames('http://pjrz.dlut.edu.cn/')}`);
    lines.push(`webvpn Cookie：${Diagnostics.cookieNames('https://webvpn.dlut.edu.cn/')}`);
    if (extraBlock.trim().length > 0) {
      lines.push('');
      lines.push('--- 当前页面 ---');
      lines.push(extraBlock.trim());
    }
    const events = KvStore.getString(PREFS, KEY_EVENTS, '');
    if (events.trim().length > 0) {
      lines.push('');
      lines.push('--- 最近事件 ---');
      lines.push(events);
    }
    return lines.join('\n');
  }

  static copyText(text: string): boolean {
    try {
      const data = pasteboard.createData(pasteboard.MIMETYPE_TEXT_PLAIN, text);
      pasteboard.getSystemPasteboard().setDataSync(data);
      return true;
    } catch (_e) {
      return false;
    }
  }
}
