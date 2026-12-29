// 체험 방 안의 단추. 체험 방(demo.js)과 소개 페이지 휴대폰(home.js)이 같은 화면(trip/demo.html 의 room 조각)을 쓴다.
// 서버에 저장하지 않고 화면만 바꾼다. 나는 하준이고, 내가 누르면 친구도 뒤따라 움직여서 여럿이 쓰는 방처럼 보인다.
// 무엇을 했는지는 room 에 'demo:did' 로 알린다: room.on('demo:did', function (e, what, message) { ... })
var TREASURER = '총무·일정'; // 방장만 넣고 뺀다. 하준은 방장이 아니다
var DEMO_ME = '하준';
var DEMO_NAMES = ['재현', '민지', '도윤', '서연', '하준', '지우', '예린', '시우'];
var DUTY_SPINS = 10;
var dutyTimer = null;
var PAID_MS = 1300;     // 시우가 "냈어요"를 누르고 화면이 닫히기까지
var FRIEND_MS = 1400; // 내가 누른 뒤 친구가 따라 움직이기까지

function bindDemoRoom(room) {
  // 보내는 단추 이름은 진짜 방처럼 기기에 맞춘다. 소개 페이지의 휴대폰은 PC 에서 봐도 휴대폰이다
  if (CAN_SHARE || room.closest('.live-room').length) {
    room.find('[data-phone]').text(function () { return this.dataset.phone; });
  }
  room.on('click', '[data-vote]', function () { demoVote(room, $(this)); });
  room.on('click', '[data-claim]', function () { demoClaim(room, $(this)); });
  room.on('click', '[data-remove]', function () { demoRemove(room, $(this).closest('.shop-row')); });
  room.on('click', '[data-claim-all]', function () { demoClaimAll(room); });
  room.on('click', '.member-card', function () { demoPickRole(room, $(this)); });
  room.on('click', '[data-move-to]', function () { demoMoveRole(room, $(this)); });
  room.on('click', '[data-poke]', function () { demoPoke(room, $(this)); });
  room.on('click', '[data-received]', function () { demoReceive(room, $(this)); });
  room.on('click', '[data-ride]', function () { demoRide(room, this.dataset.ride); });
  room.on('click', '#duty-kinds .toggle', function () { drawDemoDuty(room, $(this).text(), DUTY_SPINS); });
  // 마트에서 담은 줄 표시
  room.on('click', '.basket', function () {
    var inBasket = $(this).attr('aria-pressed') !== 'true';
    $(this).attr('aria-pressed', inBasket).closest('.shop-row').toggleClass('in-basket', inBasket);
    $(this).find('.progress-mark').text(inBasket ? '✓' : '');
  });
  // 글을 복사하거나 카톡으로 보내는 단추는 여기서 할 일이 없어 진짜 방에서 무엇이 되는지만 알려 준다
  room.on('click', '[data-in-room]', function () { room.trigger('demo:did', ['info', this.dataset.inRoom]); });
  room.on('click', '[data-demo-help]', function () {
    var open = $(this).attr('aria-expanded') !== 'true';
    $(this).attr('aria-expanded', open).next('.help-text').prop('hidden', !open);
  });
  room.on('click', '[data-show-all]', function () {
    var grid = $(this).closest('.ov-grid').addClass('show-all');
    this.hidden = true;
    showFirst(grid.find('.ov-progress'));
  });
  // 접어 둔 줄 펼치기("펼쳐 보기", "+3 더 보기")
  room.on('click', '[data-demo-more]', function () {
    var fold = $(this).closest('li');
    fold.siblings().prop('hidden', false);
    fold.remove();
  });
}

// 이름이 돌다가 멈춘 사람이 당번. 바로 앞에 나온 이름은 다시 나오지 않는다
function drawDemoDuty(room, duty, left) {
  clearTimeout(dutyTimer);
  var others = DEMO_NAMES.filter(function (name) { return name !== room.find('#duty-result b').text(); });
  var picked = others[Math.floor(Math.random() * others.length)];
  var result = room.find('#duty-result').empty().append($('<span class="muted">').text(duty), $('<b>').text(picked));
  if (left > 0 && !REDUCE_MOTION) {
    dutyTimer = setTimeout(function () { drawDemoDuty(room, duty, left - 1); }, 90);
    return;
  }
  delight(result);
  room.trigger('demo:did', ['duty', duty + ' 당번은 ' + picked + '!']);
}

