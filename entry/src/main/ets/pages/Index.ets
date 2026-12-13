import { AppearanceStore, KEY_STORAGE_APPEARANCE_REV, KEY_STORAGE_IS_DARK, ThemePalette } from '../data/Appearance';
import { AppSettings } from '../data/AppSettings';
import { AuthManager, KEY_STORAGE_LOGGED_IN, LoginBus } from '../data/AuthManager';
import { KEY_STORAGE_UNREAD, MessageRepository } from '../data/MessageRepository';
import { OfficialAppRepository } from '../data/OfficialAppRepository';
import { OfficialServiceBootstrap } from '../data/OfficialServiceBootstrap';
import { SportsPlatform } from '../data/SportsPlatform';
import { UpdateManager } from '../data/UpdateManager';
import { AllServicesPage } from '../ui/AllServicesPage';
import { CardPage } from '../ui/CardPage';
import { CardRechargePage } from '../ui/CardRechargePage';
import { AppBackgroundLayer, DebugFab, UpdateDialogOverlay } from '../ui/CommonViews';
import { ExamPage } from '../ui/ExamPage';
import { GradePage } from '../ui/GradePage';
import { HomeTab } from '../ui/HomeTab';
import { LoginPage } from '../ui/LoginPage';
import { MessagesTab } from '../ui/MessagesTab';
import { NetworkPage } from '../ui/NetworkPage';
import { ProfileTab } from '../ui/ProfileTab';
import { SchedulePage } from '../ui/SchedulePage';
import { ServicesTab } from '../ui/ServicesTab';
import { SettingsPage } from '../ui/SettingsPage';
import { SmartXuegongPage } from '../ui/SmartXuegongPage';
import { SportsWebPage } from '../ui/SportsWebPage';
import { VirtualCardPage } from '../ui/VirtualCardPage';
import { WebPage } from '../ui/WebPage';
import {
  KEY_STORAGE_CURRENT_TAB,
  KEY_STORAGE_NAV_BAR,
  navStack,
  RouterBus,
  SportsWebRouteParams,
  WebRouteParams
} from '../utils/RouterBus';

const TAB_NAMES = ['Home', 'Messages', 'Services', 'Profile'];

@Entry
@Component
struct Index {
  @StorageLink(KEY_STORAGE_CURRENT_TAB) currentTab: number = 0;
  @StorageProp(KEY_STORAGE_LOGGED_IN) @Watch('onLoginChanged') loggedIn: boolean = false;
  @StorageProp(KEY_STORAGE_UNREAD) unreadCount: number = 0;
  @StorageProp(KEY_STORAGE_NAV_BAR) navBarVp: number = 16;
  @StorageProp(KEY_STORAGE_APPEARANCE_REV) appearanceRev: number = 0;
  @StorageProp(KEY_STORAGE_IS_DARK) sysDark: boolean = false;
  private tabsController: TabsController = new TabsController();
  private pollTimerId: number = -1;

  private pal(): ThemePalette {
    const _a = this.appearanceRev;
    const _d = this.sysDark;
    return AppearanceStore.palette();
  }

  aboutToAppear(): void {
    AuthManager.injectSession();
    LoginBus.refresh();
    RouterBus.setDiagPage(TAB_NAMES[this.currentTab] ?? 'Home');
    UpdateManager.check(false).catch(() => {});
    OfficialServiceBootstrap.seedFromCache();
    if (this.loggedIn) {
      this.syncOfficialBootstrap();
    }
    this.pollMessages();
    this.pollTimerId = setInterval(() => {
      if (AppSettings.isMessageBackgroundEnabled()) {
        this.pollMessages();
      }
    }, 60000);
  }

  aboutToDisappear(): void {
    if (this.pollTimerId >= 0) {
      clearInterval(this.pollTimerId);
      this.pollTimerId = -1;
    }
  }

  onLoginChanged(): void {
    if (this.loggedIn) {
      this.syncOfficialBootstrap();
      this.pollMessages();
    }
  }

  private syncOfficialBootstrap(): void {
    const needFresh = !OfficialServiceBootstrap.isDone();
    OfficialAppRepository.load(needFresh).then((res) => {
      if (res.ok && res.entries.length > 0) {
        OfficialServiceBootstrap.seed(res.entries, !res.fromCache);
      }
    }).catch(() => {});
  }

  private pollMessages(): void {
    MessageRepository.poll(true).catch(() => {});
  }

