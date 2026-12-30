// 모든 화면이 같이 쓰는 것: API 부르기, 방 머리 채우기, 실시간 알림 받기

var DAY_MS = 24 * 60 * 60 * 1000;
var PAGE_ARROW = '\u00a0↗';  // 새 창으로 열리는 이름 뒤에. 줄이 바뀔 때 화살표만 혼자 떨어지지 않게 붙임 빈칸
var RETURN_KEY = 'tripmate.next';    // 카카오 로그인 뒤 돌아올 곳(sessionStorage)
var TOAST_KEY = 'tripmate.toast';  // 화면을 옮긴 뒤 띄울 알림 한 줄(sessionStorage)

// 로그인 뒤 돌아올 곳. 다른 사이트로 튀지 않게 우리 주소만 받는다.
// "/\evil.com" 이나 "/<탭>/evil.com" 은 / 로 시작해도 브라우저가 "//evil.com" 으로 읽는다. 그래서 글자로 보지 않고
// 브라우저와 같은 방식(URL)으로 풀어 본 뒤 origin 이 우리 것인지 본다.
// 돌려줄 때도 경로만 떼지 않는다. "/.//evil.com" 은 우리 주소로 풀리지만 경로만 떼면 "//evil.com" 이 되어 밖으로 나간다
function safeReturnPath(path) {
  if (!path) return '/';
  try {
    var url = new URL(path, location.origin);
    return url.origin === location.origin ? url.href : '/';
  } catch (e) {
    return '/';
  }
}

// 글씨 크게 보기. 이 기기에만 남긴다. 화면이 그려지기 전에 붙여야 작았다가 커지지 않는다(common.js 는 head 에서 읽는다)
var BIG_TEXT_KEY = 'tripmate.bigText';

function isBigText() {
  try { return localStorage.getItem(BIG_TEXT_KEY) === 'on'; } catch (e) { return false; }
}

function showBigText(on) {
  $('html').toggleClass('big-text', on);
  $('#btn-big-text').text(on ? '글씨 원래대로' : '글씨 크게 보기');
}

function toggleBigText() {
  var on = !$('html').hasClass('big-text');
  try { localStorage.setItem(BIG_TEXT_KEY, on ? 'on' : 'off'); } catch (e) { /* 저장이 막히면 이 화면에서만 커진다 */ }
  showBigText(on);
  showToast(on ? '글씨를 키웠어요. 이름 메뉴에서 되돌릴 수 있어요.' : '글씨를 원래대로 했어요.');
}

showBigText(isBigText());

function goLogin() {
  location.href = '/login?next=' + encodeURIComponent(location.pathname);
}

// 카카오 로그인은 페이지를 떠났다 돌아오는 길이라 돌아올 곳을 잠깐 맡겨 둔다(login-done.js 가 꺼낸다)
function rememberReturnPath(path) {
  try { sessionStorage.setItem(RETURN_KEY, path); } catch (e) { /* 저장이 막혀도 로그인은 된다. 첫 화면으로 돌아올 뿐 */ }
}

// 산속 펜션처럼 인터넷이 끊긴 곳에서 적은 돈. 이 기기에 두었다가 이어지면 올린다(settle.js 가 넣는다).
// 한 휴대폰을 둘이 쓰면 남의 이름으로 올라가지 않게 사람마다 따로 둔다
// 'tripmate.waiting.1.7' -> [{ "kind": "FOOD", "memo": "고기", "amount": 96000, ... }]
function waitingKey(tripId, memberId) {
  return 'tripmate.waiting.' + tripId + '.' + memberId;
}

function waitingExpenses(key) {
  try { return JSON.parse(localStorage.getItem(key)) || []; } catch (e) { return []; }
}

function keepExpense(key, body) {
  localStorage.setItem(key, JSON.stringify(waitingExpenses(key).concat(body)));
}

// 서버가 안 받았다(400). 까닭은 답에 안 실려 와서 둘을 다 말한다. 정산 화면과 물어보기가 같이 쓴다
var EXPENSES_FULL = '저장하지 못했어요. 그사이 나간 사람이 있거나, 한 사람 100줄·한 방 300줄·10억 원을 넘었어요.';

// 쓴 돈 적기. 같은 사람이 낸 같은 금액이 이미 있으면(409) 그 줄을 보여 주고 한 번 묻는다. 취소하면 적지 않고 fail 로 끝난다
// POST: /api/trips/1/expenses  { "kind": "FOOD", "memo": "고기", "amount": 96000 }
function saveExpense(tripId, body) {
  var url = '/api/trips/' + tripId + '/expenses';
  return api('POST', url, body).then(null, function (xhr) {
    var same = xhr.status === 409 && xhr.responseJSON;
    if (!same) return $.Deferred().reject(xhr);
    var ask = same.payerName + ' 님이 낸 ' + won(same.amount) + '이 이미 적혀 있어요(' + same.label + '). 그래도 또 적을까요?';
    return askConfirm(ask, '그래도 저장').then(function () {
      return api('POST', url, $.extend({}, body, { sameOk: true }));
    });
  });
}

// 보내기 전에 목록에서 먼저 뺀다. 탭 둘이 같이 이어져도 같은 돈이 두 번 올라가지 않는다. 못 보냈으면 도로 넣는다
function sendWaitingExpenses(tripId, memberId) {
  var key = waitingKey(tripId, memberId);
  var waiting = waitingExpenses(key);
  if (!waiting.length || !navigator.onLine) return;
  localStorage.removeItem(key);
  var saved = 0;
  var refused = [];
  var calls = waiting.map(function (body) {
    return saveExpense(tripId, body).then(function () { saved += 1; }, function (xhr) {
      // 401 이면 로그인하고 돌아왔을 때 다시 보낸다
      if (xhr && (xhr.status === 0 || xhr.status === 401 || xhr.status >= 500)) keepExpense(key, body);
      else if (xhr) refused.push(won(body.amount));   // 줄 수 한도처럼 다시 보내도 안 되는 것
      return $.Deferred().resolve();   // 하나가 막혀도 나머지 결과는 알린다
    });
  });
  $.when.apply($, calls).done(function () {
    var text = saved ? '인터넷이 이어져서 적어 둔 돈 ' + saved + '건을 저장했어요.' : '';
    if (refused.length) text += ' ' + refused.join(', ') + '은 저장하지 못했어요. 정산에서 다시 적어 주세요.';
    if (text) showToast(text.trim());
  });
}

// 화면을 옮기고, 옮겨 간 화면에서 알림 한 줄을 띄운다(아래 $(function) 이 꺼낸다)
function goWithToast(url, message) {
  try { sessionStorage.setItem(TOAST_KEY, message); } catch (e) { /* 알림만 못 띄울 뿐 옮겨 가는 데는 지장 없다 */ }
  location.href = url;
}

// $.ajax 를 JSON 으로 부른다. 로그인이 풀려 있으면(401) 로그인 화면으로 보낸다
// 예) api('PUT', '/api/trips/1/votes/2', { stayId: 3 })
// 카카오 길찾기나 AI 를 부르는 느린 길. 화면을 처음 보일 때 이것까지 기다리지 않는다(showWhenReady)
var SLOW_API = /\/(roles\/travel|cars\/map|survey\/type)(\?|$)/;

function api(method, url, body) {
  return $.ajax({
    url: url,
    global: !SLOW_API.test(url),   // false 면 ajaxStop 이 이 요청을 세지 않는다
    type: method,
    contentType: 'application/json',
    // jQuery 도 같은 사이트 요청에 붙이지만 서버가 이 머리글로 다른 사이트 요청을 거르므로(SecurityConfig) 적어 둔다
    headers: { 'X-Requested-With': 'XMLHttpRequest' },
    data: body === undefined ? undefined : JSON.stringify(body)
  }).fail(function (xhr) {
    if (xhr.status === 401) goLogin();
    // 화면마다 따로 쓰지 않아도 되게 공통으로. 화면이 더 맞는 말을 쓰면 그 말이 뒤에 덮는다
    else if (xhr.status === 0) showToast('인터넷 연결이 끊긴 것 같아요. 연결되면 다시 눌러 주세요.');
    else if (xhr.status >= 500) showToast('잠시 문제가 생겼어요. 조금 뒤 다시 눌러 주세요.');
  });
}

// 방문 수 하나 더하기. 누구인지는 보내지 않고, 새로고침은 한 번으로 치려고 이 탭에만 표시해 둔다.
// 못 세어도 쓰는 데 지장이 없어 api() 와 달리 실패를 알리지 않는다
function countVisit(place) {
  var key = 'tripmate.visit.' + place;
  try {
    if (sessionStorage.getItem(key)) return;
    sessionStorage.setItem(key, '1');
  } catch (e) { return; } // 저장이 막힌 브라우저는 새로고침마다 세게 되니 아예 세지 않는다
  $.ajax({ url: '/api/visits', type: 'POST', global: false, contentType: 'application/json',
    headers: { 'X-Requested-With': 'XMLHttpRequest' }, data: JSON.stringify({ place: place }) });
}

// 초대 링크·카톡용 글을 복사한다. clipboard API 는 https·localhost 에서만 돼서
// 같은 와이파이 휴대폰으로 http://192.168... 에 들어온 경우는 옛 방식(execCommand)으로 복사한다
function copyText(text) {
  if (navigator.clipboard && window.isSecureContext) return navigator.clipboard.writeText(text);
  var area = $('<textarea readonly>').val(text).css({ position: 'fixed', opacity: 0 }).appendTo('body');
  area[0].select();
  var ok = document.execCommand('copy');
  area.remove();
  return ok ? Promise.resolve() : Promise.reject();
}

// 휴대폰이면 공유 창(카톡 고르면 바로 그 대화방에 붙는다)을 띄우고, PC 면 복사한다. 손이 "복사 → 카톡 열기 → 붙여 넣기" 세 번에서 한 번으로 준다.
// PC 크롬·엣지도 share 가 있지만 윈도우 공유 창에는 카톡 PC 가 잘 안 떠서, 손가락으로 쓰는 기기(pointer: coarse)에서만 띄운다.
// 공유 창을 사람이 닫으면(AbortError) 아무것도 하지 않는다. 카톡 안 브라우저처럼 share 가 없으면 복사로 간다
var CAN_SHARE = !!navigator.share && window.isSecureContext && window.matchMedia('(pointer: coarse)').matches;
function shareText(text, copiedMessage) {
  if (canPickChat(text)) {
    pickChat(text);
    return;
  }
  if (CAN_SHARE) {
    return navigator.share({ text: text }).catch(function (e) {
      if (e && e.name === 'AbortError') return;
      return copyAndTell(text, copiedMessage);
    });
  }
  return copyAndTell(text, copiedMessage);
}

// 카톡 창에서 단톡방을 골라 바로 보낸다. 복사해서 붙여 넣지 않는다. 카카오가 글을 200자까지만 받아 더 길면 못 쓴다
var CHAT_TEXT_MAX = 200;
var CHAT_LINK = /https?:\/\/\S+/g;
function chatText(text) {
  return text.replace(/ *→? *https?:\/\/\S+/g, '').replace(/\n{2,}/g, '\n').trim();
}

function canPickChat(text) {
  return !!window.Kakao && Kakao.isInitialized() && chatText(text).length <= CHAT_TEXT_MAX;
}

function pickChat(text) {
  // 숙소 주소처럼 링크가 둘이면 맨 끝의 우리 방 주소를 연다. 카카오는 등록한 우리 주소만 받는다
  var ours = (text.match(CHAT_LINK) || []).filter(function (url) { return url.indexOf(location.origin) === 0; });
  var url = ours.pop() || location.href;
  Kakao.Share.sendDefault({
    objectType: 'text', text: chatText(text), link: { mobileWebUrl: url, webUrl: url }, buttonTitle: '열어 보기'
  });
}

function copyAndTell(text, copiedMessage) {
  return copyText(text).then(
    function () { showToast(copiedMessage || '복사했어요. 단톡방에 붙여 넣어 주세요.'); },
    function () { showToast('복사가 막혀 있어요. 크롬이나 사파리에서 열어 다시 눌러 주세요.'); });
}

