import { geoLocationManager } from '@kit.LocationKit';
import { ExamData, ExamRecord, GradeCourse, GradeData } from '../data/AcademicModels';
import { SportsPlatform } from '../data/SportsPlatform';
import { HttpUtil } from '../utils/HttpUtil';
import { JsonRecord, JsonUtil } from '../utils/JsonUtil';

export interface GcjPoint {
  lat: number;
  lng: number;
  accuracy: number;
}

const GEO_A = 6378245.0;
const GEO_EE = 0.00669342162296594323;

function outOfChina(lat: number, lng: number): boolean {
  return lng < 72.004 || lng > 137.8347 || lat < 0.8293 || lat > 55.8271;
}

function transformLat(x: number, y: number): number {
  let ret = -100.0 + 2.0 * x + 3.0 * y + 0.2 * y * y + 0.1 * x * y + 0.2 * Math.sqrt(Math.abs(x));
  ret += ((20.0 * Math.sin(6.0 * x * Math.PI) + 20.0 * Math.sin(2.0 * x * Math.PI)) * 2.0) / 3.0;
  ret += ((20.0 * Math.sin(y * Math.PI) + 40.0 * Math.sin((y / 3.0) * Math.PI)) * 2.0) / 3.0;
  ret += ((160.0 * Math.sin((y / 12.0) * Math.PI) + 320.0 * Math.sin((y * Math.PI) / 30.0)) * 2.0) / 3.0;
  return ret;
}

function transformLng(x: number, y: number): number {
  let ret = 300.0 + x + 2.0 * y + 0.1 * x * x + 0.1 * x * y + 0.1 * Math.sqrt(Math.abs(x));
  ret += ((20.0 * Math.sin(6.0 * x * Math.PI) + 20.0 * Math.sin(2.0 * x * Math.PI)) * 2.0) / 3.0;
  ret += ((20.0 * Math.sin(x * Math.PI) + 40.0 * Math.sin((x / 3.0) * Math.PI)) * 2.0) / 3.0;
  ret += ((150.0 * Math.sin((x / 12.0) * Math.PI) + 300.0 * Math.sin((x / 30.0) * Math.PI)) * 2.0) / 3.0;
  return ret;
}

export function wgs84ToGcj02(lat: number, lng: number, accuracy: number): GcjPoint {
  const acc = Math.max(10, accuracy);
  if (outOfChina(lat, lng)) {
    return { lat: lat, lng: lng, accuracy: acc };
  }
  let dLat = transformLat(lng - 105.0, lat - 35.0);
  let dLng = transformLng(lng - 105.0, lat - 35.0);
  const radLat = (lat / 180.0) * Math.PI;
  let magic = Math.sin(radLat);
  magic = 1 - GEO_EE * magic * magic;
  const sqrtMagic = Math.sqrt(magic);
  dLat = (dLat * 180.0) / (((GEO_A * (1 - GEO_EE)) / (magic * sqrtMagic)) * Math.PI);
  dLng = (dLng * 180.0) / ((GEO_A / sqrtMagic) * Math.cos(radLat) * Math.PI);
  return { lat: lat + dLat, lng: lng + dLng, accuracy: acc };
}

export async function fetchDeviceLocationGcj02(timeoutMs: number = 9000): Promise<GcjPoint | null> {
  try {
    const last = geoLocationManager.getLastLocation();
    if (last && Date.now() - last.timeStamp < 120000) {
      return wgs84ToGcj02(last.latitude, last.longitude, last.accuracy);
    }
  } catch (_e) {
    // fall through to fresh request
  }
  try {
    const req: geoLocationManager.SingleLocationRequest = {
      locatingPriority: geoLocationManager.LocatingPriority.PRIORITY_LOCATING_SPEED,
      locatingTimeoutMs: Math.max(3000, timeoutMs)
    };
    const loc = await geoLocationManager.getCurrentLocation(req);
    return wgs84ToGcj02(loc.latitude, loc.longitude, loc.accuracy);
  } catch (_e) {
    return null;
  }
}

export function mapGeoAppliesTo(url: string): boolean {
  const low = url.toLowerCase();
  if (low.startsWith('https://webvpn.dlut.edu.cn/http/57787a7876706e323032336b65794024')) {
    return true;
  }
  return HttpUtil.extractHost(url) === 'map.dlut.edu.cn';
}

