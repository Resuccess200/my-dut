import { AppearanceStore, KEY_STORAGE_APPEARANCE_REV, KEY_STORAGE_IS_DARK, ThemePalette } from '../data/Appearance';
import { AuthManager } from '../data/AuthManager';
import { Diagnostics } from '../data/Diagnostics';
import { HomeShortcutStore } from '../data/HomeShortcutStore';
import { ModuleCatalog } from '../data/ModuleCatalog';
import { NetworkRepository } from '../data/NetworkRepository';
import { OfficialAppEntry, OfficialAppRepository } from '../data/OfficialAppRepository';
import { OfficialServiceBootstrap } from '../data/OfficialServiceBootstrap';
import { OfficialServiceStore } from '../data/OfficialServiceStore';
import { SessionRefresher } from '../data/SessionRefresher';
import { SportsPlatform } from '../data/SportsPlatform';
import { RouterBus } from '../utils/RouterBus';
import { FailureView, LoadingView, OfficialBadgeIcon, TopBar } from './CommonViews';

@Component
export struct AllServicesPage {
  @StorageProp(KEY_STORAGE_APPEARANCE_REV) rev: number = 0;
  @StorageProp(KEY_STORAGE_IS_DARK) sysDark: boolean = false;
  @State loading: boolean = true;
  @State entries: OfficialAppEntry[] = [];
  @State fromCache: boolean = false;
  @State savedAt: number = 0;
  @State errorMsg: string = '';
  @State needLogin: boolean = false;
  @State keyword: string = '';
  @State addedIds: string[] = [];

  private pal(): ThemePalette {
    const _r = this.rev;
    const _d = this.sysDark;
    return AppearanceStore.palette();
  }

  aboutToAppear(): void {
    this.syncAdded();
    this.load(false).catch(() => {});
  }

  private syncAdded(): void {
    this.addedIds = Array.from(OfficialServiceStore.addedIds());
  }

  private async load(force: boolean): Promise<void> {
    this.loading = true;
    this.errorMsg = '';
    this.needLogin = false;
    RouterBus.setDiagPage('AllServices', '列表=加载中');
    await SessionRefresher.ensureSkey();
    AuthManager.injectSession();
    const res = await OfficialAppRepository.load(force);
    this.loading = false;
    if (res.ok) {
      this.entries = res.entries;
      this.fromCache = res.fromCache;
      this.savedAt = res.savedAt;
      if (OfficialServiceBootstrap.seed(res.entries, !res.fromCache) > 0) {
        this.syncAdded();
      }
      const last = Diagnostics.lastEntry() ?? '无';
      RouterBus.setDiagPage('AllServices', `列表=${res.fromCache ? '缓存' : '刚拉取'}(${res.entries.length})\n最近入口=${last}`);
    } else {
      this.errorMsg = res.message;
      this.needLogin = res.needLogin;
      RouterBus.setDiagPage('AllServices', `列表=失败：${res.message}`);
    }
  }

  private filtered(): OfficialAppEntry[] {
    const q = this.keyword.trim().toLowerCase();
    if (q.length === 0) {
      return this.entries;
    }
    return this.entries.filter((e: OfficialAppEntry) =>
      e.name.toLowerCase().indexOf(q) >= 0 ||
      e.description.toLowerCase().indexOf(q) >= 0 ||
      (e.category !== null && e.category.toLowerCase().indexOf(q) >= 0) ||
      e.typeLabel().toLowerCase().indexOf(q) >= 0
    );
  }

  private isAdded(entry: OfficialAppEntry): boolean {
    return this.addedIds.indexOf(OfficialServiceStore.idFor(entry)) >= 0;
  }

  private openEntry(entry: OfficialAppEntry): void {
    const raw = entry.url.trim();
    if (!raw.startsWith('http')) {
      RouterBus.toast('该服务暂不支持在网页打开');
      return;
    }
    AuthManager.injectSession();
    const targetRaw = /^https?:\/\/smart\.lib\.dlut\.edu\.cn\/?$/i.test(raw)
      ? ModuleCatalog.SMART_LIBRARY
      : raw;
    const resolved = SportsPlatform.officialUrl(targetRaw, entry.type, AuthManager.verify());
    Diagnostics.recordEntry(entry.name, entry.type, resolved, entry.openWith);
    RouterBus.openWeb(resolved, entry.name.trim() || '原版服务', false, true);
  }

  private toggleAdd(entry: OfficialAppEntry): void {
    if (this.isAdded(entry)) {
      const id = OfficialServiceStore.idFor(entry);
      OfficialServiceStore.remove(id);
      HomeShortcutStore.save(HomeShortcutStore.load().filter((x: string) => x !== id));
      this.syncAdded();
      RouterBus.toast('已从服务列表移除');
    } else {
      if (OfficialServiceStore.add(entry)) {
        this.syncAdded();
        RouterBus.toast('已加入服务列表');
      } else {
        RouterBus.toast('该入口暂不支持加入');
      }
    }
  }

