import { AppearanceStore, KEY_STORAGE_APPEARANCE_REV, KEY_STORAGE_IS_DARK, ThemePalette } from '../data/Appearance';
import { AppSettings, Campus, campusFromId, KEY_STORAGE_CAMPUS } from '../data/AppSettings';
import { AuthManager } from '../data/AuthManager';
import { Diagnostics } from '../data/Diagnostics';
import { EcardPlatform } from '../data/EcardPlatform';
import { ModuleCatalog } from '../data/ModuleCatalog';
import { NetworkRepository, NetworkStatus } from '../data/NetworkRepository';
import { SessionRefresher } from '../data/SessionRefresher';
import { RouterBus } from '../utils/RouterBus';
import { NetworkHiddenWeb, PanjinSsoHiddenWeb } from '../web/HiddenWebHost';
import { FailureView, LoadingView, TopBar } from './CommonViews';

interface DetailRow {
  label: string;
  value: string;
}

@Component
export struct NetworkPage {
  @StorageProp(KEY_STORAGE_CAMPUS) campusId: string = Campus.MAIN;
  @StorageProp(KEY_STORAGE_APPEARANCE_REV) rev: number = 0;
  @StorageProp(KEY_STORAGE_IS_DARK) sysDark: boolean = false;

  @State loading: boolean = true;
  @State status: NetworkStatus | null = null;
  @State fromCache: boolean = false;
  @State refreshing: boolean = false;
  @State pullRefreshing: boolean = false;
  @State needLogin: boolean = false;
  @State notice: string = '';
  @State failMessage: string = '';
  @State unit: 'GB' | 'MB' = 'GB';
  @State needMainWeb: boolean = false;
  @State panjinSsoSeq: number = 0;

  private gen: number = 0;
  private panjinRetriedForce: boolean = false;
  private lastRefreshAt: number = 0;
  private pendingRefreshOnShown: boolean = false;
  private activeCampus: Campus = Campus.MAIN;

  private pal(): ThemePalette {
    const _r = this.rev;
    const _d = this.sysDark;
    return AppearanceStore.palette();
  }

  private isPanjin(): boolean {
    return campusFromId(this.campusId) === Campus.PANJIN;
  }

  aboutToAppear(): void {
    RouterBus.setDiagPage('Network');
    this.load().catch(() => {});
  }

  private async load(): Promise<void> {
    this.gen += 1;
    const current = this.gen;
    const campus = AppSettings.campus();
    this.activeCampus = campus;
    this.lastRefreshAt = Date.now();
    this.needMainWeb = false;
    this.panjinSsoSeq = 0;
    this.panjinRetriedForce = false;
    this.needLogin = false;
    this.notice = '';
    this.failMessage = '';

    const cached = NetworkRepository.cached(campus);
    if (cached) {
      this.status = cached;
      this.fromCache = true;
      this.refreshing = true;
      this.loading = false;
    } else {
      this.status = null;
      this.fromCache = false;
      this.refreshing = true;
      this.loading = true;
    }

    if (campus === Campus.PANJIN) {
      const res = await NetworkRepository.loadPanjin();
      if (current !== this.gen) {
        return;
      }
      if (res.kind === 'ok' && res.status) {
        NetworkRepository.cache(res.status);
        this.status = res.status;
        this.fromCache = false;
        this.refreshing = false;
        this.pullRefreshing = false;
        this.loading = false;
      } else if (res.kind === 'need_login') {
        if (!AuthManager.isLoggedIn()) {
          this.applyFailure('请先登录统一身份认证，再同步盘锦校园网', true);
          return;
        }
        await SessionRefresher.ensure(false);
        if (current === this.gen) {
          this.panjinSsoSeq = current * 10 + 1;
        }
      } else {
        this.applyFailure(res.message, false);
      }
      return;
    }

    const res = await NetworkRepository.loadMain();
    if (current !== this.gen) {
      return;
    }
    if (res.kind === 'ok' && res.status) {
      const stable = NetworkRepository.stabilize(res.status);
      NetworkRepository.cache(stable);
      this.status = stable;
      this.fromCache = stable !== res.status;
      this.refreshing = false;
      this.pullRefreshing = false;
      this.loading = false;
    } else {
      this.needMainWeb = true;
    }
  }

