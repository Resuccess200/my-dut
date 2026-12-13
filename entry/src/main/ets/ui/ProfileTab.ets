import { AppearanceStore, KEY_STORAGE_APPEARANCE_REV, KEY_STORAGE_IS_DARK, ThemePalette } from '../data/Appearance';
import { Campus, campusFromId, campusLabel, KEY_STORAGE_CAMPUS } from '../data/AppSettings';
import { AuthManager, KEY_STORAGE_LOGGED_IN } from '../data/AuthManager';
import { getAppVersionName } from '../data/Diagnostics';
import { UpdateManager } from '../data/UpdateManager';
import { KEY_STORAGE_STATUS_BAR, RouterBus } from '../utils/RouterBus';

@Component
export struct ProfileTab {
  @StorageProp(KEY_STORAGE_LOGGED_IN) loggedIn: boolean = false;
  @StorageProp(KEY_STORAGE_CAMPUS) campusId: string = Campus.MAIN;
  @StorageProp(KEY_STORAGE_APPEARANCE_REV) appearanceRev: number = 0;
  @StorageProp(KEY_STORAGE_IS_DARK) sysDark: boolean = false;
  @StorageProp(KEY_STORAGE_STATUS_BAR) statusBarVp: number = 36;
  @State confirmLogout: boolean = false;

  private pal(): ThemePalette {
    const _a = this.appearanceRev;
    const _d = this.sysDark;
    return AppearanceStore.palette();
  }

  private displayName(): string {
    return this.loggedIn ? (AuthManager.displayName() ?? '已登录（网页态）') : '未登录';
  }

  private subtitle(): string {
    if (!this.loggedIn) {
      return '登录统一身份认证以同步课表、玉兰卡与校园网';
    }
    const stu = AuthManager.studentNumber();
    const cLabel = campusLabel(campusFromId(this.campusId));
    return stu ? `${stu} · 统一身份认证 · ${cLabel}` : `统一身份认证 · ${cLabel}`;
  }

  @Builder
  private menuRow(icon: Resource, title: string, sub: string, danger: boolean, onTap: () => void) {
    Row({ space: 12 }) {
      Stack({ alignContent: Alignment.Center }) {
        SymbolGlyph(icon)
          .fontSize(19)
          .fontColor([danger ? this.pal().error : this.pal().primary])
      }
      .width(36)
      .height(36)
      .borderRadius(12)
      .backgroundColor(danger ? '#18D32F2F' : this.pal().primaryContainer)
      Column({ space: 2 }) {
        Text(title)
          .fontSize(15)
          .fontWeight(FontWeight.Medium)
          .fontColor(danger ? this.pal().error : this.pal().onSurface)
        Text(sub)
          .fontSize(12)
          .fontColor(this.pal().onSurfaceVariant)
      }
      .alignItems(HorizontalAlign.Start)
      .layoutWeight(1)
      SymbolGlyph($r('sys.symbol.chevron_right'))
        .fontSize(16)
        .fontColor([this.pal().onSurfaceVariant])
    }
    .width('100%')
    .padding({ left: 16, right: 16, top: 13, bottom: 13 })
    .onClick(() => onTap())
  }

