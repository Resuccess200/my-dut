import { KvStore } from '../utils/KvStore';
import { DEFAULT_OFFICIAL_SERVICES, DefaultOfficialService } from './DefaultOfficialServices';
import { HomeShortcutStore } from './HomeShortcutStore';
import { CampusModule } from './ModuleCatalog';
import { OfficialAppEntry, OfficialAppRepository } from './OfficialAppRepository';
import { OfficialServiceStore } from './OfficialServiceStore';

const PREFS = 'official_service_bootstrap';
// v2：将智慧学工/图书借阅/活动报名/智慧图书馆/办事大厅/成绩查询/大工教务统一为学校原版入口，老用户自动补一次。
const KEY_DONE = 'done_v2';
const KEY_HOME_DONE = 'home_done_v2';

interface MatchedPair {
  service: DefaultOfficialService;
  module: CampusModule;
}

/**
 * 默认原版服务自动补入器（对齐上游 OfficialServiceBootstrap）。
 *
 * 只在第一次拿到学校完整服务列表时自动补一次；用户之后手动移除不再反复塞回。
 */
export class OfficialServiceBootstrap {
  static isDone(): boolean {
    return KvStore.getBool(PREFS, KEY_DONE, false);
  }

  /** 启动时先用本地缓存补，不阻塞首屏；缓存里没有就等联网拉全后再补。 */
  static seedFromCache(): number {
    return OfficialServiceBootstrap.seed(OfficialAppRepository.cachedEntries(), false);
  }

  static seed(entries: OfficialAppEntry[], markDone: boolean = true): number {
    let added = 0;
    if (entries.length > 0) {
      if (!KvStore.getBool(PREFS, KEY_DONE, false)) {
        for (let i = 0; i < DEFAULT_OFFICIAL_SERVICES.length; i++) {
          const entry = DEFAULT_OFFICIAL_SERVICES[i].pickEntry(entries);
          if (entry && OfficialServiceStore.add(entry)) {
            added += 1;
          }
        }
        if (markDone) {
          KvStore.setBool(PREFS, KEY_DONE, true);
        }
      }
    }
    if (OfficialServiceBootstrap.seedHomeShortcuts(KvStore.getBool(PREFS, KEY_DONE, false)) > 0) {
      added += 1;
    }
    return added;
  }

  /**
   * 将默认原版服务补进首页常用服务，并把旧自建 id（score/jxgl/ehall/smart_library 等）
   * 替换成对应的原版入口；只有完整服务端列表确认后才置位锁定。
   */
  static seedHomeShortcuts(commitDone: boolean = true): number {
    if (KvStore.getBool(PREFS, KEY_HOME_DONE, false)) {
      return 0;
    }
    const modules = OfficialServiceStore.load();
    const matched: MatchedPair[] = [];
    for (let i = 0; i < DEFAULT_OFFICIAL_SERVICES.length; i++) {
      const svc = DEFAULT_OFFICIAL_SERVICES[i];
      for (let j = 0; j < modules.length; j++) {
        if (svc.matches(modules[j].name)) {
          matched.push({ service: svc, module: modules[j] });
          break;
        }
      }
    }
    if (matched.length === 0) {
      return 0;
    }

    const legacyIds: Set<string> = new Set<string>();
    for (let i = 0; i < matched.length; i++) {
      const lid = matched[i].service.legacyId;
      if (lid && lid.length > 0) {
        legacyIds.add(lid);
      }
    }

    const current = HomeShortcutStore.load();
    const next: string[] = [];
    for (let i = 0; i < current.length; i++) {
      const id = current[i];
      if (!legacyIds.has(id) && next.indexOf(id) < 0) {
        next.push(id);
      }
    }
    for (let i = 0; i < matched.length; i++) {
      const mid = matched[i].module.id;
      if (next.indexOf(mid) < 0) {
        next.push(mid);
      }
    }

    let changed = next.length !== current.length;
    if (!changed) {
      for (let i = 0; i < next.length; i++) {
        if (next[i] !== current[i]) {
          changed = true;
          break;
        }
      }
    }
    if (changed) {
      HomeShortcutStore.save(next);
    }
    if (commitDone) {
      KvStore.setBool(PREFS, KEY_HOME_DONE, true);
    }
    return changed ? 1 : 0;
  }
}
