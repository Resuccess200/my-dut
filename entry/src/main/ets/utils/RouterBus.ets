import { promptAction } from '@kit.ArkUI';
import { AuthManager } from '../data/AuthManager';
import { CampusModule, ModuleCatalog } from '../data/ModuleCatalog';
import { SportsPlatform } from '../data/SportsPlatform';
import { JsonUtil } from './JsonUtil';

export class WebRouteParams {
  url: string = '';
  title: string = '';
  desktop: boolean = false;
  weishao: boolean = false;
  thenUrl: string = '';
  thenMatch: string = '';

  constructor(
    url: string,
    title: string,
    desktop: boolean = false,
    weishao: boolean = false,
    thenUrl: string = '',
    thenMatch: string = ''
  ) {
    this.url = url;
    this.title = title;
    this.desktop = desktop;
    this.weishao = weishao;
    this.thenUrl = thenUrl;
    this.thenMatch = thenMatch;
  }
}

export class SportsWebRouteParams {
  mode: 'view' | 'login' = 'view';
  path: string = SportsPlatform.PATH_PHYSIQUE;
  title: string = '体质测评';

  constructor(mode: 'view' | 'login', path: string, title: string) {
    this.mode = mode;
    this.path = path;
    this.title = title;
  }
}

export const KEY_STORAGE_STATUS_BAR = 'idut_status_bar_vp';
export const KEY_STORAGE_NAV_BAR = 'idut_nav_bar_vp';
export const KEY_STORAGE_CURRENT_TAB = 'idut_current_tab';
export const KEY_STORAGE_DIAG_PAGE = 'idut_diag_page';
export const KEY_STORAGE_DIAG_EXTRA = 'idut_diag_extra';

export const navStack: NavPathStack = new NavPathStack();

export class RouterBus {
  static toast(message: string): void {
    try {
      promptAction.showToast({ message: message, duration: 2000 });
    } catch (_e) {
      // ignore outside UI context
    }
  }

  static setDiagPage(page: string, extra: string = ''): void {
    AppStorage.setOrCreate<string>(KEY_STORAGE_DIAG_PAGE, page);
    AppStorage.setOrCreate<string>(KEY_STORAGE_DIAG_EXTRA, extra);
  }

  static push(name: string, param?: Object): void {
    navStack.pushPath({ name: name, param: param });
  }

  static replace(name: string, param?: Object): void {
    navStack.replacePath({ name: name, param: param });
  }

  static pop(): void {
    if (navStack.size() > 0) {
      navStack.pop();
    }
  }

  static openLogin(): void {
    RouterBus.push('Login');
  }

  static openWebLogin(): void {
    const url = `${ModuleCatalog.SSO_LOGIN}?service=${JsonUtil.urlEncodeJava(ModuleCatalog.EHALL, false)}`;
    RouterBus.openWeb(url, '统一身份认证', false, false);
  }

  static openWeb(
    url: string,
    title: string,
    desktop: boolean = false,
    weishao: boolean = false,
    thenUrl: string = '',
    thenMatch: string = ''
  ): void {
    RouterBus.push('Web', new WebRouteParams(url, title, desktop, weishao, thenUrl, thenMatch));
  }

  static replaceWithWeb(
    url: string,
    title: string,
    desktop: boolean = false,
    weishao: boolean = false
  ): void {
    RouterBus.replace('Web', new WebRouteParams(url, title, desktop, weishao));
  }

  static openSportsWeb(mode: 'view' | 'login', path: string, title: string): void {
    RouterBus.push('SportsWeb', new SportsWebRouteParams(mode, path, title));
  }

  static openModule(mod: CampusModule): void {
    switch (mod.id) {
      case 'schedule':
        RouterBus.push('Schedule');
        return;
      case 'exam':
        RouterBus.push('Exam');
        return;
      case 'ecard':
        RouterBus.push('Card');
        return;
      case 'virtual_card':
        RouterBus.push('VirtualCard');
        return;
      case 'network':
        RouterBus.push('Network');
        return;
      case 'physique':
        RouterBus.openSportsWeb('view', SportsPlatform.PATH_PHYSIQUE, '体质测评');
        return;
      case 'campus_map':
        RouterBus.openWeb(mod.url, mod.name, false, false);
        return;
      default: {
        AuthManager.injectSession();
        const rawUrl = /^https?:\/\/smart\.lib\.dlut\.edu\.cn\/?$/i.test(mod.url.trim())
          ? ModuleCatalog.SMART_LIBRARY
          : mod.url;
        if (mod.isOfficial) {
          const url = SportsPlatform.officialUrl(rawUrl, mod.officialType, AuthManager.verify());
          RouterBus.openWeb(url, mod.name, mod.desktopMode, true);
        } else {
          RouterBus.openWeb(rawUrl, mod.name, mod.desktopMode, false);
        }
      }
    }
  }
}