// 우리 인원이 묵을 때 1박 값. 기준 인원을 넘는 사람마다 추가 요금을 더한다. 추가 요금을 모르면 1박 가격 그대로
function stayNightPrice(stay, people) {
  return stay.price + extraPeople(stay, people) * (stay.extraPrice || 0);
}

function extraPeople(stay, people) {
  return stay.basePeople && stay.extraPrice ? Math.max(0, people - stay.basePeople) : 0;
}

// 오늘 0시. 지금 시각이 섞이면 날 수가 하루 밀린다
function today() {
  var now = new Date();
  return new Date(now.getFullYear(), now.getMonth(), now.getDate());
}

// "2027-01-15", "2027-01-17" -> 2(박)
function nightsBetween(start, end) {
  return Math.round((new Date(end + 'T00:00:00') - new Date(start + 'T00:00:00')) / DAY_MS);
}

// 오늘부터 그날까지 며칠. 지난 날이면 음수
function daysFromToday(date) {
  return Math.round((new Date(date + 'T00:00:00') - today()) / DAY_MS);
}

// 다녀온 뒤인가. 끝나는 날까지는 여행 중이다
function isTripOver(trip) {
  return !!trip.endDate && daysFromToday(trip.endDate) < 0;
}

// "2027-01-15", "2027-01-17" -> "1월 15일(금) ~ 17일(일) · 2박 3일". 날짜 글자(ISO)를 그대로 보이면 읽는 데 한 번 더 걸린다
var WEEKDAYS = ['일', '월', '화', '수', '목', '금', '토'];
function formatPeriod(start, end) {
  if (!start) return '날짜 미정';
  var startDay = new Date(start + 'T00:00:00');
  var text = (startDay.getMonth() + 1) + '월 ' + startDay.getDate() + '일(' + WEEKDAYS[startDay.getDay()] + ')';
  if (!end || end === start) return text + ' 당일';
  var endDay = new Date(end + 'T00:00:00');
  var nights = nightsBetween(start, end);
  var endMonth = endDay.getMonth() === startDay.getMonth() ? '' : (endDay.getMonth() + 1) + '월 ';
  var endText = endMonth + endDay.getDate() + '일(' + WEEKDAYS[endDay.getDay()] + ')';
  return text + ' ~ ' + endText + ' · ' + nights + '박 ' + (nights + 1) + '일';
}

// 여행 날마다 "2027-01-15" 글자. 당일치기·날짜 미정이면 빈 목록(늦게 오고 일찍 갈 날이 없다)
function tripDays(trip) {
  if (!trip.startDate || !trip.endDate || trip.startDate === trip.endDate) return [];
  var days = [];
  for (var i = 0; i <= nightsBetween(trip.startDate, trip.endDate); i++) {
    var day = new Date(trip.startDate + 'T00:00:00');
    day.setDate(day.getDate() + i);
    days.push(isoDate(day));
  }
  return days;
}

// Date -> "2027-01-15"(이 휴대폰 시간대 그대로. toISOString 은 UTC 라 새벽에 하루 밀린다)
function isoDate(day) {
  var month = String(day.getMonth() + 1).padStart(2, '0');
  return day.getFullYear() + '-' + month + '-' + String(day.getDate()).padStart(2, '0');
}

// "2027-01-15" 에서 며칠 뒤. addDays("2027-01-15", 2) -> "2027-01-17"
function addDays(iso, days) {
  var day = new Date(iso + 'T00:00:00');
  day.setDate(day.getDate() + days);
  return isoDate(day);
}

// 일요일 0, 토요일 6
function weekday(iso) {
  return new Date(iso + 'T00:00:00').getDay();
}

// 로그인 장면·체험 방·소개 페이지에 나오는 예시 여행의 첫날. 날짜를 박아 두면 몇 주 뒤에는 지난 여행으로 보인다.
// 두 주 뒤부터 보아, 일요일까지 한 달 안에 드는 첫 금요일이라 달력 한 장에 여행이 다 보인다
function exampleFriday() {
  var day = addDays(isoDate(today()), 14);
  while (weekday(day) !== 5 || day.slice(0, 7) !== addDays(day, 2).slice(0, 7)) day = addDays(day, 1);
  return day;
}

// "2027-01-16" -> "16일(토)"
function dayLabel(iso) {
  var day = new Date(iso + 'T00:00:00');
  return day.getDate() + '일(' + WEEKDAYS[day.getDay()] + ')';
}

// "08:30" -> "오전 8:30", "13:00" -> "오후 1시"
function koreanTime(hhmm) {
  if (!hhmm) return '시간 미정';
  var hour = Number(hhmm.slice(0, 2));
  var minute = hhmm.slice(3, 5);
  var label = (hour < 12 ? '오전 ' : '오후 ') + (hour % 12 || 12);
  return minute === '00' ? label + '시' : label + ':' + minute;
}

// 모일 시간·장소 한 줄: "오전 8시 · 합정역 2번 출구". 둘 다 없으면 null
function meetText(meet) {
  if (!meet || (!meet.time && !meet.place)) return null;
  return [meet.time ? koreanTime(meet.time) : null, meet.place].filter(Boolean).join(' · ');
}

// 이름이 많으면 앞의 몇만 적고 나머지는 수로. 서른 명 방에서 이름 줄이 몇 줄짜리 글 덩이가 되지 않게
// 예) shortNames(['민지', '도윤', '서연', '하준'], 3) -> '민지, 도윤, 서연 외 1명'
var NAMES_SHOWN = 3;
function shortNames(names, shown) {
  var limit = shown || NAMES_SHOWN;
  if (names.length <= limit) return names.join(', ');
  return names.slice(0, limit).join(', ') + ' 외 ' + (names.length - limit) + '명';
}

// 목록이 길면 앞의 shown 줄만 두고 나머지는 한 줄로 접는다(쓴 돈 300줄, 숙소 30곳 같은 방)
// foldList(list, 6, '숙소', '곳') -> 숙소 24곳 더 보기. 앞에 남기는 줄이 없으면(0) "끝난 송금 48건 보기"
// 한 번 펼친 목록은 다시 그려도 펼친 채로 둔다
function foldList(list, shown, name, counter) {
  var more = list.children().slice(shown);
  if (!more.length || list.data('unfolded')) return;
  more.prop('hidden', true);
  var label = name + ' ' + more.length + counter + (shown ? ' 더 보기' : ' 보기');
  var open = $('<button type="button" class="link small">').text(label)
    .click(function () {
      list.data('unfolded', true);
      more.prop('hidden', false).addClass('shown-now');
      $(this).closest('li').remove();
    });
  list.append($('<li class="fold-more">').append(open));
}

function won(amount) {
  return amount.toLocaleString('ko-KR') + '원';
}

// 총무 빼고 모두 회비를 냈나
function duesAllPaid(dues, members) {
  return members.every(function (m) { return m.id === dues.collectorId || dues.paidIds.indexOf(m.id) >= 0; });
}

// 단추 이름은 어디서나 같은 뜻으로 쓴다. 알리기 = 방 친구 모두에게 바로, 공유하기 = 보낼 곳을 내가 고름,
// 보내기 = 돈을 보냄(물어보기 창의 보내기만 예외). 그림은 PC 에서 공유 창이 없어 "저장하기"가 된다
function shareLabel(phone, pc) {
  return CAN_SHARE ? phone : pc;
}

// 그림 공유: 휴대폰은 공유 창에 그림 파일째(카톡을 고르면 사진으로 간다). 그림 공유가 안 되는 곳(PC·카톡 안 브라우저)은 내려받는다
// shareImage(blob, 'tripmate-roles.jpg', '우리 역할 나왔다', '역할 카드를 저장했어요. 단톡방에 올려 주세요.')
function shareImage(blob, fileName, text, savedMessage) {
  var file = new File([blob], fileName, { type: blob.type });
  if (CAN_SHARE && navigator.canShare && navigator.canShare({ files: [file] })) {
    return navigator.share({ files: [file], text: text }).catch(function () { /* 공유 창을 닫은 것 */ });
  }
  // 카톡 안 브라우저는 내려받기를 조용히 무시한다. "저장했어요"가 거짓말이 되지 않게 그림을 띄우고 길게 눌러 저장하게 한다
  if (/KAKAOTALK/i.test(navigator.userAgent)) return showImageToSave(blob);
  var link = document.createElement('a');
  link.href = URL.createObjectURL(blob);
  link.download = fileName;
  link.click();
  // 내려받기가 시작된 뒤에 그림 주소를 풀어 메모리를 돌려준다
  setTimeout(function () { URL.revokeObjectURL(link.href); }, 1000);
  showToast(savedMessage);
}

// 영수증 사진 읽기(정산 settle.js, 물어보기 assistant.js)가 같이 쓴다
var PHOTO_MAX_SIDE = 1600;
var SETTLE_KINDS = [['STAY', '숙소'], ['FUEL', '교통'], ['RENT', '렌트비'], ['FOOD', '식비'], ['DRINK', '술'], ['OTHER', '기타']];
// 휴대폰 사진은 4000px 이 넘어 몇 MB 다. 긴 변 1600px 로 줄이면 글자는 읽히고 300KB 안팎이 된다
function shrinkPhoto(file) {
  return $.when(createImageBitmap(file)).then(function (bitmap) {
    var scale = Math.min(1, PHOTO_MAX_SIDE / Math.max(bitmap.width, bitmap.height));
    var canvas = document.createElement('canvas');
    canvas.width = Math.round(bitmap.width * scale);
    canvas.height = Math.round(bitmap.height * scale);
    canvas.getContext('2d').drawImage(bitmap, 0, 0, canvas.width, canvas.height);
    return canvas.toDataURL('image/jpeg', 0.85).split(',')[1];
  });
}

// 그림을 화면 가득 띄운다. blob 주소는 길게 눌러도 저장이 안 되는 곳이 있어 data 주소로 바꿔 쓴다
function showImageToSave(blob) {
  var reader = new FileReader();
  reader.onload = function () {
    var sheet = $('<div class="save-sheet" role="dialog" aria-label="그림 저장">');
    var close = $('<button type="button" class="btn" data-esc>').text('닫기')
      .click(function () { leave(sheet, function () { sheet.remove(); }); });
    sheet.append($('<p class="strong">').text('그림을 길게 눌러 저장한 뒤 단톡방에 올려 주세요.'),
      $('<img alt="저장할 그림">').attr('src', reader.result), close).appendTo('body');
  };
  reader.readAsDataURL(blob);
}

// 아직 안 한 사람 콕 찌르기. 방장만이 아니라 누구나 누른다(챙기는 일이 한 사람에게 몰리지 않게).
// 누르면 찔린 사람 방 화면 맨 위에 바로 뜬다(복사·붙여 넣기 없음). 앱을 안 여는 친구를 위해 단톡 글은 토스트 단추로 한 번 더.
// 다 했으면 줄을 숨긴다. 나는 빼고 센다(내 일은 화면이 따로 알려 준다)
// 예) renderNudge($('#dates-nudge'), trip, [{ id: 3, name: '민지' }],
//       { kind: 'DATES', state: '되는 날을 안 골랐어요', ask: '되는 날만 눌러 줘요', path: '' })
function renderNudge(box, trip, members, message) {
  box.empty().prop('hidden', !members.length);
  if (!members.length) return;
  var names = members.map(function (m) { return m.name; });
  var text = '[' + trip.title + '] ' + names.join(', ') + ' 님 ' + message.ask + '\n'
    + location.origin + '/trips/' + trip.id + message.path;
  box.append($('<span class="muted small">').text(shortNames(names) + ' 님이 아직 ' + message.state),
    $('<button type="button" class="btn small">').text('콕 찌르기').click(function () {
      var button = $(this).prop('disabled', true);
      sendNudges(trip.id, [{ ids: members.map(function (m) { return m.id; }), kind: message.kind }], text)
        .always(function () { button.prop('disabled', false); });
    }));
}

// 카톡을 우리 앱에서 바로 보낼 수 있나. 'off' 서버에서 꺼 뒀거나 손님, 'ask' 아직 동의 안 함, 'on' 됨(SiteInfo.kakaoTalk)
function talkState() {
  return $('meta[name="kakao-talk"]').attr('content') || 'off';
}

