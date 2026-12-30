// 첫 화면: 로그인했으면 "내 여행방", 첫 화면 휴대폰 장면 재생, 스크롤 등장
var wait = function (ms) { return new Promise(function (r) { setTimeout(r, ms); }); };

// 로그인하고 첫 화면에 오면 방마다 "내가 아직 안 한 일"을 먼저 보여 주고, 누르면 그 일로 바로 간다.
// 알림을 보내는 대신 들어온 김에 하게 한다
var MY_TODO = {
  invite: { label: '친구 부르기', path: '' },
  survey: { label: '내 설문 (1분)', path: '/survey' },
  dates: { label: '되는 날 누르기', path: '#dates-card' }
};

var BADGE_MAX = 9; // 머리 가방 단추 배지에 적는 가장 큰 수

// 사진 위 알약에 넣을 짧은 날짜 말(방 머리의 coverLine() 은 길어서 카드에 안 들어간다)
function shortDday(startDate, endDate) {
  if (!startDate) return '날짜 미정';
  var toStart = daysFromToday(startDate);
  if (toStart > 0) return 'D-' + toStart;
  if (toStart === 0) return 'D-DAY';
  return daysFromToday(endDate || startDate) >= 0 ? '여행 중' : '다녀왔어요';
}

// GET: /api/me/trips  -> [{ "id": 1, "title": "강릉 동기모임", "destination": "강릉", "startDate": "2027-01-15",
//                           "memberId": 7, "memberCount": 6, "surveyDone": 3, "host": true, "todo": ["survey"] }]
// 할 일 있는 방을 앞에 둔다(들어온 김에 바로 하게).
// api() 는 401 이면 로그인 화면으로 보낸다. 첫 화면은 그사이 로그인이 풀려도 그대로 보여야 해서 $.ajax 를 직접 쓴다
var TRIPS_SHOWN = 3;
function loadMyTrips() {
  if ($('body').data('logged-in') !== true) return;
  bindMenu($('#header-trips'), $('#my-trips'));
  loadMyName();
  $.ajax({ url: '/api/me/trips', type: 'GET' }).done(function (trips) {
    // 방 화면 메뉴 "내 여행방 모두 보기"로 왔을 때. 목록을 받고 열어야 창이 열린 채로 늘어나지 않는다
    if (location.hash === '#my-trips' && $('#my-trips').prop('hidden')) $('#header-trips').trigger('click');
    var list = $('#trip-list').empty();
    if (!trips.length) {
      $('#my-trips-empty').prop('hidden', false);
      return;
    }
    // 할 일 수를 다 더하면 방이 많을 때 "39"처럼 큰 수가 떠 겁부터 난다. 들어가 볼 방이 몇 개인지만 센다
    var todoRooms = 0;
    var sorted = trips.slice().sort(function (a, b) { return (b.todo || []).length - (a.todo || []).length; });
    sorted.forEach(function (trip) {
      if ((trip.todo || []).length) todoRooms++;
      $('<li>').append(tripCard(trip)).appendTo(list);
    });
    foldTrips(list);
    bindTidy(sorted);
    $('#my-trips-todo').text(todoRooms ? '할 일 있는 방 ' + todoRooms : '').prop('hidden', !todoRooms);
    $('#my-trips-clear').prop('hidden', todoRooms > 0);
    // 머리 배지는 두 자리를 넘지 않게(알림 배지처럼 9 넘으면 9+)
    $('#header-trips-count').text(todoRooms > BADGE_MAX ? BADGE_MAX + '+' : todoRooms).prop('hidden', !todoRooms);
    $('#header-trips').attr('aria-label', todoRooms ? '내 여행방, 할 일 있는 방 ' + todoRooms + '개' : '내 여행방');
  }).fail(function () {
    $('#trip-list').children().text('목록을 못 불러왔어요. 새로 고쳐 주세요.');
  });
}

// 방이 많으면 창이 목록으로 꽉 찬다. 앞의 셋(할 일 있는 방이 먼저)만 두고 나머지는 "더 보기"로 펼친다.
// 창을 닫았다 다시 열면 처음처럼 셋만 보인다(한 번 펼쳤다고 다음에도 긴 목록이면 찾기 어렵다)
function foldTrips(list) {
  var more = list.children().slice(TRIPS_SHOWN);
  if (!more.length) return;
  var moreRow = $('<li class="trip-more">').appendTo(list);
  $('<button type="button" class="btn small block">').text('방 ' + more.length + '개 더 보기')
    .on('click', function () {
      more.prop('hidden', false).addClass('shown-now');
      moreRow.prop('hidden', true);
      more.first().find('a').trigger('focus');   // 자판으로 눌렀을 때 자리를 잃지 않게
    }).appendTo(moreRow);

  var fold = function () {
    more.prop('hidden', true).removeClass('shown-now');
    moreRow.prop('hidden', false);
  };
  fold();
  $('#header-trips').on('click', function () {
    if ($(this).attr('aria-expanded') === 'true') fold();   // 막 열렸을 때만. 닫히는 중에 접으면 창이 줄며 덜컹인다
  });
}

// 방 정리: 고른 방에서 한 번에 나간다. 방이 열 개여도 하나씩 들어가 나가지 않게
function bindTidy(trips) {
  var list = $('#tidy-list');
  var leaveButton = $('#tidy-leave');
  var show = function (tidying) {
    $('#tidy-form').prop('hidden', !tidying);
    $('#trip-list, #trips-tidy').prop('hidden', tidying);
  };
  trips.forEach(function (trip) {
    var alone = trip.memberCount < 2;
    var room = { id: trip.id, title: trip.title, startDate: trip.startDate, memberId: trip.memberId,
      host: trip.host, alone: alone };
    var note = formatPeriod(trip.startDate, trip.endDate) + (alone ? ' · 혼자 있는 방이라 나가면 지워져요' : '');
    $('<li>').append($('<label class="tidy-row">').append(
      $('<input type="checkbox">').data('room', room),
      $('<span>').append($('<span class="strong">').text(trip.title), $('<span class="muted small">').text(note))))
      .appendTo(list);
  });
  $('#trips-tidy').prop('hidden', false).on('click', function () { show(true); });
  $('#tidy-cancel').on('click', function () { show(false); });
  list.on('change', function () {
    var count = list.find(':checked').length;
    leaveButton.prop('disabled', !count).text(count ? count + '개 방에서 나가기' : '나가기');
  });
  $('#tidy-form').on('submit', function (e) {
    e.preventDefault();
    var rooms = list.find(':checked').map(function () { return $(this).data('room'); }).get();
    askConfirm(leaveWarning(rooms), '방 나가기', true).done(function () {
      leaveButton.prop('disabled', true).text('나가는 중…');
      leaveRooms(rooms);
    });
  });
}

