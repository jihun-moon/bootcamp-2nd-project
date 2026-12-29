// 메모 탭: 다 같이 보는 메모, 살 것(양은 서버가 센다, ShoppingItem), 챙겨 갈 것, 나만 보는 내 짐.
// 누가 고치면 SSE(shopping)로 모두의 화면이 바뀐다. 내 짐은 나만 보니 알림이 없다
var tripId = $('body').data('trip-id');
var trip = null;
var board = null;
var packing = null;
var removedOpen = false; // 뺀 것을 펼쳤나. 다시 그려도 그대로 둔다
var drawLater = false;   // 쓴 돈을 적느라 미뤄 둔 다시 그리기가 있나

var SHOPPING_URL = '/api/trips/' + tripId + '/shopping';
var PACKING_URL = '/api/trips/' + tripId + '/packing';
var MAX_EXTRAS = 30; // ShoppingService.MAX_EXTRAS 와 같다
// 1인 고기 범위는 서버 검사(ShoppingDto.PlanRequest @Min(100) @Max(600))와 같다
var MEAT_MIN = 100, MEAT_MAX = 600, MEAT_STEP = 50;
var DRINK_LEVELS = [['LIGHT', '가볍게'], ['NORMAL', '보통'], ['HEAVY', '많이']];
// 집에 거의 다 있는 것. 이름은 20자 안(서버 ExtraRequest)
var HOME_ITEMS = ['고추장', '소금', '참기름', '식용유', '집게', '가위', '쿠킹호일', '키친타월', '위생장갑', '지퍼백'];

// ---- 메모 ----

var MEMO_SAVE_MS = 1000;
var memoTimer = null;
var memoSaving = false;

// 적는 중이면 남이 고친 글로 덮지 않는다. 저장할 때 합쳐진다
function renderMemo() {
  var typing = memoTimer || memoSaving || $('#memo').is(':focus') && $('#memo').val() !== board.memo;
  if (!typing) $('#memo').val(board.memo);
}

function saveMemoSoon() {
  clearTimeout(memoTimer);
  $('#memo-state').text('적는 중');
  memoTimer = setTimeout(saveMemo, MEMO_SAVE_MS);
}

// PUT: /api/trips/1/shopping/memo  { "memo": "숯은 펜션에 있대", "before": "" }
// before 는 내가 보고 고치기 시작한 글. 그사이 친구가 고쳤으면 409 가 와서 둘을 합쳐 다시 저장한다
function saveMemo() {
  clearTimeout(memoTimer);
  memoTimer = null;
  if (memoSaving) return saveMemoSoon();
  var memo = $('#memo').val();
  if (memo.trim() === board.memo) {
    $('#memo-state').text('');
    return;
  }
  memoSaving = true;
  api('PUT', SHOPPING_URL + '/memo', { memo: memo, before: board.memo }).done(function (res) {
    memoSaving = false;
    $('#memo-state').text('저장했어요');
    applyBoard(res);
  }).fail(function (xhr) {
    memoSaving = false;
    if (xhr.status === 409) return mergeMemo(memo);
    $('#memo-state').text('아직 저장 못 했어요');
  });
}

// 친구 글을 그대로 두고, 내 글에서 거기 없는 줄만 아래에 붙인다. 누구 것도 사라지지 않는다
function mergeMemo(mine) {
  api('GET', SHOPPING_URL).done(function (res) {
    var theirs = res.memo.split('\n');
    var added = mine.split('\n').filter(function (line) { return line.trim() && theirs.indexOf(line) < 0; });
    $('#memo').val(theirs.concat(added).join('\n').trim());
    board = res;
    saveMemo();
    showToast('친구가 방금 고친 글과 합쳤어요.');
  }).fail(function () { $('#memo-state').text('아직 저장 못 했어요'); });
}

// ---- 목록 셋 ----

