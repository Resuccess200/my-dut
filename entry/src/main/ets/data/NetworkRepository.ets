import { DESKTOP_UA, HttpUtil } from '../utils/HttpUtil';
import { JsonRecord, JsonUtil } from '../utils/JsonUtil';
import { KvStore } from '../utils/KvStore';
import { AppSettings, Campus, campusFromId } from './AppSettings';
import { Diagnostics } from './Diagnostics';

const API = 'http://172.20.30.1/drcom/chkstatus?callback=';
const PANJIN_BASE = 'http://pjrz.dlut.edu.cn';
const PANJIN_OVERVIEW_API = `${PANJIN_BASE}/sam/api/userself/package/overview`;
const PANJIN_FLOW_API = `${PANJIN_BASE}/sam/api/userself/package/flow`;
const PANJIN_REFERER = `${PANJIN_BASE}/sam-self/my-package`;
const PANJIN_TOKEN_COOKIE = 'v3-admin-vite-token-key';
const PREFS = 'network_status_cache';
const KEY_CACHE_LEGACY = 'status';
const KEY_CACHE_MAIN = 'status_main';
const KEY_CACHE_PANJIN = 'status_panjin';
export const KEY_STORAGE_NETWORK_REV = 'idut_network_rev';

function cacheKeyForCampus(campus: Campus): string {
  return campus === Campus.PANJIN ? KEY_CACHE_PANJIN : KEY_CACHE_MAIN;
}
const MAX_SANE_BYTES = 10 * 1024 * 1024 * 1024 * 1024;
const BYTE_PART_RE = /([0-9]+(?:,[0-9]{3})*(?:\.[0-9]+)?)\s*(TB|GB|MB|KB|G|M|K|B)(?![A-Za-z])/gi;

function pad2(n: number): string {
  return n < 10 ? `0${n}` : `${n}`;
}

function monthKey(timeMillis: number): number {
  const d = new Date(timeMillis);
  return d.getFullYear() * 100 + d.getMonth();
}

export class NetworkStatus {
  usedBytes: number = 0;
  feeUnits: number | null = null;
  ip: string | null = null;
  onlineSeconds: number | null = null;
  updatedAt: number = 0;
  source: string = 'direct';
  totalBytes: number = NetworkRepository.TOTAL_BYTES;
  remainingBytesOverride: number | null = null;
  packageName: string | null = null;
  periodDesc: string | null = null;
  remainingDays: string | null = null;
  feeOutYuan: string | null = null;
  campus: string = Campus.MAIN;

  remainingBytes(): number {
    const raw = this.remainingBytesOverride !== null
      ? this.remainingBytesOverride
      : (this.totalBytes - this.usedBytes);
    return raw > 0 ? raw : 0;
  }

  feeYuan(): string | null {
    return this.feeUnits !== null ? (this.feeUnits / 10000.0).toFixed(2) : null;
  }

  feeDisplayText(): string {
    if (this.feeUnits === null) {
      return '—';
    }
    const formatted = (Math.abs(this.feeUnits) / 10000.0).toFixed(2);
    return this.feeUnits < 0 ? `-¥${formatted}` : `¥${formatted}`;
  }

  clone(): NetworkStatus {
    const c = new NetworkStatus();
    c.usedBytes = this.usedBytes;
    c.feeUnits = this.feeUnits;
    c.ip = this.ip;
    c.onlineSeconds = this.onlineSeconds;
    c.updatedAt = this.updatedAt;
    c.source = this.source;
    c.totalBytes = this.totalBytes;
    c.remainingBytesOverride = this.remainingBytesOverride;
    c.packageName = this.packageName;
    c.periodDesc = this.periodDesc;
    c.remainingDays = this.remainingDays;
    c.feeOutYuan = this.feeOutYuan;
    c.campus = this.campus;
    return c;
  }
}

