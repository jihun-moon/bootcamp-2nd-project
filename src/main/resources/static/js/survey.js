// 설문: 질문을 한 장씩 고르고, 마지막 장에서 숙소에 없으면 아쉬운 것을 고르고 저장한다.
// 귀찮으면 안 한다. 점수에 쓰는 것만 묻고(RoleScorer), 한 번 누르면 다음 장으로 넘어가고, 차 없는 사람에게는 운전을 묻지 않는다.
// 질문은 다섯 장(운전하면 1장 더, 날짜가 없는 방은 1장 더, 당일치기는 1장 덜), 그 뒤 마지막 1장
var tripId = $('body').data('trip-id');

// key 와 value 는 Spring SurveyDto.Request 의 칸 이름·enum 값과 같아야 한다
var QUESTIONS = [
  // 방에 날짜가 아직 없을 때만. 친구들이 설문하는 김에 되는 날도 같이 누른다(따로 할 일이 늘지 않게)
  { key: 'dates', title: '언제 돼요?', type: 'dates', note: '되는 날을 모두 눌러 주세요. 겹치는 날로 방장이 정해요.',
    when: function () { return trip && !trip.startDate; } },
  { key: 'activity', title: '여행 가서 더 끌리는 쪽은?', options: [
    { label: '숙소에서 쉬기', value: 'INDOOR' }, { label: '반반', value: 'BOTH' }, { label: '밖에서 놀기', value: 'OUTDOOR' }] },
  { key: 'planning', title: '일정은 어떻게 짜는 편?', options: [
    { label: '분 단위로 계획', value: 'PLANNER' }, { label: '큰 틀만', value: 'OUTLINE' },
    { label: '그때그때', value: 'SPONTANEOUS' }] },
  // 운전할지까지 여기서 끝낸다. 따로 물으면 차가 없다고 한 사람에게 "운전 맡을래요?"가 또 나온다.
  // 서버에는 hasCar·separateDeparture 와 피하고 싶은 일(DRIVING)로 보낸다(saveSurvey)
  { key: 'ride', title: '어떻게 가요?', options: [
    { label: '내 차로 운전할게요', value: 'CAR' }, { label: '차는 있는데 운전은 쉴래요', value: 'CAR_REST' },
    { label: '친구 차 얻어 탈래요', value: 'RIDE' }, { label: '기차·버스로 따로 가요', value: 'TRANSIT' }] },
  // 운전하는 사람만. 출발 동네는 길찾기 출발점, 따로 출발은 운전 점수(-2)에만 쓰여서 차 없는 사람에게는 묻지 않는다
  { key: 'departure', title: '차는 어디서 출발해요?', type: 'departure',
    note: '동네까지만 적어 주세요. 길찾기에만 쓰고, 다른 사람에게는 거리·시간만 보여요.',
    when: function () { return answers.ride === 'CAR'; } },
  // 성향만으로 정하면 계획형이 늘 총무가 되니 본인 뜻을 같이 받는다. 새 방은 남은 일이 총무 하나라 한 번만 누른다
  { key: 'money', title: '총무, 맡아 줄래요?', note: '돈 걷고 쓴 돈 적는 일이에요.', options: [
    { label: '제가 할게요', value: 'WANT' }, { label: '아무나 괜찮아요', value: 'ANY' },
    { label: '저는 빼 주세요', value: 'AVOID' }],
    when: asksMoneyOnly },
  // 예전 방은 장보기·요리 같은 일도 있어 여러 개를 고른다
  { key: 'avoid', title: '맡고 싶은 일 있어요?', type: 'avoid', note: '없으면 그냥 넘어가요.',
    when: function () { return CHORES.length > 0 && !asksMoneyOnly(); } },
  // 숙소 추천은 이 답으로 한다(StaySearchService.recommend). 당일치기는 숙소가 없어 묻지 않는다
  { key: 'stayType', title: '어떤 숙소가 끌려요?', options: [
    { label: '우리끼리 쓰는 독채', value: 'PRIVATE_HOUSE' }, { label: '물놀이 되는 풀빌라', value: 'POOL_VILLA' },
    { label: '캠핑 느낌 글램핑', value: 'GLAMPING' }, { label: '편한 호텔·리조트', value: 'HOTEL' },
    { label: '아무 데나 좋아요', value: 'ANY' }],
    when: function () { return !isDayTrip(trip); } }
];

