// 체험 방 안의 단추. 체험 방(demo.js)과 소개 페이지 휴대폰(home.js)이 같은 화면(trip/demo.html 의 room 조각)을 쓴다.
// 서버에 저장하지 않고 화면만 바꾼다. 나는 지원이고, 내가 누르면 친구도 뒤따라 움직여서 여럿이 쓰는 방처럼 보인다.
// 무엇을 했는지는 room 에 'demo:did' 로 알린다: room.on('demo:did', function (e, what, message) { ... })
var TREASURER = '총무·일정'; // 방장이나 지금 총무만 넣고 뺀다. 지원은 둘 다 아니다
var NO_ROLE = '역할 없는 친구';
var DEMO_ME = '지원';
var DEMO_NAMES = ['민지', '준호', '서연', '태윤', '지원', '하은'];
var TRIP_START = exampleFriday();
var DUTY_SPINS = 10;
var dutyTimer = null;
var PAID_MS = 1300;     // 태윤이 "냈어요"를 누르고 화면이 닫히기까지
var FRIEND_MS = 1400; // 내가 누른 뒤 친구가 따라 움직이기까지
var MEMO_SAVED_MS = 1000;

// 실제 방의 기본 목록(ShoppingItem, PackingService)과 같은 이름·차례
var DEMO_BRING = [['블루투스 스피커', '1개', '하은'], ['멀티탭', '2개'], ['보드게임', '1개'], ['트럼프 카드', '1벌'],
  ['소화제', '1통'], ['진통제', '1통'], ['밴드', '1통']];
var NOBODY = '아직 아무도 안 챙겨요';
var MINE = '내가 챙길 것';
var FRIENDS = '친구가 챙길 것';
var DEMO_PACKING = ['신분증', '휴대폰 충전기', '보조 배터리', '먹는 약', '갈아입을 옷', '속옷·양말', '잠옷', '칫솔·치약',
  '세면도구', '수건'];

function bindDemoRoom(room) {
  // 보내는 단추 이름은 진짜 방처럼 기기에 맞춘다. 소개 페이지의 휴대폰은 PC 에서 봐도 휴대폰이다
  if (CAN_SHARE || room.closest('.live-room').length) {
    room.find('[data-phone]').text(function () { return this.dataset.phone; });
  }
  fillTripDays();
  fillDemoLists(room);
  foldList(room.find('.settle-list'), 1, '다른 친구 송금', '건');
  foldList(room.find('.settle-paid'), 3, '송금', '건');
  room.on('click', '[data-vote]', function () { demoVote(room, $(this)); });
  room.on('click', '[data-claim]', function () { demoClaim(room, $(this).closest('.shop-row')); });
  room.on('click', '[data-release]', function () { moveBringRow(room, $(this).closest('.shop-row'), null); });
  room.on('click', '[data-remove]', function () { demoRemove(room, $(this).closest('.shop-row')); });
  room.on('click', '.list-view button', function () { showDemoList(room, this.dataset.view); });
  room.on('click', '[data-step]', function () { demoStep(room, $(this)); });
  room.on('click', '.plan-edit', function () {
    var plan = room.find('.shop-plan');
    plan.prop('hidden', !plan.prop('hidden'));
    editButton($(this), '살 양 기준', plan.prop('hidden') ? null : '완료');
  });
  room.on('click', '.plan-choice button', function () {
    $(this).attr('aria-pressed', true).siblings().attr('aria-pressed', false);
    countDemoPlan(room);
  });
  room.on('submit', '[data-add]', function (e) {
    e.preventDefault();
    demoAdd(room, $(this));
  });
  room.on('click', '[data-home-item]', function () {
    addDemoLine(room, 'bring', [$(this).text(), '', DEMO_ME]);
    $(this).remove();
  });
  room.on('input', '.memo', function () { demoMemo(room); });
  room.on('click', '.memo-edit', function () { openDemoMemo(room, room.find('.memo').prop('hidden')); });
  room.on('click', '[data-memo-item]', function () { demoCheckLine(room, $(this)); });
  room.on('submit', '[data-memo-add]', function (e) {
    e.preventDefault();
    demoAddLine(room, $(this));
  });
  room.on('click', '.member-card', function () { demoPickRole(room, $(this).closest('.card')); });
  room.on('click', '.take-role', function () { demoTakeRole(room, $(this)); });
  room.on('click', '[data-poke]', function () { demoPoke(room, $(this)); });
  room.on('click', '[data-received]', function () { demoReceive(room, $(this)); });
  room.on('click', '[data-ride]', function () { demoRide(room, this.dataset.ride); });
  room.on('click', '#duty-kinds .toggle', function () { drawDemoDuty(room, $(this).text(), DUTY_SPINS); });
  // 가방에 넣은 줄 표시
  room.on('click', '.shop-check', function () {
    var inBasket = $(this).attr('aria-pressed') !== 'true';
    $(this).attr('aria-pressed', inBasket).closest('.shop-row').toggleClass('in-basket', inBasket);
    $(this).find('.progress-mark').text(inBasket ? '✓' : '');
    countDemoLists(room);
    if ($(this).closest('ul').find('.shop-row:not([hidden], .in-basket)').length) return;
    var isPacking = $(this).closest('[data-list]').data('list') === 'packing';
    room.trigger('demo:did', ['info', isPacking ? '내 짐 다 챙겼어요!' : '내가 챙길 것은 다 챙겼어요!']);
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
    showFirst(grid.find('.ov-rules'));
  });
  room.on('click', '[data-other-days]', function () {
    $(this).siblings('section').prop('hidden', false);
    this.remove();
  });
}

