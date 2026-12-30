// 로그인: 카카오 하나. 로그인 뒤 돌아갈 곳(next)을 맡겨 두고 카카오로 간다
var next = safeReturnPath(new URLSearchParams(location.search).get('next'));

$(function () {
  // GET: /api/auth/options  -> { "kakao": true }  키가 없는 서버면 단추 대신 안내를 보인다
  api('GET', '/api/auth/options').done(function (options) {
    $('#btn-kakao').prop('hidden', !options.kakao);
    $('#kakao-off').prop('hidden', options.kakao);
  }).fail(function () { showToast('지금 연결이 안 돼요. 잠시 뒤 새로 고쳐 주세요.'); });

  // 카카오에서 취소하고 돌아온 화면(?error)에는 next 가 없다. 처음에 맡긴 초대 방 주소를 '/' 로 덮지 않는다
  var cancelled = new URLSearchParams(location.search).has('error');
  $('#btn-kakao').click(function () { if (!cancelled) rememberReturnPath(next); });

  $('.stage-toggle').click(function () { stopStage(!stopped); });
  $(window).on('resize', drawTabLine);
  document.fonts.ready.then(drawTabLine);   // 글꼴이 늦게 오면 탭 폭이 바뀐다
  playStage();
  if (REDUCE_MOTION) stopStage(true);   // 움직임을 끈 기기는 첫 화면에 멈춰 있고 ▶ 를 누르면 돈다
});

// ---- 왼쪽 장면(휴대폰은 위): 친구 여섯이 방 하나에서 날짜, 역할, 숙소, 정산을 차례로 정하는 모습을 되풀이한다.
// 화면은 login.html 에 실제 방과 같은 클래스로 그려 두었다. 여기서는 손가락을 옮겨 누르고 바뀌는 값만 넣는다. 서버는 부르지 않는다.
// 이름은 지어냈고 금액은 실제 방에 똑같이 적어 나온 값이다 ----

var PEOPLE = 6;
var TICK_MS = 50;
var TAB_SPACE = 6;       // 위에 붙는 탭 줄 아래에 남길 자리
var BOTTOM_SPACE = 4;    // 보여 줄 것 아래에 남길 자리
var TOAST_SPACE = 72;    // 알림이 뜰 때는 더 남긴다
// 친구마다 되는 날. 여행 첫날(금요일)에서 며칠 떨어졌는지. 서연과 준호는 장면에서 고른다
var PICKED = {
  '민지': [-7, -6, 0, 1, 2],
  '하은': [-7, -6, -5, 0, 1, 2, 7, 8],
  '태윤': [-6, -5, 0, 1, 2, 15, 16],
  '지원': [0, 1, 2, 7, 8, 9]
};
// 추천 결과와 까닭
var ROLES = [
  { name: '서연', role: '총무·일정', reason: '계획형이라서, 하고 싶다고 해서' },
  { name: '준호', role: '운전', reason: '차가 있어서' },
  { name: '태윤', role: '운전', reason: '차가 있어서' }
];
var SENDERS = ['하은', '준호', '태윤', '지원'];   // 민지 다음에 서연에게 보내는 친구들

var stage = $('.login-stage');
var view = stage.find('.stage-scroll');
var stopped = false;
var friday = tripFriday();

async function playStage() {
  fillTrip();
  var firstScreen = view.html();
  while (true) {
    await playDates();
    await playRoles();
    await playStays();
    await playSettle();
    await closeWindow();
    view.html(firstScreen).scrollTop(0);
    drawTabLine();   // 그사이 창 폭이 바뀌었을 수 있다
  }
}

// 두 주 뒤부터 보아, 일요일까지 한 달 안에 드는 첫 금요일. 언제 열어도 달력 한 장에 여행이 다 보인다
function tripFriday() {
  var day = addDays(isoDate(today()), 14);
  while (weekday(day) !== 5 || day.slice(0, 7) !== addDays(day, 2).slice(0, 7)) day = addDays(day, 1);
  return day;
}

function weekday(date) {
  return new Date(date + 'T00:00:00').getDay();
}