// Spring Chore enum 에서 운전만 뺀 목록(운전은 "어떻게 가요?"에서 정한다). 이 방에 있는 역할의 일만 묻는다(loadChores)
var CHORES = [
  { label: '요리·바베큐', value: 'COOKING' }, { label: '돈 관리', value: 'MONEY' },
  { label: '장보기', value: 'SHOPPING' }, { label: '사진·기록', value: 'PHOTO' }, { label: '음악 틀기', value: 'MUSIC' }
];
var MAX_WANT = 2;

// Spring Amenity enum 과 같은 키. 시설 이름("화장실 2개") 대신 가서 하는 일로 물어 따져 보지 않고 바로 누르게 했다.
// 독채(DETACHED)는 "어떤 숙소가 끌려요?" 답을 보고 서버가 채운다
var AMENITIES = [
  { key: 'PRIVATE_BBQ', label: '고기 구워 먹기' }, { key: 'HEATED_POOL', label: '따뜻한 물놀이' },
  { key: 'KARAOKE', label: '노래 부르기' }, { key: 'ROOMS_3_PLUS', label: '방 넉넉하게' },
  { key: 'BATHS_2_PLUS', label: '화장실 안 기다리기' }, { key: 'BARRIER_FREE', label: '계단 없이 다니기' }
];

// 서버 점수는 1~5. 세 단계로 물으면 단추가 21개라 "없으면 아쉬운 것"만 누르게 했다. 안 누르면 3점(상관없음)
var LEVEL_DEFAULT = 3;
var LEVEL_MUST = 5;
var MUST_FROM = 4; // 예전에 4점으로 답한 것도 눌린 것으로 보인다

// 고른 것이 칠해지는 걸 잠깐 보여 주고 넘긴다(바로 넘기면 뭘 눌렀는지 못 본다)
var PICK_SHOW_MS = 180;

var lastFilled = false;   // 지난 방에서 낸 답을 채워 뒀는지(2탄·3탄 방)
var me = null;
var trip = null;
var dateBoard = null;   // GET /api/trips/1/dates 응답(날짜 맞추기 판)
var myDates = new Set();
var hadDates = false; // 저장해 둔 되는 날이 있나
var step = 0;
var answers = { separateDeparture: false, mobilityLimited: false, avoid: [], want: [], stayType: null };
var preferences = {};

function asksMoneyOnly() {
  return CHORES.length === 1 && CHORES[0].value === 'MONEY';
}

// 지금 사람에게 보이는 장(차 없으면 출발 장이 빠진다)
function visibleQuestions() {
  return QUESTIONS.filter(function (q) { return !q.when || q.when(); });
}

// 지금 몇째 장인지와 모두 몇 장인지. 마지막 장까지 센다
function position() {
  var shown = visibleQuestions();
  var total = shown.length + 1;
  var index = step < QUESTIONS.length ? shown.indexOf(QUESTIONS[step]) + 1 : total;
  return { index: index, total: total };
}

function counterText() {
  var at = position();
  return me.name + ' · ' + at.index + ' / ' + at.total;
}