export const MAP_GEO_SCRIPT: string = `(function() {
  if (window.__idutGeoHooked) return;
  window.__idutGeoHooked = true;
  var pending = {};
  var watches = {};
  var seq = 1;
  window.__idutGeoResolve = function(id, lat, lng, acc, err) {
    var cb = pending[id];
    if (!cb) return;
    delete pending[id];
    clearTimeout(cb.timer);
    if (err || lat === null || lng === null) {
      if (cb.fail) cb.fail({ code: 2, message: String(err || 'unavailable') });
    } else {
      cb.ok({
        coords: { latitude: lat, longitude: lng, accuracy: acc || 20, altitude: null, altitudeAccuracy: null, heading: null, speed: null },
        timestamp: Date.now()
      });
    }
  };
  function ask(ok, fail, options) {
    var id = 'g' + (seq++) + '_' + Date.now();
    var t = (options && options.timeout ? options.timeout : 9000) + 1000;
    pending[id] = {
      ok: ok,
      fail: fail,
      timer: setTimeout(function() { window.__idutGeoResolve(id, null, null, null, 'timeout'); }, t)
    };
    try {
      if (window.IdutGeo && window.IdutGeo.request) {
        window.IdutGeo.request(id);
      } else {
        window.__idutGeoResolve(id, null, null, null, 'no_bridge');
      }
    } catch (e) {
      window.__idutGeoResolve(id, null, null, null, String(e));
    }
  }
  var geo = {
    getCurrentPosition: function(ok, fail, options) { ask(ok, fail, options); },
    watchPosition: function(ok, fail, options) {
      var wid = seq++;
      ask(ok, fail, options);
      watches[wid] = setInterval(function() { ask(ok, fail, options); }, 5000);
      return wid;
    },
    clearWatch: function(wid) {
      if (watches[wid]) { clearInterval(watches[wid]); delete watches[wid]; }
    }
  };
  try {
    Object.defineProperty(Navigator.prototype, 'geolocation', { get: function() { return geo; }, configurable: true });
  } catch (e) {
    try { Object.defineProperty(navigator, 'geolocation', { value: geo, configurable: true }); } catch (e2) {}
  }
})();`;

export const CARD_BALANCE_SCRIPT: string = `(function() {
  try {
    var text = document.body ? document.body.innerText : '';
    for (var i = 0; i < window.frames.length; i++) {
      try { text += '\\n' + window.frames[i].document.body.innerText; } catch (e) {}
    }
    var m = text.match(/余额\\s*(?:（元）)?\\s*[：:]?\\s*(?:[¥￥]\\s*)?([0-9,]+(?:\\.[0-9]{1,2})?)/);
    return m ? m[1].replace(/,/g, '') : '';
  } catch (e) {
    return '';
  }
})();`;

export const NETWORK_WEB_SCRIPT: string = `(function() {
  try {
    var text = document.body ? document.body.innerText : '';
    for (var i = 0; i < window.frames.length; i++) {
      try { text += '\\n' + window.frames[i].document.body.innerText; } catch (e) {}
    }
    text = text.replace(/\\u00a0/g, ' ');
    var number = '[0-9]+(?:,[0-9]{3})*(?:\\\\.[0-9]+)?';
    function grab(labels, withUnit) {
      for (var i = 0; i < labels.length; i++) {
        var tail = withUnit
          ? '[^0-9]*(' + number + ')\\\\s*(TB|GB|G|MB|M|KB|K)'
          : '[^0-9]*[¥￥]?\\\\s*(' + number + ')';
        var m = text.match(new RegExp(labels[i] + tail, 'i'));
        if (m) return m;
      }
      return null;
    }
    var genericUsed = '(?<!上月)(?<!上周)(?<!昨日)(?:已用流量|已使用流量|使用流量|已用)';
    var usedMatch = grab(['本月已用流量', '本月已用', '本月流量', '套餐内已用', genericUsed], true);
    var remainingMatch = grab(['本月剩余流量', '本月剩余', '套餐剩余', '(?<!上月)(?<!上周)剩余流量', '(?<!上月)(?<!上周)可用流量', '(?<!上月)(?<!上周)剩余'], true);
    var feeMatch = grab(['网费余额', '剩余网费', '账户余额', '余额'], false);
    function val(m, idx) { return m ? m[idx] : ''; }
    return JSON.stringify({
      used: val(usedMatch, 1).replace(/,/g, ''),
      usedUnit: val(usedMatch, 2),
      remaining: val(remainingMatch, 1).replace(/,/g, ''),
      remainingUnit: val(remainingMatch, 2),
      fee: val(feeMatch, 1).replace(/,/g, '')
    });
  } catch (e) {
    return '';
  }
})();`;

