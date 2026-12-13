import { GradeCourse, GradeData } from '../data/AcademicModels';
import { AppearanceStore, KEY_STORAGE_APPEARANCE_REV, KEY_STORAGE_IS_DARK, ThemePalette } from '../data/Appearance';
import { AuthManager } from '../data/AuthManager';
import { ModuleCatalog } from '../data/ModuleCatalog';
import { SchoolAppRepository } from '../data/SchoolAppRepository';
import { SessionRefresher } from '../data/SessionRefresher';
import { SportsPlatform } from '../data/SportsPlatform';
import { RouterBus } from '../utils/RouterBus';
import { AcademicHiddenWeb } from '../web/HiddenWebHost';
import { FailureView, LoadingView, TopBar } from './CommonViews';

@Component
export struct GradePage {
  @StorageProp(KEY_STORAGE_APPEARANCE_REV) rev: number = 0;
  @StorageProp(KEY_STORAGE_IS_DARK) sysDark: boolean = false;
  @State loading: boolean = true;
  @State loadingSub: string = '正在从培养方案实时接口读取成绩…';
  @State gradeData: GradeData | null = null;
  @State readerSeq: number = 0;
  @State errorTitle: string = '';
  @State errorMsg: string = '';
  @State needLogin: boolean = false;
  private autoRetried: boolean = false;

  private pal(): ThemePalette {
    const _r = this.rev;
    const _d = this.sysDark;
    return AppearanceStore.palette();
  }

  aboutToAppear(): void {
    RouterBus.setDiagPage('Grade');
    this.autoRetried = false;
    this.startLoad().catch(() => {});
  }

  private async startLoad(): Promise<void> {
    this.readerSeq = 0;
    this.loading = true;
    this.loadingSub = '正在从培养方案实时接口读取成绩…';
    this.errorTitle = '';
    this.errorMsg = '';
    this.needLogin = false;
    await SessionRefresher.ensure(false);
    this.readerSeq = Date.now();
  }

  private async handleNeedLogin(msg: string): Promise<void> {
    this.readerSeq = 0;
    if (!this.autoRetried) {
      this.autoRetried = true;
      this.loading = true;
      this.loadingSub = '正在恢复登录态，重新连接教务系统…';
      const renewed = await SessionRefresher.ensure(true);
      if (renewed) {
        this.readerSeq = Date.now();
        return;
      }
    }
    this.loading = false;
    this.errorTitle = '需要重新登录';
    this.errorMsg = msg;
    this.needLogin = true;
  }

  private async openOfficialGrade(auto: boolean, fallbackMsg?: string): Promise<void> {
    this.readerSeq = 0;
    const entry = await SchoolAppRepository.resolve(['成绩查询', '成绩'], 'grade_query', true);
    if (entry) {
      AuthManager.injectSession();
      const url = SportsPlatform.officialUrl(entry.url, entry.type, AuthManager.verify());
      if (auto) {
        RouterBus.replaceWithWeb(url, '成绩查询', false, false);
      } else {
        RouterBus.openWeb(url, '成绩查询', false, false);
      }
      return;
    }
    if (!auto) {
      AuthManager.injectSession();
      RouterBus.openWeb(ModuleCatalog.GRADE_URL, '成绩查询（网页版）', true, false);
      return;
    }
    this.loading = false;
    this.errorTitle = '成绩暂时没读到';
    this.errorMsg = fallbackMsg ?? '原版成绩入口暂时没有打开，请稍后重试。';
    this.needLogin = !AuthManager.isLoggedIn();
  }

  private coursesIn(semester: string): GradeCourse[] {
    if (!this.gradeData) {
      return [];
    }
    return this.gradeData.courses.filter((c: GradeCourse) => c.semester === semester);
  }

