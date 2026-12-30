// 메모 탭: 다 같이 보는 메모, 살 양 기준(서버가 센다, ShoppingItem), 챙겨 갈 것, 나만 보는 내 짐.
// 누가 고치면 SSE(shopping)로 모두의 화면이 바뀐다. 내 짐은 나만 보니 알림이 없다
var tripId = $('body').data('trip-id');
var trip = null;
var board = null;
var packing = null;
var removedOpen = false; // 뺀 것을 펼쳤나. 다시 그려도 그대로 둔다
var planOpen = false;    // 살 양 기준을 고치는 중인가
var drawLater = false;   // 쓴 돈을 적느라 미뤄 둔 다시 그리기가 있나
var canTell = false;     // 알리기는 친구 모두에게 가서 방장과 총무에게만 보인다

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

var memoEditing = false;

// 평소에는 눌러서 담는 글로 보이고, 수정을 누르거나 아직 빈 메모면 적는 칸이 나온다.
// 적는 중이면 남이 고친 글로 덮지 않는다. 저장할 때 합쳐진다
function renderMemo() {
  var typing = memoTimer || memoSaving || $('#memo').is(':focus') && $('#memo').val() !== board.memo;
  if (!typing) $('#memo').val(board.memo);
  var writing = memoEditing || !board.memo;
  $('#memo').prop('hidden', !writing);
  $('#memo-view, #memo-add').prop('hidden', writing);
  drawMemo($('#memo-view'), board.memo);
  editButton($('#btn-memo-edit').prop('hidden', !board.memo), '우리 메모', memoEditing ? '완료' : null);
  $('#btn-memo-ai').text(board.memo ? 'AI로 메모 정리' : 'AI로 메모 쓰기');
  $('#btn-shop-share').prop('hidden', !board.memo || !canTell);
  $('#memo-help').text((writing ? '"- "로 시작한 줄은 마트에서 눌러 담을 수 있어요. ' : '')
    + '계좌번호나 문 비밀번호는 적지 마세요.');
}

function openMemoEditor(open) {
  memoEditing = open;
  if (!open && memoTimer) saveMemo();
  renderMemo();
  if (open) $('#memo').trigger('focus');
}

// 빈 메모면 우리 인원에 맞는 초안을, 적힌 글이 있으면 정리를 부탁한다. AI 는 단추만 만들고 저장은 사람이 누른다
function askMemo() {
  openAssistant();
  askAssistant(board.memo ? '우리 메모 정리하고 빠진 것도 찾아 줘' : '우리 인원에 맞게 장보기 메모 써 줘');
}

// PUT: /api/trips/1/shopping/memo/lines  { "text": "삼겹살 2kg", "checked": true }   담았어요
function checkMemoItem(button) {
  var checked = button.attr('aria-pressed') !== 'true';
  delight(button.children('.progress-mark'));
  api('PUT', SHOPPING_URL + '/memo/lines', { text: button.attr('data-memo-item'), checked: checked })
    .done(function (res) {
      applyBoard(res);
      if (checked && !$('#memo-view [aria-pressed="false"]').length) showToast('다 담았어요!');
    }).fail(function (xhr) {
      if (xhr.status !== 404) return;
      showToast('친구가 방금 고친 줄이에요. 새로 불러왔어요.');
      loadBoard();
    });
}

// POST: /api/trips/1/shopping/memo/lines  { "text": "마시멜로 2봉 (예린)" }   누가 부탁했는지 이름을 붙인다
function addMemoLine(label) {
  var text = label + (trip.solo ? '' : ' (' + findMe(trip).name + ')');
  return api('POST', SHOPPING_URL + '/memo/lines', { text: text }).done(function (res) {
    applyBoard(res);
    showToast('"' + label + '" 메모에 추가했어요.');
  }).fail(function (xhr) {
    if (xhr.status === 409) showToast('메모가 가득 찼어요. 수정에서 줄여 주세요.');
  });
}

function putAmountsInMemo() {
  var memo = memoWithAmounts(board.memo, amountItems());
  api('PUT', SHOPPING_URL + '/memo', { memo: memo, before: board.memo }).done(function (res) {
    applyBoard(res);
    glideTo($('#memo-view'));
    showToast('메모에 추가했어요. 필요 없는 건 수정에서 지우세요.');
  }).fail(function (xhr) {
    if (xhr.status === 409) return loadBoard();
    if (xhr.status === 400) showToast('메모가 가득 찼어요. 수정에서 줄여 주세요.');
  });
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
    // 그사이 친구가 담았다고 누른 줄("- " → "✓ ")은 같은 줄이다
    var known = theirs.map(memoText);
    var added = mine.split('\n').filter(function (line) { return line.trim() && known.indexOf(memoText(line)) < 0; });
    $('#memo').val(theirs.concat(added).join('\n').trim());
    board = res;
    saveMemo();
    showToast('친구가 방금 고친 글과 합쳤어요.');
  }).fail(function () { $('#memo-state').text('아직 저장 못 했어요'); });
}