var VIEWS = ['buy', 'bring', 'packing'];
function showView(view) {
  VIEWS.forEach(function (name) { $('#' + name + '-view').prop('hidden', name !== view); });
  $('#list-view button').each(function () { $(this).attr('aria-pressed', $(this).data('view') === view); });
  if (view === 'packing' && !packing) loadPacking();
  // 새로고침해도 보던 목록으로
  history.replaceState(null, '', view === 'buy' ? location.pathname : '#' + view);
}

// 장보기 API 는 모두 바뀐 장보기 목록을 돌려준다
function applyBoard(res) {
  board = res;
  render();
}

// 정해진 줄(items)과 직접 더한 줄(extras)을 한 목록으로. 직접 더한 줄은 id 가 있다
function linesOf(bring) {
  return board.items.concat(board.extras).filter(function (item) { return item.bring === bring; });
}

// "8명 · 2박"
function basisText() {
  return board.people + '명 · ' + (board.nights ? board.nights + '박' : '당일');
}

function render() {
  renderMemo();
  // 쓴 돈을 적는 중이면 남이 무언가 눌러도 다시 그리지 않는다(적던 숫자가 지워진다). 칸을 벗어난 뒤 그린다
  if ($('#buy-list input:focus').length) {
    drawLater = true;
    return;
  }
  drawLater = false;
  $('#shop-basis').text(basisText() + ' 기준');
  $('#shop-early').prop('hidden', trip.solo || board.people > 1 && !!trip.startDate);
  renderPlan();
  renderLines($('#buy-list'), linesOf(false));
  renderLines($('#bring-list'), linesOf(true));
  if (board.removed.length) $('#buy-list').append(removedBox());
  renderHomeItems();
  $('#shop-spent').text(board.spent ? won(board.spent) + ' 적음' : '');
  renderCounts();
}

// "살 것 3/14". 다 담았는지 목록을 열지 않아도 보인다
function renderCounts() {
  var count = function (view, name, lines, isDone) {
    var done = lines.filter(isDone).length;
    $('#list-view [data-view="' + view + '"]').text(name + (done ? ' ' + done + '/' + lines.length : ''));
  };
  var isChecked = function (item) { return item.checked; };
  count('buy', '살 것', linesOf(false), isChecked);
  count('bring', '챙겨 갈 것', linesOf(true), isChecked);
  if (packing) count('packing', '내 짐', packing, function (item) { return item.packed; });
}

// 묶음마다 이름을 달고 그 안은 줄로만. 묶음끼리는 한 상자처럼 붙는다(style.css .shop-list)
function renderLines(list, lines) {
  list.empty();
  var lastGroup = null;
  var rows = null;
  lines.forEach(function (item) {
    if (item.group !== lastGroup) {
      rows = $('<ul>');
      $('<li class="box shop-box">').append($('<h3 class="shop-group">').text(item.group), rows).appendTo(list);
      lastGroup = item.group;
    }
    rows.append(shopRow(item));
  });
}

function shopRow(item) {
  var name = $('<div class="shop-name">').append($('<span class="strong">').text(item.label),
    $('<b class="shop-qty">').text(item.quantity || ''));
  // 남이 챙기기로 한 것은 그 사람이 표시한다
  var others = item.bring && item.buyerId && item.buyerId !== trip.meId;
  var row = $('<li class="shop-row">').toggleClass('in-basket', item.checked);
  row.append(checkMark(item.label + (item.bring ? ' 챙겼어요' : ' 담았어요'), item.checked, others ? null : function () {
    check(item);
  }), name);
  return row.append(item.buyerId ? takenPart(item) : openPart(item));
}

// 담거나 챙긴 것을 누르는 동그라미. 흐려져서 남은 것만 눈에 들어온다
function checkMark(label, checked, toggle) {
  return $('<button type="button" class="basket">').attr({ 'aria-label': label, 'aria-pressed': checked })
    .prop('disabled', !toggle).click(toggle)
    .append($('<span class="progress-mark" aria-hidden="true">').text(checked ? '✓' : ''));
}

