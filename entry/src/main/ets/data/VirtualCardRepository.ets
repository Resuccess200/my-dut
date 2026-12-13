import { JsonUtil } from '../utils/JsonUtil';
import { WhistleHttp } from './WhistleHttp';

export class VirtualCardData {
  url: string;
  extra: string | null;

  constructor(url: string, extra: string | null) {
    this.url = url;
    this.extra = extra;
  }
}

export class VirtualPayResult {
  ok: boolean;
  title: string;
  description: string | null;

  constructor(ok: boolean, title: string, description: string | null) {
    this.ok = ok;
    this.title = title;
    this.description = description;
  }
}

export class VirtualCardResult {
  kind: 'ok' | 'need_login' | 'error' = 'error';
  card: VirtualCardData | null = null;
  message: string = '';
}

export class VirtualCardRepository {
  static readonly QR_VALID_SECONDS = 300;

  static async generate(): Promise<VirtualCardResult> {
    const out = new VirtualCardResult();
    const params = WhistleHttp.mergeParams(WhistleHttp.commonParams(), [
      ['m', 'QRCode'],
      ['a', 'generateTimeLimitedStr'],
      ['ver_type', 'myCard']
    ]);
    const resp = await WhistleHttp.call(WhistleHttp.BASE, params, 'GET');
    if (resp.code === -1) {
      out.message = '网络请求失败，请稍后重试';
      return out;
    }
    const json = JsonUtil.parseObj(resp.body);
    if (!json) {
      out.message = `服务器返回异常（HTTP ${resp.code}）`;
      return out;
    }
    const errcode = JsonUtil.getNum(json, 'errcode', -1);
    if (errcode !== 0) {
      if (errcode === 10000 || errcode === 10001 || errcode === 401) {
        out.kind = 'need_login';
        out.message = '虚拟卡需要有效的登录状态，请用学号密码重新登录一次';
      } else {
        out.message = JsonUtil.getOptStr(json, 'errmsg') ?? `生成虚拟卡失败（${errcode}）`;
      }
      return out;
    }
    const data = JsonUtil.getObj(json, 'data');
    if (!data) {
      out.message = '没有拿到二维码数据';
      return out;
    }
    const url = JsonUtil.getStr(data, 'url', '').trim();
    if (url.length === 0) {
      out.message = '二维码内容为空，请稍后重试';
      return out;
    }
    out.kind = 'ok';
    out.card = new VirtualCardData(url, JsonUtil.getOptStr(data, 'eStr'));
    return out;
  }

  static async poll(card: VirtualCardData): Promise<VirtualPayResult | null> {
    const slash = card.url.lastIndexOf('/');
    const qrId = slash >= 0 ? card.url.substring(slash + 1).trim() : card.url.trim();
    if (qrId.length === 0) {
      return null;
    }
    const params = WhistleHttp.mergeParams(WhistleHttp.commonParams(), [
      ['m', 'user'],
      ['a', 'getSchoolCardResult'],
      ['qr_id', qrId]
    ]);
    const resp = await WhistleHttp.call(WhistleHttp.BASE, params, 'GET');
    if (resp.code < 200 || resp.code >= 300) {
      return null;
    }
    const json = JsonUtil.parseObj(resp.body);
    if (!json || JsonUtil.getNum(json, 'errcode', -1) !== 0) {
      return null;
    }
    const data = JsonUtil.getObj(json, 'data');
    if (!data) {
      return null;
    }
    return new VirtualPayResult(
      true,
      JsonUtil.getOptStr(data, 'result') ?? '支付成功',
      JsonUtil.getOptStr(data, 'description')
    );
  }
}
