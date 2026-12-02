// 여행방 만들기: 지역 누르기, 달력에서 출발·도착 누르기, 이름은 비우면 저절로.
// 만든 사람이 방장이 되고, 만든 방 개요(초대 보내기가 맨 위)로 간다
var DRAFT_KEY = 'tripmate.trip-draft';
// 단체 여행으로 많이 가는 곳(사진이 있는 열두 곳, common.js REGION_PHOTO 에 적은 차례대로).
// 지역 이름은 카카오 길찾기 검색어로도 쓰여서 시·군 이름 그대로
var REGIONS = Object.keys(REGION_PHOTO);
var CUSTOM_REGION = '직접 입력';

var defaultCover = null;

var picked = { start: null, end: null };   // 'YYYY-MM-DD'
var shown = null;                           // 달력에 보이는 달의 1일(Date)

// 지역: 하나만 고른다. 다시 누르면 취소. "직접 입력"을 누르면 칸이 열린다
function renderRegions() {
  var box = $('#regions').empty();
  REGIONS.concat([CUSTOM_REGION]).forEach(function (name) {
    var custom = name === CUSTOM_REGION;
    $('<button type="button" class="toggle">').text(name).attr('data-region', custom ? '' : name).click(function () {
      var on = $(this).attr('aria-pressed') === 'true';
      box.children().attr('aria-pressed', false);
      $(this).attr('aria-pressed', !on);
      var typing = custom && !on;
      var clear = custom || on;
      $('#destination').prop('hidden', !typing).val(clear ? '' : name);
      if (typing) $('#destination').trigger('focus');
      refreshTitleAndCover();
    }).appendTo(box);
  });
}

function destination() {
  return $('#destination').val().trim();
}

// 달력: 한 달씩. 지난 날은 못 누른다. 첫 번째 누름은 출발, 두 번째는 도착(출발보다 앞이면 출발을 바꾼다).
// 숙소 앱처럼 출발·도착은 동그라미, 그 사이는 띠로 이어 며칠짜리 일정이 한 줄로 보이게
function renderCalendar() {
  var cal = $('#cal').empty();
  var year = shown.getFullYear(), month = shown.getMonth();
  var now = today();
  var head = $('<div class="cal-head">');
  var prev = $('<button type="button" class="cal-nav" aria-label="이전 달">‹</button>')
    .prop('disabled', year === now.getFullYear() && month === now.getMonth())
    .click(function () { shown = new Date(year, month - 1, 1); renderCalendar(); });
  var next = $('<button type="button" class="cal-nav" aria-label="다음 달">›</button>')
    .click(function () { shown = new Date(year, month + 1, 1); renderCalendar(); });
  head.append(prev, $('<span class="strong">').text(year + '년 ' + (month + 1) + '월'), next).appendTo(cal);

  var grid = $('<div class="cal-grid">').appendTo(cal);
  WEEKDAYS.forEach(function (w) { $('<span class="cal-week">').text(w).appendTo(grid); });
  for (var i = 0; i < new Date(year, month, 1).getDay(); i++) $('<span>').appendTo(grid);

  var days = new Date(year, month + 1, 0).getDate();
  var todayIso = isoDate(now);
  for (var day = 1; day <= days; day++) {
    grid.append(dayCell(new Date(year, month, day), todayIso));
  }
}

function dayCell(date, todayIso) {
  var key = isoDate(date);
  var range = picked.start && picked.end;
  var cell = $('<button type="button" class="cal-day">').text(date.getDate()).attr('data-date', key)
    .attr('aria-label', (date.getMonth() + 1) + '월 ' + date.getDate() + '일')
    .prop('disabled', key < todayIso)
    .toggleClass('sat', date.getDay() === 6).toggleClass('sun', date.getDay() === 0)
    .toggleClass('today', key === todayIso)
    .toggleClass('start', key === picked.start).toggleClass('end', key === picked.end)
    .toggleClass('between', !!(range && key > picked.start && key < picked.end))
    .attr('aria-pressed', key === picked.start || key === picked.end);
  if (range && picked.start !== picked.end) {
    cell.toggleClass('band-right', key === picked.start).toggleClass('band-left', key === picked.end);
  }
  return cell.click(function () { pickDate($(this).data('date')); });
}

function pickDate(key) {
  if (!picked.start || picked.end || key < picked.start) {
    picked = { start: key, end: null };
  } else {
    picked.end = key;
  }
  applyDates();
}

function applyDates() {
  renderCalendar();
  var text;
  if (!picked.start) text = '출발일과 도착일을 차례로 눌러 주세요.';
  else if (!picked.end) text = formatPeriod(picked.start, null).replace(' 당일', '') + ' 출발 · 이제 도착일을 눌러 주세요';
  else text = formatPeriod(picked.start, picked.end);
  $('#period').text(text).toggleClass('set', !!picked.end);
  refreshTitleAndCover();
}

// "이번 주말", "다음 주말": 금요일 출발, 일요일 도착. 오늘이 금·토·일이면 이번 주말은 오늘부터
var FRIDAY = 5;
function renderQuickDates() {
  var box = $('#quick-dates').empty();
  var now = today();
  var friday = new Date(now.getFullYear(), now.getMonth(), now.getDate() + ((FRIDAY - now.getDay() + 7) % 7));
  if (now.getDay() === 6 || now.getDay() === 0) friday = now;
  [['이번 주말', 0], ['다음 주말', 7]].forEach(function (choice) {
    var start = new Date(friday.getFullYear(), friday.getMonth(), friday.getDate() + choice[1]);
    var sunday = new Date(start.getFullYear(), start.getMonth(), start.getDate() + ((7 - start.getDay()) % 7));
    $('<button type="button" class="toggle">').text(choice[0]).click(function () {
      picked = { start: isoDate(start), end: isoDate(sunday) };
      shown = new Date(start.getFullYear(), start.getMonth(), 1);
      applyDates();
    }).appendTo(box);
  });
}

