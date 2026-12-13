import { CryptoUtil } from '../utils/CryptoUtil';
import { JsonUtil } from '../utils/JsonUtil';
import { KvStore } from '../utils/KvStore';
import { CampusModule, ModuleCatalog, ModuleCategory, ModuleOrigin } from './ModuleCatalog';
import { OfficialAppEntry } from './OfficialAppRepository';

const PREFS = 'official_service_entries';
const KEY_ENTRIES = 'entries';
const ID_PREFIX = 'official_';

export const KEY_STORAGE_OFFICIAL_REV = 'idut_official_rev';

interface StoredOfficialDto {
  id: string;
  name: string;
  description: string;
  url: string;
  type: string;
  app_id: string;
  icon_url: string;
  origin: string;
}

export class OfficialServiceStore {
  static idFor(entry: OfficialAppEntry): string {
    const seed = entry.appId.trim() || entry.url.trim() || entry.name.trim();
    const hex = CryptoUtil.md5Hex(seed, false);
    return `${ID_PREFIX}${hex.substring(0, 8)}-${hex.substring(8, 12)}-${hex.substring(12, 16)}-${hex.substring(16, 20)}-${hex.substring(20, 32)}`;
  }

  private static readRaw(): StoredOfficialDto[] {
    const arr = JsonUtil.parseArr(KvStore.getString(PREFS, KEY_ENTRIES, ''));
    if (!arr) {
      return [];
    }
    const out: StoredOfficialDto[] = [];
    for (let i = 0; i < arr.length; i++) {
      const o = JsonUtil.asObj(arr[i]);
      if (!o) {
        continue;
      }
      const id = JsonUtil.getStr(o, 'id', '').trim();
      const name = JsonUtil.getStr(o, 'name', '').trim();
      const url = JsonUtil.getStr(o, 'url', '').trim();
      if (id.length === 0 || name.length === 0 || !url.startsWith('http')) {
        continue;
      }
      // 强制校验 id 前缀且不撞上自建模块 id，杜绝脏数据冒充自建或把自建标成原版
      if (!id.startsWith(ID_PREFIX) || ModuleCatalog.byId(id) !== null) {
        continue;
      }
      out.push({
        id: id,
        name: name,
        description: JsonUtil.getStr(o, 'description', ''),
        url: url,
        type: JsonUtil.getStr(o, 'type', ''),
        app_id: JsonUtil.getStr(o, 'app_id', ''),
        icon_url: JsonUtil.getStr(o, 'icon_url', ''),
        origin: ModuleOrigin.OFFICIAL
      });
    }
    return out;
  }

  private static writeRaw(items: StoredOfficialDto[]): void {
    KvStore.setString(PREFS, KEY_ENTRIES, JSON.stringify(items));
    const rev = AppStorage.get<number>(KEY_STORAGE_OFFICIAL_REV) ?? 0;
    AppStorage.setOrCreate<number>(KEY_STORAGE_OFFICIAL_REV, rev + 1);
  }

  static load(): CampusModule[] {
    const raw = OfficialServiceStore.readRaw();
    return raw.map((d: StoredOfficialDto) => new CampusModule(
      d.id,
      d.name,
      d.description.trim().length > 0 ? d.description : '原版服务入口',
      d.url,
      ModuleCategory.CAMPUS,
      d.type.toLowerCase() === 'native' ? 'square_grid_2x2' : 'globe',
      true,
      false,
      '原版',
      d.icon_url.length > 0 ? d.icon_url : null,
      d.type.length > 0 ? d.type : null,
      d.app_id.length > 0 ? d.app_id : null,
      ModuleOrigin.OFFICIAL
    ));
  }

  static addedIds(): Set<string> {
    const set: Set<string> = new Set<string>();
    const raw = OfficialServiceStore.readRaw();
    for (let i = 0; i < raw.length; i++) {
      set.add(raw[i].id);
    }
    return set;
  }

  static add(entry: OfficialAppEntry): boolean {
    const url = entry.url.trim();
    if (!url.startsWith('http')) {
      return false;
    }
    const id = OfficialServiceStore.idFor(entry);
    const raw = OfficialServiceStore.readRaw();
    for (let i = 0; i < raw.length; i++) {
      if (raw[i].id === id) {
        return false;
      }
    }
    raw.push({
      id: id,
      name: entry.name,
      description: entry.description,
      url: url,
      type: entry.type,
      app_id: entry.appId,
      icon_url: entry.icon ?? '',
      origin: ModuleOrigin.OFFICIAL
    });
    OfficialServiceStore.writeRaw(raw);
    return true;
  }

  static remove(id: string): boolean {
    const raw = OfficialServiceStore.readRaw();
    const next = raw.filter((d: StoredOfficialDto) => d.id !== id);
    if (next.length === raw.length) {
      return false;
    }
    OfficialServiceStore.writeRaw(next);
    return true;
  }
}
