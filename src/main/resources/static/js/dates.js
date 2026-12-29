// 날짜 맞추기: 되는 날 달력(여러 날 누르기)과 좋은 날짜 후보 셈. 개요(trip.js)와 설문(survey.js)이 같이 쓴다
// API 는 부르지 않는다. 그리는 값은 GET /api/trips/1/dates 응답이다
//   { "memberCount": 8, "responded": 5, "available": { "2027-01-15": [1, 2, 5] } }

var HEAT_LEVELS = 4; // 많이 겹친 날일수록 진하게, 4단계
var MONTHS_SHOWN = 12; // 이번 달부터 열두 달. 되는 날은 서버도 1년 안만 받는다

function addDays(key, days) {
  var date = new Date(key + 'T00:00:00');
  date.setDate(date.getDate() + days);
  return isoDate(date);
}

// 달력 한 달: 머리(이전·다음 달 단추)와 달 고르기 줄(먼 달도 한 번에), 요일 줄을 그리고, 날짜 칸은 dayCell(date, todayKey) 가 만든다.
// 지난 달로는 못 가고, 이번 달은 이번 주부터 그린다(월말에 못 누르는 회색 날만 넉 줄이 보였다). 되는 날 달력(아래)과 방 만들기 달력(trip-new.js)이 같이 쓴다
// renderMonth($('#cal'), shown, function (month) { shown = month; draw(); }, dayCell)
function renderMonth(el, shown, onMove, dayCell) {
  var now = today();
  var year = shown.getFullYear();
  var month = shown.getMonth();
  var isThisMonth = year === now.getFullYear() && month === now.getMonth();
  var lastMonth = new Date(now.getFullYear(), now.getMonth() + MONTHS_SHOWN - 1, 1);
  var focused = el.find('button').index(document.activeElement);   // 0 이전 달, 1 다음 달, -1 달력 밖
  // 비운 사이 페이지가 짧아지면 브라우저가 화면을 위로 끌어올린다. 다 그릴 때까지 높이를 붙잡아 보던 자리를 지킨다
  el.css('min-height', el.outerHeight());
  requestAnimationFrame(function () { el.css('min-height', ''); });
  el.empty().addClass('cal');
  $('<div class="cal-head">').appendTo(el).append(
    $('<button type="button" class="cal-nav" aria-label="이전 달">‹</button>')
      .prop('disabled', isThisMonth)
      .click(function () { onMove(new Date(year, month - 1, 1)); }),
    $('<span class="strong">').text(year + '년 ' + (month + 1) + '월'),
    $('<button type="button" class="cal-nav" aria-label="다음 달">›</button>')
      .prop('disabled', shown >= lastMonth)
      .click(function () { onMove(new Date(year, month + 1, 1)); }));
  monthStrip(el, shown, onMove);

  var grid = $('<div class="cal-grid">').appendTo(el);
  WEEKDAYS.forEach(function (weekday) { $('<span class="cal-week">').text(weekday).appendTo(grid); });
  var firstDay = isThisMonth ? Math.max(1, now.getDate() - now.getDay()) : 1;
  var blanks = new Date(year, month, firstDay).getDay();
  for (var i = 0; i < blanks; i++) $('<span>').appendTo(grid);
  var lastDay = new Date(year, month + 1, 0).getDate();
  var todayKey = isoDate(now);
  for (var day = firstDay; day <= lastDay; day++) grid.append(dayCell(new Date(year, month, day), todayKey));
  // 새로 그리면 누르던 단추가 사라진다. 키보드로 이어 누르게 그 자리 단추로 초점을 돌려준다.
  // 끝 달에 닿아 못 누르게 된 화살표면 반대쪽 화살표로
  if (focused < 0) return;
  var again = el.find('button').eq(focused);
  if (again.prop('disabled')) again = el.find('.cal-nav:not(:disabled)').first();
  if (again.length) again[0].focus({ preventScroll: true });
}

