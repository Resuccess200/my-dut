import { fileIo } from '@kit.CoreFileKit';
import { HttpUtil } from '../utils/HttpUtil';
import { JsonUtil } from '../utils/JsonUtil';
import { KvStore } from '../utils/KvStore';
import { CryptoUtil } from '../utils/CryptoUtil';
import { AuthManager } from './AuthManager';
import { WhistleHttp } from './WhistleHttp';
import { WhistleSigner } from './WhistleSigner';

const CACHE_FILE = 'official_all_services_v2.json';
const PAGE_SIZE = 45;
const MAX_PAGES = 10;

interface QueryVariant {
  listType: string;
  filters: string;
}

const QUERY_VARIANTS: QueryVariant[] = [
  { listType: 'opening', filters: '&type=popularity&category=all' },
  { listType: 'opening', filters: '&type=time&category=all' },
  { listType: 'opening', filters: '' },
  { listType: 'all', filters: '&type=popularity&category=all' }
];

export class OfficialAppEntry {
  appId: string;
  name: string;
  type: string;
  url: string;
  openWith: string | null;
  icon: string | null;
  category: string | null;
  description: string;

  constructor(
    appId: string,
    name: string,
    type: string,
    url: string,
    openWith: string | null,
    icon: string | null,
    category: string | null,
    description: string
  ) {
    this.appId = appId;
    this.name = name;
    this.type = type;
    this.url = url;
    this.openWith = openWith;
    this.icon = icon;
    this.category = category;
    this.description = description;
  }

  typeLabel(): string {
    switch (this.type.toLowerCase()) {
      case 'websso':
        return '网页登录';
      case 'proxy':
        return '代理';
      case 'lightapp':
        return '轻应用';
      case 'native':
        return '原生模块';
      case 'app_center':
        return '应用中心';
      default:
        return this.type.length > 0 ? this.type : '服务';
    }
  }
}

export class OfficialAppResult {
  ok: boolean = false;
  entries: OfficialAppEntry[] = [];
  fromCache: boolean = false;
  savedAt: number = 0;
  message: string = '';
  needLogin: boolean = false;
}

interface PageResult {
  kind: 'ok' | 'need_login' | 'variant_fail';
  entries: OfficialAppEntry[];
  total: number;
}

interface EntryDto {
  app_id: string;
  name: string;
  type: string;
  url: string;
  open_with: string;
  icon: string;
  category: string;
  describe: string;
}

interface CacheFileDto {
  saved_at: number;
  entries: EntryDto[];
}

export function normalizeStoreAsset(raw: string | null): string | null {
  if (!raw || raw.trim().length === 0) {
    return null;
  }
  const v = raw.trim();
  if (v.startsWith('http://') || v.startsWith('https://')) {
    return v;
  }
  if (v.startsWith('//')) {
    return `https:${v}`;
  }
  const stripped = v.replace(/^\/+/, '');
  return `https://store.m.dlut.edu.cn/${stripped}`;
}

export class OfficialAppRepository {
  private static cachePath(): string {
    const dir = KvStore.filesDir();
    return dir.length > 0 ? `${dir}/${CACHE_FILE}` : '';
  }

  static cachedEntries(): OfficialAppEntry[] {
    const cached = OfficialAppRepository.readCache();
    return cached ? cached.entries : [];
  }

  private static readCache(): OfficialAppResult | null {
    const path = OfficialAppRepository.cachePath();
    if (path.length === 0) {
      return null;
    }
    try {
      if (!fileIo.accessSync(path)) {
        return null;
      }
      const raw = fileIo.readTextSync(path);
      const obj = JsonUtil.parseObj(raw);
      if (!obj) {
        return null;
      }
      const arr = JsonUtil.getArr(obj, 'entries');
      const entries: OfficialAppEntry[] = [];
      for (let i = 0; i < arr.length; i++) {
        const item = JsonUtil.asObj(arr[i]);
        const name = JsonUtil.getStr(item, 'name', '').trim();
        if (item && name.length > 0) {
          entries.push(new OfficialAppEntry(
            JsonUtil.getStr(item, 'app_id', ''),
            name,
            JsonUtil.getStr(item, 'type', ''),
            JsonUtil.getStr(item, 'url', ''),
            JsonUtil.getOptStr(item, 'open_with'),
            JsonUtil.getOptStr(item, 'icon'),
            JsonUtil.getOptStr(item, 'category'),
            JsonUtil.getStr(item, 'describe', '')
          ));
        }
      }
      if (entries.length === 0) {
        return null;
      }
      const res = new OfficialAppResult();
      res.ok = true;
      res.entries = entries;
      res.fromCache = true;
      res.savedAt = JsonUtil.getNum(obj, 'saved_at', 0);
      return res;
    } catch (_e) {
      return null;
    }
  }

