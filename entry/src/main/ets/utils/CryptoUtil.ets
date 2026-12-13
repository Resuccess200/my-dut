import { cryptoFramework } from '@kit.CryptoArchitectureKit';
import { util } from '@kit.ArkTS';

const textEncoder = new util.TextEncoder();
const textDecoder = util.TextDecoder.create('utf-8', { ignoreBOM: true });
const base64Helper = new util.Base64Helper();

/**
 * 常用编码与摘要/加密封装，基于 @kit.CryptoArchitectureKit 与 @kit.ArkTS。
 */
export class CryptoUtil {
  static utf8ToBytes(text: string): Uint8Array {
    return textEncoder.encodeInto(text);
  }

  static bytesToUtf8(bytes: Uint8Array): string {
    return textDecoder.decodeToString(bytes);
  }

  static base64Encode(bytes: Uint8Array): string {
    return base64Helper.encodeToStringSync(bytes);
  }

  static base64Decode(b64: string): Uint8Array {
    const cleaned = b64.replace(/\s+/g, '');
    return base64Helper.decodeSync(cleaned);
  }

  static bytesToHex(bytes: Uint8Array, upper: boolean = false): string {
    const hexChars = upper ? '0123456789ABCDEF' : '0123456789abcdef';
    let out = '';
    for (let i = 0; i < bytes.length; i++) {
      const b = bytes[i];
      out += hexChars.charAt((b >> 4) & 0x0f);
      out += hexChars.charAt(b & 0x0f);
    }
    return out;
  }

  static hexToBytes(hex: string): Uint8Array {
    const clean = hex.trim();
    const len = Math.floor(clean.length / 2);
    const out = new Uint8Array(len);
    for (let i = 0; i < len; i++) {
      out[i] = parseInt(clean.substring(i * 2, i * 2 + 2), 16) & 0xff;
    }
    return out;
  }

  static digestHex(alg: string, text: string, upper: boolean = false): string {
    return CryptoUtil.digestBytesHex(alg, CryptoUtil.utf8ToBytes(text), upper);
  }

  static digestBytesHex(alg: string, data: Uint8Array, upper: boolean = false): string {
    const md = cryptoFramework.createMd(alg);
    md.updateSync({ data: data });
    const result = md.digestSync();
    return CryptoUtil.bytesToHex(result.data, upper);
  }

  static md5Hex(text: string, upper: boolean = false): string {
    return CryptoUtil.digestHex('MD5', text, upper);
  }

  static sha1Hex(text: string, upper: boolean = false): string {
    return CryptoUtil.digestHex('SHA1', text, upper);
  }

  static sha256Hex(text: string, upper: boolean = false): string {
    return CryptoUtil.digestHex('SHA256', text, upper);
  }

  static hmacBytes(mdAlg: string, keyBytes: Uint8Array, dataBytes: Uint8Array): Uint8Array {
    const symGen = cryptoFramework.createSymKeyGenerator('HMAC');
    const symKey = symGen.convertKeySync({ data: keyBytes });
    const mac = cryptoFramework.createMac(mdAlg);
    mac.initSync(symKey);
    mac.updateSync({ data: dataBytes });
    return mac.doFinalSync().data;
  }

  static hmacSha256Hex(key: string, data: string, upper: boolean = false): string {
    const bytes = CryptoUtil.hmacBytes('SHA256', CryptoUtil.utf8ToBytes(key), CryptoUtil.utf8ToBytes(data));
    return CryptoUtil.bytesToHex(bytes, upper);
  }

  static hmacSha256Base64(key: string, data: string): string {
    const bytes = CryptoUtil.hmacBytes('SHA256', CryptoUtil.utf8ToBytes(key), CryptoUtil.utf8ToBytes(data));
    return CryptoUtil.base64Encode(bytes);
  }