// 숙소는 한 사람 한 표. 다른 숙소를 누르면 표가 옮겨 간다
function demoVote(room, button) {
  var wasMine = button.attr('aria-pressed') === 'true';
  room.find('[data-vote]').each(function () {
    var mine = this === button[0] && !wasMine;
    var voters = $(this).siblings('.voters');
    // "4표 · 재현, 도윤, 서연, 예린" 에서 이름만
    var names = voters.text().split(' · ').pop().split(', ').filter(function (name) { return name !== DEMO_ME; });
    if (mine) names.push(DEMO_ME);
    voters.text(names.length + '표 · ' + names.join(', '));
    $(this).toggleClass('primary', mine).attr('aria-pressed', mine).text(mine ? '내 표 ✓' : '투표하기');
  });
  room.find('.vote-count').text('3곳 · 표 ' + (wasMine ? 7 : 8) + '/8');
  room.find('.my-vote').text('3곳 · 내 표 ' + (wasMine ? 0 : 1) + '/1');
  room.find('.todo-vote').prop('hidden', !wasMine);
  if (wasMine) return;
  delight(button);
  room.trigger('demo:did', ['vote', button.closest('.stay').find('.strong').first().text() + '에 한 표 던졌어요.']);
}

function demoClaim(room, button) {
  var mine = button.attr('aria-pressed') === 'true';
  claimLine(button, !mine);
  updateClaimCount(room);
  if (mine) return;
  delight(button);
  room.trigger('demo:did', ['claim', '친구들 화면에도 "하준이 사요"라고 떠요.']);
  if (room.data('friend-claimed')) return;
  room.data('friend-claimed', true);
  setTimeout(function () { friendClaims(room); }, FRIEND_MS);
}

function demoClaimAll(room) {
  var left = room.find('.shop-row:not([hidden]) [data-claim][aria-pressed="false"]');
  left.each(function () { claimLine($(this), true); });
  updateClaimCount(room);
  room.trigger('demo:did', ['claim', '남은 걸 다 맡았어요. 못 살 것만 다시 눌러 빼면 돼요.']);
}

function claimLine(button, mine) {
  var verb = button.data('claim'); // "사" 또는 "챙겨"
  var before = verb === '챙겨' ? '내가 챙길게' : '내가 살게';
  button.attr('aria-pressed', mine).toggleClass('claimed', mine).text(mine ? '내가 ' + verb + '요 ✓' : before);
  button.siblings('[data-remove]').prop('hidden', mine);
  button.closest('.shop-row').toggleClass('taken mine', mine);
}

// 내가 하나 맡으면 예린이가 다른 하나를 맡는다
function friendClaims(room) {
  var button = room.find('.shop-row:not([hidden]) [data-claim][aria-pressed="false"]').first();
  if (!button.length) return;
  var row = button.closest('.shop-row').addClass('taken just-changed');
  button.siblings('[data-remove]').remove();
  button.replaceWith($('<span class="muted small">').text('예린이 ' + button.data('claim') + '요'));
  updateClaimCount(room);
  room.trigger('demo:did', ['friend', '예린이가 방금 ' + row.find('.strong').text() + withObject(row) + ' 맡았어요.']);
}

function withObject(row) {
  var name = row.find('.strong').text();
  var last = name.charCodeAt(name.length - 1) - 0xAC00; // 한글 끝 글자에 받침이 있으면 "을"
  return last >= 0 && last % 28 > 0 ? '을' : '를';
}

