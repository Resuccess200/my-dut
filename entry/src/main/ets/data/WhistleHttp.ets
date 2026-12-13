import { deviceInfo } from '@kit.BasicServicesKit';
import { HttpUtil } from '../utils/HttpUtil';
import { JsonUtil } from '../utils/JsonUtil';
import { AuthManager } from './AuthManager';
import { WhistleSigner } from './WhistleSigner';

export interface WhistleResponse {
  code: number;
  body: string;
}

export class WhistleHttp {
  static readonly BASE = 'https://service.m.dlut.edu.cn/whistlenew/index.php';

  static osRelease(): string {
    return deviceInfo.osFullName && deviceInfo.osFullName.length > 0 ? '14' : '14';
  }

  static deviceModel(): string {
    return deviceInfo.marketName && deviceInfo.marketName.length > 0 ? deviceInfo.marketName : 'HarmonyOS';
  }

  static encode(entries: Array<Array<string>>): string {
    return JsonUtil.buildQuery(entries, true);
  }

  /** 保持与官方 Android 端一致的参数顺序（参与 WhistleSigner 签名）。 */
  static commonParams(): Array<Array<string>> {
    const list: Array<Array<string>> = [
      ['school', 'dlut'],
      ['device_type', 'android'],
      ['platform', 'android'],
      ['uid', AuthManager.userId() ?? '0'],
      ['city_id', '10'],
      ['app_version', '3.3.12'],
      ['equipment_type', 'phone'],
      ['os_version', WhistleHttp.osRelease()],
      ['phone_type', WhistleHttp.deviceModel()],
      ['stu_identity', '']
    ];
    const student = AuthManager.studentNumber();
    if (student && student.trim().length > 0) {
      list.push(['student_number', student]);
    }
    const identity = AuthManager.identity();
    if (identity && identity.trim().length > 0) {
      list.push(['identity', identity]);
    }
    const verify = AuthManager.verify();
    if (verify && verify.trim().length > 0) {
      list.push(['verify', verify]);
    }
    return list;
  }

  static mergeParams(base: Array<Array<string>>, extra: Array<Array<string>>): Array<Array<string>> {
    const out: Array<Array<string>> = [];
    const seen: Set<string> = new Set<string>();
    for (let i = 0; i < base.length; i++) {
      out.push([base[i][0], base[i][1]]);
      seen.add(base[i][0]);
    }
    for (let i = 0; i < extra.length; i++) {
      if (!seen.has(extra[i][0])) {
        out.push([extra[i][0], extra[i][1]]);
        seen.add(extra[i][0]);
      }
    }
    return out;
  }

  static async call(
    url: string,
    params: Array<Array<string>>,
    method: 'GET' | 'POST' = 'GET',
    extraHeaders?: Record<string, string>
  ): Promise<WhistleResponse> {
    const query = WhistleHttp.encode(params);
    const target = method === 'POST'
      ? url
      : (query.length === 0 ? url : (url.indexOf('?') >= 0 ? `${url}&${query}` : `${url}?${query}`));

    const headers: Record<string, string> = {};
    headers['User-Agent'] = `Android/${WhistleHttp.osRelease()}`;
    headers['Accept'] = 'application/json, text/plain, */*';
    const cookie = HttpUtil.getCookie(url);
    if (cookie.trim().length > 0) {
      headers['Cookie'] = cookie;
    }
    if (extraHeaders) {
      const keys = Object.keys(extraHeaders);
      for (let i = 0; i < keys.length; i++) {
        headers[keys[i]] = extraHeaders[keys[i]];
      }
    }
    if (method === 'POST') {
      headers['Content-Type'] = 'application/x-www-form-urlencoded; charset=UTF-8';
    }
    WhistleSigner.apply(headers, query);

    const resp = await HttpUtil.request({
      url: target,
      method: method,
      headers: headers,
      body: method === 'POST' ? query : undefined,
      connectTimeout: 15000,
      readTimeout: 20000,
      followRedirects: false
    });
    if (resp.code === 0) {
      return { code: -1, body: resp.error };
    }
    WhistleSigner.updateServerTime(JsonUtil.parseObj(resp.body));
    return { code: resp.code, body: resp.body };
  }
}
