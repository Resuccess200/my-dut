import { CryptoUtil } from '../utils/CryptoUtil';
import { HttpUtil } from '../utils/HttpUtil';
import { JsonUtil } from '../utils/JsonUtil';
import { KvStore } from '../utils/KvStore';
import { WhistleSessionPayload } from './AuthManager';
import { WhistleHttp } from './WhistleHttp';
import { WhistleSigner } from './WhistleSigner';

const RSA_PUBLIC_KEY =
  'MIGfMA0GCSqGSIb3DQEBAQUAA4GNADCBiQKBgQC56WdUBaNlw4hSWqmccMHk/1u1L4KGch60ewyB0TdLD80hNfuoP8ddXv' +
  '+Ql5de5fmMrlHoX9+fSlCsO7J0/fcDl2GjpgpgBT1wdEPBis4sGmAGzAJ+prIJxjXVmpJFl3ldzqzqA2LGGS/nASPZP' +
  '/z9zhKDv1Z2BFj62RjNSgXIkQIDAQAB';

export class WhistleLoginResult {
  ok: boolean = false;
  needCaptcha: boolean = false;
  captchaBase64: string = '';
  errorMessage: string = '';
  session: WhistleSessionPayload | null = null;
}

/**
 * 复刻官方 APK 的 userLoginCas 账号登录流程（RSA 公钥加密 + PHPSESSID 验证码会话）。
 */
export class WhistleAuth {
  private static sessionCookie: string = '';

  static encryptPassword(password: string): string {
    return CryptoUtil.rsaEncryptPkcs1Base64(RSA_PUBLIC_KEY, password);
  }

  static async fetchCaptcha(studentNumber: string): Promise<string> {
    const entries: Array<Array<string>> = [
      ['verfiy_image_code', ''],
      ['type', '1'],
      ['student_number', studentNumber],
      ['school', 'dlut'],
      ['device_type', 'android'],
      ['platform', 'android'],
      ['uid', '0'],
      ['city_id', '10']
    ];
    const body = JsonUtil.buildQuery(entries, false);
    const headers: Record<string, string> = {};
    headers['Content-Type'] = 'application/x-www-form-urlencoded; charset=UTF-8';
    headers['User-Agent'] = 'okhttp/4.12.0';
    headers['Accept'] = 'application/json';
    if (WhistleAuth.sessionCookie.length > 0) {
      headers['Cookie'] = WhistleAuth.sessionCookie;
    }
    WhistleSigner.apply(headers, body);

    const resp = await HttpUtil.request({
      url: `${WhistleHttp.BASE}?m=user&a=checkVerifyImageCode`,
      method: 'POST',
      headers: headers,
      body: body,
      connectTimeout: 15000,
      readTimeout: 15000
    });
    if (resp.setCookies.length > 0) {
      WhistleAuth.sessionCookie = HttpUtil.mergeCookiePairs(WhistleAuth.sessionCookie, resp.setCookies);
    }
    const json = JsonUtil.parseObj(resp.body);
    return JsonUtil.getStr(JsonUtil.getObj(json, 'data'), 'image', '');
  }