export function buildPanjinSsoScript(canClick: boolean): string {
  return `(function() {
  try {
    var host = (location.hostname || '').toLowerCase();
    var path = location.pathname || '';
    if (host === 'sso.dlut.edu.cn' && path.indexOf('/cas/login') === 0) {
      var hasPwd = !!document.querySelector('input[type="password"]');
      return JSON.stringify({ stage: hasPwd ? 'cas_login' : 'loading' });
    }
    if (host === 'pjrz.dlut.edu.cn' && path.indexOf('/sam-sso/login') === 0) {
      var bodyText = document.body ? document.body.innerText : '';
      var formReady = bodyText.indexOf('登录') >= 0 || !!document.querySelector('form');
      var errEl = document.querySelector('.ant-message-notice-content, .ant-alert-message, .ant-form-item-explain-error');
      var err = errEl ? (errEl.innerText || '').trim() : '';
      var img = document.querySelector('img[src*="adapter.svg"], img[src*="/sam-sso-public/sso/"]');
      var btn = img ? (img.closest('button, a') || img)
        : document.querySelector('useless-authenticate-proxy-pool button');
      if (!btn) {
        return JSON.stringify({ stage: 'sso_waiting_adapter', formReady: formReady, error: err });
      }
      if (!${canClick ? 'true' : 'false'}) {
        return JSON.stringify({ stage: 'sso_cooldown', error: err });
      }
      var cb = document.querySelector('input[type="checkbox"].ant-checkbox-input')
        || document.querySelector('input[type="checkbox"]');
      if (cb && !cb.checked) {
        cb.click();
        if (!cb.checked) {
          var wrap = cb.closest('label, .ant-checkbox-wrapper, nz-checkbox');
          if (wrap) wrap.click();
        }
        return JSON.stringify({ stage: 'sso_checked' });
      }
      btn.click();
      return JSON.stringify({ stage: 'sso_clicked' });
    }
    if (host === 'pjrz.dlut.edu.cn' && path.indexOf('/sam-self') === 0) {
      var st = window.__mydutSamState;
      if (st && st.done) {
        if (st.ok) {
          return JSON.stringify({ stage: 'self_ok', overview: st.body || '' });
        }
        window.__mydutSamState = null;
        return JSON.stringify({ stage: 'self_unauth' });
      }
      if (!st) {
        var state = { done: false, ok: false, body: '' };
        window.__mydutSamState = state;
        var headers = { 'Accept': 'application/json, text/plain, */*' };
        var m = (document.cookie || '').match(/(?:^|;\\s*)v3-admin-vite-token-key=([^;]+)/);
        if (m && m[1]) {
          try { headers['Authorization'] = 'Bearer ' + decodeURIComponent(m[1]); }
          catch (e) { headers['Authorization'] = 'Bearer ' + m[1]; }
        }
        fetch('/sam/api/userself/package/overview', {
          method: 'GET',
          credentials: 'include',
          cache: 'no-store',
          headers: headers
        }).then(function(resp) {
          return resp.text().then(function(txt) {
            var parsed = JSON.parse(txt);
            state.ok = resp.ok && parsed && parsed.code === 200;
            state.body = state.ok ? txt : '';
            state.done = true;
          });
        }).catch(function() {
          state.ok = false;
          state.done = true;
        });
      }
      return JSON.stringify({ stage: 'loading' });
    }
    return JSON.stringify({ stage: 'loading' });
  } catch (e) {
    return JSON.stringify({ stage: 'loading' });
  }
})();`;
}

