import { util } from '@kit.ArkTS';
import { HttpUtil } from '../utils/HttpUtil';
import { JsonRecord, JsonUtil } from '../utils/JsonUtil';
import { KvStore } from '../utils/KvStore';
import { AppSettings } from './AppSettings';
import { AuthManager } from './AuthManager';
import { WhistleHttp } from './WhistleHttp';
import { WhistleSigner } from './WhistleSigner';

export const KEY_STORAGE_UNREAD = 'idut_unread_count';

const PREFS = 'message_center_cache';
const KEY_MESSAGES = 'messages';
const KEY_MESSAGES_ACCOUNT = 'messages_account';
const KEY_CLIENT_ID = 'client_id';
const KEY_CLIENT_REGISTERED = 'client_registered';
const KEY_CLIENT_ACCOUNT = 'client_account';
const KEY_INITIALIZED = 'initialized';
const KEY_FAILED_IDS = 'failed_ids';
const MAX_CACHE = 300;

const ARRAY_KEYS = [
  'msg_info', 'msgInfo', 'list_data', 'listData', 'list',
  'messages', 'message_list', 'notice_list', 'noticeList', 'rows'
];
const TIME_KEYS = ['send_time', 'create_time', 'recv_time', 'time', 'timestamp'];
const STR_CONTENT_KEYS = [
  'msg_content', 'content', 'message', 'msg_html', 'content_html',
  'rich_content', 'richContent', 'body', 'text', 'summary'
];
const OBJ_CONTENT_KEYS = [
  'notice_content', 'noticeContent', 'content_info', 'contentInfo',
  'msg_info', 'msgInfo', 'data', 'message_info', 'messageInfo'
];
const ARR_CONTENT_KEYS = ['message', 'rich_message', 'richMessage', 'et_link', 'img_path', 'imgPath'];

export class CampusMessage {
  id: string;
  title: string;
  content: string;
  source: string;
  timeMillis: number;
  isRead: boolean;
  type: string;
  sendUid: string | null;
  outgoing: boolean;
  remoteId: string | null;

  constructor(
    id: string,
    title: string,
    content: string,
    source: string,
    timeMillis: number,
    isRead: boolean,
    type: string,
    sendUid: string | null = null,
    outgoing: boolean = false,
    remoteId: string | null = null
  ) {
    this.id = id;
    this.title = title;
    this.content = content;
    this.source = source;
    this.timeMillis = timeMillis;
    this.isRead = isRead;
    this.type = type;
    this.sendUid = sendUid;
    this.outgoing = outgoing;
    this.remoteId = remoteId;
  }

  copyWithRead(read: boolean): CampusMessage {
    return new CampusMessage(
      this.id, this.title, this.content, this.source, this.timeMillis,
      read, this.type, this.sendUid, this.outgoing, this.remoteId
    );
  }
}

export class MessageFeed {
  messages: CampusMessage[];
  unreadCount: number;
  fromCache: boolean;
  error: string | null;

  constructor(messages: CampusMessage[], fromCache: boolean = false, error: string | null = null) {
    this.messages = messages;
    let unread = 0;
    for (let i = 0; i < messages.length; i++) {
      if (!messages[i].isRead) {
        unread += 1;
      }
    }
    this.unreadCount = unread;
    this.fromCache = fromCache;
    this.error = error;
  }
}

interface MessageDto {
  id: string;
  title: string;
  content: string;
  source: string;
  time: number;
  read: boolean;
  type: string;
  sendUid: string;
  outgoing: boolean;
  remoteId: string;
}

class AuthMissingError extends Error {
  constructor() {
    super('需要先登录');
  }
}

function typeLabel(code: number): string {
  switch (code) {
    case 0:
      return '通知';
    case 1:
      return '私信';
    case 2:
      return '应用消息';
    case 4:
      return '校内消息';
    case 100:
      return '系统消息';
    default:
      return '消息';
  }
}