  static async login(studentNumber: string, password: string, captchaCode: string = ''): Promise<WhistleLoginResult> {
    const out = new WhistleLoginResult();
    let encryptedPwd = '';
    try {
      encryptedPwd = WhistleAuth.encryptPassword(password);
    } catch (_e) {
      out.errorMessage = '密码加密失败，请重试';
      return out;
    }

    const params: Array<Array<string>> = [
      ['m', 'user'],
      ['a', 'userLoginCas'],
      ['school', 'dlut'],
      ['student_number', studentNumber],
      ['password', encryptedPwd],
      ['client_id', KvStore.getDeviceId()],
      ['device_type', 'android'],
      ['app_version', '3.3.12'],
      ['uid', '0'],
      ['platform', 'android'],
      ['city_id', '10'],
      ['equipment_type', 'phone'],
      ['os_version', WhistleHttp.osRelease()],
      ['phone_type', WhistleHttp.deviceModel()],
      ['stu_identity', ''],
      ['verfiy_image_code', captchaCode],
      ['identity', '']
    ];
    const query = JsonUtil.buildQuery(params, true);
    const headers: Record<string, string> = {};
    headers['User-Agent'] = `Android/${WhistleHttp.osRelease()}`;
    headers['Accept'] = 'application/json';
    if (WhistleAuth.sessionCookie.length > 0) {
      headers['Cookie'] = WhistleAuth.sessionCookie;
    }
    WhistleSigner.apply(headers, query);

    const resp = await HttpUtil.request({
      url: `${WhistleHttp.BASE}?${query}`,
      method: 'GET',
      headers: headers,
      connectTimeout: 20000,
      readTimeout: 25000
    });
    if (resp.setCookies.length > 0) {
      WhistleAuth.sessionCookie = HttpUtil.mergeCookiePairs(WhistleAuth.sessionCookie, resp.setCookies);
    }
    if (resp.code === 0) {
      out.errorMessage = '连接学校服务器失败，请检查网络后重试';
      return out;
    }
    const json = JsonUtil.parseObj(resp.body);
    if (!json) {
      out.errorMessage = `服务器返回异常：${resp.body.substring(0, 120)}`;
      return out;
    }
    WhistleSigner.updateServerTime(json);

    const code = JsonUtil.has(json, 'errcode')
      ? JsonUtil.getNum(json, 'errcode', -1)
      : JsonUtil.getNum(json, 'status', -1);
    if (code !== 0) {
      if (code === 60061) {
        out.needCaptcha = true;
        out.captchaBase64 = JsonUtil.getStr(JsonUtil.getObj(json, 'data'), 'image', '');
        out.errorMessage = '请输入图片验证码';
        return out;
      }
      const errmsg = JsonUtil.getOptStr(json, 'errmsg');
      if (errmsg) {
        out.errorMessage = errmsg;
      } else if (code === 94003) {
        out.errorMessage = '用户名或密码有误，请重新输入';
      } else if (code === 60080) {
        out.errorMessage = '学校代码识别失败（dlut），请稍后重试';
      } else if (code === 401) {
        out.errorMessage = '账号或密码不正确';
      } else if (code === 404) {
        out.errorMessage = '学校服务器暂时不可用，请稍后再试';
      } else {
        out.errorMessage = `登录失败（错误码 ${code}）`;
      }
      return out;
    }

    const data = JsonUtil.getObj(json, 'data');
    if (!data) {
      out.errorMessage = '登录失败：返回数据为空';
      return out;
    }
    const info = JsonUtil.getObj(data, 'my_info') ?? data;
    const skey = JsonUtil.getStr(info, 'skey', '').trim();
    if (skey.length === 0) {
      out.errorMessage = '登录失败：没有拿到 skey';
      return out;
    }
    const tgtArr = JsonUtil.getArr(data, 'tgtinfo');
    const tgtJson = tgtArr.length > 0 ? JSON.stringify(tgtArr) : null;
    const expNum = JsonUtil.getOptNum(data, 'expires_skey') ?? JsonUtil.getOptNum(info, 'expires_skey');
    out.ok = true;
    out.session = {
      skey: skey,
      name: JsonUtil.getOptStr(info, 'name'),
      studentNumber: JsonUtil.getOptStr(info, 'student_number') ?? studentNumber,
      tgtJson: tgtJson,
      verify: JsonUtil.getOptStr(data, 'verify') ?? JsonUtil.getOptStr(info, 'verify'),
      identity: JsonUtil.getOptStr(info, 'identity'),
      userId: JsonUtil.getOptStr(info, 'user_id'),
      pword: JsonUtil.getOptStr(data, 'pword') ?? JsonUtil.getOptStr(info, 'pword'),
      skeyExpiresHours: expNum !== null && expNum > 0 ? Math.floor(expNum) : null
    };
    return out;
  }
}
