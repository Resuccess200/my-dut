import { AppearanceStore, KEY_STORAGE_APPEARANCE_REV, KEY_STORAGE_IS_DARK, ThemePalette } from '../data/Appearance';
import { HomeShortcutStore, KEY_STORAGE_SHORTCUTS_REV } from '../data/HomeShortcutStore';
import { CampusModule, ModuleCatalog, ModuleCategory, ModuleOrigin } from '../data/ModuleCatalog';
import { KEY_STORAGE_OFFICIAL_REV, OfficialServiceStore } from '../data/OfficialServiceStore';
import { KEY_STORAGE_STATUS_BAR, RouterBus } from '../utils/RouterBus';
import { OfficialBadgeIcon } from './CommonViews';

const CATEGORIES: ModuleCategory[] = [ModuleCategory.STUDY, ModuleCategory.LIFE, ModuleCategory.CAMPUS];

@Component
export struct ServicesTab {
  @StorageProp(KEY_STORAGE_OFFICIAL_REV) officialRev: number = 0;
  @StorageProp(KEY_STORAGE_SHORTCUTS_REV) shortcutRev: number = 0;
  @StorageProp(KEY_STORAGE_APPEARANCE_REV) appearanceRev: number = 0;
  @StorageProp(KEY_STORAGE_IS_DARK) sysDark: boolean = false;
  @StorageProp(KEY_STORAGE_STATUS_BAR) statusBarVp: number = 36;
  @State keyword: string = '';

  private pal(): ThemePalette {
    const _a = this.appearanceRev;
    const _d = this.sysDark;
    return AppearanceStore.palette();
  }

  private allModules(): CampusModule[] {
    const _r = this.officialRev;
    return ModuleCatalog.modules.concat(OfficialServiceStore.load());
  }

  private filteredByCategory(cat: ModuleCategory): CampusModule[] {
    const q = this.keyword.trim().toLowerCase();
    return this.allModules().filter((m: CampusModule) => {
      if (m.category !== cat) {
        return false;
      }
      if (q.length === 0) {
        return true;
      }
      return m.name.toLowerCase().indexOf(q) >= 0 ||
        m.description.toLowerCase().indexOf(q) >= 0 ||
        (m.note !== null && m.note.toLowerCase().indexOf(q) >= 0);
    });
  }

  private isPinnedHome(id: string): boolean {
    const _r = this.shortcutRev;
    return HomeShortcutStore.has(id);
  }

  private toggleHomePin(mod: CampusModule): void {
    if (HomeShortcutStore.has(mod.id)) {
      HomeShortcutStore.remove(mod.id);
      RouterBus.toast(`已从首页移除「${mod.name}」`);
    } else {
      HomeShortcutStore.add(mod.id);
      RouterBus.toast(`「${mod.name}」已添加到首页常用服务`);
    }
  }

  private removeOfficial(mod: CampusModule): void {
    OfficialServiceStore.remove(mod.id);
    const nextIds = HomeShortcutStore.load().filter((id: string) => id !== mod.id);
    HomeShortcutStore.save(nextIds);
    RouterBus.toast('已从服务列表移除');
  }

