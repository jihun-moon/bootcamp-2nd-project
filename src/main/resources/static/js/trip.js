// 방 개요: 다음 할 일, 초대 링크, 설문 진행과 참여자. 누가 들어오거나 설문을 끝내면(SSE members) 다시 그린다
var tripId = $('body').data('trip-id');
var trip = null;
var openDaysId = null;   // 날짜 칩을 펼친 사람. 다시 그려도 펼친 채로 둔다
var membersOpen = false;     // 사람 목록을 다 펼쳤는지
var membersEditing = false;  // 방장이 "수정"으로 넘기기·내보내기를 펼쳤는지
var MEMBERS_SHOWN = 5;     // 참여자에게 처음 보이는 사람 수(나는 늘 보인다)

var SAVE_DELAY_MS = 600;  // 연달아 눌러도 기다렸다 요청 하나로 저장한다
// 자주 모이는 시간. 뒤 넷은 오후에 떠나거나 금요일 퇴근하고 모이는 방. 모이는 곳과 차 태우는 곳이 같이 쓴다
var MEET_TIMES = ['07:00', '08:00', '09:00', '10:00', '13:00', '18:00', '19:00', '20:00'];
var GUEST_BAND_KEY = 'tripmate.guest-band';  // 손님 띠를 닫았는지(localStorage)

// 모이는 곳은 출발 일주일 전부터 묻는다. 처음부터 다 보이면 정할 게 많아 보여서
var MEET_ASK_DAYS = 7;

// 방에 아직 나 혼자인가(이름만 넣은 사람은 빼고)
function isAlone() {
  return appMembersOf(trip).length === 1;
}

// 출발까지 며칠. 날짜가 없거나 이미 떠났으면 Infinity(물을 때가 아니다)
function daysUntilStart() {
  var today = isoDate(new Date());
  if (!trip.startDate || today > trip.startDate) return Infinity;
  var start = new Date(trip.startDate + 'T00:00:00');
  var now = new Date(today + 'T00:00:00');
  return Math.round((start - now) / DAY_MS);
}

// 여행 단계. 개요는 지금 단계에 쓰는 상자만 보인다(style.css 의 data-phase)
// before: 떠나기 이틀 전까지 · soon: 떠나기 전날 · during: 여행 중 · after: 다녀온 뒤
function tripPhase() {
  var today = isoDate(new Date());
  if (!trip.startDate) return 'before';
  if (today > trip.endDate) return 'after';
  if (today >= trip.startDate) return 'during';
  var dayBefore = new Date(trip.startDate + 'T00:00:00');
  dayBefore.setDate(dayBefore.getDate() - 1);
  return today >= isoDate(dayBefore) ? 'soon' : 'before';
}

// 전날과 여행 중에는 차(어디서 타나)를 맨 위 상자 바로 아래로, 방 뽑기를 함께하는 사람 위로 올린다.
// 단계가 바뀔 때만 옮긴다. 그릴 때마다 옮기면 태우는 곳을 적던 칸이 커서를 잃는다
function arrangeByPhase(phase) {
  var grid = $('.ov-grid');
  if (grid.attr('data-phase') === phase) return;
  grid.attr('data-phase', phase);
  if (phase === 'soon' || phase === 'during') {
    $('#cars-card').insertAfter('#next');
    $('#draw-card').insertBefore('.ov-people');
  } else {
    $('#cars-card').insertAfter('.ov-rules');
    $('#draw-card').insertAfter('.ov-people');
  }
}

function render(res) {
  trip = res;
  var me = findMe(trip);
  arrangeByPhase(tripPhase());
  var people = appMembersOf(trip).length;
  var done = people - notSurveyed().length;

  var photo = tripPhoto(trip.destination, trip.startDate);
  var cover = $('.ov-cover img');
  if (photo && cover.attr('src') !== photo.src) cover.attr({ src: photo.src, alt: photo.alt });
  renderDday();
  $('#survey-count').text('설문 ' + done + '/' + people + '명');
  $('#survey-bar').css('width', (done / people * 100) + '%');
  renderNextAction(me);
  renderRemindButton();  // 아는 만큼 바로 그린다. 새 값이 올 때까지 비우면 단추가 깜빡인다
  followNextAction();
  loadBoards(me);
  renderMeet(me);
  renderAutoTalk(me);
  renderRename(me);
  renderGuestBand(me);
  renderRoomDraw();
  renderRules(me);
  // 참여자와 혼자·둘이 가는 방은 모이는 곳·규칙이 하나도 안 정해졌으면 상자째 숨긴다
  $('.ov-rules').prop('hidden', (!me.host || !isSurveyNeeded(trip)) && noRuleYet() && $('#meet').prop('hidden'));
  drawCars(me, carBoard);
  renderNewcomer(me);   // 펼칠 상자가 남았는지 보려고 규칙과 차를 그린 뒤에 부른다
  loadDates(me);
  loadCourse(me);
  renderMembers(me);
}

// 내가 바꾼 것을 저장한 뒤. 바뀐 칸이 앞 화면에서 이어지듯 넘어간다
function reloadSmoothly() {
  return loadRoom().done(function (res) {
    smoothly(function () { render(res); });
  });
}

// 설문 전 참여자, 아직 혼자인 방장, 혼자 가는 여행은 할 일 말고는 접어 두어 화면이 짧게 시작한다
function renderNewcomer(me) {
  var before = tripPhase() === 'before';
  var newcomer = before && (isAlone() || !me.host && !me.surveyDone && !trip.duo);
  $('.ov-grid').toggleClass('solo', trip.solo).toggleClass('no-survey', !isSurveyNeeded(trip));
  // 혼자인 방은 맨 위 큰 단추가 초대다. 떠난 뒤에는 부를 일이 드물어 이름 메뉴의 "친구 초대하기"만 남긴다
  var started = ['during', 'after'].indexOf(tripPhase()) >= 0;
  $('#btn-invite').prop('hidden', !trip.solo && (started || isAlone()));
  $('#btn-copy-invite').prop('hidden', !trip.solo && started);
  // 그 뒤로는 휴대폰에서만 접는다. 할 일은 맨 위 상자가 다 말하고, 규칙·사람은 가끔 본다
  var brief = !newcomer;
  var grid = $('.ov-grid').toggleClass('newcomer', newcomer).toggleClass('brief', brief);
  // 이튿날부터는 어느 차를 타는지도 지난 일이라 차·방 뽑기까지 접는다. 늦게 오는 날과 돌아가는 날은 차를 다시 봐서 편다
  var today = isoDate(new Date());
  var arrived = brief && today > (me.arriveOn || trip.startDate) && today < trip.endDate;
  grid.toggleClass('arrived', arrived);
  var label = trip.solo ? '친구 추가하기' : foldedLabel(newcomer, arrived);
  $('#show-all').text(label).prop('hidden', !label || grid.hasClass('show-all')).off('click').click(function () {
    smoothly(showAllBoxes);
  });
}

// 접어 둔 상자 이름 그대로 부른다. 어느 상자를 접는지는 style.css 의 .newcomer · .brief · .arrived 와 짝이다
// 예) '규칙·사람 보기'   펼칠 것이 없으면 ''
function foldedLabel(newcomer, arrived) {
  var hasCars = carBoard.cars.length > 0;
  var hasRules = !$('.ov-rules').prop('hidden');
  var names = [];
  if (newcomer && !findMe(trip).host && !trip.startDate) names.push('날짜');
  if (hasCars && (newcomer || arrived)) names.push('차');
  if (hasRules && (newcomer || hasCars)) names.push(hasCars ? '규칙' : '모이는 곳·규칙');
  if (!newcomer) names.push(names.length ? '사람' : '함께하는 사람');
  return names.length ? names.join('·') + ' 보기' : '';
}

function showAllBoxes() {
  var folded = $('#dates-card, .ov-later, .ov-rules, .ov-people').filter(':hidden');
  $('.ov-grid').addClass('show-all');
  $('#show-all').prop('hidden', true);
  showFirst(folded.filter(':visible').first());
}

// 함께하는 사람. 방장은 못 오게 된 사람을 뺄 수 있다(빠진 사람이 남아 있으면 1인 금액이 다 틀린다)
function renderMembers(me) {
  var list = $('#members').empty();
  trip.members.forEach(function (member) {
    var name = $('<div class="strong">').text(member.name);
    if (member.host) name.append($('<span class="tag">').text('방장'));
    if (member.id === trip.meId) name.append($('<span class="tag me">').text('나'));
    // 설문을 끝낸 사람에게는 표시를 달지 않는다. 다 달면 정작 남은 사람이 안 보인다
    var chip = null;
    if (member.nameOnly) chip = $('<span class="chip">').text('이름만 · 정산에만');
    else if (!member.surveyDone && isSurveyNeeded(trip)) chip = $('<span class="chip">').text('설문 전');
    var info = $('<div>').append(name, chip, memberDays(me, member));
    var row = $('<li class="row">').toggleClass('me-row', member.id === trip.meId)
      .append(avatar(member.name, member.imageUrl), info).appendTo(list);
    if (me.host && member.id !== me.id) row.append(memberActs(member));
  });
  editButton($('#edit-members'), '함께하는 사람', membersEditing && '완료')
    .prop('hidden', !me.host || trip.members.length < 2).attr('aria-expanded', String(membersEditing))
    .off('click').click(function () {
      membersEditing = !membersEditing;
      smoothly(function () { renderMembers(me); });
    });
  foldMembers(me, list);
  renderMyDays(me);
  $('#renew-invite').prop('hidden', !me.host || !membersEditing);   // 드물게 쓰는 일이라 '수정' 안에
  var canAdd = me.host && (membersEditing || trip.members.length < 2);  // 나뿐이면 '수정'이 없어 바로 보인다
  $('#add-name-only').prop('hidden', !canAdd).off('click').click(function () {
    var form = $('#name-only-form');
    var opening = isFolded(form);
    if (opening) unfold(form);
    else fold(form);
    $(this).attr('aria-expanded', String(opening));
    if (opening) $('#name-only-name').focus();
  });
  $('#name-only-form').prop('hidden', !canAdd || $('#add-name-only').attr('aria-expanded') !== 'true')
    .off('submit').on('submit', addNameOnly);
}

// 방장에게만 보이는 사람마다의 단추. 하나도 없으면 null 이라 줄에 붙지 않는다
function memberActs(member) {
  var acts = $('<span class="member-acts">');
  // 손님·이름만 넣은 사람은 방장이 될 수 없다(서버도 막는다)
  if (membersEditing && !member.guest && !member.nameOnly) {
    acts.append($('<button type="button" class="link small">').text('방장 넘기기')
      .attr('aria-label', member.name + ' 님에게 방장 넘기기').click(function () { handOverHost(member); }));
  }
  var original = sameGuest(member);
  if (original) {
    acts.append($('<button type="button" class="link small">').text(original.name + ' 님 자리로 합치기')
      .click(function () { mergeMember(member, original); }));
  }
  if (membersEditing) {
    acts.append($('<button type="button" class="link small">').text('내보내기')
      .attr('aria-label', member.name + ' 님 내보내기').click(function () { removeMember(member); }));
  }
  return acts.children().length ? acts : null;
}

// 사람이 많으면 다섯 명만 보이고 나머지는 "+3 더 보기"로. 방장이 "수정"을 누르면 다 보인다
function foldMembers(me, list) {
  var rows = list.children('li');
  var hidden = rows.slice(MEMBERS_SHOWN).not('.me-row').not(':has(.member-acts)');  // 합치기 단추가 있는 줄은 늘 보인다
  if (membersEditing || membersOpen || hidden.length < 2) return;
  hidden.addClass('folded');
  var more = $('<button type="button" class="row people-more">').attr('aria-label', hidden.length + '명 더 보기')
    .append($('<span class="avatar">').text('+' + hidden.length), $('<span class="strong">').text('더 보기'))
    .click(function () {
      membersOpen = true;
      rows.removeClass('folded');
      $(this).closest('li').remove();
    });
  list.append($('<li>').append(more));
}

// 다른 브라우저(카톡 안 → 크롬)로 다시 들어오면 "민재(2)" 같은 새 손님 자리가 생긴다. 원래 자리가 손님일 때만 짝을 찾는다
function sameGuest(member) {
  var match = /^(.+)\(\d+\)$/.exec(member.name);
  if (!match || member.host || member.nameOnly) return null;
  return trip.members.find(function (m) {
    return m.name === match[1] && (m.guest || m.nameOnly) && m.id !== member.id;
  }) || null;
}

// 내 오는 날·가는 날은 사람 목록 아래 단추에서 고친다. 내 줄에만 단추가 달리면 사람마다 줄 높이가 어긋난다
function renderMyDays(me) {
  var canPick = tripDays(trip).length > 0;
  $('#my-days').prop('hidden', !canPick);
  if (canPick) bindDays($('#my-days'), $('#my-days-panel'), me);
  else $('#my-days-panel').prop('hidden', true);
}

// 줄에는 정한 날만 글로 보인다. 앱을 안 여는 이름만 넣은 사람은 방장이 그 줄에서 고친다
// (서버는 방장이 누구 것이든 고치게 두지만, 모든 줄에 붙이면 방장 화면이 어지럽다).
// 정한 날 밖에 쓴 밥·술·기름값은 정산이 저절로 안 나눈다(숙소는 그대로 같이)
function memberDays(me, member) {
  var text = daysText(member);
  var canEdit = tripDays(trip).length && me.host && member.nameOnly;
  if (!canEdit) return text ? $('<span class="muted small member-days">').text(text) : null;
  var toggle = $('<button type="button" class="link small muted">').text(text || '오는 날·가는 날');
  var panel = $('<div class="stack tight days-panel">');
  bindDays(toggle, panel, member);
  return $('<div class="member-days">').append(toggle, panel);
}

// 단추를 누르면 날짜 칩이 펴진다
function bindDays(toggle, panel, member) {
  var days = tripDays(trip);
  var arrive = member.arriveOn || days[0];
  var leave = member.leaveOn || days[days.length - 1];
  panel.empty().prop('hidden', openDaysId !== member.id).append($('<p class="muted small">').text('오는 날'),
    dayChips(days, arrive, function (day) { saveDays(member, day, day > leave ? day : leave, days); }),
    $('<p class="muted small">').text('가는 날'),
    dayChips(days, leave, function (day) { saveDays(member, day < arrive ? day : arrive, day, days); }));
  toggle.attr('aria-expanded', String(openDaysId === member.id)).off('click').click(function () {
    openDaysId = openDaysId === member.id ? null : member.id;
    if (openDaysId === member.id) unfold(panel);
    else fold(panel);
    toggle.attr('aria-expanded', String(openDaysId === member.id));
  });
}

function daysText(member) {
  if (!member.arriveOn && !member.leaveOn) return null;
  var parts = [];
  if (member.arriveOn) parts.push(dayLabel(member.arriveOn) + ' 와요');
  if (member.leaveOn) parts.push(dayLabel(member.leaveOn) + '까지 있어요');
  return parts.join(' · ');
}

// 날마다 칩 하나. 누르면 바로 저장한다(저장 단추를 따로 두지 않는다)
function dayChips(days, chosen, onPick) {
  var row = $('<div class="toggles" role="group">');
  days.forEach(function (day) {
    $('<button type="button" class="toggle">').text(dayLabel(day)).attr('aria-pressed', day === chosen)
      .click(function () { if (day !== chosen) onPick(day); }).appendTo(row);
  });
  return row;
}

// "정했어요. 없는 날 쓴 밥·술값은 빼고 나눠요."처럼 돈이 어떻게 바뀌는지 붙인다. 나간 사람이 있으면 앞서 적은 돈은 안 바뀐다
function withMoneyNote(done, note) {
  return done + ' ' + (boards && boards.settle.sharersKept ? LEFT_KEEPS : note);
}

