import { common } from '@kit.AbilityKit';
import { preferences } from '@kit.ArkData';
import { util } from '@kit.ArkTS';

/**
 * 基于 HarmonyOS Preferences 的轻量持久化封装，对应 Android SharedPreferences。
 * 在 EntryAbility.onCreate 和 FormExtensionAbility 中初始化后即可同步读取、异步落盘。
 */
export class KvStore {
  private static appContext: common.Context | null = null;
  private static stores: Map<string, preferences.Preferences> = new Map<string, preferences.Preferences>();

  static init(context: common.Context): void {
    try {
      KvStore.appContext = context.getApplicationContext();
    } catch (_e) {
      KvStore.appContext = context;
    }
  }

  static context(): common.Context | null {
    return KvStore.appContext;
  }

  /** FormExtensionAbility 跨进程读取前清理内存缓存，确保拿到主进程最新落盘的数据。 */
  static reloadStore(name: string): void {
    KvStore.stores.delete(name);
    const ctx = KvStore.appContext;
    if (!ctx) {
      return;
    }
    try {
      preferences.removePreferencesFromCacheSync(ctx, name);
    } catch (_e) {
      // ignore
    }
  }

  static filesDir(): string {
    return KvStore.appContext ? KvStore.appContext.filesDir : '';
  }

  private static open(name: string): preferences.Preferences | null {
    const existing = KvStore.stores.get(name);
    if (existing) {
      return existing;
    }
    const ctx = KvStore.appContext;
    if (!ctx) {
      return null;
    }
    try {
      const pref = preferences.getPreferencesSync(ctx, { name: name });
      KvStore.stores.set(name, pref);
      return pref;
    } catch (_e) {
      return null;
    }
  }

  static getString(store: string, key: string, defaultValue: string = ''): string {
    const pref = KvStore.open(store);
    if (!pref) {
      return defaultValue;
    }
    try {
      const val = pref.getSync(key, defaultValue);
      return typeof val === 'string' ? val : defaultValue;
    } catch (_e) {
      return defaultValue;
    }
  }

  static getOptString(store: string, key: string): string | null {
    const val = KvStore.getString(store, key, '');
    return val.length > 0 ? val : null;
  }

  static setString(store: string, key: string, value: string | null): void {
    const pref = KvStore.open(store);
    if (!pref) {
      return;
    }
    try {
      if (value === null) {
        pref.deleteSync(key);
      } else {
        pref.putSync(key, value);
      }
      pref.flush().catch(() => {});
    } catch (_e) {
      // 忽略单次落盘异常
    }
  }

  static getBool(store: string, key: string, defaultValue: boolean = false): boolean {
    const pref = KvStore.open(store);
    if (!pref) {
      return defaultValue;
    }
    try {
      const val = pref.getSync(key, defaultValue);
      return typeof val === 'boolean' ? val : defaultValue;
    } catch (_e) {
      return defaultValue;
    }
  }

  static setBool(store: string, key: string, value: boolean): void {
    const pref = KvStore.open(store);
    if (!pref) {
      return;
    }
    try {
      pref.putSync(key, value);
      pref.flush().catch(() => {});
    } catch (_e) {
      // ignore
    }
  }

  static getNumber(store: string, key: string, defaultValue: number = 0): number {
    const pref = KvStore.open(store);
    if (!pref) {
      return defaultValue;
    }
    try {
      const val = pref.getSync(key, defaultValue);
      return typeof val === 'number' ? val : defaultValue;
    } catch (_e) {
      return defaultValue;
    }
  }

  static setNumber(store: string, key: string, value: number): void {
    const pref = KvStore.open(store);
    if (!pref) {
      return;
    }
    try {
      pref.putSync(key, value);
      pref.flush().catch(() => {});
    } catch (_e) {
      // ignore
    }
  }

  static remove(store: string, key: string): void {
    const pref = KvStore.open(store);
    if (!pref) {
      return;
    }
    try {
      pref.deleteSync(key);
      pref.flush().catch(() => {});
    } catch (_e) {
      // ignore
    }
  }

  static clear(store: string): void {
    const pref = KvStore.open(store);
    if (!pref) {
      return;
    }
    try {
      pref.clearSync();
      pref.flush().catch(() => {});
    } catch (_e) {
      // ignore
    }
  }

  /** 替代 Android ANDROID_ID，首次生成随机 16 位十六进制标识并持久化。 */
  static getDeviceId(): string {
    const saved = KvStore.getString('idut_device', 'client_id', '');
    if (saved.length > 0) {
      return saved;
    }
    const generated = util.generateRandomUUID(true).replace(/-/g, '').substring(0, 16);
    KvStore.setString('idut_device', 'client_id', generated);
    return generated;
  }
}