// 정해진 것을 방 친구들에게 알린다. 콕 찌르기처럼 친구 방 화면에 뜨고 카톡도 간다. 복사해서 붙여 넣지 않는다.
// 방에 나뿐이면 받을 사람이 없어 공유 창으로 간다. message 는 보낸 결과 앞에 붙일 말(없어도 된다)
// 예) tellFriends(trip, 'SETTLE_SET', settleText())
function tellFriends(trip, kind, text, message) {
  var friends = appMembersOf(trip).filter(function (m) { return m.id !== trip.meId; });
  if (!friends.length) return shareText(text);
  var ids = friends.map(function (m) { return m.id; });
  return sendNudges(trip.id, [{ ids: ids, kind: kind, text: text }], text, message);
}

// POST: /api/trips/1/nudges  { "memberIds": [3, 4], "kind": "VOTE" }
// -> { "sent": 2, "skipped": 0, "talk": { "connected": true, "sent": 2 } }   talk 는 카톡 보내기를 꺼 둔 서버면 null
// groups 는 할 일마다 한 번씩 보낸다. 카톡까지 갔으면 끝이고, 못 갔으면 토스트에 다음 길을 하나 붙인다
function sendNudges(tripId, groups, shareTextForChat, message) {
  var lead = message ? message + ' ' : '';
  var calls = groups.map(function (group) {
    // 카톡에는 "열어 보기" 단추가 따로 붙어 주소가 든 줄은 뺀다
    var lines = (group.text || '').split('\n').filter(function (line) { return !/https?:/.test(line); });
    var talkText = lines.join('\n') || null;
    return api('POST', '/api/trips/' + tripId + '/nudges',
      { memberIds: group.ids, kind: group.kind, talkText: talkText, appOnlyIds: group.appOnlyIds });
  });
  return $.when.apply($, calls).done(function () {
    // $.when 은 요청이 하나면 답을 그대로, 여럿이면 [답, 상태, xhr] 묶음으로 준다
    var results = groups.length === 1
      ? [arguments[0]]
      : Array.prototype.map.call(arguments, function (res) { return res[0]; });
    var sent = results.reduce(function (sum, r) { return sum + r.sent; }, 0);
    var talks = results.map(function (r) { return r.talk; }).filter(Boolean);
    var talkSent = talks.reduce(function (sum, talk) { return sum + talk.sent; }, 0);
    if (talkSent) {
      showToast(lead + '친구 ' + talkSent + '명에게 카톡으로 알렸어요.');
      return;
    }
    if (talks.length && talks[0].connected && sent) {
      offerShare(lead + '친구 방 화면에 알렸어요.', shareTextForChat);
      return;
    }
    var result = lead + (sent ? '친구 방 화면에 알렸어요.' : '방금 알려서 한 시간 뒤에 다시 알릴 수 있어요.');
    if (talks.length && !talks[0].connected) {
      offerTalk(result, { tripId: tripId, groups: groups, text: shareTextForChat });
      return;
    }
    offerShare(result, shareTextForChat);
  }).fail(function (xhr) {
    if (xhr.status === 429) showToast(lead + '알림은 너무 자주 보내서 못 보냈어요. 잠시 뒤에 다시 보내 주세요.');
  });
}

// 카톡 보내기에 아직 동의하지 않은 사람에게는 토스트에 "카톡 알림 켜기"를 붙인다.
// 동의하고 돌아오면 보내려던 콕을 이어서 보낸다
var TALK_KEY = 'tripmate.talk';  // 동의하러 간 사이 맡겨 둔 콕(sessionStorage)
function offerTalk(message, nudge) {
  showToast(message, function () {
    try { sessionStorage.setItem(TALK_KEY, JSON.stringify(nudge)); } catch (e) { /* 돌아와서 한 번 더 누르면 된다 */ }
    connectTalk();
  }, '카톡 알림 켜기');
}

// 카카오 동의 화면은 "친구 목록·메시지"만 물어 왜 묻는지 모른다. 넘어가기 전에 무엇이 좋은지 먼저 말한다
var TALK_GUIDE = '콕과 날짜·숙소·코스 소식이 내 카톡으로도 와요.\n'
  + '내가 콕 찌르면 친구 카톡에 내 이름으로 가요.\n\n'
  + '서로 카톡 친구이고 둘 다 켜 둬야 해요.\n'
  + '다음 화면에서 친구 목록·메시지에 동의해 주세요.';

// 카카오 동의 화면에 갔다가 이 화면으로 돌아온다
function connectTalk() {
  rememberReturnPath(location.pathname);
  location.href = '/oauth2/authorization/kakao-talk';
}

function askTalk() {
  return askConfirm(TALK_GUIDE, '카톡 알림 켜기').done(connectTalk);
}

// DELETE: /api/me/kakao-talk   켤 때처럼 무엇이 달라지는지 먼저 말한다. 앱 안의 콕은 그대로 뜬다
function turnOffTalk() {
  askConfirm('콕과 날짜·숙소·코스 소식이 내 카톡으로 오지 않아요. 앱에는 그대로 떠요.\n\n'
    + '내가 보내던 카톡과 자동 카톡도 같이 멈춰요. 언제든 다시 켤 수 있어요.', '끄기').done(function () {
    api('DELETE', '/api/me/kakao-talk').done(function () {
      goWithToast(location.pathname, '카톡 알림을 껐어요.');
    }).fail(function (xhr) {
      if (xhr.status !== 401) showToast('지금은 끄지 못했어요. 잠시 뒤에 다시 눌러 주세요.');
    });
  });
}

// 콕을 받은 자리에서 "카톡 알림 켜기". 아직 안 켠 사람에게만, 취소하면 이 기기에서는 다시 권하지 않는다(이름 메뉴에는 남는다)
var TALK_SKIP_KEY = 'tripmate.talk-skip';
function talkInvite() {
  var skipped = false;
  try { skipped = !!localStorage.getItem(TALK_SKIP_KEY); } catch (e) { /* 저장이 막힌 브라우저면 다음에 또 권한다 */ }
  if (skipped || talkState() !== 'ask') return null;
  return $('<button type="button" class="btn small">').text('카톡 알림 켜기').click(function () {
    var button = $(this);
    askTalk().fail(function () {
      button.remove();
      try { localStorage.setItem(TALK_SKIP_KEY, '1'); } catch (e) { /* 위와 같다 */ }
    });
  });
}

function resumeTalk() {
  if (!$('body').data('trip-id')) return;  // 로그인 중간 화면에서 보내면 넘어가면서 끊긴다
  try {
    var nudge = JSON.parse(sessionStorage.getItem(TALK_KEY));
    sessionStorage.removeItem(TALK_KEY);
    if (nudge) sendNudges(nudge.tripId, nudge.groups, nudge.text);
  } catch (e) { /* 저장이 막힌 브라우저면 이어서 보낼 것도 없다 */ }
}

// 내가 받은 콕을 화면 맨 위 띠 하나에. 셋을 받아도 단추는 하나다. 그 일을 하러 가면 지워지고 다음 것이 뜬다.
// 할 일이 소식보다 먼저다. 닫기는 다 지운다
// GET: /api/trips/1/nudges  -> [{ "id": 7, "fromName": "민지", "kind": "VOTE", "label": "숙소 한 표", "path": "/stays" }]
function loadNudges(tripId) {
  var dismiss = function (nudge) { return api('DELETE', '/api/trips/' + tripId + '/nudges/' + nudge.id); };
  api('GET', '/api/trips/' + tripId + '/nudges').done(function (received) {
    // 같은 일로 둘이 찔렀으면 한 번만
    var nudges = received.filter(function (nudge, i) {
      return received.findIndex(function (other) { return other.kind === nudge.kind; }) === i;
    });
    var bar = $('#nudge-bar');
    if (!bar.length) bar = $('<div id="nudge-bar" class="nudge-bar" role="status">').prependTo($('main').first());
    bar.empty().prop('hidden', !nudges.length);
    if (!nudges.length) return;

    var first = nudges.find(function (nudge) { return !nudge.news; }) || nudges[0];
    var go = $('<a class="btn small">').text(first.news ? '보기' : '바로 하기').attr('href', nudgeUrl(tripId, first))
      .click(function (e) {
        e.preventDefault();
        dismiss(first).always(function () { location.href = nudgeUrl(tripId, first); });
      });
    var actions = $('<span class="nudge-actions">').append(go, talkInvite());
    var close = closeIcon().click(function () {
      // 다른 창에서 먼저 닫았으면 404 지만 그때도 다시 읽어 치운다
      $.when.apply($, nudges.map(dismiss)).always(function () { loadNudges(tripId); });
    });
    bar.append($('<div class="nudge-row">').append(nudgeSentence(nudges, first), close, actions));
  });
}

// 되는 날은 설문 안에서도 고른다. 설문 전이면 설문으로 보내 한 번에 끝낸다
function nudgeUrl(tripId, nudge) {
  var inSurvey = nudge.kind === 'DATES' && $('body').hasClass('before-survey');
  return '/trips/' + tripId + (inSurvey ? '/survey' : nudge.path);
}

function closeIcon() {
  return $('<button type="button" class="icon-btn" aria-label="닫기" title="닫기">')
    .append($('#assistant-close svg').clone());
}

// 하나면 "민지 님이 콕: 숙소 한 표 남았어요", 여럿이면 "민지, 도윤 님이 콕: 숙소 한 표 외 2가지 남았어요"
function nudgeSentence(nudges, first) {
  var names = nudges.map(function (nudge) { return nudge.fromName; })
    .filter(function (name, i, all) { return all.indexOf(name) === i; });
  var what = first.label + (nudges.length > 1 ? ' 외 ' + (nudges.length - 1) + '가지' : '');
  var said = first.news ? ' 님: ' + what : ' 님이 콕: ' + what + ' 남았어요';
  return $('<span>').append($('<b>').text(names.join(', ')), document.createTextNode(said));
}

// 방 규칙 세 칸. key 는 Spring TripDto.Rules 칸 이름. 커뮤니티 글에서 가장 많이 싸운 것들이라 출발 전에 정해 둔다
var ROOM_RULES = [
  { key: 'driverPaysFuel', title: '운전한 사람 기름값',
    options: [{ label: '같이 내요', value: true }, { label: '빼 줘요', value: false }] },
  { key: 'refundNoShow', title: '전날 빠지면 예약금',
    options: [{ label: '돌려줘요', value: true }, { label: '안 돌려줘요', value: false }] },
  { key: 'drinksSeparate', title: '술값',
    options: [{ label: '다 같이 나눠요', value: false }, { label: '마신 사람만', value: true }] }
];

// 정한 것만 "운전한 사람 기름값 빼 줘요 · 술값 마신 사람만" 한 줄로. 하나도 안 정했으면 빈 글
function rulesText(rules) {
  return ROOM_RULES.filter(function (r) { return rules && rules[r.key] !== null && rules[r.key] !== undefined; })
    .map(function (rule) {
      var picked = rule.options.find(function (o) { return o.value === rules[rule.key]; });
      return rule.title + ' ' + picked.label;
    }).join(' · ');
}

// 누른 느낌: 누른 것이 톡 튀고, 휴대폰은 12ms 짧게 떤다(안드로이드. 아이폰 사파리는 진동이 없어 튀기만).
// 움직임 줄이기를 켠 사람은 둘 다 안 한다
var REDUCE_MOTION = window.matchMedia('(prefers-reduced-motion: reduce)').matches;
var SCROLL_BEHAVIOR = REDUCE_MOTION ? 'auto' : 'smooth';
function delight(el) {
  if (REDUCE_MOTION || !el) return;
  var node = el.jquery ? el[0] : el;
  if (!node) return;
  restartAnimation(node, 'pop');
  buzz(12);
}

// ---- 메모 화면. 실제 방(shopping.js)과 체험 방(demo-room.js)이 같이 쓴다 ----