// 예시 여행의 날짜를 채운다. 체험 방 머리와 소개 페이지 단톡방에도 같은 여행이 나와서 화면 전체에서 찾는다
function fillTripDays() {
  var period = formatPeriod(TRIP_START, addDays(TRIP_START, 2));   // 1월 15일(금) ~ 17일(일) · 2박 3일
  $('.trip-when').text('강릉 · ' + period + ' · ' + DEMO_NAMES.length + '명');
  $('.dday').text(coverLine('강릉', TRIP_START));
  $('[data-day]').text(function () {
    var nth = Number(this.dataset.day);
    return (nth ? nth + 1 + '일째 ' : '첫날 ') + dayLabel(addDays(TRIP_START, nth));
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
    // "4표 · 민지, 준호, 서연, 하은" 에서 이름만. 아무도 안 눌렀으면 "아직 표 없음"
    var names = DEMO_NAMES.filter(function (name) { return name !== DEMO_ME && voters.text().indexOf(name) >= 0; });
    if (mine) names.push(DEMO_ME);
    voters.text(names.length ? names.length + '표 · ' + names.join(', ') : '아직 표 없음');
    $(this).attr('aria-pressed', mine).text(mine ? '내 표 ✓' : '투표하기');
  });
  var bestVotes = room.find('.stay.best .voters').text().split(' · ')[0];   // "5표 · 민지, 준호, …" 에서 5표
  room.find('.vote-lead').text('지금 1등 사천진 오션뷰 독채 ' + bestVotes);
  room.find('.vote-count').text('3곳 · 6명 중 ' + (wasMine ? 5 : 6) + '명 투표');
  drawNext(room, !wasMine);
  if (wasMine) return;
  delight(button);
  room.trigger('demo:did', ['vote', button.closest('.stay').find('.strong').first().text() + '에 한 표 던졌어요.']);
}

// 투표를 마치면 개요 맨 위가 다음 할 일로 넘어간다(실제 방 trip.js renderWhatsLeft 와 같은 말)
function drawNext(room, voted) {
  room.find('.todo-vote').toggleClass('done', voted).find('.progress-mark').text(voted ? '✓' : '');
  room.find('.todo-vote .small').text(voted ? '한 표 눌렀어요' : '마음에 드는 곳에 한 표');
  room.find('.next-title').text(voted ? '준비 끝! 이제 가기만 하면 돼요' : '숙소만 한 표 눌러 주세요');
  room.find('.next-text').text(voted ? '떠나기 전에 내 짐만 한 번 챙겨요.'
    : '올라온 숙소 중에 마음에 드는 곳을 누르면 끝이에요.');
  var go = room.find('.next-go').text(voted ? '내 짐 챙기기' : '숙소 투표하기');
  go[0].dataset.goto = voted ? 'shopping' : 'stays';
  if (voted) go[0].dataset.list = 'packing';
  else delete go[0].dataset.list;
}

// ---- 메모 탭의 목록 셋 ----