// when 이 거짓인 장(차 없는 사람의 출발 동네)은 답을 비우고 가던 쪽으로 건너뛴다
function goToStep(next) {
  // 날짜를 정한 방은 0번 장(되는 날)이 빠진다. "답 수정"로 처음에 갈 때도 뒤가 아니라 다음 장을 찾는다
  var forward = next >= step || next === 0;
  var moved = next !== step;
  step = next;
  var question = QUESTIONS[step];
  if (question && question.when && !question.when()) {
    if (question.key === 'departure') answers.departure = null;
    goToStep(forward ? step + 1 : step - 1);
    return;
  }

  var onPreferences = step >= QUESTIONS.length;
  var at = position();
  // 첫 장부터 한 칸 차 있어야 "시작했다"가 보인다
  $('#progress').css('width', (at.index / at.total * 100) + '%');
  $('#step-question').prop('hidden', onPreferences);
  $('#step-preferences').prop('hidden', !onPreferences);
  $('#step-saved').prop('hidden', true);
  // 날짜 장이 빠진 방은 첫 장이 1번 칸이라 장 번호로 본다. 그보다 앞으로 가면 갈 장이 없다
  $('.btn-back').prop('hidden', at.index === 1);
  $('#q-welcome').prop('hidden', at.index !== 1 || me.surveyDone || lastFilled);
  $('#same-answers').prop('hidden', !lastFilled || !question || question.key !== 'activity');
  if (moved) slideIn(onPreferences ? '#step-preferences' : '#step-question', forward);

  if (onPreferences) {
    $('#p-count').text(counterText());
    renderPreferences();
  } else {
    renderQuestion(question);
  }
}

function renderQuestion(question) {
  $('#q-count').text(counterText());
  $('#q-title').text(question.title);
  $('#q-note').text(question.note || '').prop('hidden', !question.note);
  // 고르기 단추만 두 칸 격자. 달력·입력칸·여러 개 고르기는 한 줄로(격자에 넣으면 PC 에서 달력이 좁은 칸에 낀다)
  var box = $('#q-options').empty().toggleClass('single', !!question.type);
  if (question.type === 'dates') renderDates(box);
  else if (question.type === 'departure') renderDeparture(box);
  else if (question.type === 'avoid') renderAvoid(box);
  else renderChoices(question, box);
}

// 하나 고르면 바로 다음 장
function renderChoices(question, box) {
  question.options.forEach(function (option) {
    var chosen = answers[question.key] === option.value;
    $('<button type="button" class="choice">').toggleClass('on', chosen).text(option.label).click(function () {
      if (box.hasClass('picking')) return; // 빠르게 두 번 눌러 한 장을 건너뛰지 않게
      answers[question.key] = option.value;
      box.addClass('picking');
      $(this).addClass('on').siblings().removeClass('on');
      setTimeout(function () { box.removeClass('picking'); goToStep(step + 1); }, REDUCE_MOTION ? 0 : PICK_SHOW_MS);
    }).appendTo(box);
  });
}

function renderDeparture(box) {
  var field = $('<input type="text" maxlength="30" placeholder="예: 서울 마포구" enterkeyhint="next">')
    .val(answers.departure || '');
  // 다 같이 떠나는 것이 보통이라 따로 떠나는 사람만 누른다
  var separate = $('<button type="button" class="toggle">').text('나는 따로 출발해요')
    .attr('aria-pressed', answers.separateDeparture).click(function () {
      answers.separateDeparture = !answers.separateDeparture;
      $(this).attr('aria-pressed', answers.separateDeparture);
      refresh();
    });
  var next = $('<button type="button" class="btn primary block">').click(function () {
    answers.departure = field.val().trim() || null;
    goToStep(step + 1);
  });
  // 날짜 장("3일 골랐어요 · 다음")처럼 단추가 지금 무엇이 넘어가는지 말한다.
  // 따로 출발만 골라도 "다음"이다. "건너뛰기"라고 하면 방금 고른 것이 버려지는 줄 안다
  var refresh = function () {
    var answered = field.val().trim() || answers.separateDeparture;
    next.text(answered ? '다음' : '출발 동네 건너뛰기');
  };
  field.on('input', refresh);
  field.on('keydown', function (e) {
    // 한글을 치던 중의 엔터는 글자를 맺는 것이라 넘기지 않는다
    if (e.key === 'Enter' && !e.originalEvent.isComposing) next.click();
  });
  refresh();
  box.append(field, $('<div class="toggles">').append(separate), next);
  if (!answers.departure) field.trigger('focus');
}