// 뺀 줄은 그 자리에 숨겨 두고 아래 "뺀 것"에 이름만 보인다. 다시 넣으면 있던 자리에 그대로 나온다
function demoRemove(room, row) {
  var name = row.find('.strong').text();
  var restore = $('<button type="button" class="btn small">').text('다시 넣기').on('click', function () {
    row.prop('hidden', false);
    $(this).closest('li').remove();
    updateRemoved(room);
  });
  row.prop('hidden', true);
  room.find('.removed-box ul').append($('<li class="between">').append($('<span>').text(name), restore));
  updateRemoved(room);
  room.trigger('demo:did', ['remove', '"' + name + '" 뺐어요. 아래 "뺀 것"에서 다시 넣을 수 있어요.']);
}

function updateRemoved(room) {
  var removed = room.find('.shop-row[hidden]').length;
  room.find('.removed-box').prop('hidden', !removed).find('summary').text('뺀 것 ' + removed + '개');
  room.find('.shop-list > .shop-box').each(function () {
    this.hidden = !$(this).find('.shop-row:not([hidden])').length; // 다 뺀 묶음은 이름도 숨긴다
  });
  updateClaimCount(room);
}

function updateClaimCount(room) {
  var all = room.find('.shop-row:not([hidden])').length;
  var taken = room.find('.shop-row.taken').length;
  room.find('.claim-count').text(taken + '/' + all + '개 맡음');
  room.find('.claim-bar').css('width', taken / all * 100 + '%');
  room.find('[data-claim-all]').text('남은 것 다 내가 살게 (' + (all - taken) + ')').prop('hidden', taken === all);
}

// 이름 카드를 누르면 바로 아래에 옮길 역할이 펼쳐진다. 다시 누르면 접힌다
function demoPickRole(room, card) {
  var wasOpen = card.next('.move-picks').length > 0;
  room.find('.move-picks').remove();
  if (wasOpen) return;
  var now = card.closest('.column')[0];
  if (now.dataset.role === TREASURER) {
    room.trigger('demo:did', ['info', '총무는 남의 돈도 적을 수 있어서 방장만 바꿔요.']);
    return;
  }
  var picks = $('<div class="move-picks row wrap">');
  room.find('.column').not(now).each(function () {
    var hostOnly = this.dataset.role === TREASURER;
    $('<button type="button" class="chip">').attr('data-move-to', this.dataset.role)
      .text(this.dataset.role + (hostOnly ? ' (방장만)' : '')).prop('disabled', hostOnly).appendTo(picks);
  });
  card.after(picks);
}

function demoMoveRole(room, pick) {
  var card = pick.closest('.card');
  var name = card.find('.strong').contents().first().text(); // 뒤의 "나" 표시는 뺀다
  var role = pick.data('move-to');
  pick.closest('.move-picks').remove();
  card.find('.muted').remove(); // 손으로 옮긴 사람은 까닭이 없다(실제 방과 같다)
  var column = room.find('.column[data-role="' + role + '"]');
  column.find('ul').append(card);
  if (card.find('.tag.me').length) room.find('.my-role').text('나는 ' + role + ' · ' + column.children('p').text());
  room.find('.column').each(function () {
    var count = $(this).find('.card').length;
    $(this).find('.role-count').text(count + '/' + this.dataset.capacity);
  });
  restartAnimation(card[0], 'moved');
  room.trigger('demo:did', ['role', name + ' 님을 ' + role + ' 칸으로 옮겼어요.']);
}

// 카톡으로 가는 글. 말투와 값은 서버가 보내는 것과 같다(NudgeService, ReminderService)
var DUES_TALK = { owner: '시우 휴대폰', date: '12월 25일 금요일', time: '9:12',
  text: '[겨울 펜션 2박 3일] 하준 님이 콕! 회비 보내기 남았어요.' };
var EVE_TALK = { owner: '내 휴대폰', date: '1월 14일 목요일', time: '7:00',
  text: '[겨울 펜션 2박 3일] 내일 출발이에요.\n민지 차 · 오전 8시 · 수원역 4번 출구\n숙소: 숲속 독채 펜션\n살 것: 숯'
    + '\n첫날 코스: OO막국수 → OO수목원 → 가평 OO마트' };

