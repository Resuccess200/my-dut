import { JsonUtil } from '../utils/JsonUtil';
import { HttpUtil } from '../utils/HttpUtil';
import { AuthManager } from './AuthManager';
import { Diagnostics } from './Diagnostics';
import { WhistleAuth } from './WhistleAuth';
import { WhistleHttp } from './WhistleHttp';

function pad2(n: number): string {
  return n < 10 ? `0${n}` : `${n}`;
}

/**
 * 教务 CAS 票据与 whistlekey 的按需续期（串行互斥）。
 */
export class SessionRefresher {
  private static inflight: Promise<boolean> | null = null;
  private static reloginInflight: Promise<boolean> | null = null;
  private static lastReloginAttemptAt: number = 0;

  static async silentRelogin(force: boolean = false): Promise<boolean> {
    const stu = AuthManager.savedStudentNumber();
    const pwd = AuthManager.savedPassword();
    if (stu.length === 0 || pwd.length === 0) {
      return false;
    }
    if (!force && Date.now() - SessionRefresher.lastReloginAttemptAt < 30000) {
      return false;
    }
    if (SessionRefresher.reloginInflight !== null) {
      return await SessionRefresher.reloginInflight;
    }
    const task = (async (): Promise<boolean> => {
      SessionRefresher.lastReloginAttemptAt = Date.now();
      try {
        const res = await WhistleAuth.login(stu, pwd, '');
        if (res.ok && res.session) {
          AuthManager.saveWhistleSession(res.session);
          Diagnostics.log('凭证静默续期成功');
          return true;
        }
        Diagnostics.log(`凭证静默续期未通过: ${res.needCaptcha ? '需验证码' : (res.errorMessage || '失败')}`);
      } catch (_e) {
        Diagnostics.log('凭证静默续期异常');
      }
      return false;
    })();
    SessionRefresher.reloginInflight = task;
    try {
      return await task;
    } finally {
      if (SessionRefresher.reloginInflight === task) {
        SessionRefresher.reloginInflight = null;
      }
    }
  }

  static async ensure(force: boolean = false): Promise<boolean> {
    if (SessionRefresher.inflight !== null) {
      return await SessionRefresher.inflight;
    }
    const task = SessionRefresher.runEnsure(force);
    SessionRefresher.inflight = task;
    try {
      return await task;
    } finally {
      if (SessionRefresher.inflight === task) {
        SessionRefresher.inflight = null;
      }
    }
  }

  private static async runEnsure(force: boolean): Promise<boolean> {
    if (!AuthManager.skey()) {
      if (AuthManager.hasSavedCredentials()) {
        return await SessionRefresher.silentRelogin(force);
      }
      return false;
    }
    AuthManager.injectSession();
    if (!force && !AuthManager.casRefreshDue()) {
      return true;
    }
    if (await SessionRefresher.refreshCas()) {
      return true;
    }
    Diagnostics.log('换票失败，回退真实请求');
    if (await SessionRefresher.touchJxglSession()) {
      return true;
    }
    if (AuthManager.hasSavedCredentials()) {
      return await SessionRefresher.silentRelogin(force);
    }
    return false;
  }

  private static async touchJxglSession(): Promise<boolean> {
    const isLogin = (finalUrl: string, body: string): boolean =>
      finalUrl.indexOf('sso.dlut.edu.cn') >= 0 ||
      finalUrl.indexOf('/student/login') >= 0 ||
      body.indexOf('<title>统一身份认证') >= 0 ||
      body.indexOf('统一身份认证平台') >= 0 ||
      body.indexOf('<title>登入页面') >= 0;

    const sso = await HttpUtil.requestWithWebCookies('http://jxgl.dlut.edu.cn/student/ucas-sso/login');
    if (sso.code === 0 || isLogin(sso.headers['x-final-url'] ?? '', sso.body)) {
      return false;
    }
    const page = await HttpUtil.requestWithWebCookies('http://jxgl.dlut.edu.cn/student/for-std/course-table');
    return page.code > 0 && page.code < 400 && !isLogin(page.headers['x-final-url'] ?? '', page.body);
  }

  static async ensureSkey(): Promise<void> {
    if (!AuthManager.skeyRefreshDue()) {
      return;
    }
    const params = WhistleHttp.mergeParams(
      [['m', 'statistics'], ['a', 'getSkeyInfo']],
      WhistleHttp.commonParams()
    );
    const resp = await WhistleHttp.call(WhistleHttp.BASE, params, 'GET');
    const root = JsonUtil.parseObj(resp.body);
    const data = JsonUtil.getObj(root, 'data');
    const skey = JsonUtil.getStr(data, 'skey', '').trim();
    if (resp.code < 200 || resp.code >= 300 || !root || JsonUtil.getNum(root, 'ret', -1) !== 0 || skey.length === 0) {
      AuthManager.markSkeyStatus(
        `失败 http=${resp.code} ret=${JsonUtil.getNum(root, 'ret', -1)} errcode=${JsonUtil.getNum(root, 'errcode', 0)}`
      );
      Diagnostics.log(`skey续期失败 ${AuthManager.skeyRefreshStatus()}`);
      if (AuthManager.hasSavedCredentials()) {
        await SessionRefresher.silentRelogin(false);
      }
      return;
    }
    const expires = JsonUtil.getOptNum(data, 'expires_skey');
    const expInt = expires !== null && expires > 0 ? Math.floor(expires) : null;
    AuthManager.updateSkey(skey, expInt);
    const d = new Date();
    const stamp = `${pad2(d.getMonth() + 1)}-${pad2(d.getDate())} ${pad2(d.getHours())}:${pad2(d.getMinutes())}`;
    AuthManager.markSkeyStatus(`成功 ${stamp} 有效期${expInt !== null ? expInt : '未知'}h`);
    Diagnostics.log(`skey续期成功 有效期${expInt !== null ? expInt : '未知'}h`);
  }

  private static async refreshCas(): Promise<boolean> {
    const tgtJson = AuthManager.tgtJson();
    const pword = AuthManager.pword();
    const student = AuthManager.studentNumber();
    if (!tgtJson || !pword || !student) {
      return false;
    }
    const params = WhistleHttp.mergeParams(
      [
        ['m', 'user'],
        ['a', 'checkCasService'],
        ['tgtinfo', tgtJson],
        ['pword', pword],
        ['student_number', student]
      ],
      WhistleHttp.commonParams()
    );
    const resp = await WhistleHttp.call(WhistleHttp.BASE, params, 'GET');
    const root = JsonUtil.parseObj(resp.body);
    const data = JsonUtil.getObj(root, 'data');
    const code = JsonUtil.getNum(data, 'code', 0);
    const tgt = JsonUtil.getArr(data, 'tgtinfo');
    if (resp.code < 200 || resp.code >= 300 || !root || JsonUtil.getNum(root, 'ret', -1) !== 0 ||
      code === 401 || tgt.length === 0) {
      Diagnostics.log(
        `换票失败 http=${resp.code} ret=${JsonUtil.getNum(root, 'ret', -1)} ` +
        `errcode=${JsonUtil.getNum(root, 'errcode', 0)} code=${code} tgt=${tgt.length}`
      );
      return false;
    }
    AuthManager.updateCasSession(JSON.stringify(tgt), JsonUtil.getOptStr(data, 'pword'));
    Diagnostics.log(`换票成功 ${tgt.length} 张`);
    return true;
  }
}
