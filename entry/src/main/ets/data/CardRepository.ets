import { HttpUtil } from '../utils/HttpUtil';
import { JsonUtil } from '../utils/JsonUtil';
import { KvStore } from '../utils/KvStore';
import { AuthManager } from './AuthManager';

const LIGHTAPP_URL = 'https://lightapp.m.dlut.edu.cn/api/library/library/ecard';
const CACHE_STORE = 'card_balance_cache';
const CACHE_KEY = 'balance';
export const KEY_STORAGE_CARD_REV = 'idut_card_rev';
const MOBILE_UA =
  'Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Mobile Safari/537.36';

export class CardInfo {
  balance: string;
  lastTime: string | null;
  source: string;

  constructor(balance: string, lastTime: string | null, source: string) {
    this.balance = balance;
    this.lastTime = lastTime;
    this.source = source;
  }
}

export class CardLoadResult {
  kind: 'ok' | 'need_login' | 'error' = 'error';
  info: CardInfo | null = null;
  message: string = '';
  debug: string = '';
}

function cleanMoney(raw: string): string | null {
  const cleaned = raw.replace(/["'¥￥元,]/g, '').trim();
  const m = cleaned.match(/-?\d+(?:\.\d{1,2})?/);
  return m ? m[0] : null;
}

function redactUrl(url: string): string {
  const idx = url.indexOf('verify=');
  if (idx < 0) {
    return url;
  }
  const q = url.indexOf('?');
  return q >= 0 ? `${url.substring(0, q)}?verify=***` : url;
}

export class CardRepository {
  static onBalanceCached: (() => void) | null = null;

  static cached(): CardInfo | null {
    const val = KvStore.getOptString(CACHE_STORE, CACHE_KEY);
    return val ? new CardInfo(val, null, '上次同步') : null;
  }

  static cache(balance: string): void {
    const trimmed = balance.trim();
    if (trimmed.length === 0) {
      return;
    }
    KvStore.setString(CACHE_STORE, CACHE_KEY, trimmed);
    const rev = AppStorage.get<number>(KEY_STORAGE_CARD_REV) ?? 0;
    AppStorage.setOrCreate<number>(KEY_STORAGE_CARD_REV, rev + 1);
    if (CardRepository.onBalanceCached) {
      CardRepository.onBalanceCached();
    }
  }

  static formatMoney(raw: string): string {
    const n = Number(raw);
    if (!Number.isNaN(n)) {
      return `¥${n.toFixed(2)}`;
    }
    return `¥${raw}`;
  }

  static async load(): Promise<CardLoadResult> {
    const out = new CardLoadResult();
    const verify = AuthManager.verify();
    const startUrl = verify
      ? `${LIGHTAPP_URL}?verify=${JsonUtil.urlEncodeJava(verify, false)}`
      : LIGHTAPP_URL;

    let current = startUrl;
    let lastCode = 0;
    let lastBody = '';
    for (let hop = 0; hop < 6; hop++) {
      const headers: Record<string, string> = {};
      headers['User-Agent'] = MOBILE_UA;
      headers['Accept'] = 'application/json, text/html;q=0.9,*/*;q=0.8';
      headers['Accept-Language'] = 'zh-CN,zh;q=0.9';
      headers['Referer'] = 'https://card.m.dlut.edu.cn/';
      const cookie = HttpUtil.getCookie(current);
      if (cookie.trim().length > 0) {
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
      lastCode = resp.code;
      lastBody = resp.body;
      if (resp.code >= 300 && resp.code < 400 && resp.location.length > 0) {
        current = HttpUtil.resolveUrl(current, resp.location);
        continue;
      }
      break;
    }

    if (lastCode >= 200 && lastCode < 300) {
      const parsed = CardRepository.parseLightapp(lastBody);
      if (parsed) {
        CardRepository.cache(parsed.balance);
        out.kind = 'ok';
        out.info = parsed;
        return out;
      }
    }

    if (!verify) {
      out.kind = 'need_login';
      out.message = '当前是网页登录态，原生接口需要 verify。正在尝试从官方玉兰卡网页同步余额…';
    } else {
      out.kind = 'error';
      out.message = '没有读到余额。可能是学校接口临时不可用，请稍后重试。';
      out.debug = `http=${lastCode} url=${redactUrl(current)}`;
    }
    return out;
  }

  private static parseLightapp(body: string): CardInfo | null {
    const root = JsonUtil.parseObj(body);
    if (!root || JsonUtil.getNum(root, 'errcode', 0) !== 0) {
      return null;
    }
    const items = JsonUtil.getArr(root, 'data');
    const single = JsonUtil.getObj(root, 'data');
    let chosen = single;
    if (items.length > 0) {
      chosen = JsonUtil.asObj(items[0]);
      for (let i = 0; i < items.length; i++) {
        const obj = JsonUtil.asObj(items[i]);
        const title = JsonUtil.getStr(obj, 'title', '');
        if (title.indexOf('余额') >= 0 || title.indexOf('玉兰') >= 0) {
          chosen = obj;
          break;
        }
      }
    }
    if (!chosen) {
      return null;
    }
    const balance = cleanMoney(JsonUtil.getStr(chosen, 'value', ''));
    if (!balance) {
      return null;
    }
    const lastTime =
      JsonUtil.getOptStr(chosen, 'last_time') ??
      JsonUtil.getOptStr(chosen, 'lastTime') ??
      JsonUtil.getOptStr(chosen, 'update_time') ??
      JsonUtil.getOptStr(chosen, 'time');
    return new CardInfo(balance, lastTime, '玉兰卡接口');
  }
}
