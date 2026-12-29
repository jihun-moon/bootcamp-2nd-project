// 여행 코스 상자(개요). 방장이 추천받아 마음에 안 드는 칸만 바꾸고 정하면 모두에게 보인다. trip·tripId 는 trip.js

var courseDraft = null;   // 아직 안 정한 추천 [{ day, kind, label, options, at }]. at 은 지금 보이는 곳의 차례
var courseBusy = false;
var courseThrifty = false; // 알뜰 코스를 보는 중인지
var COURSE_FAILS = {
  400: '방 지역이 비어 있어요. 지역을 넣으면 코스를 짤 수 있어요.',
  429: '너무 자주 찾았어요. 잠시 뒤에 다시 해 주세요.',
  503: '지금은 지도에서 찾을 수 없어요. 잠시 뒤에 다시 해 주세요.'
};

// GET: /api/trips/1/course  -> [{ "day": 1, "kind": "PLAY", "label": "구경", "name", "address", "url", "x", "y" }]
// 고르는 중에 친구가 방을 바꿔 다시 그려도 고르던 코스는 그대로 둔다
function loadCourse(me) {
  if (courseDraft || courseBusy) return;
  api('GET', '/api/trips/' + tripId + '/course').done(function (stops) {
    if (!courseDraft && !courseBusy) drawSavedCourse(me, stops);
  });
}

function drawSavedCourse(me, stops) {
  var canPlan = me.host && tripPhase() !== 'after';
  $('#later-course').prop('hidden', !canPlan || stops.length > 0).off('click')
    .click(function () { recommendCourse(false); });
  $('#course-card').prop('hidden', !stops.length);
  if (!stops.length) return;
  $('#course-note').text('영업 시간과 쉬는 날은 이름을 눌러 확인해 주세요.');
  drawCourseDays(stops);
  var actions = $('#course-actions').empty();
  if (!canPlan) return;
  actions.append(
    $('<button type="button" class="btn">').text('다시 추천받기')
      .click(function () { recommendCourse(false); }),
    $('<button type="button" class="link small error">').text('코스 지우기').click(function () {
      askConfirm('정한 코스를 지울까요?', '지우기', true).done(function () { saveCourse([], '코스를 지웠어요.'); });
    }));
}

// 번호는 지도 이름표와 같다. action 을 주면 줄마다 그 단추를 붙인다
function drawCourseDays(stops, action) {
  var box = $('#course-days').empty();
  var list = null;
  var day = 0;
  stops.forEach(function (stop, i) {
    if (stop.day !== day) {
      day = stop.day;
      list = $('<ol class="place-list">');
      box.append($('<h3>').text(courseDayLabel(day)), list);
    }
    var name = $('<a class="strong" target="_blank" rel="noopener">').attr('href', stop.url).text(stop.name + ' ↗');
    var facts = [stop.label, stop.why, stop.address].filter(Boolean).join(' · ');
    var words = $('<div>').append(name, $('<p class="muted small">').text(facts));
    // 마트에 가기 전에 집에 있는 양념·젓가락부터 챙기면 그만큼 덜 산다(shopping.js HOME_ITEMS)
    if (stop.kind === 'MART') {
      words.append($('<a class="link small">').attr('href', '/trips/' + tripId + '/shopping#home-items')
        .text('집에서 가져올 것 먼저 보기'));
    }
    list.append($('<li>').append(
      $('<span class="place-no" aria-hidden="true">').text(i + 1),
      words,
      action ? action(i) : null));
  });
  showPlaceMap('#course', stops, null);
}

// 1 -> "첫날 15일(금)", 날짜가 없으면 "첫날"
function courseDayLabel(day) {
  var label = day === 1 ? '첫날' : day + '일째';
  if (!trip.startDate) return label;
  var date = new Date(trip.startDate + 'T00:00:00');
  date.setDate(date.getDate() + day - 1);
  return label + ' ' + dayLabel(isoDate(date));
}