// PUT: /api/trips/1/members/2/days  { "arriveOn": "2027-01-16", "leaveOn": null }
// 첫날 오고 끝날 가는 것은 "처음부터 끝까지"라 null 로 보낸다(날짜가 바뀌어도 그대로 맞게)
function saveDays(member, arrive, leave, days) {
  var body = {
    arriveOn: arrive === days[0] ? null : arrive,
    leaveOn: leave === days[days.length - 1] ? null : leave
  };
  api('PUT', '/api/trips/' + tripId + '/members/' + member.id + '/days', body).done(function (res) {
    var whole = !body.arriveOn && !body.leaveOn;
    showToast(whole ? '처음부터 끝까지 함께로 바꿨어요.'
      : withMoneyNote('정했어요.', '없는 날 쓴 밥·술값은 빼고 나눠요.'));
    render(res);
  });
}

// POST: /api/trips/1/members  { "name": "할머니" }   방장만. 링크를 안 누를 사람도 1인 금액에 넣는다
function addNameOnly(e) {
  e.preventDefault();
  var name = $('#name-only-name').val().trim();
  if (!name) return;
  api('POST', '/api/trips/' + tripId + '/members', { name: name }).done(function (res) {
    $('#name-only-name').val('');
    membersEditing = true;   // 이어서 더 넣을 수 있게 칸을 펴 둔다
    showToast(name + ' 님을 추가했어요. 1인 금액을 다시 나눴어요.');
    render(res);
  }).fail(function (xhr) {
    if (xhr.status === 400) showToast('이름을 1~20자로 적어 주세요.');
    if (xhr.status === 429) showToast(NAME_ONLY_FULL);
  });
}

// POST: /api/trips/1/members/9/merge  { "intoId": 2 }   방장만. 새 자리는 빠지고 그 브라우저가 원래 자리로 들어간다
function mergeMember(copy, original) {
  var ask = copy.name + ' 님이 ' + original.name + ' 님과 같은 사람인가요? 합치면 ' + copy.name
    + ' 자리는 빠지고, 그 휴대폰은 ' + original.name + ' 님 설문·표·챙길 것을 그대로 이어 써요.'
    + ' 적어 둔 내 짐과 받은 콕도 넘어가요.';
  askConfirm(ask, '합치기').done(function () {
    api('POST', '/api/trips/' + tripId + '/members/' + copy.id + '/merge', { intoId: original.id })
      .done(function (res) {
        showToast(original.name + ' 님 자리로 합쳤어요.');
        render(res);
      })
      .fail(function (xhr) { if (xhr.status === 409) showToast('이 두 자리는 합칠 수 없어요.'); });
  });
}

// 설문을 아직 안 낸 사람. 이름만 넣은 사람(할머니·아이)은 앱을 안 열어서 뺀다
function notSurveyed() {
  return isSurveyNeeded(trip) ? appMembersOf(trip).filter(function (m) { return !m.surveyDone; }) : [];
}

// "지금 할 일" 상자가 화면 위로 지나가면 그 단추를 붙어 있는 탭 줄에 띄운다. 아래를 읽다가 다시 올라가지 않게
var nextWatcher = null;

function followNextAction() {
  var action = $('#next-actions a.btn.primary').first();
  if (nextWatcher) nextWatcher.disconnect();
  $('#tabs-next').prop('hidden', true);
  if (!action.length) return;   // 초대·콕 찌르기처럼 옮겨 갈 화면이 없는 일은 띄우지 않는다
  $('#tabs-next').attr('href', action.attr('href')).text(action.text());
  nextWatcher = new IntersectionObserver(function (entries) {
    var passed = !entries[0].isIntersecting && entries[0].boundingClientRect.top < 0;
    $('#tabs-next').prop('hidden', !passed);
  });
  nextWatcher.observe(document.getElementById('next'));
}

// 내 상태에 따라 할 일 하나를 크게 보여 준다: 혼자면 초대 → 내 설문 → (방장) 안 한 사람 부르기 → 남은 일
function renderNextAction(me) {
  var actions = $('#next-actions').empty();
  var phase = tripPhase();
  renderMyRole(me, phase);
  if (phase === 'after') {
    renderAfterTrip(me, actions);
  } else if (phase === 'during' && (trip.solo || !isAlone())) {
    renderTripDay(me, actions);
  } else if (isAlone() && !trip.solo) {
    renderFirstVisit(phase, actions);
  } else if (trip.solo) {
    renderWhatsLeft(actions);
  } else if (!me.surveyDone && !trip.duo) {
    $('#next-title').text('내 설문부터 해요 (1분)');
    var asks = isDayTrip(trip) ? '어떻게 갈지, 총무를 맡을지만' : '어떻게 갈지, 총무를 맡을지, 어떤 숙소가 좋은지만';
    var dates = trip.startDate ? '' : ' 되는 날도 그 안에서 눌러요.';
    $('#next-text').text(asks + ' 물어요. 눌러서 고르면 끝이에요.' + dates);
    actions.append(actionLink('설문하기', '/trips/' + tripId + '/survey', true));
  } else if (phase === 'soon') {
    renderDayBefore(me, actions);
  } else if (isVoteFirst(me)) {
    renderMyVote(actions);
  } else {
    renderAfterMySurvey(me, actions);
  }
  // 둘만 들어와 있는 방의 방장. 셋째가 들어오면 사라진다
  var onlyTwo = trip.members.length === 2 && ['before', 'soon'].indexOf(phase) >= 0;
  if (me.host && onlyTwo && !trip.duo) actions.append(duoLink('둘이 가는 여행이에요', true));
}

// 방을 막 만든 방장. 무엇부터 할지와 그다음 순서를 이 상자 하나에서 안다
function renderFirstVisit(phase, actions) {
  $('#next-title').text('방을 만들었어요. 이제 친구를 불러요');
  $('#next-text').text(trip.duo ? '링크를 보내면 바로 들어와요. 날짜랑 숙소만 같이 정하고, 쓴 돈은 반씩 나누면 돼요.'
    : '초대 링크를 단톡방에 보내면 친구들이 들어와서 설문까지 해요. 나는 아래 순서대로만 하면 돼요.');
  actions.append($('<button type="button" class="btn primary">').text('친구 초대하기')
    .click(function () { sendInvite(trip); }));
  // 오늘 만든 방에서 바로 떠나는 사람은 쓴 돈부터
  if (phase === 'during') actions.append(actionLink('쓴 돈 적기', '/trips/' + tripId + '/receipt#settle-form'));
  if (trip.duo) {
    actions.append(duoLink('셋 이상 가요', false));
    return;
  }
  actions.append(duoLink('둘이 가는 여행이에요', true),
    $('<button type="button" class="link small">').text('혼자 가는 여행이에요').click(goSolo));
}

function duoLink(text, on) {
  return $('<button type="button" class="link small">').text(text).click(function () { saveDuo(on); });
}

// PUT: /api/trips/1/duo  { "on": true }   설문·역할·돈 규칙·회비가 사라진다. 셋째가 들어오면 저절로 돌아온다
function saveDuo(on) {
  api('PUT', '/api/trips/' + tripId + '/duo', { on: on }).done(function () {
    showToast(on ? '둘이 쓰기 쉽게 줄였어요. "이름·지역 수정"에서 되돌릴 수 있어요.' : '설문과 역할을 다시 켰어요.',
      function () { saveDuo(!on); });
    reloadSmoothly();
  });
}

// PUT: /api/trips/1/solo  { "on": true }   설문·역할·투표가 사라지고 날짜·숙소·쓴 돈만 남는다.
// 나중에 친구를 초대하면 저절로 여럿이 쓰는 방이 된다
function goSolo() {
  api('PUT', '/api/trips/' + tripId + '/solo', { on: true }).done(function () {
    showToast('혼자 쓰기 쉽게 줄였어요. 친구를 초대하면 원래대로 돌아와요.');
    reloadSmoothly();
  });
}

// 맡은 사람은 무엇을 하는 역할인지 상자 맨 위에서 한 줄로 안다
var ROLE_LINES = {
  MONEY: '나는 총무예요. 영수증만 찍어 두면 누가 얼마 보낼지는 저절로 나와요.',
  DRIVING: '나는 운전을 맡았어요. 태우는 시간·장소를 정하고, 기름값·렌트비는 차를 돌려준 뒤에 적어요.'
};
function renderMyRole(me, phase) {
  var role = boards && myRole(me);
  var line = role && (ROLE_LINES[role.chore] || '내 역할은 ' + role.title + '이에요.');
  $('#my-role').text(line || '').prop('hidden', !line || !isSurveyNeeded(trip) || phase === 'after');
}

function myRole(me) {
  var mine = boards.roles.assignments.find(function (assignment) { return assignment.memberId === me.id; });
  return mine && boards.roles.roles.find(function (role) { return role.id === mine.roleId; });
}

// 돈을 챙기는 사람. 총무를 아직 안 정했으면 방장이 한다
function isTreasurer(me) {
  var role = myRole(me);
  if (role && role.chore === 'MONEY') return true;
  var money = boards.roles.roles.find(function (each) { return each.chore === 'MONEY'; });
  var taken = money && boards.roles.assignments.some(function (assignment) { return assignment.roleId === money.id; });
  return me.host && !taken;
}

// 방 전체에 남은 일보다 내가 안 한 투표가 먼저다. 설문 안 한 친구가 남은 방장은 콕 찌르기가 먼저
var voteWaiting = false; // 올라온 숙소에 내 표가 아직 없는지(loadBoards 가 채운다)

function isVoteFirst(me) {
  var friendsLeft = appMembersOf(trip).some(function (member) { return !member.surveyDone; });
  return voteWaiting && tripPhase() === 'before' && !(me.host && friendsLeft);
}

function renderMyVote(actions) {
  $('#next-title').text('숙소만 한 표 눌러 주세요');
  $('#next-text').text('올라온 숙소 중에 마음에 드는 곳을 누르면 끝이에요.');
  actions.append(actionLink('숙소 투표하기', '/trips/' + tripId + '/stays', true));
}

function isMyVoteWaiting(stays) {
  var chosen = stays.some(function (stay) { return stay.chosen; });
  var voted = stays.some(function (stay) { return stay.voterIds.indexOf(trip.meId) >= 0; });
  return stays.length > 0 && !chosen && !voted;
}

var DAY_BEFORE_TALK_HOUR = 19;  // TripReminder.evening 과 같은 시각
// 떠나기 전날은 모이는 곳과 챙길 것만. 방장은 한 번 눌러 모두에게 보낸다(둘이면 알릴 것 없이 짐만)
function renderDayBefore(me, actions) {
  var meet = myMeet(me);
  var when = meetText(meet);
  // 차가 있는데 따로 가는 사람(meet 이 null)은 모일 곳이 없는 것이 맞다
  var lead = trip.duo || !meet ? '' : '모일 시간·장소가 아직 없어요.';
  if (when) lead = when + (meet.place ? '에서' : '에') + ' 만나요.';
  $('#next-title').text(joinsLater(me) ? '친구들은 내일 먼저 떠나요' : '내일 출발이에요');
  if (joinsLater(me)) lead = '나는 ' + dayLabel(me.arriveOn) + '에 가요.';
  $('#next-text').text((lead + ' 챙길 것을 한 번 더 봐 주세요.').trim());
  // 카톡 자동 보내기를 켠 방은 저녁에 저절로 간다. 지금 손으로 보내면 저녁 것은 안 가서 두 번 받는 사람은 없다
  var auto = me.host && trip.autoTalk && talkState() === 'on' && new Date().getHours() < DAY_BEFORE_TALK_HOUR;
  if (auto) $('#next-text').append(document.createTextNode(' 저녁 7시에 모두에게 카톡이 가요.'));
  // 어디서 만날지도 없이 알리면 친구들이 되묻는다. 정하는 것부터
  var canTell = me.host && !trip.duo;
  var noPlace = canTell && !when && !carBoard.cars.some(hasPickup);
  var tellFirst = canTell && !auto && !noPlace;
  if (noPlace) actions.append($('<button type="button" class="btn primary">').text('모이는 곳 정하기').click(openMeetForm));
  if (canTell) {
    actions.append($('<button type="button" class="btn">').toggleClass('primary', tellFirst)
      .text('친구들에게 알리기').click(sendDayBefore));
  }
  actions.append(actionLink('내 짐 챙기기', '/trips/' + tripId + '/shopping#packing', !tellFirst && !noPlace));
}

// 출발하는 날부터 끝나는 날까지의 맨 위 상자. 첫날은 만나는 곳, 마지막 날은 정산이 먼저다
function renderTripDay(me, actions) {
  var today = isoDate(new Date());
  var title = '여행 중이에요';
  var text = trip.solo ? '쓴 돈은 그때그때 적어 두세요. 모두 얼마 썼는지 바로 나와요.'
    : '먼저 낸 돈은 그때그때 적어 두세요. 다녀오면 누가 누구에게 얼마인지 바로 나와요.';
  if (me.arriveOn && today <= me.arriveOn && joinsLater(me)) {
    title = today === me.arriveOn ? '오늘 합류하는 날이에요' : '친구들이 먼저 떠났어요';
    text = today === me.arriveOn ? '조심히 오세요.' : '나는 ' + dayLabel(me.arriveOn) + '에 가요.';
    text += ' 오기 전에 쓴 밥·술값은 내 몫에서 빠져요.';
  } else if (today === trip.startDate) {
    var meet = myMeet(me);
    var when = meetText(meet);
    title = '오늘 출발이에요';
    text = (when ? when + (meet.place ? '에서' : '에') + ' 만나요. ' : '')
      + '가는 길에 먼저 낸 돈은 그때그때 적어 두세요.';
  } else if (today === trip.endDate) {
    title = '마지막 날이에요';
    text = '쓴 돈을 빠짐없이 적었는지 보고, 정산에서 내가 보낼 돈을 확인해요.';
    if (trip.solo) text = '쓴 돈을 빠짐없이 적었는지만 보면 돼요.';
  }
  $('#next-title').text(title);
  $('#next-text').text(text);
  var myCar = carBoard.cars.find(function (car) { return car.driverId === me.id && car.riderIds.length > 0; });
  var driving = myCar && today === trip.startDate;
  if (driving) actions.append(driverNews(myCar));
  actions.append(actionLink('쓴 돈 적기', '/trips/' + tripId + '/receipt#settle-form', !driving));
}

function joinsLater(me) {
  return !!me.arriveOn && me.arriveOn > trip.startDate;
}

// 내가 만날 시간·장소. 차가 있으면 내가 타는 차, 차가 없는 모임이면 방 전체가 모이는 곳.
// 차가 있는데 따로 가는 사람은 만나는 곳이 없다(카톡 자동 보내기 ReminderService.meetOf 와 같은 규칙)
function myMeet(me) {
  if (!carBoard.cars.length) return trip.meet;
  var car = carBoard.cars.find(function (c) {
    return c.driverId === me.id || c.riderIds.indexOf(me.id) >= 0;
  });
  return car ? { time: car.meetTime, place: car.meetPlace } : null;
}

function hasPickup(car) {
  return !!(car.meetTime || car.meetPlace);
}