  private static saveCache(entries: OfficialAppEntry[], savedAt: number): void {
    const path = OfficialAppRepository.cachePath();
    if (path.length === 0) {
      return;
    }
    const tmp = `${path}.tmp`;
    try {
      const dtos: EntryDto[] = entries.map((e: OfficialAppEntry): EntryDto => ({
        app_id: e.appId,
        name: e.name,
        type: e.type,
        url: e.url,
        open_with: e.openWith ?? '',
        icon: e.icon ?? '',
        category: e.category ?? '',
        describe: e.description
      }));
      const dto: CacheFileDto = { saved_at: savedAt, entries: dtos };
      const bytes = CryptoUtil.utf8ToBytes(JSON.stringify(dto));
      const f = fileIo.openSync(tmp, fileIo.OpenMode.CREATE | fileIo.OpenMode.TRUNC | fileIo.OpenMode.WRITE_ONLY);
      fileIo.writeSync(f.fd, bytes.buffer);
      fileIo.closeSync(f.fd);
      fileIo.renameSync(tmp, path);
    } catch (_e) {
      // ignore cache failure
    }
  }

  private static async fetchPage(variant: QueryVariant, offset: number): Promise<PageResult> {
    const verify = AuthManager.verify();
    const skey = AuthManager.skey();
    const webCookie = HttpUtil.getCookie(WhistleHttp.BASE);
    const query = `m=app&a=opening&offset=${offset}&limit=${PAGE_SIZE}&list_type=${variant.listType}${variant.filters}`;
    const extraParts: string[] = [];
    if (verify) {
      extraParts.push(`verify=${JsonUtil.urlEncodeJava(verify, false)}`);
    }
    extraParts.push('school=dlut&device_type=android&platform=android&uid=0&app_version=3.3.12');
    const aid = AuthManager.userId();
    if (aid) {
      extraParts.push(`aid=${JsonUtil.urlEncodeJava(aid, false)}`);
    }
    extraParts.push('city_id=10');
    extraParts.push(`identity=${JsonUtil.urlEncodeJava(AuthManager.identity() ?? 'student', false)}`);
    extraParts.push('stu_identity=');
    const stu = AuthManager.studentNumber();
    if (stu) {
      extraParts.push(`student_number=${JsonUtil.urlEncodeJava(stu, false)}`);
    }
    const fullQuery = `${query}&${extraParts.join('&')}`;
    const headers: Record<string, string> = {};
    headers['Accept'] = 'application/json';
    headers['User-Agent'] = `Android/${WhistleHttp.osRelease()}`;
    headers['Cookie'] = skey ? `whistlekey=${skey}` : webCookie;
    if (skey) {
      headers['trideskey'] = skey;
    }
    WhistleSigner.apply(headers, fullQuery);

    const resp = await HttpUtil.request({
      url: `${WhistleHttp.BASE}?${fullQuery}`,
      method: 'GET',
      headers: headers,
      connectTimeout: 8000,
      readTimeout: 10000
    });
    if (resp.code === 401 || resp.code === 403) {
      return { kind: 'need_login', entries: [], total: -1 };
    }
    if (resp.code < 200 || resp.code >= 300) {
      return { kind: 'variant_fail', entries: [], total: -1 };
    }
    const root = JsonUtil.parseObj(resp.body);
    if (!root) {
      return { kind: 'variant_fail', entries: [], total: -1 };
    }
    WhistleSigner.updateServerTime(root);
    const errcode = JsonUtil.getNum(root, 'errcode', 0);
    if (errcode !== 0) {
      const errmsg = JsonUtil.getStr(root, 'errmsg', '').toLowerCase();
      if (errcode === 10000 || errcode === 10001 || errmsg.indexOf('verify') >= 0) {
        return { kind: 'need_login', entries: [], total: -1 };
      }
      return { kind: 'variant_fail', entries: [], total: -1 };
    }
    if (JsonUtil.has(root, 'ret') && JsonUtil.getNum(root, 'ret', 0) !== 0) {
      return { kind: 'variant_fail', entries: [], total: -1 };
    }
    const data = JsonUtil.getObj(root, 'data') ?? root;
    let arr = JsonUtil.getArr(data, 'list_data');
    if (arr.length === 0) {
      arr = JsonUtil.getArr(data, 'list');
    }
    if (arr.length === 0) {
      arr = JsonUtil.getArr(data, 'apps');
    }
    const total = JsonUtil.getNum(data, 'total', -1);
    const entries: OfficialAppEntry[] = [];
    for (let i = 0; i < arr.length; i++) {
      const item = JsonUtil.asObj(arr[i]);
      if (!item) {
        continue;
      }
      const name = (JsonUtil.getOptStr(item, 'app_name') ?? JsonUtil.getOptStr(item, 'name') ?? '').trim();
      if (name.length === 0) {
        continue;
      }
      entries.push(new OfficialAppEntry(
        JsonUtil.getStr(item, 'app_id', ''),
        name,
        JsonUtil.getStr(item, 'type', ''),
        JsonUtil.getOptStr(item, 'url') ?? JsonUtil.getStr(item, 'card_url', ''),
        JsonUtil.getOptStr(item, 'open_with'),
        normalizeStoreAsset(JsonUtil.getOptStr(item, 'icon')),
        JsonUtil.getOptStr(item, 'category'),
        JsonUtil.getStr(item, 'describe', '')
      ));
    }
    return { kind: 'ok', entries: entries, total: total };
  }