  @Builder
  private pageBuilder(name: string, param: Object) {
    if (name === 'Login') {
      LoginPage()
    } else if (name === 'Schedule') {
      SchedulePage()
    } else if (name === 'Grade') {
      GradePage()
    } else if (name === 'Exam') {
      ExamPage()
    } else if (name === 'Card') {
      CardPage()
    } else if (name === 'CardRecharge') {
      CardRechargePage()
    } else if (name === 'VirtualCard') {
      VirtualCardPage()
    } else if (name === 'Network') {
      NetworkPage()
    } else if (name === 'AllServices') {
      AllServicesPage()
    } else if (name === 'SmartXuegong') {
      SmartXuegongPage()
    } else if (name === 'Settings') {
      SettingsPage()
    } else if (name === 'Web') {
      WebPage({ params: (param as WebRouteParams) ?? new WebRouteParams('', '网页') })
    } else if (name === 'SportsWeb') {
      SportsWebPage({
        params: (param as SportsWebRouteParams) ?? new SportsWebRouteParams('view', SportsPlatform.PATH_PHYSIQUE, '体质测评')
      })
    }
  }

  @Builder
  private tabItem(index: number, activeIcon: Resource, inactiveIcon: Resource, label: string, badge: number = 0) {
    Column({ space: 3 }) {
      Stack({ alignContent: Alignment.TopEnd }) {
        Stack({ alignContent: Alignment.Center }) {
          SymbolGlyph(this.currentTab === index ? activeIcon : inactiveIcon)
            .fontSize(21)
            .fontColor([this.currentTab === index ? this.pal().onPrimaryContainer : this.pal().onSurfaceVariant])
        }
        .width(56)
        .height(30)
        .borderRadius(15)
        .backgroundColor(this.currentTab === index ? this.pal().primaryContainer : Color.Transparent)
        if (badge > 0) {
          Text(badge > 99 ? '99+' : `${badge}`)
            .fontSize(9)
            .fontColor('#FFFFFF')
            .backgroundColor(this.pal().error)
            .borderRadius(8)
            .padding({ left: 4, right: 4, top: 1, bottom: 1 })
        }
      }
      Text(label)
        .fontSize(11)
        .fontWeight(this.currentTab === index ? 600 : 400)
        .fontColor(this.currentTab === index ? this.pal().primary : this.pal().onSurfaceVariant)
    }
    .layoutWeight(1)
    .padding({ top: 7, bottom: this.navBarVp + 5 })
    .alignItems(HorizontalAlign.Center)
    .onClick(() => {
      this.currentTab = index;
      this.tabsController.changeIndex(index);
      RouterBus.setDiagPage(TAB_NAMES[index] ?? 'Home');
    })
  }

  build() {
    Stack({ alignContent: Alignment.BottomEnd }) {
      Navigation(navStack) {
        Stack() {
          AppBackgroundLayer()
          Column() {
            Tabs({ index: this.currentTab, controller: this.tabsController }) {
              TabContent() {
                HomeTab()
              }
              TabContent() {
                MessagesTab()
              }
              TabContent() {
                ServicesTab()
              }
              TabContent() {
                ProfileTab()
              }
            }
            .barHeight(0)
            .scrollable(false)
            .layoutWeight(1)
            .width('100%')

            Row() {
              this.tabItem(0, $r('sys.symbol.house_fill'), $r('sys.symbol.house'), '首页')
              this.tabItem(1, $r('sys.symbol.message_fill'), $r('sys.symbol.message'), '消息', this.unreadCount)
              this.tabItem(2, $r('sys.symbol.square_fill_grid_2x2'), $r('sys.symbol.square_grid_2x2'), '服务')
              this.tabItem(3, $r('sys.symbol.person_fill'), $r('sys.symbol.person'), '我的')
            }
            .width('100%')
            .backgroundColor(this.pal().background)
            .border({ width: { top: 0.5 }, color: this.pal().outline })
          }
          .width('100%')
          .height('100%')
        }
        .width('100%')
        .height('100%')
      }
      .mode(NavigationMode.Stack)
      .hideTitleBar(true)
      .hideToolBar(true)
      .navDestination(this.pageBuilder)
      .width('100%')
      .height('100%')

      DebugFab()
      UpdateDialogOverlay()
    }
    .width('100%')
    .height('100%')
  }
}