// 차마다 만나는 곳이 달라서 탄 차에 맞춰 따로 보낸다. 나중에 합류하는 사람은 뺀다
// "[겨울 펜션] 내일 출발해요 / 민지 차 · 오전 8시 · 수원역 / 챙길 것: 스피커(지우), 상비약(민지)"
function sendDayBefore() {
  var title = '[' + trip.title + '] 내일 출발해요';
  var bring = bringList ? '\n챙길 것: ' + bringList : '';
  var waiting = appMembersOf(trip).filter(function (m) { return m.id !== trip.meId && !joinsLater(m); })
    .map(function (m) { return m.id; });
  var places = carBoard.cars.filter(hasPickup).map(function (car) {
    return { ids: car.riderIds.concat(car.driverId),
      line: car.driverName + ' 차 · ' + meetText({ time: car.meetTime, place: car.meetPlace }) };
  });
  var when = carBoard.cars.length ? null : meetText(trip.meet);
  places.push({ ids: waiting, line: when ? '모이는 곳: ' + when : '' });

  var groups = [];
  places.forEach(function (stop) {
    var ids = stop.ids.filter(function (id) { return waiting.indexOf(id) >= 0; });
    waiting = waiting.filter(function (id) { return ids.indexOf(id) < 0; });
    if (ids.length) groups.push({ ids: ids, kind: 'TRIP_SOON', text: [title, stop.line].join('\n') + bring });
  });
  var allLines = places.map(function (stop) { return stop.line; }).filter(Boolean).join('\n');
  sendNudges(tripId, groups, [title, allLines].join('\n') + bring + '\n' + location.origin + '/trips/' + tripId);
}

// 정한 숙소와 지도. 떠나기 전날부터 끝까지 맨 위 상자에 둔다. 가는 길에 숙소 탭을 찾지 않게
function renderNextStay(stays) {
  var stay = stays.find(function (s) { return s.chosen; });
  var closeToTrip = ['soon', 'during'].indexOf(tripPhase()) >= 0;
  var line = $('#next-stay').empty().prop('hidden', !stay || !closeToTrip);
  $('#next-memo').prop('hidden', !stay || !stay.memo || !closeToTrip).text(stay && stay.memo || '');
  if (!stay) return;
  line.append($('<span>').append('숙소 ', placeLink(stay.title)));
  if (tripPhase() !== 'during') return;
  line.append($('<a class="link small">').text('근처 식당').attr('href', '/trips/' + tripId + '/stays#nearby'));
}

// 내 설문은 끝났을 때. 방장은 안 한 사람부터 부르고, 나머지는 내가 할 일부터
function renderAfterMySurvey(me, actions) {
  var notYet = notSurveyed();
  if (!me.host || !notYet.length) {
    renderWhatsLeft(actions);
    return;
  }
  $('#next-title').text(notYet.length + '명이 아직 설문 전이에요');
  var names = shortNames(notYet.map(function (m) { return m.name; }));
  $('#next-text').text(names + ' 님을 콕 찌르면 그 친구 방 화면에 바로 떠요.');
  actions.append($('<button type="button" class="btn primary remind">').text('콕 찌르기').click(sendReminder));
}

// 남은 일 가운데 맨 앞의 것을 크게. 아래 목록과 같은 차례, 같은 말이다
function renderWhatsLeft(actions) {
  if (!boards) return;
  var next = steps.find(function (step) { return !step.done && !step.later; });
  if (next) showStep(next, actions);
  else renderNothingLeft(actions);
}

// 맨 위 상자에 할 일 하나를 크게. 회비 "냈어요"처럼 그 자리에서 끝나는 일(press)은 누르면 바로 된다
function showStep(step, actions) {
  $('#next-title').text(step.headline);
  $('#next-text').text(step.why);
  if (step.press) {
    $('<button type="button" class="btn primary pay-dues">').text(step.button).click(step.press).appendTo(actions);
  } else {
    actions.append(stepLink($('<a class="btn primary">').text(step.button), step));
  }
}

// 내가 할 일은 다 했다. 숙소 후보가 하나도 없으면 숙소를 부탁하고, 날짜가 정해졌으면 짐을 챙긴다
function renderNothingLeft(actions) {
  var waiting = notSurveyed().length;
  var ready = trip.startDate && steps.every(function (step) { return step.done; });
  var title = ready ? '준비 끝! 이제 가기만 하면 돼요' : '지금 급한 일은 없어요';
  var text = '';
  if (waiting) {
    title = '설문 고마워요!';
    text = '역할은 답한 사람끼리 먼저 나눠요. 남은 ' + waiting + '명이 답하면 저절로 다시 맞춰요. ';
  }
  $('#next-title').text(title);
  if (!boards.stays.length && !isDayTrip(trip)) {
    $('#next-text').text(text + '마음에 드는 숙소가 있으면 지금 추가해도 돼요.');
    actions.append(actionLink('숙소 추가', '/trips/' + tripId + '/stays', true));
  } else if (trip.startDate) {
    $('#next-text').text(text + '떠나기 전에 내 짐만 한 번 챙겨요.');
    actions.append(actionLink('내 짐 챙기기', '/trips/' + tripId + '/shopping#packing', true));
  } else {
    $('#next-text').text(text + '날짜가 정해지면 여기에 다음 할 일이 떠요.');
  }
}

// 다녀온 뒤에는 돈이 먼저고, 내 돈이 다 끝나면 다음 여행이다. 둘을 나란히 채우면 무엇부터인지 모른다
function renderAfterTrip(me, actions) {
  if (!boards) return;
  var money = moneyStep(me);
  if (money) {
    showStep(money, actions);
    // 교통비를 안 받겠다는 운전자, 돈을 아예 안 적는 방도 있다. 막다른 길이 되지 않게 옆에 하나 더 둔다
    if (money.skip) actions.append(actionLink('정산 보기', '/trips/' + tripId + '/receipt'));
    else if (trip.nextTripId || !boards.settle.lines.length) actions.append(nextTripButton(trip, 'btn'));
    return;
  }
  var round = nextRound(trip.title);
  var title = '다녀왔어요? 이 멤버로 ' + round;
  var text = '사람·방 규칙은 그대로 새 방을 열어요. 초대 링크를 다시 돌릴 필요 없이 날짜만 맞추면 돼요.';
  if (trip.solo) {
    title = '다녀왔어요? 다음 여행도 가요';
    text = '이름과 지역을 이어받은 새 방이에요. 날짜만 정하면 돼요.';
  }
  if (trip.nextTripId) {
    title = round + ' 방이 열렸어요';
    text = '같은 사람, 같은 규칙으로 들어가 있어요. 되는 날만 다시 누르면 돼요.';
  }
  $('#next-title').text(title);
  $('#next-text').text(text);
  actions.append(nextTripButton(trip, 'btn primary'));
}

// 다녀온 뒤 맨 위에 크게 띄울 돈 이야기 하나. 끝났으면 null
// 예) { headline: '재현에게 30,000원 보내기', why: '보내고 나서 …', button: '정산 보기', href: '/receipt' }
function moneyStep(me) {
  var settle = boards.settle;
  if (!settle.lines.length) {
    var why = '먼저 낸 돈을 적으면 누가 누구에게 얼마 보낼지 바로 나와요.';
    if (settle.dues) why = '회비로 낸 돈까지 적으면 얼마씩 돌려받는지 바로 나와요.';
    if (trip.solo) why = '적어 두면 이번 여행에 모두 얼마 썼는지 보여요.';
    return { headline: '쓴 돈부터 적어요', why: why, button: '쓴 돈 적기', href: '/receipt#settle-form' };
  }
  if (!settle.transfers.length) return null;

  var drove = carBoard.cars.some(function (car) { return car.driverId === me.id; });
  if (drove && !wroteKind(me.id, ['FUEL', 'RENT'])) {
    return { headline: '운전하느라 고생했어요', why: '기름값·톨비·렌트비를 적으면 같이 탄 사람끼리 나눠요.',
      button: '교통비 적기', href: '/receipt?kind=RENT#settle-form', skip: true };
  }
  var step = { button: '정산 보기', href: '/receipt' };
  var sends = myTransfers('fromId');
  var receives = myTransfers('toId');
  if (sends.length) {
    step.headline = moneyText(sends, 'toName', '에게 ') + ' 보내기';
    step.why = '보내고 나서 정산 화면에서 "보냈어요"를 눌러 주세요.';
  } else if (receives.length) {
    step.headline = '받을 돈이 남았어요';
    step.why = moneyText(receives, 'fromName', '에게서 ') + '. 들어오면 정산 화면에서 "받았어요"를 눌러 주세요.';
  } else if (me.host || isTreasurer(me)) {
    step.headline = '친구끼리 보낼 돈이 ' + settle.transfers.length + '건 남았어요';
    step.why = '내 돈은 다 끝났어요. 남은 친구에게 알려 주거나 대신 표시해 주세요.';
  } else {
    return null;
  }
  return step;
}

// 개요가 읽은 다른 탭의 값. 다 오기 전에는 null
// { roles: { roles, assignments }, stays: [...], items: [...], settle: { dues, lines, transfers } }
var boards = null;
var steps = [];          // 내가 할 일(mySteps). 맨 위 큰 단추와 아래 목록이 같이 쓴다
var lastDone = null;     // 지난번에 끝나 있던 줄 이름. 새로 끝난 줄만 튀게 한다

// GET: /api/trips/1/roles · /api/trips/1/stays · /api/trips/1/shopping · /api/trips/1/settlement
// 정산 응답에 회비도 들어 있어 회비 카드도 여기서 그린다(따로 한 번 더 읽지 않게)
function loadBoards(me) {
  var base = '/api/trips/' + tripId;
  var calls = ['/roles', '/stays', '/shopping', '/settlement'].map(function (path) { return api('GET', base + path); });
  // $.when 은 ajax 마다 [값, 상태, xhr] 를 넘겨서 [0] 으로 값을 꺼낸다
  $.when.apply($, calls).done(function (rolesRes, staysRes, shopRes, settleRes) {
    boards = { roles: rolesRes[0], stays: staysRes[0].stays, settle: settleRes[0],
      items: shopRes[0].items.concat(shopRes[0].extras) };
    // 둘이면 방장은 투표 없이 바로 정하고, 상대의 한 표만 있으면 된다
    voteWaiting = !trip.solo && !(trip.duo && me.host) && isMyVoteWaiting(boards.stays);
    bringList = boards.items.filter(function (line) { return line.bring && line.buyerId; })
      .map(function (line) { return line.label + '(' + line.buyerName + ')'; }).join(', ');
    drawBoards(me);
  });
}

// 다른 탭에서 읽은 값으로 그리는 것 모두. 회비 "냈어요"처럼 이 화면에서 바뀐 값도 여기로 다시 그린다
function drawBoards(me) {
  renderMySteps(me);
  renderNextAction(me);
  followNextAction();
  remindPeople = remindList(boards.stays, boards.items, boards.settle);
  renderRemindButton();   // 회비 상자보다 먼저. 위에 콕 찌르기가 있으면 상자에는 또 안 단다
  drawDues(me, boards.settle.dues);
  renderNextStay(boards.stays);
}

// 내가 할 일 목록. 끝난 줄은 흐리게 남겨 어디까지 했는지 보이고, 끝난 것이 셋을 넘으면 한 줄로 접는다
function renderMySteps(me) {
  steps = mySteps(me);
  var list = $('#my-steps').empty().prop('hidden', !steps.length);
  steps.forEach(function (step) {
    var row = stepLink($('<a class="progress-row">'), step).toggleClass('done', step.done).append(
      $('<span class="progress-mark" aria-hidden="true">').text(step.done ? '✓' : ''),
      $('<span class="strong">').text(step.title), $('<span class="muted small">').text(step.text));
    list.append($('<li>').append(row));
    if (step.done && lastDone && lastDone.indexOf(step.title) < 0) delight(row.find('.progress-mark'));
  });
  lastDone = steps.filter(function (step) { return step.done; }).map(function (step) { return step.title; });
  if (!stepsOpen && lastDone.length > DONE_SHOWN) foldDoneSteps(list);
}

var DONE_SHOWN = 2;
var stepsOpen = false;   // 끝난 줄을 펼쳤나. 실시간으로 다시 그려도 펼친 채로
function foldDoneSteps(list) {
  var rows = list.children(':has(.done)').prop('hidden', true);
  var open = $('<button type="button" class="link small" aria-expanded="false">')
    .text('✓ ' + lastDone.join('·') + ' 끝냈어요').click(function () {
      stepsOpen = true;
      rows.prop('hidden', false).addClass('shown-now');
      $(this).closest('li').remove();
    });
  list.prepend($('<li class="progress-fold">').append(open));
}

// 그 일을 하는 곳으로. 이 화면 안이면 접힌 상자를 펴고 내려간다. 초대는 카톡 창이 바로 뜬다
function stepLink(link, step) {
  if (step.invite) {
    return link.attr({ href: '#btn-invite' }).click(function (e) {
      e.preventDefault();
      sendInvite(trip);
    });
  }
  var here = step.href.charAt(0) === '#';
  link.attr('href', here ? step.href : '/trips/' + tripId + step.href);
  return here ? link.click(showAllBoxes) : link;
}

// 사람마다 다른 할 일. title 은 줄 이름, headline·why·button 은 맨 위에 크게 뜰 때의 말,
// later 는 안 해도 여행이 굴러가서 크게 띄우지 않는 줄
function mySteps(me) {
  var phase = tripPhase();
  if (phase === 'after') return moneySteps(me);
  if (phase === 'during') return oldShoppingSteps(me).concat(moneySteps(me));
  // 설문 전 참여자는 맨 위 "설문하기" 하나면 된다. 되는 날도 그 안에서 누른다
  if (!me.host && !me.surveyDone && isSurveyNeeded(trip)) return [];
  return friendSteps(me).concat(dateSteps(me), staySteps(me), jobSteps(me), oldShoppingSteps(me), moneySteps(me));
}

function friendSteps(me) {
  if (trip.solo) return [];
  var list = [];
  if (me.host) list.push({ title: '초대', text: isAlone() ? '친구 초대하기' : '친구가 들어왔어요',
    done: !isAlone(), invite: true });
  if (trip.duo) return list;
  list.push({ title: '설문', text: me.surveyDone ? '답했어요' : '나도 1분 답하기', done: me.surveyDone, href: '/survey' });
  return list;
}

function dateSteps(me) {
  var picked = !!trip.startDate;
  if (picked && !me.host) return [];
  var step = { title: '날짜', text: picked ? formatPeriod(trip.startDate, trip.endDate) : '되는 날 누르기',
    done: picked, href: picked ? '#btn-rename' : '#dates-card' };
  if (picked) return [step];
  step.headline = '되는 날을 눌러 주세요';
  step.why = '친구마다 되는 날을 누르면 다 같이 되는 날짜를 골라 드려요.';
  step.button = '되는 날 누르기';
  if (!me.host) {
    step.done = !!myDates && myDates.size > 0;
    if (step.done) step.text = '되는 날 골랐어요';
    return [step];
  }
  step.text = trip.solo ? '언제 갈지 정하기' : '겹치는 날 보고 정하기';
  step.headline = '언제 갈지 정해요';
  if (trip.solo) step.why = '갈 날을 누르면 날짜 후보가 떠요. "이 날짜로 정하기"를 누르면 끝이에요.';
  step.button = '날짜 정하기';
  return [step];
}

function staySteps(me) {
  if (isDayTrip(trip) && !boards.stays.length) return [];
  var chosen = boards.stays.find(function (stay) { return stay.chosen; });
  var step = { title: '숙소', href: '/stays', done: !!chosen, text: chosen ? chosen.title : '' };
  if (chosen) return [step];
  if (!boards.stays.length) {
    step.text = '숙소 추가';
    step.headline = '묵을 곳을 골라요';
    step.why = '마음에 드는 숙소 링크를 붙여 넣으면 1인당 얼마인지 나와요. 추천도 받을 수 있어요.';
    step.button = '숙소 고르기';
    step.later = !me.host;
    return [step];
  }
  step.done = !voteWaiting && !me.host;
  step.text = voteWaiting ? '마음에 드는 곳에 한 표' : '표 보고 정하기';
  if (trip.duo && me.host) step.text = '한 곳 정하기';
  if (step.done) step.text = '한 표 눌렀어요';
  step.headline = '숙소를 정해요';
  step.why = !isSurveyNeeded(trip) ? '추가한 숙소 가운데 한 곳을 정하면 돼요.' : '표가 모였으면 한 곳을 정해 주세요. 모두의 화면에 떠요.';
  step.button = '숙소 정하기';
  return [step];
}

