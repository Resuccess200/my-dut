import { AbilityConstant, Configuration, ConfigurationConstant, UIAbility, Want } from '@kit.AbilityKit';
import { hilog } from '@kit.PerformanceAnalysisKit';
import { window } from '@kit.ArkUI';
import { AppearanceStore, KEY_STORAGE_IS_DARK } from '../data/Appearance';
import { AppSettings } from '../data/AppSettings';
import { AuthManager, LoginBus } from '../data/AuthManager';
import { CardRepository, KEY_STORAGE_CARD_REV } from '../data/CardRepository';
import { Diagnostics } from '../data/Diagnostics';
import { EcardPlatform } from '../data/EcardPlatform';
import { ExamCache } from '../data/ExamCache';
import { MessageRepository } from '../data/MessageRepository';
import { KEY_STORAGE_NETWORK_REV } from '../data/NetworkRepository';
import { OfficialServiceBootstrap } from '../data/OfficialServiceBootstrap';
import { ScheduleRepository } from '../data/ScheduleRepository';
import { SessionRefresher } from '../data/SessionRefresher';
import { CalendarSyncManager, KEY_STORAGE_CAL_REV } from '../notification/CalendarSyncManager';
import { NotificationHelper, ReminderScheduler } from '../notification/ReminderManager';
import { KvStore } from '../utils/KvStore';
import { KEY_STORAGE_NAV_BAR, KEY_STORAGE_STATUS_BAR, navStack, RouterBus } from '../utils/RouterBus';
import { ScanHelper } from '../web/ScanHelper';
import { WidgetUpdater } from '../widget/WidgetUpdater';

const DOMAIN = 0x0000;
const REFRESH_THROTTLE_MS = 10 * 60 * 1000;

export default class EntryAbility extends UIAbility {
  private lastSessionRefresh: number = 0;
  private pendingRoute: string = '';

  onCreate(want: Want, _launchParam: AbilityConstant.LaunchParam): void {
    hilog.info(DOMAIN, 'MyDUT', 'EntryAbility onCreate');
    KvStore.init(this.context);
    AppSettings.syncToStorage();
    Diagnostics.syncToStorage();
    OfficialServiceBootstrap.seedFromCache();
    AppStorage.setOrCreate<number>(KEY_STORAGE_NETWORK_REV, 0);
    AppStorage.setOrCreate<number>(KEY_STORAGE_CARD_REV, 0);
    AppStorage.setOrCreate<number>(KEY_STORAGE_CAL_REV, 0);
    const isDark = this.context.config.colorMode === ConfigurationConstant.ColorMode.COLOR_MODE_DARK;
    AppStorage.setOrCreate<boolean>(KEY_STORAGE_IS_DARK, isDark);
    AppearanceStore.applyColorMode(AppearanceStore.current().mode);

    CardRepository.onBalanceCached = () => WidgetUpdater.updateCard();
    ScheduleRepository.onScheduleCached = () => WidgetUpdater.updateSchedule();
    MessageRepository.onNewMessage = (msg) => NotificationHelper.notifyNewMessage(msg);

    AuthManager.injectSession();
    LoginBus.refresh();
    this.lastSessionRefresh = Date.now();
    SessionRefresher.ensure(false).catch(() => {});
    ReminderScheduler.reschedule(ScheduleRepository.cached(), ExamCache.load()).catch(() => {});
    CalendarSyncManager.syncIfPermitted(ExamCache.load()).catch(() => {});
    WidgetUpdater.refreshAll();
    NotificationHelper.requestPermission(this.context);
    this.captureTargetRoute(want);
  }

  onNewWant(want: Want, _launchParam: AbilityConstant.LaunchParam): void {
    this.captureTargetRoute(want);
    this.flushPendingRoute();
  }

  private captureTargetRoute(want: Want): void {
    const raw = want.parameters ? want.parameters['params'] : undefined;
    if (typeof raw === 'string' && raw.indexOf('targetRoute') >= 0) {
      try {
        const obj = JSON.parse(raw) as Record<string, string>;
        if (obj['targetRoute']) {
          this.pendingRoute = obj['targetRoute'];
        }
      } catch (_e) {
        // ignore
      }
    } else if (want.parameters && typeof want.parameters['targetRoute'] === 'string') {
      this.pendingRoute = String(want.parameters['targetRoute']);
    }
  }