// 하나가 막혀도 나머지는 나간다. 막힌 방은 이름과 까닭을 알린다
function leaveRooms(rooms) {
  var blocked = [];
  var moneyLeft = false;
  var calls = rooms.map(function (room) {
    return leaveRoom(room).then(null, function (xhr) {
      blocked.push(room.title);
      if (xhr.status === 409) moneyLeft = true;
      return $.Deferred().resolve();
    });
  });
  $.when.apply($, calls).done(function () {
    var left = rooms.length - blocked.length;
    var message = left ? '방 ' + left + '개에서 나왔어요.' : '';
    var why = moneyLeft ? MONEY_LEFT : '잠시 뒤에 다시 해 주세요.';
    if (blocked.length) message += ' 못 나간 방: ' + blocked.join(', ') + '. ' + why;
    goWithToast('/', message.trim());
  });
}

// GET: /api/me  -> { "id": 2, "nickname": "민지", "guest": false }
// 공용 PC 에서 남의 이름으로 들어와 있는지 바로 알게 메뉴 맨 아래에 이름을 둔다
function loadMyName() {
  $.ajax({ url: '/api/me', type: 'GET' }).done(function (me) {
    $('#my-name').text(me.nickname + ' 님으로 들어와 있어요');
  });
}

// 방 카드: 소개 페이지의 방 머리처럼 지역 사진 + D-day 알약, 아래 이름·지역·설문, 할 일 한 줄, 오른쪽 단추 하나
function tripCard(trip) {
  var todo = trip.todo || [];
  var first = todo[0] && MY_TODO[todo[0]];
  var photo = tripPhoto(trip.destination, trip.startDate);
  var thumb = $('<span class="trip-thumb">').append(
    photo ? $('<img loading="lazy" width="400" height="200">').attr({ src: photo.src, alt: photo.alt }) : null,
    $('<span class="trip-dday">').text(shortDday(trip.startDate, trip.endDate)));
  // formatPeriod 는 날짜가 없으면 "날짜 미정"
  var meta = [trip.destination || '지역 미정', formatPeriod(trip.startDate, trip.endDate)].join(' · ');
  var surveyPercent = Math.round(100 * trip.surveyDone / trip.memberCount) + '%';
  var survey = $('<div class="trip-survey small">').append(
    $('<span class="bar">').append($('<span class="fill">').css('width', surveyPercent)),
    $('<span class="muted">').text('설문 ' + trip.surveyDone + '/' + trip.memberCount + '명'));
  var hostTag = trip.host ? $('<span class="tag me">').text('방장') : null;
  var todoLabels = todo.map(function (k) { return MY_TODO[k].label; }).join(', ');
  var body = $('<div class="trip-body">').append(
    $('<div class="strong trip-title">').text(trip.title).append(hostTag),
    $('<div class="muted small">').text(meta),
    survey,
    first ? $('<div class="todo-line small">').text('할 일 · ' + todoLabels) : null);
  var button = $('<span class="btn small">').toggleClass('primary', !!first).text(first ? '하러 가기' : '들어가기');
  return $('<a class="trip-card">').toggleClass('has-todo', !!first)
    .attr('href', '/trips/' + trip.id + (first ? first.path : ''))
    .append(thumb, body, button);
}

// 휴대폰 장면: 강릉 여행 계획으로 시끄러운 단톡방. 메시지가 "…"(입력 중) 뒤에 하나씩, 마지막에 방장이 TripMate 링크를 던지고 끝 → 처음부터.
// 앱 화면은 바로 아래 영상 띠와 이야기 절이 보여 주니 여기서는 단톡방만 보인다.
// 화면 밖이면 멈춘다(보지도 않는데 계속 돌지 않게). 움직임 줄이기면 재생하지 않고 결과 화면만 둔다
// 줄마다 똑같이 2초씩 쉬면 초대 카드가 나오기 전에 다들 내려가 버린다. 짧은 말은 짧게 쉰다
var FIRST_LINES = 4;
var TYPING_MS = 450;      // "…"(입력 중)이 떠 있는 시간
var INVITE_READ_MS = 2000; // 초대 카드를 읽을 시간
var ROUND_REST_MS = 4000; // 한 바퀴를 다 보여 주고 처음으로 돌아가기 전 쉬는 시간
function readMs(line) {
  return Math.min(1100, 450 + $(line).find('.bubble').text().length * 30);
}

function playPhone(phone) {
  var visible = true;
  new IntersectionObserver(function (entries) { visible = entries[0].isIntersecting; }).observe(phone);
  var untilVisible = async function () { while (!visible) await wait(300); };

  var chatSteps = phone.querySelectorAll('.chat-scene [data-step]');
  var unread = phone.querySelector('.unread');
  var typing = $('<li class="typing" aria-hidden="true"><i></i><i></i><i></i></li>');

  phone.classList.add('no-anim', 'playing');
  void phone.offsetHeight; // 숨긴 상태를 먼저 그리게 한 뒤 전환을 다시 켠다
  phone.classList.remove('no-anim');
  var firstRound = true;
  (async function loop() {
    for (;;) {
      $(chatSteps).removeClass('shown');
      if (unread) unread.textContent = '5';
      // 첫 바퀴는 앞 네 줄을 바로 띄운다. 들어오자마자 빈 휴대폰이면 고장 난 것처럼 보이고,
      // 말풍선 하나로는 "우리 단톡방 얘기네"가 안 된다
      if (!firstRound) await wait(600);
      for (var i = 0; i < chatSteps.length; i++) {
        await untilVisible();
        if (firstRound && i < FIRST_LINES) await showFirstLine(chatSteps[i], i);
        else await showChatLine(chatSteps[i], typing, unread);
      }
      await wait(ROUND_REST_MS);
      firstRound = false;
    }
  })();
}

// 첫 바퀴 앞 네 줄은 바로 띄운다. 넷째 줄 뒤에는 읽을 틈을 두고 다음 말로
async function showFirstLine(line, index) {
  line.classList.add('shown');
  await wait(index < FIRST_LINES - 1 ? 250 : readMs(line));
}

async function showChatLine(line, typing, unread) {
  var mine = line.classList.contains('mine');
  // "…"(입력 중)은 남이 쓸 때만. 내가 보내는 링크는 바로 붙는다
  if (!mine) {
    typing.insertBefore(line);
    await wait(TYPING_MS);
    typing.detach();
  }
  line.classList.add('shown');
  // 카톡처럼 친구들이 읽을 때마다 노란 숫자가 줄어든다(5 → 1). 다 읽기 전에 서연이 답한다
  if (mine && unread) readOneByOne(unread, [4, 3, 2, 1]);
  await wait(mine ? INVITE_READ_MS : readMs(line));
}

