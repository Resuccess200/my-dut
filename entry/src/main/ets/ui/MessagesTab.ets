import { AppearanceStore, KEY_STORAGE_APPEARANCE_REV, KEY_STORAGE_IS_DARK, ThemePalette } from '../data/Appearance';
import { AuthManager, KEY_STORAGE_LOGGED_IN, KEY_STORAGE_REFRESH } from '../data/AuthManager';
import { GalleryBanner, GalleryRepository } from '../data/GalleryRepository';
import { MessageBlock, MessageContent } from '../data/MessageContent';
import { CampusMessage, KEY_STORAGE_UNREAD, MessageRepository } from '../data/MessageRepository';
import { KEY_STORAGE_STATUS_BAR, RouterBus } from '../utils/RouterBus';
import { formatHm, formatRelativeDateLabel, LinkifiedTextView } from './CommonViews';

interface MessageGroup {
  label: string;
  items: CampusMessage[];
}

function groupByDate(list: CampusMessage[]): MessageGroup[] {
  const groups: MessageGroup[] = [];
  const map: Map<string, CampusMessage[]> = new Map<string, CampusMessage[]>();
  for (let i = 0; i < list.length; i++) {
    const label = formatRelativeDateLabel(list[i].timeMillis);
    let bucket = map.get(label);
    if (!bucket) {
      bucket = [];
      map.set(label, bucket);
      groups.push({ label: label, items: bucket });
    }
    bucket.push(list[i]);
  }
  return groups;
}

function previewText(raw: string): string {
  const blocks = MessageContent.parse(raw);
  if (blocks.length > 0) {
    const b = blocks[0];
    return (b.description || b.title || '点击查看图文消息').trim();
  }
  return raw.replace(/<[^>]*>/g, ' ').replace(/\s+/g, ' ').trim();
}

@Component
export struct MessagesTab {
  @StorageProp(KEY_STORAGE_LOGGED_IN) @Watch('onReload') loggedIn: boolean = false;
  @StorageProp(KEY_STORAGE_REFRESH) @Watch('onReload') refreshKey: number = 0;
  @StorageProp(KEY_STORAGE_UNREAD) unreadCount: number = 0;
  @StorageProp(KEY_STORAGE_APPEARANCE_REV) appearanceRev: number = 0;
  @StorageProp(KEY_STORAGE_IS_DARK) sysDark: boolean = false;
  @StorageProp(KEY_STORAGE_STATUS_BAR) statusBarVp: number = 36;

  @State messages: CampusMessage[] = [];
  @State banners: GalleryBanner[] = [];
  @State loading: boolean = false;
  @State pullRefreshing: boolean = false;
  @State errorText: string = '';
  @State selected: CampusMessage | null = null;
  @State detailLoading: boolean = false;

  private pal(): ThemePalette {
    const _a = this.appearanceRev;
    const _d = this.sysDark;
    return AppearanceStore.palette();
  }

  aboutToAppear(): void {
    this.messages = MessageRepository.loadCache();
    this.refresh(false).catch(() => {});
  }

  onReload(): void {
    this.messages = MessageRepository.loadCache();
    this.refresh(false).catch(() => {});
  }

  private async refresh(forceBanner: boolean): Promise<void> {
    if (!this.loggedIn) {
      this.messages = [];
      this.banners = [];
      this.errorText = '';
      return;
    }
    this.loading = true;
    this.errorText = '';
    try {
      const results = await Promise.all([
        MessageRepository.poll(false),
        GalleryRepository.load(forceBanner)
      ]);
      const feed = results[0];
      this.messages = feed.messages;
      this.errorText = feed.error ?? '';
      this.banners = results[1];
    } finally {
      this.loading = false;
      this.pullRefreshing = false;
    }
  }

  private async openMessage(msg: CampusMessage): Promise<void> {
    this.messages = MessageRepository.markRead(msg.id);
    const updated = msg.copyWithRead(true);
    const url = MessageContent.primaryUrl(updated.content);
    if (url.length > 0) {
      AuthManager.injectSession();
      RouterBus.openWeb(url, updated.title || '消息详情', false, true);
      return;
    }
    this.selected = updated;
    if (updated.content.trim().length === 0) {
      this.detailLoading = true;
      const detail = await MessageRepository.fetchDetail(updated);
      this.detailLoading = false;
      if (this.selected && this.selected.id === updated.id) {
        this.selected = detail;
      }
      this.messages = MessageRepository.loadCache();
    }
  }