// 맡은 일마다: 운전은 태우는 곳, 방장은 규칙과 모이는 곳, 총무는 회비
function jobSteps(me) {
  if (isAlone()) return [];
  var list = [];
  var car = carBoard.cars.find(function (each) { return each.driverId === me.id; });
  if (car) {
    // 날짜도 없는데 어디서 태울지부터 정할 수는 없다
    list.push({ title: '태우는 곳', done: hasPickup(car), later: !trip.startDate, href: '#cars-card',
      text: meetText({ time: car.meetTime, place: car.meetPlace }) || '시간·장소 정하기',
      headline: '어디서 태울지 정해요', why: '시간과 장소를 적으면 내 차에 탈 친구들 화면에 바로 떠요.', button: '태우는 곳 정하기' });
  }
  if (me.host && !trip.duo) {
    list.push({ title: '규칙', done: !noRuleYet(), href: '#rules', text: noRuleYet() ? '돈 규칙 셋 정하기' : '정했어요',
      headline: '돈 규칙만 정해 둬요', why: '기름값·예약금·술값을 어떻게 나눌지예요. 많이들 하는 대로 한 번에 정할 수 있어요.',
      button: '규칙 정하기' });
    if (daysUntilStart() <= MEET_ASK_DAYS && !carBoard.cars.length) {
      var when = meetText(trip.meet);
      list.push({ title: '모이는 곳', done: !!when, href: '#meet', text: when || '모이는 곳 정하기',
        headline: '어디서 모일지 정해요', why: '적어 두면 모두의 화면 맨 위에 떠요.', button: '모이는 곳 정하기' });
    }
  }
  return list.concat(duesSteps(me));
}

function duesSteps(me) {
  var dues = boards.settle.dues;
  if (!dues) {
    if (!isTreasurer(me) || !isSurveyNeeded(trip)) return [];
    return [{ title: '회비', done: false, later: true, href: '#later-dues', text: '미리 걷을 거면 금액 정하기' }];
  }
  if (!dues.pending) return [];
  if (dues.collectorId === me.id) {
    var waiting = trip.members.filter(function (m) { return dues.left[m.id] > 0; }).length;
    return [{ title: '회비', done: !waiting, href: '#dues-card', text: waiting ? '받은 사람 표시하기' : '모두 냈어요',
      headline: waiting + '명이 아직 회비를 안 냈어요', why: '들어온 돈을 보고 받은 사람을 눌러 표시해요.',
      button: '받은 사람 표시하기' }];
  }
  var left = dues.left[me.id];
  if (!left) return [{ title: '회비', done: true, href: '#dues-card', text: '냈어요' }];
  return [{ title: '회비', done: false, href: '#dues-card', text: dues.collectorName + '에게 ' + won(left),
    headline: left < dues.amount ? '회비를 조금 더 보내 주세요' : '회비를 보내 주세요',
    why: dues.collectorName + '에게 ' + won(left) + ' 보내고 "냈어요"를 누르면 끝이에요.',
    button: won(left) + ' 냈어요', press: function () { markDues(me, me.id, true); } }];
}

// 예전에 줄마다 "내가 살게"로 맡아 둔 방. 쓴 돈을 아직 안 적었으면 그 줄은 끝까지 챙긴다
function oldShoppingSteps(me) {
  var noAmount = boards.items.filter(function (item) { return item.buyerId === me.id && !item.bring && !item.amount; });
  if (!noAmount.length || wroteFood(boards.settle, me.id)) return [];
  var names = shortNames(noAmount.map(function (item) { return item.label; }));
  return [{ title: '장보기', done: false, later: true, href: '/shopping', text: names + ' 쓴 돈 적기' }];
}

// 운전한 사람은 교통비, 총무는 빠진 영수증, 그리고 보낼 돈·받을 돈
function moneySteps(me) {
  if (tripPhase() !== 'after' && !boards.settle.transfers.length) return [];
  var list = [];
  if (tripPhase() === 'after' && !trip.solo) {
    var drove = carBoard.cars.some(function (car) { return car.driverId === me.id; });
    if (drove) {
      list.push({ title: '교통비', done: wroteKind(me.id, ['FUEL', 'RENT']), href: '/receipt?kind=RENT#settle-form',
        text: '기름값·톨비·렌트비 적기' });
    }
    if (isTreasurer(me)) list.push({ title: '영수증', done: false, href: '/receipt', text: '빠진 것 없는지 보기' });
  }
  var sends = myTransfers('fromId');
  var receives = myTransfers('toId');
  if (sends.length) {
    list.push({ title: '보낼 돈', done: false, later: true, href: '/receipt',
      text: moneyText(sends, 'toName', '에게 ') });
  }
  // 받을 돈도 보여 준다. "나는 받기만 하면 되나?"를 정산 화면까지 안 가도 알게
  if (receives.length) {
    list.push({ title: '받을 돈', done: false, later: true, href: '/receipt',
      text: moneyText(receives, 'fromName', '에게서 ') });
  }
  return list;
}

// 내가 보낼(fromId)·받을(toId) 돈. 회비를 걷는 중이면 정산 화면도 보낼 줄을 숨긴다(다녀와서 남은 회비로 맞춘다)
function myTransfers(side) {
  var dues = boards.settle.dues;
  if (dues && dues.pending) return [];
  return boards.settle.transfers.filter(function (transfer) { return transfer[side] === trip.meId; });
}

function wroteKind(memberId, kinds) {
  return boards.settle.lines.some(function (line) {
    return line.payerId === memberId && kinds.indexOf(line.kind) >= 0;
  });
}

// 영수증 합계를 정산에 "식비"로 한 번에 적은 사람인가. 그러면 장보기 줄마다 또 적으라고 하지 않는다
function wroteFood(settle, memberId) {
  return settle.lines.some(function (line) { return line.kind === 'FOOD' && line.payerId === memberId; });
}

// "재현에게 30,000원", 여럿이면 "재현, 민지 외 2명에게 모두 99,200원".
// 사람마다 한 줄씩이면 총무가 서른 명과 주고받을 때 할 일 상자가 몇 화면이 된다
function moneyText(transfers, nameKey, particle) {
  var total = transfers.reduce(function (sum, transfer) { return sum + transfer.amount; }, 0);
  var names = shortNames(transfers.map(function (transfer) { return transfer[nameKey]; }), 2);
  return names + particle + (transfers.length > 1 ? '모두 ' : '') + won(total);
}

// 날짜 맞추기. 방에 날짜가 정해지면 숨는다
var myDates = null;
var datesTimer = null;

// GET: /api/trips/1/dates  -> { "memberCount": 8, "responded": 5, "available": { "2027-01-15": [1, 2, 5] } }
function loadDates(me) {
  $('#dates-card').prop('hidden', !!trip.startDate);
  if (trip.startDate) return;
  api('GET', '/api/trips/' + tripId + '/dates').done(function (dateBoard) {
    drawDates(me, dateBoard);
    // 첫 화면 "되는 날 누르기"로 왔으면 달력까지 내려 준다(숨어 있던 칸이라 주소의 #만으로는 안 내려간다). 한 번만
    if (location.hash === '#dates-card') {
      history.replaceState(null, '', location.pathname);
      glideTo($('#dates-card'), 'start');
    }
  });
}

function drawDates(me, dateBoard) {
  if (myDates === null) {
    var mine = Object.keys(dateBoard.available).filter(function (date) {
      return dateBoard.available[date].indexOf(me.id) >= 0;
    });
    myDates = new Set(mine);
  }
  $('#dates-count').text(dateBoard.responded + '/' + dateBoard.memberCount + '명 답함');
  renderDatesNudge(me, dateBoard);
  availabilityCalendar($('#dates-cal'), {
    mine: myDates, available: dateBoard.available, total: dateBoard.memberCount, editable: true,
    onChange: function (set) {
      clearTimeout(datesTimer);
      datesTimer = setTimeout(function () { saveMyDates(me, set); }, SAVE_DELAY_MS);
    }
  });
  drawBest(me, dateBoard);
  if (boards) renderMySteps(me);
}

// 내가 고른 뒤에만 보인다. 나도 안 했는데 남을 찌르는 줄이 먼저 뜨면 어색하고, 시작하자마자 모두의 이름이 뜬다
function renderDatesNudge(me, dateBoard) {
  var answered = new Set();
  Object.values(dateBoard.available).forEach(function (ids) {
    ids.forEach(function (id) { answered.add(id); });
  });
  var waiting = [];
  var surveying = notSurveyed();   // 이 사람들은 설문 안에서 되는 날도 누른다. 맨 위 "콕 찌르기"와 겹치지 않게 뺀다
  if (answered.has(me.id)) {
    waiting = appMembersOf(trip).filter(function (m) {
      return m.id !== me.id && !answered.has(m.id) && surveying.indexOf(m) < 0;
    });
  }
  renderNudge($('#dates-nudge'), trip, waiting,
    { kind: 'DATES', state: '되는 날을 안 골랐어요', ask: '되는 날만 눌러 줘요. 10초면 돼요', path: '' });
}

// PUT: /api/trips/1/members/2/dates  { "dates": ["2027-01-15", "2027-01-16"] }
function saveMyDates(me, dates) {
  var url = '/api/trips/' + tripId + '/members/' + me.id + '/dates';
  api('PUT', url, { dates: Array.from(dates) }).done(function (res) {
    drawBest(me, res);
    if (boards) renderMySteps(me);
    $('#dates-count').text(res.responded + '/' + res.memberCount + '명 답함');
  });
}

// 몇 박으로 갈지: 방 이름에 "3박"이 있으면 그것(단추가 4박까지라 넘으면 4박), 없으면 2박. 누르면 그 길이로 후보를 다시 센다
var datesNights = null;
var NIGHT_CHOICES = [[0, '당일'], [1, '1박'], [2, '2박'], [3, '3박'], [4, '4박']];
var MAX_NIGHTS = 4;      // NIGHT_CHOICES 의 끝
var DEFAULT_NIGHTS = 2;  // 방 이름에 박 수가 없을 때
var BEST_DATE_COUNT = 3;
function drawBest(me, dateBoard) {
  if (datesNights === null) {
    var match = /(\d)\s*박/.exec(trip.title || '');
    datesNights = match ? Math.min(MAX_NIGHTS, Number(match[1])) : DEFAULT_NIGHTS;
  }
  // 아무도 안 골랐으면 몇 박인지 고르는 단추가 무엇인지 알 수 없어 숨긴다. 날짜는 방장이 정해서 방장에게만 보인다
  var nobody = !dateBoard.responded;
  var lengths = $('#dates-length').empty().prop('hidden', nobody || !me.host);
  NIGHT_CHOICES.forEach(function (choice) {
    var pressed = choice[0] === datesNights;
    $('<button type="button" class="toggle">').text(choice[1]).attr('aria-pressed', pressed).click(function () {
      datesNights = choice[0];
      drawBest(me, dateBoard);
    }).appendTo(lengths);
  });
  var list = $('#dates-best').empty().prop('hidden', nobody);
  var best = bestWindows(dateBoard, appMembersOf(trip), BEST_DATE_COUNT, datesNights);
  if (!best.length) {
    list.append($('<li class="hint">').text('겹치는 날이 생기면 여기 좋은 날짜가 떠요.'));
    return;
  }
  // 맨 위가 고른 박 수가 아니면 까닭 한 줄(더 많이 되는 쪽을 먼저 보여 준다)
  if (best[0].nights !== datesNights) {
    var wanted = datesNights ? datesNights + '박' : '당일';
    var target = best.find(function (w) { return w.nights === datesNights; });
    var note = wanted + (wanted === '당일' ? '로' : '으로') + ' 다 같이 되는 날은 아직 없어요.';
    if (target) note = wanted + '이면 ' + target.ok.length + '명이라, 더 많이 되는 날을 먼저 보여 줘요.';
    list.append($('<li class="muted small">').text(note));
  }
  best.forEach(function (w, i) { list.append(bestDateRow(me, w, i === 0 && best.length > 1)); });
}

// 날짜는 굵은 한 줄, 박 수와 되는 사람은 아래 작은 줄(한 줄에 몰면 좁은 화면에서 "2박 / 3일"로 꺾인다).
// 가장 많이 겹친 첫 후보에 "추천"을 붙인다. 초록으로 채운 단추는 화면에 하나(맨 위 상자)라 여기서는 안 채운다
function bestDateRow(me, candidate, recommended) {
  var who = appMembersOf(trip).length + '명 모두 돼요';
  if (candidate.missing.length) {
    var missing = shortNames(candidate.missing.map(function (m) { return m.name; }));
    who = appMembersOf(trip).length + '명 중 ' + candidate.ok.length + '명 (' + missing + ' 안 됨)';
  }
  var stay = candidate.nights ? candidate.nights + '박 ' + (candidate.nights + 1) + '일' : '당일';
  var days = $('<div class="strong">').text(formatPeriod(candidate.start, candidate.end).split(' · ')[0]);
  if (recommended) days.append($('<span class="tag me">').text('추천'));
  var row = $('<li class="between best-date">').append($('<div>').append(days,
    $('<div class="muted small">').text(stay + ' · ' + who)));
  if (me.host) {
    row.append($('<button type="button" class="btn">').text('이 날짜로 정하기')
      .click(function () { savePeriod(candidate); }));
  }
  return row;
}

// PUT: /api/trips/1/period  { "startDate": "2027-01-15", "endDate": "2027-01-17" }
function savePeriod(candidate) {
  var body = { startDate: candidate.start, endDate: candidate.end };
  api('PUT', '/api/trips/' + tripId + '/period', body).done(function () {
    var text = '[' + trip.title + '] 날짜 정했어요: ' + formatPeriod(candidate.start, candidate.end)
      + '\n' + location.origin + '/trips/' + tripId;
    tellNews(trip, 'DATES_SET', '날짜를 정했어요.', text);
    reloadSmoothly();
  });
}

// 자동 알림. 방장이 한 번 켜면 서버가 정해진 시각에 사람마다 필요한 것만 보낸다(ReminderService).
// 방장 이름으로 가는 카톡이라 무엇이 언제 가는지 먼저 다 보이고 켠다
var AUTO_TALK_GUIDE = '내 이름으로 카톡을 보내요. 할 말이 있는 사람에게만 가요.\n\n'
  + '사흘 전 저녁 7시: 할 일이 남은 사람에게\n'
  + '전날 저녁 7시: 모이는 곳, 탈 차, 숙소, 챙길 것, 첫날 코스\n'
  + '당일 아침 8시: 오늘 출발 알림\n'
  + '다녀온 다음 날 11시: 보낼 돈이 남은 사람에게\n\n';
function renderAutoTalk(me) {
  var state = talkState();
  var on = trip.autoTalk;
  var lost = on && state === 'ask';  // 켜 뒀는데 서버가 다시 켜져 동의가 사라졌다
  var label = on ? '자동 알림 켜짐' : '자동 알림 켜기';
  // 혼자면 알릴 친구가 없다. 켜 둔 채 혼자가 됐으면 끌 수 있게 남긴다
  $('#later-talk').prop('hidden', !me.host || state === 'off' || trip.solo && !on).toggleClass('primary', lost)
    .text(lost ? '자동 알림 다시 켜기' : label)
    .off('click').click(function () {
      if (lost) return connectTalk();
      if (on) {
        return askConfirm(AUTO_TALK_GUIDE + '자동 알림을 끌까요?', '끄기').done(function () { saveAutoTalk(me, false); });
      }
      askConfirm(AUTO_TALK_GUIDE + '이름 메뉴에서 "카톡 알림 켜기"를 켠 친구에게만 가요.', '켜기')
        .done(function () { saveAutoTalk(me, true); });
    });
}