// 히어로에 마우스를 올리면 휴대폰이 마우스 쪽으로 아주 조금(최대 4도) 기운다. 손에 반응한다는 느낌만 주고 읽기를 방해하지 않게 작게.
// 마우스가 있는 기기에서만. 프레임마다 한 번만 바꿔(requestAnimationFrame) 마우스를 빨리 움직여도 버벅이지 않게
function tiltPhone(phone) {
  if (!window.matchMedia('(hover: hover)').matches) return;
  var hero = phone.closest('.hero');
  var frame = null;
  hero.addEventListener('pointermove', function (e) {
    if (frame) return;
    frame = requestAnimationFrame(function () {
      var box = hero.getBoundingClientRect();
      var offsetX = (e.clientX - box.left) / box.width - 0.5;
      var offsetY = (e.clientY - box.top) / box.height - 0.5;
      var rotateY = 'rotateY(' + (offsetX * 8).toFixed(2) + 'deg)';
      var rotateX = 'rotateX(' + (-offsetY * 6).toFixed(2) + 'deg)';
      phone.style.transform = 'perspective(900px) ' + rotateY + ' ' + rotateX;
      frame = null;
    });
  });
  hero.addEventListener('pointerleave', function () { phone.style.transform = ''; });
}

// 안 읽은 수를 한 칸씩 줄인다. 바뀔 때 살짝 깜빡여 눈이 간다
async function readOneByOne(el, steps) {
  for (var i = 0; i < steps.length; i++) {
    await wait(300 + Math.random() * 250);
    el.textContent = String(steps[i]);
    restartAnimation(el, 'tick');
  }
}

// 요소가 화면에 어느 만큼(part) 들어오면 한 번만 부른다. 미리 움직여 버리면 내려왔을 때 이미 끝나 있다
function onceSeen(el, part, run) {
  var observer = new IntersectionObserver(function (entries) {
    if (!entries[0].isIntersecting) return;
    observer.disconnect();
    run();
  }, { threshold: part });
  observer.observe(el);
}

// 물어보기 예시 대화. 말풍선과 저장 칸은 실제 물어보기 창(assistant.js)과 같은 모양·같은 말이다
var AI_TALKS = {
  todo: { question: '나 지금 뭐 하면 돼?', answer: '숙소 투표만 하면 돼요. 회비는 이미 냈어요.\n지금은 사천진 오션뷰 독채가 4표로 앞서요.',
    title: '사천진 오션뷰 독채', detail: '내 표를 여기에 넣어요', button: '투표하기' },
  stay: { question: '숙소 못 고르겠어. 네가 골라 줘',
    answer: '사천진 오션뷰 독채를 권해요. 다들 원한 독채에 바베큐장이 있고 1인 7만 8천 원이에요.\n'
      + '값이 먼저면 1인 6만 5천 원인 솔숲 복층 펜션이에요.',
    title: '사천진 오션뷰 독채', detail: '내 표를 여기에 넣어요', button: '투표하기' },
  paid: { question: '숯 1만 8천 원 내가 냈어', answer: '이렇게 적을까요? 맞으면 눌러 주세요.',
    title: '쓴 돈 18,000원', detail: '식비 · 숯 · 지원 님이 냄', button: '저장' },
  many: { question: '나 토요일 밤에 먼저 가야 돼. 보드게임은 내가 챙길게, 마시멜로도 사자. 아 맞다 휴게소에서 3만 2천 원 내가 냈어',
    answer: '네 가지 챙겼어요. 맞는지 보고 저장해 주세요.', title: '토요일까지 있기 외 3개',
    detail: '보드게임 챙기기 · 마시멜로 사기 · 쓴 돈 32,000원', button: '모두 저장' },
  memo: { question: '우리 뭐 빠졌어?',
    answer: '메모랑 목록을 봤어요. 고기는 있는데 집게와 가위가 없어요.\n준호 님 땅콩 알레르기도 적혀 있으니 땅콩 든 과자는 빼요.',
    title: '챙겨 갈 것에 추가', detail: '집게 1개 · 가위 1개', button: '추가' }
};
var aiTalkRound = 0;  // 도중에 다른 말을 누르면 앞 대화는 이 번호가 달라져 멈춘다
async function playAiTalk(key) {
  var talk = AI_TALKS[key];
  var round = ++aiTalkRound;
  var log = $('#ai-talk-log').empty();
  var show = function (bubble) { return bubble.addClass('talk-in').appendTo(log); };
  $('#ai-asks .chip').each(function () { $(this).attr('aria-pressed', String(this.dataset.talk === key)); });

  show($('<div class="bubble me">').text(talk.question));
  await wait(400);
  if (round !== aiTalkRound) return;
  var typing = $('<span class="typing" aria-hidden="true"><i></i><i></i><i></i></span>');
  var waiting = show($('<div class="bubble wait">').append(typing, $('<span>').text('방 정보를 읽는 중')));
  await wait(900);
  if (round !== aiTalkRound) return;
  waiting.remove();
  show($('<div class="bubble ai">').append($('<span class="bubble-who">').text('AI 답'),
    $('<div class="bubble-text">').text(talk.answer)));
  await wait(600);
  if (round !== aiTalkRound) return;
  show(aiTalkAction(talk));
}

function aiTalkAction(talk) {
  var result = $('<p class="muted small" role="status">');
  var button = $('<button type="button" class="btn primary">').text(talk.button).click(function () {
    button.remove();
    result.text('✓ 됐어요 (예시라 저장되진 않아요)');
  });
  return $('<div class="assistant-action">').append(
    $('<div>').append($('<strong>').text(talk.title), $('<p class="muted small">').text(talk.detail), result), button);
}

function aiTalks() {
  var log = document.getElementById('ai-talk-log');
  if (!log) return;
  $('#ai-asks').on('click', '.chip', function () { playAiTalk(this.dataset.talk); });
  // 내려오기 전에 먼저 다른 말을 눌렀으면 그 대화를 그대로 둔다
  onceSeen(log, 0.5, function () { if (!aiTalkRound) playAiTalk('many'); });
}

