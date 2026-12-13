import { common, Want } from '@kit.AbilityKit';
import { HttpUtil } from '../utils/HttpUtil';
import { JsonUtil } from '../utils/JsonUtil';
import { KvStore } from '../utils/KvStore';
import { getAppVersionName } from './Diagnostics';

const REPO = 'zhchmmx/my-dut';
const LATEST_API = `https://api.github.com/repos/${REPO}/releases/latest`;
const RELEASES_PAGE = `https://github.com/${REPO}/releases/latest`;
const RELEASES_ATOM = `https://github.com/${REPO}/releases.atom`;
const API_MIRRORS = ['', 'https://gh-proxy.com/', 'https://gh-proxy.org/'];
const ATOM_MIRRORS = ['https://gh-proxy.com/', 'https://gh-proxy.org/', ''];

export const KEY_STORAGE_UPDATE_REV = 'idut_update_rev';

export class UpdateInfo {
  tagName: string;
  version: string;
  releaseNotes: string;
  releaseUrl: string;

  constructor(tagName: string, version: string, releaseNotes: string, releaseUrl: string) {
    this.tagName = tagName;
    this.version = version;
    this.releaseNotes = releaseNotes;
    this.releaseUrl = releaseUrl;
  }
}

export class UpdateUiState {
  kind: 'idle' | 'checking' | 'available' | 'no_update' | 'error' = 'idle';
  info: UpdateInfo | null = null;
  version: string = '';
  message: string = '';
}

function normalizeVersion(raw: string): string {
  let s = raw.trim();
  if (s.startsWith('v') || s.startsWith('V')) {
    s = s.substring(1);
  }
  const dash = s.indexOf('-');
  if (dash >= 0) {
    s = s.substring(0, dash);
  }
  const sp = s.indexOf(' ');
  if (sp >= 0) {
    s = s.substring(0, sp);
  }
  return s.trim();
}

function compareVersions(a: string, b: string): number {
  const pa = normalizeVersion(a).split('.');
  const pb = normalizeVersion(b).split('.');
  const len = Math.max(pa.length, pb.length);
  for (let i = 0; i < len; i++) {
    const na = i < pa.length ? (parseInt(pa[i], 10) || 0) : 0;
    const nb = i < pb.length ? (parseInt(pb[i], 10) || 0) : 0;
    if (na !== nb) {
      return na - nb;
    }
  }
  return 0;
}

export class UpdateManager {
  static dialogState: UpdateUiState = new UpdateUiState();
  static bannerInfo: UpdateInfo | null = null;
  private static checking: boolean = false;

  private static notify(): void {
    const rev = AppStorage.get<number>(KEY_STORAGE_UPDATE_REV) ?? 0;
    AppStorage.setOrCreate<number>(KEY_STORAGE_UPDATE_REV, rev + 1);
  }

  static dismissDialog(): void {
    UpdateManager.dialogState = new UpdateUiState();
    UpdateManager.notify();
  }

  static dismissBanner(): void {
    UpdateManager.bannerInfo = null;
    UpdateManager.notify();
  }

  private static async fetchLatest(): Promise<UpdateInfo | null> {
    for (let i = 0; i < API_MIRRORS.length; i++) {
      const headers: Record<string, string> = {};
      headers['Accept'] = 'application/vnd.github+json';
      headers['User-Agent'] = 'MyDUT';
      const resp = await HttpUtil.request({
        url: `${API_MIRRORS[i]}${LATEST_API}`,
        method: 'GET',
        headers: headers,
        connectTimeout: 12000,
        readTimeout: 18000
      });
      if (resp.code >= 200 && resp.code < 300) {
        const json = JsonUtil.parseObj(resp.body);
        const tag = JsonUtil.getOptStr(json, 'tag_name');
        if (json && tag) {
          const notes = JsonUtil.getOptStr(json, 'body') ?? '新版本已发布。';
          const htmlUrl = JsonUtil.getOptStr(json, 'html_url') ?? RELEASES_PAGE;
          return new UpdateInfo(tag, normalizeVersion(tag), notes, htmlUrl);
        }
      }
    }
    for (let i = 0; i < ATOM_MIRRORS.length; i++) {
      const headers: Record<string, string> = {};
      headers['Accept'] = 'application/atom+xml';
      headers['User-Agent'] = 'MyDUT';
      const resp = await HttpUtil.request({
        url: `${ATOM_MIRRORS[i]}${RELEASES_ATOM}`,
        method: 'GET',
        headers: headers,
        connectTimeout: 12000,
        readTimeout: 18000
      });
      if (resp.code >= 200 && resp.code < 300) {
        const entry = resp.body.match(/<entry>([\s\S]*?)<\/entry>/);
        const title = entry ? entry[1].match(/<title>([\s\S]*?)<\/title>/) : null;
        if (title && title[1].trim().length > 0) {
          const tag = title[1].trim();
          return new UpdateInfo(tag, normalizeVersion(tag), '新版本已发布。', RELEASES_PAGE);
        }
      }
    }
    return null;
  }

  static async check(manual: boolean = false): Promise<void> {
    if (UpdateManager.checking) {
      return;
    }
    UpdateManager.checking = true;
    if (manual) {
      const s = new UpdateUiState();
      s.kind = 'checking';
      UpdateManager.dialogState = s;
      UpdateManager.notify();
    }
    try {
      const latest = await UpdateManager.fetchLatest();
      if (!latest) {
        if (manual) {
          const s = new UpdateUiState();
          s.kind = 'error';
          s.message = '检查更新失败，请检查网络后重试。';
          UpdateManager.dialogState = s;
        }
      } else if (compareVersions(latest.version, getAppVersionName()) > 0) {
        UpdateManager.bannerInfo = latest;
        if (manual) {
          const s = new UpdateUiState();
          s.kind = 'available';
          s.info = latest;
          s.version = latest.version;
          UpdateManager.dialogState = s;
        }
      } else if (manual) {
        const s = new UpdateUiState();
        s.kind = 'no_update';
        s.version = latest.version;
        UpdateManager.dialogState = s;
      }
    } finally {
      UpdateManager.checking = false;
      UpdateManager.notify();
    }
  }

  /** HarmonyOS NEXT 无法安装 Android APK，直接调系统浏览器打开 Release 页面。 */
  static openReleasePage(url: string = RELEASES_PAGE): void {
    const ctx = KvStore.context() as common.UIAbilityContext | null;
    if (!ctx) {
      return;
    }
    const want: Want = {
      action: 'ohos.want.action.viewData',
      entities: ['entity.system.browsable'],
      uri: url
    };
    ctx.startAbility(want).catch(() => {});
  }
}