// 되는 날 달력. 다음을 누르면 바로 저장한다
function renderDates(box) {
  var cal = $('<div>');
  var next = $('<button type="button" class="btn primary block">');
  var refresh = function () { next.text(myDates.size ? myDates.size + '일 골랐어요 · 다음' : '아직 몰라요 · 다음'); };
  var available = dateBoard ? dateBoard.available : {};
  box.append(cal, next);   // 달 고르기 줄이 자리를 재므로 그리기 전에 붙인다
  availabilityCalendar(cal, { mine: myDates, available: available, total: appMembersOf(trip).length,
    editable: true, onChange: refresh });
  next.click(function () {
    if (myDates.size || hadDates) saveDates();   // 골랐던 날을 다 지운 것도 저장한다
    hadDates = myDates.size > 0;
    goToStep(step + 1);
  });
  refresh();
}

// PUT: /api/trips/1/members/2/dates  { "dates": ["2027-01-15", "2027-01-16"] }
// 설문 저장과 따로라 중간에 나가도 날짜는 남는다
function saveDates() {
  api('PUT', '/api/trips/' + tripId + '/members/' + me.id + '/dates', { dates: Array.from(myDates) });
}

// 먼저 하고 싶은 일만 보인다. 피하고 싶은 일은 있는 사람만 펼친다(전에 고른 것이 있으면 펼친 채로).
// 같은 일은 한 줄에만 켜지고, 맡고 싶은 일은 두 개를 넘기면 먼저 고른 것이 꺼진다
function renderAvoid(box) {
  var want = answers.want.slice();
  var avoid = answers.avoid.slice();
  var mobility = answers.mobilityLimited;
  var wantChips = $('<div class="toggle-grid two">');
  var avoidChips = $('<div class="toggle-grid two">');
  var next = $('<button type="button" class="btn primary block">');
  var paint = function () {
    wantChips.children().each(function () { $(this).attr('aria-pressed', want.indexOf($(this).data('chore')) >= 0); });
    avoidChips.children('[data-chore]').each(function () {
      $(this).attr('aria-pressed', avoid.indexOf($(this).data('chore')) >= 0);
    });
    next.text((want.length + avoid.length > 0 || mobility) ? '다음' : '상관없어요 · 다음');
  };
  CHORES.forEach(function (chore) {
    $('<button type="button" class="toggle">').text(chore.label).attr('data-chore', chore.value).click(function () {
      pick(want, avoid, chore.value, MAX_WANT);
      paint();
    }).appendTo(wantChips);
    $('<button type="button" class="toggle">').text(chore.label).attr('data-chore', chore.value).click(function () {
      pick(avoid, want, chore.value, CHORES.length);
      paint();
    }).appendTo(avoidChips);
  });
  // 이동 제약은 남에게 사정이 보이지 않아야 한다. 고른 사람과 방장만 보고, 역할 근거에도 적히지 않는다
  $('<button type="button" class="toggle">').text('많이 걷는 일').attr('aria-pressed', mobility).click(function () {
    mobility = !mobility;
    $(this).attr('aria-pressed', mobility);
    paint();
  }).appendTo(avoidChips);
  next.click(function () {
    answers.want = want;
    answers.avoid = avoid;
    answers.mobilityLimited = mobility;
    goToStep(step + 1);
  });
  var avoidRow = $('<div class="chore-row">').append($('<p class="strong">').text('피하고 싶은 일'), avoidChips,
    $('<p class="muted small">').text('이동 사정은 본인과 방장만 봐요.'));
  var openAvoid = $('<button type="button" class="link">').text('피하고 싶은 일도 있어요').click(function () {
    unfold(avoidRow, $(this));
  });
  var hasAvoid = avoid.length > 0 || mobility;
  openAvoid.prop('hidden', hasAvoid);
  avoidRow.prop('hidden', !hasAvoid);
  paint();
  box.append(
    $('<div class="chore-row">').append(wantChips), openAvoid, avoidRow, next);
}