// 메모는 그냥 글이다. "- 삼겹살 2kg" 은 누르면 "✓ 삼겹살 2kg"(담았어요)이 되고, 그 위 한 줄과 "알아 둘 것"은 묶음 이름, 나머지는 알아 둘 글.
// 글 안에 표시까지 들어 있어 수정과 누르기가 어긋나지 않는다(ShoppingService.checkMemoLine)
var MEMO_ITEM = /^([-✓]) (.+)$/;
var MEMO_TITLE = /^(살|알아 둘|챙겨 갈|주의할) 것$/;
function drawMemo(box, memo) {
  var lines = memo.split('\n').map(function (line) { return line.trim(); }).filter(Boolean);
  var title = null;
  var items = null;
  box.empty();
  lines.forEach(function (line, i) {
    var item = line.match(MEMO_ITEM);
    if (item) {
      if (!items) items = $('<ul class="memo-items">').appendTo(box);
      items.append(memoItem(item[2], item[1] === '✓'));
      if (title) showMemoCount(title, items);
      return;
    }
    items = null;
    var isTitle = MEMO_TITLE.test(line) || MEMO_ITEM.test(lines[i + 1] || '');
    title = isTitle ? $('<h3 class="between">').append($('<span>').text(line)) : null;
    box.append(title || $('<p>').text(line));
  });
}

function memoItem(text, checked) {
  var button = $('<button type="button" class="memo-item">').attr({ 'data-memo-item': text, 'aria-pressed': checked })
    .append($('<span class="progress-mark" aria-hidden="true">').text(checked ? '✓' : ''), $('<span>').text(text));
  return $('<li>').append(button);
}

// 묶음 이름 옆 "3/14 담음". 하나도 안 담았으면 숫자를 붙이지 않는다
function showMemoCount(title, items) {
  var done = items.find('[aria-pressed="true"]').length;
  title.children('.muted').remove();
  if (done) title.append($('<span class="muted small">').text(done + '/' + items.children().length + ' 담음'));
}

// 챙길 것 한 줄. 내가 챙기는 줄은 글자까지 통째로 단추라 가방을 싸면서도 누르기 쉽다
function shopName(label, quantity) {
  return $('<span class="shop-name">').append($('<span class="strong">').text(label),
    $('<b class="shop-qty">').text(quantity || ''));
}

function shopCheck(label, quantity, checked) {
  var mark = $('<span class="progress-mark" aria-hidden="true">').text(checked ? '✓' : '');
  return $('<button type="button" class="shop-check">').attr('aria-pressed', checked)
    .append(mark, shopName(label, quantity)).click(function () { delight(mark); });
}

// 우리 인원이면 살 양. 묶음마다 한 줄로: 고기  삼겹살 1.7kg · 목살 700g
function drawAmounts(box, items) {
  box.empty();
  amountGroups(items).forEach(function (group) {
    box.append($('<dt>').text(group.name), $('<dd>').text(group.words.join(' · ')));
  });
}

function amountGroups(items) {
  var groups = [];
  items.forEach(function (item) {
    var last = groups[groups.length - 1];
    if (!last || last.name !== item.group) groups.push(last = { name: item.group, words: [] });
    last.words.push(item.label + ' ' + item.quantity);
  });
  return groups;
}

// 살 양을 메모에 넣을 글로. 적어 둔 글은 그대로 두고 아래에 붙인다
var MEMO_TO_BUY = /^살 것/m;
function memoWithAmounts(memo, items) {
  var lines = items.map(function (item) { return '- ' + item.label + ' ' + item.quantity; });
  return (memo ? memo + '\n\n' : '') + ['살 것'].concat(lines).join('\n');
}

// ---- 누르면 뜨고 사라지는 것. 자리에 따라 셋으로 나눠 어느 화면에서나 같게 움직인다 ----
// 1. 위에 뜨는 것(메뉴·창·띠): 들어오는 움직임은 CSS, 나갈 때는 leave() 가 반대로 빼고 숨긴다
// 2. 글 사이에서 펴지는 칸(적는 칸): unfold()·fold() 로 높이가 자라서 아래 내용이 밀려 내려간다
// 3. 그 자리에서 바뀌는 것(투표·역할 옮기기·줄 삭제): smoothly() 가 앞뒤 화면을 이어 준다
// 나갈 때는 들어올 때보다 짧다. 이미 다 본 것이라 기다리게 하지 않는다
var CLOSE_MS = 160;    // style.css 의 .closing 과 같은 값
var UNFOLD_MS = 240;
var FOLD_MS = 180;
var MOVE_EASE = 'cubic-bezier(0.2, 0, 0, 1)';  // style.css --ease

// 예) leave($('#me-menu'), function () { $('#me-menu').prop('hidden', true); })
function leave(box, done) {
  if (REDUCE_MOTION) { done(); return; }
  box.addClass('closing');
  setTimeout(function () {
    if (!box.hasClass('closing')) return;   // 사라지는 사이 다시 열었다
    box.removeClass('closing');
    done();
  }, CLOSE_MS);
}

// <dialog> 는 바로 닫으면 툭 꺼진다. Esc·바깥 누르기·닫기 단추가 모두 여기를 지난다
function closeDialog(dialog) {
  if ($(dialog).hasClass('closing')) return;
  leave($(dialog), function () { dialog.close(); });
}

// 휴대폰에서 아래에 붙어 뜨는 창(물어보기, 확인창, 역할 고르기)을 끌어 내려 닫는다. 손잡이만이 아니라 창 어디를 잡아도 된다.
// 창 안에 위로 더 볼 것이 있으면 그것부터 움직이고, 맨 위에 닿아 있을 때만 창이 손가락을 따라온다.
// 짧게 휙 넘겨도 닫히고, 천천히 조금만 끌면 제자리로 돌아간다
var PHONE_SHEET = window.matchMedia('(max-width: 599px)');
var SWIPE_START_PX = 4;      // 이만큼 움직이기 전에는 누르는 것으로 본다
var SWIPE_CLOSE_PX = 90;
var SWIPE_FLICK_PX = 16;     // 휙 넘길 때는 이만큼만 내려도 된다
var SWIPE_FLICK_SPEED = 0.4; // 1ms 에 움직인 px

// 예) bindSwipeDown($('#assistant'), dropAssistant)
function bindSwipeDown(sheet, close) {
  var touch = null;  // 지금 닿은 손가락 { x, y, area, down, speed, lastY, lastTime }

  sheet.on('touchstart', function (e) {
    var fingers = e.originalEvent.touches;
    if (!PHONE_SHEET.matches || fingers.length > 1) { touch = null; return; }
    touch = { x: fingers[0].clientX, y: fingers[0].clientY, area: scrollAreaOf(e.target, sheet), down: null, speed: 0,
      lastY: fingers[0].clientY, lastTime: e.timeStamp };
  });

  sheet.on('touchmove', function (e) {
    if (!touch) return;
    var finger = e.originalEvent.touches[0];
    var moved = finger.clientY - touch.y;
    if (touch.down === null) {
      var side = Math.abs(finger.clientX - touch.x);
      if (Math.max(side, Math.abs(moved)) < SWIPE_START_PX) return;
      var atTop = !touch.area || touch.area.scrollTop <= 0;
      if (moved <= side || !atTop) {
        // 창을 끄는 손짓이 아니다. 밀 것이 없는 자리면 뒤 화면이 대신 움직이지 않게만 막는다
        if (!touch.area && e.cancelable) e.preventDefault();
        return;
      }
      sheet.addClass('dragging');
    }
    if (e.cancelable) e.preventDefault();
    touch.speed = (finger.clientY - touch.lastY) / Math.max(1, e.timeStamp - touch.lastTime);
    touch.lastY = finger.clientY;
    touch.lastTime = e.timeStamp;
    touch.down = Math.max(0, moved);
    sheet.css('transform', 'translateY(' + touch.down + 'px)');
  });

  sheet.on('touchend touchcancel', function (e) {
    if (!touch || touch.down === null) return;
    var flicked = touch.speed > SWIPE_FLICK_SPEED && touch.down > SWIPE_FLICK_PX && e.timeStamp - touch.lastTime < 100;
    var closing = e.type === 'touchend' && (flicked || touch.down > SWIPE_CLOSE_PX);
    touch = null;
    sheet.removeClass('dragging');
    if (closing) { close(); return; }
    // 덜 끌었으면 손을 뗀 자리에서 제자리로 미끄러져 돌아간다(바로 옮기면 끊겨 보인다)
    sheet.css({ transition: 'transform 200ms ' + MOVE_EASE, transform: '' });
    setTimeout(function () { sheet.css('transition', ''); }, 200);
  });
}

// 닿은 자리를 품은 칸 가운데 위아래로 밀리는 것. 없으면 undefined
function scrollAreaOf(target, sheet) {
  return $(target).parents().addBack().filter(function () {
    return sheet[0].contains(this) && this.scrollHeight > this.clientHeight + 1
      && /auto|scroll/.test(getComputedStyle(this).overflowY);
  }).last()[0];
}

// <dialog> 는 닫힌 뒤 끌던 자리를 지워 둔다. 다시 열 때 내려간 채로 뜨지 않게
function bindDialogSwipe(dialog) {
  bindSwipeDown(dialog, function () { closeDialog(dialog[0]); });
  dialog.on('close', function () { dialog.css('transform', ''); });
}

function isFolded(box) {
  return box.prop('hidden') || box.hasClass('folding');
}

// 눌러서 편 칸은 그 단추가 자라난 것처럼 단추 높이에서 시작한다(button 이 없으면 0 부터)
// 예) unfold($('#extra-form'), $('#btn-extra'))
function unfold(box, button) {
  var height = button ? button.outerHeight() : 0;
  if (button) button.prop('hidden', true);
  box.removeClass('folding').prop('hidden', false);
  if (!REDUCE_MOTION) animateFold(box[0], height, UNFOLD_MS);
}

function fold(box, button) {
  var finish = function () {
    box.removeClass('folding').prop('hidden', true);
    if (button) button.prop('hidden', false);
  };
  if (REDUCE_MOTION || isFolded(box)) { finish(); return; }
  box.addClass('folding');
  animateFold(box[0], button ? button.outerHeight() : 0, FOLD_MS, true).onfinish = finish;
}

// 접을 때도 빠르게 시작해 천천히 멈춘다. 펴는 움직임을 거꾸로 돌리면(reverse) 끝에서 툭 끊긴다
function animateFold(node, height, duration, closing) {
  node.getAnimations().forEach(function (running) { running.cancel(); });
  var closed = { height: height + 'px', marginTop: 0, paddingTop: 0, paddingBottom: 0, opacity: 0, overflow: 'clip' };
  var opened = { height: node.offsetHeight + 'px', overflow: 'clip' };
  return node.animate(closing ? [opened, closed] : [closed, opened], { duration: duration, easing: MOVE_EASE });
}

// 화면을 다시 그리는 일을 감싸면 앞뒤가 겹쳐 바뀌고, view-transition-name 이 같은 카드는 새 자리로 미끄러진다.
// 내가 누른 일에만 쓴다. 친구가 바꾼 것(SSE)까지 움직이면 읽던 화면이 자꾸 흔들린다
// 예) smoothly(function () { renderSettle(board); })
function smoothly(change) {
  if (REDUCE_MOTION || !document.startViewTransition) { change(); return; }
  // 이어서 또 누르면 앞 움직임은 건너뛴다. 그때 나는 AbortError 는 오류가 아니다
  document.startViewTransition(change).ready.catch(function () {});
}

// 금액이 바뀌면 새 숫자가 아래에서 굴러 올라온다. 그 자리에서만 움직여 읽던 줄은 밀리지 않으니
// 친구가 바꾼 것(SSE)에도 쓴다. 처음 그릴 때와 값이 같을 때는 그냥 적는다
// 예) rollText($('#settle-total'), '모두 52,000원')
function rollText(node, text) {
  var before = node.text();
  node.text(text);
  if (REDUCE_MOTION || !before || before === text) return;
  node[0].animate([{ opacity: 0, transform: 'translateY(0.5em)' }, { opacity: 1, transform: 'none' }],
    { duration: 320, easing: MOVE_EASE });
}