// PUT·DELETE: /api/trips/1/shopping/checked/SPEAKER   직접 더한 줄은 /extras/3/checked
function check(item) {
  var url = item.id ? itemUrl(item) + '/checked' : SHOPPING_URL + '/checked/' + item.key;
  api(item.checked ? 'DELETE' : 'PUT', url).done(function (res) {
    applyBoard(res);
    var all = linesOf(item.bring).every(function (line) { return line.checked; });
    if (all) showToast(item.bring ? '다 챙겼어요!' : '다 담았어요!');
  });
}

// 아직 아무도 안 맡은 줄: × 로 빼기, 챙겨 갈 것이면 "내가 챙길게"
function openPart(item) {
  var part = $('<div class="row">');
  // 기본 줄은 누구나, 직접 더한 줄은 더한 사람과 방장이 뺀다
  if (!item.id || item.addedById === trip.meId || findMe(trip).host) part.append(removeButton(item.label, function () {
    removeLine(item);
  }));
  if (item.bring && !trip.solo) {
    part.append($('<button type="button" class="btn take">').text('내가 챙길게').click(function () { claim(item); }));
  }
  return part;
}

function removeButton(label, remove) {
  return $('<button type="button" class="icon-btn remove-btn" title="빼기">')
    .attr('aria-label', label + ' 목록에서 빼기').click(remove);
}

// 누가 맡은 줄. 살 것에 이름이 붙은 줄은 "내가 살게"가 있던 때의 것이라 쓴 돈을 고칠 수 있게 남긴다
function takenPart(item) {
  if (item.buyerId === trip.meId) {
    if (!item.bring) return $('<div class="row">').append(amountInput(item), releaseButton(item, '취소'));
    return $('<button type="button" class="btn claimed" aria-pressed="true">').text('내가 챙겨요 ✓')
      .click(function () { release(item); });
  }
  var who = $('<span class="muted small">').text(withSubject(item.buyerName) + (item.bring ? ' 챙겨요' : ' 샀어요')
    + (item.amount ? ' · ' + won(item.amount) : ''));
  return findMe(trip).host ? $('<div class="row">').append(who, releaseButton(item, '취소')) : who;
}

function releaseButton(item, text) {
  return $('<button type="button" class="link small">').text(text)
    .attr('aria-label', item.buyerName + ' 님이 맡은 ' + item.label + ' 취소').click(function () { release(item); });
}

// 산 뒤 금액을 적으면 칸을 벗어날 때 저장(엔터도)
function amountInput(item) {
  var input = $('<input type="number" min="0" max="10000000" step="1" inputmode="numeric" class="shop-amount">')
    .attr('placeholder', '쓴 돈').attr('aria-label', item.label + ' 쓴 돈').val(item.amount || '');
  input.on('change', function () {
    var amount = input.val() === '' ? null : Number(input.val());
    if (amount !== item.amount) saveAmount(item, amount);
  }).on('keydown', function (e) { if (e.key === 'Enter') this.blur(); })
    // 바로 그리면 막 누르려던 단추가 사라져 안 눌린다
    .on('blur', function () { setTimeout(function () { if (drawLater) render(); }, 300); });
  return input;
}

// 우리한테 필요 없다고 뺀 기본 줄. 누구나 다시 넣는다
function removedBox() {
  var rows = board.removed.map(function (item) {
    var restore = $('<button type="button" class="btn small">').text('다시 넣기').click(function () { restoreItem(item); });
    var name = $('<div class="shop-name">').append($('<span>').text(item.label));
    return $('<li class="shop-row">').append(name, restore);
  });
  var box = $('<details class="box shop-box shop-others">').prop('open', removedOpen)
    .append($('<summary>').text('뺀 것 ' + board.removed.length + '개'), $('<ul>').append(rows));
  box.on('toggle', function () { removedOpen = this.open; });
  return $('<li>').append(box);
}