function fillDemoLists(room) {
  drawDemoMemo(room);
  countDemoPlan(room);
  [NOBODY, MINE, FRIENDS].forEach(function (group) {
    $('<li class="box shop-box">').attr('data-group', group)
      .append($('<h3 class="shop-group">').text(group), '<ul></ul>')
      .appendTo(room.find('[data-list="bring"]'));
  });
  DEMO_BRING.forEach(function (line) { appendDemoRow(room, 'bring', line); });
  DEMO_PACKING.forEach(function (label) { appendDemoRow(room, 'packing', [label]); });
  hideEmptyGroups(room);
  drawTakeRoles(room);
}

// line 은 [이름, 양, 챙기는 사람]. 챙겨 갈 것은 누가 챙기는지로 묶음이 갈린다(실제 방 shopping.js bringGroups)
function appendDemoRow(room, list, line) {
  var box = room.find('[data-list="' + list + '"]');
  if (list === 'packing') return box.append(demoRow(list, line));
  var group = line[2] ? FRIENDS : NOBODY;
  if (line[2] === DEMO_ME) group = MINE;
  return box.children('[data-group="' + group + '"]').children('ul').append(demoRow(list, line));
}

function demoRow(list, line) {
  var row = $('<li class="shop-row">');
  var isMine = list === 'packing' || line[2] === DEMO_ME;
  row.append(isMine ? shopCheck(line[0], line[1], false) : shopName(line[0], line[1]));
  if (list !== 'packing' && isMine) {
    return row.append('<button type="button" class="link small" data-release>취소</button>');
  }
  if (line[2]) return row.append($('<span class="muted small">').text(withSubject(line[2]) + ' 챙겨요'));

  var remove = $('<button type="button" class="icon-btn remove-btn" data-remove title="삭제">')
    .attr('aria-label', line[0] + ' 삭제');
  var part = $('<div class="row">').append(remove);
  if (list === 'bring') part.append('<button type="button" class="btn take" data-claim>내가 할게</button>');
  return row.append(part);
}

function showDemoList(room, view) {
  room.find('.list-view button').each(function () { $(this).attr('aria-pressed', this.dataset.view === view); });
  room.find('[data-list-view]').each(function () { this.hidden = this.dataset.listView !== view; });
}

// "내 짐 3/10". 챙긴 것이 있을 때만 숫자가 붙는다
function countDemoLists(room) {
  room.find('.list-view button').each(function () {
    var rows = room.find('[data-list="' + this.dataset.view + '"] .shop-row:not([hidden])');
    var done = rows.filter('.in-basket').length;
    var name = $(this).text().replace(/ \d+\/\d+$/, '');
    $(this).text(name + (done ? ' ' + done + '/' + rows.length : ''));
  });
}

function demoAdd(room, form) {
  var label = form.find('[name="label"]');
  var quantity = (form.find('[name="quantity"]').val() || '').trim();
  addDemoLine(room, form.data('add'), [label.val().trim(), quantity]);
  form[0].reset();
  label.trigger('focus');
}

function addDemoLine(room, list, line) {
  appendDemoRow(room, list, line);
  hideEmptyGroups(room);
  room.trigger('demo:did', ['add', '"' + line[0] + '" 추가했어요.']);
}

// ---- 메모. 글은 적는 칸(.memo)에 있고, 평소에는 눌러서 담는 글로 보인다 ----

function drawDemoMemo(room) {
  var writing = !room.find('.memo').prop('hidden');
  drawMemo(room.find('.memo-view').prop('hidden', writing), room.find('.memo').val());
  room.find('[data-memo-add]').prop('hidden', writing);
  editButton(room.find('.memo-edit'), '우리 메모', writing ? '완료' : null);
}

function openDemoMemo(room, open) {
  var memo = room.find('.memo').prop('hidden', !open);
  drawDemoMemo(room);
  if (open) memo.trigger('focus');
}

var demoMemoTimer = null;
function demoMemo(room) {
  clearTimeout(demoMemoTimer);
  room.find('.memo-state').text('적는 중');
  demoMemoTimer = setTimeout(function () { room.find('.memo-state').text('저장했어요'); }, MEMO_SAVED_MS);
}

function demoCheckLine(room, button) {
  var text = button.attr('data-memo-item');
  var checked = button.attr('aria-pressed') !== 'true';
  var lines = room.find('.memo').val().split('\n');
  lines[lines.indexOf((checked ? '- ' : '✓ ') + text)] = (checked ? '✓ ' : '- ') + text;
  room.find('.memo').val(lines.join('\n'));
  drawDemoMemo(room);
  var allDone = !room.find('.memo-view [aria-pressed="false"]').length;
  if (checked) room.trigger('demo:did', ['check', allDone ? '다 담았어요!' : '친구들 화면에도 담은 걸로 보여요.']);
}