// 이번 달부터 열두 달을 옆으로 늘어놓는다. 봄에 갈 방을 겨울에 만들 때 화살표를 달마다 누르지 않게
function monthStrip(el, shown, onMove) {
  var now = today();
  var strip = $('<div class="cal-months" role="group" aria-label="달 고르기">').appendTo(el);
  for (var i = 0; i < MONTHS_SHOWN; i++) {
    var month = new Date(now.getFullYear(), now.getMonth() + i, 1);
    $('<button type="button" class="cal-month">').text((month.getMonth() + 1) + '월').data('month', month)
      .attr('aria-label', month.getFullYear() + '년 ' + (month.getMonth() + 1) + '월')
      .attr('aria-pressed', month.getTime() === shown.getTime())
      .click(function () { onMove($(this).data('month')); }).appendTo(strip);
  }
  var chosen = strip.children('[aria-pressed="true"]')[0];
  if (chosen) strip[0].scrollLeft = chosen.offsetLeft - (strip[0].clientWidth - chosen.offsetWidth) / 2;
}

// 되는 날 달력. mine 은 내가 고른 날(Set), available 은 날짜별 되는 사람. 칸의 숫자는 되는 사람 수
// availabilityCalendar(el, { mine: new Set(), available: {}, total: 8, editable: true, onChange: function (mine) {} })
// 남이 날짜를 고를 때마다 다시 그려지므로 보고 있던 달을 칸에 적어 둔다(안 그러면 이번 달로 튕긴다)
function availabilityCalendar(el, opts) {
  var shown = el.data('shown-month') || firstPickedMonth(opts);

  function draw() {
    renderMonth(el, shown, function (month) { shown = month; el.data('shown-month', month); draw(); },
      function (date, todayKey) { return availabilityDay(date, opts, todayKey); });
    if (!opts.editable) return;
    el.append(weekendButton(el, opts, draw));
    // 하루씩 눌러 금·토·일이 다 차거나 비면 단추도 따라 바뀐다
    el.find('.cal-day').click(function () { el.find('.cal-weekend').replaceWith(weekendButton(el, opts, draw)); });
  }

  draw();
}

// 처음 열 달: 내가 고른 날이 있으면 그 달, 없으면 친구들이 고른 첫 달. 친구들은 3월을 보는데 나만 이번 달부터 넘기지 않게
function firstPickedMonth(opts) {
  var todayKey = isoDate(today());
  var picked = opts.mine.size ? Array.from(opts.mine) : Object.keys(opts.available);
  var first = picked.filter(function (key) { return key >= todayKey; }).sort()[0];
  return first ? new Date(Number(first.slice(0, 4)), Number(first.slice(5, 7)) - 1, 1) : firstOpenMonth();
}

// 고른 날이 없을 때 여는 달. 월말이면 누를 날이 며칠뿐이라 다음 달부터 보인다
function firstOpenMonth() {
  var now = today();
  var weekLater = new Date(now.getFullYear(), now.getMonth(), now.getDate() + 7);
  return new Date(weekLater.getFullYear(), weekLater.getMonth(), 1);
}

// 보이는 달의 금·토·일을 한 번에. 이미 다 골랐으면 한 번에 뺀다
function weekendButton(el, opts, draw) {
  var weekends = el.find('.cal-day:not(:disabled)').map(function () { return $(this).data('date'); }).get()
    .filter(function (key) { return [5, 6, 0].indexOf(new Date(key + 'T00:00:00').getDay()) >= 0; });
  var all = weekends.every(function (key) { return opts.mine.has(key); });
  return $('<button type="button" class="toggle block cal-weekend">').text('이 달 금·토·일 다 돼요')
    .prop('hidden', !weekends.length).attr('aria-pressed', all).click(function () {
      weekends.forEach(function (key) {
        if (all) opts.mine.delete(key);
        else opts.mine.add(key);
      });
      draw();
      opts.onChange(opts.mine);
    });
}