// 집에서 가져올 것. 누르면 "챙겨 갈 것"에 내 이름으로 붙는다. 벌써 목록에 있는 것은 뺀다
function renderHomeItems() {
  var labels = board.extras.map(function (extra) { return extra.label; });
  var left = HOME_ITEMS.filter(function (label) { return labels.indexOf(label) < 0; });
  var isOver = !!trip.endDate && trip.endDate < isoDate(new Date());
  $('#home-items').prop('hidden', isOver || !left.length);
  $('#home-list').empty().append(left.map(function (label) {
    return $('<button type="button" class="toggle">').text(label).attr('aria-label', label + ' 내가 챙길게')
      .click(function () { addExtra({ label: label, quantity: null, bring: true, mine: true }); });
  }));
}

// ---- 얼마나 살지 ----

function renderPlan() {
  var drinkButtons = DRINK_LEVELS.map(function (level) {
    return choiceButton(level[1], board.drinkLevel === level[0], function () { changePlan('drinkLevel', level[0]); });
  });
  var neckRemoved = board.removed.some(function (item) { return item.key === 'PORK_NECK'; });
  var neck = { key: 'PORK_NECK', label: '목살' };
  var meatButtons = [
    choiceButton('삼겹살·목살', !neckRemoved, function () { if (neckRemoved) restoreItem(neck); }),
    choiceButton('삼겹살만', neckRemoved, function () { if (!neckRemoved) removeLine(neck); })
  ];
  $('#shop-plan').empty().append(
    stepper('1인 고기', board.meatGrams, 'g', { step: MEAT_STEP, min: MEAT_MIN, max: MEAT_MAX, key: 'meatGrams' }),
    planChoice('고기 종류', meatButtons),
    stepper('술 마시는 사람', board.drinkers, '명', { step: 1, min: 0, max: board.people, key: 'drinkers' }),
    board.drinkers ? planChoice('술 양', drinkButtons) : null);
}

function stepper(label, value, unit, range) {
  var button = function (sign, name, delta) {
    var next = Math.min(range.max, Math.max(range.min, value + delta));
    return $('<button type="button" class="btn">').text(sign).attr('aria-label', label + ' ' + name)
      .prop('disabled', next === value).click(function () { changePlan(range.key, next); });
  };
  return $('<div class="between">').append($('<span>').text(label), $('<div class="stepper">').append(
    button('−', '줄이기', -range.step), $('<b>').text(value + unit), button('+', '늘리기', range.step)));
}

function planChoice(label, buttons) {
  return $('<div class="between">').append($('<span>').text(label),
    $('<div class="segmented plan-choice" role="group">').attr('aria-label', label).append(buttons));
}

function choiceButton(text, pressed, choose) {
  return $('<button type="button">').text(text).attr('aria-pressed', pressed).click(choose);
}

// PUT: /api/trips/1/shopping/plan  { "meatGrams": 300 }   바꾼 칸만 보낸다
function changePlan(key, value) {
  var body = {};
  body[key] = value;
  api('PUT', SHOPPING_URL + '/plan', body).done(applyBoard);
}

// ---- 줄 바꾸기 ----

function itemUrl(item) {
  return SHOPPING_URL + (item.id ? '/extras/' + item.id : '/items/' + item.key);
}

// PUT: /api/trips/1/shopping/items/SPEAKER  { "amount": null }   챙기기로 하기. 남이 먼저 눌렀으면 409
function claim(item) {
  api('PUT', itemUrl(item), { amount: null }).done(applyBoard).fail(function (xhr) {
    if (xhr.status !== 409) return;
    showToast('방금 다른 사람이 챙기기로 했어요.');
    loadBoard();
  });
}

// PUT: /api/trips/1/shopping/items/PORK_BELLY  { "amount": 32000 }   산 뒤 쓴 돈(비우면 null)
function saveAmount(item, amount) {
  api('PUT', itemUrl(item), { amount: amount }).done(function (res) {
    applyBoard(res);
    showToast('적었어요.');
  });
}