// 살 것 묶음 끝에 내 이름을 붙여 한 줄 보탠다(ShoppingService.addMemoLine)
function demoAddLine(room, form) {
  var label = form.find('[name="label"]').val().trim();
  var lines = room.find('.memo').val().split('\n');
  var at = lines.findIndex(function (line) { return MEMO_TO_BUY.test(line); }) + 1;
  while (MEMO_ITEM.test(lines[at] || '')) at++;
  lines.splice(at, 0, '- ' + label + ' (' + DEMO_ME + ')');
  room.find('.memo').val(lines.join('\n'));
  form[0].reset();
  drawDemoMemo(room);
  room.trigger('demo:did', ['add', '"' + label + '" 메모에 추가했어요.']);
}

// 실제 방(shopping.js renderPlan)과 같은 범위
var DEMO_NIGHTS = 2;
var DEMO_STEPS = {
  'plan-bbq': { min: 0, max: DEMO_NIGHTS + 1, unit: '번' },
  'plan-breakfast': { min: 0, max: DEMO_NIGHTS, unit: '번' },
  'plan-meat': { min: 100, max: 600, unit: 'g' },
  'plan-drinkers': { min: 0, max: DEMO_NAMES.length, unit: '명' }
};
function demoStep(room, button) {
  var value = button.siblings('b');
  var range = DEMO_STEPS[value[0].className];
  var next = parseInt(value.text(), 10) + Number(button.data('step'));
  value.text(next + range.unit);
  value.siblings('[data-step^="-"]').prop('disabled', next === range.min);
  value.siblings(':not([data-step^="-"])').prop('disabled', next === range.max);
  countDemoPlan(room);
}

// 양은 서버(ShoppingItem.quantity)와 같은 셈. 물·종이컵처럼 박 수로만 세는 줄은 안 바뀐다
var DRINK_RATES = { '가볍게': 0.5, '보통': 1, '많이': 1.5 };
function countDemoPlan(room) {
  var people = DEMO_NAMES.length;
  var bbqMeals = parseInt(room.find('.plan-bbq').text(), 10);
  var breakfasts = parseInt(room.find('.plan-breakfast').text(), 10);
  var meat = people * parseInt(room.find('.plan-meat').text(), 10) * bbqMeals;
  var bellyOnly = room.find('.plan-kind [aria-pressed="true"]').text() === '삼겹살만';
  var belly = Math.round(meat * 0.7 / 100) * 100;
  var rate = DRINK_RATES[room.find('.plan-drink [aria-pressed="true"]').text()];
  var drinkers = parseInt(room.find('.plan-drinkers').text(), 10);
  var drinks = drinkers * Math.max(1, bbqMeals) * rate;
  var items = [];
  var add = function (group, label, count, unit) {
    if (count) items.push({ group: group, label: label, quantity: unit ? count + unit : demoKg(count) });
  };
  add('고기', '삼겹살', bellyOnly ? meat : belly);
  add('고기', '목살', bellyOnly ? 0 : meat - belly);
  add('곁들임', '쌈채소', Math.ceil(people / 4) * bbqMeals, '봉');
  add('곁들임', '쌈장', bbqMeals && Math.ceil(people / 8), '통');
  add('술', '소주', Math.ceil(drinks * 0.7 - 1e-9), '병');
  add('술', '맥주 500ml', Math.ceil(drinks * 2), '캔');
  add('바베큐', '숯 3kg', Math.ceil(people / 4) * bbqMeals, '봉');
  add('아침', '햇반', people * breakfasts, '개');
  add('아침', '라면', people * breakfasts, '개');
  add('물', '생수 2L', people * DEMO_NIGHTS / 2, '병');
  add('일회용품', '일회용 접시', people * (2 * bbqMeals + breakfasts), '장');
  add('일회용품', '종이컵', people * DEMO_NIGHTS * 3, '개');
  add('일회용품', '나무젓가락', people * (bbqMeals + breakfasts), '벌');
  add('일회용품', '물티슈', 2, '팩');
  drawAmounts(room.find('.amounts'), items);
  var basis = [people + '명', DEMO_NIGHTS + '박',
    '고기 ' + bbqMeals + '번' + (bbqMeals ? '(1인 ' + room.find('.plan-meat').text() + ')' : '')];
  if (breakfasts) basis.push('아침 ' + breakfasts + '번');
  if (drinkers) basis.push('술 ' + drinkers + '명(' + room.find('.plan-drink [aria-pressed="true"]').text() + ')');
  room.find('.plan-basis').text(basis.join(' · ') + '으로 셌어요.');
  room.find('.plan-meat, .plan-kind').closest('.shop-plan > .between').prop('hidden', !bbqMeals);
  room.find('.plan-drink').parent().prop('hidden', !drinkers);
}

