import { http, connection } from '@kit.NetworkKit';
import { webview } from '@kit.ArkWeb';
import { BusinessError } from '@kit.BasicServicesKit';
import { CryptoUtil } from './CryptoUtil';

export interface HttpRequestParams {
  url: string;
  method?: 'GET' | 'POST';
  headers?: Record<string, string>;
  body?: string;
  connectTimeout?: number;
  readTimeout?: number;
  followRedirects?: boolean;
}

export class HttpResponseData {
  code: number = 0;
  body: string = '';
  headers: Record<string, string> = {};
  setCookies: string[] = [];
  location: string = '';
  error: string = '';
}

export const DESKTOP_UA =
  'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 ' +
  '(KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36';

export const WEISHAO_UA_SUFFIX = ' weishao(3.3.12.75026)';

/**
 * 统一 HTTP 与 WebView CookieStore 工具。
 */
export class HttpUtil {
  static async request(params: HttpRequestParams): Promise<HttpResponseData> {
    const result = new HttpResponseData();
    const client = http.createHttp();
    let capturedHeaders: Record<string, string> = {};
    let capturedCookies: string[] = [];
    let capturedLocation = '';

    const absorbHeaderObj = (raw: Object | undefined | null): void => {
      if (!raw || typeof raw !== 'object') {
        return;
      }
      const rec = raw as Record<string, Object | null | undefined>;
      const keys = Object.keys(rec);
      for (let i = 0; i < keys.length; i++) {
        const k = keys[i];
        const low = k.toLowerCase();
        const v = rec[k];
        if (v === null || v === undefined) {
          continue;
        }
        if (low === 'set-cookie') {
          if (Array.isArray(v)) {
            const arr = v as Array<Object>;
            for (let j = 0; j < arr.length; j++) {
              capturedCookies.push(String(arr[j]));
            }
          } else {
            capturedCookies.push(String(v));
          }
          capturedHeaders[low] = capturedCookies.join('\n');
        } else {
          const strVal = Array.isArray(v) ? (v as Array<Object>).join(', ') : String(v);
          capturedHeaders[low] = strVal;
          if (low === 'location') {
            capturedLocation = strVal;
          }
        }
      }
    };

    try {
      const follow = params.followRedirects !== false;
      if (!follow) {
        client.on('headersReceive', (header: Object) => {
          if (capturedLocation.length === 0) {
            absorbHeaderObj(header);
          }
        });
      }
      const reqHeaders: Record<string, string> = {};
      if (params.headers) {
        const keys = Object.keys(params.headers);
        for (let i = 0; i < keys.length; i++) {
          const k = keys[i];
          reqHeaders[k] = params.headers[k];
        }
      }
      const options: http.HttpRequestOptions = {
        method: params.method === 'POST' ? http.RequestMethod.POST : http.RequestMethod.GET,
        header: reqHeaders,
        extraData: params.body !== undefined ? params.body : undefined,
        expectDataType: http.HttpDataType.STRING,
        usingCache: false,
        connectTimeout: params.connectTimeout ?? 15000,
        readTimeout: params.readTimeout ?? 15000,
        maxRedirects: follow ? 10 : 0
      };
      const resp = await client.request(params.url, options);
      result.code = resp.responseCode;
      if (resp.cookies && resp.cookies.length > 0) {
        const lines = resp.cookies.split(/\r?\n/).filter((l: string) => l.trim().length > 0);
        for (let i = 0; i < lines.length; i++) {
          if (capturedCookies.indexOf(lines[i]) < 0) {
            capturedCookies.push(lines[i]);
          }
        }
      }
      absorbHeaderObj(resp.header);
      result.headers = capturedHeaders;
      result.setCookies = capturedCookies;
      result.location = capturedLocation;
      if (typeof resp.result === 'string') {
        result.body = resp.result;
      } else if (resp.result instanceof ArrayBuffer) {
        result.body = CryptoUtil.bytesToUtf8(new Uint8Array(resp.result));
      } else if (resp.result !== null && resp.result !== undefined) {
        result.body = JSON.stringify(resp.result);
      }
    } catch (e) {
      const err = e as BusinessError;
      if (err.code === 2300047 && capturedLocation.length > 0) {
        // maxRedirects=0 收到 30x 时 libcurl 会抛出 2300047，按 302 交回调用方判定。
        result.code = 302;
        result.headers = capturedHeaders;
        result.setCookies = capturedCookies;
        result.location = capturedLocation;
      } else {
        result.code = 0;
        result.error = err.message ? `${err.message} (${err.code})` : String(e);
      }
    } finally {
      try {
        client.off('headersReceive');
      } catch (_e) {
        // ignore
      }
      client.destroy();
    }
    return result;
  }

  /** 带重定向链的请求，并将每一跳 Set-Cookie 写回 WebCookieManager（与 ScheduleRepository 一致）。 */
  static async requestWithWebCookies(
    url: string,
    method: 'GET' | 'POST' = 'GET',
    extraHeaders?: Record<string, string>,
    body?: string,
    maxHops: number = 8,
    timeoutMs: number = 15000
  ): Promise<HttpResponseData> {
    let currentUrl = url;
    let currentMethod: 'GET' | 'POST' = method;
    let currentBody = body;
    let last = new HttpResponseData();

    for (let hop = 0; hop <= maxHops; hop++) {
      const headers: Record<string, string> = {};
      headers['User-Agent'] = DESKTOP_UA;
      if (extraHeaders && hop === 0) {
        const keys = Object.keys(extraHeaders);
        for (let i = 0; i < keys.length; i++) {
          headers[keys[i]] = extraHeaders[keys[i]];
        }
      }
      const cookie = HttpUtil.getCookie(currentUrl);
      if (cookie.length > 0) {
        headers['Cookie'] = cookie;
      }
      last = await HttpUtil.request({
        url: currentUrl,
        method: currentMethod,
        headers: headers,
        body: currentBody,
        connectTimeout: timeoutMs,
        readTimeout: timeoutMs,
        followRedirects: false
      });
      for (let i = 0; i < last.setCookies.length; i++) {
        HttpUtil.setCookie(currentUrl, last.setCookies[i]);
      }
      if (last.code >= 300 && last.code < 400 && last.location.length > 0) {
        currentUrl = HttpUtil.resolveUrl(currentUrl, last.location);
        if (last.code !== 307 && last.code !== 308) {
          currentMethod = 'GET';
          currentBody = undefined;
        }
        continue;
      }
      break;
    }
    last.headers['x-final-url'] = currentUrl;
    HttpUtil.flushCookies();
    return last;
  }