// PUT: /api/trips/1/auto-talk  { "on": true }
function saveAutoTalk(me, on) {
  api('PUT', '/api/trips/' + tripId + '/auto-talk', { on: on }).done(function (saved) {
    trip.autoTalk = saved.autoTalk;
    if (on && talkState() === 'ask') return connectTalk();
    renderAutoTalk(me);
    showToast(on ? '자동 알림을 켰어요. 때가 되면 알아서 알릴게요.' : '자동 알림을 껐어요.');
  });
}

// 모일 시간·장소. 방장은 빠른 고르기(MEET_TIMES) + 30분씩 −/+, 장소 칸. 바꾸면 0.6초 뒤 저장. 참여자는 한 줄.
// 브라우저 시간 칸은 어두운 화면에서 흰 상자로 떠서 우리 디자인과 안 맞아 우리 단추로 고른다
var MEET_STEP_MIN = 30;             // −/+ 한 번에 30분
var MEET_FIRST_MIN = 8 * 60;        // 시간이 비어 있을 때 −/+ 를 누르면 오전 8시부터
var MEET_LAST_MIN = 23 * 60 + 30;   // 가장 늦은 시간 23:30
var meetTimer = null;
var meetEditing = false; // 방장이 모이는 곳을 고치는 중. 평소에는 정한 것 한 줄과 단추만 보인다
function renderMeet(me) {
  var box = $('#meet');
  var meet = trip.meet || {};
  // 차가 있으면 만나는 곳은 차마다 하나씩 차 상자에 있다. 여기 또 두면 시간이 둘이라 어느 것이 맞는지 모른다
  if (carBoard.cars.length) {
    meetEditing = false;
    $('#later-meet').prop('hidden', true);
    box.empty().prop('hidden', true);
    return;
  }
  if (!me.host) {
    // 참여자에게 빈 칸("아직 안 정했어요")은 할 일이 아니라 읽을 거리만 늘린다. 정해진 것만 보인다
    var text = meetText(meet);
    box.empty().prop('hidden', !text);
    if (text) box.append($('<h2>').text('모이는 곳'), meetLine(meet));
    return;
  }
  var decided = meetText(meet);
  // 떠나기 일주일 전까지는 급하지 않다. 그때까지는 "필요할 때만"의 단추로만 둔다
  var later = !isSurveyNeeded(trip) || daysUntilStart() > MEET_ASK_DAYS;
  // 혼자면 모일 사람이 없고, 떠난 다음 날부터는 지난 일이라 그 단추도 없다
  var needless = trip.solo || tripPhase() === 'during' && daysUntilStart() !== 0;
  var folded = !decided && !meetEditing && (later || needless);
  box.prop('hidden', folded);
  $('#later-meet').prop('hidden', !folded || needless).off('click').click(openMeetForm);
  if (folded) return;
  if (meetEditing && box.find('input').length) return;   // 방장이 적는 중에 SSE 로 다시 그려 입력이 끊기지 않게
  if (meetEditing) {
    drawMeetForm(box, meet);
    return;
  }
  var title = $('<h2>').text('모이는 곳');
  var open = decided ? editButton($('<button type="button">'), '모이는 곳')
    : $('<button type="button" class="btn">').text('모이는 곳 정하기');
  open.click(function () { meetEditing = true; renderMeet(me); });
  box.empty();
  if (decided) box.append($('<div class="between">').append(title, open), meetLine(meet));
  else box.append(title, $('<div>').append(open));
}

function openMeetForm() {
  if (carBoard.cars.length) {
    editCarMeet(findMe(trip), carBoard.cars[0], carBoard);
    glideTo($('#cars-card'), 'start');
    return;
  }
  meetEditing = true;
  showAllBoxes();
  renderMeet(findMe(trip));
  glideTo($('#meet'));
}

// "오전 8시 · 합정역 2번 출구 ↗"
function meetLine(meet) {
  if (!meet.place) return $('<p>').text(meetText(meet));
  return $('<p>').append(meet.time ? koreanTime(meet.time) + ' · ' : '', placeLink(meet.place));
}

// 장소 이름이 곧 지도 링크다. "지도" 단추를 따로 두면 수정과 섞여 어느 것을 눌러야 할지 헷갈린다
function placeLink(place) {
  return $('<a class="place-link" target="_blank" rel="noopener">').text(place + PAGE_ARROW)
    .attr({ href: mapUrl(place), 'aria-label': place + ' 지도 보기' });
}

// 시간 고르기: 자주 모이는 시간 여덟 + 30분씩 −/+. 고른 시간을 다시 누르면 비운다
// timePicker('08:30:00', '모이는 시간', function (time) {})   time 은 '08:30' 이나 null
function timePicker(savedTime, label, onChange) {
  var value = savedTime ? savedTime.slice(0, 5) : null;
  var shown = $('<b class="meet-time" aria-live="polite">');
  var quick = $('<div class="toggles meet-quick" role="group">').attr('aria-label', label);
  var paint = function () {
    shown.text(koreanTime(value));
    quick.children('button').each(function () { $(this).attr('aria-pressed', $(this).data('time') === value); });
  };
  var set = function (time) {
    value = time;
    paint();
    delight(shown[0]);
    onChange(value);
  };
  // 오전·오후는 줄 앞에 한 번만 쓴다. 단추마다 쓰면 좁은 칸에서 "오전 10시"만 두 줄이 되어 키가 달라진다
  MEET_TIMES.forEach(function (time, i) {
    var words = koreanTime(time).split(' ');   // '오전 7시' -> ['오전', '7시']
    if (i % 4 === 0) $('<span class="muted small" aria-hidden="true">').text(words[0]).appendTo(quick);
    $('<button type="button" class="toggle">').text(words[1]).attr('aria-label', koreanTime(time)).data('time', time)
      .click(function () { set(time === value ? null : time); }).appendTo(quick);
  });
  // 30분씩. 처음 누르면 오전 8시부터, 0시 아래·23:30 위로는 안 간다
  var shift = function (minutes) {
    var base = value ? Number(value.slice(0, 2)) * 60 + Number(value.slice(3, 5)) : MEET_FIRST_MIN - minutes;
    var next = Math.min(MEET_LAST_MIN, Math.max(0, base + minutes));
    set(String(Math.floor(next / 60)).padStart(2, '0') + ':' + String(next % 60).padStart(2, '0'));
  };
  var earlier = $('<button type="button" class="btn" aria-label="30분 이르게">').text('−')
    .click(function () { shift(-MEET_STEP_MIN); });
  var later = $('<button type="button" class="btn" aria-label="30분 늦게">').text('+')
    .click(function () { shift(MEET_STEP_MIN); });
  paint();
  return [quick, $('<div class="stepper meet-stepper">').append(earlier, shown, later)];
}

function drawMeetForm(box, meet) {
  var value = meet.time ? meet.time.slice(0, 5) : null;
  var place = $('<input type="text" maxlength="40" placeholder="예: 합정역 2번 출구" aria-label="모일 곳">')
    .val(meet.place || '');
  var save = function () {
    clearTimeout(meetTimer);
    meetTimer = setTimeout(function () { saveMeet(value, place.val().trim() || null); }, SAVE_DELAY_MS);
  };
  var picker = timePicker(meet.time, '모이는 시간', function (time) {
    value = time;
    save();
  });
  place.on('input', save);
  // "완료"는 방금 누른 "수정"와 같은 자리(제목 오른쪽)에 둔다
  var done = $('<button type="button" class="link small" data-esc>').text('완료').click(function () {
    meetEditing = false;
    renderMeet(findMe(trip));
  });
  box.empty().append($('<div class="between">').append($('<h2>').text('모이는 곳'), done), picker, place,
    $('<p class="muted small">').text('고르면 바로 저장돼요. 하루 전부터 모두의 방 위쪽에 떠요.'));
}

// PUT: /api/trips/1/meet  { "time": "08:00", "place": "합정역 2번 출구" }
function saveMeet(time, place) {
  api('PUT', '/api/trips/' + tripId + '/meet', { time: time, place: place }).done(function (res) {
    trip = res;
    showToast('모일 곳을 저장했어요.');
    renderDday();
    if (!meetEditing) renderMeet(findMe(trip)); // 저장이 끝나기 전에 접었으면 새 값으로 다시
  });
}

function renderDday() {
  var me = findMe(trip);
  var meet = joinsLater(me) ? null : myMeet(me);
  var text = coverLine(trip.destination, trip.startDate, trip.endDate, meet);
  if (joinsLater(me) && daysUntilStart() <= 1) text = '나는 ' + dayLabel(me.arriveOn) + '에 가요';
  $('#dday').text(text || '').prop('hidden', !text);
}

// 방 규칙 카드. 방장은 눌러서 고르고, 참여자는 정해진 것을 읽기만 한다
var rulesEditing = false; // 방장이 규칙 단추를 펼쳤나. 단추 아홉 개를 늘 펴 두면 화면이 길다
function renderRules(me) {
  var list = $('#rules').empty();
  // 혼자나 둘이면 돈 규칙을 정할 일이 드물다. 이미 정해 둔 것이 있으면 정산에 쓰이니 보여 준다
  var skipRules = !isSurveyNeeded(trip) && noRuleYet();
  $('#rules-head, #rules').prop('hidden', skipRules);
  $('#rules-note').prop('hidden', !noRuleYet() || skipRules || rulesEditing).text(me.host
    ? '처음에 정해 두면 나중에 안 싸워요.'
    : '방장이 정하면 여기에 보여요.');
  ROOM_RULES.forEach(function (rule) {
    var value = trip.rules[rule.key];
    // 방장이 고칠 때만 이름 아래 단추, 아니면 한 줄(이름 … 정한 것)
    var row = $('<li>').addClass(rulesEditing ? 'pref' : 'between').append($('<span class="strong">').text(rule.title));
    if (!rulesEditing) {
      var picked = rule.options.find(function (o) { return o.value === value; });
      if (!picked) return; // 정해진 규칙만
      row.append($('<span>').text(picked.label));
    } else {
      row.append(ruleGroup(rule, value));
    }
    list.append(row);
  });
  if (!me.host) return;
  // 하나씩 고르는 중에는 뺀다. 첫 규칙을 고르는 순간 사라지면 누른 단추가 위로 튄다
  if (noRuleYet() && !rulesEditing) list.prepend($('<li>').append(commonRulesButton()));
  // 아직 정한 것이 없으면 고칠 것도 없어 "하나씩 정하기"로 연다
  var openText = noRuleYet() && '하나씩 정하기';
  editButton($('#edit-rules'), '방 규칙', rulesEditing ? '완료' : openText).prop('hidden', false)
    .attr('aria-expanded', rulesEditing).off('click').click(function () {
      rulesEditing = !rulesEditing;
      smoothly(function () { renderRules(me); });
    });
}

// 흔한 규칙: 운전한 사람은 기름값을 빼 주고, 전날 빠지면 예약금은 안 돌려주고, 술값은 다 같이.
// 처음 방장이 세 번 고르지 않게 한 번에 넣고, 다른 것만 눌러 바꾼다
var COMMON_RULES = { driverPaysFuel: false, refundNoShow: false, drinksSeparate: false };

function noRuleYet() {
  return ROOM_RULES.every(function (rule) {
    return trip.rules[rule.key] === null || trip.rules[rule.key] === undefined;
  });
}

function commonRulesButton() {
  var summary = rulesText(COMMON_RULES);
  return $('<div class="stack">').append(
    $('<button type="button" class="btn block">').text('많이들 하는 대로 한 번에 정하기').click(applyCommonRules),
    $('<p class="muted small">').text(summary + '. 마음에 안 드는 것만 나중에 고쳐요.'));
}

// PUT: /api/trips/1/rules  { "driverPaysFuel": false, "refundNoShow": false, "drinksSeparate": false }
function applyCommonRules() {
  var button = $(this).prop('disabled', true);
  api('PUT', '/api/trips/' + tripId + '/rules', COMMON_RULES)
    .done(function (res) {
      render(res);
      showToast('많이들 하는 대로 정했어요. 다른 것만 제목 옆 편집 아이콘으로 바꿔요.');
    })
    .fail(function () { button.prop('disabled', false); });
}

// 방장이 고르는 단추 묶음. 같은 걸 다시 누르면 "안 정함"으로 되돌린다
function ruleGroup(rule, value) {
  var group = $('<div class="segmented" role="group">').attr('aria-label', rule.title);
  rule.options.forEach(function (option) {
    $('<button type="button">').text(option.label).attr('aria-pressed', value === option.value).click(function () {
      saveRule(rule.key, value === option.value ? null : option.value);
    }).appendTo(group);
  });
  return group;
}

// PUT: /api/trips/1/rules  { "driverPaysFuel": false, "refundNoShow": false, "drinksSeparate": true }
// 누르자마자 칠하고, 저장은 뒤에서
function saveRule(key, value) {
  var next = $.extend({}, trip.rules);
  next[key] = value;
  trip.rules = next;
  renderRules(findMe(trip));
  var title = ROOM_RULES.find(function (r) { return r.key === key; }).title;
  var pressed = $('#rules button[aria-pressed="true"]').filter(function () {
    return $(this).closest('li').text().indexOf(title) >= 0;
  });
  delight(pressed);
  api('PUT', '/api/trips/' + tripId + '/rules', next)
    .done(function (res) {
      render(res);
      // 숙소 규칙은 떠나기 전에 나간 사람의 몫을 바꾸므로 앞서 적은 숙소값도 다시 나뉜다
      var isKept = key !== 'refundNoShow' && boards && boards.settle.sharersKept;
      if (isKept) showToast('규칙을 바꿨어요. ' + LEFT_KEEPS);
    })
    .fail(function (xhr) {
      if (xhr.status === 401) return;
      showToast('규칙을 저장하지 못했어요. 다시 눌러 주세요.');
      loadRoom().done(render);
    });
}

// 차 나누기. 운전 칸에 사람이 들어가야 차가 생긴다. 안 고른 사람은 서버가 차마다 고르게 나눠 둬서
// 대부분은 아무것도 안 눌러도 되고, 다른 차가 편한 사람만 "이 차 탈래요", 기차·버스면 "따로 가요" 한 번
var CAR_SEATS = 5;  // 승용차(운전자 포함). 큰 차일 수도 있어 막지는 않고 알리기만
var carEditing = null;

// GET: /api/trips/1/cars
// -> { "cars": [{ "driverId": 1, "driverName": "재현", "meetTime": "09:00", "meetPlace": "합정역", "riderIds": [3, 4] }],
//      "separateIds": [5] }
// 만나는 곳은 내가 타는 차에 달려 있어서 맨 위 상자와 사진 글보다 먼저 읽는다
var carBoard = { cars: [], separateIds: [], stayTitle: null, mart: null };
function loadCars() {
  return api('GET', '/api/trips/' + tripId + '/cars').done(function (cars) { carBoard = cars; });
}

// 방과 차를 같이 읽는다. 차를 못 읽어도 방은 보인다
function loadRoom() {
  var tripCall = loadTrip(tripId);
  var room = $.Deferred();
  loadCars().always(function () { tripCall.done(room.resolve).fail(room.reject); });
  return room;
}