// 오늘에 맞춰 날짜를 채운다. 달력은 실제 방의 것(dates.js)을 그대로 그린다
function fillTrip() {
  var available = {};
  $.each(PICKED, function (name, days) {
    days.forEach(function (day) {
      var date = addDays(friday, day);
      available[date] = (available[date] || []).concat(name);
    });
  });
  var mine = PICKED['민지'].map(function (day) { return addDays(friday, day); });
  var month = new Date(Number(friday.slice(0, 4)), Number(friday.slice(5, 7)) - 1, 1);
  availabilityCalendar(view.find('.stage-calendar').data('shown-month', month),
    { mine: new Set(mine), available: available, total: PEOPLE, editable: true, onChange: $.noop });

  var period = formatPeriod(friday, addDays(friday, 2));   // 1월 15일(금) ~ 17일(일) · 2박 3일
  view.find('.stage-days').text(period.split(' · ')[0]);
  view.find('.stage-trip').text('강릉 · ' + period + ' · 6명');
  view.find('.stage-count-for').text(period + ' · 6명으로 셈했어요');
  view.find('.dday').text(coverLine('강릉', friday));
  changeTab('개요');
}

// 1. 날짜: 창이 열리면 서연은 하루씩, 준호는 한 번에 고르고 민지가 정한다
async function playDates() {
  setTitle('언제 갈까?', '여기서 정해요');
  await openWindow();
  await wait(600);
  await press('민지', view.find('.stage-next .btn'));
  // 달력과 추천 줄이 한눈에 들어오게 한 번만 굴린다. 창이 낮으면 서연이 누를 줄까지만
  await scrollView(Math.min(topToSee(view.find('.best-date .btn')), topOf(tripDay(0))));

  await pickThreeDays();
  rollText(view.find('.stage-answered'), '5/6명 답함');
  rollText(view.find('.stage-who'), '6명 중 5명 (준호 안 됨)');
  await pickWeekends();
  rollText(view.find('.stage-answered'), '6/6명 답함');
  rollText(view.find('.stage-who'), '6명 모두 돼요');
  await wait(1100);

  await press('민지', view.find('.best-date .btn'));
  await scrollToBox();
  say('날짜를 정했어요.');
  rollText(view.find('.stage-when'), view.find('.stage-trip').text());
  view.find('.dday').prop('hidden', false);
  view.find('.stage-dates').prop('hidden', true);
  rollText(view.find('.stage-next h2'), '묵을 곳을 골라요');
  rollText(view.find('.stage-next p.muted'), '마음에 드는 숙소 링크를 붙여 넣으면 1인당 얼마인지 나와요.');
  rollText(view.find('.stage-next .btn'), '숙소 고르기');
  rollText(view.find('.stage-next .progress-fold'), '✓ 초대·설문·날짜·규칙 끝냈어요');
  view.find('.stage-next .progress-row').first().prop('hidden', true);
  await wait(1200);
}

// 여행 첫날부터 몇째 날의 달력 칸
function tripDay(i) {
  return view.find('.cal-day[data-date="' + addDays(friday, i) + '"]');
}

async function pickThreeDays() {
  for (var i = 0; i < 3; i++) {
    var cell = tripDay(i);
    await press('서연', cell, i ? 240 : 600);
    addPick(cell);
  }
}

async function pickWeekends() {
  await press('준호', view.find('.cal-weekend'));
  var cells = view.find('.cal-day:not(:disabled)').filter(function () {
    return [5, 6, 0].indexOf(weekday($(this).data('date'))) >= 0;
  });
  for (var i = 0; i < cells.length; i++) {
    addPick(cells.eq(i));
    await wait(TICK_MS);
  }
}

// 되는 사람이 하나 늘었다. 달력을 다시 그리지 않고 그 칸의 숫자와 진하기만 바꿔야 물드는 것이 보인다
function addPick(cell) {
  var count = Number(cell.find('small').text()) + 1;
  cell.find('small').remove();
  cell.append($('<small>').text(count)).attr('data-heat', Math.ceil(count / PEOPLE * HEAT_LEVELS));
}

// 2. 역할: 설문으로 추천받으면 카드가 제자리로 가고 교통비가 나온다
async function playRoles() {
  await openTab('역할');
  setTitle('운전 누가 해?', '여기서 정해요');
  await wait(400);
  var recommend = view.find('.stage-recommend');
  await press('민지', recommend);
  recommend.text('계산 중…');
  await wait(800);
  recommend.text('결과 카드 공유하기');
  moveCards(giveRoles);
  await wait(1900);

  view.find('.stage-travel').prop('hidden', false);
  await scrollToBox(view.find('.stage-travel'));
  await wait(1800);
}