function normalizeTime(raw: number): number {
  if (raw <= 0) {
    return 0;
  }
  return raw < 1000000000000 ? Math.round(raw * 1000) : Math.round(raw);
}

function decodeMaybe(raw: string): string {
  if (raw.indexOf('%') < 0 && raw.indexOf('+') < 0) {
    return raw.trim();
  }
  return JsonUtil.urlDecodeSafe(raw).trim();
}

export class MessageRepository {
  static onNewMessage: ((msg: CampusMessage) => void) | null = null;

  private static accountId(): string {
    return (AuthManager.studentNumber() ?? AuthManager.userId() ?? '').trim();
  }

  static loadCache(): CampusMessage[] {
    const account = MessageRepository.accountId();
    if (account.length === 0) {
      return [];
    }
    if (KvStore.getString(PREFS, KEY_MESSAGES_ACCOUNT, '') !== account) {
      return [];
    }
    const arr = JsonUtil.parseArr(KvStore.getString(PREFS, KEY_MESSAGES, ''));
    if (!arr) {
      return [];
    }
    const out: CampusMessage[] = [];
    for (let i = 0; i < arr.length; i++) {
      const o = JsonUtil.asObj(arr[i]);
      if (!o) {
        continue;
      }
      out.push(new CampusMessage(
        JsonUtil.getStr(o, 'id', ''),
        JsonUtil.getStr(o, 'title', '新消息'),
        JsonUtil.getStr(o, 'content', ''),
        JsonUtil.getStr(o, 'source', '学校消息'),
        JsonUtil.getNum(o, 'time', 0),
        JsonUtil.getBool(o, 'read', false),
        JsonUtil.getStr(o, 'type', '通知'),
        JsonUtil.getOptStr(o, 'sendUid'),
        JsonUtil.getBool(o, 'outgoing', false),
        JsonUtil.getOptStr(o, 'remoteId')
      ));
    }
    return out;
  }

  private static saveCache(messages: CampusMessage[]): void {
    const account = MessageRepository.accountId();
    if (account.length === 0) {
      return;
    }
    const limited = messages.slice(0, MAX_CACHE);
    const dtos: MessageDto[] = limited.map((m: CampusMessage): MessageDto => ({
      id: m.id,
      title: m.title,
      content: m.content,
      source: m.source,
      time: m.timeMillis,
      read: m.isRead,
      type: m.type,
      sendUid: m.sendUid ?? '',
      outgoing: m.outgoing,
      remoteId: m.remoteId ?? ''
    }));
    KvStore.setString(PREFS, KEY_MESSAGES_ACCOUNT, account);
    KvStore.setString(PREFS, KEY_MESSAGES, JSON.stringify(dtos));
    let unread = 0;
    for (let i = 0; i < limited.length; i++) {
      if (!limited[i].isRead) {
        unread += 1;
      }
    }
    AppStorage.setOrCreate<number>(KEY_STORAGE_UNREAD, unread);
  }

  static clearCache(): void {
    KvStore.remove(PREFS, KEY_MESSAGES);
    KvStore.remove(PREFS, KEY_MESSAGES_ACCOUNT);
    KvStore.remove(PREFS, KEY_INITIALIZED);
    KvStore.remove(PREFS, KEY_FAILED_IDS);
    AppStorage.setOrCreate<number>(KEY_STORAGE_UNREAD, 0);
  }

  static markRead(id: string): CampusMessage[] {
    const list = MessageRepository.loadCache().map((m: CampusMessage) =>
      m.id === id ? m.copyWithRead(true) : m
    );
    MessageRepository.saveCache(list);
    return list;
  }

  static markAllRead(): CampusMessage[] {
    const list = MessageRepository.loadCache().map((m: CampusMessage) => m.copyWithRead(true));
    MessageRepository.saveCache(list);
    return list;
  }

  private static loadFailedIds(): string[] {
    const raw = KvStore.getString(PREFS, KEY_FAILED_IDS, '');
    return raw.length > 0 ? raw.split('|').filter((s: string) => s.trim().length > 0) : [];
  }