function drawCars(me, data) {
  // 태우는 곳을 고르는 중이면 남이 무언가 바꿔도 다시 그리지 않는다(적던 글과 고른 시간이 지워진다)
  if (carEditing !== null && $('#cars .car-form').length) return;
  var box = $('#cars').empty();
  $('#cars-card').prop('hidden', !data.cars.length);
  watchCarMap(data);
  if (!data.cars.length) return;
  var lead = data.cars.length > 1 ? '차마다 가까운 곳에서 태워요. 기름값은 그 차에 탄 사람끼리 나눠요.' : '기름값은 이 차에 탄 사람끼리 나눠요.';
  box.append($('<p class="muted small">').text(lead));
  var driving = data.cars.some(function (car) { return car.driverId === me.id; });
  box.append(carRoute(me, data, driving));
  // 따로 가는 중이면 차마다 "이 차 탈래요"가 있어 돌아올 단추를 또 두지 않는다
  if (driving || data.separateIds.indexOf(me.id) >= 0) return;
  box.append($('<button type="button" class="link small">').text('차 안 타고 따로 가요(기차·버스)')
    .click(function () { chooseCar(me, null); }));
}

// 누가 어디서 타서 어디로 모이는지 그림으로. 왼쪽은 차마다 태우는 곳, 선이 오른쪽 여행지 한 곳으로 모인다.
// 누가 차를 옮기거나 태우는 곳을 바꾸면 실시간 알림(SSE)으로 모두의 그림이 다시 그려진다
function carRoute(me, data, driving) {
  var stops = $('<div class="route-stops">');
  data.cars.forEach(function (car) { stops.append(carBlock(me, car, data, driving)); });
  if (data.separateIds.length) {
    var separateNames = data.separateIds.map(function (id) { return memberName(trip, id); });
    stops.append($('<div class="car alone">').append($('<span class="strong">').text('따로 가요'),
      $('<p class="muted small">').text(shortNames(separateNames, 5))));
  }
  var goal = data.stayTitle || trip.destination || '여행지';
  var end = $('<div class="route-end">').append($('<span class="route-pin" aria-hidden="true">'), $('<b>').text(goal));
  var route = $('<div class="route">').append(stops, $('<div class="route-lines" aria-hidden="true">'), end);
  // 글이 두 줄이 되거나 칸이 펴지면 상자 높이가 달라진다. 그때마다 선을 다시 잇는다
  new ResizeObserver(function () { drawRouteLines(route); }).observe(stops[0]);
  return route;
}

// 상자마다 가운데 높이에서 여행지 높이로 굽은 선 하나. 내가 타는 차의 선만 진하게
function drawRouteLines(route) {
  var stops = route.find('.route-stops');
  var width = route.find('.route-lines').width();
  var height = stops.outerHeight();
  var middle = height / 2;
  var lines = stops.children().map(function () {
    var y = this.offsetTop - stops[0].offsetTop + this.offsetHeight / 2;
    var curve = ['M0', y, 'C' + width / 2, y, width / 2, middle, width, middle].join(' ');
    return '<path class="' + this.className + '" d="' + curve + '"/>';
  }).get();
  route.find('.route-lines').html('<svg width="' + width + '" height="' + height + '">' + lines.join('') + '</svg>');
}

// 카카오 지도. 상자가 화면에 보일 때만 받고, 적힌 곳이 그대로면 다시 부르지 않는다.
// 차가 있으면 차 상자에, 없으면 모이는 곳 아래에 하나만 그린다
var mapPlaces = null;   // 지금 지도에 그린 곳들
var mapWatcher = null;
function watchCarMap(data) {
  if (!$('body').data('map-key')) return;
  var carPlaces = data.cars.map(function (car) { return car.driverName + car.meetPlace; });
  var places = JSON.stringify([trip.destination, data.stayTitle, trip.meet, carPlaces, data.mart]);
  if (places === mapPlaces) return;
  if (mapWatcher) mapWatcher.disconnect();
  var hasCars = data.cars.length > 0;
  (hasCars ? $('#meet-map') : $('#car-map')).prop('hidden', true);
  mapWatcher = whenSeen(hasCars ? $('#cars-card')[0] : $('.ov-rules')[0], function () {
    mapPlaces = places;
    loadCarMap(hasCars ? $('#car-map') : $('#meet-map'));
  });
}

// GET: /api/trips/1/cars/map
// -> { "goal": { "label": "숲속 독채 펜션", "x": 127.51, "y": 37.83 },
//      "stops": [{ "label": "재현 차", "x": 126.91, "y": 37.54, "way": { "km": 62, "minutes": 70, ... } }] }
function loadCarMap(box) {
  api('GET', '/api/trips/' + tripId + '/cars/map').done(function (view) {
    if (!view.goal) {
      showCarMap(box, false);
      return;
    }
    loadKakaoMap().done(function () { drawCarMap(box, view); }).fail(function () { showCarMap(box, false); });
  });
}

// 지도가 나오면 선 그림은 접는다(같은 말을 두 번 그리지 않게)
function showCarMap(box, shown) {
  box.prop('hidden', !shown);
  $('#cars-card').toggleClass('has-map', shown);
}

function drawCarMap(box, view) {
  showCarMap(box, true);
  box.empty();
  var goal = new kakao.maps.LatLng(view.goal.y, view.goal.x);
  var map = fixedMap(box[0], goal);

  var bounds = new kakao.maps.LatLngBounds();
  bounds.extend(goal);
  view.stops.forEach(function (stop) {
    var from = new kakao.maps.LatLng(stop.y, stop.x);
    bounds.extend(from);
    // 길을 못 찾았으면 곧은 점선으로 방향만
    var path = stop.way
      ? stop.way.path.map(function (point) { return new kakao.maps.LatLng(point.y, point.x); }) : [from, goal];
    path.forEach(function (point) { bounds.extend(point); });
    new kakao.maps.Polyline({ map: map, path: path, strokeWeight: stop.way ? 5 : 3, strokeColor: '#0e7c72',
      strokeOpacity: 0.8, strokeStyle: stop.way ? 'solid' : 'shortdash' });
    addMapPin(map, stop, from, 'map-pin');
  });
  if (carBoard.mart) {
    var martSpot = { label: carBoard.mart.name, x: carBoard.mart.x, y: carBoard.mart.y };
    var martPosition = new kakao.maps.LatLng(martSpot.y, martSpot.x);
    bounds.extend(martPosition);
    addMapPin(map, martSpot, martPosition, 'map-pin mart');
  }
  var note = goalNote(view.goal);
  var goalPin = $.extend({}, view.goal, note && !carBoard.stayTitle ? { label: view.goal.label + ' · 숙소 정하기 전' } : {});
  addMapPin(map, goalPin, goal, 'map-pin goal');
  fitMap(map, box, bounds, { top: 56, side: 72, bottom: 24 });
  box.siblings('.map-ways, .map-note').remove();
  var ways = view.stops.filter(function (stop) { return stop.way; });
  if (ways.length) box.next('.map-open').after($('<ul class="map-ways">').append(ways.map(function (stop) {
    return wayRow(stop, view.goal);
  })));
  if (note) box.next('.map-open').after(note);
}

// 길은 정한 숙소까지다. 숙소를 못 쓰고 방 지역까지로 그렸으면 까닭을 적는다. 당일치기는 지역이 곧 도착지라 없다
function goalNote(goal) {
  if (goal.label === carBoard.stayTitle) return martNote();
  if (carBoard.stayTitle) {
    return $('<p class="map-note muted small">')
      .text(carBoard.stayTitle + ' 위치를 지도에서 못 찾아서 ' + goal.label + '까지로 그렸어요.');
  }
  if (isDayTrip(trip)) return null;
  return $('<p class="map-note muted small">').text('지금은 ' + goal.label + '까지예요. 숙소를 정하면 숙소까지로 바뀌어요. ')
    .append($('<a class="link small">').attr('href', '/trips/' + tripId + '/stays').text('숙소 고르기'));
}

// 예) 재현 차 · 약 1시간 10분 · 62km / 강변북로 → 서울양양고속도로   [길찾기 ↗]

// 장은 숙소 근처에서 보는 일이 많아서, 숙소를 정한 뒤에만 한 줄로 알려 준다
function martNote() {
  if (carBoard.mart || !carBoard.cars.length || ['before', 'soon'].indexOf(tripPhase()) < 0) return null;
  return $('<p class="map-note muted small">').text('가는 길에 장도 볼 거예요? ')
    .append($('<a class="link small">').attr('href', '/trips/' + tripId + '/shopping#nearby').text('들를 마트 고르기'));
}

function wayRow(stop, goal) {
  var place = function (spot) { return [encodeURIComponent(spot.label), spot.y, spot.x].join(','); };
  var viaMart = stop.martMinutes !== null;
  var url = 'https://map.kakao.com/link/from/' + place(stop) + '/to/' + place(goal);
  if (viaMart) {
    var mart = { label: carBoard.mart.name, x: carBoard.mart.x, y: carBoard.mart.y };
    url = 'https://map.kakao.com/link/by/car/' + [stop, mart, goal].map(place).join('/');
  }
  var text = $('<div>').append($('<b>').text(stop.label),
    $('<span>').text(' 약 ' + minutesText(stop.way.minutes) + ' · ' + stop.way.km + 'km'),
    $('<p class="small muted">').text(stop.way.roadNames.join(' → ')));
  if (viaMart) {
    var more = stop.martMinutes ? ' 들르면 ' + stop.martMinutes + '분 더 걸려요.' : ' 지나는 길이에요.';
    text.append($('<p class="small">').text(carBoard.mart.name + more));
  }
  return $('<li>').append(text,
    $('<a class="btn small" target="_blank" rel="noopener">').attr('href', url).text('길찾기 ↗'));
}

// 카카오맵에서 그 곳을 찾아 여는 주소. 키가 필요 없는 공개 링크다
function mapUrl(place) {
  return 'https://map.kakao.com/link/search/' + encodeURIComponent(place);
}

// 차 한 대: 운전자·인원, 태우는 곳, 탄 사람
function carBlock(me, car, data, driving) {
  var mine = car.driverId === me.id || car.riderIds.indexOf(me.id) >= 0;
  var block = $('<div class="car stack">').toggleClass('mine', mine);
  var size = car.riderIds.length + 1;
  var over = size > CAR_SEATS;
  block.append(carHead(me, car, data));
  if (over) {
    var warning = CAR_SEATS + '인승이면 ' + (size - CAR_SEATS) + '명 넘어요. '
      + (size <= 7 ? '7인승이면 괜찮아요.' : '차를 한 대 더 정해 주세요.');
    block.append($('<p class="small error">').text(warning));
  }
  block.append(carPickup(me, car, data));
  if (data.mart && data.mart.driverId === car.driverId) {
    block.append($('<p class="small">').text('가는 길에 ' + data.mart.name + ' 들러요.'));
  }
  block.append($('<div class="row wrap">').append(car.riderIds.map(function (id) {
    return $('<span class="chip">').toggleClass('on', id === me.id).text(memberName(trip, id));
  })));
  if (!driving && !mine) {
    block.append($('<button type="button" class="btn small">').text('이 차 탈래요')
      .click(function () { chooseCar(me, car.driverId); }));
  }
  return block;
}

// 떠나는 날 운전자의 단추 둘. "어디야?" 전화를 받지 않게 내 차에 탈 사람에게만 알린다
function driverNews(car) {
  var place = car.meetPlace ? '\n태우는 곳: ' + car.meetPlace : '';
  var newsButton = function (label, kind, said) {
    return $('<button type="button" class="btn">').text(label).click(function () {
      var text = '[' + trip.title + '] ' + car.driverName + ' 차, ' + said + place;
      sendNudges(tripId, [{ ids: car.riderIds, kind: kind, text: text }], text);
    });
  };
  return [newsButton('출발했어요', 'CAR_LEFT', '지금 출발했어요').addClass('primary'),
    newsButton('곧 도착해요', 'CAR_NEAR', '곧 도착해요')];
}

// "재현 차 3명 [수정]". 수정은 태우는 곳·시간을 정한 뒤 운전자·방장에게만
function carHead(me, car, data) {
  var size = car.riderIds.length + 1;
  var people = $('<span class="small">').addClass(size > CAR_SEATS ? 'error' : 'muted').text(size + '명');
  var title = $('<span>').append($('<b class="strong">').text(car.driverName + ' 차'), ' ', people);
  var head = $('<div class="between">').append(title);
  if (!hasPickup(car) || !canEditCar(me, car) || carEditing === car.driverId) return head;
  return head.append(editButton($('<button type="button">'), car.driverName + ' 차 태우는 곳')
    .click(function () { editCarMeet(me, car, data); }));
}

// 태우는 곳·시간. 아직 없으면 운전자·방장에게 정하는 단추
function carPickup(me, car, data) {
  if (carEditing === car.driverId) return carMeetForm(car);
  if (hasPickup(car)) return meetLine({ time: car.meetTime, place: car.meetPlace }).addClass('small');
  if (!canEditCar(me, car)) {
    return $('<p class="muted small">').text('태우는 곳은 ' + withSubject(car.driverName) + ' 정해요.');
  }
  return $('<button type="button" class="btn small">').text('태우는 곳 정하기')
    .click(function () { editCarMeet(me, car, data); });
}

function canEditCar(me, car) {
  return car.driverId === me.id || me.host;
}

function editCarMeet(me, car, data) {
  carEditing = car.driverId;
  smoothly(function () {
    $('#cars').empty();
    drawCars(me, data);
  });
}

// PUT: /api/trips/1/cars/1/meet  { "time": "09:00", "place": "수원역 4번 출구" }
// 태우는 시간은 모이는 곳과 같은 시간 고르기로, 곳은 한 줄로
function carMeetForm(car) {
  var time = car.meetTime ? car.meetTime.slice(0, 5) : null;
  var picker = timePicker(car.meetTime, '태우는 시간', function (picked) { time = picked; });
  var place = $('<input type="text" maxlength="40" placeholder="예: 수원역 4번 출구" aria-label="태우는 곳">')
    .val(car.meetPlace || '');
  var close = function () {
    carEditing = null;
    reloadSmoothly();
  };
  var save = $('<button type="button" class="btn primary small">').text('저장').click(function () {
    var body = { time: time, place: place.val().trim() || null };
    api('PUT', '/api/trips/' + tripId + '/cars/' + car.driverId + '/meet', body).done(close);
  });
  var cancel = $('<button type="button" class="btn small" data-esc>').text('취소').click(close);
  return $('<div class="car-form stack">').append(picker, place, $('<div class="form-actions">').append(cancel, save));
}

// PUT: /api/trips/1/cars/rides/3  { "driverId": 1 }   null 이면 따로 가요
function chooseCar(me, driverId) {
  var wasSeparate = carBoard.separateIds.indexOf(me.id) >= 0;
  var car = carBoard.cars.find(function (each) { return each.riderIds.indexOf(me.id) >= 0; });
  var before = car ? car.driverId : null;
  api('PUT', '/api/trips/' + tripId + '/cars/rides/' + me.id, { driverId: driverId }).done(function (res) {
    carBoard = res;
    render(trip);
    var message = driverId === null ? withMoneyNote('따로 가는 걸로 바꿨어요.', '기름값은 안 내요.')
      : '이 차로 옮겼어요.';
    if (car || wasSeparate) showToast(message, function () { chooseCar(me, before); });
    else showToast(message);
  });
}

// 미리 걷는 회비. 없으면 방장에게만 정하는 칸이 보인다.
// "냈어요"는 낸 사람 → 총무로 보낸 돈이 되어, 다녀와서 남은 회비는 총무가 돌려주는 줄로 정산에 저절로 나온다
var DUES_QUICK = [50000, 100000, 150000, 200000];
var DUES_DEFAULT = 100000;
var duesChecking = false; // 이름 단추를 모두 폈나. 평소에는 총무에게 아직 안 낸 사람만 보인다
var duesJustMarked = new Set(); // 이번에 누른 사람. 누르자마자 사라지면 잘못 눌러도 되돌릴 자리가 없다
var duesEditing = false;

