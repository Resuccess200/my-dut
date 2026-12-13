import { AppearanceStore, KEY_STORAGE_APPEARANCE_REV, KEY_STORAGE_IS_DARK, ThemePalette } from '../data/Appearance';
import { AuthManager, LoginBus } from '../data/AuthManager';
import { EcardPlatform } from '../data/EcardPlatform';
import { WhistleAuth } from '../data/WhistleAuth';
import { RouterBus } from '../utils/RouterBus';
import { TopBar } from './CommonViews';

@Component
export struct LoginPage {
  @StorageProp(KEY_STORAGE_APPEARANCE_REV) rev: number = 0;
  @StorageProp(KEY_STORAGE_IS_DARK) sysDark: boolean = false;
  @State studentNumber: string = '';
  @State password: string = '';
  @State rememberPassword: boolean = true;
  @State loading: boolean = false;
  @State errorText: string = '';
  @State showCaptcha: boolean = false;
  @State captchaBase64: string = '';
  @State captchaCode: string = '';
  @State refreshingCaptcha: boolean = false;

  private pal(): ThemePalette {
    const _r = this.rev;
    const _d = this.sysDark;
    return AppearanceStore.palette();
  }

  aboutToAppear(): void {
    RouterBus.setDiagPage('Login');
    this.studentNumber = AuthManager.savedStudentNumber();
    this.rememberPassword = AuthManager.isRememberPassword();
    this.password = this.rememberPassword ? AuthManager.savedPassword() : '';
  }

  private async submit(code: string): Promise<void> {
    const stu = this.studentNumber.trim();
    const pwd = this.password;
    if (stu.length === 0 || pwd.length === 0) {
      this.errorText = '请输入学号和密码';
      return;
    }
    this.loading = true;
    this.errorText = '';
    try {
      const res = await WhistleAuth.login(stu, pwd, code.trim());
      if (res.ok && res.session) {
        AuthManager.saveCredentials(stu, pwd, this.rememberPassword);
        AuthManager.saveWhistleSession(res.session);
        EcardPlatform.invalidateMemoryCache();
        EcardPlatform.ensureSession(true).catch(() => {});
        LoginBus.bumpRefreshKey();
        this.showCaptcha = false;
        RouterBus.toast('登录成功');
        RouterBus.pop();
        return;
      }
      if (res.needCaptcha) {
        this.showCaptcha = true;
        this.captchaCode = '';
        if (res.captchaBase64.length > 0) {
          this.captchaBase64 = res.captchaBase64;
        } else {
          await this.reloadCaptcha();
        }
        return;
      }
      this.showCaptcha = false;
      this.errorText = res.errorMessage || '登录失败';
    } finally {
      this.loading = false;
    }
  }

  private async reloadCaptcha(): Promise<void> {
    this.refreshingCaptcha = true;
    try {
      this.captchaBase64 = await WhistleAuth.fetchCaptcha(this.studentNumber.trim());
    } finally {
      this.refreshingCaptcha = false;
    }
  }

  private captchaUri(): string {
    const raw = this.captchaBase64.trim();
    if (raw.length === 0) {
      return '';
    }
    return raw.startsWith('data:') ? raw : `data:image/png;base64,${raw}`;
  }