export class NetworkLoadResult {
  kind: 'ok' | 'need_login' | 'error' = 'error';
  status: NetworkStatus | null = null;
  message: string = '请稍后重试';
}

interface PanjinFetchResult {
  kind: 'ok' | 'need_login' | 'error';
  json: JsonRecord | null;
  message: string;
}

interface BytePair {
  first: number;
  second: number;
}

interface NetworkCacheDto {
  used: number;
  fee: number | null;
  ip: string;
  online: number | null;
  updated: number;
  source: string;
  total: number;
  remainingOverride: number | null;
  packageName: string;
  periodDesc: string;
  remainingDays: string;
  feeOutYuan: string;
  campus: string;
}

function sleepMs(ms: number): Promise<void> {
  return new Promise<void>((resolve) => {
    setTimeout(() => resolve(), ms);
  });
}

export class NetworkRepository {
  static readonly TOTAL_BYTES = 150 * 1024 * 1024 * 1024;

  static formatBytes(bytes: number, unit: 'GB' | 'MB'): string {
    if (unit === 'GB') {
      return `${(bytes / (1024 * 1024 * 1024)).toFixed(2)} GB`;
    }
    return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
  }

  static formatQuotaGb(bytes: number): string {
    const gb = bytes / (1024 * 1024 * 1024);
    const rounded = Math.round(gb);
    return Math.abs(gb - rounded) < 0.005 ? `${rounded} GB` : `${gb.toFixed(2)} GB`;
  }

  static timeText(timeMillis: number): string {
    const d = new Date(timeMillis);
    return `${d.getMonth() + 1}月${d.getDate()}日 ${pad2(d.getHours())}:${pad2(d.getMinutes())}`;
  }

  static onlineText(seconds: number | null): string {
    if (seconds === null || seconds <= 0) {
      return '—';
    }
    const hours = Math.floor(seconds / 3600);
    const minutes = Math.floor((seconds % 3600) / 60);
    return hours > 0 ? `${hours}小时${minutes}分` : `${minutes}分钟`;
  }

  static cached(expectedCampus: Campus = AppSettings.campus()): NetworkStatus | null {
    let raw = KvStore.getString(PREFS, cacheKeyForCampus(expectedCampus), '');
    let fromLegacy = false;
    if (raw.length === 0 && expectedCampus === Campus.MAIN) {
      raw = KvStore.getString(PREFS, KEY_CACHE_LEGACY, '');
      fromLegacy = raw.length > 0;
    }
    const obj = JsonUtil.parseObj(raw);
    if (!obj) {
      return null;
    }
    const savedCampus = JsonUtil.getOptStr(obj, 'campus') ?? (fromLegacy ? Campus.MAIN : expectedCampus);
    if (savedCampus !== expectedCampus) {
      return null;
    }
    const used = JsonUtil.getOptNum(obj, 'used');
    const updated = JsonUtil.getOptNum(obj, 'updated');
    if (used === null || updated === null) {
      return null;
    }
    const st = new NetworkStatus();
    st.usedBytes = Math.round(used);
    const fee = JsonUtil.getOptNum(obj, 'fee');
    st.feeUnits = fee !== null ? Math.round(fee) : null;
    st.ip = JsonUtil.getOptStr(obj, 'ip');
    const online = JsonUtil.getOptNum(obj, 'online');
    st.onlineSeconds = online !== null ? Math.round(online) : null;
    st.updatedAt = Math.round(updated);
    st.source = JsonUtil.getOptStr(obj, 'source') ?? 'cache';
    const total = JsonUtil.getOptNum(obj, 'total');
    st.totalBytes = total !== null ? Math.round(total) : NetworkRepository.TOTAL_BYTES;
    const rem = JsonUtil.getOptNum(obj, 'remainingOverride');
    st.remainingBytesOverride = rem !== null ? Math.round(rem) : null;
    st.packageName = JsonUtil.getOptStr(obj, 'packageName');
    st.periodDesc = JsonUtil.getOptStr(obj, 'periodDesc');
    st.remainingDays = JsonUtil.getOptStr(obj, 'remainingDays');
    st.feeOutYuan = JsonUtil.getOptStr(obj, 'feeOutYuan');
    st.campus = savedCampus;
    return st;
  }