// 잠금 화면에 카톡이 온 모습. 알림을 누르면(잠금 화면 어디든) opened 를 부르고 닫힌다
function showTalk(holder, talk, opened) {
  var push = $('<button type="button" class="push">').append(
    $('<span class="push-top">').append($('<span class="push-icon" aria-hidden="true">'), $('<b>').text('TripMate'),
      $('<span class="push-when">').text('지금')),
    $('<span class="push-text">').text(talk.text),
    $('<span class="push-open">').text('열어 보기'));
  var lock = $('<div class="lock-screen">').append($('<span class="lock-owner">').text(talk.owner),
    $('<p class="lock-date">').text(talk.date), $('<p class="lock-time">').text(talk.time), push);
  holder.find('.lock-screen').remove();
  holder.append(lock);
  buzz(STAMP_BUZZ);
  lock.one('click', function () { opened(lock); });
}

// 시우를 콕 찌르면 시우 휴대폰에 카톡이 울리고, 그걸 열면 회비를 낸다
function demoPoke(room, button) {
  button.prop('disabled', true).text('찔렀어요');
  room.trigger('demo:did', ['poke', '콕 찔렀어요. 시우한테 카톡이 가요.']);
  room.trigger('demo:talk', [DUES_TALK, function (lock) {
    lock.addClass('paid').append($('<p class="lock-paid">').append($('<b>').text('✓ 100,000원'), ' 회비 냈어요'));
    setTimeout(function () {
      lock.remove();
      room.trigger('demo:talk-closed');
      button.closest('.nudge').addClass('just-changed').empty()
        .append($('<span class="strong small">').text('✓ 시우가 방금 회비를 냈어요'));
      room.find('.dues-count').text('7/7명 냈어요');
      room.find('.dues-pot').text('모인 돈 800,000원(총무 몫 포함)');
      room.find('.dues-bar').css('width', '100%');
      room.trigger('demo:did', ['friend', '시우가 방금 회비를 냈어요.']);
    }, PAID_MS);
  }]);
}

// 출발 전날 저녁에 저절로 오는 카톡. 열면 내가 탈 차가 보인다
function demoEve(room) {
  room.trigger('demo:talk', [EVE_TALK, function (lock) {
    lock.remove();
    room.trigger('demo:talk-closed');
    restartAnimation(room.find('.car.mine')[0], 'just-changed');
    room.trigger('demo:did', ['eve', '내일은 민지 차예요. 오전 8시, 수원역!']);
  }]);
}

function demoReceive(room, button) {
  var done = button.attr('aria-pressed') !== 'true';
  button.attr('aria-pressed', done).text(done ? '✓ 받음' : '받았어요').closest('.settle-row').toggleClass('done', done);
  room.find('.settle-head').text(done ? '정산 끝! 더 주고받을 돈이 없어요' : '나는 10,600원 받아요');
  if (!done) return;
  delight(button);
  room.trigger('demo:did', ['received', '정산 끝! 내 몫은 다 맞췄어요.']);
}

// 재현 차(jaehyun), 민지 차(minji), 따로 가기(alone)
function demoRide(room, car) {
  room.find('.my-seat').remove();
  room.find('.car[data-car]').each(function () {
    var mine = this.dataset.car === car;
    if (mine) $('<span class="chip on my-seat">').text(DEMO_ME).appendTo($(this).find('.riders'));
    $(this).toggleClass('mine', mine).find('.seat-count').text($(this).find('.riders .chip').length + 1 + '명');
    $(this).find('[data-ride]').prop('hidden', mine);
    room.find('.demo-lines [data-car="' + this.dataset.car + '"]').toggleClass('mine', mine);
  });
  room.find('[data-ride="alone"]').prop('hidden', car === 'alone');
  // 따로 가는 사람에게는 방장이 정한 곳(재현 차가 태우는 곳)이 보인다
  var meetCar = car === 'minji' ? 'minji' : 'jaehyun';
  room.find('.my-meet').html(room.find('.car[data-car="' + meetCar + '"] > p').html());
  var where = { jaehyun: '재현 차에 탔어요. 모이는 곳은 합정역이에요.', minji: '민지 차에 탔어요. 모이는 곳은 수원역이에요.',
    alone: '따로 가기로 했어요. 기름값은 안 나눠요.' };
  room.trigger('demo:did', ['ride', where[car]]);
}