  private flushPendingRoute(): void {
    const target = this.pendingRoute;
    this.pendingRoute = '';
    if (target === 'EcardScan') {
      setTimeout(() => {
        this.runShortcutScan().catch(() => {});
      }, 220);
      return;
    }
    if (
      target === 'Card' ||
      target === 'CardRecharge' ||
      target === 'VirtualCard' ||
      target === 'Schedule' ||
      target === 'Exam'
    ) {
      setTimeout(() => {
        try {
          navStack.clear(false);
        } catch (_e) {
          // ignore
        }
        RouterBus.push(target);
      }, 180);
    }
  }

  private async runShortcutScan(): Promise<void> {
    const outcome = await ScanHelper.scanQr(this.context);
    if (!outcome.ok || outcome.rawValue.trim().length === 0) {
      return;
    }
    const raw = outcome.rawValue.trim();
    const isHttp = raw.startsWith('http://') || raw.startsWith('https://');
    if (isHttp && raw.indexOf('card.m.dlut.edu.cn') < 0 && raw.indexOf('qrcode') < 0) {
      AuthManager.injectSession();
      RouterBus.openWeb(raw, '扫码结果', false, true);
      return;
    }
    RouterBus.toast('正在处理扫码结果…');
    const res = await EcardPlatform.scanConsume(raw);
    if (res.redirectUrl.length > 0) {
      RouterBus.openWeb(res.redirectUrl, '扫码服务', false, true);
    } else if (res.ok) {
      RouterBus.toast(`${res.title}：${res.message}`);
      CardRepository.load().catch(() => {});
    } else {
      RouterBus.toast(res.message || '扫码处理失败');
    }
  }

  onConfigurationUpdate(newConfig: Configuration): void {
    const isDark = newConfig.colorMode === ConfigurationConstant.ColorMode.COLOR_MODE_DARK;
    AppStorage.setOrCreate<boolean>(KEY_STORAGE_IS_DARK, isDark);
  }

  onWindowStageCreate(windowStage: window.WindowStage): void {
    windowStage.loadContent('pages/Index', (err) => {
      if (err.code) {
        hilog.error(DOMAIN, 'MyDUT', 'Failed to load Index: %{public}s', JSON.stringify(err));
        return;
      }
      this.setupWindowInsets(windowStage);
      this.flushPendingRoute();
    });
  }

  private setupWindowInsets(windowStage: window.WindowStage): void {
    try {
      const win = windowStage.getMainWindowSync();
      win.setWindowLayoutFullScreen(true).catch(() => {});
      const uiCtx = win.getUIContext();
      const applyAreas = (): void => {
        try {
          const sys = win.getWindowAvoidArea(window.AvoidAreaType.TYPE_SYSTEM);
          const nav = win.getWindowAvoidArea(window.AvoidAreaType.TYPE_NAVIGATION_INDICATOR);
          AppStorage.setOrCreate<number>(KEY_STORAGE_STATUS_BAR, Math.max(0, uiCtx.px2vp(sys.topRect.height)));
          AppStorage.setOrCreate<number>(KEY_STORAGE_NAV_BAR, Math.max(0, uiCtx.px2vp(nav.bottomRect.height)));
        } catch (_e) {
          AppStorage.setOrCreate<number>(KEY_STORAGE_STATUS_BAR, 36);
          AppStorage.setOrCreate<number>(KEY_STORAGE_NAV_BAR, 16);
        }
      };
      applyAreas();
      win.on('avoidAreaChange', () => applyAreas());
    } catch (_e) {
      AppStorage.setOrCreate<number>(KEY_STORAGE_STATUS_BAR, 36);
      AppStorage.setOrCreate<number>(KEY_STORAGE_NAV_BAR, 16);
    }
  }

  onForeground(): void {
    LoginBus.refresh();
    WidgetUpdater.refreshAll();
    const now = Date.now();
    if (now - this.lastSessionRefresh >= REFRESH_THROTTLE_MS) {
      this.lastSessionRefresh = now;
      SessionRefresher.ensure(false).catch(() => {});
      SessionRefresher.ensureSkey().catch(() => {});
    }
    LoginBus.bumpRefreshKey();
  }
}