export function buildAcademicScript(kind: 'grade' | 'exam'): string {
  return `(function() {
  var KIND = '${kind}';
  function clean(s) { return (s || '').replace(/\\s+/g, ' ').trim(); }
  function cell(td) { return (td && td.innerText || '').replace(/\\r/g, '').trim(); }
  function needLogin() {
    try {
      if ((location.href || '').indexOf('sso.dlut.edu.cn') >= 0) return true;
      var text = (document.title || '') + '\\n' + (document.body ? document.body.innerText : '');
      return /统一身份认证|登入页面|用户登录|账号登录/.test(text.slice(0, 1200));
    } catch (e) { return false; }
  }
  function headerCells(table) {
    var headRows = table.querySelectorAll('thead tr');
    var row = headRows.length ? headRows[headRows.length - 1] : null;
    if (!row) {
      var rows = table.querySelectorAll('tr');
      row = rows.length ? rows[0] : null;
    }
    return row ? Array.prototype.slice.call(row.cells).map(function(c) { return clean(c.innerText); }) : [];
  }
  function bodyRows(table) {
    var rows = table.querySelectorAll('tbody tr');
    if (rows.length) return Array.prototype.slice.call(rows);
    var all = table.querySelectorAll('tr');
    return all.length > 1 ? Array.prototype.slice.call(all).slice(1) : [];
  }
  function tableData(table) {
    var headers = headerCells(table);
    var rows = [];
    bodyRows(table).forEach(function(tr) {
      var cells = Array.prototype.slice.call(tr.cells).map(cell);
      if (!cells.length) return;
      if (cells.join(' ').indexOf('暂无') >= 0) return;
      rows.push(cells);
    });
    return {headers: headers, rows: rows};
  }
  function semesters() {
    var select = document.querySelector('select#semester')
      || document.querySelector('select[name="semester"]')
      || document.querySelector('select[name="semesterId"]');
    if (!select) return {names: [], selected: '', id: ''};
    var names = Array.prototype.slice.call(select.options)
      .map(function(o) { return clean(o.text); })
      .filter(function(t) { return t && t !== '...'; });
    return {
      names: names,
      selected: select.options.length ? clean(select.options[select.selectedIndex].text) : '',
      id: select.value || ''
    };
  }
  function studentId() {
    var m = (location.href || '').match(/\\/info\\/([0-9]+)/);
    if (m) return m[1];
    var input = document.querySelector('input[name="studentId"], input#studentId');
    if (input && input.value) return String(input.value);
    var html = document.documentElement ? document.documentElement.innerHTML : '';
    var m2 = html.match(/studentId['"]?\\s*[:=]\\s*['"]?([0-9]+)/);
    return m2 ? m2[1] : '';
  }
  function apiGet(path) {
    try {
      var xhr = new XMLHttpRequest();
      xhr.open('GET', path, false);
      xhr.withCredentials = true;
      xhr.setRequestHeader('Accept', 'application/json, text/plain, */*');
      xhr.setRequestHeader('X-Requested-With', 'XMLHttpRequest');
      xhr.send(null);
      if (xhr.status >= 200 && xhr.status < 300 && xhr.responseText) {
        var raw = xhr.responseText.trim();
        if (raw.charAt(0) !== '{' && raw.charAt(0) !== '[') return null;
        return JSON.parse(raw);
      }
    } catch (e) {}
    return null;
  }
  function firstValue(obj, keys) {
    if (!obj) return '';
    for (var i = 0; i < keys.length; i++) {
      var value = obj[keys[i]];
      if (value !== undefined && value !== null && value !== '') return value;
    }
    return '';
  }
  function programCourses() {
    var std = apiGet('/student/for-std/student-portrait/getStdInfo?bizTypeAssoc=2&cultivateTypeAssoc=1');
    if (!std) return null;
    var student = std.student || std.data || std.result || std;
    if (student.student) student = student.student;
    var id = firstValue(student, ['id', 'studentId', 'student_id']);
    if (!id) {
      var m = (location.href || '').match(/\\/info\\/([0-9]+)/);
      if (m) id = m[1];
    }
    if (!id) return null;
    var grades = apiGet('/student/for-std/student-portrait/getMyGradesByProgram?studentAssoc=' + encodeURIComponent(String(id)));
    if (!grades) return null;
    var envelope = grades.data || grades.result || grades;
    if (envelope.success === false) return null;
    var model = grades.model || envelope.model || envelope;
    if (!model) return null;
    var modules = model.moduleList || model.module_list;
    var outer = model.outerCourseList || model.outer_course_list;
    if (!modules && !outer) return null;
    modules = modules || [];
    outer = outer || [];
    var out = [];
    function addCourse(course, semester) {
      if (!course) return;
      var name = firstValue(course, ['nameZh', 'name', 'courseNameZh', 'courseName', 'course_name']);
      if (!name) return;
      var credit = firstValue(course, ['credits', 'credit', 'creditStr']);
      var score = firstValue(course, ['gradeStr', 'score', 'grade', 'scoreStr']);
      var point = firstValue(course, ['gp', 'gpa', 'gradePoint']);
      var type = firstValue(course, ['finalResultType', 'courseType', 'type', 'courseTypeName']);
      out.push({
        semester: String(semester || firstValue(course, ['termName', 'semester', 'term', 'semesterName']) || ''),
        name: String(name),
        code: String(firstValue(course, ['code', 'courseCode', 'course_code']) || ''),
        credit: credit === '' ? '' : String(credit),
        score: score === '' ? '' : String(score),
        gpa: point === '' ? '' : String(point),
        type: type === '' ? '' : String(type)
      });
    }
    modules.forEach(function(module) {
      var semester = firstValue(module, ['nameZh', 'name', 'termName', 'semester', 'title']);
      var list = module.allCourseList || module.courseList || module.courses || [];
      list.forEach(function(course) { addCourse(course, semester); });
    });
    outer.forEach(function(course) { addCourse(course, ''); });
    return out;
  }
  function nextUrl(k) {
    var base = (k === 'grade') ? 'grade/sheet' : 'exam-arrange';
    var link = document.querySelector('a[href*="/' + base + '/info/"]');
    if (link && link.href) return link.href;
    var sid = studentId();
    if (!sid) return '';
    var sem = semesters();
    var url = location.origin + '/student/for-std/' + base + '/info/' + sid;
    if (k === 'exam' && sem.id) url += '?semesterId=' + encodeURIComponent(sem.id);
    return url;
  }
  try {
    var body = document.body ? document.body.innerText : '';
    if (KIND === 'exam' && window.studentExamInfoVms && Array.isArray(window.studentExamInfoVms)) {
      var sem = semesters();
      var exams = window.studentExamInfoVms.map(function(r) {
        var course = r.course || {};
        var ep = r.examPlace || {};
        var campus = r.requiredCampus || {};
        var type = r.examType || {};
        var place = ep.arrangedExamPlace || r.room || '';
        if (!place) place = [campus.nameZh || '', r.room || ''].filter(Boolean).join(' ');
        return {
          courseName: course.nameZh || course.name || r.courseName || '',
          courseCode: course.code || '',
          examTime: r.examTime || r.examTimeStr || '',
          place: place,
          seat: r.alphabetSeatNo || r.seatNo || '',
          type: type.nameZh || '',
          status: r.examStatusStr || (r.examStatus && (r.examStatus['$' + 'name'] || r.examStatus.nameZh)) || '',
          remark: r.remark || ''
        };
      });
      return JSON.stringify({ ready: true, needLogin: false, semesters: sem.names, selectedSemester: sem.selected, exams: exams });
    }
    if (KIND === 'grade') {
      var apiCourses = programCourses();
      if (apiCourses === null) {
        if (needLogin()) return JSON.stringify({ ready: false, needLogin: true });
        return JSON.stringify({ ready: true, needLogin: false, api: true, apiFailed: true, courses: [] });
      }
      return JSON.stringify({ ready: true, needLogin: false, api: true, courses: apiCourses });
    }
    var examTables = Array.prototype.slice.call(document.querySelectorAll('table')).filter(function(t) {
      var text = t.innerText || '';
      return /考试|考场|课程|时间|地点/.test(text) && t.querySelectorAll('tr').length > 1;
    });
    if (examTables.length) {
      var sem2 = semesters();
      var out = examTables.slice(0, 2).map(function(table) { return tableData(table); });
      return JSON.stringify({ ready: true, needLogin: false, semesters: sem2.names, selectedSemester: sem2.selected, tables: out });
    }
    if (/暂无考试|暂无数据|没有考试/.test(body)) {
      var sem3 = semesters();
      return JSON.stringify({ ready: true, needLogin: false, semesters: sem3.names, selectedSemester: sem3.selected, exams: [] });
    }
    if (needLogin()) return JSON.stringify({ ready: false, needLogin: true });
    return JSON.stringify({ ready: false, needLogin: false, nextUrl: nextUrl('exam') });
  } catch (e) {
    return JSON.stringify({ ready: false, needLogin: false, error: String(e) });
  }
})();`;
}

