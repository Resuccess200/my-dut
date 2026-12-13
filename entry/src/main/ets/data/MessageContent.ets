import { JsonRecord, JsonUtil } from '../utils/JsonUtil';

const TITLE_KEYS = ['title', 'name', 'subject'];
const DESC_KEYS = ['description', 'desc', 'content', 'summary', 'text'];
const PIC_KEYS = ['picurl', 'pic_url', 'picUrl', 'image', 'imageUrl', 'img', 'cover'];
const URL_KEYS = ['url', 'link', 'href', 'redirectUrl'];

export class MessageBlock {
  title: string;
  description: string;
  picUrl: string;
  url: string;

  constructor(title: string = '', description: string = '', picUrl: string = '', url: string = '') {
    this.title = title;
    this.description = description;
    this.picUrl = picUrl;
    this.url = url;
  }
}

function firstStr(obj: JsonRecord, keys: string[]): string {
  for (let i = 0; i < keys.length; i++) {
    const v = JsonUtil.getOptStr(obj, keys[i]);
    if (v !== null) {
      return v;
    }
  }
  return '';
}

export class MessageContent {
  static parse(raw: string): MessageBlock[] {
    const text = raw.trim();
    if (text.length === 0 || (!text.startsWith('[') && !text.startsWith('{'))) {
      return [];
    }
    const objs: JsonRecord[] = [];
    if (text.startsWith('[')) {
      const arr = JsonUtil.parseArr(text);
      if (arr) {
        for (let i = 0; i < arr.length; i++) {
          const o = JsonUtil.asObj(arr[i]);
          if (o) {
            objs.push(o);
          }
        }
      }
    } else {
      const o = JsonUtil.parseObj(text);
      if (o) {
        objs.push(o);
      }
    }
    const out: MessageBlock[] = [];
    for (let i = 0; i < objs.length; i++) {
      const o = objs[i];
      const block = new MessageBlock(
        firstStr(o, TITLE_KEYS),
        firstStr(o, DESC_KEYS),
        firstStr(o, PIC_KEYS),
        firstStr(o, URL_KEYS)
      );
      if (block.title.length > 0 || block.description.length > 0 || block.picUrl.length > 0 || block.url.length > 0) {
        out.push(block);
      }
    }
    return out;
  }

  static primaryUrl(raw: string): string {
    const blocks = MessageContent.parse(raw);
    for (let i = 0; i < blocks.length; i++) {
      if (blocks[i].url.length > 0) {
        return blocks[i].url;
      }
    }
    return '';
  }
}