  private static saveFailedIds(ids: string[]): void {
    const trimmed = ids.length > 50 ? ids.slice(ids.length - 50) : ids;
    KvStore.setString(PREFS, KEY_FAILED_IDS, trimmed.join('|'));
  }

  private static buildUrl(query: string): string {
    const parts: string[] = [
      'school=dlut',
      'device_type=android',
      'platform=android',
      'uid=0',
      'app_version=3.3.12'
    ];
    const uid = AuthManager.userId();
    if (uid) {
      parts.push(`aid=${JsonUtil.urlEncodeJava(uid, false)}`);
    }
    parts.push('city_id=10');
    parts.push(`identity=${JsonUtil.urlEncodeJava(AuthManager.identity() ?? 'student', false)}`);
    const stu = AuthManager.studentNumber();
    if (stu) {
      parts.push(`student_number=${JsonUtil.urlEncodeJava(stu, false)}`);
    }
    const verify = AuthManager.verify();
    if (verify) {
      parts.push(`verify=${JsonUtil.urlEncodeJava(verify, false)}`);
    }
    return `${WhistleHttp.BASE}?${query}&${parts.join('&')}`;
  }

  private static async requestJson(query: string): Promise<JsonRecord | null> {
    const skey = AuthManager.skey();
    if (!skey) {
      throw new AuthMissingError();
    }
    const url = MessageRepository.buildUrl(query);
    const qIdx = url.indexOf('?');
    const headers: Record<string, string> = {};
    headers['Accept'] = 'application/json';
    headers['User-Agent'] = `Android/${WhistleHttp.osRelease()}`;
    headers['Cookie'] = `whistlekey=${skey}`;
    headers['trideskey'] = skey;
    WhistleSigner.apply(headers, qIdx >= 0 ? url.substring(qIdx + 1) : '');

    const resp = await HttpUtil.request({
      url: url,
      method: 'GET',
      headers: headers,
      connectTimeout: 7000,
      readTimeout: 10000,
      followRedirects: false
    });
    if ((resp.code >= 300 && resp.code < 400) || resp.code === 401 || resp.code === 403) {
      throw new AuthMissingError();
    }
    if (resp.code < 200 || resp.code >= 300) {
      return null;
    }
    if (resp.body.trim().startsWith('<')) {
      throw new AuthMissingError();
    }
    const root = JsonUtil.parseObj(resp.body);
    if (!root) {
      return null;
    }
    WhistleSigner.updateServerTime(root);
    if (JsonUtil.getNum(root, 'ret', 0) !== 0 || JsonUtil.getNum(root, 'errcode', 0) !== 0) {
      return null;
    }
    return root;
  }

  private static async ensureClientId(): Promise<string> {
    let clientId = KvStore.getString(PREFS, KEY_CLIENT_ID, '').trim();
    if (clientId.length === 0) {
      clientId = util.generateRandomUUID(true).replace(/-/g, '');
      KvStore.setString(PREFS, KEY_CLIENT_ID, clientId);
    }
    const account = MessageRepository.accountId();
    if (KvStore.getBool(PREFS, KEY_CLIENT_REGISTERED, false) &&
      KvStore.getString(PREFS, KEY_CLIENT_ACCOUNT, '') === account) {
      return clientId;
    }
    const enc = JsonUtil.urlEncodeJava(clientId, false);
    const res = await MessageRepository.requestJson(
      `m=user&a=setClientId&client_id=${enc}&client_id_ex=${enc}&os_type=android`
    );
    if (res !== null) {
      KvStore.setBool(PREFS, KEY_CLIENT_REGISTERED, true);
      KvStore.setString(PREFS, KEY_CLIENT_ACCOUNT, account);
    }
    return clientId;
  }

