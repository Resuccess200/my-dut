import { HttpUtil } from '../utils/HttpUtil';
import { JsonUtil } from '../utils/JsonUtil';
import { KvStore } from '../utils/KvStore';
import { AuthManager } from './AuthManager';
import { WhistleHttp } from './WhistleHttp';
import { WhistleSigner } from './WhistleSigner';

const PREFS_PREFIX = 'official_app_';

export class SchoolAppEntry {
  name: string;
  type: string;
  url: string;
  openWith: string | null;
  appId: string;

  constructor(name: string, type: string, url: string, openWith: string | null, appId: string) {
    this.name = name;
    this.type = type;
    this.url = url;
    this.openWith = openWith;
    this.appId = appId;
  }
}

export class SchoolAppRepository {
  static readonly SPORTS_CACHE = 'sports_official_app';
  static readonly SPORTS_KEYWORDS: string[] = ['体质', '体育', '健身', '校园跑', '运动'];

  private static storeName(cacheKey: string): string {
    return cacheKey === SchoolAppRepository.SPORTS_CACHE ? SchoolAppRepository.SPORTS_CACHE : `${PREFS_PREFIX}${cacheKey}`;
  }

  static cached(cacheKey: string = SchoolAppRepository.SPORTS_CACHE): SchoolAppEntry | null {
    const store = SchoolAppRepository.storeName(cacheKey);
    const url = KvStore.getString(store, 'url', '').trim();
    if (!url.startsWith('http')) {
      return null;
    }
    return new SchoolAppEntry(
      KvStore.getString(store, 'name', ''),
      KvStore.getString(store, 'type', ''),
      url,
      KvStore.getOptString(store, 'open_with'),
      KvStore.getString(store, 'app_id', '')
    );
  }

  private static save(entry: SchoolAppEntry, cacheKey: string): void {
    const store = SchoolAppRepository.storeName(cacheKey);
    KvStore.setString(store, 'name', entry.name);
    KvStore.setString(store, 'type', entry.type);
    KvStore.setString(store, 'url', entry.url);
    KvStore.setString(store, 'open_with', entry.openWith);
    KvStore.setString(store, 'app_id', entry.appId);
  }

  static async resolve(
    keywords: string[] = SchoolAppRepository.SPORTS_KEYWORDS,
    cacheKey: string = SchoolAppRepository.SPORTS_CACHE,
    force: boolean = false
  ): Promise<SchoolAppEntry | null> {
    if (!force) {
      const hit = SchoolAppRepository.cached(cacheKey);
      if (hit) {
        return hit;
      }
    }
    const verify = AuthManager.verify();
    if (!verify) {
      return null;
    }
    const queries: string[] = [];
    const k4 = keywords.slice(0, 4);
    for (let i = 0; i < k4.length; i++) {
      queries.push(`m=app&a=search&name=${JsonUtil.urlEncodeJava(k4[i], false)}&list_type=opening`);
    }
    const k2 = keywords.slice(0, 2);
    for (let i = 0; i < k2.length; i++) {
      queries.push(`m=app&a=search&name=${JsonUtil.urlEncodeJava(k2[i], false)}&list_type=all`);
    }
    queries.push('m=app&a=opening&offset=0&limit=100&list_type=opening');

    for (let i = 0; i < queries.length; i++) {
      const entries = await SchoolAppRepository.fetch(queries[i], verify);
      const picked = SchoolAppRepository.pick(entries, keywords);
      if (picked) {
        SchoolAppRepository.save(picked, cacheKey);
        return picked;
      }
    }
    return null;
  }

  private static pick(entries: SchoolAppEntry[], keywords: string[]): SchoolAppEntry | null {
    for (let k = 0; k < keywords.length; k++) {
      const kw = keywords[k];
      for (let i = 0; i < entries.length; i++) {
        if (entries[i].name === kw && entries[i].url.startsWith('http')) {
          return entries[i];
        }
      }
    }
    for (let k = 0; k < keywords.length; k++) {
      const kw = keywords[k];
      for (let i = 0; i < entries.length; i++) {
        if (entries[i].name.indexOf(kw) >= 0 && entries[i].url.startsWith('http')) {
          return entries[i];
        }
      }
    }
    return null;
  }

  private static async fetch(query: string, verify: string): Promise<SchoolAppEntry[]> {
    const extraParts: string[] = [
      `verify=${JsonUtil.urlEncodeJava(verify, false)}`,
      'school=dlut&device_type=android&platform=android&uid=0&app_version=3.3.12'
    ];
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
    const skey = AuthManager.skey();
    const headers: Record<string, string> = {};
    headers['Accept'] = 'application/json';
    headers['User-Agent'] = `Android/${WhistleHttp.osRelease()}`;
    if (skey) {
      headers['Cookie'] = `whistlekey=${skey}`;
      headers['trideskey'] = skey;
    }
    WhistleSigner.apply(headers, fullQuery);
    const resp = await HttpUtil.request({
      url: `${WhistleHttp.BASE}?${fullQuery}`,
      method: 'GET',
      headers: headers,
      connectTimeout: 7000,
      readTimeout: 8000
    });
    if (resp.code < 200 || resp.code >= 300) {
      return [];
    }
    const root = JsonUtil.parseObj(resp.body);
    if (!root) {
      return [];
    }
    WhistleSigner.updateServerTime(root);
    if (JsonUtil.getNum(root, 'ret', 0) !== 0 || JsonUtil.getNum(root, 'errcode', 0) !== 0) {
      return [];
    }
    const data = JsonUtil.getObj(root, 'data') ?? root;
    let arr = JsonUtil.getArr(data, 'list_data');
    if (arr.length === 0) {
      arr = JsonUtil.getArr(data, 'list');
    }
    if (arr.length === 0) {
      arr = JsonUtil.getArr(data, 'apps');
    }
    const out: SchoolAppEntry[] = [];
    for (let i = 0; i < arr.length; i++) {
      const o = JsonUtil.asObj(arr[i]);
      if (!o) {
        continue;
      }
      const name = (JsonUtil.getOptStr(o, 'app_name') ?? JsonUtil.getOptStr(o, 'name') ?? '').trim();
      const target = (JsonUtil.getOptStr(o, 'url') ?? JsonUtil.getStr(o, 'card_url', '')).trim();
      if (name.length > 0 && target.startsWith('http')) {
        out.push(new SchoolAppEntry(
          name,
          JsonUtil.getStr(o, 'type', ''),
          target,
          JsonUtil.getOptStr(o, 'open_with'),
          JsonUtil.getStr(o, 'app_id', '')
        ));
      }
    }
    return out;
  }
}