function giveRoles() {
  ROLES.forEach(function (it) {
    var column = view.find('.column[data-role="' + it.role + '"]');
    var card = view.find('.card[data-name="' + it.name + '"]').addClass('moved');
    card.find('.member-card').append($('<p class="muted small">').text(it.reason));
    column.removeClass('empty-required').find('ul').append(card);
    column.find('.take-role').prop('hidden', true);
    var seats = column.find('.stage-count');
    seats.text(column.find('.card').length + seats.text().slice(1));   // 0/2 -> 1/2 -> 2/2
  });
}

// 바꾸기 전 자리에서 새 자리까지 미끄러지게 한다. 남은 카드도 빈자리로 같이 움직인다
function moveCards(change) {
  var cards = view.find('.column .card');
  var before = cards.get().map(function (card) { return card.getBoundingClientRect(); });
  change();
  if (REDUCE_MOTION) return;
  cards.each(function (i) {
    var from = before[i];
    var to = this.getBoundingClientRect();
    var start = 'translate(' + (from.left - to.left) + 'px, ' + (from.top - to.top) + 'px)';
    // 옮겨 간 칸이 더 넓다. 크기도 같이 바꿔야 떠날 때 옆 카드를 덮지 않는다
    this.animate([{ transform: start, width: from.width + 'px', height: from.height + 'px' },
      { transform: 'none', width: to.width + 'px', height: to.height + 'px' }],
      { duration: 600, delay: i * 60, easing: MOVE_EASE, fill: 'backwards' });
  });
}

// 3. 숙소: 셋이 같은 곳에 투표하고 민지가 정한다
async function playStays() {
  await openTab('숙소');
  setTitle('숙소 어디로 해?', '여기서 정해요');
  await wait(400);
  var best = view.find('.stay.best');
  var vote = best.find('.btn');
  var voters = best.find('.stage-voters');
  await press('서연', vote);
  rollText(voters, '2표 · 하은, 서연');
  await press('준호', vote);
  rollText(voters, '3표 · 하은, 서연, 준호');
  await press('민지', vote);
  rollText(voters, '4표 · 하은, 서연, 준호, 민지');
  vote.addClass('primary').text('내 표 ✓');
  view.find('.stage-votes').text('3곳 · 내 표 1/1');
  await wait(600);

  await press('민지', best.find('.stay-actions .link'));
  view.find('.stay-list').addClass('chosen');   // 투표 단추와 숙소 추가는 여기서 사라진다
  view.find('.stage-add').prop('hidden', true);
  rollText(best.find('.rank'), '여기로 정했어요 · 우리 취향 1위');
  voters.text('하은, 서연, 준호, 민지 투표');
  view.find('.stage-votes').text('3곳');
  say('숙소를 정했어요. 투표는 여기까지예요.');
  await wait(1500);
}

// 4. 정산: 하은이 영수증을 올리면 금액이 다시 나오고, 모두 보내면 끝난다
async function playSettle() {
  await openTab('정산');
  setTitle('얼마 보내면 돼?', '바로 나와요');
  await wait(1000);
  await uploadReceipt();
  await scrollToBox();
  showSettled();
  await wait(1500);

  await press('민지', view.find('.settle-done'));
  await sendMoney();
  view.find('.stage-paper').prop('hidden', false).find('.receipt').addClass('printing');
  await scrollToBox(view.find('.stage-paper'));
  await wait(2300);
  await scrollUntilSeen(view.find('.receipt .r-note'));   // 휴대폰은 창이 낮아 내 몫까지 마저 내린다
  await wait(2000);
}

async function uploadReceipt() {
  var photo = view.find('.stage-photo');
  await scrollToBox(view.find('.settle-form'));
  await press('하은', photo);
  photo.text('사진 읽는 중…');
  await wait(900);
  photo.text('영수증 사진');
  view.find('.stage-read').prop('hidden', false);
  var save = view.find('.stage-read .btn');
  await scrollUntilSeen(save, TOAST_SPACE);
  say('164,000원 읽었어요. 맞으면 "저장"을 눌러 주세요.');
  await wait(900);
  await press('하은', save);
  view.find('.stage-read').prop('hidden', true);
  var line = $('<li class="between">').append($('<span>').text('하은 · 식비 · 조개구이'), $('<span>').text('164,000원'));
  view.find('.settle-lines').prepend(line);
  say('식비 164,000원 저장했어요.');
  await wait(700);
}