  build() {
    Column() {
      Row({ space: 8 }) {
        Text('服务')
          .fontSize(26)
          .fontWeight(FontWeight.Bold)
          .fontColor(this.pal().onSurface)
        Text(`${this.allModules().length}`)
          .fontSize(12)
          .fontColor(this.pal().onSurfaceVariant)
          .margin({ top: 6 })
        Blank()
        Text('全部服务 ›')
          .fontSize(14)
          .fontWeight(FontWeight.Medium)
          .fontColor(this.pal().primary)
          .padding({ left: 10, right: 6, top: 6, bottom: 6 })
          .onClick(() => RouterBus.push('AllServices'))
      }
      .width('100%')
      .padding({ left: 18, right: 14, top: this.statusBarVp + 10, bottom: 8 })

      TextInput({ placeholder: '搜索服务名称或简介…', text: this.keyword })
        .width('92%')
        .height(44)
        .fontSize(14)
        .fontColor(this.pal().onSurface)
        .placeholderColor(this.pal().onSurfaceVariant)
        .backgroundColor(this.pal().surfaceCard)
        .borderRadius(16)
        .padding({ left: 14, right: 14 })
        .margin({ bottom: 6 })
        .onChange((val: string) => {
          this.keyword = val;
        })

      Text('长按任意服务可快速固定到首页常用服务')
        .fontSize(11)
        .fontColor(this.pal().onSurfaceVariant)
        .width('92%')
        .margin({ bottom: 8 })

      Scroll() {
        Column({ space: 14 }) {
          ForEach(CATEGORIES, (cat: ModuleCategory) => {
            if (this.filteredByCategory(cat).length > 0) {
              Column({ space: 8 }) {
                Text(cat)
                  .fontSize(13)
                  .fontWeight(600)
                  .fontColor(this.pal().onSurfaceVariant)
                  .padding({ left: 4 })
                Column() {
                  ForEach(this.filteredByCategory(cat), (mod: CampusModule, idx: number) => {
                    Column() {
                      if (idx > 0) {
                        Divider()
                          .color(this.pal().outline)
                          .opacity(0.4)
                          .margin({ left: 66, right: 16 })
                      }
                      Row({ space: 12 }) {
                        OfficialBadgeIcon({
                          serviceName: mod.name,
                          isOfficial: mod.isOfficial,
                          iconUrl: mod.iconUrl,
                          glyph: mod.iconGlyph,
                          bgColor: this.pal().primaryContainer,
                          fgColor: this.pal().onPrimaryContainer,
                          boxSize: 42
                        })
                        Column({ space: 2 }) {
                          Row({ space: 6 }) {
                            Text(mod.name)
                              .fontSize(15)
                              .fontWeight(FontWeight.Medium)
                              .fontColor(this.pal().onSurface)
                            if (mod.note !== null) {
                              Text(mod.note)
                                .fontSize(10)
                                .fontColor(this.pal().onSecondaryContainer)
                                .backgroundColor(this.pal().secondaryContainer)
                                .borderRadius(8)
                                .padding({ left: 6, right: 6, top: 2, bottom: 2 })
                            }
                            if (this.isPinnedHome(mod.id)) {
                              Text('首页')
                                .fontSize(10)
                                .fontColor(this.pal().onPrimaryContainer)
                                .backgroundColor(this.pal().primaryContainer)
                                .borderRadius(8)
                                .padding({ left: 6, right: 6, top: 2, bottom: 2 })
                            }
                          }
                          Text(mod.description)
                            .fontSize(12)
                            .fontColor(this.pal().onSurfaceVariant)
                            .maxLines(1)
                            .textOverflow({ overflow: TextOverflow.Ellipsis })
                        }
                        .alignItems(HorizontalAlign.Start)
                        .layoutWeight(1)

                        if (mod.origin === ModuleOrigin.OFFICIAL) {
                          Text('移除')
                            .fontSize(12)
                            .fontColor(this.pal().error)
                            .padding(6)
                            .onClick(() => this.removeOfficial(mod))
                        } else {
                          SymbolGlyph($r('sys.symbol.chevron_right'))
                            .fontSize(16)
                            .fontColor([this.pal().onSurfaceVariant])
                        }
                      }
                      .width('100%')
                      .padding({ left: 14, right: 14, top: 12, bottom: 12 })
                      .onClick(() => RouterBus.openModule(mod))
                      .gesture(
                        LongPressGesture({ duration: 400 })
                          .onAction(() => this.toggleHomePin(mod))
                      )
                    }
                  }, (m: CampusModule, idx: number) => `${m.origin}_${m.id}_${idx === 0 ? '0' : '1'}_${this.isPinnedHome(m.id) ? 'p' : 'u'}`)
                }
                .width('100%')
                .borderRadius(20)
                .backgroundColor(this.pal().surfaceCard)
              }
              .width('100%')
              .alignItems(HorizontalAlign.Start)
            }
          }, (c: ModuleCategory) => c)

          Blank().height(16)
        }
        .width('100%')
        .padding({ left: 18, right: 18, top: 2, bottom: 16 })
      }
      .width('100%')
      .layoutWeight(1)
      .align(Alignment.TopStart)
      .scrollBar(BarState.Off)
    }
    .width('100%')
    .height('100%')
  }
}
