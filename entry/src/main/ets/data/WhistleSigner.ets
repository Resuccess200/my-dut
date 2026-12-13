import { systemDateTime } from '@kit.BasicServicesKit';
import { util } from '@kit.ArkTS';
import { CryptoUtil } from '../utils/CryptoUtil';
import { JsonRecord, JsonUtil } from '../utils/JsonUtil';

const SIGN_KEY_B64 =
  'MFwwDQYJKoZIhvcNAQEBBQADSwAwSAJBAK6MFlsZVUZkfIqXK34Yp9feL+RQBwc5' +
  'SpFDV7UlTyTk+H/1dp6rQ+R8jtv4JIODGZO4B0C/dVjSKdbiQKMGskcCAwEAAQ==';
const ALNUM = '0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ';
const SPECIAL = '~;<@#:>%^';

function elapsedSeconds(): number {
  try {
    return Math.floor(systemDateTime.getUptime(systemDateTime.TimeType.STARTUP, false) / 1000);
  } catch (_e) {
    return Math.floor(Date.now() / 1000);
  }
}

function randInt(minInclusive: number, maxExclusive: number): number {
  return minInclusive + Math.floor(Math.random() * (maxExclusive - minInclusive));
}

function randomA(): string {
  while (true) {
    const total = randInt(7, 13);
    const specials = randInt(1, total + 1);
    const chars: string[] = [];
    for (let i = 0; i < total - specials; i++) {
      chars.push(ALNUM.charAt(randInt(0, ALNUM.length)));
    }
    for (let i = 0; i < specials; i++) {
      chars.push(SPECIAL.charAt(randInt(0, SPECIAL.length)));
    }
    for (let i = chars.length - 1; i > 0; i--) {
      const j = randInt(0, i + 1);
      const tmp = chars[i];
      chars[i] = chars[j];
      chars[j] = tmp;
    }
    const candidate = chars.join('');
    let hasSpecial = false;
    for (let i = 0; i < candidate.length; i++) {
      if (SPECIAL.indexOf(candidate.charAt(i)) >= 0) {
        hasSpecial = true;
        break;
      }
    }
    if (hasSpecial) {
      return candidate;
    }
  }
}

function mutateA(a: string): string {
  const chars: string[] = [];
  for (let i = 0; i < a.length; i++) {
    if (i % 2 === 1) {
      chars.push(SIGN_KEY_B64.charAt(a.charCodeAt(i) % 128));
    } else {
      chars.push(a.charAt(i));
    }
  }
  return chars.join('');
}

function normalizeRawParams(value: string): string {
  return value.replace(/\+/g, '%20').replace(/\*/g, '%2A').replace(/\./g, '%2E');
}

/**
 * 复刻 i大工 锐捷 Whistle 网关请求签名（HmacSHA256）。
 */
export class WhistleSigner {
  private static serverTimestamp: number = 0;
  private static systemClockTimestamp: number = 0;

  static apply(headers: Record<string, string>, rawParams: string): void {
    const nonce = util.generateRandomUUID(true).replace(/-/g, '').toLowerCase();
    const now = Math.floor(Date.now() / 1000);
    const elapsed = elapsedSeconds();
    const timestamp = (WhistleSigner.serverTimestamp <= 0 || elapsed < WhistleSigner.systemClockTimestamp)
      ? now
      : WhistleSigner.serverTimestamp + (elapsed - WhistleSigner.systemClockTimestamp);
    const localTimestamp =
      `${WhistleSigner.serverTimestamp}-${elapsed}-${WhistleSigner.systemClockTimestamp}-${Math.floor(Date.now() / 1000)}-${timestamp}`;
    const a = randomA();
    const signKey = mutateA(a);
    const signInput = `${normalizeRawParams(rawParams)}&timestamp=${timestamp}&nonce=${nonce}`;
    const sign = CryptoUtil.hmacSha256Hex(signKey, signInput, false);

    headers['nonce'] = nonce;
    headers['timestamp'] = `${timestamp}`;
    headers['local_timestamp'] = localTimestamp;
    headers['version'] = '0.1.0';
    headers['a'] = a;
    headers['sign'] = sign;
  }

  static updateServerTime(json: JsonRecord | null): void {
    const millis = JsonUtil.getNum(json, 'timestamp', 0);
    if (millis > 0) {
      WhistleSigner.serverTimestamp = Math.floor(millis / 1000);
      WhistleSigner.systemClockTimestamp = elapsedSeconds();
    }
  }
}
