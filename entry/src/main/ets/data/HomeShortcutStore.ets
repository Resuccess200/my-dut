import { KvStore } from '../utils/KvStore';
import { ModuleCatalog } from './ModuleCatalog';

const PREFS = 'home_shortcuts';
const KEY_IDS = 'ids';
const KEY_SET_FLAG = 'ids_saved';
const KEY_VCARD_MIGRATED = 'vcard_shortcut_migrated';

export const KEY_STORAGE_SHORTCUTS_REV = 'idut_shortcuts_rev';

export class HomeShortcutStore {
  static defaultIds(): string[] {
    return ModuleCatalog.QUICK_ACCESS_IDS.slice();
  }

  static load(): string[] {
    const savedFlag = KvStore.getBool(PREFS, KEY_SET_FLAG, false);
    const raw = KvStore.getString(PREFS, KEY_IDS, '');
    if (!savedFlag && raw.length === 0) {
      return HomeShortcutStore.defaultIds();
    }
    const parts = raw.split(',');
    const out: string[] = [];
    for (let i = 0; i < parts.length; i++) {
      const id = parts[i].trim();
      if (id.length > 0 && out.indexOf(id) < 0) {
        out.push(id);
      }
    }
    if (!KvStore.getBool(PREFS, KEY_VCARD_MIGRATED, false)) {
      KvStore.setBool(PREFS, KEY_VCARD_MIGRATED, true);
      if (out.indexOf('virtual_card') < 0) {
        const insertAt = out.indexOf('ecard') >= 0 ? out.indexOf('ecard') : Math.min(1, out.length);
        out.splice(insertAt, 0, 'virtual_card');
        KvStore.setString(PREFS, KEY_IDS, out.join(','));
      }
    }
    return out;
  }

  static has(id: string): boolean {
    return HomeShortcutStore.load().indexOf(id) >= 0;
  }

  static add(id: string): boolean {
    const clean = id.trim();
    if (clean.length === 0) {
      return false;
    }
    const cur = HomeShortcutStore.load();
    if (cur.indexOf(clean) >= 0) {
      return false;
    }
    cur.push(clean);
    HomeShortcutStore.save(cur);
    return true;
  }

  static remove(id: string): boolean {
    const cur = HomeShortcutStore.load();
    const next = cur.filter((x: string) => x !== id);
    if (next.length === cur.length) {
      return false;
    }
    HomeShortcutStore.save(next);
    return true;
  }

  static save(ids: string[]): void {
    const uniq: string[] = [];
    for (let i = 0; i < ids.length; i++) {
      const id = ids[i].trim();
      if (id.length > 0 && uniq.indexOf(id) < 0) {
        uniq.push(id);
      }
    }
    KvStore.setBool(PREFS, KEY_SET_FLAG, true);
    KvStore.setString(PREFS, KEY_IDS, uniq.join(','));
    const rev = AppStorage.get<number>(KEY_STORAGE_SHORTCUTS_REV) ?? 0;
    AppStorage.setOrCreate<number>(KEY_STORAGE_SHORTCUTS_REV, rev + 1);
  }
}