function findHeader(headers: string[], keyword: string, exclude: string = ''): number {
  for (let i = 0; i < headers.length; i++) {
    const h = headers[i];
    if (h.indexOf(keyword) >= 0 && (exclude.length === 0 || h.indexOf(exclude) < 0)) {
      return i;
    }
  }
  return -1;
}

export function parseAcademicGrade(payload: JsonRecord): GradeData {
  const courses: GradeCourse[] = [];
  if (JsonUtil.getBool(payload, 'api', false)) {
    const arr = JsonUtil.getArr(payload, 'courses');
    for (let i = 0; i < arr.length; i++) {
      const o = JsonUtil.asObj(arr[i]);
      const name = JsonUtil.getStr(o, 'name', '').trim();
      if (o && name.length > 0) {
        courses.push(new GradeCourse(
          JsonUtil.getOptStr(o, 'semester') ?? '未分学期',
          name,
          JsonUtil.getOptStr(o, 'code'),
          JsonUtil.getOptStr(o, 'credit'),
          JsonUtil.getOptStr(o, 'score'),
          JsonUtil.getOptStr(o, 'gpa'),
          JsonUtil.getOptStr(o, 'type')
        ));
      }
    }
    return new GradeData(courses);
  }
  const tables = JsonUtil.getArr(payload, 'tables');
  for (let ti = 0; ti < tables.length; ti++) {
    const t = JsonUtil.asObj(tables[ti]);
    if (!t) {
      continue;
    }
    const sem = JsonUtil.getOptStr(t, 'semester') ?? '未分学期';
    const headers = JsonUtil.getArr(t, 'headers').map((x: Object) => String(x));
    const rows = JsonUtil.getArr(t, 'rows');
    let cIdx = findHeader(headers, '课程信息');
    if (cIdx < 0) {
      cIdx = findHeader(headers, '课程名称');
    }
    if (cIdx < 0) {
      cIdx = findHeader(headers, '科目名称');
    }
    if (cIdx < 0) {
      cIdx = headers.indexOf('课程');
    }
    if (cIdx < 0) {
      cIdx = findHeader(headers, '课程', '代码');
    }
    if (cIdx < 0) {
      cIdx = 0;
    }
    const codeIdx = findHeader(headers, '代码');
    const credIdx = findHeader(headers, '学分');
    const scoreIdx = findHeader(headers, '成绩', '类型');
    const gpaIdx = findHeader(headers, '绩点');
    let typeIdx = findHeader(headers, '课程性质');
    if (typeIdx < 0) {
      typeIdx = findHeader(headers, '课程类别');
    }
    if (typeIdx < 0) {
      typeIdx = findHeader(headers, '修读方式');
    }
    for (let ri = 0; ri < rows.length; ri++) {
      const cells = (JsonUtil.asArr(rows[ri]) ?? []).map((x: Object) => String(x));
      if (cIdx >= cells.length) {
        continue;
      }
      const rawCell = cells[cIdx];
      const name = rawCell.split('\n')[0].split('课程代码')[0].trim();
      if (name.length === 0 || name.indexOf('合计') >= 0 || name.indexOf('平均') >= 0) {
        continue;
      }
      const cm = rawCell.match(/课程代码\s*[：:]\s*([^\s]+)/);
      const code = cm ? cm[1] : (codeIdx >= 0 && codeIdx < cells.length ? (cells[codeIdx].trim() || null) : null);
      courses.push(new GradeCourse(
        sem,
        name,
        code,
        credIdx >= 0 && credIdx < cells.length ? (cells[credIdx].trim() || null) : null,
        scoreIdx >= 0 && scoreIdx < cells.length ? (cells[scoreIdx].trim() || null) : null,
        gpaIdx >= 0 && gpaIdx < cells.length ? (cells[gpaIdx].trim() || null) : null,
        typeIdx >= 0 && typeIdx < cells.length ? (cells[typeIdx].trim() || null) : null
      ));
    }
  }
  return new GradeData(courses);
}