// 누른 단추 위쪽에 줄이 생기거나 없어져도 누른 자리가 밀리지 않게 그만큼 스크롤을 옮긴다.
// 크롬은 스스로 하는데(overflow-anchor) 맨 위에서는 안 하고, 아이폰 사파리는 아예 안 해서
// 투표만 눌러도 보던 카드가 아래로 내려갔다.
// 단추도 카드도 새로 그려지니 이름(id)으로 다시 찾아 자리를 잰다. 손으로 스크롤하면 그만둔다
var BROWSER_KEEPS_PLACE = CSS.supports('overflow-anchor', 'auto');
function keepPressedPlace() {
  var boxId = null;
  var lastTop = null;
  var topInPage = function () {
    var box = document.getElementById(boxId);
    return box && box.getClientRects().length ? box.getBoundingClientRect().top + window.scrollY : null;
  };
  document.addEventListener('click', function (e) {
    var keptByBrowser = BROWSER_KEEPS_PLACE && window.scrollY > 0;
    var box = keptByBrowser ? null : e.target.closest('main [id]:not(button, input)');
    boxId = box && box.id;
    lastTop = topInPage();
  }, true);
  $(window).on('touchmove wheel', function () { boxId = null; });
  new ResizeObserver(function () {
    var top = topInPage();
    if (top === null || top === lastTop) return;
    window.scrollBy({ top: top - lastTop, behavior: 'instant' });
    lastTop = top;
  }).observe(document.body);
}
$(keepPressedPlace);

// 화면을 다시 그리면 누르던 단추가 새것으로 바뀌어 초점이 사라진다. 그러면 키보드로 "+"를 두 번 누를 수 없고
// 화면을 읽어 주는 프로그램도 자리를 잃는다. 이름(id)이 붙은 칸과 그 안의 차례를 적어 두었다가 새 단추로 돌려준다
var FOCUS_KEPT = 'button, a, summary';
function keepFocus() {
  var pressed = null;
  var boxId = null;
  var place = 0;
  $('main').on('focusin', FOCUS_KEPT, function () {
    pressed = this;
    boxId = $(this).parent().closest('[id]').attr('id');
    place = $(document.getElementById(boxId)).find(FOCUS_KEPT).index(this);
  }).on('focusout', function () {
    // 다른 데로 옮겨 간 것이면 잊는다. 다시 그려 사라진 단추만 돌려준다
    setTimeout(function () {
      if (pressed && pressed.isConnected && pressed !== document.activeElement) pressed = null;
    });
  });
  var watcher = new MutationObserver(function () {
    if (!pressed || pressed.isConnected || document.activeElement !== document.body) return;
    pressed = null;
    var again = $(document.getElementById(boxId)).find(FOCUS_KEPT)[place];
    if (again) again.focus({ preventScroll: true });
  });
  $('main').each(function () { watcher.observe(this, { childList: true, subtree: true }); });
}
$(keepFocus);

// 누른 단추와 떨어진 자리를 보여 줄 때 거기까지 부드럽게 굴린다. smoothly() 안에서 부르면
// 화면이 겹쳐 바뀌는 사이에 자리까지 옮겨져 어디로 왔는지 놓치므로, 다 그린 다음에 부른다
// 예) glideTo($('#draw-card')), glideTo($('#stay-form'), 'start')
function glideTo(box, block) {
  box[0].scrollIntoView({ behavior: SCROLL_BEHAVIOR, block: block || 'center' });
}

// 접은 상자를 편 뒤 맨 앞 상자가 화면 위로 숨어 있으면 보이는 데까지만 옮긴다
// 예) showFirst($('.ov-rules'))
function showFirst(box) {
  if (box.is(':visible')) box[0].scrollIntoView({ block: 'nearest', behavior: 'instant' });
}

// 화면에 떠 있는 것을 읽는 동안만 치운다. 아래로 내리면 fold(true), 위로 올리거나 맨 위·맨 아래면 fold(false)
// 예) onReading(function (reading) { $('#btn-assistant').toggleClass('reading', reading); })
var READING_AFTER = 160;
function onReading(fold) {
  var lastY = window.scrollY;
  var queued = false;
  $(window).on('scroll', function () {
    if (queued) return;
    queued = true;
    requestAnimationFrame(function () {
      queued = false;
      var scrollY = window.scrollY;
      if (Math.abs(scrollY - lastY) < 6) return;
      var atEnd = window.innerHeight + scrollY >= document.documentElement.scrollHeight - 8;
      fold(scrollY > lastY && scrollY > READING_AFTER && !atEnd);
      lastY = scrollY;
    });
  });
}

// 클래스를 뗐다 바로 붙이면 움직임이 다시 돌지 않는다. 그 사이에 한 번 그리게 해서(offsetWidth 읽기) 처음부터 돌린다
// 예) restartAnimation(document.getElementById('receipt'), 'tear')
function restartAnimation(node, className) {
  node.classList.remove(className);
  void node.offsetWidth;
  node.classList.add(className);
}

// 손가락으로 쓰는 기기만 떤다(안드로이드. 아이폰 사파리는 진동이 없다). 움직임 줄이기는 부르는 쪽이 본다
// 예) buzz(12), buzz(STAMP_BUZZ)
var STAMP_BUZZ = [20, 40, 30];  // 도장이 쾅 찍힐 때: 떨고 · 쉬고 · 떨고(ms)
function buzz(pattern) {
  if (navigator.vibrate && window.matchMedia('(pointer: coarse)').matches) navigator.vibrate(pattern);
}

// 공유 그림(canvas): 역할 카드(roles.js)·테스트 결과 카드(home.js)·영수증(receipt.js)이 같이 쓴다.
// 그림 안에서는 CSS 변수를 못 읽어서 style.css 라이트 판 값을 그대로 적는다(글 --ink, 보조 --muted, 강조 --accent)
var IMAGE_FONT = '"Pretendard Variable", Pretendard, sans-serif';
var IMAGE_COLORS = { paper: '#f5f6f8', ink: '#1b1f24', muted: '#5f6873', accent: '#0e7c72' };

function loadImage(src) {
  return new Promise(function (resolve, reject) {
    var img = new Image();
    img.onload = function () { resolve(img); };
    img.onerror = reject;
    img.src = src;
  });
}

// 사진을 칸에 꽉 차게 가운데를 잘라 넣는다(object-fit: cover 와 같은 셈)
function drawCover(ctx, img, left, top, width, height) {
  var scale = Math.max(width / img.width, height / img.height);
  var sourceWidth = width / scale;
  var sourceHeight = height / scale;
  ctx.drawImage(img, (img.width - sourceWidth) / 2, (img.height - sourceHeight) / 2, sourceWidth, sourceHeight,
    left, top, width, height);
}

// 사진 아래쪽 height 만큼을 점점 어둡게 깔아 그 위의 흰 글자가 읽히게 한다. bottom 은 사진이 끝나는 y
function drawPhotoShade(ctx, width, bottom, height) {
  var shade = ctx.createLinearGradient(0, bottom - height, 0, bottom);
  shade.addColorStop(0, 'rgba(0,0,0,0)');
  shade.addColorStop(1, 'rgba(0,0,0,0.72)');
  ctx.fillStyle = shade;
  ctx.fillRect(0, bottom - height, width, height);
}

// 긴 글을 낱말 단위로 잘라 maxWidth 안에 드는 줄들로 돌려준다. 글꼴(ctx.font)을 먼저 정하고 부른다
// wrapWords(ctx, '운전은 내가 할게 대신 장은 네가 봐', 300) -> ['운전은 내가 할게', '대신 장은 네가 봐']
function wrapWords(ctx, text, maxWidth) {
  var lines = [];
  var line = '';
  splitLongWords(ctx, text, maxWidth).forEach(function (word) {
    var next = line ? line + ' ' + word : word;
    if (ctx.measureText(next).width > maxWidth && line) {
      lines.push(line);
      line = word;
    } else {
      line = next;
    }
  });
  if (line) lines.push(line);
  return lines;
}

// 띄어쓰기 없는 긴 낱말("ㅋㅋㅋ…" 방 이름)은 폭에 맞춰 글자 단위로 자른다. 안 자르면 한 줄이 옆으로 눌려 찍힌다
function splitLongWords(ctx, text, maxWidth) {
  var words = [];
  text.split(' ').forEach(function (word) {
    var piece = '';
    Array.from(word).forEach(function (letter) {
      if (piece && ctx.measureText(piece + letter).width > maxWidth) {
        words.push(piece);
        piece = '';
      }
      piece += letter;
    });
    words.push(piece);
  });
  return words;
}

// 누른 결과는 되든 안 되든 모두 토스트 하나로 알린다. 화면 속 상자로 끼우면 읽던 자리가 밀리고, 아래를 보던 사람은 못 본다.
// 폼과 창 안에서 틀린 칸을 짚어 주는 글(.error)만 그 칸 옆에 둔다
var TOAST_MS = 2500;
var TOAST_LETTER_MS = 40; // 글이 길면 한 글자에 이만큼 더 떠 있다(마흔 자면 4초)
var ACTION_TOAST_MS = 7000;
var toastTimer = null;
function actionLink(label, href, primary) {
  return $('<a class="btn">').toggleClass('primary', !!primary).attr('href', href).text(label);
}

// 예) 75 -> "1시간 15분"
function minutesText(minutes) {
  var hours = Math.floor(minutes / 60);
  return (hours ? hours + '시간 ' : '') + (minutes % 60) + '분';
}

// 금액 칸은 은행 앱처럼 치는 동안 쉼표가 붙는다(class="money"). 스크립트로 채울 때도 commaNumber 로 넣는다
// 예) commaNumber('240000') -> '240,000'   비었으면 ''
function commaNumber(value) {
  var digits = String(value === null || value === undefined ? '' : value).replace(/\D/g, '');
  return digits ? Number(digits).toLocaleString('ko-KR') : '';
}

// 빈 칸은 0 이 아니라 모름
// 예) numberIn($('#stay-price')) -> 240000   비었으면 null
function numberIn(input) {
  var digits = $(input).val().replace(/\D/g, '');
  return digits ? Number(digits) : null;
}

// 가운데 숫자를 고칠 때 커서가 끝으로 튀지 않게, 커서 뒤에 있던 숫자 수를 지킨다
function paintMoney() {
  var after = this.value.slice(this.selectionStart).replace(/\D/g, '').length;
  this.value = commaNumber(this.value);
  var caret = this.value.length;
  while (after > 0 && caret > 0) {
    caret -= 1;
    if (this.value[caret] !== ',') after -= 1;
  }
  this.setSelectionRange(caret, caret);
}

// 결과만 짧게 알리고 사라진다. 누를 것은 많아야 하나이고 글자로만 붙는다(보통 되돌리기). 붙으면 더 오래 떠 있다
// 예) showToast('따로 가는 걸로 바꿨어요.', function () { chooseCar(me, before); })
function showToast(message, action, actionLabel) {
  var toast = $('#toast');
  if (!toast.length) toast = $('<div id="toast" class="toast" role="status" aria-live="polite">').appendTo('body');
  toast.removeClass('closing').empty().append($('<span>').text(message)).prop('hidden', false);
  if (action) {
    $('<button type="button">').text(actionLabel || '되돌리기').appendTo(toast).click(function () {
      hideToast();
      action();
    });
  }
  clearTimeout(toastTimer);
  toastTimer = setTimeout(function () {
    leave(toast, function () { toast.prop('hidden', true); });
  }, action ? ACTION_TOAST_MS : TOAST_MS + message.length * TOAST_LETTER_MS);
}

// 띠에 적힌 일을 다른 자리에서 되돌렸으면 띠도 치운다. 남겨 두면 안 한 일을 했다고 말한다
function hideToast() {
  $('#toast').prop('hidden', true);
}

// 날짜·숙소·코스를 정하면 단추를 더 누르지 않아도 방 친구 모두에게 저절로 간다. 다시 정하면 새 소식으로 또 간다
// 예) tellNews(trip, 'DATES_SET', '날짜를 정했어요.', '[겨울 펜션] 날짜 정했어요: 1월 15일(금) ~ 17일(일)')
function tellNews(trip, kind, message, text) {
  if (appMembersOf(trip).length < 2) {
    showToast(message);
    return;
  }
  tellFriends(trip, kind, text, message);
}