// 한 줄에서 켜고 끈다. 켜면 다른 줄의 같은 일은 끄고, 한도를 넘으면 먼저 고른 것부터 끈다
function pick(list, other, value, max) {
  var at = list.indexOf(value);
  if (at >= 0) {
    list.splice(at, 1);
    return;
  }
  list.push(value);
  if (list.length > max) list.shift();
  var otherAt = other.indexOf(value);
  if (otherAt >= 0) other.splice(otherAt, 1);
}

// 다음 장은 오른쪽에서, 이전 장은 왼쪽에서 살짝 들어온다. 어느 쪽으로 움직였는지 손이 안다
function slideIn(selector, forward) {
  if (REDUCE_MOTION) return;
  var el = $(selector).removeClass('slide-next slide-back');
  restartAnimation(el[0], forward ? 'slide-next' : 'slide-back');
}

function renderPreferences() {
  var dayTrip = isDayTrip(trip);
  $('#pref-title').text(dayTrip ? '마지막! 한 가지만 더' : '마지막! 이건 없으면 아쉬워요');
  $('#pref-hint').prop('hidden', dayTrip);
  var list = $('#preferences').empty().prop('hidden', dayTrip);
  if (dayTrip) return;
  AMENITIES.forEach(function (amenity) {
    $('<button type="button" class="toggle">').text(amenity.label)
      .attr('aria-pressed', preferences[amenity.key] >= MUST_FROM).click(function () {
        var must = preferences[amenity.key] < MUST_FROM;
        preferences[amenity.key] = must ? LEVEL_MUST : LEVEL_DEFAULT;
        $(this).attr('aria-pressed', must);
      }).appendTo(list);
  });
}

// PUT: /api/trips/1/members/2/survey
// { "activity": "INDOOR", "planning": "PLANNER", "hasCar": true, "separateDeparture": false,
//   "departure": "서울 마포구", "mobilityLimited": false, "avoid": ["DRIVING"], "want": ["PHOTO"],
//   "stayType": "PRIVATE_HOUSE", "preferences": { "PRIVATE_BBQ": 5, ... } }
function saveSurvey() {
  $('#btn-save').prop('disabled', true).text('저장 중…');
  var body = $.extend({}, answers, { preferences: preferences, wish: $('#wish').val().trim() || null });
  body.hasCar = answers.ride === 'CAR' || answers.ride === 'CAR_REST';
  body.separateDeparture = answers.ride === 'TRANSIT' || (answers.ride === 'CAR' && answers.separateDeparture);
  if (asksMoneyOnly()) {
    body.want = answers.money === 'WANT' ? ['MONEY'] : [];
    body.avoid = answers.money === 'AVOID' ? ['MONEY'] : [];
  }
  if (answers.ride === 'CAR_REST') body.avoid = body.avoid.concat('DRIVING');
  delete body.ride;
  delete body.money;
  api('PUT', '/api/trips/' + tripId + '/members/' + me.id + '/survey', body)
    .done(showSaved)
    .fail(function (xhr) { if (xhr.status !== 401) showToast('저장하지 못했어요. 다시 눌러 주세요.'); })
    .always(function () { $('#btn-save').prop('disabled', false).text('완료'); });
}

// GET: /api/trips/1/members/2/survey  -> SurveyDto.Response (처음이면 404)
// 다시 들어온 사람이 처음부터 다시 고르지 않게 지난 답을 채워 둔다
function loadMySurvey() {
  return api('GET', '/api/trips/' + tripId + '/members/' + me.id + '/survey').done(fillAnswers);
}

// GET: /api/trips/9/members/70/survey/last  -> SurveyDto.Response (지난 방이 없으면 204)
// 2탄·3탄 방이면 지난번 답을 채워 둔다. 달라진 것만 고치고 넘기면 된다
function loadLastSurvey() {
  return api('GET', '/api/trips/' + tripId + '/members/' + me.id + '/survey/last').done(function (survey) {
    if (!survey) return;
    fillAnswers(survey);
    lastFilled = true;
  });
}