export function parseAcademicExam(payload: JsonRecord): ExamData {
  const sems = JsonUtil.getArr(payload, 'semesters').map((x: Object) => String(x));
  const selected = JsonUtil.getOptStr(payload, 'selectedSemester') ?? (sems.length > 0 ? sems[0] : '本学期');
  const records: ExamRecord[] = [];
  if (JsonUtil.has(payload, 'exams')) {
    const arr = JsonUtil.getArr(payload, 'exams');
    for (let i = 0; i < arr.length; i++) {
      const o = JsonUtil.asObj(arr[i]);
      if (!o) {
        continue;
      }
      records.push(new ExamRecord(
        JsonUtil.getOptStr(o, 'courseName') ?? '未知课程',
        JsonUtil.getOptStr(o, 'courseCode'),
        JsonUtil.getOptStr(o, 'examTime') ?? '时间待定',
        JsonUtil.getOptStr(o, 'place') ?? '地点待定',
        JsonUtil.getOptStr(o, 'seat'),
        JsonUtil.getOptStr(o, 'type'),
        JsonUtil.getOptStr(o, 'status'),
        JsonUtil.getOptStr(o, 'remark')
      ));
    }
    return new ExamData(selected, records);
  }
  const tables = JsonUtil.getArr(payload, 'tables');
  for (let ti = 0; ti < tables.length; ti++) {
    const t = JsonUtil.asObj(tables[ti]);
    if (!t) {
      continue;
    }
    const headers = JsonUtil.getArr(t, 'headers').map((x: Object) => String(x));
    const rows = JsonUtil.getArr(t, 'rows');
    let nIdx = findHeader(headers, '课程名称');
    if (nIdx < 0) {
      nIdx = findHeader(headers, '科目名称');
    }
    if (nIdx < 0) {
      nIdx = headers.indexOf('课程');
    }
    if (nIdx < 0) {
      nIdx = 0;
    }
    const codeIdx = findHeader(headers, '代码');
    const timeIdx = findHeader(headers, '时间');
    let placeIdx = findHeader(headers, '地点');
    if (placeIdx < 0) {
      placeIdx = findHeader(headers, '考场');
    }
    const seatIdx = findHeader(headers, '座位');
    let typeIdx = findHeader(headers, '类型');
    if (typeIdx < 0) {
      typeIdx = findHeader(headers, '方式');
    }
    const statusIdx = findHeader(headers, '状态');
    const remarkIdx = findHeader(headers, '备注');
    for (let ri = 0; ri < rows.length; ri++) {
      const cells = (JsonUtil.asArr(rows[ri]) ?? []).map((x: Object) => String(x));
      if (nIdx >= cells.length) {
        continue;
      }
      const name = cells[nIdx].trim();
      if (name.length === 0) {
        continue;
      }
      records.push(new ExamRecord(
        name,
        codeIdx >= 0 && codeIdx < cells.length ? (cells[codeIdx].trim() || null) : null,
        timeIdx >= 0 && timeIdx < cells.length && cells[timeIdx].trim().length > 0 ? cells[timeIdx].trim() : '时间待定',
        placeIdx >= 0 && placeIdx < cells.length && cells[placeIdx].trim().length > 0 ? cells[placeIdx].trim() : '地点待定',
        seatIdx >= 0 && seatIdx < cells.length ? (cells[seatIdx].trim() || null) : null,
        typeIdx >= 0 && typeIdx < cells.length ? (cells[typeIdx].trim() || null) : null,
        statusIdx >= 0 && statusIdx < cells.length ? (cells[statusIdx].trim() || null) : null,
        remarkIdx >= 0 && remarkIdx < cells.length ? (cells[remarkIdx].trim() || null) : null
      ));
    }
  }
  return new ExamData(selected, records);
}

export function buildWebVpnMobileConfigJs(): string {
  const b1 = SportsPlatform.wrap('http://202.118.65.138:8081/');
  const b2 = SportsPlatform.wrap('http://202.118.65.138:8081/serviceGui/');
  const img = SportsPlatform.wrap('http://202.118.65.138:8000/image');
  return `const serverConfig = {\n  BASE_URL: "${b1}",\n  BASE_URL2: "${b2}",\n  BASE_URL_FTP: "${img}",\n  BASE_URL_IMG: "${img}",\n  VER_CODE: true,\n  MOCK: false,\n  COLLEGE: "DLLG"\n};`;
}

export function buildThenMatchJs(match: string): string {
  const safe = JSON.stringify(match);
  return `(function(){try{var k=${safe};var a=document.querySelector('a[href*="'+k+'"]');if(a&&a.href)return a.href;var html=document.documentElement.innerHTML.replace(/&amp;/g,'&');var re=new RegExp('[^"\\'\\\\s<>]*'+k.replace(/[.*+?^\${}()|[\\]\\\\]/g,'\\\\$&')+'[^"\\'\\\\s<>]*');var m=html.match(re);if(m&&m[0])return new URL(m[0],location.href).href;}catch(e){}return '';})();`;
}