  private static async fetchPendingIds(clientId: string): Promise<string[]> {
    const enc = JsonUtil.urlEncodeJava(clientId, false);
    const root = await MessageRepository.requestJson(
      `m=orginfo&a=reSendMsgInfo&client_id=${enc}&is_load_idphoto=1`
    );
    if (!root) {
      return [];
    }
    const data = JsonUtil.getObj(root, 'data') ?? root;
    const keys = ['msg_id', 'app_msg_id', 'conver_msg_id'];
    const out: string[] = [];
    for (let i = 0; i < keys.length; i++) {
      const arr = JsonUtil.getArr(data, keys[i]);
      for (let j = 0; j < arr.length; j++) {
        const s = String(arr[j]).trim();
        if (s.length > 0 && out.indexOf(s) < 0) {
          out.push(s);
        }
      }
    }
    return out;
  }

  private static extractContent(obj: JsonRecord, depth: number = 0): string {
    if (depth > 4) {
      return '';
    }
    const parts: string[] = [];
    const add = (raw: string): void => {
      const decoded = decodeMaybe(raw);
      if (decoded.length > 0 && parts.indexOf(decoded) < 0) {
        parts.push(decoded);
      }
    };
    for (let i = 0; i < STR_CONTENT_KEYS.length; i++) {
      const val = obj[STR_CONTENT_KEYS[i]];
      if (typeof val === 'string') {
        add(val);
      }
    }
    for (let i = 0; i < OBJ_CONTENT_KEYS.length; i++) {
      const sub = JsonUtil.asObj(obj[OBJ_CONTENT_KEYS[i]]);
      if (sub) {
        add(MessageRepository.extractContent(sub, depth + 1));
      }
    }
    for (let i = 0; i < ARR_CONTENT_KEYS.length; i++) {
      const arr = JsonUtil.asArr(obj[ARR_CONTENT_KEYS[i]]);
      if (arr && arr.length > 0) {
        const lines: string[] = [];
        for (let j = 0; j < arr.length; j++) {
          if (typeof arr[j] === 'string' && String(arr[j]).trim().length > 0) {
            lines.push(decodeMaybe(String(arr[j])));
          }
        }
        if (lines.length > 0) {
          add(lines.join('\n'));
        }
      }
    }
    const fileKeys = ['file', 'files'];
    for (let i = 0; i < fileKeys.length; i++) {
      const arr = JsonUtil.asArr(obj[fileKeys[i]]);
      if (arr && arr.length > 0) {
        const lines: string[] = [];
        for (let j = 0; j < arr.length; j++) {
          const fo = JsonUtil.asObj(arr[j]);
          if (fo) {
            const fname = JsonUtil.getOptStr(fo, 'file_name') ?? JsonUtil.getOptStr(fo, 'name') ?? '';
            const furl = JsonUtil.getOptStr(fo, 'url') ?? JsonUtil.getOptStr(fo, 'file_url') ?? '';
            const line = `${fname} ${furl}`.trim();
            if (line.length > 0) {
              lines.push(line);
            }
          }
        }
        if (lines.length > 0) {
          add(lines.join('\n'));
        }
      }
    }
    const joined = parts.join('\n').trim();
    if (joined.startsWith('{')) {
      const parsed = JsonUtil.parseObj(joined);
      if (parsed) {
        const inner = MessageRepository.extractContent(parsed, depth + 1);
        if (inner.length > 0) {
          return inner;
        }
      }
    }
    return joined;
  }