  /** X.509 SPKI Base64 公钥 RSA/ECB/PKCS1Padding 加密，返回无换行 Base64。 */
  static rsaEncryptPkcs1Base64(spkiBase64: string, plaintext: string): string {
    const keyBytes = CryptoUtil.base64Decode(spkiBase64);
    const keyAlg = keyBytes.length >= 250 ? 'RSA2048' : 'RSA1024';
    const generator = cryptoFramework.createAsyKeyGenerator(keyAlg);
    const keyPair = generator.convertKeySync({ data: keyBytes }, null);
    const cipher = cryptoFramework.createCipher(`${keyAlg}|PKCS1`);
    cipher.initSync(cryptoFramework.CryptoMode.ENCRYPT_MODE, keyPair.pubKey, null);
    const encrypted = cipher.doFinalSync({ data: CryptoUtil.utf8ToBytes(plaintext) });
    return CryptoUtil.base64Encode(encrypted.data);
  }

  /** AES-ECB/CBC PKCS7 加密（返回 Hex 或 Base64）。 */
  static aesEncrypt(
    keyBytes: Uint8Array,
    plainBytes: Uint8Array,
    mode: 'ECB' | 'CBC',
    ivBytes?: Uint8Array
  ): Uint8Array {
    const bits = keyBytes.length === 32 ? 256 : (keyBytes.length === 24 ? 192 : 128);
    const symGen = cryptoFramework.createSymKeyGenerator(`AES${bits}`);
    const symKey = symGen.convertKeySync({ data: keyBytes });
    const cipher = cryptoFramework.createCipher(`AES${bits}|${mode}|PKCS7`);
    if (mode === 'CBC' && ivBytes) {
      const ivSpec: cryptoFramework.IvParamsSpec = {
        algName: 'IvParamsSpec',
        iv: { data: ivBytes }
      };
      cipher.initSync(cryptoFramework.CryptoMode.ENCRYPT_MODE, symKey, ivSpec);
    } else {
      cipher.initSync(cryptoFramework.CryptoMode.ENCRYPT_MODE, symKey, null);
    }
    return cipher.doFinalSync({ data: plainBytes }).data;
  }

  /** AES-ECB/CBC PKCS7 解密。 */
  static aesDecrypt(
    keyBytes: Uint8Array,
    cipherBytes: Uint8Array,
    mode: 'ECB' | 'CBC',
    ivBytes?: Uint8Array
  ): Uint8Array {
    const bits = keyBytes.length === 32 ? 256 : (keyBytes.length === 24 ? 192 : 128);
    const symGen = cryptoFramework.createSymKeyGenerator(`AES${bits}`);
    const symKey = symGen.convertKeySync({ data: keyBytes });
    const cipher = cryptoFramework.createCipher(`AES${bits}|${mode}|PKCS7`);
    if (mode === 'CBC' && ivBytes) {
      const ivSpec: cryptoFramework.IvParamsSpec = {
        algName: 'IvParamsSpec',
        iv: { data: ivBytes }
      };
      cipher.initSync(cryptoFramework.CryptoMode.DECRYPT_MODE, symKey, ivSpec);
    } else {
      cipher.initSync(cryptoFramework.CryptoMode.DECRYPT_MODE, symKey, null);
    }
    return cipher.doFinalSync({ data: cipherBytes }).data;
  }

  /** AES-128-CFB NoPadding（用于部分 WebVPN 链接编码）。 */
  static aes128CfbEncryptHex(keyText: string, ivText: string, plainText: string): string {
    const symGen = cryptoFramework.createSymKeyGenerator('AES128');
    const symKey = symGen.convertKeySync({ data: CryptoUtil.utf8ToBytes(keyText) });
    const cipher = cryptoFramework.createCipher('AES128|CFB128|NoPadding');
    const ivSpec: cryptoFramework.IvParamsSpec = {
      algName: 'IvParamsSpec',
      iv: { data: CryptoUtil.utf8ToBytes(ivText) }
    };
    cipher.initSync(cryptoFramework.CryptoMode.ENCRYPT_MODE, symKey, ivSpec);
    const out = cipher.doFinalSync({ data: CryptoUtil.utf8ToBytes(plainText) });
    return CryptoUtil.bytesToHex(out.data, false);
  }
}