// 카톡이 저절로 못 갔으면 토스트에 단톡방으로 보내는 길을 붙인다.
// 공유 창은 사람이 직접 누른 뒤에만 열려서(서버 답을 기다린 뒤엔 막힘) 저절로 띄우지 못한다
// 예) offerShare('날짜를 정했어요.', '[겨울 펜션] 날짜: 1월 15일(금) ~ 17일(일)')
function offerShare(message, text) {
  // 카톡 창도 공유 창도 없으면 남는 길이 복사뿐이다. 친구 방 화면에는 이미 떴으니 결과만 말한다
  if (!canPickChat(text) && !CAN_SHARE) return showToast(message);
  showToast(message, function () { shareText(text); }, '공유하기');
}

// 상자마다 있는 "수정"은 편집 아이콘 하나로. 연 동안에는 같은 자리에 닫는 글(closeText)이 보인다
// 예) editButton($('#edit-rules'), '방 규칙', rulesEditing && '완료')
function editButton(button, what, closeText) {
  var open = !!closeText;
  return button.text(closeText || '').toggleClass('link small', open).toggleClass('icon-btn edit-btn', !open)
    .attr({ title: open ? null : '수정', 'aria-label': open ? null : what + ' 수정' });
}

// 삭제·나가기처럼 되돌리기 어려운 일을 한 번 더 묻는 창. 브라우저 confirm() 은 휴대폰에서 사이트 주소가 찍힌
// 회색 창이라 앱과 같은 모양으로 띄운다. 확인을 누를 때만 done 이 불린다(취소·Esc·바깥 누르기는 fail)
// 예) askConfirm('숙소를 삭제할까요?', '삭제', true).done(function () { ... })
function askConfirm(message, okLabel, danger) {
  var answer = $.Deferred();
  var agreed = false;
  var dialog = $('<dialog class="confirm-dialog">').attr('aria-label', message);
  var cancel = $('<button type="button" class="btn">').text('취소').on('click', function () { closeDialog(dialog[0]); });
  var ok = $('<button type="button" class="btn">').addClass(danger ? 'danger' : 'primary').text(okLabel)
    .on('click', function () { agreed = true; closeDialog(dialog[0]); });
  dialog.append($('<p>').text(message), $('<div class="confirm-actions">').append(cancel, ok));
  dialog.on('close', function () {
    dialog.remove();
    if (agreed) answer.resolve();
    else answer.reject();
  });
  bindDialogSwipe(dialog);
  // 어두운 바깥을 누르면 취소
  dialog.on('click', function (e) { if (e.target === this) closeDialog(this); });
  dialog.appendTo('body')[0].showModal();
  // 위험한 일은 실수로 엔터를 쳐도 안 되게 처음 초점을 취소에 둔다
  (danger ? cancel : ok).trigger('focus');
  return answer.promise();
}

// 사진이 있으면 사진, 없으면 이름 첫 글자 동그라미
function avatar(name, imageUrl) {
  if (imageUrl) return $('<img class="avatar" alt="" referrerpolicy="no-referrer">').attr('src', imageUrl);
  return $('<span class="avatar"></span>').text(name.slice(0, 1));
}

// 몇 개 가운데 몇 개 했는지 막대 하나. 숫자는 옆 글이 말하니 화면 읽기에서는 뺀다
function progressBar(done, total) {
  var percent = total ? Math.round(done / total * 100) : 0;
  return $('<div class="bar thin" aria-hidden="true">').append($('<div class="fill">').css('width', percent + '%'));
}

// 앱을 여는 사람만. 방장이 이름만 넣은 사람(할머니·아이)은 돈만 같이 나누고 설문·투표·역할 숫자에서는 빠진다
function appMembersOf(trip) {
  return trip.members.filter(function (m) { return !m.nameOnly; });
}

// 혼자나 둘이 가는 방은 역할을 나눌 일이 없어 설문·역할을 묻지 않는다(Trip.isSurveyNeeded 와 같은 규칙)
function isSurveyNeeded(trip) {
  return !trip.solo && !trip.duo;
}

// 방 사람 찾기. 화면마다 같은 find 를 다시 쓰지 않게 여기 둔다
// 예) findMember(trip, 3) -> { id: 3, name: '민지', ... }   없으면 undefined
function findMember(trip, id) {
  return trip.members.find(function (member) { return member.id === id; });
}

// 예) findMe(trip) -> 지금 이 화면을 보는 나
function findMe(trip) {
  return findMember(trip, trip.meId);
}

// 당일치기면 숙소·방 뽑기가 필요 없다. 날짜를 아직 안 정했으면 모르니 false
// 예) isDayTrip({ startDate: '2027-01-15', endDate: '2027-01-15' }) -> true
function isDayTrip(trip) {
  return !!trip.startDate && trip.startDate === trip.endDate;
}

// 예) memberName(trip, 3) -> '민지'   방에 없는 사람이면 빈 글
function memberName(trip, id) {
  var member = findMember(trip, id);
  return member ? member.name : '';
}

// 모인 회비. 총무는 자기에게 보낼 일이 없어 collected 에 안 잡히니 총무 몫 한 사람분을 더한다
// 예) duesPot({ collected: 100000, amount: 50000 }) -> 150000
function duesPot(dues) {
  return dues.collected + dues.amount;
}

// 총무가 낸 돈은 회비에서 나간 것으로 본다. "회비 얼마 남았어?"를 총무에게 묻지 않게. 방 개요와 정산이 같이 쓴다
function duesLeftText(dues, members) {
  var pot = duesPot(dues);
  if (dues.spent > pot) return '모인 회비 ' + won(pot) + '보다 ' + won(dues.spent - pot) + ' 더 썼어요';
  if (dues.spent) return '모인 회비 ' + won(pot) + ' 중 ' + won(pot - dues.spent) + ' 남았어요';
  return '회비 ' + won(pot) + (duesAllPaid(dues, members) ? '이 다 모였어요' : ' 모이는 중');
}

// 다 냈는데도 모자랄 때 총무·방장에게만 나오는 단추. 1인 얼마면 되는지는 여기서 센다(1천 원 단위로 올림)
// 덜 낸 사람이 있으면 그 돈부터 받으면 되니 안 나온다
var DUES_STEP = 1000;
function moreDuesButton(trip, dues, done) {
  var over = dues.spent - duesPot(dues);
  var me = findMe(trip);
  if (over <= 0 || !dues.pending || !duesAllPaid(dues, trip.members)) return null;
  if (!me.host && me.id !== dues.collectorId) return null;
  var more = Math.ceil(over / trip.members.length / DUES_STEP) * DUES_STEP;
  return $('<button type="button" class="btn">').text('1인 ' + won(more) + '씩 더 걷기').click(function () {
    var ask = '1인 ' + won(more) + '씩 더 걷을까요? 이미 낸 친구에게는 ' + won(more) + '만 더 내라고 떠요.';
    askConfirm(ask, '더 걷기').done(function () {
      api('PUT', '/api/trips/' + trip.id + '/dues', { amount: dues.amount + more, collectorId: dues.collectorId })
        .done(done);
    });
  });
}

// 당일치기는 숙소 탭을 숨긴다. 숙소 화면에 와 있거나 당일로 바꾸기 전에 올린 숙소가 있으면 남긴다
// GET: /api/trips/1/stays   당일치기 방에서만 한 번 더 읽는다
function showStaysTab(trip) {
  var staysTab = $('#tab-stays');
  if (!isDayTrip(trip) || staysTab.hasClass('active')) {
    staysTab.prop('hidden', false);
    return;
  }
  api('GET', '/api/trips/' + trip.id + '/stays').done(function (res) {
    staysTab.prop('hidden', !res.stays.length);
    rememberTripHead(trip);
  });
}

// GET: /api/trips/1   방 머리(이름·지역·날짜·인원·나)를 채우고 방 정보를 돌려준다
// 탭을 옮길 때마다 방 이름이 "불러오는 중…"으로 깜빡이지 않게, 이 탭에서 본 방 이름을 먼저 그려 둔다
var TRIP_HEAD_KEY = 'trip-head-';

function rememberTripHead(trip) {
  var me = findMe(trip);
  var head = { title: $('#trip-title').text(), meta: $('#trip-meta').text(), name: me.name, imageUrl: me.imageUrl,
    staysHidden: $('#tab-stays').prop('hidden'), noSurvey: !isSurveyNeeded(trip) };
  try { sessionStorage.setItem(TRIP_HEAD_KEY + trip.id, JSON.stringify(head)); } catch (e) { /* 저장 못 하면 깜빡일 뿐 */ }
}

function showTripHead() {
  var tripId = $('body').data('trip-id');
  if (!tripId) return;
  try {
    var head = JSON.parse(sessionStorage.getItem(TRIP_HEAD_KEY + tripId));
    if (!head) return;
    document.title = head.title + ' | TripMate';
    $('#trip-title').text(head.title);
    $('#trip-meta').text(head.meta);
    $('#tab-stays').prop('hidden', head.staysHidden);
    $('#tab-survey, #tab-roles').prop('hidden', !!head.noSurvey);
    showMyName(head);
  } catch (e) { /* 저장소가 막힌 창이면 그냥 불러온다 */ }
}

// 방 머리 오른쪽의 내 이름 단추
// me: { name: '민지', imageUrl: null }
function showMyName(me) {
  $('#me-name').empty().append(avatar(me.name, me.imageUrl), $('<span>').text(me.name));
  $('#btn-me').prop('hidden', false);
}

// 방 화면 본문은 처음 부른 API 가 다 온 뒤 한 번에 보인다. 오는 대로 그리면 아래 상자가 먼저 떴다가 밀려 내려간다.
// 답을 이어서 부르는 요청까지 끝나야 ajaxStop 이 온다. 실패해도 오고, 너무 오래 걸리면 온 것까지만 보인다
var READY_LIMIT_MS = 6000;
function showWhenReady() {
  var main = $('main[aria-busy="true"]');
  if (!main.length) return;
  var show = function () { main.attr('aria-busy', 'false'); };
  $(document).one('ajaxStop', show);
  setTimeout(show, READY_LIMIT_MS);
}

// 단추로 여닫는 작은 메뉴(내 이름, 첫 화면의 내 여행방, 제목 옆 ? 설명). 바깥을 눌러도 닫힌다. Esc 는 onShortcut 이 닫는다
function bindMenu(button, panel) {
  var isOpen = function () { return button.attr('aria-expanded') === 'true'; };
  var setOpen = function (open) {
    if (open === isOpen()) return;
    button.attr('aria-expanded', String(open));
    if (open) panel.removeClass('closing').prop('hidden', false);
    else leave(panel, function () { panel.prop('hidden', true); });
  };
  button.on('click', function () { setOpen(!isOpen()); });
  $(document).on('click', function (e) {
    // 누르는 사이 사라진 단추("방 n개 더 보기")는 바깥으로 치지 않는다. 치면 펼치자마자 창이 닫힌다
    if (!document.contains(e.target) || $(e.target).closest('dialog').length) return;
    if (!$(e.target).closest(button.add(panel)).length) setOpen(false);
  });
}

// 제목이 화면 위로 지나가면 붙어 있는 탭 줄 오른쪽에 방 이름을 띄운다. 누르면 맨 위로 간다.
// 휴대폰은 탭만으로 줄이 차서 이름 대신, 보고 있는 탭을 한 번 더 누르면 맨 위로 간다
function bindTabsTitle() {
  var title = document.getElementById('trip-title');
  if (!title) return;
  var goTop = function () { window.scrollTo({ top: 0, behavior: SCROLL_BEHAVIOR }); };
  $('#tabs-title').on('click', goTop);
  $('.tabs').on('click', '.active', function (e) {
    if (window.scrollY === 0) return; // 맨 위에서 누르면 원래대로 화면을 새로 연다
    e.preventDefault();
    goTop();
  });
  new IntersectionObserver(function (entries) {
    var passed = !entries[0].isIntersecting;
    $('#tabs-title').toggleClass('shown', passed).attr('tabindex', passed ? 0 : -1)
      .attr('aria-label', $(title).text() + ' 맨 위로').find('span').text($(title).text());
  }).observe(title);
}