  private static parseSingle(obj: JsonRecord): CampusMessage | null {
    const rawTitle = JsonUtil.getOptStr(obj, 'title') ?? JsonUtil.getOptStr(obj, 'msg_title');
    const content = MessageRepository.extractContent(obj);
    const idRaw = JsonUtil.getOptStr(obj, 'msg_id') ?? JsonUtil.getOptStr(obj, 'msgId') ?? JsonUtil.getOptStr(obj, 'id');
    if (!rawTitle && content.length === 0 && !idRaw) {
      return null;
    }
    const title = rawTitle ? decodeMaybe(rawTitle) : '新消息';
    const appInfo = JsonUtil.getObj(obj, 'app_info');
    const userInfo = JsonUtil.getObj(obj, 'user_info');
    const source =
      JsonUtil.getOptStr(appInfo, 'app_name') ??
      JsonUtil.getOptStr(obj, 'app_name') ??
      JsonUtil.getOptStr(userInfo, 'name') ??
      '学校消息';
    const typeCode = JsonUtil.getOptNum(obj, 'msg_type') ?? JsonUtil.getOptNum(obj, 'msgType') ?? 0;
    const sendUid = JsonUtil.getOptStr(obj, 'send_uid');
    const sendFlag = JsonUtil.getOptNum(obj, 'is_send_flag') ?? JsonUtil.getOptNum(obj, 'isSendFlag') ?? 0;
    let maxTime = 0;
    for (let i = 0; i < TIME_KEYS.length; i++) {
      const t = JsonUtil.getNum(obj, TIME_KEYS[i], 0);
      if (t > maxTime) {
        maxTime = t;
      }
    }
    const timeMillis = normalizeTime(maxTime);
    const isRead = JsonUtil.getBool(obj, 'is_read', false) || JsonUtil.getBool(obj, 'isRead', false);
    const fallbackId = `${title}_${timeMillis}_${source}_${content.substring(0, 24)}`.replace(/\s+/g, '_').substring(0, 80);
    return new CampusMessage(
      idRaw ?? fallbackId,
      title,
      content,
      source,
      timeMillis,
      isRead,
      typeLabel(Math.trunc(typeCode)),
      sendUid,
      sendFlag === 1,
      idRaw
    );
  }

  private static collectMessages(node: JsonRecord, out: CampusMessage[], depth: number = 0): void {
    if (depth > 4) {
      return;
    }
    for (let i = 0; i < ARRAY_KEYS.length; i++) {
      const arr = JsonUtil.asArr(node[ARRAY_KEYS[i]]);
      if (arr) {
        for (let j = 0; j < arr.length; j++) {
          const item = JsonUtil.asObj(arr[j]);
          if (item) {
            const msg = MessageRepository.parseSingle(item);
            if (msg) {
              out.push(msg);
            }
          }
        }
      }
    }
    const nested = JsonUtil.getObj(node, 'data');
    if (nested) {
      MessageRepository.collectMessages(nested, out, depth + 1);
    }
  }

  private static async fetchById(msgId: string): Promise<CampusMessage[] | null> {
    const root = await MessageRepository.requestJson(`m=orginfo&a=getMsgInfo&msg_id=${JsonUtil.urlEncodeJava(msgId, false)}`);
    if (!root) {
      return null;
    }
    const data = JsonUtil.getObj(root, 'data') ?? root;
    const found: CampusMessage[] = [];
    MessageRepository.collectMessages(data, found, 0);
    if (found.length === 0) {
      const single = MessageRepository.parseSingle(data) ?? MessageRepository.parseSingle(root);
      if (single) {
        if (!single.remoteId) {
          single.remoteId = msgId;
        }
        found.push(single);
      }
    }
    return found;
  }

  static async fetchDetail(message: CampusMessage): Promise<CampusMessage> {
    const remoteId = message.remoteId ?? (message.id.indexOf('_') < 0 && message.id.length > 0 ? message.id : null);
    if (!remoteId) {
      return message;
    }
    try {
      const fetched = await MessageRepository.fetchById(remoteId);
      if (!fetched || fetched.length === 0) {
        return message;
      }
      const detail = fetched[0];
      const cached = MessageRepository.loadCache();
      let currentRead = false;
      for (let i = 0; i < cached.length; i++) {
        if (cached[i].id === message.id && cached[i].isRead) {
          currentRead = true;
        }
      }
      const merged = new CampusMessage(
        message.id,
        detail.title.length > 0 ? detail.title : message.title,
        detail.content.length > 0 ? detail.content : message.content,
        detail.source.length > 0 ? detail.source : message.source,
        detail.timeMillis > 0 ? detail.timeMillis : message.timeMillis,
        message.isRead || detail.isRead || currentRead,
        detail.type.length > 0 ? detail.type : message.type,
        detail.sendUid ?? message.sendUid,
        message.outgoing,
        remoteId
      );
      const next = cached.map((m: CampusMessage) => (m.id === message.id ? merged : m));
      MessageRepository.saveCache(next);
      return merged;
    } catch (_e) {
      return message;
    }
  }