// 달력 날짜 칸 하나. 지난 날과(보기만 할 때) 아무도 안 되는 날은 못 누른다
function availabilityDay(date, opts, todayKey) {
  var key = isoDate(date);
  var count = (opts.available[key] || []).length;
  var heat = count ? Math.ceil(count / opts.total * HEAT_LEVELS) : 0;
  var cell = $('<button type="button" class="cal-day avail">').attr('data-date', key).attr('data-heat', heat)
    .attr('aria-pressed', opts.mine.has(key))
    .attr('aria-label', (date.getMonth() + 1) + '월 ' + date.getDate() + '일' + (count ? ', ' + count + '명 가능' : ''))
    .prop('disabled', key < todayKey || (!opts.editable && !count))
    .toggleClass('sat', date.getDay() === 6).toggleClass('sun', date.getDay() === 0)
    .append($('<span>').text(date.getDate()), count ? $('<small>').text(count) : null);
  if (opts.editable) {
    cell.click(function () {
      if (opts.mine.has(key)) opts.mine.delete(key);
      else opts.mine.add(key);
      $(this).attr('aria-pressed', opts.mine.has(key));
      delight(this);
      opts.onChange(opts.mine);
    });
  }
  return cell;
}

// 좋은 날짜 후보: nights 박(0 = 당일)까지의 창을 모두 보고, 그 날들에 다 되는 사람이 많은 순
// (같으면 원하는 길이에 가까운 것, 이른 날). 사람 8명 × 날 60개라 그냥 다 센다.
// 길이를 2박으로 묶지 않는 것은 6일 내내 되는 무리도 3·4박 후보를 받게 하려는 것이다
// bestWindows(board, trip.members, 3, 2) -> [{ start, end, nights, ok: [멤버], missing: [멤버] }]
function bestWindows(board, members, limit, nights) {
  var days = Object.keys(board.available).sort();
  var found = [];
  for (var len = nights + 1; len >= 1; len--) {
    found = found.concat(windowsOf(board, members, days, len));
  }
  found.sort(function (a, b) {
    if (a.ok.length !== b.ok.length) return b.ok.length - a.ok.length;
    var nearer = Math.abs(a.nights - nights) - Math.abs(b.nights - nights);
    if (nearer !== 0) return nearer;
    return a.start < b.start ? -1 : 1;
  });

  // 같은 시작일의 짧은 창은 긴 창에 묻히니 날이 겹치지 않게 고른다
  var picked = [];
  found.forEach(function (candidate) {
    var overlaps = picked.some(function (p) { return candidate.start <= p.end && candidate.end >= p.start; });
    if (picked.length < limit && !overlaps) picked.push(candidate);
  });

  // 고른 박 수 창은 사람이 조금 적어도 꼭 하나 보인다. 사람 수로만 고르면 "2박"을 눌렀는데 1박 후보만 떠서
  // 겹치는 2박 창이 통째로 빠진다
  var hasWanted = picked.some(function (w) { return w.nights === nights; });
  if (!hasWanted) {
    var sameLength = found.find(function (w) { return w.nights === nights; });
    if (sameLength) {
      if (picked.length >= limit) picked.pop();
      picked.push(sameLength);
    }
  }
  return picked;
}

// start 부터 len 일 동안의 창마다 다 되는 사람(ok)과 하루라도 안 되는 사람(missing)
function windowsOf(board, members, days, len) {
  var windows = [];
  days.forEach(function (start) {
    var ok = members.filter(function (m) { return availableEveryDay(board, m.id, start, len); });
    if (!ok.length) return;
    windows.push({ start: start, end: addDays(start, len - 1), nights: len - 1, ok: ok,
      missing: members.filter(function (m) { return ok.indexOf(m) < 0; }) });
  });
  return windows;
}

function availableEveryDay(board, memberId, start, len) {
  for (var i = 0; i < len; i++) {
    if ((board.available[addDays(start, i)] || []).indexOf(memberId) < 0) return false;
  }
  return true;
}