function loadTrip(tripId) {
  return api('GET', '/api/trips/' + tripId).done(function (trip) {
    var me = findMe(trip);
    var period = formatPeriod(trip.startDate, trip.endDate);
    document.title = trip.title + ' | TripMate';
    $('#trip-title').text(trip.title).attr('title', trip.title);
    $('#trip-meta').text((trip.destination || '지역 미정') + ' · ' + period + ' · ' + trip.members.length + '명');
    showMyName(me);
    bindLeave(trip, me);
    // 방장에게만 보이는 단추(.host-only)와 설문 전 사람에게 접는 상자를 style.css 가 이 이름으로 가른다
    $('body').toggleClass('is-host', me.host).toggleClass('before-survey', !me.surveyDone && isSurveyNeeded(trip));
    $('#me-login').prop('hidden', !me.guest);
    loadKakaoShare();
    $('#btn-share-invite').text('친구 초대하기').off('click').click(function () { sendInvite(trip); });
    var sendWaiting = function () { sendWaitingExpenses(tripId, me.id); };
    sendWaiting();
    $(window).off('online.waiting').on('online.waiting', sendWaiting);
    showStaysTab(trip);
    $('#tab-survey, #tab-roles, .for-survey').prop('hidden', !isSurveyNeeded(trip));
    rememberTripHead(trip);
  }).fail(function (xhr) {
    if (xhr.status === 404) showNoRoom();
  });
}

// 카톡 공유. 누르면 친구·단톡방을 고르는 카톡 창이 바로 뜬다(휴대폰은 앱, PC 는 작은 창).
// 누른 뒤에 파일을 받기 시작하면 브라우저가 새 창을 막아서 방에 들어오면 미리 받아 둔다. 못 받으면 공유 창·복사로 간다
var KAKAO_SHARE = {
  src: 'https://t1.kakaocdn.net/kakao_js_sdk/2.8.5/kakao.min.js',
  integrity: 'sha384-v6JKY3z4FUkWq21oZDHZe74YvuPk/WUrVLrDHTBojHXClOSa3iXy7sCXPY1jkFbj'
};
function loadKakaoShare() {
  var key = $('meta[name="kakao-key"]').attr('content');
  if (!key || window.Kakao) return;
  var script = document.createElement('script');
  script.src = KAKAO_SHARE.src;
  script.integrity = KAKAO_SHARE.integrity;
  script.crossOrigin = 'anonymous';
  script.onload = function () { Kakao.init(key); };
  document.head.appendChild(script);
}

// 카톡에 뜨는 초대 카드: 여행지 사진, 방 이름, 할 일 한 줄, "초대 받기" 단추
function sendInviteCard(trip, words) {
  var url = location.origin + '/join/' + trip.inviteCode;
  var link = { mobileWebUrl: url, webUrl: url };
  Kakao.Share.sendDefault({
    objectType: 'feed',
    // 크기를 안 적으면 카톡이 그림을 정사각형으로 잘라 글이 반만 보인다
    content: { title: words.title, description: words.ask, link: link,
      imageUrl: location.origin + inviteImage(trip), imageWidth: INVITE_IMAGE.width, imageHeight: INVITE_IMAGE.height },
    buttons: [{ title: '초대 받기', link: link }]
  });
}

// 링크 미리보기(TripService.inviteImage)와 같은 그림
var INVITE_IMAGE = { width: 1200, height: 630 };
function inviteImage(trip) {
  var region = REGION_PHOTO[trip.destination];
  var name = region ? region[0] : trip.startDate && seasonOf(Number(trip.startDate.slice(5, 7)));
  return '/img/share/invite' + (name ? '-' + name : '') + '.jpg';
}

// 링크만 던지면 무슨 링크인지 몰라 안 누른다. 할 일(1분 설문)과 까닭을 한 줄 붙인다
function sendInvite(trip) {
  var rules = rulesText(trip.rules);
  var ask = trip.startDate ? '1분 설문만 해 줘' : '되는 날 고르고 1분 설문만 해 줘';
  var together = isDayTrip(trip) ? '운전·총무 같이 정하자' : '운전·총무랑 숙소 같이 정하자';
  if (trip.duo) {
    ask = trip.startDate ? '들어와서 숙소 같이 고르자' : '되는 날만 골라 줘';
    together = '쓴 돈도 여기서 반씩 나누자';
  }
  // 단톡에서는 어디·언제가 먼저 눈에 들어와야 누른다. 정하지 않은 것과 방 이름("춘천 2박 3일")에 벌써 있는 말은 뺀다
  var period = trip.startDate ? formatPeriod(trip.startDate, trip.endDate).split(' · ') : [];
  var where = [trip.destination].concat(period)
    .filter(function (part) { return part && trip.title.indexOf(part) < 0; }).join(' · ');
  if (window.Kakao && Kakao.isInitialized()) {
    sendInviteCard(trip, { title: trip.title, ask: (where ? where + '\n' : '') + ask + '. ' + together });
    return;
  }
  shareText('[' + trip.title + ']' + (where ? ' ' + where : '') + '\n여행방 만들었어! 링크 누르고 ' + ask + '. '
    + together + '\n' + (rules ? '규칙: ' + rules + '\n' : '') + location.origin + '/join/' + trip.inviteCode,
    '초대 글을 복사했어요. 단톡방에 붙여 넣어 주세요.');
}

// 어느 탭에서든 내 이름 메뉴에서 방을 나간다. 혼자 남은 방은 나갈 사람이 없으니 삭제로 바뀐다
function bindLeave(trip, me) {
  var room = { id: trip.id, title: trip.title, startDate: trip.startDate, memberId: me.id, host: me.host,
    alone: appMembersOf(trip).length < 2 };
  $('#btn-leave').prop('hidden', false).text(room.alone ? '방 삭제' : '방 나가기').off('click')
    .click(function () {
      askConfirm(leaveWarning([room]), room.alone ? '방 삭제' : '방 나가기', true).done(function () {
        leaveRoom(room)
          .done(function () { goWithToast('/', room.alone ? '방을 삭제했어요.' : '방에서 나왔어요.'); })
          .fail(function (xhr) { if (xhr.status === 409) showToast(MONEY_LEFT); });
      });
    });
}

// 다녀와서 보낼 돈이나 걷어 둔 회비가 남았으면 나가기도 방 삭제도 내보내기도 서버가 막는다(409).
// 회비를 걷는 중에는 보낼 줄이 아직 안 보여서 언제 되는지까지 말한다
var DUES_LATER = ' 회비를 걷는 중이면 다녀온 뒤에 할 수 있어요.';
var MONEY_LEFT = '정산할 돈이 남아 있어요. 보낼 돈과 걷은 회비를 다 정리한 뒤에 다시 눌러 주세요.' + DUES_LATER;

// 여행 중에 누가 나가면 그때까지 적은 돈은 나눈 사람이 굳는다(서버 SettleService.keepSharers).
// 규칙·탄 차·술 표시를 바꿔도 그 줄은 그대로라, 다시 나눈다고 말하지 않는다
var LEFT_KEEPS = '나갔던 사람이 있어서 그 전에 적은 돈은 그대로 나눠요.';

// 이름만 넣는 사람의 한도(429). 개요와 물어보기가 같이 쓴다
var NAME_ONLY_FULL = '이름만 넣는 사람은 한 방에 10명까지예요.';

// 나가면 무엇이 사라지는지. 방 하나든 여럿이든 같은 말로 묻는다
// rooms: [{ id: 1, title: '부산 여행', startDate: '2026-12-26', memberId: 7, host: true, alone: false }]
function leaveWarning(rooms) {
  // 셋부터는 이름을 늘어놓지 않고 몇 개인지만
  var titles = function (list) {
    if (list.length > 2) return '방 ' + list.length + '개';
    return list.map(function (room) { return '"' + room.title + '"'; }).join(', ');
  };
  var shared = rooms.filter(function (room) { return !room.alone; });
  var alone = rooms.filter(function (room) { return room.alone; });
  var isStarted = function (room) { return !!room.startDate && daysFromToday(room.startDate) <= 0; };
  var lines = [];
  if (shared.length) lines.push(titles(shared) + '에서 나갈까요? 내 설문·숙소 표·챙기기로 한 것이 빠져요.');
  // 떠난 뒤에 나가면 그때까지 쓴 돈의 몫은 남는다(서버 SettleService.keepSharers)
  if (shared.some(isStarted)) lines.push('이미 떠난 여행은 지금까지 쓴 돈의 내 몫이 정산에 남아요.');
  if (!shared.every(isStarted)) {
    lines.push('1인 금액은 남은 사람끼리 다시 나눠요(예약금을 안 돌려주기로 한 방이면 숙소 몫은 남아요).');
  }
  if (shared.some(function (room) { return room.host; })) lines.push('방장은 남은 사람에게 넘어가요.');
  if (alone.length) lines.push('혼자 있는 방(' + titles(alone).replace(/^방 /, '') + ')은 방째 지워지고 되돌릴 수 없어요.');
  return lines.join(' ');
}

// DELETE: /api/trips/1/members/7   혼자 있는 방이면 DELETE: /api/trips/1
// 목록을 본 뒤에 친구가 들어왔을 수 있다. 남의 기록까지 지우지 않게 삭제 직전에 아직 혼자인지 다시 본다
function leaveRoom(room) {
  var url = '/api/trips/' + room.id;
  if (!room.alone) return api('DELETE', url + '/members/' + room.memberId);
  return api('GET', url).then(function (trip) {
    return api('DELETE', appMembersOf(trip).length < 2 ? url : url + '/members/' + room.memberId);
  });
}

// 지워진 방이나 들어가지 않은 방. 빈 상자와 못 쓰는 단추를 남기지 않고 갈 곳 하나만 보인다
function showNoRoom() {
  $('#trip-title').text('방을 찾을 수 없어요');
  $('#trip-meta').text('지워졌거나 아직 들어가지 않은 방이에요. 친구가 보낸 초대 링크로 들어와 주세요.');
  $('.tabs, .assistant-fab').prop('hidden', true);
  $('main').empty().append($('<a class="btn primary big block no-room" href="/">').text('처음 화면으로'));
}

// GET: /api/trips/1/events  (SSE, event: change | ping)
// 서버는 무엇이 바뀌었는지(data: trip | members | roles | cars | stays | shopping | settle | dates | deleted)만 알리고,
// 화면은 onChange 에서 API 로 다시 읽는다. 끊겼다 다시 붙으면 화면이 만든 'all' 을 넘긴다
var SILENCE_LIMIT_MS = 40000;  // 서버는 15초마다 ping. 이보다 오래 조용하면 끊긴 것으로 본다
var SILENCE_CHECK_MS = 10000;
// 한 사람이 여러 줄을 한 번에 맡으면 알림이 줄 수만큼 연달아 온다. 잠깐 모아 한 번만 다시 읽는다
var CHANGE_GATHER_MS = 300;

function listen(tripId, onChange) {
  var source = null;
  var lastSeen = Date.now();
  var opened = false;
  var gathered = [];
  var gatherTimer = null;

  // 0.3초 안에 온 알림을 하나로. 종류가 여럿이면 'all'. 방이 지워진 것은 기다리지 않고 바로
  function changed(kind) {
    if (kind === 'deleted') { onChange(kind); return; }
    // 콕은 받은 사람 띠만 새로 읽는다. 화면 전체를 다시 그릴 일이 아니다
    if (kind === 'nudges') { loadNudges(tripId); return; }
    if (gathered.indexOf(kind) < 0) gathered.push(kind);
    clearTimeout(gatherTimer);
    gatherTimer = setTimeout(function () {
      var kinds = gathered;
      gathered = [];
      onChange(kinds.length === 1 ? kinds[0] : 'all');
    }, CHANGE_GATHER_MS);
  }

  function connect() {
    if (source) source.close();
    lastSeen = Date.now();
    source = new EventSource('/api/trips/' + tripId + '/events');
    source.onopen = function () {
      lastSeen = Date.now();
      // 다시 붙은 것이면 끊긴 사이 바뀐 것을 놓쳤을 수 있어 한 번 새로 읽는다
      if (opened) changed('all');
      opened = true;
    };
    source.addEventListener('ping', function () { lastSeen = Date.now(); });
    source.addEventListener('change', function (e) {
      lastSeen = Date.now();
      changed(e.data);
    });
  }

  connect();
  loadNudges(tripId);
  setInterval(function () {
    if (Date.now() - lastSeen > SILENCE_LIMIT_MS) connect();
  }, SILENCE_CHECK_MS);
}