function moneyOf(survey) {
  if (survey.want.indexOf('MONEY') >= 0) return 'WANT';
  return survey.avoid.indexOf('MONEY') >= 0 ? 'AVOID' : 'ANY';
}

function rideOf(survey) {
  if (survey.hasCar) return survey.avoid.indexOf('DRIVING') >= 0 ? 'CAR_REST' : 'CAR';
  return survey.separateDeparture ? 'TRANSIT' : 'RIDE';
}

// GET: /api/trips/1/roles  -> { "roles": [{ "title": "운전", "chore": "DRIVING" }], ... }
// 없는 역할의 일까지 물으면 "사진 찍고 싶다"고 답해도 아무 일이 안 생긴다. 못 읽었으면 모두 묻는다
function loadChores() {
  return api('GET', '/api/trips/' + tripId + '/roles').done(function (board) {
    var inRoom = CHORES.filter(function (chore) {
      return board.roles.some(function (role) { return role.chore === chore.value; });
    });
    CHORES = inRoom;
  });
}

function isNotDriving(chore) {
  return chore !== 'DRIVING';
}

function fillAnswers(survey) {
  answers = {
    activity: survey.activity, planning: survey.planning, ride: rideOf(survey),
    separateDeparture: survey.hasCar && survey.separateDeparture, departure: survey.departure || null,
    mobilityLimited: !!survey.mobilityLimited, avoid: survey.avoid.filter(isNotDriving),
    want: survey.want.filter(isNotDriving), money: moneyOf(survey), stayType: survey.stayType || null
  };
  $.extend(preferences, survey.preferences);
  // 종류를 묻기 전에 낸 답이면 "독채 꼭"을 독채로 옮겨 준다
  if (!survey.stayType && preferences.DETACHED >= MUST_FROM) answers.stayType = 'PRIVATE_HOUSE';
  $('#wish').val(survey.wish || '');
}

// GET: /api/trips/1/dates  -> { "memberCount": 8, "responded": 5, "available": { "2027-01-15": [1, 2, 5] } }
// 날짜가 없는 방은 지금까지 모인 되는 날을 먼저 읽어 둔다(내가 고른 날도 칠해 두려고)
function loadDates() {
  return api('GET', '/api/trips/' + tripId + '/dates').done(function (res) {
    dateBoard = res;
    Object.keys(res.available).forEach(function (date) {
      if (res.available[date].indexOf(me.id) >= 0) myDates.add(date);
    });
    hadDates = myDates.size > 0;
  });
}

// 이미 했으면 저장 화면부터 보여 준다
function startSurvey() {
  if (me.surveyDone) loadMySurvey().done(showSaved).fail(function () { goToStep(0); });
  else loadLastSurvey().always(function () { goToStep(0); });
}

function showSaved() {
  $('#step-question, #step-preferences').prop('hidden', true);
  $('#saved-title').text(me.name + ' 님 설문을 저장했어요');
  $('#progress').css('width', '100%');
  $('#step-saved').prop('hidden', false);
  loadTravelType();
  showVoteButton();
}

// GET: /api/trips/1/stays  -> { "stays": [{ "id": 3, "chosen": false, "voterIds": [2] }], ... }
// 올라온 숙소가 없거나 벌써 정했거나 내가 투표했으면 눌러도 할 일이 없어 단추를 안 보인다.
// 보일 때는 이게 다음 할 일이라 이것만 채운 단추로 둔다
function showVoteButton() {
  api('GET', '/api/trips/' + tripId + '/stays').done(function (res) {
    var stays = res.stays;
    var chosen = stays.some(function (stay) { return stay.chosen; });
    var voted = stays.some(function (stay) { return stay.voterIds.indexOf(me.id) >= 0; });
    var canVote = stays.length > 0 && !chosen && !voted;
    $('#saved-stays').prop('hidden', !canVote);
    $('#saved-roles').toggleClass('primary', !canVote);
  });
}

