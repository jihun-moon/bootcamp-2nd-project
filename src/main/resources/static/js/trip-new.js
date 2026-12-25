// 여행방 만들기: 지역 누르기, 달력에서 출발·도착 누르기, 이름은 비우면 저절로.
// 만든 사람이 방장이 되고, 만든 방 개요(초대 보내기가 맨 위)로 간다
var DRAFT_KEY = 'tripmate.trip-draft';
// 단체 여행으로 많이 가는 곳(사진이 있는 열두 곳, common.js REGION_PHOTO 에 적은 차례대로).
// 지역 이름은 카카오 길찾기 검색어로도 쓰여서 시·군 이름 그대로
var REGIONS = Object.keys(REGION_PHOTO);
var REGIONS_SHOWN = 6; // 처음 보이는 지역 수. 나머지는 "더 보기"로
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
      var field = $('#destination').val(clear ? '' : name);
      if (typing) unfold(field);
      else if (!isFolded(field)) fold(field);
      if (typing) field.trigger('focus');
      refreshTitleAndCover();
    }).appendTo(box);
  });

  var rest = box.children().slice(REGIONS_SHOWN, REGIONS.length).prop('hidden', true);
  var more = $('<button type="button" class="toggle">').text('더 보기').attr('aria-label', '다른 지역 더 보기');
  more.click(function () {
    rest.prop('hidden', false).addClass('shown-now');
    more.remove();
  });
  box.append(more);
}

function destination() {
  return $('#destination').val().trim();
}

// 달력: 한 달씩. 지난 날은 못 누른다. 첫 번째 누름은 출발, 두 번째는 도착(출발보다 앞이면 출발을 바꾼다).
// 숙소 앱처럼 출발·도착은 동그라미, 그 사이는 띠로 이어 며칠짜리 일정이 한 줄로 보이게
function renderCalendar() {
  renderMonth($('#cal'), shown, function (month) { shown = month; renderCalendar(); }, dayCell);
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
    .toggleClass('in-range', !!(range && key > picked.start && key < picked.end))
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
  $('#form-error').prop('hidden', true);
  renderCalendar();
  renderQuickDates();
  var text;
  if (!picked.start) text = '가는 날을 눌러 주세요. 몇 박인지는 그다음에 골라요.';
  else if (!picked.end) text = formatPeriod(picked.start, null).replace(' 당일', '') + ' 가는 날 · 몇 박인지 고르거나 오는 날을 눌러 주세요';
  else text = formatPeriod(picked.start, picked.end);
  $('#period').text(text).toggleClass('set', !!picked.end);
  refreshTitleAndCover();
}

// "이번 주말", "다음 주말": 금요일 출발, 일요일 도착. 오늘이 금·토·일이면 이번 주말은 오늘부터
var FRIDAY = 5;
function renderQuickDates() {
  var box = $('#quick-dates').empty();
  if (picked.start && !picked.end) return renderNights(box);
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

// 가는 날만 고른 동안은 주말 단추 자리에 몇 박인지. 월말에 떠나도 달을 넘겨 오는 날을 찾지 않게
function renderNights(box) {
  ['당일', '1박', '2박', '3박'].forEach(function (label, nights) {
    $('<button type="button" class="toggle">').text(label).click(function () {
      picked.end = addDays(picked.start, nights);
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
  // 휴대폰에서는 고른 날 글이 아래 붙은 단추에 가려서, 고른 것을 단추 바로 위에 한 번 더
  var chosen = [destination(), picked.end ? formatPeriod(picked.start, picked.end) : ''].filter(Boolean);
  $('#picked').text(chosen.join(' · ')).prop('hidden', !chosen.length);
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
      ? '이름만 쓰고 들어오면 방을 만들 수 없어요. 카카오로 로그인하면 바로 만들 수 있어요.'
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
  $('#destination').on('input', refreshTitleAndCover);
  $('#btn-title').click(function () {
    unfold($('#title-field'), $(this));
    $('#title-field').find('input').trigger('focus');
  });
  $('#trip-form').submit(function (e) {
    e.preventDefault();
    if (picked.start && !picked.end) {
      $('#form-error').text('몇 박인지 고르거나 오는 날을 눌러 주세요.').prop('hidden', false);
      return;
    }
    createTrip(readForm());
  });

  var draft = takeDraft();
  if (draft && draft.title) resumeDraft(draft);
  else applyDates();
});