// 절 제목은 단어씩, [data-reveal] 안의 것은 하나씩, 화면에 들어올 때 한 번만 나타난다.
// 절을 통째로 숨기지 않는다. 휴대폰에서는 절이 화면보다 길어 제목이 들어와도 빈 화면이었다.
// 스크립트가 없으면 클래스가 안 붙어 처음부터 그대로 보인다
function revealOnScroll() {
  var observer = new IntersectionObserver(function (entries) {
    // 같이 들어온 것끼리만 차례를 매긴다. 처음부터 매겨 두면 혼자 들어온 셋째 카드도 앞의 둘만큼 늦었다
    entries.filter(function (entry) { return entry.isIntersecting; }).forEach(function (entry, i) {
      entry.target.style.setProperty('--i', i);
      entry.target.classList.add('revealed');
      observer.unobserve(entry.target);
    });
  }, { rootMargin: '0px 0px -8% 0px' });

  document.querySelectorAll('.section > h2, .rule-top h2, .film h2, .cta h2').forEach(function (heading) {
    splitWords(heading);
    observer.observe(heading);
  });
  document.querySelectorAll('[data-reveal] > :not(h2, [data-reveal])').forEach(function (block) {
    block.classList.add('will-reveal');
    observer.observe(block);
    block.addEventListener('transitionend', function (e) {
      // 다 떠오르면 등장용 늦춤을 걷는다. 안 걷으면 마우스를 올릴 때도 카드마다 늦게 반응했다.
      // 투표 비교(.duel)와 기름값 셈(.why-steps)은 안의 줄이 뒤이어 떠서 그대로 둔다
      if (e.target === block && !block.matches('.duel, .why-steps')) block.classList.remove('will-reveal', 'revealed');
    });
  });
}

// 제목의 단어마다 <span> 으로 감싼다. 빈칸과 <br> 은 그대로 둬서 줄바꿈과 읽어 주는 글이 안 바뀐다
function splitWords(heading) {
  var count = 0;
  Array.from(heading.childNodes).forEach(function (node) {
    if (node.nodeType !== Node.TEXT_NODE) return;
    // 보통 칸에서만 나눈다. &nbsp; 로 붙여 둔 "2박 3일"까지 자르면 줄이 그 사이에서 바뀐다
    var parts = node.textContent.split(/([ \n]+)/).map(function (part) {
      if (!part.trim()) return part;
      return $('<span>').text(part).css('--i', count++)[0];
    });
    node.replaceWith.apply(node, parts);
  });
  heading.classList.add('words');
}

// 내리기 시작하면 머리에 그림자(맨 위에서는 선 하나)
function shadeHeaderOnScroll() {
  var header = document.querySelector('.site-header');
  if (!header) return;
  var update = function () { header.classList.toggle('scrolled', window.scrollY > 8); };
  window.addEventListener('scroll', update, { passive: true });
  update();
  // 휴대폰은 읽는 동안 머리를 위로 치워 한 줄이라도 더 보인다. 조금만 올리면 다시 나온다(CSS 가 좁은 폭에서만 치운다)
  onReading(function (reading) { header.classList.toggle('tucked', reading); });
}

// 이야기 절의 휴대폰: 체험 방 화면을 그대로 끼워 두고, 단계가 바뀌면 손가락이 한 번 눌러 보여 준다.
// from 은 처음 보일 자리, tap 은 진짜로 누르고 point 는 가리키기만, next 는 끝나고 "직접 눌러 보세요"로 반짝일 단추.
// 단추가 하는 일은 demo-room.js(체험 방과 같은 코드)
var SCENES = {
  shopping: { panel: 'shopping', from: '.memo-view', next: '[data-claim]', play: [
    { point: '.memo-view' },
    { tap: '.list-view [data-view="bring"]' },
    { tap: '[data-claim]' }] },
  dues: { panel: 'overview', from: '.dues-count', next: '[data-goto]', play: [
    { tap: '[data-poke]' },
    { tap: '.push-open' }] },
  eve: { panel: 'overview', from: '.ov-cars', next: '[data-ride="taeyun"]', talk: true, play: [
    { tap: '.push-open' },
    { point: '.car.mine' }] },
  duty: { panel: 'overview', from: '#duty-draw', next: '#duty-kinds .toggle:nth-child(2)', play: [
    { tap: '#duty-kinds .toggle' }] }
};
var LIVE_WIDTH = 360;     // 휴대폰 안 화면을 이 폭으로 그린 뒤 틀 크기에 맞춰 줄인다
var FINGER_MS = 500;      // 손가락이 옮겨 가는 시간(.tour-finger 의 transition 과 같다)
var SCENE_READ_MS = 700;  // 화면을 읽을 틈

// 방에서 일어난 일을 휴대폰 아래 소식으로, 카톡은 잠금 화면으로 보여 준다
function bindLivePhone(view, room, stop) {
  bindDemoRoom(room);
  room.on('demo:did', function (e, what, message) { showLiveNews(view, message); });
  room.on('demo:talk', function (e, talk, opened) {
    showTalk($(view.parentNode), talk, opened);
    restartAnimation(view.closest('.device-phone'), 'ringing');
  });
  var fit = function () { view.style.setProperty('--live-zoom', view.clientWidth / LIVE_WIDTH); };
  fit();
  window.addEventListener('resize', fit);

  // 사람이 한 번 누르면 손가락은 비키고, 그때부터 안쪽도 밀 수 있다.
  // 손이 닿기만 해도 풀면 페이지를 내리다 여기서 걸린다. 보여 주는 손가락이 누른 것(isTrusted 아님)은 세지 않는다
  view.parentNode.addEventListener('click', function (e) {
    if (!e.isTrusted) return;
    stop();
    view.classList.add('in-use');
    room.find('.guide-target').removeClass('guide-target');
  }, true);
  $(view).on('click', '.tab, [data-goto]', function (e) {
    e.preventDefault();
    openLivePanel(view, this.dataset.tab || this.dataset.goto);
    if (this.dataset.list) showDemoList(room, this.dataset.list);
    view.classList.add('in-use');
  });
}

// 앞 단계에서 누른 것을 지우고(처음 화면으로) 이 탭을 연다
function openLivePanel(view, name, from) {
  var room = $(view).find('.demo-room');
  clearTimeout(dutyTimer);
  room.removeData('friend-claimed').html(room.data('fresh'));
  room.find('[data-panel]').each(function () { this.hidden = this.dataset.panel !== name; });
  $(view).find('.tab').each(function () {
    var on = this.dataset.tab === name;
    $(this).toggleClass('active', on).attr('aria-selected', on);
  });
  $(view).find('.live-news').removeClass('on');
  $(view.parentNode).find('.lock-screen').remove();
  view.classList.remove('in-use');
  view.querySelector('.live-scroll').scrollTop = 0;
  var target = from && room.find(from).filter(':visible')[0];
  if (target) showAtTop(view, $(target).closest('.box')[0] || target);
}