// POST: /api/trips/1/members/2/survey/type  -> { "name": "즉흥 모험가", "line": "...", "tags": ["밖 활동"], "ai": true }
// 처음 한 번만 AI 가 짓고 서버가 저장해 둔다. again 이면 새로 짓는다.
// AI 가 쓰는 동안 몇 초 걸려서 카드 자리를 먼저 열어 둔다
var travelType = null;
function loadTravelType(again) {
  var before = travelType;
  $('#travel-type').prop('hidden', false);
  $('#type-name').text('유형 짓는 중…');
  $('#type-line, #type-tags, #type-note').text('');
  $('#btn-type-share, #btn-type-again').prop('disabled', true);
  var url = '/api/trips/' + tripId + '/members/' + me.id + '/survey/type' + (again === true ? '?again=true' : '');
  api('POST', url).done(function (type) {
    travelType = type;
    $('#type-name').text(type.name);
    $('#type-line').text(type.line);
    $('#type-tags').text(type.tags.map(function (tag) { return '#' + tag; }).join(' '));
    $('#type-note').text(type.ai ? 'AI가 내 답과 하고 싶은 것을 읽고 지었어요. 마음에 안 들면 다시 지을 수 있어요.'
        : '쉬는 편인지 노는 편인지, 계획을 얼마나 짜는지 보고 9가지 중에서 골랐어요.');
    $('#btn-type-again').prop('hidden', !type.ai);
    // 한도에 걸리면 서버가 전에 지은 이름을 그대로 준다. 누른 것이 안 먹은 줄 알지 않게 알린다
    if (again === true && before && before.name === type.name) {
      showToast('지금은 새로 짓지 못했어요. 나중에 다시 눌러 주세요.');
    }
  }).fail(function () {
    $('#type-name').text('유형을 못 지었어요');
    $('#type-note').text('조금 뒤 "다른 이름으로 다시 짓기"를 눌러 주세요.');
    $('#btn-type-again').prop('hidden', false);
  }).always(function () {
    $('#btn-type-share').prop('disabled', !travelType);
    $('#btn-type-again').prop('disabled', false);
  });
}

// 단톡방에 올리면 아직 설문 안 한 친구가 링크를 누르고 들어온다
function shareTravelType() {
  if (!travelType) return;
  var text = '나의 여행 유형은 "' + travelType.name + '"\n' + travelType.line + '\n'
      + travelType.tags.map(function (tag) { return '#' + tag; }).join(' ') + '\n\n'
      + trip.title + ' 설문 1분이면 너도 나와 → ' + location.origin + '/trips/' + tripId + '/survey';
  shareText(text, '자랑 글을 복사했어요. 단톡방에 붙여 넣어 주세요.');
}

$(function () {
  AMENITIES.forEach(function (a) { preferences[a.key] = LEVEL_DEFAULT; });

  loadTrip(tripId).done(function (res) {
    trip = res;
    me = findMe(trip);
    var ready = [loadChores()];
    if (!trip.startDate) ready.push(loadDates());
    // 하나를 못 읽어도 설문은 연다
    var settled = ready.map(function (call) { return call.then(null, function () { return $.when(); }); });
    $.when.apply($, settled).done(startSurvey);
  });

  $('.btn-back').click(function () { goToStep(step - 1); });
  $('#btn-save').click(saveSurvey);
  // 마지막 장으로 옮긴 뒤 저장한다. 저장에 실패하면 그 장의 안내와 "완료"로 다시 누를 수 있다
  $('#btn-same').click(function () {
    goToStep(QUESTIONS.length);
    saveSurvey();
  });
  $('#btn-type-share').click(shareTravelType);
  $('#btn-type-again').click(function () { loadTravelType(true); });
  $('#btn-restart').click(function () { goToStep(0); });
});