  private applyFailure(message: string, needLogin: boolean): void {
    this.refreshing = false;
    this.pullRefreshing = false;
    this.loading = false;
    this.needLogin = needLogin;
    const cached = NetworkRepository.cached(this.activeCampus);
    if (cached) {
      this.status = cached;
      this.fromCache = true;
      this.notice = message;
    } else {
      this.status = null;
      this.failMessage = message;
    }
  }

  private async handlePanjinAuth(genAtStart: number, overviewJson: string): Promise<void> {
    this.panjinSsoSeq = 0;
    if (genAtStart !== this.gen) {
      return;
    }
    const refreshed = await NetworkRepository.loadPanjin();
    if (genAtStart !== this.gen) {
      return;
    }
    const parsed = refreshed.kind === 'ok' && refreshed.status
      ? refreshed.status
      : NetworkRepository.parsePanjinOverviewJson(overviewJson);
    if (parsed) {
      NetworkRepository.cache(parsed);
      this.status = parsed;
      this.fromCache = false;
      this.refreshing = false;
      this.loading = false;
      this.pullRefreshing = false;
    } else {
      this.applyFailure(refreshed.message || '盘锦校园网数据读取失败', refreshed.kind === 'need_login');
    }
  }

  private async handlePanjinNeedLogin(genAtStart: number, message: string): Promise<void> {
    this.panjinSsoSeq = 0;
    if (genAtStart !== this.gen) {
      return;
    }
    if (!this.panjinRetriedForce) {
      this.panjinRetriedForce = true;
      const renewed = await SessionRefresher.ensure(true);
      if (renewed && genAtStart === this.gen) {
        this.panjinSsoSeq = genAtStart * 10 + 2;
        return;
      }
    }
    this.applyFailure(message, true);
  }

  private openLogin(): void {
    this.pendingRefreshOnShown = true;
    RouterBus.openLogin();
  }

  private openWeb(): void {
    this.pendingRefreshOnShown = true;
    AuthManager.injectSession();
    const panjin = this.isPanjin();
    RouterBus.openWeb(
      panjin ? ModuleCatalog.PANJIN_NETWORK_SELF : ModuleCatalog.NETWORK_SELF,
      panjin ? '盘锦网络自助（网页版）' : '网络自助（网页版）',
      false,
      false
    );
  }

  private async openNetRecharge(): Promise<void> {
    this.pendingRefreshOnShown = true;
    AuthManager.injectSession();
    let sess = EcardPlatform.cachedSession();
    if (!sess || sess.openid.length === 0) {
      RouterBus.toast('正在打开网费充值…');
      sess = await EcardPlatform.ensureSession(false).catch(() => null);
    }
    if (sess && sess.openid.length > 0) {
      const url = `https://card.m.dlut.edu.cn/netpay/openNetPay?openid=${encodeURIComponent(sess.openid)}&displayflag=1&id=29`;
      RouterBus.openWeb(url, '网费充值', false, true);
    } else {
      RouterBus.openWeb(
        ModuleCatalog.ECARD_HOME,
        '网费充值',
        false,
        true,
        ModuleCatalog.ECARD_NETPAY,
        'openNetPay'
      );
    }
  }

  private detailRows(st: NetworkStatus): DetailRow[] {
    const out: DetailRow[] = [];
    if (st.packageName) {
      out.push({ label: '当前套餐', value: st.packageName });
    }
    if (st.periodDesc) {
      const val = st.remainingDays ? `${st.periodDesc}（剩 ${st.remainingDays} 天）` : st.periodDesc;
      out.push({ label: '计费周期', value: val });
    }
    if (st.feeOutYuan) {
      out.push({ label: '本周期消费', value: `¥${st.feeOutYuan}` });
    }
    return out;
  }