function tour() {
  var view = document.querySelector('.tour-stage .device-view');
  if (!view) return null;
  var room = $(view).find('.demo-room');
  var playing = 0;         // 재생 번호. 단계가 바뀌거나 사람이 누르면 올라가고, 옛 재생은 스스로 멈춘다
  var current = null;
  var ready = false;

  var stop = function () {
    playing++;
    view.classList.remove('is-playing');
  };
  bindLivePhone(view, room, stop);
  room.data('fresh', room.html());   // 단추 이름을 휴대폰 것으로 바꾼 뒤의 처음 모습

  var play = async function (scene) {
    var mine = ++playing;
    var stillMine = function () { return mine === playing; };
    await wait(SCENE_READ_MS);
    for (var i = 0; i < scene.play.length && stillMine(); i++) {
      await playStep(view, scene.play[i], stillMine);
    }
    if (!stillMine()) return;
    stop();
    await wait(FRIEND_MS); // 친구가 따라 움직이는 것까지 보고 나서
    if (mine !== playing - 1) return;
    showLiveNews(view, '이제 직접 눌러 보세요');
    room.find(scene.next).filter(':visible').first().addClass('guide-target');
  };
  var show = function (step) {
    if (step === current) return;
    current = step;
    document.querySelectorAll('.tour-step').forEach(function (item) { item.classList.toggle('on', item === step); });
    stop();
    var scene = SCENES[step.dataset.scene];
    openLivePanel(view, scene.panel, scene.from);
    if (scene.talk) demoEve(room);
    restartAnimation(view, 'scene-in');
    if (ready && !REDUCE_MOTION) play(scene);
  };

  show(document.querySelector('.tour-step'));
  if (!('IntersectionObserver' in window)) return show;
  onceSeen(view, 0.5, function () {
    ready = true;
    if (!REDUCE_MOTION) play(SCENES[current.dataset.scene]);
  });
  return show;
}

// 한 동작: 그 자리가 보이게 화면을 올리고, 손가락이 가서, 누른다
async function playStep(view, step, stillMine) {
  var target = $(view.parentNode).find('.demo-room, .lock-screen').find(step.tap || step.point)
    .filter(':visible')[0];
  if (!target) return;
  if (!target.closest('.lock-screen')) scrollUntilSeen(view, target);
  await wait(350);
  if (!stillMine()) return;

  var box = target.getBoundingClientRect();
  var frame = view.getBoundingClientRect();
  var finger = view.querySelector('.tour-finger');
  // 단추는 오른쪽 아래 끝을, 가리키기만 할 때는 글 오른쪽을 짚어 읽을 글을 가리지 않는다
  var fingerX = step.tap ? box.right - 14 : Math.min(box.right + 24, frame.right - 24);
  var fingerY = box.top + box.height * (step.tap ? 0.8 : 0.4);
  finger.style.left = fingerX - frame.left + 'px';
  finger.style.top = fingerY - frame.top + 'px';
  view.classList.add('is-playing');
  await wait(FINGER_MS + 100);
  if (!stillMine()) return;
  if (step.tap) {
    restartAnimation(finger, 'press');
    await wait(180);
    target.click();
  }
  await wait(SCENE_READ_MS + 200);
}

// 처음 보일 자리를 휴대폰 화면 맨 위에 맞춘다
function showAtTop(view, target) {
  var area = view.querySelector('.live-scroll').getBoundingClientRect();
  scrollInPhone(view, target.getBoundingClientRect().top - area.top - 12, 'instant');
}

// 안 보이는 만큼만 올린다. 더 올리면 방금 읽던 제목과 금액이 화면 밖으로 나간다
function scrollUntilSeen(view, target) {
  var area = view.querySelector('.live-scroll').getBoundingClientRect();
  var newsTop = area.bottom - area.height * 0.15; // 맨 아래는 소식 한 줄 자리
  var hidden = target.getBoundingClientRect().bottom - newsTop;
  if (hidden > 0) scrollInPhone(view, hidden, 'smooth');
}

// 줄여 그린 화면이라 눈에 보이는 거리를 줄인 비율로 나눠야 안쪽 스크롤 거리가 된다
function scrollInPhone(view, distance, behavior) {
  view.querySelector('.live-scroll').scrollBy({ top: distance * LIVE_WIDTH / view.clientWidth, behavior: behavior });
}

// 휴대폰 안 아래에 잠깐 뜨는 소식("태윤이가 방금 회비를 냈어요.")
function showLiveNews(view, message) {
  var news = $(view).find('.live-news').text(message);
  restartAnimation(news[0], 'on');
}

// PC: 내려서 화면 가운데에 온 단계를 보여 준다. 스크롤 자체는 건드리지 않는다
function tourScroll(show) {
  if (!('IntersectionObserver' in window)) return;
  // 위아래를 50%씩 잘라 화면 한가운데 선 하나만 본다. 그 선에 걸린 단계가 지금 단계
  var observer = new IntersectionObserver(function (entries) {
    if (!TOUR_WIDE.matches) return; // 휴대폰은 네 단계가 옆으로 나란해 한꺼번에 걸린다. 아래 tourSwipe 가 고른다
    entries.forEach(function (entry) { if (entry.isIntersecting) show(entry.target); });
  }, { rootMargin: '-50% 0px -50% 0px' });
  document.querySelectorAll('.tour-step').forEach(function (step) { observer.observe(step); });
}
var TOUR_WIDE = window.matchMedia('(min-width: 960px)');

// 휴대폰 둘러보기: 옆으로 넘기는 글 카드 네 장. 몇 번째인지 세고, ‹ › 단추로도 한 장씩(넘기기를 모르는 사람, 마우스)
function tourSwipe(show) {
  var list = document.querySelector('.tour-steps');
  var nav = document.querySelector('.tour-nav');
  if (!list || !nav) return;
  var cards = list.children;
  var prev = nav.querySelector('[data-tour-go="-1"]');
  var next = nav.querySelector('[data-tour-go="1"]');
  var count = nav.querySelector('.tour-count');
  var step = function () { return cards[1] ? cards[1].offsetLeft - cards[0].offsetLeft : list.clientWidth; };
  // 넘길 수 있는지는 실제로 남은 거리로 본다. PC 폭으로 열렸다가 창을 줄이면 처음에 센 값이 틀려
  // › 가 꺼진 채 남는다(창 크기가 바뀔 때도 다시 센다). 몇 px 은 소수점 스크롤 오차라 끝으로 친다
  var EDGE_PX = 4;
  var update = function () {
    var max = list.scrollWidth - list.clientWidth;
    var atEnd = max <= EDGE_PX || list.scrollLeft >= max - EDGE_PX;
    var i;
    if (max <= EDGE_PX) i = 0;
    else if (atEnd) i = cards.length - 1;
    else i = Math.min(cards.length - 1, Math.round(list.scrollLeft / step()));
    $(count).empty().append($('<b>').text(i + 1), ' / ' + cards.length + (i === 0 ? ' · 옆으로 넘겨 보세요' : ''));
    prev.disabled = list.scrollLeft <= EDGE_PX;
    next.disabled = atEnd;
    if (!TOUR_WIDE.matches) show(cards[i]);
  };
  var ticking = false;
  list.addEventListener('scroll', function () {
    if (ticking) return;
    ticking = true;
    requestAnimationFrame(function () {
      ticking = false;
      update();
    });
  }, { passive: true });
  var move = function (by) { list.scrollBy({ left: by * step(), behavior: SCROLL_BEHAVIOR }); };
  $(nav).on('click', '[data-tour-go]', function () { move(Number(this.dataset.tourGo)); });
  swipeStage(move);
  window.addEventListener('resize', update);
  update();
}

