/**
 * 严格 ArkTS 安全的 JSON 读取与 URL 表单编码工具。
 */
export type JsonValue = string | number | boolean | null | undefined | Object;
export type JsonRecord = Record<string, Object | null | undefined>;

export class JsonUtil {
  static parseObj(raw: string): JsonRecord | null {
    const text = raw.trim();
    if (!text.startsWith('{')) {
      return null;
    }
    try {
      const parsed: Object = JSON.parse(text);
      return JsonUtil.asObj(parsed);
    } catch (_e) {
      return null;
    }
  }

  static parseArr(raw: string): Array<Object> | null {
    const text = raw.trim();
    if (!text.startsWith('[')) {
      return null;
    }
    try {
      const parsed: Object = JSON.parse(text);
      return JsonUtil.asArr(parsed);
    } catch (_e) {
      return null;
    }
  }

  /** 解析 WebView runJavaScript 返回的双重编码字符串或 JSON 对象。 */
  static parseJsResult(raw: string | null | undefined): JsonRecord | null {
    if (!raw || raw === 'null' || raw === 'undefined' || raw === '""') {
      return null;
    }
    try {
      const first: Object = JSON.parse(raw);
      if (typeof first === 'string') {
        return JsonUtil.parseObj(first);
      }
      return JsonUtil.asObj(first);
    } catch (_e) {
      return JsonUtil.parseObj(raw);
    }
  }

  static parseJsString(raw: string | null | undefined): string {
    if (!raw || raw === 'null' || raw === 'undefined') {
      return '';
    }
    try {
      const first: Object = JSON.parse(raw);
      return typeof first === 'string' ? first : JSON.stringify(first);
    } catch (_e) {
      return raw;
    }
  }

  static asObj(value: Object | null | undefined): JsonRecord | null {
    if (value !== null && value !== undefined && typeof value === 'object' && !Array.isArray(value)) {
      return value as JsonRecord;
    }
    return null;
  }

  static asArr(value: Object | null | undefined): Array<Object> | null {
    if (value !== null && value !== undefined && Array.isArray(value)) {
      return value as Array<Object>;
    }
    return null;
  }

  static has(obj: JsonRecord | null | undefined, key: string): boolean {
    if (!obj) {
      return false;
    }
    const keys = Object.keys(obj);
    return keys.indexOf(key) >= 0 && obj[key] !== null && obj[key] !== undefined;
  }

  static getStr(obj: JsonRecord | null | undefined, key: string, def: string = ''): string {
    if (!obj) {
      return def;
    }
    const val = obj[key];
    if (val === null || val === undefined) {
      return def;
    }
    if (typeof val === 'string') {
      return val;
    }
    if (typeof val === 'number' || typeof val === 'boolean') {
      return String(val);
    }
    return def;
  }

  static getOptStr(obj: JsonRecord | null | undefined, key: string): string | null {
    const val = JsonUtil.getStr(obj, key, '').trim();
    if (val.length === 0 || val.toLowerCase() === 'null') {
      return null;
    }
    return val;
  }

  static getNum(obj: JsonRecord | null | undefined, key: string, def: number = 0): number {
    const parsed = JsonUtil.getOptNum(obj, key);
    return parsed !== null ? parsed : def;
  }

  static getOptNum(obj: JsonRecord | null | undefined, key: string): number | null {
    if (!obj) {
      return null;
    }
    const val = obj[key];
    if (typeof val === 'number' && !Number.isNaN(val)) {
      return val;
    }
    if (typeof val === 'string') {
      const cleaned = val.replace(/,/g, '').trim();
      if (cleaned.length === 0) {
        return null;
      }
      const n = Number(cleaned);
      return Number.isNaN(n) ? null : n;
    }
    return null;
  }

  static getBool(obj: JsonRecord | null | undefined, key: string, def: boolean = false): boolean {
    if (!obj) {
      return def;
    }
    const val = obj[key];
    if (typeof val === 'boolean') {
      return val;
    }
    if (typeof val === 'number') {
      return val !== 0;
    }
    if (typeof val === 'string') {
      const low = val.trim().toLowerCase();
      if (low === 'true' || low === '1') {
        return true;
      }
      if (low === 'false' || low === '0') {
        return false;
      }
    }
    return def;
  }

  static getObj(obj: JsonRecord | null | undefined, key: string): JsonRecord | null {
    if (!obj) {
      return null;
    }
    return JsonUtil.asObj(obj[key]);
  }

  static getArr(obj: JsonRecord | null | undefined, key: string): Array<Object> {
    if (!obj) {
      return [];
    }
    return JsonUtil.asArr(obj[key]) ?? [];
  }

  static getRawStr(obj: JsonRecord | null | undefined, key: string): string | null {
    if (!obj) {
      return null;
    }
    const val = obj[key];
    if (val === null || val === undefined) {
      return null;
    }
    if (typeof val === 'string') {
      return val;
    }
    try {
      return JSON.stringify(val);
    } catch (_e) {
      return null;
    }
  }

  /** 与 Java URLEncoder.encode(s, "UTF-8") 一致的编码（空格编为 +，可选转 %20）。 */
  static urlEncodeJava(input: string, spaceAsPercent20: boolean = false): string {
    const encoded = encodeURIComponent(input)
      .replace(/!/g, '%21')
      .replace(/'/g, '%27')
      .replace(/\(/g, '%28')
      .replace(/\)/g, '%29')
      .replace(/~/g, '%7E');
    if (spaceAsPercent20) {
      return encoded;
    }
    return encoded.replace(/%20/g, '+');
  }

  static urlDecodeSafe(input: string): string {
    try {
      return decodeURIComponent(input.replace(/\+/g, '%20'));
    } catch (_e) {
      return input;
    }
  }

  static buildQuery(entries: Array<Array<string>>, spaceAsPercent20: boolean = false): string {
    const parts: string[] = [];
    for (let i = 0; i < entries.length; i++) {
      const pair = entries[i];
      parts.push(`${pair[0]}=${JsonUtil.urlEncodeJava(pair[1], spaceAsPercent20)}`);
    }
    return parts.join('&');
  }

  static buildQueryFromRecord(params: Record<string, string>, spaceAsPercent20: boolean = false): string {
    const keys = Object.keys(params);
    const parts: string[] = [];
    for (let i = 0; i < keys.length; i++) {
      const k = keys[i];
      parts.push(`${k}=${JsonUtil.urlEncodeJava(params[k], spaceAsPercent20)}`);
    }
    return parts.join('&');
  }
}