// POST: /api/trips/1/course/recommend?thrifty=true
// -> { "base": "숲속 독채", "slots": [{ "day": 1, "kind": "PLAY", "label": "구경", "options": [{ "name", "why", ... }] }] }
function recommendCourse(thrifty) {
  if (courseBusy) return;
  courseThrifty = thrifty;
  courseBusy = true;
  $('#later-course').prop('hidden', true);
  $('#course-card').prop('hidden', false);
  $('#course-note').text('갈 만한 곳을 찾고 있어요. 몇 초 걸려요.');
  $('#course-map').prop('hidden', true).next('.map-open').remove();
  $('#course-actions').empty();
  $('#course-days').html('<ul class="place-list"><li class="skeleton"></li><li class="skeleton"></li>'
    + '<li class="skeleton"></li></ul>');
  api('POST', '/api/trips/' + tripId + '/course/recommend?thrifty=' + thrifty).done(function (found) {
    if (!found.slots.length) {
      closeDraft('갈 만한 곳을 못 찾았어요. 방 지역을 "가평"처럼 적었는지 봐 주세요.');
      return;
    }
    courseBusy = false;
    courseDraft = found.slots.map(function (slot) { return $.extend({ at: 0 }, slot); });
    var how = thrifty ? ' 가까이에서 돈이 덜 드는 편인 곳으로 골랐어요. 카페는 뺐어요.' : ' 둘레에서 골랐어요.';
    $('#course-note').text(found.base + how + ' 마음에 안 드는 곳만 바꾸고 정해 주세요.'
      + (thrifty ? ' 요금과 ' : ' ') + '영업 시간은 이름을 눌러 확인해 주세요.');
    drawDraft();
    $('#course-card')[0].scrollIntoView({ behavior: REDUCE_MOTION ? 'auto' : 'smooth', block: 'nearest' });
  }).fail(function (xhr) {
    closeDraft(xhr.status === 401 ? '' : COURSE_FAILS[xhr.status] || '코스를 못 짰어요. 다시 눌러 주세요.');
  });
}

// 고르던 것을 버리고 정해 둔 코스(없으면 단추)로 돌아간다
function closeDraft(message) {
  courseBusy = false;
  courseDraft = null;
  if (message) showToast(message);
  loadCourse(findMe(trip));
}

function drawDraft() {
  var stops = courseDraft.map(function (slot) {
    return $.extend({ day: slot.day, kind: slot.kind, label: slot.label }, slot.options[slot.at]);
  });
  drawCourseDays(stops, swapButton);
  $('#course-actions').empty().append(
    $('<button type="button" class="btn primary">').text('이 코스로 정하기').click(function () {
      saveCourse(stops.map(function (stop) {
        return { day: stop.day, kind: stop.kind, name: stop.name, address: stop.address, url: stop.url,
          x: stop.x, y: stop.y };
      }), '코스를 정했어요. 친구들 화면에도 보여요.');
    }),
    $('<button type="button" class="btn">').text(courseThrifty ? '보통 코스로 보기' : '알뜰 코스로 보기')
      .click(function () { recommendCourse(!courseThrifty); }),
    $('<button type="button" class="link small">').text('그만두기').click(function () { closeDraft(); }));
}

// 후보를 차례로 돌려 끝까지 보면 처음 곳으로 온다
function swapButton(i) {
  var slot = courseDraft[i];
  if (slot.options.length < 2) return null;
  return $('<button type="button" class="btn small">').text('다른 곳')
    .attr('aria-label', courseDayLabel(slot.day) + ' ' + slot.label + ' 다른 곳 보기')
    .click(function () {
      slot.at = (slot.at + 1) % slot.options.length;
      drawDraft();
      $('#course-days .btn.small').filter(function () {
        return $(this).closest('li').find('.place-no').text() === String(i + 1);
      }).trigger('focus');   // 다시 그려도 누르던 자리에서 이어 누르게
    });
}

// PUT: /api/trips/1/course  { "stops": [...] }   빈 목록이면 지운다
function saveCourse(stops, message) {
  var buttons = $('#course-actions button').prop('disabled', true);
  api('PUT', '/api/trips/' + tripId + '/course', { stops: stops }).done(function (saved) {
    courseDraft = null;
    drawSavedCourse(findMe(trip), saved);
    showToast(message);
  }).fail(function (xhr) {
    buttons.prop('disabled', false);
    if (xhr.status !== 401) showToast('저장하지 못했어요. 다시 눌러 주세요.');
  });
}