function demoKg(grams) {
  return grams < 1000 ? grams + 'g' : (grams / 1000).toFixed(1).replace('.0', '') + 'kg';
}

function rowName(row) {
  return row.find('.strong').text();
}

function demoClaim(room, row) {
  moveBringRow(room, row, DEMO_ME);
  room.trigger('demo:did', ['claim', '내가 챙길 것에 추가했어요. 친구들에게는 "지원이 챙겨요"로 보여요.']);
  if (room.data('friend-claimed')) return;
  room.data('friend-claimed', true);
  setTimeout(function () { friendClaims(room); }, FRIEND_MS);
}

// 챙기는 사람이 바뀌면 그 묶음으로 옮긴다
function moveBringRow(room, row, who) {
  row.remove();
  appendDemoRow(room, 'bring', [rowName(row), row.find('.shop-qty').text(), who]);
  hideEmptyGroups(room);
}

// 내가 하나 맡으면 하은이가 다른 하나를 맡는다
function friendClaims(room) {
  var row = room.find('[data-group="' + NOBODY + '"] .shop-row:not([hidden])').first();
  if (!row.length) return;
  moveBringRow(room, row, '하은');
  room.find('[data-group="' + FRIENDS + '"] .shop-row').last().addClass('just-changed');
  room.trigger('demo:did', ['friend', '하은이가 방금 ' + rowName(row) + withObject(row) + ' 챙기기로 했어요.']);
}

function withObject(row) {
  var name = row.find('.strong').text();
  var last = name.charCodeAt(name.length - 1) - 0xAC00; // 한글 끝 글자에 받침이 있으면 "을"
  return last >= 0 && last % 28 > 0 ? '을' : '를';
}

// 뺀 줄은 그 자리에 숨겨 두고 챙겨 갈 것 맨 아래 "뺀 것"에 이름만 보인다. 다시 넣으면 있던 자리에 그대로 나온다
function demoRemove(room, row) {
  var name = rowName(row);
  var isPacking = row.closest('[data-list]').data('list') === 'packing';
  var restored = $('<li class="shop-row">').append(shopName(name));
  var restore = function () {
    row.prop('hidden', false);
    restored.remove();
    updateRemoved(room);
  };
  row.prop('hidden', true);
  if (!isPacking) {
    restored.append($('<button type="button" class="btn small">').text('다시 추가').on('click', restore));
    removedBox(room).find('ul').append(restored);
  }
  updateRemoved(room);
  room.trigger('demo:did', ['remove', '"' + name + '" 삭제했어요.', restore]);
}

function removedBox(room) {
  var box = room.find('.removed-box');
  if (box.length) return box;
  return $('<li class="removed-box">').append(
    $('<details class="box shop-box shop-others">').append('<summary></summary>', '<ul></ul>'))
    .appendTo(room.find('[data-list="bring"]'));
}

function updateRemoved(room) {
  var removed = room.find('.removed-box .shop-row').length;
  room.find('.removed-box').prop('hidden', !removed).find('summary').text('삭제한 것 ' + removed + '개');
  hideEmptyGroups(room);
}

// 줄이 다 빠진 묶음은 이름도 숨긴다
function hideEmptyGroups(room) {
  room.find('.shop-list > .shop-box').each(function () {
    this.hidden = !$(this).find('.shop-row:not([hidden])').length;
  });
  countDemoLists(room);
}

// ---- 역할 ----

// 역할마다 단추 하나: 내 것이면 취소, 빈자리면 내가 할게(실제 방 roles.js takeButton)
function drawTakeRoles(room) {
  room.find('.take-role').remove();
  room.find('.column[data-capacity]').each(function () {
    var count = $(this).find('.card').length;
    var mine = $(this).find('.tag.me').length > 0;
    $(this).find('.role-count').text(count + '/' + this.dataset.capacity);
    if (this.dataset.role === TREASURER || !mine && count >= Number(this.dataset.capacity)) return;
    $('<button type="button" class="btn small take-role">').text(mine ? '취소' : '내가 할게').appendTo(this);
  });
}