// 조개구이 164,000원까지 넣은 셈
function showSettled() {
  rollText(view.find('.stage-total'), '모두 1,024,150원');
  rollText(view.find('.stage-mine'), '나는 154,900원 보내면 돼요');
  rollText(view.find('.stage-share'), '188,392원');
  rollText(view.find('.stage-rest-won'), '+ 8원');
  rollText(view.find('.settle-amount'), '154,900원');
  rollText(view.find('.kind-names .FOOD'), '식비 388,150원');
  view.find('.kind-bar .FOOD').css('flex-grow', 388150);
}

// 내 줄이 빠지고 다른 친구들도 저마다 보내면 정산이 끝난다
async function sendMoney() {
  var row = view.find('.settle-row');
  leave(row, function () { row.prop('hidden', true); });
  say('민지 → 서연 송금 끝! 목록에서 뺐어요.');
  rollText(view.find('.stage-mine'), '나는 더 보내거나 받을 돈이 없어요');
  view.find('.stage-rest').text('보낸 돈(회비 포함)');
  rollText(view.find('.stage-rest-won'), '- 154,900원');
  await wait(600);

  var others = view.find('.stage-others');
  for (var i = 0; i < SENDERS.length; i++) {
    await wait(700);
    say(SENDERS[i] + ' → 서연 송금 끝!');
    var left = SENDERS.length - 1 - i;
    if (left) rollText(others, '다른 친구 송금 ' + left + '건 더 보기');
  }
  await wait(700);
  stage.find('.toast').prop('hidden', true);   // 끝났다는 글을 가리지 않게
  others.prop('hidden', true).next().prop('hidden', false);
  await wait(1300);
}

// ---- 장면을 움직이는 도구 ----

// 멈춤을 눌렀거나 다른 탭을 보는 동안에는 시간이 안 간다
function wait(ms) {
  return new Promise(function (done) {
    var left = ms;
    var timer = setInterval(function () {
      if (stopped || document.hidden) return;
      left -= TICK_MS;
      if (left > 0) return;
      clearInterval(timer);
      done();
    }, TICK_MS);
  });
}

// 저절로 움직이는 것은 누구나 멈출 수 있어야 한다(WCAG 2.2.2). 돌던 움직임도 그 자리에 선다
function stopStage(stop) {
  stopped = stop;
  $('.stage-toggle').toggleClass('paused', stop).attr('aria-label', stop ? '움직임 재생' : '움직임 멈추기');
  stage.find('.stage-show')[0].getAnimations({ subtree: true }).forEach(function (motion) {
    if (stop && motion.playState === 'running') motion.pause();
    if (!stop && motion.playState === 'paused') motion.play();
  });
}

// 가운데에서 로고가 그려지고, 창 왼쪽 위 로고 자리로 줄어들며 창이 열린다
async function openWindow() {
  if (REDUCE_MOTION) return;
  stage.removeClass('open').addClass('drawing');
  await wait(1400);
  var logo = stage.find('.stage-logo')[0];
  var from = logo.getBoundingClientRect();
  var to = view.find('.stage-top img')[0].getBoundingClientRect();
  var land = { opacity: 0 };   // 휴대폰 창에는 로고 줄이 없어 그 자리에서 사라진다
  if (to.width) {
    land = { transform: 'translate(' + (to.left - from.left) + 'px, ' + (to.top - from.top) + 'px) scale('
      + to.width / from.width + ')' };
  }
  stage.addClass('open');
  await logo.animate([{}, land], { duration: 700, easing: MOVE_EASE, fill: 'forwards' }).finished;
  stage.removeClass('drawing');
  logo.getAnimations().forEach(function (motion) { motion.cancel(); });
}

async function closeWindow() {
  stage.find('.stage-hand').removeClass('on');
  if (REDUCE_MOTION) return;
  stage.removeClass('open');
  await wait(600);
}

function setTitle(question, answer) {
  var lines = stage.find('.stage-title span');
  rollText(lines.eq(0), question);
  rollText(lines.eq(1), answer);
}

async function openTab(name) {
  await scrollToBox();
  await press('민지', findTab(name));
  changeTab(name);
  await wait(400);
}

function findTab(name) {
  return view.find('.tab').filter(function () { return $(this).text() === name; });
}