// 휴대폰 그림을 밀어도 넘어가게. 글만 넘어가면 그림을 밀어 보고 고장 난 줄 안다
var SWIPE_PX = 40;
function swipeStage(move) {
  var stage = document.querySelector('.tour-stage');
  var start = null;
  stage.addEventListener('touchstart', function (e) { start = e.touches[0]; }, { passive: true });
  stage.addEventListener('touchend', function (e) {
    var end = e.changedTouches[0];
    var moveX = end.clientX - start.clientX;
    var moveY = end.clientY - start.clientY;
    if (Math.abs(moveX) < SWIPE_PX || Math.abs(moveX) < Math.abs(moveY) * 1.5) return; // 위아래로 내리는 중
    move(moveX < 0 ? 1 : -1);
  }, { passive: true });
}

// 영상은 화면에 가까이 왔을 때 받아 소리 없이 틀고, 나가면 멈춘다(데이터·배터리)
// 휴대폰은 절반 크기 영상을 받는다. 화면이 작아 눈으로는 거의 같다
var SMALL_SCREEN = window.matchMedia('(max-width: 719.98px)').matches;
function loadVideo(video) {
  if (video.src) return;
  video.src = (SMALL_SCREEN && video.dataset.small) || video.dataset.src;
  video.load();
}

// 저절로 틀기를 막는 브라우저가 있다. 막혀도 사진과 가운데 재생 표시가 남아 있어 오류만 삼킨다
function playQuietly(video) {
  var playing = video.play();
  if (playing) playing.catch(function () {});
}

// 저절로 도는 짧은 영상(첫 화면 바다, 영수증 찍기, 끝 모닥불).
// 없어도 글이 읽히니 움직임 줄이기·데이터 절약이면 받지 않고 사진만 둔다
var SAVE_DATA = Boolean(navigator.connection && navigator.connection.saveData);
function backgroundVideos() {
  if (REDUCE_MOTION || SAVE_DATA || !('IntersectionObserver' in window)) return;
  var observer = new IntersectionObserver(function (entries) {
    entries.forEach(function (entry) {
      var video = entry.target;
      if (!entry.isIntersecting) {
        video.pause();
        return;
      }
      loadVideo(video);
      playQuietly(video);
    });
  }, { rootMargin: '-45% 0px' }); // 화면 한가운데에 온 하나만 돈다. 둘이 같이 돌면 눈이 갈 곳을 잃는다
  document.querySelectorAll('.bg-video').forEach(function (video) {
    video.addEventListener('playing', function () { video.classList.add('is-playing'); });
    observer.observe(video);
  });
}

// 실제로 쓰는 영상 다섯을 튼다. 틀어 두는 것은 지금 단계 하나뿐이고, 받는 것도 지금 것과 바로 다음 것까지다
function filmPlayer(film) {
  var videos = film.querySelectorAll('video');
  var buttons = $('.film-steps button');
  var toggle = $('.film-toggle');
  var now = 0;
  var near = false;                          // 화면 가까이 왔나. 오기 전에는 영상을 받지 않는다
  var stopped = REDUCE_MOTION || SAVE_DATA;  // 사람이 멈췄으면 다음 단계로 넘어가도 멈춰 있는다

  var play = function () {
    toggle.toggleClass('paused', stopped).attr('aria-label', stopped ? '영상 재생' : '영상 멈추기');
    if (!near) return;
    [videos[now], videos[now + 1]].filter(Boolean).forEach(function (video) {
      video.poster = video.dataset.poster;
      if (!stopped) loadVideo(video);
    });
    if (stopped) return;
    videos[now].play().catch(function (error) {
      if (error.name !== 'NotAllowedError') return;
      stopped = true; // 휴대폰 저전력 모드는 저절로 트는 것을 막는다. ▶ 를 보여 누르게 한다
      play();
    });
  };
  var show = function (step) {
    videos[now].pause();
    now = step;
    if (videos[now].readyState) videos[now].currentTime = 0;
    videos.forEach(function (video, i) { video.classList.toggle('on', i === now); });
    buttons.each(function (i) { $(this).attr('aria-current', i === now ? 'step' : null).css('--done', 0); });
    play();
  };

  toggle.click(function () {
    stopped = !stopped;
    videos[now].pause();
    play();
  });
  $(videos).on('timeupdate', function () {
    if (this === videos[now]) buttons.eq(now).css('--done', this.currentTime / this.duration);
  });
  if ('IntersectionObserver' in window) {
    new IntersectionObserver(function (entries) {
      near = entries[0].isIntersecting;
      videos[now].pause();
      play();
    }, { rootMargin: '200px 0px' }).observe(film);
  }
  return show;
}

// 영상 절이 멈춰 서 있는 동안 얼마나 내렸는지로 지금 단계를 고른다. 단계를 누르면 그 단계 자리로 내린다
var FILM_WATCH_MS = 2000;
function filmScroll() {
  var film = document.querySelector('.film');
  if (!film) return;
  var show = filmPlayer(film);
  var buttons = $('.film-steps button');
  var now = -1;
  var watching;
  var roomToScroll = function () { return film.offsetHeight - window.innerHeight; };
  var update = function () {
    var part = -film.getBoundingClientRect().top / roomToScroll();
    var step = Math.max(0, Math.min(buttons.length - 1, Math.floor(part * buttons.length)));
    if (step === now) return;
    now = step;
    show(step);
    clearTimeout(watching); // 휙 지나간 사람은 빼고, 마지막 단계에 머문 사람만 끝까지 본 것으로 센다
    if (step === buttons.length - 1) watching = setTimeout(function () { countVisit('FILM'); }, FILM_WATCH_MS);
  };

  buttons.click(function () {
    var middle = (buttons.index(this) + 0.5) / buttons.length;
    var top = film.getBoundingClientRect().top + window.scrollY;
    window.scrollTo({ top: top + middle * roomToScroll(), behavior: SCROLL_BEHAVIOR });
  });
  window.addEventListener('scroll', update, { passive: true });
  update();
}