  build() {
    Stack() {
      Scroll() {
        Column({ space: 14 }) {
          Text('我的')
            .fontSize(26)
            .fontWeight(FontWeight.Bold)
            .fontColor(this.pal().onSurface)
            .width('100%')
            .padding({ top: 4 })

          Row({ space: 14 }) {
            Text(this.displayName().substring(0, 1))
              .fontSize(22)
              .fontWeight(FontWeight.Bold)
              .fontColor(this.pal().onPrimaryContainer)
              .width(56)
              .height(56)
              .textAlign(TextAlign.Center)
              .borderRadius(28)
              .backgroundColor(this.pal().primaryContainer)
            Column({ space: 4 }) {
              Text(this.displayName())
                .fontSize(18)
                .fontWeight(600)
                .fontColor(this.pal().onSurface)
              Text(this.subtitle())
                .fontSize(12)
                .fontColor(this.pal().onSurfaceVariant)
                .maxLines(2)
            }
            .alignItems(HorizontalAlign.Start)
            .layoutWeight(1)
            if (!this.loggedIn) {
              Button('登录')
                .height(34)
                .fontSize(13)
                .backgroundColor(this.pal().primary)
                .fontColor(this.pal().onPrimary)
                .onClick(() => RouterBus.openLogin())
            }
          }
          .width('100%')
          .padding(18)
          .borderRadius(22)
          .backgroundColor(this.pal().surfaceCard)

          Column() {
            this.menuRow($r('sys.symbol.gearshape'), '设置', '外观主题、盘锦/主校区切换、日历提醒与缓存', false, () => RouterBus.push('Settings'))
            Divider().color(this.pal().outline).opacity(0.4).margin({ left: 64, right: 16 })
            this.menuRow(
              $r('sys.symbol.person'),
              this.loggedIn ? '切换账号 / 重新登录' : '账号登录',
              '统一身份认证账号登录或网页登录',
              false,
              () => RouterBus.openLogin()
            )
            Divider().color(this.pal().outline).opacity(0.4).margin({ left: 64, right: 16 })
            this.menuRow($r('sys.symbol.arrow_clockwise'), '检查更新', `GitHub Release · 当前版本 v${getAppVersionName()}`, false, () => {
              UpdateManager.check(true).catch(() => {});
            })
            if (this.loggedIn) {
              Divider().color(this.pal().outline).opacity(0.4).margin({ left: 64, right: 16 })
              this.menuRow($r('sys.symbol.xmark_circle'), '退出登录', '清除本机票据与所有网页 Cookie', true, () => {
                this.confirmLogout = true;
              })
            }
          }
          .width('100%')
          .borderRadius(20)
          .backgroundColor(this.pal().surfaceCard)

          Column({ space: 6 }) {
            Text('关于 My大工（HarmonyOS NEXT）')
              .fontSize(15)
              .fontWeight(600)
              .fontColor(this.pal().onSurface)
            Text(`同步自开源项目 MyDUT v${getAppVersionName()}，支持盘锦校区锐捷自助中心自动 SSO、原生虚拟卡与玉兰卡全功能、自定义课表与桌面卡片。本应用为非官方第三方客户端，开启「记住密码」后仅以设备密钥 AES 加密保存在本机。`)
              .fontSize(12)
              .lineHeight(19)
              .fontColor(this.pal().onSurfaceVariant)
          }
          .width('100%')
          .padding(18)
          .borderRadius(20)
          .backgroundColor(this.pal().surfaceCardSoft)
          .alignItems(HorizontalAlign.Start)
        }
        .width('100%')
        .padding({ left: 18, right: 18, top: this.statusBarVp + 8, bottom: 20 })
      }
      .width('100%')
      .height('100%')
      .align(Alignment.TopStart)
      .scrollBar(BarState.Off)

      if (this.confirmLogout) {
        Stack({ alignContent: Alignment.Center }) {
          Column()
            .width('100%')
            .height('100%')
            .backgroundColor('#66000000')
            .onClick(() => {
              this.confirmLogout = false;
            })
          Column({ space: 12 }) {
            Text('确认退出登录？')
              .fontSize(17)
              .fontWeight(600)
              .fontColor(this.pal().onSurface)
            Text('将清理本地登录票据、体育平台会话与 WebView Cookie。')
              .fontSize(13)
              .fontColor(this.pal().onSurfaceVariant)
            Row({ space: 10 }) {
              Blank()
              Text('取消')
                .fontSize(14)
                .fontColor(this.pal().onSurfaceVariant)
                .padding({ left: 12, right: 12, top: 8, bottom: 8 })
                .onClick(() => {
                  this.confirmLogout = false;
                })
              Button('退出')
                .height(36)
                .fontSize(14)
                .backgroundColor(this.pal().error)
                .fontColor('#FFFFFF')
                .onClick(() => {
                  this.confirmLogout = false;
                  AuthManager.clear();
                  RouterBus.toast('已退出登录');
                })
            }
            .width('100%')
          }
          .width('82%')
          .padding(20)
          .borderRadius(22)
          .backgroundColor(this.pal().background)
          .alignItems(HorizontalAlign.Start)
        }
        .width('100%')
        .height('100%')
      }
    }
    .width('100%')
    .height('100%')
  }
}