  static cache(status: NetworkStatus): void {
    const out: Record<string, Object> = {};
    out['used'] = status.usedBytes;
    out['updated'] = status.updatedAt;
    out['source'] = status.source;
    out['total'] = status.totalBytes;
    out['campus'] = status.campus;
    if (status.feeUnits !== null) {
      out['fee'] = status.feeUnits;
    }
    if (status.ip && status.ip.trim().length > 0) {
      out['ip'] = status.ip;
    }
    if (status.onlineSeconds !== null) {
      out['online'] = status.onlineSeconds;
    }
    if (status.remainingBytesOverride !== null) {
      out['remainingOverride'] = status.remainingBytesOverride;
    }
    if (status.packageName && status.packageName.trim().length > 0) {
      out['packageName'] = status.packageName;
    }
    if (status.periodDesc && status.periodDesc.trim().length > 0) {
      out['periodDesc'] = status.periodDesc;
    }
    if (status.remainingDays && status.remainingDays.trim().length > 0) {
      out['remainingDays'] = status.remainingDays;
    }
    if (status.feeOutYuan && status.feeOutYuan.trim().length > 0) {
      out['feeOutYuan'] = status.feeOutYuan;
    }
    KvStore.setString(PREFS, cacheKeyForCampus(campusFromId(status.campus)), JSON.stringify(out));
    NetworkRepository.bumpRev();
  }

  static clearCache(): void {
    KvStore.remove(PREFS, KEY_CACHE_MAIN);
    KvStore.remove(PREFS, KEY_CACHE_PANJIN);
    KvStore.remove(PREFS, KEY_CACHE_LEGACY);
    NetworkRepository.bumpRev();
  }

  private static bumpRev(): void {
    const rev = AppStorage.get<number>(KEY_STORAGE_NETWORK_REV) ?? 0;
    AppStorage.setOrCreate<number>(KEY_STORAGE_NETWORK_REV, rev + 1);
  }

  static stabilize(status: NetworkStatus): NetworkStatus {
    if (status.campus === Campus.PANJIN) {
      return status;
    }
    if (status.usedBytes > 0) {
      return status;
    }
    const prev = NetworkRepository.cached(campusFromId(status.campus));
    if (!prev || prev.usedBytes <= 0) {
      return status;
    }
    if (monthKey(prev.updatedAt) !== monthKey(status.updatedAt)) {
      return status;
    }
    const copy = status.clone();
    copy.usedBytes = prev.usedBytes;
    copy.updatedAt = prev.updatedAt;
    copy.source = 'cache';
    copy.feeUnits = status.feeUnits !== null ? status.feeUnits : prev.feeUnits;
    copy.ip = status.ip !== null ? status.ip : prev.ip;
    copy.onlineSeconds = status.onlineSeconds !== null ? status.onlineSeconds : prev.onlineSeconds;
    return copy;
  }

  /** 主校区 Dr.COM 直连读取（仅 Wi-Fi/以太网，失败重试 1 次并比对本机 IPv4）。 */
  static async loadMain(): Promise<NetworkLoadResult> {
    if (!HttpUtil.isCampusLikeNetwork()) {
      const err = new NetworkLoadResult();
      err.message = '请稍后重试';
      return err;
    }
    let last = new NetworkLoadResult();
    for (let attempt = 0; attempt < 2; attempt++) {
      last = await NetworkRepository.loadMainOnce();
      if (last.kind === 'ok') {
        return last;
      }
      if (attempt === 0) {
        await sleepMs(380);
      }
    }
    return last;
  }