  static async poll(notifyNew: boolean = false): Promise<MessageFeed> {
    const cached = MessageRepository.loadCache();
    AppStorage.setOrCreate<number>(KEY_STORAGE_UNREAD, new MessageFeed(cached, true).unreadCount);
    if (!AuthManager.skey()) {
      return new MessageFeed(cached, true, AuthManager.isLoggedIn() ? null : '需要先登录');
    }
    try {
      const clientId = await MessageRepository.ensureClientId();
      const pending = await MessageRepository.fetchPendingIds(clientId);
      const failedPrev = MessageRepository.loadFailedIds();
      const combined: string[] = [];
      const addUniq = (list: string[]): void => {
        for (let i = 0; i < list.length; i++) {
          if (combined.indexOf(list[i]) < 0) {
            combined.push(list[i]);
          }
        }
      };
      addUniq(failedPrev);
      addUniq(pending);
      const batch = combined.slice(0, 30);
      const stillFailed: string[] = combined.slice(30);
      const selfId = (AuthManager.userId() ?? '').trim();
      const received: CampusMessage[] = [];
      for (let i = 0; i < batch.length; i++) {
        const id = batch[i];
        const items = await MessageRepository.fetchById(id);
        if (items === null) {
          stillFailed.push(id);
        } else {
          for (let j = 0; j < items.length; j++) {
            const msg = items[j];
            if (msg.outgoing) {
              continue;
            }
            if (selfId.length > 0 && msg.sendUid === selfId) {
              continue;
            }
            received.push(msg);
          }
        }
      }
      MessageRepository.saveFailedIds(stillFailed);

      const latestCached = MessageRepository.loadCache();
      const oldIds: Set<string> = new Set<string>();
      const readIds: Set<string> = new Set<string>();
      for (let i = 0; i < latestCached.length; i++) {
        oldIds.add(latestCached[i].id);
        if (latestCached[i].isRead) {
          readIds.add(latestCached[i].id);
        }
      }
      const receivedIds: Set<string> = new Set<string>();
      const added: CampusMessage[] = [];
      const merged: CampusMessage[] = [];
      for (let i = 0; i < received.length; i++) {
        const m = received[i];
        if (receivedIds.has(m.id)) {
          continue;
        }
        receivedIds.add(m.id);
        if (!oldIds.has(m.id)) {
          added.push(m);
        }
        merged.push(readIds.has(m.id) ? m.copyWithRead(true) : m);
      }
      for (let i = 0; i < latestCached.length; i++) {
        if (!receivedIds.has(latestCached[i].id)) {
          merged.push(latestCached[i]);
        }
      }
      merged.sort((a: CampusMessage, b: CampusMessage) => b.timeMillis - a.timeMillis);
      const finalList = merged.slice(0, MAX_CACHE);
      MessageRepository.saveCache(finalList);

      const initialized = KvStore.getBool(PREFS, KEY_INITIALIZED, false);
      if (notifyNew && initialized && AppSettings.isMessageNotifyEnabled() && MessageRepository.onNewMessage) {
        const cap = Math.min(5, added.length);
        for (let i = 0; i < cap; i++) {
          MessageRepository.onNewMessage(added[i]);
        }
      }
      KvStore.setBool(PREFS, KEY_INITIALIZED, true);
      return new MessageFeed(finalList, false, null);
    } catch (e) {
      if (e instanceof AuthMissingError) {
        return new MessageFeed(cached, true, '需要先登录');
      }
      return new MessageFeed(cached, true, '消息服务暂时不可用');
    }
  }
}