  @Builder
  private buildDetailSheet(msg: CampusMessage) {
    Stack({ alignContent: Alignment.Bottom }) {
      Column()
        .width('100%')
        .height('100%')
        .backgroundColor('#66000000')
        .onClick(() => {
          this.selected = null;
        })
      Column({ space: 12 }) {
        Row() {
          Column({ space: 2 }) {
            Text(msg.title)
              .fontSize(17)
              .fontWeight(600)
              .fontColor(this.pal().onSurface)
            Text(`${msg.source} · ${msg.type}${msg.timeMillis > 0 ? ` · ${formatRelativeDateLabel(msg.timeMillis)} ${formatHm(msg.timeMillis)}` : ''}`)
              .fontSize(12)
              .fontColor(this.pal().onSurfaceVariant)
          }
          .alignItems(HorizontalAlign.Start)
          .layoutWeight(1)
          Text('关闭')
            .fontSize(14)
            .fontColor(this.pal().primary)
            .padding(6)
            .onClick(() => {
              this.selected = null;
            })
        }
        .width('100%')

        if (this.detailLoading) {
          Row({ space: 8 }) {
            LoadingProgress().width(24).height(24).color(this.pal().primary)
            Text('正在加载正文…').fontSize(13).fontColor(this.pal().onSurfaceVariant)
          }
          .padding({ top: 16, bottom: 16 })
        } else {
          Scroll() {
            Column({ space: 10 }) {
              if (MessageContent.parse(msg.content).length > 0) {
                ForEach(MessageContent.parse(msg.content), (block: MessageBlock) => {
                  Column({ space: 6 }) {
                    if (block.picUrl.length > 0) {
                      Image(block.picUrl)
                        .width('100%')
                        .height(160)
                        .borderRadius(12)
                        .objectFit(ImageFit.Cover)
                    }
                    if (block.title.length > 0) {
                      Text(block.title)
                        .fontSize(15)
                        .fontWeight(600)
                        .fontColor(this.pal().onSurface)
                    }
                    if (block.description.length > 0) {
                      Text(block.description)
                        .fontSize(13)
                        .lineHeight(20)
                        .fontColor(this.pal().onSurfaceVariant)
                    }
                    if (block.url.length > 0) {
                      Button('查看原文')
                        .height(34)
                        .fontSize(13)
                        .backgroundColor(this.pal().primaryContainer)
                        .fontColor(this.pal().onPrimaryContainer)
                        .onClick(() => {
                          this.selected = null;
                          AuthManager.injectSession();
                          RouterBus.openWeb(block.url, block.title || msg.title, false, true);
                        })
                    }
                  }
                  .width('100%')
                  .padding(12)
                  .borderRadius(14)
                  .backgroundColor(this.pal().surfaceCardSoft)
                  .alignItems(HorizontalAlign.Start)
                })
              } else {
                LinkifiedTextView({
                  content: msg.content.trim().length > 0 ? msg.content : '该消息暂无正文内容。',
                  fontSizeVal: 14,
                  textColor: this.pal().onSurface,
                  linkColor: this.pal().primary
                })
              }
            }
            .width('100%')
            .alignItems(HorizontalAlign.Start)
          }
          .constraintSize({ maxHeight: 420 })
        }
      }
      .width('100%')
      .padding(20)
      .borderRadius({ topLeft: 24, topRight: 24 })
      .backgroundColor(this.pal().background)
    }
    .width('100%')
    .height('100%')
  }