  build() {
    NavDestination() {
      Column() {
        TopBar({
          title: '全部服务',
          showRefresh: true,
          onRefresh: () => {
            this.load(true).catch(() => {});
          }
        })

        if (this.loading) {
          LoadingView({ title: '正在拉取学校原版服务列表…' })
        } else if (this.errorMsg.length > 0 && this.entries.length === 0) {
          FailureView({
            title: this.needLogin ? '需要重新登录' : '未能获取服务列表',
            message: this.errorMsg,
            primaryLabel: this.needLogin ? '去登录' : '重试',
            onPrimary: () => {
              if (this.needLogin) {
                RouterBus.openLogin();
              } else {
                this.load(true).catch(() => {});
              }
            }
          })
        } else {
          Column({ space: 8 }) {
            TextInput({ placeholder: '搜索名称、分类或类型…', text: this.keyword })
              .height(44)
              .fontSize(14)
              .fontColor(this.pal().onSurface)
              .placeholderColor(this.pal().onSurfaceVariant)
              .backgroundColor(this.pal().surfaceCard)
              .borderRadius(14)
              .padding({ left: 14, right: 14 })
              .onChange((v: string) => {
                this.keyword = v;
              })

            Text(`共 ${this.filtered().length} / ${this.entries.length} 项${this.savedAt > 0 ? ` · ${this.fromCache ? '缓存于 ' : '更新于 '}${NetworkRepository.timeText(this.savedAt)}` : ''}`)
              .fontSize(11)
              .fontColor(this.pal().onSurfaceVariant)
              .width('100%')
          }
          .padding({ left: 16, right: 16, top: 4, bottom: 8 })

          List({ space: 8 }) {
            ForEach(this.filtered(), (entry: OfficialAppEntry) => {
              ListItem() {
                Row({ space: 12 }) {
                  OfficialBadgeIcon({
                    serviceName: entry.name,
                    isOfficial: true,
                    iconUrl: entry.icon,
                    glyph: entry.type.toLowerCase() === 'native' ? 'square_grid_2x2' : 'globe',
                    bgColor: this.pal().primaryContainer,
                    fgColor: this.pal().onPrimaryContainer,
                    boxSize: 42
                  })
                  Column({ space: 2 }) {
                    Row({ space: 6 }) {
                      Text(entry.name)
                        .fontSize(15)
                        .fontWeight(FontWeight.Medium)
                        .fontColor(this.pal().onSurface)
                        .layoutWeight(1)
                        .maxLines(1)
                        .textOverflow({ overflow: TextOverflow.Ellipsis })
                      Text(entry.typeLabel())
                        .fontSize(10)
                        .fontColor(this.pal().onSecondaryContainer)
                        .backgroundColor(this.pal().secondaryContainer)
                        .borderRadius(8)
                        .padding({ left: 6, right: 6, top: 2, bottom: 2 })
                    }.width('100%')
                    if (entry.description.trim().length > 0) {
                      Text(entry.description)
                        .fontSize(12)
                        .fontColor(this.pal().onSurfaceVariant)
                        .maxLines(1)
                        .textOverflow({ overflow: TextOverflow.Ellipsis })
                    }
                    Text(!entry.url.trim().startsWith('http') ? '暂不支持' : (this.isAdded(entry) ? '已加入服务' : '点按直接打开'))
                      .fontSize(11)
                      .fontColor(!entry.url.trim().startsWith('http') ? this.pal().onSurfaceVariant
                        : (this.isAdded(entry) ? this.pal().primary : this.pal().onSurfaceVariant))
                  }
                  .alignItems(HorizontalAlign.Start)
                  .layoutWeight(1)

                  if (entry.url.trim().startsWith('http')) {
                    Text(this.isAdded(entry) ? '移除' : '+ 加入')
                      .fontSize(12)
                      .fontWeight(FontWeight.Medium)
                      .fontColor(this.isAdded(entry) ? this.pal().error : this.pal().primary)
                      .padding({ left: 10, right: 10, top: 6, bottom: 6 })
                      .borderRadius(12)
                      .backgroundColor(this.pal().surfaceCardSoft)
                      .onClick(() => this.toggleAdd(entry))
                  }
                }
                .width('100%')
                .padding(12)
                .borderRadius(16)
                .backgroundColor(this.pal().surfaceCard)
                .onClick(() => this.openEntry(entry))
              }
            }, (e: OfficialAppEntry, idx: number) => `${e.appId}_${e.name}_${idx}_${this.isAdded(e)}`)
          }
          .width('100%')
          .layoutWeight(1)
          .padding({ left: 16, right: 16, bottom: 16 })
        }
      }
      .width('100%')
      .height('100%')
      .backgroundColor(this.pal().background)
    }
    .hideTitleBar(true)
    .onShown(() => {
      if (this.needLogin && AuthManager.isLoggedIn()) {
        this.load(true).catch(() => {});
      }
    })
  }
}