  private static async loadMainOnce(): Promise<NetworkLoadResult> {
    const out = new NetworkLoadResult();
    const headers: Record<string, string> = {};
    headers['User-Agent'] = 'MyDUT/HarmonyOS';
    headers['Cache-Control'] = 'no-cache';
    headers['Pragma'] = 'no-cache';
    const resp = await HttpUtil.request({
      url: `${API}&_t=${Date.now()}`,
      method: 'GET',
      headers: headers,
      connectTimeout: 6000,
      readTimeout: 6000
    });
    if (resp.code < 200 || resp.code >= 300) {
      return out;
    }
    const start = resp.body.indexOf('{');
    const end = resp.body.lastIndexOf('}');
    if (start < 0 || end <= start) {
      return out;
    }
    const json = JsonUtil.parseObj(resp.body.substring(start, end + 1));
    if (!json || JsonUtil.getNum(json, 'result', 0) !== 1) {
      return out;
    }
    const used = JsonUtil.getNum(json, 'flow', -1);
    if (used < 0 || used > MAX_SANE_BYTES) {
      return out;
    }
    const rawFee = JsonUtil.getNum(json, 'fee', -1);
    const fee = rawFee >= 0 ? Math.round(rawFee) : null;
    if (fee !== null && fee > 10000000) {
      return out;
    }
    const ip = JsonUtil.getOptStr(json, 'v4ip') ?? JsonUtil.getOptStr(json, 'v46ip');
    if (ip) {
      const local = HttpUtil.localIpv4();
      if (local && ip !== local) {
        return out;
      }
    }
    const st = new NetworkStatus();
    st.usedBytes = Math.round(used);
    st.feeUnits = fee;
    st.ip = ip;
    const ol = JsonUtil.getNum(json, 'oltime', -1);
    st.onlineSeconds = ol >= 0 ? Math.round(ol) : null;
    st.updatedAt = Date.now();
    st.source = 'direct';
    st.campus = Campus.MAIN;
    out.kind = 'ok';
    out.status = st;
    return out;
  }

  /** 盘锦校区锐捷 SAM+ 自助中心明文 GET 状态读取。 */
  static async loadPanjin(): Promise<NetworkLoadResult> {
    const out = new NetworkLoadResult();
    const cookie = HttpUtil.getCookie(`${PANJIN_BASE}/`).trim();
    if (cookie.length === 0) {
      out.kind = 'need_login';
      out.message = '需要通过统一认证登录盘锦校园网';
      return out;
    }
    const ovResp = await NetworkRepository.panjinGetJson(PANJIN_OVERVIEW_API, cookie);
    if (ovResp.kind === 'need_login') {
      out.kind = 'need_login';
      out.message = ovResp.message;
      return out;
    }
    if (ovResp.kind !== 'ok' || !ovResp.json) {
      Diagnostics.log(`盘锦overview失败: ${ovResp.message}`);
      out.kind = 'error';
      out.message = ovResp.message;
      return out;
    }
    const initial = NetworkRepository.parsePanjinOverview(ovResp.json, null);
    const usedInfo = JsonUtil.getObj(JsonUtil.getObj(ovResp.json, 'data'), 'usedInfo');
    const needFlow = initial === null || (JsonUtil.getBool(usedInfo, 'hasFreeFlow', false) && initial.totalBytes <= 0);
    let flowJson: JsonRecord | null = null;
    if (needFlow) {
      const flResp = await NetworkRepository.panjinGetJson(PANJIN_FLOW_API, cookie);
      if (flResp.kind === 'ok') {
        flowJson = flResp.json;
      }
    }
    const status = NetworkRepository.parsePanjinOverview(ovResp.json, flowJson);
    if (!status) {
      out.kind = 'error';
      out.message = '盘锦校园网数据格式异常';
      return out;
    }
    out.kind = 'ok';
    out.status = status;
    return out;
  }