function memoText(line) {
  return line.trim().replace(/^[-✓] /, '');
}

// ---- 아래 목록 ----

var VIEWS = ['buy', 'bring', 'packing'];
function showView(view) {
  VIEWS.forEach(function (name) { $('#' + name + '-view').prop('hidden', name !== view); });
  $('#list-view button').each(function () { $(this).attr('aria-pressed', $(this).data('view') === view); });
  // 새로고침해도 보던 목록으로
  history.replaceState(null, '', view === 'buy' ? location.pathname : '#' + view);
  return view === 'packing' && !packing ? loadPacking() : null;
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
  $('#shop-need').prop('hidden', isTripOver(trip));
  $('#shop-early').prop('hidden', trip.solo || board.people > 1 && !!trip.startDate);
  renderPlan();
  drawAmounts($('#shop-amounts'), amountItems());
  renderNextShopping();
  renderLines($('#buy-list'), [{ name: '전에 적은 살 것', lines: oldBuyLines() }]);
  renderLines($('#bring-list'), bringGroups());
  if (removedBring().length) $('#bring-list').append(removedBox());
  renderHomeItems();
  renderCounts();
}

// 초록 단추는 지금 할 일 하나. 떠나기 전날까지는 살 것을 메모에 넣기, 그 뒤로는 산 돈을 적기
function renderNextShopping() {
  var goingToBuy = !!trip.startDate && daysFromToday(trip.startDate) <= 1;
  $('#btn-amounts').toggleClass('primary', !goingToBuy)
    .prop('hidden', MEMO_TO_BUY.test(board.memo) || !amountItems().length);
  $('#shop-receipt').prop('hidden', !goingToBuy && !board.spent);
  $('#btn-receipt').toggleClass('primary', goingToBuy);
  $('#shop-spent').text(board.spent ? won(board.spent) + ' 적음' : '');
}

// 살 양의 기준이 되는 기본 줄
function amountItems() {
  return board.items.filter(function (item) { return !item.bring; });
}

// 살 것을 줄마다 나눠 맡던 때 더하거나 맡은 줄
function oldBuyLines() {
  return linesOf(false).filter(function (item) { return item.id || item.buyerId; });
}

// 누가 챙기는지로 나눈다. 묶음마다 할 일이 하나라 단추도 줄마다 하나뿐이다:
// 아무도 안 맡은 것은 "내가 챙길게", 내가 맡은 것은 가방에 넣고 동그라미, 친구가 맡은 것은 보기만
function bringGroups() {
  var lines = linesOf(true);
  var isMine = function (item) { return item.buyerId === trip.meId; };
  return [
    { name: '아직 아무도 안 챙겨요', lines: lines.filter(function (item) { return !item.buyerId; }) },
    { name: '내가 챙길 것', lines: lines.filter(isMine) },
    { name: '친구가 챙길 것', lines: lines.filter(function (item) { return item.buyerId && !isMine(item); }) }
  ];
}

function removedBring() {
  return board.removed.filter(function (item) { return item.bring; });
}

// "챙겨 갈 것 3/9". 다 챙겼는지 목록을 열지 않아도 보인다
function renderCounts() {
  var count = function (view, name, lines, isDone) {
    var done = lines.filter(isDone).length;
    $('#list-view [data-view="' + view + '"]').text(name + (done ? ' ' + done + '/' + lines.length : ''));
  };
  var isChecked = function (item) { return item.checked; };
  count('bring', '챙겨 갈 것', linesOf(true), isChecked);
  if (packing) count('packing', '내 짐', packing, function (item) { return item.packed; });
}

// 묶음마다 이름을 달고 그 안은 줄로만. 묶음끼리는 한 상자처럼 붙는다(style.css .shop-list)
function renderLines(list, groups) {
  list.empty();
  groups.forEach(function (group) {
    if (!group.lines.length) return;
    $('<li class="box shop-box">').append($('<h3 class="shop-group">').text(group.name),
      $('<ul>').append(group.lines.map(shopRow))).appendTo(list);
  });
}