// dues: 정산 응답의 { "amount": 100000, "collectorId": 3, "collectorName": "도윤", "paidIds": [1], "left": { "2": 100000 },
//        "collected": 100000, "spent": 0, "pending": true }
function drawDues(me, dues) {
  // 금액을 정하는 중이면 남이 무언가 바꿔도 다시 그리지 않는다(적던 금액이 지워진다)
  if (duesEditing && $('#dues-card .dues-form').length) return;
  var box = $('#dues-card').empty();
  // 안 걷는 방도 많다. 걷기 전에는 방장에게 "필요할 때만"의 단추로만 보인다
  var canStart = (isTreasurer(me) || me.host) && isSurveyNeeded(trip);
  $('#later-dues').prop('hidden', !!dues || !canStart || duesEditing).off('click').click(function () {
    duesEditing = true;
    drawDues(me, dues);
    glideTo(box);
  });
  if (!dues && !duesEditing) {
    box.prop('hidden', true);
    return;
  }
  var canEdit = me.host || isTreasurer(me) || dues && dues.collectorId === me.id;
  box.prop('hidden', false).append(duesHead(me, dues, canEdit && !duesEditing));
  if (duesEditing) {
    drawDuesForm(dues, box);
    return;
  }

  var paid = new Set(dues.paidIds);
  var others = trip.members.filter(function (m) { return m.id !== dues.collectorId; });
  var paidCount = others.filter(function (m) { return paid.has(m.id); }).length;
  // 회비를 올리면 먼저 낸 사람도 모자란 만큼 남는다. 하나도 안 낸 것처럼 보이지 않게 따로 센다
  var partCount = others.filter(function (m) { return dues.left[m.id] > 0 && dues.left[m.id] < dues.amount; }).length;
  var partText = partCount ? ' · ' + partCount + '명은 조금 더' : '';
  var paidLine = $('<div class="between">').append(
    $('<span class="small">').text(paidCount + '/' + others.length + '명 냈어요' + partText));
  box.append($('<p class="strong">').text('1인 ' + won(dues.amount) + ' · ' + dues.collectorName + '에게'),
    paidLine, progressBar(paidCount, others.length),
    $('<p class="muted small">').text(duesLeftText(dues, trip.members) + ' (총무 몫 포함)'));
  if (dues.pending) box.append(moreDuesButton(trip, dues, reloadSmoothly));
  // 여행 중인 휴대폰에서는 내 몫이 끝난 회비 상자를 접는다(style.css .settled). 총무는 쓸 돈을 봐야 해서 둔다
  box.toggleClass('settled', paid.has(me.id) && (!canEdit || paidCount === others.length));

  if (!dues.pending) {
    box.append($('<p class="small">').append('남은 회비는 ',
      $('<a class="link">').attr('href', '/trips/' + tripId + '/receipt').text('정산'), '에서 나눠 줘요.'));
  }
  if (me.id !== dues.collectorId) drawMyDues(me, dues, paid, box);
  if (canEdit) drawDuesCheck(me, dues, others, { box: box, paidLine: paidLine });
  // 콕 찌르기: 총무·방장, 아니면 내가 낸 뒤에만. 맨 위에 "N명 콕 찌르기"가 있으면 그 단추가 회비도 같이 알린다
  var nudge = $('<p class="nudge" hidden>').appendTo(box);
  var onTop = $('#next-actions').find('.remind, .remind-all').length > 0;
  if (dues.pending && !onTop && (canEdit || paid.has(me.id))) {
    var unpaid = others.filter(function (m) { return m.id !== me.id && !m.nameOnly && !paid.has(m.id); });
    var ask = '회비 ' + dues.collectorName + '에게 보내고 방에서 "냈어요" 눌러 줘요';
    renderNudge(nudge, trip, unpaid, { kind: 'DUES', state: '회비를 안 냈어요', ask: ask, path: '' });
  }
}

// "회비 [수정]". 다른 상자처럼 제목 줄 오른쪽 끝에. 방장·총무에게만
function duesHead(me, dues, canEdit) {
  var head = $('<div class="between">').append($('<h2>').text('회비'));
  if (!canEdit) return head;
  return head.append(editButton($('<button type="button">'), '회비').click(function () {
    duesEditing = true;
    smoothly(function () { drawDues(me, dues); });
  }));
}

// 총무·방장: 사람마다 눌러서 받음 표시. 돈이 들어온 걸 보는 사람은 총무라 총무에게만 펴 두고,
// 받은 사람은 빼서 남은 이름만 보인다. 방장과 "잘못 눌렀어요"는 "7/7명 냈어요" 줄 끝 단추로 모두 편다
function drawDuesCheck(me, dues, others, place) {
  var shown = others;
  if (!duesChecking) {
    shown = me.id !== dues.collectorId ? [] : others.filter(function (m) {
      return dues.paidIds.indexOf(m.id) < 0 || duesJustMarked.has(m.id);
    });
  }
  if (shown.length) {
    var group = $('<div class="toggle-grid names" role="group" aria-label="회비 받음 표시">');
    shown.forEach(function (member) {
      var paid = dues.paidIds.indexOf(member.id) >= 0;
      $('<button type="button" class="toggle">').text((paid ? '✓ ' : '') + member.name).attr('aria-pressed', paid)
        .click(function () {
          duesJustMarked.add(member.id);
          markDues(me, member.id, !paid);
        }).appendTo(group);
    });
    place.box.append($('<p class="muted small">').text('받은 사람을 눌러 표시해요'), group);
  }
  if (!duesChecking && shown.length === others.length) return;
  place.paidLine.append($('<button type="button" class="link small">').text(duesChecking ? '닫기' : '받은 사람 수정')
    .click(function () {
      duesChecking = !duesChecking;
      drawDues(me, dues);
    }));
}

// 내 차례: 총무가 아니면 "냈어요" 한 번
function drawMyDues(me, dues, paid, box) {
  if (paid.has(me.id)) {
    box.append($('<div class="between">').append($('<span class="small">').text('✓ 나는 냈어요'),
      $('<button type="button" class="link small">').text('되돌리기').click(function () { markDues(me, me.id, false); })));
    return;
  }
  // 회비 낼 차례면 같은 단추가 맨 위에 크게 있다
  if ($('#next-actions .pay-dues').length) {
    box.append($('<p class="muted small">').text('나는 아직이에요. ' + dues.collectorName + '에게 보낸 뒤 맨 위 "냈어요"를 눌러요.'));
    return;
  }
  var pay = $('<button type="button" class="btn block">').text(won(dues.left[me.id]) + ' 냈어요')
    .click(function () { markDues(me, me.id, true); });
  box.append($('<p class="muted small">').text('토스·카카오페이로 ' + dues.collectorName + '에게 보낸 뒤 눌러요.'), pay);
}

// 회비 정하기: 금액은 자주 쓰는 넷 중 하나를 누르거나 직접, 받는 사람은 총무 역할(없으면 방장)이 미리 골라져 있다
function drawDuesForm(dues, box) {
  var amount = dues ? dues.amount : DUES_DEFAULT;
  var quick = $('<div class="toggle-grid four" role="group" aria-label="1인 회비">');
  var input = $('<input type="text" inputmode="numeric" autocomplete="off" maxlength="10" class="money">')
    .attr('aria-label', '1인 회비(원)')
    .val(commaNumber(amount));
  var paint = function () {
    var typed = numberIn(input);
    quick.children().each(function () { $(this).attr('aria-pressed', $(this).data('amount') === typed); });
  };
  DUES_QUICK.forEach(function (option) {
    $('<button type="button" class="toggle">').text(option / 10000 + '만').data('amount', option)
      .click(function () { input.val(commaNumber(option)); paint(); }).appendTo(quick);
  });
  input.on('input', paint);
  var who = $('<select aria-label="누구에게 걷나">');
  trip.members.forEach(function (m) { $('<option>').val(m.id).text(m.name).appendTo(who); });
  var host = trip.members.find(function (m) { return m.host; });
  who.val(dues ? dues.collectorId : host.id);
  var save = $('<button type="button" class="btn primary">')
    .text(dues ? '저장' : '이 금액으로 걷기').click(function () {
    saveDues($(this), numberIn(input), Number(who.val()));
  });
  // 총무를 읽기 전에 저장하면 돈 받는 사람이 방장으로 굳는다. 읽을 때까지만 막는다
  if (!dues) {
    save.prop('disabled', true);
    pickTreasurer(who).always(function () { save.prop('disabled', false); });
  }
  var close = $('<button type="button" class="btn" data-esc>').text('취소')
    .click(function () {
      duesEditing = false;
      reloadSmoothly();
    });
  var row = $('<div class="dues-form form-actions">').append(close, save);
  var amountLabel = $('<label class="small">').text('1인 (원)').append(input);
  var whoLabel = $('<label class="small">').text('받는 사람').append(who);
  box.append(quick, amountLabel, whoLabel, row);
  // 이미 낸 사람이 있으면 그 돈이 갈 곳을 잃는다(서버도 409)
  if (dues && !dues.collected) {
    box.append($('<button type="button" class="link small danger-link">').text('회비 안 걷기').click(removeDues));
  }
  paint();
}

// GET: /api/trips/1/roles
// -> { "roles": [{ "id": 2, "title": "총무·일정" }], "assignments": [{ "roleId": 2, "memberId": 3 }] }
// 총무 역할에 정해진 사람이 있으면 그 사람이 받는 사람 기본값
function pickTreasurer(who) {
  return api('GET', '/api/trips/' + tripId + '/roles').done(function (res) {
    var role = res.roles.find(function (x) { return x.title.indexOf('총무') >= 0; });
    var assignment = role && res.assignments.find(function (x) { return x.roleId === role.id; });
    if (assignment) who.val(assignment.memberId);
  });
}

// DELETE: /api/trips/1/dues
function removeDues() {
  api('DELETE', '/api/trips/' + tripId + '/dues').done(function () {
    duesEditing = false;
    showToast('회비를 안 걷어요. 쓴 돈은 다녀와서 나눠요.');
    reloadSmoothly();
  });
}

// PUT: /api/trips/1/dues  { "amount": 100000, "collectorId": 3 }
function saveDues(button, amount, collectorId) {
  button.prop('disabled', true);
  api('PUT', '/api/trips/' + tripId + '/dues', { amount: amount, collectorId: collectorId })
    .done(function () {
      duesEditing = false;
      showToast('회비를 정했어요. 모두의 방 화면에 보여요.');
      reloadSmoothly();
    })
    .fail(function (xhr) {
      button.prop('disabled', false);
      if (xhr.status === 400) showToast('회비는 1천 원부터 1천만 원까지예요.');
    });
}

// PUT·DELETE: /api/trips/1/dues/paid/2   본인·총무·방장. 회비가 바뀌면 SSE(settle)로 모두 다시 그린다
function markDues(me, memberId, on) {
  // 답이 올 때까지 잠근다. 두 번 누르면 방금 한 표시가 되돌아간다
  var buttons = $('#dues-card button, .pay-dues').prop('disabled', true);
  api(on ? 'PUT' : 'DELETE', '/api/trips/' + tripId + '/dues/paid/' + memberId).done(function (res) {
    boards.settle = res;
    drawBoards(me);
    if (on && memberId === me.id) {
      showToast('냈어요. 남은 회비는 다녀와서 정산에서 돌려받아요.', function () { markDues(me, me.id, false); });
    } else {
      hideToast();
    }
  }).always(function () { buttons.prop('disabled', false); });
}

// 방·침대 뽑기. 방 수는 처음에 넷에 한 방꼴, 2~6개(사람 수보다 많지 않게)
var ROOMS_MIN = 2;
var ROOMS_MAX = 6;
var PEOPLE_PER_ROOM = 4;
var SPIN_MS = 900;
var SPIN_STEP_MS = 80;
var roomCount = null;
var spinning = false;
var drawOpen = false;   // 방 수를 고르는 칸을 폈나
function renderRoomDraw() {
  var people = trip.members.length;
  var result = trip.roomDraw;
  // 당일치기는 잘 방이 없고, 둘이면 나눌 방이 없다
  var noDraw = people < 3 || isDayTrip(trip);
  var noDuty = people < 2 || tripPhase() !== 'during';
  // 안 뽑는 방이 많다. 뽑기 전에는 떠나기 전날과 첫날에만 "필요할 때만"의 단추 하나로 둔다
  var folded = noDraw || !result && !drawOpen;
  $('#later-draw').prop('hidden', noDraw || !folded || daysUntilStart() > 1);
  $('#draw-card').prop('hidden', folded && noDuty);
  $('#room-draw').prop('hidden', folded);
  $('#duty-draw').prop('hidden', noDuty);
  if (!noDuty) renderDuty();
  if (folded) return;
  // 뽑은 뒤에는 결과만. "다시 뽑기"를 눌러야 방 수가 다시 나온다(모두의 결과가 바뀌는 일이라 한 번에 안 된다)
  $('#draw-guide, #draw-controls').prop('hidden', !drawOpen);
  $('#draw-done').prop('hidden', !result || drawOpen);
  if (roomCount === null) {
    roomCount = trip.roomDraw ? trip.roomDraw.rooms.length : Math.max(ROOMS_MIN, Math.ceil(people / PEOPLE_PER_ROOM));
  }
  roomCount = Math.min(Math.max(ROOMS_MIN, roomCount), Math.min(ROOMS_MAX, people));
  $('#draw-count').text(roomCount + '개 방');
  if (spinning) return;
  $('#draw-meta').text(result ? withSubject(result.by) + ' 뽑음 · ' + result.count + '번째' : '');
  renderRooms(result ? result.rooms : []);
}

function openRoomDraw() {
  drawOpen = true;
  renderRoomDraw();
  glideTo($('#draw-card'));
}

function renderRooms(rooms) {
  var list = $('#draw-result').empty();
  rooms.forEach(function (names, i) {
    $('<li class="draw-room">').append($('<b>').text((i + 1) + '번 방'),
      $('<span>').append(names.map(function (n) { return $('<span class="chip">').text(n); }))).appendTo(list);
  });
}

// POST: /api/trips/1/room-draw  { "rooms": 2 }
// -> 방 응답의 roomDraw { "rooms": [["재현", "민지"], ["도윤"]], "count": 1, "by": "민지" }
function runRoomDraw() {
  if (spinning) return;
  var button = $(this).prop('disabled', true);
  api('POST', '/api/trips/' + tripId + '/room-draw', { rooms: roomCount }).done(function (res) {
    trip = res;
    drawOpen = false;
    spin(res.roomDraw);
  }).always(function () { button.prop('disabled', false); });
}

// 이름이 0.9초 동안 방 사이를 돌다가 서버 결과에서 멈춘다(움직임 줄이기면 바로)
function spin(final) {
  var names = trip.members.map(function (m) { return m.name; });
  var started = Date.now();
  spinning = true;
  var tick = function () {
    if (REDUCE_MOTION || Date.now() - started > SPIN_MS) {
      spinning = false;
      renderRoomDraw();
      delight($('#draw-result')[0]);
      return;
    }
    var shuffled = names.slice().sort(function () { return Math.random() - 0.5; });
    var rooms = final.rooms.map(function () { return []; });
    shuffled.forEach(function (name, i) { rooms[i % rooms.length].push(name); });
    renderRooms(rooms);
    setTimeout(tick, SPIN_STEP_MS);
  };
  tick();
}