  static parsePanjinOverviewJson(overviewRaw: string, flowRaw?: string): NetworkStatus | null {
    const overview = JsonUtil.parseObj(overviewRaw);
    if (!overview || JsonUtil.getNum(overview, 'code', -1) !== 200) {
      return null;
    }
    let flow: JsonRecord | null = null;
    if (flowRaw) {
      const parsedFlow = JsonUtil.parseObj(flowRaw);
      if (parsedFlow && JsonUtil.getNum(parsedFlow, 'code', -1) === 200) {
        flow = parsedFlow;
      }
    }
    return NetworkRepository.parsePanjinOverview(overview, flow);
  }

  private static parsePanjinOverview(overview: JsonRecord, flow: JsonRecord | null): NetworkStatus | null {
    const data = JsonUtil.getObj(overview, 'data');
    if (!data) {
      return null;
    }
    const account = JsonUtil.getObj(data, 'accountInfo');
    const policy = JsonUtil.getObj(data, 'policyInfo');
    const period = JsonUtil.getObj(data, 'periodInfo');
    const usedInfo = JsonUtil.getObj(data, 'usedInfo');

    const feeYuan = JsonUtil.getOptNum(account, 'currentFee');
    const feeUnits = (feeYuan !== null && feeYuan >= -100000 && feeYuan <= 100000)
      ? Math.round(feeYuan * 10000)
      : null;
    const feeOutNum = JsonUtil.getOptNum(account, 'feeOutTotal');
    const feeOutYuan = feeOutNum !== null ? feeOutNum.toFixed(2) : null;

    const flowPair = NetworkRepository.parseUsedTotalPair(JsonUtil.getStr(usedInfo, 'usedFreeDesc', ''));
    const flowTabPair = NetworkRepository.parsePanjinFlowTab(flow);
    const hasFreeFlow = JsonUtil.getBool(usedInfo, 'hasFreeFlow', false);

    let usedBytes = 0;
    let totalBytes = 0;
    let remainingOverride: number | null = null;
    if (flowPair !== null) {
      usedBytes = flowPair.first;
      totalBytes = flowPair.second;
      remainingOverride = flowTabPair !== null ? flowTabPair.second : null;
    } else if (flowTabPair !== null) {
      totalBytes = flowTabPair.first;
      remainingOverride = flowTabPair.second;
      usedBytes = Math.max(0, totalBytes - flowTabPair.second);
    } else if (!hasFreeFlow) {
      usedBytes = NetworkRepository.parseCompositeBytes(JsonUtil.getStr(usedInfo, 'chargeDesc', '')) ?? 0;
      totalBytes = 0;
    } else {
      return null;
    }
    if (usedBytes < 0 || usedBytes > MAX_SANE_BYTES) {
      return null;
    }
    const st = new NetworkStatus();
    st.usedBytes = usedBytes;
    st.feeUnits = feeUnits;
    st.updatedAt = Date.now();
    st.source = 'panjin';
    st.totalBytes = totalBytes;
    st.remainingBytesOverride = remainingOverride;
    st.packageName = JsonUtil.getOptStr(policy, 'packageName');
    st.periodDesc = JsonUtil.getOptStr(period, 'dateRangeDesc');
    st.remainingDays = JsonUtil.getOptStr(period, 'haveDays');
    st.feeOutYuan = feeOutYuan;
    st.campus = Campus.PANJIN;
    return st;
  }