function shopRow(item) {
  var row = $('<li class="shop-row">').toggleClass('in-basket', item.checked);
  if (item.bring && item.buyerId === trip.meId) {
    row.append(shopCheck(item.label, item.quantity, item.checked).click(function () { check(item); }));
  } else {
    row.append(shopName(item.label, item.quantity));
  }
  return row.append(item.buyerId ? takenPart(item) : openPart(item));
}

// PUT·DELETE: /api/trips/1/shopping/checked/SPEAKER   직접 더한 줄은 /extras/3/checked
function check(item) {
  var url = item.id ? itemUrl(item) + '/checked' : SHOPPING_URL + '/checked/' + item.key;
  api(item.checked ? 'DELETE' : 'PUT', url).done(function (res) {
    applyBoard(res);
    var mine = linesOf(true).filter(function (line) { return line.buyerId === trip.meId; });
    if (mine.every(function (line) { return line.checked; })) showToast('내가 챙길 것은 다 챙겼어요!');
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
    part.append($('<button type="button" class="btn take">').text('내가 할게').click(function () { claim(item); }));
  }
  return part;
}

function removeButton(label, remove) {
  return $('<button type="button" class="icon-btn remove-btn" title="삭제">')
    .attr('aria-label', label + ' 삭제').click(remove);
}

// 누가 맡은 줄. 살 것에 이름이 붙은 줄은 "내가 살게"가 있던 때의 것이라 쓴 돈을 고칠 수 있게 남긴다
function takenPart(item) {
  if (item.buyerId === trip.meId) {
    return $('<div class="row">').append(item.bring ? null : amountInput(item), releaseButton(item, '취소'));
  }
  var did = item.checked ? ' 챙겼어요 ✓' : ' 챙겨요';
  var who = $('<span class="muted small">').text(withSubject(item.buyerName) + (item.bring ? did : ' 샀어요')
    + (item.amount ? ' · ' + won(item.amount) : ''));
  return findMe(trip).host ? $('<div class="row">').append(who, releaseButton(item, '취소')) : who;
}

function releaseButton(item, text) {
  return $('<button type="button" class="link small">').text(text)
    .attr('aria-label', item.buyerName + ' 님이 맡은 ' + item.label + ' 취소').click(function () { release(item); });
}

// 산 뒤 금액을 적으면 칸을 벗어날 때 저장(엔터도)
function amountInput(item) {
  var input = $('<input type="text" inputmode="numeric" autocomplete="off" maxlength="10" class="shop-amount money">')
    .attr('placeholder', '쓴 돈').attr('aria-label', item.label + ' 쓴 돈').val(commaNumber(item.amount || ''));
  input.on('change', function () {
    var amount = numberIn(input);
    if (amount !== item.amount) saveAmount(item, amount);
  }).on('keydown', function (e) { if (e.key === 'Enter') this.blur(); })
    // 바로 그리면 막 누르려던 단추가 사라져 안 눌린다
    .on('blur', function () { setTimeout(function () { if (drawLater) render(); }, 300); });
  return input;
}

// 우리한테 필요 없다고 뺀 기본 줄. 누구나 다시 넣는다
function removedBox() {
  var rows = removedBring().map(function (item) {
    var restore = $('<button type="button" class="btn small">').text('다시 추가').click(function () { restoreItem(item); });
    return $('<li class="shop-row">').append(shopName(item.label), restore);
  });
  var box = $('<details class="box shop-box shop-others">').prop('open', removedOpen)
    .append($('<summary>').text('삭제한 것 ' + removedBring().length + '개'), $('<ul>').append(rows));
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
    return $('<button type="button" class="toggle">').text(label).attr('aria-label', label + ' 내가 할게')
      .click(function () { addExtra({ label: label, quantity: null, bring: true, mine: true }); });
  }));
}

// ---- 얼마나 살지 ----

// 무엇으로 셌는지 한 줄. 예) 6명 · 2박 · 고기 1번(1인 300g) · 아침 1번 · 술 5명(보통)으로 셌어요.
function planText() {
  var words = [basisText(), '고기 ' + board.bbqMeals + '번' + (board.bbqMeals ? '(1인 ' + board.meatGrams + 'g)' : '')];
  if (board.breakfasts) words.push('아침 ' + board.breakfasts + '번');
  var level = DRINK_LEVELS.find(function (each) { return each[0] === board.drinkLevel; });
  if (board.drinkers) words.push('술 ' + board.drinkers + '명(' + level[1] + ')');
  return words.join(' · ') + '으로 셌어요.';
}