  build() {
    NavDestination() {
      Stack() {
        Column() {
          TopBar({ title: '登录' })
          Scroll() {
            Column({ space: 14 }) {
              Column({ space: 6 }) {
                Text('登录方式说明')
                  .fontSize(14)
                  .fontWeight(600)
                  .fontColor(this.pal().onPrimaryContainer)
                Text('• 账号密码登录：完整功能（课表、成绩、考试、玉兰卡、消息、体育平台与盘锦校园网 SSO），会顶掉官方 i大工登录态。\n• 网页登录：可与官方 i大工共存，但缺少 verify 令牌，部分轻应用与体育入口不可用。')
                  .fontSize(12)
                  .lineHeight(18)
                  .fontColor(this.pal().onPrimaryContainer)
              }
              .width('100%')
              .padding(16)
              .borderRadius(18)
              .backgroundColor(this.pal().primaryContainer)
              .alignItems(HorizontalAlign.Start)

              Column({ space: 6 }) {
                Text('学号 / 一卡通号')
                  .fontSize(12)
                  .fontColor(this.pal().onSurfaceVariant)
                TextInput({ placeholder: '请输入学号', text: this.studentNumber })
                  .enableAutoFill(false)
                  .height(48)
                  .fontSize(15)
                  .fontColor(this.pal().onSurface)
                  .placeholderColor(this.pal().onSurfaceVariant)
                  .backgroundColor(this.pal().surfaceCard)
                  .borderRadius(14)
                  .padding({ left: 14, right: 14 })
                  .onChange((v: string) => {
                    this.studentNumber = v;
                  })
              }
              .width('100%')
              .alignItems(HorizontalAlign.Start)

              Column({ space: 6 }) {
                Text('统一身份认证密码')
                  .fontSize(12)
                  .fontColor(this.pal().onSurfaceVariant)
                TextInput({ placeholder: '请输入密码', text: this.password })
                  .type(InputType.Password)
                  .enableAutoFill(false)
                  .height(48)
                  .fontSize(15)
                  .fontColor(this.pal().onSurface)
                  .placeholderColor(this.pal().onSurfaceVariant)
                  .backgroundColor(this.pal().surfaceCard)
                  .borderRadius(14)
                  .padding({ left: 14, right: 14 })
                  .onChange((v: string) => {
                    this.password = v;
                  })
              }
              .width('100%')
              .alignItems(HorizontalAlign.Start)

              Row() {
                Column({ space: 2 }) {
                  Text('记住密码')
                    .fontSize(14)
                    .fontWeight(FontWeight.Medium)
                    .fontColor(this.pal().onSurface)
                  Text('自动填充密码并在玉兰卡/票据失效时静默续期')
                    .fontSize(11)
                    .fontColor(this.pal().onSurfaceVariant)
                }
                .alignItems(HorizontalAlign.Start)
                .layoutWeight(1)

                Toggle({ type: ToggleType.Switch, isOn: this.rememberPassword })
                  .selectedColor(this.pal().primary)
                  .onChange((v: boolean) => {
                    this.rememberPassword = v;
                    AuthManager.setRememberPassword(v);
                  })
              }
              .width('100%')
              .padding({ left: 14, right: 14, top: 10, bottom: 10 })
              .borderRadius(14)
              .backgroundColor(this.pal().surfaceCard)

              if (this.errorText.length > 0) {
                Text(this.errorText)
                  .fontSize(13)
                  .fontColor(this.pal().error)
                  .width('100%')
              }

              Button(this.loading ? '正在登录…' : '登录')
                .width('100%')
                .height(48)
                .fontSize(15)
                .fontWeight(600)
                .backgroundColor(this.pal().primary)
                .fontColor(this.pal().onPrimary)
                .borderRadius(24)
                .enabled(!this.loading)
                .onClick(() => {
                  this.submit('').catch(() => {});
                })

              Column({ space: 4 }) {
                Text('隐私与安全')
                  .fontSize(13)
                  .fontWeight(FontWeight.Medium)
                  .fontColor(this.pal().onSurface)
                Text('密码使用与官方客户端一致的 RSA 公钥加密后直发大连理工大学服务器。开启「记住密码」后仅以本机设备密钥 AES 加密保存在本地，可随时关闭清除。')
                  .fontSize(12)
                  .lineHeight(18)
                  .fontColor(this.pal().onSurfaceVariant)
              }
              .width('100%')
              .padding(14)
              .borderRadius(16)
              .backgroundColor(this.pal().surfaceCardSoft)
              .alignItems(HorizontalAlign.Start)

              Text('网页登录（可与官方 i大工共存）')
                .fontSize(14)
                .fontColor(this.pal().primary)
                .padding({ top: 10, bottom: 10 })
                .onClick(() => {
                  RouterBus.pop();
                  RouterBus.openWebLogin();
                })
            }
            .width('100%')
            .padding({ left: 20, right: 20, top: 8, bottom: 28 })
          }
          .width('100%')
          .layoutWeight(1)
        }
        .width('100%')
        .height('100%')
        .backgroundColor(this.pal().background)

        if (this.showCaptcha) {
          Stack({ alignContent: Alignment.Center }) {
            Column()
              .width('100%')
              .height('100%')
              .backgroundColor('#66000000')
              .onClick(() => {
                this.showCaptcha = false;
              })
            Column({ space: 12 }) {
              Text('图片验证码')
                .fontSize(17)
                .fontWeight(600)
                .fontColor(this.pal().onSurface)
              Row({ space: 10 }) {
                if (this.captchaUri().length > 0) {
                  Image(this.captchaUri())
                    .width(136)
                    .height(48)
                    .borderRadius(8)
                    .objectFit(ImageFit.Contain)
                    .backgroundColor('#FFFFFF')
                } else {
                  Column()
                    .width(136)
                    .height(48)
                    .borderRadius(8)
                    .backgroundColor(this.pal().surfaceCard)
                }
                Text(this.refreshingCaptcha ? '刷新中…' : '换一张')
                  .fontSize(13)
                  .fontColor(this.pal().primary)
                  .padding(8)
                  .onClick(() => {
                    this.reloadCaptcha().catch(() => {});
                  })
              }
              .alignItems(VerticalAlign.Center)
              TextInput({ placeholder: '输入 4 位验证码', text: this.captchaCode })
                .height(44)
                .fontSize(15)
                .fontColor(this.pal().onSurface)
                .backgroundColor(this.pal().surfaceCard)
                .borderRadius(12)
                .padding({ left: 12, right: 12 })
                .onChange((v: string) => {
                  this.captchaCode = v;
                })
              Row({ space: 10 }) {
                Blank()
                Text('取消')
                  .fontSize(14)
                  .fontColor(this.pal().onSurfaceVariant)
                  .padding({ left: 12, right: 12, top: 8, bottom: 8 })
                  .onClick(() => {
                    this.showCaptcha = false;
                  })
                Button('验证并登录')
                  .height(38)
                  .fontSize(14)
                  .backgroundColor(this.pal().primary)
                  .fontColor(this.pal().onPrimary)
                  .enabled(!this.loading && this.captchaCode.trim().length > 0)
                  .onClick(() => {
                    this.submit(this.captchaCode).catch(() => {});
                  })
              }
              .width('100%')
            }
            .width('84%')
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
    .hideTitleBar(true)
  }
}