function demoTakeRole(room, button) {
  var dropping = button.text() === '취소';
  var myCard = room.find('.board .tag.me').closest('.card');
  moveDemoCard(room, myCard, dropping ? NO_ROLE : button.closest('.column').data('role'));
}

// 카드를 누르면 실제 방과 같은 "어디로 옮길까요?" 창이 뜬다
function demoPickRole(room, card) {
  var now = card.closest('.column').data('role');
  if (now === TREASURER) {
    room.trigger('demo:did', ['info', '총무는 남의 돈도 적을 수 있어서 방장이나 지금 총무만 바꿔요.']);
    return;
  }
  var dialog = $('<dialog class="sheet">');
  var name = cardName(card);
  var pick = function (label, note, run) {
    $('<li>').append($('<button type="button" class="choice between">').prop('disabled', !run)
      .append($('<span>').text(label), $('<span class="muted small">').text(note)).on('click', function () {
        closeDialog(dialog[0]);
        run();
      })).appendTo(list);
  };
  var list = $('<ul class="picker-options">');
  if (name !== DEMO_ME) addSwapChoice(room, card, pick);
  room.find('.column').each(function () {
    var role = this.dataset.role;
    var count = $(this).find('.card').length;
    var note = this.dataset.capacity ? count + '/' + this.dataset.capacity : count + '명';
    if (this.dataset.capacity && count >= Number(this.dataset.capacity)) note += ' · 가득';
    if (role === TREASURER) note = '방장만 정해요';
    if (role === now) note = '지금 여기';
    pick(role, note, role === now || role === TREASURER ? null : function () { moveDemoCard(room, card, role); });
  });
  var close = $('<button type="button" class="btn block">').text('닫기')
    .on('click', function () { closeDialog(dialog[0]); });
  dialog.append($('<h2>').text(name + ' 님을 어디로 옮길까요?'), list, close)
    .on('close', function () { dialog.remove(); })
    .on('click', function (e) { if (e.target === this) closeDialog(this); });
  bindDialogSwipe(dialog);
  dialog.appendTo('body')[0].showModal();
}

// 둘의 역할이 다를 때만. 한쪽이 역할이 없으면 바꾸기가 아니라 넘겨받기·넘겨주기다
function addSwapChoice(room, card, pick) {
  var myCard = room.find('.board .tag.me').closest('.card');
  var myRole = myCard.closest('.column').data('role');
  var role = card.closest('.column').data('role');
  if (role === myRole) return;
  var label = '나와 역할 바꾸기';
  var ask = cardName(card) + ' 님과 역할을 바꿀까요?';
  if (myRole === NO_ROLE) {
    label = '내가 대신 할게';
    ask = cardName(card) + ' 님이 하던 일을 내가 할까요?';
  } else if (role === NO_ROLE) {
    label = '내 역할 넘기기';
    ask = '내 역할을 ' + cardName(card) + ' 님에게 넘길까요?';
  }
  pick(label, '', function () {
    askConfirm(ask, '바꾸기').done(function () {
      moveDemoCard(room, card, myRole);
      moveDemoCard(room, myCard, role);
    });
  });
}

function cardName(card) {
  return card.find('.strong').contents().first().text(); // 뒤의 "나" 표시는 뺀다
}

function moveDemoCard(room, card, role) {
  card.find('.muted').remove(); // 손으로 옮긴 사람은 까닭이 없다(실제 방과 같다)
  room.find('.column').filter(function () { return this.dataset.role === role; }).find('ul').append(card);
  drawTakeRoles(room);
  restartAnimation(card[0], 'moved');
  var where = role === NO_ROLE ? ' 님을 역할에서 뺐어요.' : ' 님을 ' + role + ' 칸으로 옮겼어요.';
  room.trigger('demo:did', ['role', cardName(card) + where]);
}

// 카톡으로 가는 글. 말투와 값은 서버가 보내는 것과 같다(NudgeService, ReminderService)
var DUES_TALK = { owner: '태윤 휴대폰', day: isoDate(today()), time: '9:12',
  text: '[강릉 동기모임] 지원 님이 콕! 회비 보내기 남았어요.' };