// 무엇을 해 주는지가 문구만 읽어도 보이는 말만 둔다(운전·날짜·기름값·계획·공지).
// 첫 문구는 새로고침할 때마다 다른 말(바로 앞과 같은 말은 피한다). 서버가 그린 첫 문구가 기본이라 스크립트가 없어도 읽힌다
var HERO_KEY = 'tripmate.hero';  // 바로 앞에 보인 문구 번호(sessionStorage)
var HERO_LINES = [
  '"운전 누가 해?"<br>이제 단톡방에서 안 싸워요.',
  '"다들 언제 돼?"<br>그 말만 사흘째라면.',
  '운전도 해 주는데<br>기름값까지 받게요?',
  '"또 나만 계획 짜?"<br>이번엔 다 같이 해요.',
  '공지 다섯 번 올릴 거<br>링크 한 번만 보내요.'
];
function rotateHero() {
  var title = document.getElementById('hero-title');
  if (!title) return;
  var last = -1;
  try { last = Number(sessionStorage.getItem(HERO_KEY) || -1); } catch (e) { /* 저장 못 해도 고르기만 */ }
  var i = Math.floor(Math.random() * HERO_LINES.length);
  if (i === last) i = (i + 1) % HERO_LINES.length;
  try { sessionStorage.setItem(HERO_KEY, String(i)); } catch (e) { /* 바로 앞 문구 기억만 못 한다 */ }
  title.innerHTML = HERO_LINES[i];   // 고정 문자열만 넣는다(사용자 값 아님)
  splitWords(title);
  requestAnimationFrame(function () { title.classList.add('revealed'); });
}

// 아래에 붙은 시작 단추는 첫 화면의 같은 단추가 화면 밖으로 나간 뒤에만 올라온다
function stickyAfterHero() {
  var sticky = document.querySelector('.sticky-cta');
  var heroCta = document.querySelector('.hero .btn.primary');
  if (!sticky || !heroCta || !('IntersectionObserver' in window)) return;
  // 첫 화면 단추나 마지막 권유 단추가 보이는 동안은 숨는다. 같은 단추가 한 화면에 두 개 보이지 않게
  var showing = new Set();
  sticky.classList.add('waiting');
  document.body.classList.add('cta-in-view');
  var observer = new IntersectionObserver(function (entries) {
    entries.forEach(function (e) { if (e.isIntersecting) showing.add(e.target); else showing.delete(e.target); });
    sticky.classList.toggle('waiting', showing.size > 0);
    // PC 는 아래 붙는 단추 대신 머리 단추를 쓰니 같은 규칙으로 머리 단추를 숨긴다(style.css 의 cta-in-view)
    document.body.classList.toggle('cta-in-view', showing.size > 0);
  });
  observer.observe(heroCta);
  var endCta = document.querySelector('.cta .btn.primary');
  if (endCta) observer.observe(endCta);
  // 눌러 보는 휴대폰이 보이는 동안도 숨는다. 글 카드·휴대폰·넘기기 단추가 한 화면에 다 들어오게(PC 는 자리가 넉넉하다)
  var tourPhone = document.querySelector('.tour-stage');
  if (tourPhone && !TOUR_WIDE.matches) observer.observe(tourPhone);
  // 내 여행방 목록을 펼친 동안도 숨는다("+ 방 만들기"이 목록에 있고, 아래 붙은 단추가 카드 단추를 가린다)
  observer.observe(document.getElementById('my-trips'));
}

// "나는 무슨 역할형?" 미리 보기. 점수는 RoleScorer 규칙 일부(차 있음 +4, 계획형 +2, 숙소에서 쉬기 +2, 밖에서 놀기 +2)를 그대로 쓴다.
// 차가 없으면 운전은 고르지 않는다(실제 추천과 같다)
// 결과는 글 한 줄보다 "나 같다" 싶은 사진·한마디·짝꿍이 있어야 캡처해서 스토리에 올린다(MBTI 결과 카드처럼).
// 사진은 Unsplash 무료(운전 DaWKnhdOrIo, 총무 djb1whucfBY, 고기 UE6KHjZDAUY, 기록 hz_m6C_YG_k)
var QUIZ_ROLES = [
  { key: 'drive', name: '운전대 잡는 든든형', why: '차가 있어서', score: function (a) { return a.car === 'yes' ? 4 : -1000; },
    line: '"휴게소 호두과자는 내가 쏜다"', desc: '조수석에 DJ 하나만 있으면 몇 시간이고 달려요. 우리 방 규칙이면 기름값은 빼 줘요.', mate: 'photo' },
  { key: 'money', name: '엑셀부터 켜는 총무형', why: '계획형이라서', score: function (a) { return a.plan === 'planner' ? 2 : 0; },
    line: '"1원까지 맞아야 잠이 와"', desc: '회비 걷고 영수증 뽑는 게 제일 신나요. 단톡방 정산은 이 사람 없으면 안 굴러가요.', mate: 'drive' },
  { key: 'bbq', name: '고기 굽는 숙소 지킴이형', why: '숙소파라서', score: function (a) { return a.act === 'in' ? 2 : 0; },
    line: '"집게는 내 거야"', desc: '숙소 도착하면 숯부터 피워요. 8명 2박이면 고기 몇 kg인지 감으로 알아요.', mate: 'money' },
  { key: 'photo', name: '사진 남기는 기록형', why: '야외파라서', score: function (a) { return a.act === 'out' ? 2 : 0; },
    line: '"한 장만 더! 진짜 마지막"', desc: '여행 끝나고 단톡방 앨범을 채우는 사람. 다들 프사는 이 사람 덕이에요.', mate: 'bbq' }
];
var quizBest = null;

function quizAnswers() {
  var pick = function (name) {
    var checked = document.querySelector('input[name="' + name + '"]:checked');
    return checked ? checked.value : null;
  };
  return { car: pick('car'), plan: pick('plan'), act: pick('act') };
}