  private static async panjinGetJson(endpoint: string, cookie: string): Promise<PanjinFetchResult> {
    const token = NetworkRepository.extractCookieValue(cookie, PANJIN_TOKEN_COOKIE);
    const headers: Record<string, string> = {};
    headers['User-Agent'] = DESKTOP_UA;
    headers['Accept'] = 'application/json, text/plain, */*';
    headers['Accept-Language'] = 'zh-CN,zh;q=0.9';
    headers['Cache-Control'] = 'no-cache';
    headers['Pragma'] = 'no-cache';
    headers['Referer'] = PANJIN_REFERER;
    headers['Cookie'] = cookie;
    if (token) {
      headers['Authorization'] = `Bearer ${token}`;
    }
    const resp = await HttpUtil.request({
      url: endpoint,
      method: 'GET',
      headers: headers,
      connectTimeout: 8000,
      readTimeout: 8000,
      followRedirects: false
    });
    if (resp.code === 0) {
      return { kind: 'error', json: null, message: '无法连接盘锦自助中心，请检查网络后重试' };
    }
    if (resp.code === 401 || resp.code === 403) {
      return { kind: 'need_login', json: null, message: '盘锦校园网登录已过期' };
    }
    if (resp.code >= 300 && resp.code < 400) {
      const loc = resp.location.toLowerCase();
      if (loc.indexOf('sam-sso') >= 0 || loc.indexOf('sso.dlut.edu.cn') >= 0 ||
        loc.indexOf('login') >= 0 || loc.indexOf('logout') >= 0 || loc.indexOf('oauth') >= 0) {
        return { kind: 'need_login', json: null, message: '盘锦校园网登录已过期' };
      }
      return { kind: 'error', json: null, message: '盘锦自助中心返回异常跳转' };
    }
    if (resp.code < 200 || resp.code >= 300) {
      return { kind: 'error', json: null, message: `读取盘锦校园网失败（HTTP ${resp.code}）` };
    }
    const trimmed = resp.body.trim();
    if (!trimmed.startsWith('{')) {
      return { kind: 'need_login', json: null, message: '盘锦校园网登录已过期' };
    }
    const json = JsonUtil.parseObj(trimmed);
    if (!json) {
      return { kind: 'error', json: null, message: '盘锦自助中心返回数据异常' };
    }
    const bizCode = JsonUtil.getNum(json, 'code', -1);
    if (bizCode === 200) {
      return { kind: 'ok', json: json, message: '' };
    }
    if (bizCode === 401) {
      return { kind: 'need_login', json: null, message: '盘锦校园网登录已过期' };
    }
    return {
      kind: 'error',
      json: null,
      message: JsonUtil.getOptStr(json, 'message') ?? `读取盘锦校园网失败（状态码 ${bizCode}）`
    };
  }

  private static extractCookieValue(cookieHeader: string, name: string): string | null {
    const parts = cookieHeader.split(';');
    const prefix = `${name}=`;
    for (let i = 0; i < parts.length; i++) {
      const p = parts[i].trim();
      if (p.startsWith(prefix)) {
        const raw = p.substring(prefix.length).trim();
        if (raw.length === 0) {
          return null;
        }
        if (raw.indexOf('%') >= 0) {
          try {
            return decodeURIComponent(raw);
          } catch (_e) {
            return raw;
          }
        }
        return raw;
      }
    }
    return null;
  }

  private static parseUsedTotalPair(raw: string): BytePair | null {
    if (raw.trim().length === 0) {
      return null;
    }
    const segments = raw.split(/[;；\n]/);
    let usedSum = 0;
    let totalSum = 0;
    let matched = 0;
    for (let i = 0; i < segments.length; i++) {
      const seg = segments[i];
      const slash = seg.indexOf('/');
      if (slash <= 0) {
        continue;
      }
      let left = seg.substring(0, slash);
      const c1 = left.lastIndexOf(':');
      if (c1 >= 0) {
        left = left.substring(c1 + 1);
      }
      const c2 = left.lastIndexOf('：');
      if (c2 >= 0) {
        left = left.substring(c2 + 1);
      }
      const right = seg.substring(slash + 1);
      const used = NetworkRepository.parseCompositeBytes(left);
      const total = NetworkRepository.parseCompositeBytes(right);
      if (used !== null && total !== null) {
        usedSum += used;
        totalSum += total;
        matched += 1;
      }
    }
    return matched > 0 ? { first: usedSum, second: totalSum } : null;
  }