var EVE_TALK = { owner: '내 휴대폰', day: addDays(TRIP_START, -1), time: '7:00',
  text: '[강릉 동기모임] 내일 출발이에요.\n준호 차 · 오전 8시 · 합정역 2번 출구\n숙소: 사천진 오션뷰 독채{bring}'
    + '\n첫날 코스: 초당순두부마을 → 경포호 → 사천농협 하나로마트' };

// "2027-01-14" -> "1월 14일 목요일"(휴대폰 잠금 화면)
function longDay(iso) {
  var day = new Date(iso + 'T00:00:00');
  return day.getMonth() + 1 + '월 ' + day.getDate() + '일 ' + WEEKDAYS[day.getDay()] + '요일';
}

// 잠금 화면에 카톡이 온 모습. 알림을 누르면(잠금 화면 어디든) opened 를 부르고 닫힌다
function showTalk(holder, talk, opened) {
  var push = $('<button type="button" class="push">').append(
    $('<span class="push-top">').append($('<span class="push-icon" aria-hidden="true">'), $('<b>').text('TripMate'),
      $('<span class="push-when">').text('지금')),
    $('<span class="push-text">').text(talk.text),
    $('<span class="push-open">').text('열어 보기'));
  var lock = $('<div class="lock-screen">').append($('<span class="lock-owner">').text(talk.owner),
    $('<p class="lock-date">').text(longDay(talk.day)), $('<p class="lock-time">').text(talk.time), push);
  holder.find('.lock-screen').remove();
  holder.append(lock);
  buzz(STAMP_BUZZ);
  lock.one('click', function () { opened(lock); });
}

// 태윤을 콕 찌르면 태윤 휴대폰에 카톡이 울리고, 그걸 열면 회비를 낸다
function demoPoke(room, button) {
  button.prop('disabled', true).text('찔렀어요');
  room.trigger('demo:did', ['poke', '콕 찔렀어요. 태윤이한테 카톡이 가요.']);
  room.trigger('demo:talk', [DUES_TALK, function (lock) {
    lock.addClass('paid').append($('<p class="lock-paid">').append($('<b>').text('✓ 100,000원'), ' 회비 냈어요'));
    setTimeout(function () {
      lock.remove();
      room.trigger('demo:talk-closed');
      button.closest('.nudge').addClass('just-changed').empty()
        .append($('<span class="strong small">').text('✓ 태윤이가 방금 회비를 냈어요'));
      room.find('.dues-count').text('5/5명 냈어요');
      room.find('.dues-pot').text('회비 600,000원이 다 모였어요 (총무 몫 포함)');
      room.find('.dues-bar').css('width', '100%');
      room.trigger('demo:did', ['friend', '태윤이가 방금 회비를 냈어요.']);
    }, PAID_MS);
  }]);
}

// 출발 전날 저녁에 저절로 오는 카톡. 열면 내가 탈 차가 보인다
function demoEve(room) {
  var mine = room.find('.shop-row.mine').map(function () { return rowName($(this)); }).get().join(', ');
  var talk = $.extend({}, EVE_TALK, { text: EVE_TALK.text.replace('{bring}', mine && '\n챙길 것: ' + mine) });
  room.trigger('demo:talk', [talk, function (lock) {
    lock.remove();
    room.trigger('demo:talk-closed');
    restartAnimation(room.find('.car.mine')[0], 'just-changed');
    room.trigger('demo:did', ['eve', '내일은 준호 차예요. 오전 8시, 합정역!']);
  }]);
}

function demoReceive(room, button) {
  var done = button.attr('aria-pressed') !== 'true';
  button.attr('aria-pressed', done).text(done ? '✓ 받음' : '받았어요').closest('.settle-row').toggleClass('done', done);
  room.find('.settle-head').text(done ? '정산 끝! 더 주고받을 돈이 없어요' : '나는 30,200원 받아요');
  if (!done) return;
  delight(button);
  room.trigger('demo:did', ['received', '정산 끝! 내 몫은 다 맞췄어요.']);
}

// 준호 차(junho), 태윤 차(taeyun), 따로 가기(alone)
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
  var where = { junho: '준호 차에 탔어요. 모이는 곳은 합정역이에요.', taeyun: '태윤 차에 탔어요. 모이는 곳은 야탑역이에요.',
    alone: '따로 가기로 했어요. 기름값은 안 나눠요.' };
  room.trigger('demo:did', ['ride', where[car]]);
}