// DELETE: /api/trips/1/shopping/items/SPEAKER   내려놓기(맡은 사람이나 방장)
// DELETE: /api/trips/1/shopping/extras/3/claim   직접 더한 줄은 맡은 것만 내려놓는 주소가 따로다
function release(item) {
  api('DELETE', item.id ? itemUrl(item) + '/claim' : itemUrl(item)).done(function (res) {
    smoothly(function () { applyBoard(res); });
  });
}

// POST: /api/trips/1/shopping/extras  { "label": "마시멜로", "quantity": "2봉", "bring": false }
function addExtra(body) {
  return api('POST', SHOPPING_URL + '/extras', body).done(function (res) {
    applyBoard(res);
    showToast('"' + body.label + '" 더했어요.');
  }).fail(function (xhr) {
    if (xhr.status !== 409) return;
    showToast(board.extras.length >= MAX_EXTRAS ? '직접 더하는 건 ' + MAX_EXTRAS + '개까지예요.'
      : '"' + body.label + '" 이미 목록에 있어요.');
    loadBoard();
  });
}

// 살 것·챙겨 갈 것·내 짐의 더하기 칸. 더한 뒤 칸을 비우고 커서를 남겨 이어서 적는다
function onAdd(form, add) {
  form.on('submit', function (e) {
    e.preventDefault();
    var label = form.find('[name="label"]');
    var button = form.find('button').prop('disabled', true);
    add(label.val().trim(), (form.find('[name="quantity"]').val() || '').trim() || null).done(function () {
      form[0].reset();
      label.trigger('focus');
    }).always(function () { button.prop('disabled', false); });
  });
}

// DELETE: /api/trips/1/shopping/extras/3   직접 더한 줄은 지운다. 누가 맡은 줄이면 409
// PUT: /api/trips/1/shopping/removed/SOJU   기본 줄은 "뺀 것"으로 옮긴다
function removeLine(item) {
  var removing = item.id ? api('DELETE', itemUrl(item)) : api('PUT', removedUrl(item));
  removing.done(function (res) {
    smoothly(function () { applyBoard(res); });
    showToast('"' + item.label + '" 뺐어요.', function () { putBack(item); });
  }).fail(function (xhr) {
    if (xhr.status !== 409) return;
    showToast('맡은 사람이 있어요. 그 사람이 취소해야 뺄 수 있어요.');
    loadBoard();
  });
}

// 되돌리기. 직접 더한 줄은 지워졌으니 같은 이름으로 새로 더한다
function putBack(item) {
  if (!item.id) return restoreItem(item);
  var body = { label: item.label, quantity: item.quantity, bring: item.bring };
  api('POST', SHOPPING_URL + '/extras', body).done(applyBoard);
}

// DELETE: /api/trips/1/shopping/removed/SOJU   뺀 기본 줄 다시 넣기
function restoreItem(item) {
  api('DELETE', removedUrl(item)).done(function (res) {
    smoothly(function () { applyBoard(res); });
    showToast('"' + item.label + '" 다시 넣었어요.');
  });
}

function removedUrl(item) {
  return SHOPPING_URL + '/removed/' + item.key;
}

// ---- 내 짐 ----

// GET: /api/trips/1/packing  -> [{ "id": 3, "label": "휴대폰 충전기", "packed": false }]
function loadPacking() {
  api('GET', PACKING_URL).done(drawPacking);
}

function drawPacking(items) {
  packing = items;
  $('#packing-list').empty().append(items.map(function (item) {
    return $('<li class="shop-row">').toggleClass('in-basket', item.packed).append(
      checkMark(item.label + ' 챙겼어요', item.packed, function () { pack(item); }),
      $('<div class="shop-name">').append($('<span class="strong">').text(item.label)),
      removeButton(item.label, function () { unpack(item); }));
  }));
  renderCounts();
}

// PUT: /api/trips/1/packing/3  { "packed": true }
function pack(item) {
  api('PUT', PACKING_URL + '/' + item.id, { packed: !item.packed }).done(function () {
    item.packed = !item.packed;
    drawPacking(packing);
    if (packing.every(function (each) { return each.packed; })) showToast('내 짐 다 챙겼어요!');
  });
}