  static async load(force: boolean = false): Promise<OfficialAppResult> {
    if (!force) {
      const cached = OfficialAppRepository.readCache();
      if (cached) {
        return cached;
      }
    }
    const verify = AuthManager.verify();
    const skey = AuthManager.skey();
    const webCookie = HttpUtil.getCookie(WhistleHttp.BASE);
    if (!verify && !skey && webCookie.trim().length === 0) {
      const fail = new OfficialAppResult();
      fail.needLogin = true;
      fail.message = '请先登录，再查看学校下发的原版服务列表。';
      return fail;
    }

    let chosenVariant: QueryVariant | null = null;
    let firstPage: PageResult | null = null;
    let sawNeedLogin = false;
    for (let i = 0; i < QUERY_VARIANTS.length; i++) {
      const page = await OfficialAppRepository.fetchPage(QUERY_VARIANTS[i], 0);
      if (page.kind === 'need_login') {
        sawNeedLogin = true;
        break;
      }
      if (page.kind === 'ok' && page.entries.length > 0) {
        chosenVariant = QUERY_VARIANTS[i];
        firstPage = page;
        break;
      }
    }
    if (sawNeedLogin) {
      const fail = new OfficialAppResult();
      fail.needLogin = true;
      fail.message = '当前登录态拿不到原版服务列表，请退出后使用账号密码重新登录。';
      return fail;
    }
    if (!chosenVariant || !firstPage) {
      const fail = new OfficialAppResult();
      fail.message = '学校服务端这次没有返回服务列表，请稍后重试。';
      return fail;
    }

    const entries: OfficialAppEntry[] = [];
    let currentPage: PageResult = firstPage;
    let offset = 0;
    let pageCount = 0;
    let lastSig = '';
    while (pageCount < MAX_PAGES) {
      const head = currentPage.entries.slice(0, 3).map((e: OfficialAppEntry) => `${e.appId}:${e.name}:${e.url}`).join('|');
      if (head.length > 0 && head === lastSig) {
        break;
      }
      lastSig = head;
      for (let i = 0; i < currentPage.entries.length; i++) {
        entries.push(currentPage.entries[i]);
      }
      if (currentPage.entries.length === 0 ||
        (currentPage.total > 0 && offset + currentPage.entries.length >= currentPage.total) ||
        currentPage.entries.length < PAGE_SIZE) {
        break;
      }
      offset += PAGE_SIZE;
      pageCount += 1;
      currentPage = await OfficialAppRepository.fetchPage(chosenVariant, offset);
      if (currentPage.kind !== 'ok') {
        break;
      }
    }

    const savedAt = Date.now();
    OfficialAppRepository.saveCache(entries, savedAt);
    const out = new OfficialAppResult();
    out.ok = true;
    out.entries = entries;
    out.fromCache = false;
    out.savedAt = savedAt;
    return out;
  }
}