function changeTab(name) {
  view.find('.tab').removeClass('active');
  findTab(name).addClass('active');
  drawTabLine();
  view.find('.stage-page').prop('hidden', true).filter('[data-tab="' + name + '"]').prop('hidden', false);
}

function drawTabLine() {
  var tab = view.find('.tab.active');
  view.find('.stage-line').css({ width: tab.outerWidth(), transform: 'translateX(' + tab[0].offsetLeft + 'px)' });
}

// 그 상자가 탭 줄 바로 밑에 오게. 안 주면 맨 위로
function scrollToBox(box) {
  return scrollView(box ? topOf(box) : 0);
}

function topOf(box) {
  var top = view.scrollTop() + box.offset().top - tabBottom() - TAB_SPACE;
  return top > lowestTop() ? rowTop(top) : top;
}

// 그 자리가 아래에서 잘리지 않게 모자란 만큼만
function scrollUntilSeen(target, space) {
  return scrollView(topToSee(target, space));
}

function topToSee(target, space) {
  var bottom = target[0].getBoundingClientRect().bottom + (space || BOTTOM_SPACE);
  var below = bottom - view[0].getBoundingClientRect().bottom;
  var least = view.scrollTop() + below;
  return below > 0 ? Math.max(least, rowTop(least)) : view.scrollTop();
}

function lowestTop() {
  return view[0].scrollHeight - view[0].clientHeight;
}

function tabBottom() {
  return view.offset().top + view.find('.tabs').outerHeight();
}

// 탭 줄에 글이 반쯤 걸린 채 서지 않게, least 만큼 내려간 뒤 처음 오는 줄의 머리에 맞춘다. 더 내려갈 데가 없으면 그 앞 줄
function rowTop(least) {
  var page = view.find('.stage-page:visible');
  var tops = page.add(page.find('h2, h3, p, li, img, .btn, .cal-head, .cal-week, .cal-day')).filter(':visible').get()
    .map(function (row) { return view.scrollTop() + $(row).offset().top - tabBottom() - 4; })
    .filter(function (top) { return top <= lowestTop(); })
    .sort(function (a, b) { return a - b; });
  return tops.find(function (top) { return top >= least; }) || tops.pop() || 0;
}

// 창 안만 굴린다(scrollIntoView 는 바깥 페이지까지 굴린다). 손가락이 엉뚱한 글 위에 남지 않게 먼저 치운다
async function scrollView(top) {
  top = Math.min(top, lowestTop());
  if (Math.abs(top - view.scrollTop()) < 2) return;
  stage.find('.stage-hand').removeClass('on');
  view[0].scrollTo({ top: top, behavior: SCROLL_BEHAVIOR });
  await wait(600);
}

// 그 사람의 손가락을 옮겨 누른다
async function press(name, target, moveMs) {
  await scrollUntilSeen(target);
  var frame = view[0].getBoundingClientRect();
  var box = target[0].getBoundingClientRect();
  var hand = stage.find('.stage-hand[data-name="' + name + '"]');
  var handLeft = box.left - frame.left + box.width * 0.5;
  var handTop = box.top - frame.top + box.height * 0.55;
  var turn = (hand.data('turn') || 0) + 1;
  moveMs = moveMs || 600;
  hand.data('turn', turn).addClass('on').toggleClass('left', handLeft > frame.width - 80)
    .css({ transform: 'translate(' + handLeft + 'px, ' + handTop + 'px)', transitionDuration: moveMs + 'ms, 200ms' });
  await wait(moveMs + 50);
  restartAnimation(hand[0], 'press');
  target.addClass('pressed');
  await wait(150);
  target.removeClass('pressed');
  // 이어서 또 누르지 않으면 사라진다. 다음 친구의 손가락과 겹치지 않고 글도 안 가린다
  wait(250).then(function () { if (hand.data('turn') === turn) hand.removeClass('on'); });
}

// 실제 방처럼 창 아래에 잠깐 뜨는 알림
function say(message) {
  var toast = stage.find('.toast').removeClass('closing').prop('hidden', true).text(message);
  void toast[0].offsetWidth;   // 앞 알림이 떠 있어도 다시 올라오며 뜨게
  toast.prop('hidden', false);
  wait(2200).then(function () {
    if (toast.text() === message) leave(toast, function () { toast.prop('hidden', true); });
  });
}