  build() {
    Stack() {
      Column() {
        Row({ space: 8 }) {
          Text('消息')
            .fontSize(26)
            .fontWeight(FontWeight.Bold)
            .fontColor(this.pal().onSurface)
          if (this.unreadCount > 0) {
            Text(this.unreadCount > 99 ? '99+' : `${this.unreadCount}`)
              .fontSize(11)
              .fontWeight(600)
              .fontColor(this.pal().onPrimary)
              .backgroundColor(this.pal().primary)
              .borderRadius(10)
              .padding({ left: 7, right: 7, top: 2, bottom: 2 })
          }
          Blank()
          if (this.unreadCount > 0) {
            Text('全部已读')
              .fontSize(13)
              .fontColor(this.pal().primary)
              .padding({ left: 8, right: 8, top: 6, bottom: 6 })
              .onClick(() => {
                this.messages = MessageRepository.markAllRead();
                RouterBus.toast('已全部标为已读');
              })
          }
          Stack({ alignContent: Alignment.Center }) {
            SymbolGlyph($r('sys.symbol.arrow_clockwise'))
              .fontSize(20)
              .fontColor([this.pal().onSurface])
          }
          .width(36)
          .height(36)
          .borderRadius(18)
          .onClick(() => {
            this.refresh(true).catch(() => {});
          })
        }
        .width('100%')
        .padding({ left: 18, right: 14, top: this.statusBarVp + 10, bottom: 10 })

        Refresh({ refreshing: $$this.pullRefreshing }) {
          List({ space: 10 }) {
          if (this.banners.length > 0) {
            ListItem() {
              Swiper() {
                ForEach(this.banners, (b: GalleryBanner) => {
                  Image(b.picUri)
                    .width('100%')
                    .height(148)
                    .borderRadius(18)
                    .objectFit(ImageFit.Cover)
                    .accessibilityText(b.title)
                    .onClick(() => {
                      if (b.url.startsWith('http')) {
                        AuthManager.injectSession();
                        RouterBus.openWeb(b.url, b.title || '校园资讯', false, true);
                      }
                    })
                }, (b: GalleryBanner) => b.id + b.picUri)
              }
              .autoPlay(this.banners.length > 1)
              .interval(4500)
              .width('100%')
              .height(148)
            }
          }

          if (!this.loggedIn) {
            ListItem() {
              Column({ space: 8 }) {
                Text('登录后接收校园消息')
                  .fontSize(16)
                  .fontWeight(600)
                  .fontColor(this.pal().onPrimaryContainer)
                Text('使用账号密码登录可自动拉取学校通知与应用消息。')
                  .fontSize(12)
                  .fontColor(this.pal().onPrimaryContainer)
                Button('去登录')
                  .height(36)
                  .fontSize(13)
                  .backgroundColor(this.pal().primary)
                  .fontColor(this.pal().onPrimary)
                  .margin({ top: 4 })
                  .onClick(() => RouterBus.openLogin())
              }
              .width('100%')
              .padding(18)
              .borderRadius(20)
              .backgroundColor(this.pal().primaryContainer)
              .alignItems(HorizontalAlign.Start)
            }
          } else {
            if (this.errorText.length > 0) {
              ListItem() {
                Text(this.errorText)
                  .fontSize(12)
                  .fontColor(this.pal().error)
                  .padding({ left: 4, right: 4 })
              }
            }
            if (this.messages.length === 0 && !this.loading) {
              ListItem() {
                Column({ space: 6 }) {
                  Text('暂时没有新消息')
                    .fontSize(15)
                    .fontWeight(FontWeight.Medium)
                    .fontColor(this.pal().onSurface)
                  Text('新到达的校园通知会自动保存在这里，点右上角可手动刷新。')
                    .fontSize(12)
                    .fontColor(this.pal().onSurfaceVariant)
                    .textAlign(TextAlign.Center)
                }
                .width('100%')
                .padding(36)
                .alignItems(HorizontalAlign.Center)
              }
            } else {
              ForEach(groupByDate(this.messages), (group: MessageGroup) => {
                ListItem() {
                  Column({ space: 8 }) {
                    Text(group.label)
                      .fontSize(12)
                      .fontWeight(600)
                      .fontColor(this.pal().onSurfaceVariant)
                      .padding({ left: 4, top: 6 })
                    ForEach(group.items, (msg: CampusMessage) => {
                      Column({ space: 4 }) {
                        Row({ space: 6 }) {
                          if (!msg.isRead) {
                            Column()
                              .width(8)
                              .height(8)
                              .borderRadius(4)
                              .backgroundColor(this.pal().primary)
                          }
                          Text(msg.title)
                            .fontSize(15)
                            .fontWeight(msg.isRead ? 400 : 600)
                            .fontColor(this.pal().onSurface)
                            .layoutWeight(1)
                            .maxLines(1)
                            .textOverflow({ overflow: TextOverflow.Ellipsis })
                          Text(formatHm(msg.timeMillis))
                            .fontSize(11)
                            .fontColor(this.pal().onSurfaceVariant)
                        }
                        .width('100%')
                        .alignItems(VerticalAlign.Center)
                        Text(previewText(msg.content) || msg.type)
                          .fontSize(13)
                          .fontColor(this.pal().onSurfaceVariant)
                          .maxLines(2)
                          .textOverflow({ overflow: TextOverflow.Ellipsis })
                        Text(`${msg.source} · ${msg.type}`)
                          .fontSize(11)
                          .fontColor(this.pal().onSurfaceVariant)
                          .margin({ top: 2 })
                      }
                      .width('100%')
                      .padding(14)
                      .borderRadius(16)
                      .alignItems(HorizontalAlign.Start)
                      .backgroundColor(msg.isRead ? this.pal().surfaceCardSoft : this.pal().surfaceCard)
                      .onClick(() => {
                        this.openMessage(msg).catch(() => {});
                      })
                    }, (m: CampusMessage) => `${m.id}_${m.isRead}`)
                  }
                  .width('100%')
                  .alignItems(HorizontalAlign.Start)
                }
              }, (g: MessageGroup) => g.label)
            }
          }
        }
        .width('100%')
        .height('100%')
        .padding({ left: 18, right: 18, bottom: 16 })
        .scrollBar(BarState.Off)
        }
        .width('100%')
        .layoutWeight(1)
        .onRefreshing(() => {
          this.refresh(true).catch(() => {
            this.pullRefreshing = false;
          });
        })
      }
      .width('100%')
      .height('100%')

      if (this.selected !== null) {
        this.buildDetailSheet(this.selected)
      }
    }
    .width('100%')
    .height('100%')
  }
}
