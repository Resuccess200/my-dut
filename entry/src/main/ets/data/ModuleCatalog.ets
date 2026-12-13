export enum ModuleCategory {
  STUDY = '学习',
  LIFE = '生活',
  CAMPUS = '校园'
}

/**
 * 入口来源：自建服务和学校原版服务显式分离，即使同名也互不混同、互不顶替。
 */
export enum ModuleOrigin {
  BUILT_IN = 'BUILT_IN',
  OFFICIAL = 'OFFICIAL'
}

export class CampusModule {
  id: string;
  name: string;
  description: string;
  url: string;
  category: ModuleCategory;
  iconGlyph: string;
  needsLogin: boolean;
  desktopMode: boolean;
  note: string | null;
  iconUrl: string | null;
  officialType: string | null;
  officialAppId: string | null;
  origin: ModuleOrigin;

  constructor(
    id: string,
    name: string,
    description: string,
    url: string,
    category: ModuleCategory,
    iconGlyph: string,
    needsLogin: boolean = true,
    desktopMode: boolean = false,
    note: string | null = null,
    iconUrl: string | null = null,
    officialType: string | null = null,
    officialAppId: string | null = null,
    origin: ModuleOrigin = ModuleOrigin.BUILT_IN
  ) {
    this.id = id;
    this.name = name;
    this.description = description;
    this.url = url;
    this.category = category;
    this.iconGlyph = iconGlyph;
    this.needsLogin = needsLogin;
    this.desktopMode = desktopMode;
    this.note = note;
    this.iconUrl = iconUrl;
    this.officialType = officialType;
    this.officialAppId = officialAppId;
    this.origin = origin;
  }

  /** 只由来源决定，不由名字或 id 推断：自建永远不是原版，原版也永远不是自建。 */
  get isOfficial(): boolean {
    return this.origin === ModuleOrigin.OFFICIAL;
  }
}

export class ModuleCatalog {
  static readonly SSO_LOGIN = 'https://sso.dlut.edu.cn/cas/login';
  static readonly JXGL = 'http://jxgl.dlut.edu.cn/student/ucas-sso/login';
  static readonly JXGL_MOBILE = 'http://jxgl.dlut.edu.cn/cas-auth/jasig/cas/login?from=rj';
  static readonly JXGL_HOME = 'http://jxgl.dlut.edu.cn/student/';
  static readonly JXGL_COURSE = 'http://jxgl.dlut.edu.cn/student/for-std/course-table';
  static readonly GRADE_URL = 'http://jxgl.dlut.edu.cn/student/for-std/grade/sheet';
  static readonly PROGRAM_URL = 'http://jxgl.dlut.edu.cn/student/for-std/program';
  static readonly EXAM_URL = 'http://jxgl.dlut.edu.cn/student/for-std/exam-arrange';
  static readonly EHALL = 'https://ehall.dlut.edu.cn/';
  static readonly SMART_LIBRARY = 'https://smart.lib.dlut.edu.cn/caslogin/';
  static readonly LIBRARY_BORROW =
    'https://sso.dlut.edu.cn/cas/login?service=' +
    'https%3A%2F%2Fopac.lib.dlut.edu.cn%3A443%2Fmeta-local%2Fopac%2Fcas%2Frosetta&from=rj';
  static readonly ACTIVITY_SIGNUP =
    'https://api.m.dlut.edu.cn/oauth/authorize?client_id=9qXqHnRQuhhViycC' +
    '&redirect_uri=https%3a%2f%2flightapp.m.dlut.edu.cn%2fcheck%2fticketonline' +
    '&response_type=code&scope=base_api&state=dlut';
  static readonly NETWORK_SELF =
    'https://api.m.dlut.edu.cn/oauth/authorize?client_id=9qXqHnRQuhhViycC' +
    '&redirect_uri=https%3a%2f%2flightapp.m.dlut.edu.cn%2fcheck%2fnethelp' +
    '&response_type=code&scope=base_api&state=dlut';
  static readonly PANJIN_NETWORK_SELF = 'http://pjrz.dlut.edu.cn/sam-self/';
  static readonly PANJIN_NETWORK_INDEX = 'http://pjrz.dlut.edu.cn/sam-self/index';
  static readonly SMART_XUEGONG = '';
  static readonly CAMPUS_MAP =
    'https://webvpn.dlut.edu.cn/http/57787a7876706e323032336b6579402475191256f80f865ae449fe2ddfb88b';
  static readonly ECARD_HOME =
    'https://api.m.dlut.edu.cn/oauth/authorize' +
    '?client_id=19b32196decf419a' +
    '&redirect_uri=https%3A%2F%2Fcard.m.dlut.edu.cn%2Fhomerj%2FopenRjOAuthPage' +
    '&response_type=code&scope=base_api&state=weishao';
  static readonly ECARD_RECHARGE =
    'https://card.m.dlut.edu.cn/cardpay/openCardPayNew?displayflag&id&openid';
  static readonly ECARD_TRANSACTIONS =
    'https://card.m.dlut.edu.cn/selftrade/openQueryCardSelfTrade?displayflag&id&openid';
  static readonly ECARD_NETPAY =
    'https://card.m.dlut.edu.cn/netpay/openNetPay?displayflag&id&openid';

  static readonly modules: CampusModule[] = [
    new CampusModule('schedule', '我的课表', '按周查看课程、教室与老师', ModuleCatalog.JXGL_COURSE, ModuleCategory.STUDY, 'calendar', true, true, '原生'),
    new CampusModule('exam', '考试安排', '期末考试时间、考场与座位', ModuleCatalog.EXAM_URL, ModuleCategory.STUDY, 'calendar_badge_clock', true, true, '原生'),
    new CampusModule('physique', '体质测评', '体测安排、成绩与免测申请', '', ModuleCategory.STUDY, 'sport', true, false, '体育平台'),
    new CampusModule('ecard', '玉兰卡', '余额、虚拟卡、充值与全套服务', ModuleCatalog.ECARD_HOME, ModuleCategory.LIFE, 'creditcard', true, false, '原生'),
    new CampusModule('virtual_card', '虚拟卡', '玉兰卡动态付款码，直达刷码消费', '', ModuleCategory.LIFE, 'qrcode', true, false, '原生'),
    new CampusModule('network', '网络自助', '校园网流量、网费与自助服务', ModuleCatalog.NETWORK_SELF, ModuleCategory.LIFE, 'wifi', false, false, '原生'),
    new CampusModule('campus_map', '校园地图', '教学楼、食堂、场馆位置与导航', ModuleCatalog.CAMPUS_MAP, ModuleCategory.CAMPUS, 'map', false, false, '网页')
  ];

  static readonly QUICK_ACCESS_IDS: string[] = [
    'schedule', 'virtual_card', 'ecard', 'physique'
  ];

  static byId(id: string): CampusModule | null {
    for (let i = 0; i < ModuleCatalog.modules.length; i++) {
      if (ModuleCatalog.modules[i].id === id) {
        return ModuleCatalog.modules[i];
      }
    }
    return null;
  }
}
