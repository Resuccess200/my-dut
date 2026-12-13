import { scanBarcode, scanCore } from '@kit.ScanKit';
import { vibrator } from '@kit.SensorServiceKit';
import { common } from '@kit.AbilityKit';
import { KvStore } from '../utils/KvStore';

export class ScanOutcome {
  ok: boolean = false;
  rawValue: string = '';
  format: string = 'UNKNOWN';
}

/**
 * 基于 HarmonyOS @kit.ScanKit 的系统扫码封装，替代 Android CameraX + ML Kit ScanActivity。
 */
export class ScanHelper {
  static vibrate(durationMs: number = 60): void {
    try {
      vibrator.startVibration(
        { type: 'time', duration: durationMs },
        { id: 0, usage: 'touch' }
      ).catch(() => {});
    } catch (_e) {
      // ignore
    }
  }

  static async scanQr(uiContext?: common.Context): Promise<ScanOutcome> {
    const out = new ScanOutcome();
    const ctx = uiContext ?? KvStore.context();
    if (!ctx) {
      return out;
    }
    try {
      const options: scanBarcode.ScanOptions = {
        scanTypes: [scanCore.ScanType.QR_CODE, scanCore.ScanType.CODE128_CODE, scanCore.ScanType.EAN13_CODE],
        enableMultiMode: false,
        enableAlbum: true
      };
      const result: scanBarcode.ScanResult = await scanBarcode.startScanForResult(ctx, options);
      if (result && result.originalValue && result.originalValue.trim().length > 0) {
        out.ok = true;
        out.rawValue = result.originalValue;
        if (result.scanType === scanCore.ScanType.QR_CODE) {
          out.format = 'QR_CODE';
        } else if (result.scanType === scanCore.ScanType.CODE128_CODE) {
          out.format = 'CODE_128';
        } else if (result.scanType === scanCore.ScanType.EAN13_CODE) {
          out.format = 'EAN_13';
        }
        ScanHelper.vibrate(60);
      }
    } catch (_e) {
      out.ok = false;
    }
    return out;
  }
}