function showQuizResult() {
  var answers = quizAnswers();
  if (!answers.car || !answers.plan || !answers.act) return;
  var best = QUIZ_ROLES.slice().sort(function (a, b) { return b.score(answers) - a.score(answers); })[0];
  var mate = QUIZ_ROLES.find(function (r) { return r.key === best.mate; });
  var changed = quizBest !== best;
  quizBest = best;
  $('#quiz-photo').attr('src', '/img/role/' + best.key + '.jpg');
  $('#quiz-role').text(best.name);
  $('#quiz-line').text(best.line);
  $('#quiz-desc').text(best.desc);
  $('#quiz-mate').text(mate.name);
  $('#quiz-why').text(best.why + ' 이렇게 나왔어요. 실제 방에서도 같은 기준으로 골라요.');
  var result = $('#quiz-result').prop('hidden', false);
  if (changed) delight(result.find('.quiz-card')[0]);
}

// 결과 카드 그림(1080x1920, 인스타 스토리 크기). 사진 위에 이름, 아래 한마디·짝꿍, 바닥에 주소.
// 그림이 퍼질 때 바닥 주소가 광고가 된다. 같은 출처 사진이라 canvas 를 그림으로 뽑을 수 있다
var CARD_W = 1080;
var CARD_H = 1920;
var CARD_PHOTO_H = 1150;  // 위 60% 가 사진
var CARD_PAD = 72;
var CARD_SHADE_H = 520;   // 사진 아래쪽을 어둡게 까는 높이
var CARD_LINE_H = 60;     // 설명 글 줄 높이

function drawQuizCard(role) {
  return loadImage('/img/role/' + role.key + '.jpg').then(function (photo) {
    var canvas = document.createElement('canvas');
    canvas.width = CARD_W;
    canvas.height = CARD_H;
    var ctx = canvas.getContext('2d');
    ctx.fillStyle = IMAGE_COLORS.paper;
    ctx.fillRect(0, 0, CARD_W, CARD_H);
    ctx.textAlign = 'left';
    drawCardPhoto(ctx, photo, role);
    drawCardText(ctx, role);
    // PNG 는 2MB 라 공유가 느리다. 사진이 든 카드라 JPG 로
    return new Promise(function (resolve) { canvas.toBlob(resolve, 'image/jpeg', 0.9); });
  });
}

// 사진은 위를 꽉 채우게 잘라 넣고, 아래쪽을 어둡게 깔아 흰 이름이 읽히게
function drawCardPhoto(ctx, photo, role) {
  drawCover(ctx, photo, 0, 0, CARD_W, CARD_PHOTO_H);
  drawPhotoShade(ctx, CARD_W, CARD_PHOTO_H, CARD_SHADE_H);
  cardText(ctx, '나는 여행 가면', CARD_PHOTO_H - 200, { font: '600 44px', color: '#ffffff' });
  cardText(ctx, role.name, CARD_PHOTO_H - 90, { font: '800 84px', color: '#ffffff' });
}

// 사진 아래: 한마디·설명·짝꿍, 바닥에 이름과 주소
function drawCardText(ctx, role) {
  var photoBottom = CARD_PHOTO_H;
  var mate = QUIZ_ROLES.find(function (r) { return r.key === role.mate; });
  cardText(ctx, role.line, photoBottom + 140, { font: '800 60px', color: IMAGE_COLORS.ink });
  ctx.fillStyle = IMAGE_COLORS.muted;
  ctx.font = '400 40px ' + IMAGE_FONT;
  wrapWords(ctx, role.desc, CARD_W - CARD_PAD * 2).forEach(function (line, i) {
    ctx.fillText(line, CARD_PAD, photoBottom + 230 + i * CARD_LINE_H);
  });
  cardText(ctx, '찰떡 짝꿍  ' + mate.name, photoBottom + 470, { font: '700 40px', color: IMAGE_COLORS.accent });
  cardText(ctx, 'TripMate', CARD_H - 120, { font: '800 44px', color: IMAGE_COLORS.ink });
  var quizLink = '너는 무슨 역할형? → ' + location.host + '/#quiz';
  cardText(ctx, quizLink, CARD_H - 66, { font: '400 34px', color: IMAGE_COLORS.muted });
}

// 왼쪽 맞춤 한 줄. 넘치면 카드 폭 안으로 줄인다
// style: { font: '600 44px', color: '#ffffff' }
function cardText(ctx, text, baseline, style) {
  ctx.font = style.font + ' ' + IMAGE_FONT;
  ctx.fillStyle = style.color;
  ctx.fillText(text, CARD_PAD, baseline, CARD_W - CARD_PAD * 2);
}

// 휴대폰은 공유 창(카톡·인스타 스토리)으로 그림째, PC 는 그림 저장
function shareQuizCard() {
  if (!quizBest) return;
  var button = $('#quiz-card').prop('disabled', true);
  drawQuizCard(quizBest).then(function (blob) {
    var text = '나 여행 가면 "' + quizBest.name + '"래 ㅋㅋ 너는? ' + location.origin + '/#quiz';
    return shareImage(blob, 'tripmate-' + quizBest.key + '.jpg', text, '결과 카드를 저장했어요. 스토리나 단톡방에 올려 보세요.');
  }).catch(function () { showToast('카드를 만들지 못했어요. 다시 눌러 주세요.'); })
    .finally(function () { button.prop('disabled', false); });
}

$(function () {
  $('.quiz input').on('change', showQuizResult);
  $('#quiz-card').text(shareLabel('결과 카드 공유하기', '결과 카드 저장하기')).on('click', shareQuizCard);
  $('#quiz-share').text('친구에게 공유하기').on('click', function () {
    var text = '나 여행 가면 "' + $('#quiz-role').text() + '"래 ㅋㅋ 너는? ' + location.origin + '/#quiz';
    shareText(text, '복사했어요. 단톡방에 던져 보세요.');
  });
  countVisit('HOME');
  loadMyTrips();
  // 단톡방 날짜는 어제. 박아 두면 몇 달 뒤에 옛날 대화로 보인다. 카톡처럼 "2026년 12월 29일 화요일"
  var yesterday = addDays(isoDate(today()), -1);
  $('#chat-day').text(yesterday.slice(0, 4) + '년 ' + longDay(yesterday));
  stickyAfterHero();
  rotateHero();
  backgroundVideos();
  filmScroll();
  var showScene = tour();
  tourScroll(showScene);
  tourSwipe(showScene);
  if (!('IntersectionObserver' in window)) return;
  // 움직임 줄이기여도 말풍선이 하나씩 뜨고 절이 서서히 나타나는 것은 둔다(밀려 오는 움직임은 CSS 가 뺀다).
  // 휴대폰 기울이기와 영수증 칸 채우기는 움직임 자체라 그때는 뺀다
  var phone = document.querySelector('.phone');
  if (phone) playPhone(phone);
  revealOnScroll();
  shadeHeaderOnScroll();
  aiTalks();
  if (REDUCE_MOTION) return;
  if (phone) tiltPhone(phone);
});
