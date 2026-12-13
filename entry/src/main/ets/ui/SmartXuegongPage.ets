import { AppearanceStore, KEY_STORAGE_APPEARANCE_REV, KEY_STORAGE_IS_DARK, ThemePalette } from '../data/Appearance';
import { AuthManager } from '../data/AuthManager';
import { SchoolAppRepository } from '../data/SchoolAppRepository';
import { SportsPlatform } from '../data/SportsPlatform';
import { RouterBus } from '../utils/RouterBus';
import { FailureView, LoadingView, TopBar } from './CommonViews';

@Component
export struct SmartXuegongPage {
  @StorageProp(KEY_STORAGE_APPEARANCE_REV) rev: number = 0;
  @StorageProp(KEY_STORAGE_IS_DARK) sysDark: boolean = false;
  @State loading: boolean = true;
  @State errorMsg: string = '';
  @State needLogin: boolean = false;

  private pal(): ThemePalette {
    const _r = this.rev;
    const _d = this.sysDark;
    return AppearanceStore.palette();
  }

  aboutToAppear(): void {
    RouterBus.setDiagPage('SmartXuegong');
    this.resolve(false).catch(() => {});
  }

  private async resolve(force: boolean): Promise<void> {
    this.loading = true;
    this.errorMsg = '';
    this.needLogin = false;
    if (!AuthManager.isLoggedIn()) {
      this.loading = false;
      this.needLogin = true;
      this.errorMsg = '请先登录后再打开智慧学工。';
      return;
    }
    const verify = AuthManager.verify();
    if (!verify) {
      this.loading = false;
      this.needLogin = true;
      this.errorMsg = '当前网页登录态拿不到智慧学工入口，请使用账号密码登录后再试。';
      return;
    }
    const entry = await SchoolAppRepository.resolve(['智慧学工', '学工'], 'smart_xuegong', force);
    if (!entry) {
      this.loading = false;
      this.errorMsg = '暂时没有拿到智慧学工入口，请稍后重试。';
      return;
    }
    AuthManager.injectSession();
    const url = SportsPlatform.officialUrl(entry.url, entry.type, verify);
    RouterBus.replaceWithWeb(url, '智慧学工', false, false);
  }

  build() {
    NavDestination() {
      Column() {
        TopBar({ title: '智慧学工' })
        if (this.loading) {
          LoadingView({ title: '正在获取智慧学工入口…' })
        } else {
          FailureView({
            title: this.needLogin ? '需要账号登录' : '打开失败',
            message: this.errorMsg,
            primaryLabel: this.needLogin ? '去登录' : '重试',
            onPrimary: () => {
              if (this.needLogin) {
                RouterBus.pop();
                RouterBus.openLogin();
              } else {
                this.resolve(true).catch(() => {});
              }
            }
          })
        }
      }
      .width('100%')
      .height('100%')
      .backgroundColor(this.pal().background)
    }
    .hideTitleBar(true)
  }
}
