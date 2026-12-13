import { CryptoUtil } from '../utils/CryptoUtil';
import { JsonUtil } from '../utils/JsonUtil';

function appendQuery(raw: string, pairs: Array<Array<string>>): string {
  const hashIdx = raw.indexOf('#');
  const base = hashIdx >= 0 ? raw.substring(0, hashIdx) : raw;
  const frag = hashIdx >= 0 ? raw.substring(hashIdx) : '';
  const query = JsonUtil.buildQuery(pairs, false);
  if (query.length === 0) {
    return raw;
  }
  let sep = '&';
  if (base.indexOf('?') < 0) {
    sep = '?';
  } else if (base.endsWith('?') || base.endsWith('&')) {
    sep = '';
  }
  return `${base}${sep}${query}${frag}`;
}

/**
 * 大工体育与健康平台常量与 WebVPN 链接改写（AES-128-CFB）。
 */
export class SportsPlatform {
  static readonly DIRECT_ORIGIN = 'http://202.118.65.138:8081';
  static readonly WEBVPN_ORIGIN = 'https://webvpn.dlut.edu.cn';
  static readonly WEBVPN_LOGIN = 'https://webvpn.dlut.edu.cn/login?cas_login=true';
  static readonly PATH_PHYSIQUE = '/mobile/#/physica';
  static readonly VPN_KEY = 'Wxzxvpn2023key@$';

  static directUrl(path: string): string {
    return `${SportsPlatform.DIRECT_ORIGIN}${path}`;
  }

  static webVpnUrl(path: string): string {
    return SportsPlatform.wrap(SportsPlatform.directUrl(path));
  }

  static isWebVpn(url: string): boolean {
    return url.startsWith(SportsPlatform.WEBVPN_ORIGIN);
  }

  /**
   * 统一生成 WebVPN 下的 mobile-server-config.js 覆写脚本（对齐上游 SportsPlatform.mobileConfigScript）。
   */
  static mobileConfigScript(): string {
    const base = SportsPlatform.wrap(`${SportsPlatform.DIRECT_ORIGIN}/`);
    const base2 = SportsPlatform.wrap(`${SportsPlatform.DIRECT_ORIGIN}/serviceGui/`);
    const ftp = SportsPlatform.wrap('http://202.118.65.138:8000/image');
    return `const serverConfig = { BASE_URL: "${base}", BASE_URL2: "${base2}", BASE_URL_FTP: "${ftp}", BASE_URL_IMG: "${ftp}", VER_CODE: true, MOCK: false, COLLEGE: "DLLG" };`;
  }

  static officialUrl(raw: string, type: string | null, verify: string | null): string {
    if (!verify || verify.trim().length === 0) {
      return raw;
    }
    const low = (type ?? '').toLowerCase();
    if (low === 'websso') {
      return appendQuery(raw, [['ip', 'service.m.dlut.edu.cn'], ['verify', verify]]);
    }
    if (low === 'proxy') {
      return appendQuery(raw, [['token', verify]]);
    }
    return raw;
  }

  static wrap(target: string): string {
    try {
      const m = target.match(/^(https?):\/\/([^\/:?#]+)(?::(\d+))?(\/[^?#]*)?(\?[^#]*)?(#.*)?$/i);
      if (!m) {
        return target;
      }
      const scheme = m[1].toLowerCase();
      const host = m[2];
      const port = m[3] ? parseInt(m[3], 10) : -1;
      const rawPath = m[4] && m[4].length > 0 ? m[4] : '/';
      const rawQuery = m[5] ?? '';
      const rawFrag = m[6] ?? '';
      const padLen = (16 - (host.length % 16)) % 16;
      const paddedHost = host + '0'.repeat(padLen);
      const keyHex = CryptoUtil.bytesToHex(CryptoUtil.utf8ToBytes(SportsPlatform.VPN_KEY), false);
      const cipherHex = CryptoUtil.aes128CfbEncryptHex(SportsPlatform.VPN_KEY, SportsPlatform.VPN_KEY, paddedHost);
      const encryptedHost = keyHex + cipherHex.substring(0, host.length * 2);
      const defaultPort = scheme === 'https' ? 443 : 80;
      const portPart = port > 0 && port !== defaultPort ? `-${port}` : '';
      return `${SportsPlatform.WEBVPN_ORIGIN}/${scheme}${portPart}/${encryptedHost}${rawPath}${rawQuery}${rawFrag}`;
    } catch (_e) {
      return target;
    }
  }
}
