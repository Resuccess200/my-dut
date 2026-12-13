import { fileIo } from '@kit.CoreFileKit';
import { CryptoUtil } from '../utils/CryptoUtil';
import { HttpUtil } from '../utils/HttpUtil';
import { JsonUtil } from '../utils/JsonUtil';
import { KvStore } from '../utils/KvStore';
import { AuthManager } from './AuthManager';
import { normalizeStoreAsset } from './OfficialAppRepository';
import { WhistleHttp } from './WhistleHttp';
import { WhistleSigner } from './WhistleSigner';

const CACHE_FILE = 'gallery_banner_v1.json';

export class GalleryBanner {
  id: string;
  title: string;
  picUri: string;
  url: string;

  constructor(id: string, title: string, picUri: string, url: string) {
    this.id = id;
    this.title = title;
    this.picUri = picUri;
    this.url = url;
  }
}

interface BannerDto {
  id: string;
  title: string;
  pic_uri: string;
  url: string;
}

interface BannerCacheDto {
  entries: BannerDto[];
}

export class GalleryRepository {
  private static cachePath(): string {
    const dir = KvStore.filesDir();
    return dir.length > 0 ? `${dir}/${CACHE_FILE}` : '';
  }

  private static readCache(): GalleryBanner[] | null {
    const path = GalleryRepository.cachePath();
    if (path.length === 0) {
      return null;
    }
    try {
      if (!fileIo.accessSync(path)) {
        return null;
      }
      const obj = JsonUtil.parseObj(fileIo.readTextSync(path));
      const arr = JsonUtil.getArr(obj, 'entries');
      const out: GalleryBanner[] = [];
      for (let i = 0; i < arr.length; i++) {
        const o = JsonUtil.asObj(arr[i]);
        const pic = JsonUtil.getStr(o, 'pic_uri', '').trim();
        if (o && pic.length > 0) {
          out.push(new GalleryBanner(
            JsonUtil.getStr(o, 'id', `${i}`),
            JsonUtil.getStr(o, 'title', ''),
            pic,
            JsonUtil.getStr(o, 'url', '')
          ));
        }
      }
      return out.length > 0 ? out : null;
    } catch (_e) {
      return null;
    }
  }

  private static saveCache(list: GalleryBanner[]): void {
    const path = GalleryRepository.cachePath();
    if (path.length === 0) {
      return;
    }
    const tmp = `${path}.tmp`;
    try {
      const dto: BannerCacheDto = {
        entries: list.map((b: GalleryBanner): BannerDto => ({
          id: b.id,
          title: b.title,
          pic_uri: b.picUri,
          url: b.url
        }))
      };
      const bytes = CryptoUtil.utf8ToBytes(JSON.stringify(dto));
      const f = fileIo.openSync(tmp, fileIo.OpenMode.CREATE | fileIo.OpenMode.TRUNC | fileIo.OpenMode.WRITE_ONLY);
      fileIo.writeSync(f.fd, bytes.buffer);
      fileIo.closeSync(f.fd);
      fileIo.renameSync(tmp, path);
    } catch (_e) {
      // ignore
    }
  }

  static async load(force: boolean = false): Promise<GalleryBanner[]> {
    if (!force) {
      const cached = GalleryRepository.readCache();
      if (cached) {
        return cached;
      }
    }
    const verify = AuthManager.verify();
    const skey = AuthManager.skey();
    const webCookie = HttpUtil.getCookie(WhistleHttp.BASE);
    if (!verify && !skey && webCookie.trim().length === 0) {
      return [];
    }
    // 严格保持 commonParams 在前、m/a 在后，否则网关验签会返回 401。
    const params = WhistleHttp.commonParams();
    params.push(['m', 'orginfo']);
    params.push(['a', 'getGallery']);
    const query = WhistleHttp.encode(params);
    const headers: Record<string, string> = {};
    headers['Accept'] = 'application/json';
    headers['User-Agent'] = `Android/${WhistleHttp.osRelease()}`;
    headers['Cookie'] = skey ? `whistlekey=${skey}` : webCookie;
    if (skey) {
      headers['trideskey'] = skey;
    }
    WhistleSigner.apply(headers, query);
    const resp = await HttpUtil.request({
      url: `${WhistleHttp.BASE}?${query}`,
      method: 'GET',
      headers: headers,
      connectTimeout: 8000,
      readTimeout: 10000
    });
    if (resp.code >= 200 && resp.code < 300) {
      const root = JsonUtil.parseObj(resp.body);
      if (root) {
        WhistleSigner.updateServerTime(root);
        if (JsonUtil.getNum(root, 'errcode', 0) === 0 && JsonUtil.getNum(root, 'ret', 0) === 0) {
          const data = JsonUtil.getObj(root, 'data');
          const arr = JsonUtil.getArr(data, 'carousel_gallery');
          const out: GalleryBanner[] = [];
          for (let i = 0; i < arr.length; i++) {
            const o = JsonUtil.asObj(arr[i]);
            const pic = normalizeStoreAsset(JsonUtil.getOptStr(o, 'pic_uri'));
            if (o && pic) {
              out.push(new GalleryBanner(
                JsonUtil.getStr(o, 'id', `${i}`),
                JsonUtil.getStr(o, 'title', ''),
                pic,
                JsonUtil.getStr(o, 'url', '')
              ));
            }
          }
          if (out.length > 0) {
            GalleryRepository.saveCache(out);
            return out;
          }
        }
      }
    }
    return GalleryRepository.readCache() ?? [];
  }
}