// 여행지·철 사진. 방 만들기(고르는 순간)와 방 개요(머리 사진)가 같이 쓴다.
// 사진은 Unsplash 무료, 지역마다 그곳을 대표하는 장면 하나(가평 북한강, 강릉 바다 정자, 양양 서핑, 속초 설악산, 춘천 메타세쿼이아 길,
// 태안 바다, 부산 해변열차, 경주 동궁과 월지, 여수 케이블카, 거제 외도, 전주 한옥 지붕, 제주 성산)
var REGION_PHOTO = {
  '가평': ['gapyeong', '안개 낀 북한강과 소나무'], '강릉': ['gangneung', '파도 치는 강릉 바다의 정자'],
  '양양': ['yangyang', '서퍼들과 빨간 등대가 있는 양양 바다'], '속초': ['sokcho', '설악산 바위 능선'],
  '춘천': ['chuncheon', '메타세쿼이아가 늘어선 길'], '태안': ['taean', '꽃 너머로 배가 지나가는 태안 바다'],
  '부산': ['busan', '해운대 바닷가를 달리는 해변열차'], '경주': ['gyeongju', '연못에 비친 동궁과 월지'],
  '여수': ['yeosu', '케이블카가 지나는 여수 바다'], '거제': ['geoje', '바다를 내려다보는 외도 정원'],
  '전주': ['jeonju', '전주 한옥마을 지붕'], '제주': ['jeju', '바다 옆 성산일출봉']
};
// 지역 없이 날짜만 고르면 그 철 사진. 여름은 처음 사진(바다) 그대로
var SEASON_PHOTO = { winter: '눈 내리는 거리', spring: '벚꽃이 핀 길', autumn: '단풍 든 연못가 정자' };

// 12~2월 겨울, 3~5월 봄, 9~11월 가을. 여름은 null(처음 사진이 바다라 그대로 둔다)
function seasonOf(month) {
  if (month === 12 || month <= 2) return 'winter';
  if (month <= 5) return 'spring';
  if (month >= 9) return 'autumn';
  return null;
}

// 지역 사진이 있으면 그것, 없으면 출발 달의 철 사진(여름은 null → 화면의 처음 사진)
function tripPhoto(destination, startDate) {
  var region = REGION_PHOTO[destination];
  if (region) return { src: '/img/region/' + region[0] + '.jpg', alt: region[1] };
  if (!startDate) return null;
  var season = seasonOf(Number(startDate.slice(5, 7)));
  if (!season) return null;
  return { src: '/img/region/' + season + '.jpg', alt: SEASON_PHOTO[season] };
}

// 방 머리 사진 위 한 줄: 떠나기 전엔 D-day, 여행 중엔 몇째 날, 다녀와선 며칠 지났는지(그날그날 다른 말이 보이게)
function coverLine(destination, startDate, endDate, meet) {
  if (!startDate) return null;
  var toStart = daysFromToday(startDate);
  var place = destination || '여행';
  // 하루 전·당일에는 모일 시간·장소가 먼저(지각이 제일 흔한 다툼이라)
  var at = meetText(meet);
  if (toStart === 1 && at) return '내일 ' + at;
  if (toStart > 0) return place + (destination ? '까지' : '') + ' D-' + toStart;
  if (toStart === 0) return at ? '오늘 ' + at + (meet.place ? '에서' : '에') + ' 만나요' : '오늘 출발! 짐 다 챙겼죠?';
  var sinceEnd = -daysFromToday(endDate || startDate);
  if (sinceEnd <= 0) return place + ' ' + (1 - toStart) + '일째';
  return place + ' 다녀온 지 ' + sinceEnd + '일';
}

// 이름 뒤 이/가: 받침이 있으면 "문지훈이·재현이", 없으면 "민지가"(한글이 아니면 "이(가)").
// 한글 글자(가~힣 11172자)는 0xAC00 부터 받침 28가지씩 차례로 놓여 있어, 28 로 나눈 나머지가 0 이면 받침이 없다
function withSubject(name) {
  var code = name.charCodeAt(name.length - 1) - 0xAC00;
  if (code < 0 || code > 11171) return name + '이(가)';
  return name + (code % 28 ? '이' : '가');
}

// 다음 방 이름 끝에 붙는 말. 지금 방이 "가평 2박 3일"이면 "2탄", "가평 2박 3일 2탄"이면 "3탄"(Trip.sequelOf 와 같은 규칙)
function nextRound(title) {
  var round = title.match(/ (\d{1,4})탄$/);
  return (round ? Number(round[1]) + 1 : 2) + '탄';
}

// POST: /api/trips/1/next  -> { "tripId": 7, "created": true, "memberCount": 8 }
// 같은 멤버로 다음 여행. 새 방(누가 먼저 만들었으면 그 방)으로 옮겨 가고, 옮겨 간 화면에서 한 줄로 알린다
function startNextTrip(trip, button) {
  $(button).prop('disabled', true);
  return api('POST', '/api/trips/' + trip.id + '/next').done(function (res) {
    var room = nextRound(trip.title) + ' 방';
    var message = '먼저 열린 ' + room + '으로 왔어요.';
    if (res.created) message = room + '을 열었어요. ' + res.memberCount + '명이 그대로 들어와 있어요. 되는 날부터 눌러 주세요.';
    goWithToast('/trips/' + res.tripId, message);
  }).fail(function () { $(button).prop('disabled', false); });
}

// 다음 방으로 가는 단추 하나. 이미 열렸으면 그 방으로, 손님은 방을 못 만들어(서버도 403) 카카오 로그인부터
// 예) nextTripButton(trip, 'btn primary')
function nextTripButton(trip, className) {
  var room = nextRound(trip.title) + ' 방';
  if (trip.nextTripId) return $('<a>').addClass(className).text(room + '으로').attr('href', '/trips/' + trip.nextTripId);
  if (findMe(trip).guest) {
    return $('<a href="/oauth2/authorization/kakao">').addClass(className).text('카카오로 로그인하고 ' + room + ' 열기')
      .click(function () { rememberReturnPath(location.pathname); });
  }
  return $('<button type="button">').addClass(className).text(room + ' 열기').click(function () {
    var button = this;
    // 친구 모두에게 새 방이 생기는 일이라 한 번 묻는다. 혼자면 물을 것이 없다
    if (trip.members.length < 2) return startNextTrip(trip, button);
    askConfirm('같은 친구 ' + trip.members.length + '명으로 새 방을 열까요?', '열기')
      .done(function () { startNextTrip(trip, button); });
  });
}

// 방 화면 공통: 로그아웃 버튼, 앞 화면이 남긴 알림 한 줄
$(function () {
  try {
    var toast = sessionStorage.getItem(TOAST_KEY);
    if (toast) { sessionStorage.removeItem(TOAST_KEY); showToast(toast); }
  } catch (e) { /* 저장소가 막힌 창(사생활 보호)이면 알림 없이 */ }
  $('#btn-logout').click(logout);
  showBigText(isBigText());   // 메뉴 글을 지금 크기에 맞춘다
  $('#btn-big-text').click(toggleBigText);
  showTripHead();
  resumeTalk();
  $('#talk-connect').click(function (e) {
    e.preventDefault();
    askTalk();
  });
  $('#talk-off').click(turnOffTalk);
  $('#me-login').click(function () { rememberReturnPath(location.pathname); });
  showWhenReady();
  $('.help').each(function () { bindMenu($(this), $(this).next('.help-text')); });
  bindTabsTitle();
  bindMenu($('#btn-me'), $('#me-menu'));
  // <dialog> 의 Esc. cancel 은 위로 올라오지 않아 내려가는 길에서 받는다(파일 고르기 취소도 cancel 이라 거른다)
  document.addEventListener('cancel', function (e) {
    if (e.target.tagName !== 'DIALOG') return;
    e.preventDefault();
    closeDialog(e.target);
  }, true);
  $('#btn-shortcuts').click(function () {
    $('#btn-me').trigger('click');   // 메뉴를 닫고 창을 띄운다
    showShortcuts();
  });
  $(document).on('keydown', onShortcut);
  $(document).on('input', 'input.money', paintMoney);
});

// 단축키. Esc 는 열린 것 닫기, / 는 물어보기, 1~6 은 위쪽 탭(보이는 차례대로), ? 는 이 목록.
// 글을 쓰는 중이거나 Ctrl·Alt 를 같이 누르면 브라우저 것이라 건드리지 않는다
function onShortcut(e) {
  if ($('dialog[open]').length) return;   // 확인 창(dialog)의 Esc 는 브라우저가 닫는다
  // 한글을 치던 중이면 key 가 'Process' 로 와서 자판 자리(code)도 본다
  if (e.key === 'Escape' || e.originalEvent.code === 'Escape') { closeByEsc(); return; }
  if (e.ctrlKey || e.metaKey || e.altKey || $(e.target).is('input, textarea, select')) return;
  if (e.key === '/' && $('#btn-assistant').is(':visible')) {
    e.preventDefault();   // 창이 열리며 "/" 글자가 입력칸에 찍히지 않게
    openAssistant();
    return;
  }
  if (e.key === '?' && $('#btn-shortcuts').length) { showShortcuts(); return; }
  var tab = /^[1-9]$/.test(e.key) && $('.tabs a:visible')[Number(e.key) - 1];
  if (tab) location.href = tab.href;
}

function showShortcuts() {
  var tabs = $('.tabs a:visible');
  var names = tabs.map(function () { return $(this).text(); }).get().join(' · ');
  var rows = [['/', '물어보기 열기'], ['Esc', '열린 창이나 칸 닫기'], ['Enter', '적은 것 저장하기, 물어보기에서는 보내기'],
    ['1 ~ ' + tabs.length, names], ['?', '이 창 열기']];
  var list = $('<dl class="shortcut-list">');
  rows.forEach(function (row) { list.append($('<dt>').append($('<kbd>').text(row[0])), $('<dd>').text(row[1])); });
  var dialog = $('<dialog class="confirm-dialog" aria-label="단축키">');
  var close = $('<button type="button" class="btn block">').text('닫기').click(function () { closeDialog(dialog[0]); });
  dialog.append($('<h2>').text('단축키'), list, close);
  dialog.on('close', function () { dialog.remove(); });
  bindDialogSwipe(dialog);
  dialog.on('click', function (e) { if (e.target === this) closeDialog(this); });
  dialog.appendTo('body')[0].showModal();
}

// 닫기 단추에 data-esc 를 달면 Esc 로도 눌린다. 여럿 열려 있으면 지금 쓰던 칸, 물어보기, 맨 아래 것 차례로 하나만
function closeByEsc() {
  var opened = $('[data-esc]:visible').not('[aria-expanded=false]');
  var near = $(document.activeElement).closest('#assistant, form, .meet, .box').find(opened);
  var target = near.length ? near : opened.filter('#assistant-close');
  var button = (target.length ? target : opened).last().trigger('click');
  if (button.is('[aria-expanded]')) button.trigger('focus');   // 메뉴 안에 있던 초점이 사라지지 않게
}

// 카카오 없이 이름만 쓰고 들어온 손님은 로그아웃하면 이 휴대폰에서도 같은 사람으로 못 돌아온다.
// 그래서 손님만 한 번 묻는다(카카오 사람은 다시 로그인하면 그대로라 묻지 않는다)
// GET: /api/me  -> { "id": 3, "nickname": "민재", "guest": true }
function logout() {
  $.ajax({ url: '/api/me', dataType: 'json' }).done(function (me) {
    if (!me.guest) { sendLogout(); return; }
    var ask = '카카오로 로그인하지 않은 손님이라, 로그아웃하면 이 휴대폰에서도 지금 자리로 못 돌아와요. '
      + '초대 링크로 다시 들어오면 새 사람으로 들어가요. 로그아웃할까요?';
    askConfirm(ask, '로그아웃', true).done(sendLogout);
  }).fail(sendLogout);
}

// POST: /api/logout  -> 204
function sendLogout() {
  api('POST', '/api/logout').always(function () {
    // 같이 쓰는 PC 에서 다음 사람에게 방 이름·물어보기 대화가 남지 않게
    try { sessionStorage.clear(); } catch (e) { /* 저장소가 막힌 창이면 남은 것도 없다 */ }
    location.href = '/';
  });
}