// DELETE: /api/trips/1/packing/3
function unpack(item) {
  api('DELETE', PACKING_URL + '/' + item.id).done(function () {
    drawPacking(packing.filter(function (each) { return each !== item; }));
    showToast('"' + item.label + '" 뺐어요.', function () { addPacking(item.label); });
  });
}

// POST: /api/trips/1/packing  { "label": "안대" }
function addPacking(label) {
  return api('POST', PACKING_URL, { label: label }).done(drawPacking).fail(function (xhr) {
    if (xhr.status === 409) showToast('이미 있거나 40개가 다 찼어요.');
  });
}

// 카톡 글: 메모, 살 것과 양, 챙겨 갈 것과 맡은 사람. 안 맡은 줄은 "누가?"로 남겨 단톡방에서 손 들게
function shareList() {
  var text = ['[' + trip.title + '] 메모 (' + basisText() + ')'];
  if (board.memo) text.push(board.memo);
  text.push('', '살 것');
  linesOf(false).forEach(function (item) {
    text.push('· ' + item.label + (item.quantity ? ' ' + item.quantity : ''));
  });
  text.push('', '챙겨 갈 것');
  linesOf(true).forEach(function (item) { text.push('· ' + item.label + ' · ' + (item.buyerName || '누가?')); });
  text.push(location.origin + '/join/' + trip.inviteCode);
  tellFriends(trip, 'SHOPPING_SET', text.join('\n'), '목록을 복사했어요. 단톡방에 붙여 넣어 주세요.');
}

// GET: /api/trips/1/shopping
// -> { "people", "nights", "drinkers", "meatGrams", "drinkLevel": "NORMAL", "spent", "perPerson", "memo",
//      "items": [{ "key", "label", "group", "quantity", "bring", "checked", "buyerId", "buyerName", "amount" }],
//      "extras": [{ "id", ..., "addedById" }], "removed": [{ "key": "SOJU", "label": "소주" }] }
function loadBoard() {
  return api('GET', SHOPPING_URL).done(applyBoard);
}

function applyTrip(loaded) {
  trip = loaded;
  // 혼자면 나눠 챙길 사람이 없어 내 짐 하나로 충분하다
  $('#list-view [data-view="bring"]').prop('hidden', trip.solo);
  $('#btn-shop-share, #memo-together').prop('hidden', trip.solo);
}

$(function () {
  $('#memo').on('input', saveMemoSoon).on('blur', function () { if (memoTimer) saveMemo(); });
  // 적고 바로 나가도 저장되게. 화면이 가려질 때가 휴대폰에서 믿을 수 있는 마지막 때다
  $(document).on('visibilitychange', function () { if (document.hidden && memoTimer) saveMemo(); });
  $('#list-view button').click(function () { showView($(this).data('view')); });
  [['#buy-form', false], ['#bring-form', true]].forEach(function (pair) {
    onAdd($(pair[0]), function (label, quantity) {
      return addExtra({ label: label, quantity: quantity, bring: pair[1] });
    });
  });
  onAdd($('#packing-form'), addPacking);
  $('#btn-receipt').attr('href', '/trips/' + tripId + '/receipt?kind=FOOD#settle-form');
  $('#btn-shop-share').text(tellLabel('카톡으로 목록 보내기', '목록 복사하기')).click(shareList);
  loadTrip(tripId).done(function (res) {
    applyTrip(res);
    loadBoard().done(function () {
      var asked = location.hash.slice(1);
      if (VIEWS.indexOf(asked) > 0) showView(asked);
    });
    whenSeen($('#buy-form')[0], function () { loadMarts(trip); }); // 바로 아래가 지도 자리
    listen(tripId, function (changed) {
      if (changed === 'members' || changed === 'all' || changed === 'trip') {
        loadTrip(tripId).done(function (changedTrip) { applyTrip(changedTrip); loadBoard(); });
      } else if (changed === 'shopping') {
        loadBoard();
      } else if (changed === 'cars') {
        refreshMarts(trip);
      }
    });
  });
});