  build() {
    NavDestination() {
      Stack() {
        Column() {
          TopBar({
            title: this.isPanjin() ? '网络自助 · 盘锦' : '网络自助',
            showRefresh: true,
            onRefresh: () => {
              this.load().catch(() => {});
            },
            actionText: '网页版',
            onAction: () => this.openWeb()
          })

          if (this.loading && this.status === null) {
            LoadingView({
              title: '正在读取流量…',
              subtitle: this.isPanjin()
                ? '正在通过统一认证连接盘锦自助中心，首次同步可能需要几秒钟'
                : '读取校园网自助状态，通常几秒钟'
            })
          } else if (this.status === null) {
            FailureView({
              title: this.needLogin ? '需要登录' : '流量数据没读到',
              message: this.failMessage || '请稍后重试',
              primaryLabel: this.needLogin ? '去登录' : '重试',
              onPrimary: () => {
                if (this.needLogin) {
                  this.openLogin();
                } else {
                  this.load().catch(() => {});
                }
              },
              secondaryLabel: this.needLogin ? '重试' : '打开网页版',
              onSecondary: () => {
                if (this.needLogin) {
                  this.load().catch(() => {});
                } else {
                  this.openWeb();
                }
              },
              tertiaryLabel: this.needLogin ? '网页版' : '',
              onTertiary: () => this.openWeb()
            })
          } else {
            Refresh({ refreshing: $$this.pullRefreshing }) {
              Scroll() {
              Column({ space: 14 }) {
                Column({ space: 6 }) {
                  Row() {
                    Text('已用流量')
                      .fontSize(14)
                      .fontColor(this.pal().onPrimaryContainer)
                      .layoutWeight(1)
                    Text('点按切换单位')
                      .fontSize(11)
                      .fontColor(this.pal().onPrimaryContainer)
                      .backgroundColor('#1A000000')
                      .borderRadius(12)
                      .padding({ left: 10, right: 10, top: 4, bottom: 4 })
                  }.width('100%')
                  Text(NetworkRepository.formatBytes(this.status.usedBytes, this.unit))
                    .fontSize(34)
                    .fontWeight(FontWeight.Bold)
                    .fontColor(this.pal().onPrimaryContainer)
                    .margin({ top: 6 })
                  Text(this.status.totalBytes > 0
                    ? `套餐 ${NetworkRepository.formatQuotaGb(this.status.totalBytes)} · 剩余 ${NetworkRepository.formatBytes(this.status.remainingBytes(), this.unit)}`
                    : '按量计费或无免费流量包')
                    .fontSize(12)
                    .fontColor(this.pal().onPrimaryContainer)
                    .opacity(0.85)
                }
                .width('100%')
                .padding(22)
                .borderRadius(24)
                .backgroundColor(this.pal().primaryContainer)
                .alignItems(HorizontalAlign.Start)
                .onClick(() => {
                  this.unit = this.unit === 'GB' ? 'MB' : 'GB';
                })

                Row({ space: 12 }) {
                  Column({ space: 6 }) {
                    Text('剩余流量').fontSize(12).fontColor(this.pal().onSurfaceVariant)
                    Text(this.status.totalBytes > 0
                      ? NetworkRepository.formatBytes(this.status.remainingBytes(), 'GB')
                      : '—')
                      .fontSize(22).fontWeight(FontWeight.Bold).fontColor(this.pal().onSurface)
                  }
                  .layoutWeight(1)
                  .padding(16)
                  .borderRadius(20)
                  .backgroundColor(this.pal().surfaceCard)
                  .alignItems(HorizontalAlign.Start)

                  Column({ space: 6 }) {
                    Row() {
                      Text('网费余额')
                        .fontSize(12)
                        .fontColor(this.pal().onSurfaceVariant)
                        .layoutWeight(1)
                      Text('充值')
                        .fontSize(11)
                        .fontWeight(FontWeight.Medium)
                        .fontColor(this.pal().onPrimary)
                        .backgroundColor(this.pal().primary)
                        .borderRadius(10)
                        .padding({ left: 9, right: 9, top: 3, bottom: 3 })
                        .onClick(() => {
                          this.openNetRecharge().catch(() => {});
                        })
                    }
                    .width('100%')
                    .alignItems(VerticalAlign.Center)

                    Text(this.status.feeDisplayText())
                      .fontSize(22)
                      .fontWeight(FontWeight.Bold)
                      .fontColor(this.pal().onSurface)
                      .maxLines(1)
                      .textOverflow({ overflow: TextOverflow.Ellipsis })
                  }
                  .layoutWeight(1)
                  .padding(16)
                  .borderRadius(20)
                  .backgroundColor(this.pal().surfaceCard)
                  .alignItems(HorizontalAlign.Start)
                }.width('100%')

                if (this.detailRows(this.status).length > 0) {
                  Column() {
                    ForEach(this.detailRows(this.status), (row: DetailRow, idx: number) => {
                      Column() {
                        if (idx > 0) {
                          Divider().color(this.pal().outline).opacity(0.4).margin({ top: 10, bottom: 10 })
                        }
                        Row() {
                          Text(row.label).fontSize(13).fontColor(this.pal().onSurfaceVariant)
                          Text(row.value)
                            .fontSize(14)
                            .fontWeight(FontWeight.Medium)
                            .fontColor(this.pal().onSurface)
                            .textAlign(TextAlign.End)
                            .layoutWeight(1)
                        }.width('100%')
                      }
                    }, (r: DetailRow) => r.label)
                  }
                  .width('100%')
                  .padding({ left: 16, right: 16, top: 14, bottom: 14 })
                  .borderRadius(20)
                  .backgroundColor(this.pal().surfaceCard)
                }

                if (Diagnostics.enabled()) {
                  Text(`调试：来源=${this.status.source} 校区=${this.status.campus} 已用=${this.status.usedBytes} 总额=${this.status.totalBytes} 剩余=${this.status.remainingBytes()} 网费=${this.status.feeUnits ?? 'null'}`)
                    .fontSize(11)
                    .fontColor(this.pal().onSurfaceVariant)
                    .width('100%')
                }

                if (this.fromCache) {
                  if (this.refreshing) {
                    Text(`正在同步最新数据，当前显示上次记录（${NetworkRepository.timeText(this.status.updatedAt)}）。`)
                      .fontSize(12)
                      .fontColor(this.pal().onSurfaceVariant)
                      .width('100%')
                  } else {
                    Text(`${this.notice.length > 0 ? `${this.notice}；` : '这次没刷新成功，'}上面是上次同步的数据（${NetworkRepository.timeText(this.status.updatedAt)}）。`)
                      .fontSize(12)
                      .fontColor(this.pal().error)
                      .width('100%')
                    if (this.needLogin) {
                      Row({ space: 10 }) {
                        Button('去登录')
                          .height(36)
                          .fontSize(13)
                          .backgroundColor(this.pal().primaryContainer)
                          .fontColor(this.pal().onPrimaryContainer)
                          .onClick(() => this.openLogin())
                        Text('网页版登录')
                          .fontSize(13)
                          .fontColor(this.pal().primary)
                          .padding(8)
                          .onClick(() => this.openWeb())
                      }.width('100%')
                    }
                  }
                }

                Text(this.isPanjin()
                  ? '流量和网费来自盘锦校区锐捷自助中心；变更套餐、改密码、管理设备请点右上角网页版。'
                  : '流量和网费来自校园网自助系统；断网、改密码请点右上角网页版。')
                  .fontSize(12)
                  .lineHeight(18)
                  .fontColor(this.pal().onSurfaceVariant)
                  .width('100%')
              }
              .width('100%')
              .padding({ left: 20, right: 20, top: 10, bottom: 24 })
            }
            .width('100%')
            .height('100%')
            .align(Alignment.TopStart)
            }
            .width('100%')
            .layoutWeight(1)
            .onRefreshing(() => {
              this.load().catch(() => {
                this.pullRefreshing = false;
              });
            })
          }
        }
        .width('100%')
        .height('100%')
        .backgroundColor(this.pal().background)

        if (this.needMainWeb) {
          NetworkHiddenWeb({
            maxMs: 55000,
            onResult: (st: NetworkStatus) => {
              this.needMainWeb = false;
              const stable = NetworkRepository.stabilize(st);
              NetworkRepository.cache(stable);
              this.status = stable;
              this.fromCache = stable !== st;
              this.refreshing = false;
              this.loading = false;
              this.pullRefreshing = false;
            },
            onFailure: (msg: string) => {
              this.needMainWeb = false;
              this.applyFailure(msg, false);
            }
          })
        }

        if (this.panjinSsoSeq > 0) {
          PanjinSsoHiddenWeb({
            maxMs: 30000,
            onAuthenticated: (ov: string) => {
              this.handlePanjinAuth(this.gen, ov).catch(() => {});
            },
            onNeedLogin: (msg: string) => {
              this.handlePanjinNeedLogin(this.gen, msg).catch(() => {});
            },
            onError: (msg: string) => {
              this.panjinSsoSeq = 0;
              this.applyFailure(msg, false);
            }
          })
        }
      }
      .width('100%')
      .height('100%')
    }
    .hideTitleBar(true)
    .onShown(() => {
      const latest = AppSettings.campus();
      const changed = latest !== this.activeCampus;
      const busy = this.needMainWeb || this.panjinSsoSeq > 0;
      if (changed || this.pendingRefreshOnShown || (!busy && Date.now() - this.lastRefreshAt >= 30000)) {
        this.pendingRefreshOnShown = false;
        this.load().catch(() => {});
      }
    })
  }
}