// 이름을 안 적으면 쓸 이름을 칸 안에 미리 보여 준다: "강릉 2박 3일", "강릉 여행", "우리 여행"
function autoTitle() {
  var place = destination();
  if (picked.start && picked.end) {
    var nights = nightsBetween(picked.start, picked.end);
    return (place || '우리') + ' ' + (nights ? nights + '박 ' + (nights + 1) + '일' : '당일치기');
  }
  return place ? place + ' 여행' : '우리 여행';
}

function refreshTitleAndCover() {
  $('#title').attr('placeholder', autoTitle());
  updateCover();
}

// 고른 곳·때에 맞춰 왼쪽 사진을 바꾼다. 누르는 순간 "거기 가는 기분"이 들게.
// 새 사진을 먼저 받아 두고 살짝 사라졌다 나타나게 바꾼다(받는 동안 빈 칸이 보이지 않게)
var COVER_FADE_MS = 180;
function updateCover() {
  var img = $('.cover');
  var next = tripPhoto(destination(), picked.start) || defaultCover;
  if (!img.length || !next || img.attr('src') === next.src) return;
  var pre = new Image();
  pre.onload = function () {
    img.addClass('fading');
    setTimeout(function () { img.attr({ src: next.src, alt: next.alt }).removeClass('fading'); }, COVER_FADE_MS);
  };
  pre.src = next.src;
}

function readForm() {
  return {
    title: $('#title').val().trim() || autoTitle(),
    destination: destination(),
    startDate: picked.start || '',
    endDate: picked.end || ''
  };
}

// 로그인 안 한 채 누르면 api() 가 로그인으로 보낸다. 돌아왔을 때 다시 고르지 않게 고른 것을 맡겨 둔다
function saveDraft(form) {
  try { sessionStorage.setItem(DRAFT_KEY, JSON.stringify(form)); } catch (e) { /* 맡기지 못하면 돌아와서 다시 고른다 */ }
}

function takeDraft() {
  try {
    return JSON.parse(sessionStorage.getItem(DRAFT_KEY) || 'null');
  } catch (e) {
    return null;
  }
}

function clearDraft() {
  try { sessionStorage.removeItem(DRAFT_KEY); } catch (e) { /* 막힌 창이면 처음부터 맡겨 둔 것이 없다 */ }
}

// POST: /api/trips  { "title": "강릉 2박 3일", "destination": "강릉", "startDate": "2027-01-15", "endDate": "2027-01-17" }
// -> { "id": 1, ... }
function createTrip(form) {
  saveDraft(form);
  $('#btn-create').prop('disabled', true).text('만드는 중…');
  api('POST', '/api/trips', {
    title: form.title,
    destination: form.destination || null,
    startDate: form.startDate || null,
    endDate: form.endDate || null
  }).done(function (trip) {
    clearDraft();
    location.href = '/trips/' + trip.id;
  }).fail(function (xhr) {
    if (xhr.status === 401) return;
    clearDraft(); // 다음에 들어왔을 때 저절로 또 만들지 않게
    // 손님(이름만 쓰고 들어온 사람)은 방을 못 만든다. 왜 안 되는지와 갈 길을 같이 보인다
    $('#form-error').text(xhr.status === 403
      ? '이름만 쓰고 들어온 손님은 방을 만들 수 없어요. 카카오로 이으면 바로 만들 수 있어요.'
      : '방을 만들지 못했어요. 잠시 뒤 다시 눌러 주세요.').prop('hidden', false);
    $('#btn-create').prop('disabled', false).text('방 만들고 초대 링크 받기');
  });
}

// 로그인하고 돌아왔으면 고른 것을 되살리고, 이미 한 번 눌렀던 것이니 바로 만든다
function resumeDraft(draft) {
  $('#title').val(draft.title);
  $('#destination').val(draft.destination || '');
  picked = { start: draft.startDate || null, end: draft.endDate || null };
  if (picked.start) shown = new Date(picked.start + 'T00:00:00');
  shown = new Date(shown.getFullYear(), shown.getMonth(), 1);
  applyDates();
  createTrip(draft);
}

$(function () {
  defaultCover = { src: $('.cover').attr('src'), alt: $('.cover').attr('alt') };
  shown = new Date(today().getFullYear(), today().getMonth(), 1);
  renderRegions();
  renderQuickDates();
  // 로그인 안 했으면 단추 아래 한 줄(누르면 카카오로 간다는 걸 미리). api() 는 401 이면 바로 로그인으로 보내서 $.ajax 로 직접 묻는다
  // GET: /api/me  -> 401 이면 로그인 전
  $.ajax({ url: '/api/me', type: 'GET' }).fail(function (xhr) {
    if (xhr.status === 401) $('#host-login-note').prop('hidden', false);
  });
  $('#destination').on('input', refreshTitleAndCover);
  $('#trip-form').submit(function (e) {
    e.preventDefault();
    createTrip(readForm());
  });

  var draft = takeDraft();
  if (draft && draft.title) resumeDraft(draft);
  else applyDates();
});