function shareRoomDraw() {
  var result = trip.roomDraw;
  var lines = ['[' + trip.title + '] 방 뽑기 (' + result.count + '번째, ' + withSubject(result.by) + ' 뽑음)'];
  result.rooms.forEach(function (names, i) { lines.push((i + 1) + '번 방: ' + names.join(', ')); });
  tellFriends(trip, 'ROOMS_SET', lines.join('\n') + '\n' + location.origin + '/trips/' + tripId);
}

var DUTIES = ['설거지', '고기 굽기', '커피 사기', '심부름'];
var dutySpinning = false;
function renderDuty() {
  if (!$('#duty-kinds').children().length) {
    DUTIES.forEach(function (duty) {
      $('<button type="button" class="toggle">').text(duty)
        .click(function () { runDuty(duty); }).appendTo('#duty-kinds');
    });
  }
  if (dutySpinning) return;
  var result = trip.dutyDraw;
  $('#duty-meta').text(result ? withSubject(result.by) + ' 뽑음 · ' + result.count + '번째' : '');
  $('#duty-result').prop('hidden', !result);
  if (result) showDuty(result.duty, result.name);
}

function showDuty(duty, name) {
  $('#duty-result').prop('hidden', false).empty().append($('<span class="muted">').text(duty), $('<b>').text(name));
}

// POST: /api/trips/1/duty-draw  { "duty": "설거지" }
// -> 방 응답의 dutyDraw { "duty": "설거지", "name": "도윤", "count": 3, "by": "민지" }
function runDuty(duty) {
  if (dutySpinning) return;
  dutySpinning = true;
  api('POST', '/api/trips/' + tripId + '/duty-draw', { duty: duty }).done(function (res) {
    trip = res;
    spinDuty(duty, Date.now());
  }).fail(function () { dutySpinning = false; });
}

// 이름이 돌다가 서버가 뽑은 사람에서 멈춘다(움직임 줄이기면 바로)
function spinDuty(duty, started) {
  if (REDUCE_MOTION || Date.now() - started > SPIN_MS) {
    dutySpinning = false;
    renderDuty();
    delight($('#duty-result')[0]);
    return;
  }
  showDuty(duty, trip.members[Math.floor(Math.random() * trip.members.length)].name);
  setTimeout(function () { spinDuty(duty, started); }, SPIN_STEP_MS);
}

// 손님 띠: 카카오로 이으면 손님으로 한 것이 그대로 옮겨진다(GuestUpgraded). 닫은 것은 이 휴대폰에 기억
function renderGuestBand(me) {
  var closed = false;
  try { closed = localStorage.getItem(GUEST_BAND_KEY) === '1'; } catch (e) { /* 막혀 있으면 매번 보인다 */ }
  // 들어오자마자 로그인부터 권하면 설문을 미룬다. 설문을 끝낸 뒤에 보인다
  $('#guest-band').prop('hidden', !me.guest || !me.surveyDone && !trip.duo || closed);
}

function closeGuestBand() {
  try { localStorage.setItem(GUEST_BAND_KEY, '1'); } catch (e) { /* 이번만 닫힌다 */ }
  fold($('#guest-band'));
}

// PUT: /api/trips/1/host  { "memberId": 3 }   방장 넘기기. 넘기면 나는 참여자가 된다
function handOverHost(member) {
  var ask = member.name + ' 님에게 방장을 넘길까요? 날짜 정하기·규칙·사람 내보내기는 이제 ' + member.name + ' 님이 해요.';
  askConfirm(ask, '방장 넘기기').done(function () {
    api('PUT', '/api/trips/' + tripId + '/host', { memberId: member.id }).done(function (res) {
      showToast(member.name + ' 님이 이제 방장이에요.');
      render(res);
    });
  });
}

// 이름·지역 수정은 방장만. 사진 위 단추로 연다
function renderRename(me) {
  $('#btn-rename').prop('hidden', !me.host);
  $('#later-roles').prop('hidden', !me.host || !trip.duo);
  if (!me.host) $('#rename-form').prop('hidden', true);
}

function openRename() {
  $('#rename-title').val(trip.title);
  $('#rename-destination').val(trip.destination || '');
  if (isFolded($('#rename-form'))) unfold($('#rename-form'));
  glideTo($('#rename-form'));
  $('#rename-title').trigger('focus');
}

// PUT: /api/trips/1  { "title": "강릉 2박 3일", "destination": "강릉" }
function saveRename(e) {
  e.preventDefault();
  var body = { title: $('#rename-title').val().trim(), destination: $('#rename-destination').val().trim() || null };
  api('PUT', '/api/trips/' + tripId, body)
    .done(function () {
      fold($('#rename-form'));
      showToast('방 이름·지역을 바꿨어요.');
      reloadSmoothly();   // 머리 줄·사진(지역)까지 다시
    });
}

// DELETE: /api/trips/1   방장만. 되돌릴 수 없으니 무엇이 사라지는지 적어 한 번 더 묻는다
function deleteTrip() {
  var ask = '"' + trip.title + '" 방을 삭제할까요? 모두의 설문·역할·숙소·메모·정산이 함께 사라지고 되돌릴 수 없어요.';
  // 돈 기록까지 사라지면 누가 얼마 보냈는지 다시 볼 곳이 없다
  var left = boards && !(boards.settle.dues && boards.settle.dues.pending) ? boards.settle.transfers.length : 0;
  if (left) ask += ' 아직 안 끝난 송금이 ' + left + '건 있어요.';
  if (boards && boards.settle.dues) ask += ' 누가 회비를 냈는지 적은 것도 사라져요.';
  askConfirm(ask, '방 삭제', true).done(function () {
    api('DELETE', '/api/trips/' + tripId)
      .done(function () { goWithToast('/', '방을 삭제했어요.'); })
      .fail(function (xhr) { if (xhr.status === 409) showToast(MONEY_LEFT); });
  });
}

// POST: /api/trips/1/invite-code   옛 링크는 더는 안 열린다. 새 링크는 방 사람에게 다시 보내야 해서 한 번 묻는다
function renewInvite() {
  var ask = '초대 링크를 새로 만들까요? 지금 링크는 더는 안 열려요. 아직 안 들어온 친구에게는 새 링크를 다시 보내 주세요.';
  askConfirm(ask, '새로 만들기').done(function () {
    api('POST', '/api/trips/' + tripId + '/invite-code').done(function (res) {
      trip.inviteCode = res.inviteCode;
      $('#invite-link').prop('hidden', true);
      showToast('새 초대 링크를 만들었어요. 옛 링크는 이제 안 열려요.');
    });
  });
}

// 카톡 말고 다른 곳에 붙일 사람에게. 복사가 막힌 브라우저에서는 주소를 보여 주고 직접 복사하게 한다
function copyInviteLink() {
  var url = location.origin + '/join/' + trip.inviteCode;
  copyText(url).then(function () { showToast('초대 링크를 복사했어요.'); }, function () {
    $('#invite-link').val(url).prop('hidden', false).trigger('focus');
    showToast('복사가 막혀 있어요. 주소를 길게 눌러 복사해 주세요.');
  });
}

// DELETE: /api/trips/1/members/7   방장이 뺀다. 설문·숙소 표·장보기 맡은 것도 같이 빠진다
function removeMember(member) {
  var started = tripPhase() === 'during' || tripPhase() === 'after';
  var share = ' 1인 금액은 남은 사람끼리 다시 나눠요.';
  if (trip.rules.refundNoShow === false) share += ' 예약금은 안 돌려주기로 해서 숙소 몫은 남아요.';
  if (started) share = ' 지금까지 쓴 돈의 몫은 정산에 남아요(떠난 다음 날부터 들어온 사람은 빼고).';
  var ask = member.name + ' 님을 방에서 내보낼까요? 설문·숙소 표·챙기기로 한 것이 같이 빠져요.' + share
    + ' 보내 둔 정산 링크는 안 열리니 정산은 다시 보내 주세요.'
    + ' 이름을 바꿔 다시 들어올까 걱정되면 초대 링크도 새로 만들어 주세요.';
  askConfirm(ask, '내보내기', true).done(function () {
    api('DELETE', '/api/trips/' + tripId + '/members/' + member.id).done(function () {
      showToast(member.name + ' 님을 내보냈어요.');
      reloadSmoothly();
    }).fail(function (xhr) {
      if (xhr.status === 409) {
        showToast(member.name + ' 님이 보낼 돈과 걷은 회비를 다 정리한 뒤에 내보낼 수 있어요.' + DUES_LATER);
      }
    });
  });
}

// 방장이 단톡에 보내는 "N명 콕 찌르기". 사람마다 남은 것만 적고 끝에 그 화면 주소를 붙인다.
// 받은 사람은 무엇을 할지 묻지 않고 링크 한 번에 그 화면으로 간다
var bringList = '';       // 누가 무엇을 챙기는지 한 줄. 전날 알림에 쓴다
var remindPeople = null;  // 다른 탭 값을 읽기 전이면 null(그때는 설문만 알린다)
// 화면 주소마다 단톡 글에 적을 이름, 서버 콕 종류(Nudge.Kind), 남은 일이 그것뿐일 때 단추에 적을 까닭.
// 단톡 글의 주소도 이 순서(설문 → 숙소 → 장보기 → 회비 → 정산)로 적는다
var REMINDS = {
  '/survey': { page: '설문', kind: 'SURVEY', reason: '설문 안 한 ' },
  '/stays': { page: '숙소 표', kind: 'VOTE', reason: '투표 안 한 ' },
  '/shopping': { page: '메모', kind: 'SHOPPING', reason: '장 본 돈 안 적은 ' },
  '': { page: '회비', kind: 'DUES', reason: '회비 안 낸 ' },
  '/receipt': { page: '정산', kind: 'SETTLE', reason: '송금 남은 ' }
};

function remindList(stays, items, settle) {
  var chosen = stays.some(function (stay) { return stay.chosen; });
  var dues = settle.dues;
  var transfers = dues && dues.pending ? [] : settle.transfers;  // 회비 걷는 중에는 정산 줄이 아직 없다
  var started = tripPhase() === 'during' || tripPhase() === 'after';  // 떠난 뒤 설문·숙소 표는 지난 일이다
  var people = [];
  trip.members.forEach(function (member) {
    // 방장 자기 자신은 뺀다. 안 빼면 혼자인 방에서 "1명 콕 찌르기"가 뜬다.
    // 이름만 넣은 사람은 앱을 안 열어서 알려도 못 본다
    if (member.id === trip.meId || member.nameOnly) return;
    var todo = [];
    if (!started && !member.surveyDone && !trip.duo) todo.push({ text: '설문 1분', href: '/survey' });
    var voted = stays.some(function (stay) { return stay.voterIds.indexOf(member.id) >= 0; });
    if (!started && stays.length && !chosen && !voted) todo.push({ text: '숙소 한 표', href: '/stays' });
    var shoppingOver = isoDate(new Date()) >= trip.endDate;  // 장을 보기도 전에 쓴 돈을 적으라고 하지 않는다
    var unwritten = shoppingOver && items.some(function (i) {
      return i.buyerId === member.id && !i.bring && !i.amount;
    });
    if (unwritten && !wroteFood(settle, member.id)) {
      todo.push({ text: '장보기 쓴 돈 적기', href: '/shopping' });
    }
    if (dues && dues.pending && dues.left[member.id]) {
      todo.push({ text: '회비 ' + won(dues.left[member.id]), href: '' });
    }
    var owe = transfers.filter(function (t) { return t.fromId === member.id; })
      .reduce(function (sum, t) { return sum + t.amount; }, 0);
    if (owe) todo.push({ text: '정산 ' + won(owe) + ' 보내기', href: '/receipt' });
    if (todo.length) people.push({ id: member.id, name: member.name, todo: todo });
  });
  return people;
}

// 남은 일이 한 가지면 무엇 때문인지 단추에 적는다. 예) "회비 안 낸 3명 콕 찌르기"
function remindLabel() {
  var first = remindPeople[0].todo[0].href;
  var onlyOne = remindPeople.every(function (person) {
    return person.todo.every(function (todo) { return todo.href === first; });
  });
  return (onlyOne ? REMINDS[first].reason : '') + remindPeople.length + '명 콕 찌르기';
}

// 설문 알리기 단추가 이미 있으면 그 단추가 같은 글을 보낸다. 없을 때만 방장에게 하나 더
function renderRemindButton() {
  var actions = $('#next-actions');
  actions.find('.remind-all').remove();
  if (tripPhase() === 'during') return;  // 놀러 가 있는 동안에는 재촉하지 않는다
  if (!findMe(trip).host || !remindPeople || !remindPeople.length || actions.find('.remind').length) return;
  actions.append($('<button type="button" class="btn remind-all">')
    .text(remindLabel()).click(sendReminder));
}

function sendReminder() {
  var people = remindPeople || trip.members.filter(function (m) { return !m.surveyDone && !m.nameOnly; })
    .map(function (m) { return { id: m.id, name: m.name, todo: [{ text: '설문 1분', href: '/survey' }] }; });
  if (!people.length) {
    showToast('다들 할 일을 끝냈어요.');
    return;
  }
  var lines = ['[' + trip.title + '] 남은 것만 콕 집어 알려요'];
  var used = {};
  people.forEach(function (person) {
    lines.push(person.name + ': ' + person.todo.map(function (t) { return t.text; }).join(' · '));
    person.todo.forEach(function (t) { used[t.href] = true; });
  });
  lines.push('');
  Object.keys(REMINDS).filter(function (href) { return used[href]; }).forEach(function (href) {
    lines.push(REMINDS[href].page + ' → ' + location.origin + '/trips/' + tripId + href);
  });
  // 앱 안 콕은 할 일마다, 카톡은 사람마다 첫 할 일로 하나만. 단톡 글은 띠 단추로
  var groupByKind = {};
  people.forEach(function (person) {
    person.todo.forEach(function (t, i) {
      var kind = REMINDS[t.href].kind;
      var group = groupByKind[kind] = groupByKind[kind] || { kind: kind, ids: [], appOnlyIds: [] };
      group.ids.push(person.id);
      if (i > 0) group.appOnlyIds.push(person.id);
    });
  });
  sendNudges(tripId, Object.values(groupByKind), lines.join('\n'));
}

$(function () {
  $('#btn-invite').click(function () { sendInvite(trip); });
  $('#btn-copy-invite').click(copyInviteLink);
  $('#renew-invite').click(renewInvite);
  $('#btn-rename').click(openRename);
  $('#later-roles').click(function () {
    fold($('#rename-form'));
    saveDuo(false);
  });
  $('#rename-cancel').click(function () { fold($('#rename-form')); });
  $('#rename-form').on('submit', saveRename);
  $('#btn-delete-trip').click(deleteTrip);
  $('#guest-link').click(function () { rememberReturnPath(location.pathname); });
  $('#guest-band-close').click(closeGuestBand);
  $('#draw-less').click(function () { roomCount--; renderRoomDraw(); });
  $('#draw-more').click(function () { roomCount++; renderRoomDraw(); });
  $('#later-draw, #btn-draw-again').click(openRoomDraw);
  $('#btn-draw').click(runRoomDraw);
  $('#btn-draw-share').click(shareRoomDraw);
  // 칸을 누르면 링크 전체가 골라져 바로 복사할 수 있게
  $('#invite-link').on('focus', function () { this.select(); });
  loadRoom().done(function (res) {
    render(res);
    listen(tripId, function (changed) {
      // 방장이 방을 지웠으면 다른 사람 화면은 첫 화면으로(머문 채로 404 를 보지 않게)
      if (changed === 'deleted') goWithToast('/', '방장이 이 방을 삭제했어요.');
      else loadRoom().done(render);
    });
  });
});