  static resolveUrl(baseUrl: string, relative: string): string {
    const target = relative.trim();
    if (target.startsWith('http://') || target.startsWith('https://')) {
      return target;
    }
    const schemeIdx = baseUrl.indexOf('://');
    if (schemeIdx < 0) {
      return target;
    }
    const scheme = baseUrl.substring(0, schemeIdx);
    const afterScheme = baseUrl.substring(schemeIdx + 3);
    const slashIdx = afterScheme.indexOf('/');
    const origin = slashIdx >= 0 ? `${scheme}://${afterScheme.substring(0, slashIdx)}` : baseUrl;
    if (target.startsWith('//')) {
      return `${scheme}:${target}`;
    }
    if (target.startsWith('/')) {
      return `${origin}${target}`;
    }
    const cleanBase = baseUrl.split('#')[0].split('?')[0];
    const lastSlash = cleanBase.lastIndexOf('/');
    if (lastSlash <= schemeIdx + 2) {
      return `${origin}/${target}`;
    }
    return `${cleanBase.substring(0, lastSlash + 1)}${target}`;
  }

  static extractHost(rawUrl: string): string {
    const schemeIdx = rawUrl.indexOf('://');
    const rest = schemeIdx >= 0 ? rawUrl.substring(schemeIdx + 3) : rawUrl;
    const hostPort = rest.split('/')[0].split('?')[0].split('#')[0];
    return hostPort.split(':')[0].toLowerCase();
  }

  static getCookie(url: string): string {
    try {
      return webview.WebCookieManager.fetchCookieSync(url, false) ?? '';
    } catch (_e) {
      return '';
    }
  }

  static setCookie(url: string, value: string): void {
    try {
      webview.WebCookieManager.configCookieSync(url, value, false);
    } catch (_e) {
      // ignore invalid cookie line
    }
  }

  static flushCookies(): void {
    try {
      webview.WebCookieManager.saveCookieAsync().catch(() => {});
    } catch (_e) {
      // ignore
    }
  }

  static clearAllCookies(): void {
    try {
      webview.WebCookieManager.clearAllCookiesSync(false);
      webview.WebCookieManager.saveCookieAsync().catch(() => {});
    } catch (_e) {
      // ignore
    }
  }

  static mergeCookiePairs(existing: string, setCookies: string[]): string {
    const map: Map<string, string> = new Map<string, string>();
    const eat = (rawPair: string): void => {
      const part = rawPair.split(';')[0].trim();
      const eq = part.indexOf('=');
      if (eq > 0) {
        map.set(part.substring(0, eq).trim(), part.substring(eq + 1).trim());
      }
    };
    if (existing.length > 0) {
      const oldParts = existing.split(';');
      for (let i = 0; i < oldParts.length; i++) {
        eat(oldParts[i]);
      }
    }
    for (let i = 0; i < setCookies.length; i++) {
      eat(setCookies[i]);
    }
    const out: string[] = [];
    map.forEach((v: string, k: string) => {
      out.push(`${k}=${v}`);
    });
    return out.join('; ');
  }

  static isCampusLikeNetwork(): boolean {
    try {
      const net = connection.getDefaultNetSync();
      if (!net || net.netId === 0) {
        return false;
      }
      const caps = connection.getNetCapabilitiesSync(net);
      const types = caps.bearerTypes;
      for (let i = 0; i < types.length; i++) {
        if (types[i] === connection.NetBearType.BEARER_WIFI ||
          types[i] === connection.NetBearType.BEARER_ETHERNET) {
          return true;
        }
      }
      return false;
    } catch (_e) {
      return false;
    }
  }

  static localIpv4(): string | null {
    try {
      const net = connection.getDefaultNetSync();
      if (!net || net.netId === 0) {
        return null;
      }
      const props = connection.getConnectionPropertiesSync(net);
      const addrs = props.linkAddresses;
      for (let i = 0; i < addrs.length; i++) {
        const addr = addrs[i].address.address;
        if (addr.indexOf('.') > 0 && addr !== '127.0.0.1' && addr.indexOf(':') < 0) {
          return addr;
        }
      }
      return null;
    } catch (_e) {
      return null;
    }
  }

  /** 将二进制字节转为 data URI Base64（用于下载官方图标/验证码等）。 */
  static async fetchBytes(url: string, headers?: Record<string, string>, timeoutMs: number = 10000): Promise<Uint8Array | null> {
    const client = http.createHttp();
    try {
      const resp = await client.request(url, {
        method: http.RequestMethod.GET,
        header: headers,
        expectDataType: http.HttpDataType.ARRAY_BUFFER,
        connectTimeout: timeoutMs,
        readTimeout: timeoutMs
      });
      if (resp.responseCode >= 200 && resp.responseCode < 300 && resp.result instanceof ArrayBuffer) {
        return new Uint8Array(resp.result);
      }
      return null;
    } catch (_e) {
      return null;
    } finally {
      client.destroy();
    }
  }
}