  private static parsePanjinFlowTab(flow: JsonRecord | null): BytePair | null {
    const data = JsonUtil.getObj(flow, 'data');
    const items = JsonUtil.getArr(data, 'availableFreeItems');
    let totalSum = 0;
    let leftSum = 0;
    let matched = 0;
    for (let i = 0; i < items.length; i++) {
      const charges = JsonUtil.getArr(JsonUtil.asObj(items[i]), 'chargeItems');
      for (let j = 0; j < charges.length; j++) {
        const entry = JsonUtil.asObj(charges[j]);
        const total = NetworkRepository.parseCompositeBytes(JsonUtil.getStr(entry, 'totalFreeValueDesc', ''));
        const left = NetworkRepository.parseCompositeBytes(JsonUtil.getStr(entry, 'leftFreeValueDesc', ''));
        if (total !== null && left !== null) {
          totalSum += total;
          leftSum += left;
          matched += 1;
        }
      }
    }
    return matched > 0 ? { first: totalSum, second: leftSum } : null;
  }

  /** 按二进制换算（1 GB = 1024 MB）累加复合流量文案，如 "137 GB 678.33 MB"。 */
  static parseCompositeBytes(raw: string): number | null {
    if (raw.trim().length === 0) {
      return null;
    }
    BYTE_PART_RE.lastIndex = 0;
    let total = 0;
    let count = 0;
    let match = BYTE_PART_RE.exec(raw);
    while (match !== null) {
      const value = Number(match[1].replace(/,/g, ''));
      if (!Number.isNaN(value)) {
        const unit = match[2].toUpperCase();
        let factor = 1;
        if (unit === 'TB') {
          factor = 1024 * 1024 * 1024 * 1024;
        } else if (unit === 'GB' || unit === 'G') {
          factor = 1024 * 1024 * 1024;
        } else if (unit === 'MB' || unit === 'M') {
          factor = 1024 * 1024;
        } else if (unit === 'KB' || unit === 'K') {
          factor = 1024;
        }
        total += value * factor;
        count += 1;
      }
      match = BYTE_PART_RE.exec(raw);
    }
    return count > 0 ? Math.round(total) : null;
  }

  static buildFromWebPayload(payload: JsonRecord): NetworkStatus | null {
    const usedVal = JsonUtil.getOptNum(payload, 'used');
    const remVal = JsonUtil.getOptNum(payload, 'remaining');
    const toBytes = (v: number, unit: string): number => {
      const u = unit.toUpperCase();
      if (u === 'TB') {
        return Math.round(v * 1024 * 1024 * 1024 * 1024);
      }
      if (u === 'GB' || u === 'G') {
        return Math.round(v * 1024 * 1024 * 1024);
      }
      if (u === 'MB' || u === 'M') {
        return Math.round(v * 1024 * 1024);
      }
      if (u === 'KB' || u === 'K') {
        return Math.round(v * 1024);
      }
      return Math.round(v);
    };
    const used = usedVal !== null ? toBytes(usedVal, JsonUtil.getStr(payload, 'usedUnit', '')) : null;
    const rem = remVal !== null ? toBytes(remVal, JsonUtil.getStr(payload, 'remainingUnit', '')) : null;
    const usedBytes = used !== null
      ? used
      : (rem !== null ? Math.max(0, NetworkRepository.TOTAL_BYTES - rem) : null);
    if (usedBytes === null || usedBytes < 0 || usedBytes > NetworkRepository.TOTAL_BYTES * 10) {
      return null;
    }
    const feeYuan = JsonUtil.getOptNum(payload, 'fee');
    if (feeYuan !== null && (feeYuan < 0 || feeYuan > 100000)) {
      return null;
    }
    const st = new NetworkStatus();
    st.usedBytes = usedBytes;
    st.feeUnits = feeYuan !== null ? Math.round(feeYuan * 10000) : null;
    st.updatedAt = Date.now();
    st.source = 'web';
    st.campus = Campus.MAIN;
    return st;
  }
}
