import { OfficialAppEntry } from './OfficialAppRepository';

/**
 * 默认加进服务列表和首页常用服务的学校原版服务定义（对齐上游 v1.9.0+ DefaultOfficialServices）。
 *
 * - keywords：学校「全部服务」列表里可能出现的名字，先按全等匹配，再按包含匹配。
 * - symbolKey：「使用优化图标」打开时使用的鸿蒙系统图标键（对应 CommonViews.moduleSymbol）。
 * - legacyId：改版前自建模块的 id，用于将首页常用服务里的旧入口平滑迁移到原版入口。
 */
export class DefaultOfficialService {
  readonly keywords: string[];
  readonly symbolKey: string;
  readonly legacyId: string | null;

  constructor(keywords: string[], symbolKey: string, legacyId: string | null = null) {
    this.keywords = keywords;
    this.symbolKey = symbolKey;
    this.legacyId = legacyId;
  }

  matches(name: string): boolean {
    return this.pickKeyword(name) !== null;
  }

  private pickKeyword(name: string): string | null {
    const normalized = DefaultOfficialService.normalize(name);
    if (normalized.length === 0) {
      return null;
    }
    for (let i = 0; i < this.keywords.length; i++) {
      if (DefaultOfficialService.normalize(this.keywords[i]) === normalized) {
        return this.keywords[i];
      }
    }
    for (let i = 0; i < this.keywords.length; i++) {
      if (normalized.indexOf(DefaultOfficialService.normalize(this.keywords[i])) >= 0) {
        return this.keywords[i];
      }
    }
    return null;
  }

  /** 从学校列表里挑出这个服务的条目；条目必须带 http 地址。 */
  pickEntry(entries: OfficialAppEntry[]): OfficialAppEntry | null {
    for (let k = 0; k < this.keywords.length; k++) {
      const wanted = DefaultOfficialService.normalize(this.keywords[k]);
      for (let i = 0; i < entries.length; i++) {
        const e = entries[i];
        if (DefaultOfficialService.normalize(e.name) === wanted && e.url.trim().startsWith('http')) {
          return e;
        }
      }
    }
    for (let k = 0; k < this.keywords.length; k++) {
      const wanted = DefaultOfficialService.normalize(this.keywords[k]);
      for (let i = 0; i < entries.length; i++) {
        const e = entries[i];
        if (DefaultOfficialService.normalize(e.name).indexOf(wanted) >= 0 && e.url.trim().startsWith('http')) {
          return e;
        }
      }
    }
    return null;
  }

  static normalize(value: string): string {
    return value
      .replace(/\s+/g, '')
      .replace(/（/g, '(')
      .replace(/）/g, ')')
      .trim();
  }
}

export const DEFAULT_OFFICIAL_SERVICES: DefaultOfficialService[] = [
  new DefaultOfficialService(['智慧学工'], 'graduationcap', 'smart_xuegong'),
  new DefaultOfficialService(['图书借阅'], 'bookmark_book_closed', 'library_borrow'),
  new DefaultOfficialService(['活动报名'], 'ticket_fill', 'activity_signup'),
  new DefaultOfficialService(['智慧图书馆'], 'book_pages', 'smart_library'),
  new DefaultOfficialService(['办事大厅'], 'building', 'ehall'),
  new DefaultOfficialService(['成绩查询', '成绩'], 'doc_text', 'score'),
  new DefaultOfficialService(['大工教务', '教务系统', '教务'], 'school', 'jxgl')
];

export class OptimizedIcons {
  static symbolKeyForName(name: string): string | null {
    if (!name || name.trim().length === 0) {
      return null;
    }
    for (let i = 0; i < DEFAULT_OFFICIAL_SERVICES.length; i++) {
      if (DEFAULT_OFFICIAL_SERVICES[i].matches(name)) {
        return DEFAULT_OFFICIAL_SERVICES[i].symbolKey;
      }
    }
    return null;
  }
}