  build() {
    NavDestination() {
      Stack() {
        Column() {
          TopBar({
            title: '成绩查询',
            showRefresh: true,
            onRefresh: () => {
              this.autoRetried = false;
              this.startLoad().catch(() => {});
            },
            actionText: '网页版',
            onAction: () => {
              this.openOfficialGrade(false).catch(() => {});
            }
          })

          if (this.loading) {
            LoadingView({ title: '正在读取成绩…', subtitle: this.loadingSub })
          } else if (this.gradeData === null) {
            FailureView({
              title: this.errorTitle || '成绩读取失败',
              message: this.errorMsg,
              primaryLabel: this.needLogin ? '去登录' : '重试',
              onPrimary: () => {
                if (this.needLogin) {
                  RouterBus.openLogin();
                } else {
                  this.autoRetried = false;
                  this.startLoad().catch(() => {});
                }
              },
              secondaryLabel: '打开网页版',
              onSecondary: () => {
                AuthManager.injectSession();
                RouterBus.openWeb(ModuleCatalog.GRADE_URL, '成绩查询（网页版）', true, false);
              }
            })
          } else {
            Scroll() {
              Column({ space: 14 }) {
                Column({ space: 10 }) {
                  Text(`${this.gradeData.courses.length} 门课程 · ${this.gradeData.semesters().length} 个分组`)
                    .fontSize(12)
                    .fontColor(this.pal().onPrimaryContainer)
                  Row() {
                    Column({ space: 2 }) {
                      Text('总学分').fontSize(11).fontColor(this.pal().onPrimaryContainer)
                      Text(this.gradeData.totalCredits().toFixed(1))
                        .fontSize(22).fontWeight(FontWeight.Bold).fontColor(this.pal().onPrimaryContainer)
                    }.layoutWeight(1).alignItems(HorizontalAlign.Start)
                    Column({ space: 2 }) {
                      Text('加权均分').fontSize(11).fontColor(this.pal().onPrimaryContainer)
                      Text(this.gradeData.weightedAverage() !== null ? this.gradeData.weightedAverage()!.toFixed(1) : '—')
                        .fontSize(22).fontWeight(FontWeight.Bold).fontColor(this.pal().onPrimaryContainer)
                    }.layoutWeight(1).alignItems(HorizontalAlign.Start)
                    Column({ space: 2 }) {
                      Text('平均绩点').fontSize(11).fontColor(this.pal().onPrimaryContainer)
                      Text(this.gradeData.gpa() !== null ? this.gradeData.gpa()!.toFixed(2) : '—')
                        .fontSize(22).fontWeight(FontWeight.Bold).fontColor(this.pal().onPrimaryContainer)
                    }.layoutWeight(1).alignItems(HorizontalAlign.Start)
                  }.width('100%')
                  Text('按大工 5.0 制换算（60 分对应 1.0，每增 1 分 +0.1）；等级制课程不计入绩点。')
                    .fontSize(11)
                    .fontColor(this.pal().onPrimaryContainer)
                    .opacity(0.8)
                }
                .width('100%')
                .padding(18)
                .borderRadius(22)
                .backgroundColor(this.pal().primaryContainer)
                .alignItems(HorizontalAlign.Start)

                ForEach(this.gradeData.semesters(), (sem: string) => {
                  Column({ space: 8 }) {
                    Row() {
                      Text(sem)
                        .fontSize(14)
                        .fontWeight(600)
                        .fontColor(this.pal().onSurface)
                        .layoutWeight(1)
                      Text(`${this.coursesIn(sem).length} 门`)
                        .fontSize(12)
                        .fontColor(this.pal().onSurfaceVariant)
                    }.width('100%').padding({ left: 4, right: 4, top: 4 })

                    ForEach(this.coursesIn(sem), (c: GradeCourse) => {
                      Row({ space: 12 }) {
                        Column({ space: 3 }) {
                          Text(c.name)
                            .fontSize(15)
                            .fontWeight(FontWeight.Medium)
                            .fontColor(this.pal().onSurface)
                          Text([c.code, c.credit ? `${c.credit} 学分` : null, c.type].filter((x) => x !== null).join(' · '))
                            .fontSize(12)
                            .fontColor(this.pal().onSurfaceVariant)
                        }
                        .alignItems(HorizontalAlign.Start)
                        .layoutWeight(1)

                        Column({ space: 2 }) {
                          Text(c.score ?? '—')
                            .fontSize(20)
                            .fontWeight(FontWeight.Bold)
                            .fontColor(this.pal().primary)
                          if (c.gpa) {
                            Text(`绩点 ${c.gpa}`)
                              .fontSize(11)
                              .fontColor(this.pal().onSurfaceVariant)
                          }
                        }
                        .alignItems(HorizontalAlign.End)
                      }
                      .width('100%')
                      .padding(14)
                      .borderRadius(16)
                      .backgroundColor(this.pal().surfaceCard)
                    })
                  }
                  .width('100%')
                  .alignItems(HorizontalAlign.Start)
                }, (s: string) => s)
              }
              .width('100%')
              .padding({ left: 18, right: 18, top: 8, bottom: 24 })
            }
            .width('100%')
            .layoutWeight(1)
          }
        }
        .width('100%')
        .height('100%')
        .backgroundColor(this.pal().background)

        if (this.readerSeq > 0) {
          AcademicHiddenWeb({
            kind: 'grade',
            onGrade: (data: GradeData) => {
              this.readerSeq = 0;
              this.gradeData = data;
              this.loading = false;
            },
            onNeedLogin: (msg: string) => {
              this.handleNeedLogin(msg).catch(() => {});
            },
            onError: (msg: string) => {
              this.openOfficialGrade(true, msg).catch(() => {});
            }
          })
        }
      }
      .width('100%')
      .height('100%')
    }
    .hideTitleBar(true)
  }
}