function renderPlan() {
  $('#shop-basis').text(planText());
  editButton($('#btn-plan'), '살 양 기준', planOpen ? '완료' : null);
  var drinkButtons = DRINK_LEVELS.map(function (level) {
    return choiceButton(level[1], board.drinkLevel === level[0], function () { changePlan('drinkLevel', level[0]); });
  });
  var neckRemoved = board.removed.some(function (item) { return item.key === 'PORK_NECK'; });
  var neck = { key: 'PORK_NECK', label: '목살' };
  var meatButtons = [
    choiceButton('삼겹살·목살', !neckRemoved, function () { if (neckRemoved) restoreItem(neck); }),
    choiceButton('삼겹살만', neckRemoved, function () { if (!neckRemoved) removeLine(neck); })
  ];
  var lastMeal = board.nights + 1;   // 서버(ShoppingService.board)와 같은 끝: 고기는 하루 한 번, 아침은 박 수만큼
  $('#shop-plan').empty().append(
    stepper('고기 굽기', board.bbqMeals, '번', { step: 1, min: 0, max: lastMeal, key: 'bbqMeals' }),
    board.nights ? stepper('아침 해 먹기', board.breakfasts, '번',
      { step: 1, min: 0, max: board.nights, key: 'breakfasts' }) : null,
    !board.bbqMeals ? null : stepper('1인 고기', board.meatGrams, 'g',
      { step: MEAT_STEP, min: MEAT_MIN, max: MEAT_MAX, key: 'meatGrams' }),
    !board.bbqMeals ? null : planChoice('고기 종류', meatButtons),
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
  api('PUT', itemUrl(item), { amount: null }).done(function (res) {
    smoothly(function () { applyBoard(res); });
    showToast('"' + item.label + '" 내가 챙길 것에 추가했어요.');
  }).fail(function (xhr) {
    if (xhr.status !== 409) return;
    showToast('방금 다른 사람이 챙기기로 했어요.');
    loadBoard();
  });
}

// PUT: /api/trips/1/shopping/items/PORK_BELLY  { "amount": 32000 }   산 뒤 쓴 돈(비우면 null)
function saveAmount(item, amount) {
  api('PUT', itemUrl(item), { amount: amount }).done(function (res) {
    applyBoard(res);
    showToast('저장했어요.');
  });
}

// DELETE: /api/trips/1/shopping/items/SPEAKER   맡은 것 취소(맡은 사람이나 방장)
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
    showToast('"' + body.label + '" 추가했어요.');
  }).fail(function (xhr) {
    if (xhr.status !== 409) return;
    showToast(board.extras.length >= MAX_EXTRAS ? '직접 더하는 건 ' + MAX_EXTRAS + '개까지예요.'
      : '"' + body.label + '" 이미 목록에 있어요.');
    loadBoard();
  });
}

// 메모·챙겨 갈 것·내 짐의 추가 칸. 더한 뒤 칸을 비우고 커서를 남겨 이어서 적는다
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
    showToast('"' + item.label + '" 삭제했어요.', function () { putBack(item); });
  }).fail(function (xhr) {
    if (xhr.status !== 409) return;
    showToast('맡은 사람이 있어요. 그 사람이 취소해야 삭제할 수 있어요.');
    loadBoard();
  });
}

// 되돌리기. 직접 더한 줄은 지워졌으니 같은 이름으로 새로 더한다
function putBack(item) {
  if (!item.id) return restoreItem(item);
  var body = { label: item.label, quantity: item.quantity, bring: item.bring };
  api('POST', SHOPPING_URL + '/extras', body).done(applyBoard);
}

// DELETE: /api/trips/1/shopping/removed/SOJU   삭제한 기본 줄 다시 추가
function restoreItem(item) {
  api('DELETE', removedUrl(item)).done(function (res) {
    smoothly(function () { applyBoard(res); });
    showToast('"' + item.label + '" 다시 추가했어요.');
  });
}

function removedUrl(item) {
  return SHOPPING_URL + '/removed/' + item.key;
}

// ---- 내 짐 ----

// GET: /api/trips/1/packing  -> [{ "id": 3, "label": "휴대폰 충전기", "packed": false }]
function loadPacking() {
  return api('GET', PACKING_URL).done(drawPacking);
}

function drawPacking(items) {
  packing = items;
  $('#packing-list').empty().append(items.map(function (item) {
    return $('<li class="shop-row">').toggleClass('in-basket', item.packed).append(
      shopCheck(item.label, null, item.packed).click(function () { pack(item); }),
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
    showToast('"' + item.label + '" 삭제했어요.', function () { addPacking(item.label); });
  });
}

// POST: /api/trips/1/packing  { "label": "안대" }
function addPacking(label) {
  return api('POST', PACKING_URL, { label: label }).done(drawPacking).fail(function (xhr) {
    if (xhr.status === 409) showToast('이미 있거나 40개가 다 찼어요.');
  });
}

// 카톡 글: 메모와 챙겨 갈 것, 맡은 사람. 안 맡은 줄은 "누가?"로 남겨 단톡방에서 손 들게
function shareList() {
  var text = ['[' + trip.title + '] 메모 (' + basisText() + ')'];
  text.push(board.memo, '', '챙겨 갈 것');
  linesOf(true).forEach(function (item) { text.push('· ' + item.label + ' · ' + (item.buyerName || '누가?')); });
  text.push(location.origin + '/join/' + trip.inviteCode);
  tellFriends(trip, 'SHOPPING_SET', text.join('\n'));
}

// GET: /api/trips/1/shopping
// -> { "people", "nights", "bbqMeals", "breakfasts", "drinkers", "meatGrams", "drinkLevel": "NORMAL",
//      "spent", "perPerson", "memo",
//      "items": [{ "key", "label", "group", "quantity", "bring", "checked", "buyerId", "buyerName", "amount" }],
//      "extras": [{ "id", ..., "addedById" }], "removed": [{ "key", "label", "bring": true }] }
function loadBoard() {
  return api('GET', SHOPPING_URL).done(applyBoard);
}

function applyTrip(loaded) {
  trip = loaded;
  loadCanTell();
  // 혼자면 나눠 챙길 사람이 없어 내 짐 하나로 충분하다
  $('#list-view [data-view="bring"]').prop('hidden', trip.solo);
}

// 총무인지는 역할판에만 있다. 방장이거나 둘이 가면 물어볼 것이 없다
function loadCanTell() {
  canTell = trip.duo || findMe(trip).host && !trip.solo;
  if (canTell || trip.solo) return;
  api('GET', '/api/trips/' + tripId + '/roles').done(function (roles) {
    var mine = roles.assignments.find(function (each) { return each.memberId === trip.meId; });
    canTell = !!mine && roles.roles.some(function (role) { return role.hostOnly && role.id === mine.roleId; });
    if (board) renderMemo();
  });
}

$(function () {
  $('#memo').on('input', function () {
    memoEditing = true;   // 빈 메모에 첫 글자가 저장돼도 적던 칸이 닫히지 않게
    saveMemoSoon();
  }).on('blur', function () { if (memoTimer) saveMemo(); });
  // 적고 바로 나가도 저장되게. 화면이 가려질 때가 휴대폰에서 믿을 수 있는 마지막 때다
  $(document).on('visibilitychange', function () { if (document.hidden && memoTimer) saveMemo(); });
  $('#list-view button').click(function () { showView($(this).data('view')); });
  $('#btn-memo-edit').click(function () { openMemoEditor(!memoEditing); });
  $('#btn-memo-ai').click(askMemo);
  $('#btn-plan').click(function () {
    planOpen = !planOpen;
    renderPlan();
    if (planOpen) unfold($('#shop-plan'));
    else fold($('#shop-plan'));
  });
  $('#btn-amounts').click(putAmountsInMemo);
  $('#memo-view').on('click', '[data-memo-item]', function () { checkMemoItem($(this)); });
  onAdd($('#memo-add'), addMemoLine);
  onAdd($('#bring-form'), function (label, quantity) {
    return addExtra({ label: label, quantity: quantity, bring: true });
  });
  onAdd($('#packing-form'), addPacking);
  $('#btn-receipt').attr('href', '/trips/' + tripId + '/receipt?kind=FOOD#settle-form');
  $('#btn-shop-share').click(shareList);
  loadTrip(tripId).done(function (res) {
    applyTrip(res);
    loadBoard().done(function () {
      var asked = location.hash.slice(1);
      if (VIEWS.indexOf(asked) <= 0) return;
      // "내 짐 챙기기"를 누르고 온 사람에게 메모부터 보이지 않게. 목록이 그려져야 거기까지 내려간다
      $.when(showView(asked)).done(function () { $('#list-view')[0].scrollIntoView(); });
    });
    whenSeen($('#shop-amounts')[0], function () { loadMarts(trip); }); // 바로 아래가 지도 자리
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
