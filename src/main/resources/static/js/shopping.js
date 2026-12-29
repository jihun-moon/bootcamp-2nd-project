// 장보기: 양은 서버가 센다(ShoppingItem). 화면은 "내가 살게"와 쓴 돈만 받는다. 누가 맡으면 SSE(shopping)로 모두의 화면이 바뀐다
var tripId = $('body').data('trip-id');
var trip = null;
var board = null;
var eachAmount = false; // 줄마다 쓴 돈 칸을 폈나
var BASKET_KEY = 'tripmate.basket.' + tripId; // 마트에서 담은 줄(localStorage). 장 보는 그 휴대폰에만 남긴다
var basket = readBasket();
var othersOpen = false; // 친구들이 맡은 것을 펼쳤나. 다시 그려도 그대로 둔다
var removedOpen = false; // 뺀 것을 펼쳤나
var FOLD_OTHERS_FROM = 3; // 친구들이 맡은 줄이 이만큼 모이면 접는다
var drawLater = false; // 쓴 돈을 적느라 미뤄 둔 다시 그리기가 있나

// 1인 고기 범위는 서버 검사(ShoppingDto.PlanRequest @Min(100) @Max(600))와 같다
var MAX_EXTRAS = 30; // ShoppingService.MAX_EXTRAS 와 같다
// 집에 있을 만하고 사면 남는 것. instead 는 이걸 챙기면 안 사도 되는 기본 줄(ShoppingItem)
var HOME_ITEMS = [
  { label: '쌈장·고추장', instead: 'SSAMJANG' },
  { label: '소금·후추' },
  { label: '참기름·간장' },
  { label: '식용유' },
  { label: '젓가락·그릇·컵', instead: 'DISPOSABLES' },
  { label: '집게·가위' },
  { label: '쿠킹호일·키친타월' },
  { label: '위생장갑·지퍼백' }
];
var MEAT_MIN = 100, MEAT_MAX = 600, MEAT_STEP = 50;

// 장보기 API 는 모두 바뀐 장보기 목록을 돌려준다
function applyBoard(res) {
  board = res;
  render();
}

// 정해진 줄(items)과 직접 더한 줄(extras)을 한 목록으로. 직접 더한 줄은 id 가 있다
function allLines() {
  return board.items.concat(board.extras);
}

// "8명 · 2박"
function basisText() {
  return board.people + '명 · ' + (board.nights ? board.nights + '박' : '당일');
}

function render() {
  // 쓴 돈을 적는 중이면 남이 무언가 맡아도 다시 그리지 않는다(적던 숫자가 지워진다). 칸을 벗어난 뒤 그린다
  if ($('#shop-list input:focus').length) {
    drawLater = true;
    return;
  }
  drawLater = false;
  var lines = allLines();
  $('#shop-basis').text(basisText() + ' 기준');
  renderPlan();
  renderSaving();
  renderClaimAll(lines);
  renderLines(lines);
  renderSpent(lines);
}

// 펜션이 흔히 빌려주거나 바베큐 값에 넣어 두는 것(ShoppingItem 이름)
var STAY_ITEMS = ['CHARCOAL', 'DISPOSABLES'];

// 이미 누가 챙기기로 한 것과 목록에 없는 것은 빠진다. 다녀왔으면 상자째 숨긴다
function renderSaving() {
  var home = HOME_ITEMS.filter(function (item) {
    return !board.extras.some(function (extra) { return extra.label === item.label; });
  });
  var atStay = isDayTrip(trip) ? [] : board.items.filter(function (item) {
    return STAY_ITEMS.indexOf(item.key) >= 0 && !item.buyerId;
  });
  var tips = savingTips();
  $('#saving').prop('hidden', isTripOver() || !(home.length || atStay.length || tips.length));
  $('#saving-home').prop('hidden', !home.length);
  $('#saving-stay').prop('hidden', !atStay.length);
  $('#saving-tips').prop('hidden', !tips.length);
  $('#home-list').empty().append(home.map(function (item) {
    return $('<button type="button" class="toggle">').text(item.label)
      .attr('aria-label', item.label + ' 내가 챙길게').click(function () { bringFromHome(item, $(this)); });
  }));
  $('#stay-list').empty().append(atStay.map(function (item) {
    return $('<button type="button" class="toggle">').text(item.label)
      .attr('aria-label', item.label + ' 숙소에 있어요').click(function () { removeLine(item); });
  }));
  $('#tip-list').empty().append(tips.map(function (tip) { return $('<li>').text(tip); }));
}

// 이 방 목록과 양에 맞는 말만. 값은 마트마다 달라 얼마 아낀다고는 적지 않는다
function savingTips() {
  var line = function (key) { return board.items.find(function (item) { return item.key === key; }); };
  var tips = [];
  if (line('PORK_BELLY')) tips.push('고기는 양이 많으니 큰 팩으로 사서 나눠 구워요. 팩에 적힌 100g 값으로 견줘요.');
  if (line('BEER') || line('SOJU')) tips.push('술은 낱개 말고 묶음으로 사고, 모자라면 숙소 근처에서 더 사요. 남기기 쉬워요.');
  if (line('RICE') && line('RAMEN')) tips.push('햇반과 라면은 한 사람에 하나씩 잡혀 있어요. 아침에 하나만 먹을 거면 한쪽을 빼요.');
  if (line('LETTUCE')) tips.push('쌈채소는 남으면 버려요. 저녁마다 조금씩 나눠 쓸 만큼만 사요.');
  return tips;
}

// POST: /api/trips/1/shopping/extras  { "label": "쌈장·고추장", "quantity": null, "bring": true, "mine": true }
// 살 것에 같은 게 있고 아직 아무도 안 맡았으면 거기서 뺀다("뺀 것"에서 다시 넣을 수 있다)
function bringFromHome(item, button) {
  button.prop('disabled', true);
  var body = { label: item.label, quantity: null, bring: true, mine: true };
  api('POST', '/api/trips/' + tripId + '/shopping/extras', body).done(function (res) {
    applyBoard(res);
    var buying = board.items.find(function (line) { return line.key === item.instead && !line.buyerId; });
    if (!buying) {
      showToast('내가 챙기는 걸로 적었어요.');
      return;
    }
    api('PUT', removedUrl(buying)).done(function (changed) {
      applyBoard(changed);
      showToast('내가 챙겨요. 살 것에서 "' + buying.label + '" 뺐어요.');
    });
  }).fail(function (xhr) {
    button.prop('disabled', false);
    if (xhr.status !== 409) return;
    showToast(board.extras.length >= MAX_EXTRAS ? '직접 더하는 건 ' + MAX_EXTRAS + '개까지예요.'
      : '방금 다른 사람이 챙기기로 했어요.');
    loadBoard();
  });
}

// 묶음마다 이름을 달고 그 안은 줄로만. 묶음끼리는 한 상자처럼 붙는다(style.css .shop-list)
function renderLines(lines) {
  var list = $('#shop-list').empty();
  var others = lines.filter(function (item) { return item.buyerId && item.buyerId !== trip.meId; });
  // 다녀온 뒤나 내가 할 것이 하나도 없을 때는 접지 않는다(접으면 빈 화면이 된다)
  var foldOthers = others.length >= FOLD_OTHERS_FROM && others.length < lines.length && !isTripOver();
  var lastGroup = null;
  var rows = null;
  lines.forEach(function (item) {
    if (foldOthers && others.indexOf(item) >= 0) return;
    if (item.group !== lastGroup) {
      rows = $('<ul>');
      $('<li class="box shop-box">').append($('<h3 class="shop-group">').text(item.group), rows).appendTo(list);
      lastGroup = item.group;
    }
    rows.append(shopRow(item));
  });
  if (foldOthers) list.append(othersBox(others));
  if (board.removed.length) list.append(removedBox());
}

function shopRow(item) {
  var row = $('<li class="shop-row">').toggleClass('taken', !!item.buyerId)
    .toggleClass('mine', item.buyerId === trip.meId);
  var name = $('<span class="strong">').text(item.label);
  if (item.buyerId === trip.meId && !isTripOver()) row.append(basketMark(item, row));
  row.append($('<div class="shop-name">').append(name, $('<b class="shop-qty">').text(item.quantity)));
  return row.append(claimPart(item));
}

// 친구들이 맡은 줄은 내가 누를 것이 없다. 맨 아래에 접어 두고 아직 남은 것만 위에 보인다
function othersBox(others) {
  var box = $('<details class="box shop-box shop-others">').prop('open', othersOpen)
    .append($('<summary>').text('친구들이 맡은 것 ' + others.length + '개'), $('<ul>').append(others.map(shopRow)));
  box.on('toggle', function () { othersOpen = this.open; });
  return $('<li>').append(box);
}

// 우리한테 필요 없다고 뺀 기본 줄. 누구나 다시 넣는다
function removedBox() {
  var box = $('<details class="box shop-box shop-others">').prop('open', removedOpen)
    .append($('<summary>').text('뺀 것 ' + board.removed.length + '개'), $('<ul>').append(board.removed.map(removedRow)));
  box.on('toggle', function () { removedOpen = this.open; });
  return $('<li>').append(box);
}

function removedRow(item) {
  var restore = $('<button type="button" class="btn small">').text('다시 넣기').click(function () { restoreItem(item); });
  return $('<li class="shop-row">').append($('<div class="shop-name">').append($('<span>').text(item.label)), restore);
}

// 마트에서 하나씩 담으며 누르는 동그라미. 담은 줄은 흐려져서 남은 것만 눈에 들어온다
function basketMark(item, row) {
  var key = String(item.id || item.key);
  var mark = $('<button type="button" class="basket">').attr('aria-label', item.label + ' 담았어요');
  var show = function () {
    var inBasket = basket.indexOf(key) >= 0;
    row.toggleClass('in-basket', inBasket);
    mark.attr('aria-pressed', inBasket).empty()
      .append($('<span class="progress-mark" aria-hidden="true">').text(inBasket ? '✓' : ''));
  };
  show();
  return mark.click(function () {
    basket = basket.indexOf(key) >= 0 ? basket.filter(function (other) { return other !== key; }) : basket.concat(key);
    try { localStorage.setItem(BASKET_KEY, JSON.stringify(basket)); } catch (e) { /* 이 화면에서만 기억한다 */ }
    show();
    if ($('.shop-row.mine').length === $('.shop-row.in-basket').length) showToast('다 담았어요!');
  });
}

function readBasket() {
  try { return JSON.parse(localStorage.getItem(BASKET_KEY)) || []; } catch (e) { return []; }
}

// 다녀온 뒤에는 "남은 것 다 내가 살게"를 권하지 않는다. 쓴 돈은 줄마다 그대로 적을 수 있다
function isTripOver() {
  return !!trip.endDate && trip.endDate < isoDate(new Date());
}

function renderSpent(lines) {
  var claimed = lines.filter(function (i) { return i.buyerId; }).length;
  $('#shop-bar').empty().append(progressBar(claimed, lines.length));
  rollText($('#shop-spent'), board.spent ? won(board.spent) + ' · 1인 평균 ' + won(board.perPerson) : '아직 없음');
  var who = claimed + '/' + lines.length + '개 맡음';
  if (claimed === lines.length) who += ' · 다 맡았어요';
  else if (!isTripOver()) who += ' · 남은 건 "내가 살게"를 눌러 주세요';
  $('#shop-who').text(who);

  // 내가 살 것이 있을 때만. 마트 영수증은 한 장이라 합계 한 번이 먼저, 줄마다 적는 칸은 펼치는 사람에게만
  var mine = lines.filter(function (line) { return line.buyerId === trip.meId && !line.bring; });
  $('#shop-write').prop('hidden', !mine.length);
  $('#shop-write-note').text(trip.rules.drinksSeparate
    ? '술값은 마신 사람끼리 나누니 술은 따로 적고, 나머지만 합계로 적어요.'
    : '영수증 합계를 한 번만 적으면 정산까지 넘어가요.');
  $('#btn-each-amount').text(eachAmount ? '따로 적기 닫기' : '하나씩 따로 적기').attr('aria-expanded', eachAmount);
}

// 안 맡은 살 것이 둘 이상이면 한 번에 맡는다(장 보는 사람이 열한 번 누르지 않게). 챙겨 갈 것은 집마다 달라 뺀다
function renderClaimAll(lines) {
  var open = lines.filter(function (line) { return !line.buyerId && !line.bring; });
  $('#btn-claim-all').prop('hidden', open.length < 2 || isTripOver()).text('남은 것 다 내가 살게 (' + open.length + ')')
    .off('click').click(function () { claimAll(open, $(this)); });
}

// 줄마다 PUT 을 차례로 보낸다. 그사이 남이 먼저 맡은 줄(409)은 건너뛴다
function claimAll(items, button) {
  button.prop('disabled', true);
  var skipped = 0;
  var claimed = [];
  var chain = $.Deferred().resolve().promise();
  items.forEach(function (item) {
    chain = chain.then(function () {
      return api('PUT', itemUrl(item), { amount: null }).then(function (res) {
        claimed.push(item);
        applyBoard(res);
      }, function () {
        skipped += 1;
        return $.Deferred().resolve().promise();
      });
    });
  });
  chain.then(function () {
    button.prop('disabled', false);
    var message = claimed.length + '개를 내가 사기로 했어요.';
    if (skipped) message += ' ' + skipped + '개는 방금 다른 사람이 맡았어요.';
    if (claimed.length) showToast(message, function () { claimed.forEach(release); });
    else showToast(message);
    loadBoard();
  });
}

// 방장은 −/+ 로 바꾸고, 참여자는 읽기만
function renderPlan() {
  var host = findMe(trip).host;
  var stepper = function (label, value, unit, step, min, max, key) {
    var row = $('<div class="between">').append($('<span>').text(label));
    if (!host) return row.append($('<b>').text(value + unit));
    var change = function (delta) {
      var next = Math.min(max, Math.max(min, value + delta));
      if (next !== value) changePlan(key, next);
    };
    return row.append($('<div class="stepper">').append(
      $('<button type="button" class="btn">').text('−').attr('aria-label', label + ' 줄이기')
        .click(function () { change(-step); }),
      $('<b>').text(value + unit),
      $('<button type="button" class="btn">').text('+').attr('aria-label', label + ' 늘리기')
        .click(function () { change(step); })));
  };
  $('#shop-plan').empty().append(
    stepper('술 마시는 사람', board.drinkers, '명', 1, 0, board.people, 'drinkers'),
    stepper('1인 고기', board.meatGrams, 'g', MEAT_STEP, MEAT_MIN, MEAT_MAX, 'meatGrams'));
}

// PUT: /api/trips/1/shopping/plan  { "meatGrams": 300 }   바꾼 칸만 보낸다
function changePlan(key, value) {
  var body = {};
  body[key] = value;
  api('PUT', '/api/trips/' + tripId + '/shopping/plan', body).done(applyBoard);
}

// 줄 오른쪽: 아무도 안 맡았으면 "내가 살게"(챙겨 갈 것은 "내가 챙길게"), 남이 맡았으면 이름.
// 내가 맡았으면 눌린 단추 하나(한 번 더 누르면 내려놓는다). 쓴 돈 칸은 줄마다 적기를 폈거나 이미 적은 줄에만
function claimPart(item) {
  if (!item.buyerId) {
    var take = $('<button type="button" class="btn take">').text(item.bring ? '내가 챙길게' : '내가 살게')
      .click(function () { claim(item); });
    // 기본 줄은 누구나, 직접 더한 줄은 더한 사람과 방장이 뺀다(아무도 안 맡았을 때만)
    var canRemove = !item.id || item.addedById === trip.meId || findMe(trip).host;
    if (!canRemove) return take;
    var remove = $('<button type="button" class="icon-btn remove-btn" title="빼기">')
      .attr('aria-label', item.label + ' 목록에서 빼기').click(function () { removeLine(item); });
    return $('<div class="row">').append(remove, take);
  }
  if (item.buyerId !== trip.meId) return othersPart(item);
  if (!item.bring && (eachAmount || item.amount)) {
    return $('<div class="row">').append(amountInput(item), releaseButton(item));
  }
  return $('<button type="button" class="btn claimed" aria-pressed="true">')
    .text(item.bring ? '내가 챙겨요 ✓' : '내가 사요 ✓').click(function () { release(item); });
}

// 남이 맡은 줄은 누가 사는지만. 방장은 대신 내려놓을 수 있다
function othersPart(item) {
  var who = $('<span class="muted small">').text(withSubject(item.buyerName) + (item.bring ? ' 챙겨요' : ' 사요')
    + (item.amount ? ' · ' + won(item.amount) : ''));
  if (!findMe(trip).host) return who;
  return $('<div class="row">').append(who, releaseButton(item));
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

// 내 것은 "안 살래요", 방장이 남의 것을 풀 때는 "취소"(남의 줄에 "안 살래요"가 붙으면 그 친구가 한 말로 읽힌다)
function releaseButton(item) {
  var mine = item.buyerId === trip.meId;
  return $('<button type="button" class="link small">').text(mine ? '안 살래요' : '취소')
    .attr('aria-label', mine ? null : item.buyerName + ' 님이 맡은 ' + item.label + ' 취소')
    .click(function () { release(item); });
}

function itemUrl(item) {
  var base = '/api/trips/' + tripId + '/shopping/';
  return item.id ? base + 'extras/' + item.id : base + 'items/' + item.key;
}

// PUT: /api/trips/1/shopping/items/PORK_BELLY  { "amount": null }   맡기. 남이 먼저 맡았으면 409
function claim(item) {
  api('PUT', itemUrl(item), { amount: null }).done(function (res) {
    applyBoard(res);
    delight($('.shop-row.mine').filter(function () { return $(this).text().indexOf(item.label) >= 0; }));
  }).fail(function (xhr) {
    if (xhr.status === 409) {
      showToast('방금 다른 사람이 맡았어요.');
      loadBoard();
    }
  });
}

// PUT: /api/trips/1/shopping/items/PORK_BELLY  { "amount": 32000 }   산 뒤 쓴 돈(비우면 null)
function saveAmount(item, amount) {
  api('PUT', itemUrl(item), { amount: amount }).done(function (res) {
    applyBoard(res);
    showToast('적었어요.');
  });
}

// DELETE: /api/trips/1/shopping/items/PORK_BELLY   내려놓기(맡은 사람이나 방장)
// DELETE: /api/trips/1/shopping/extras/3/claim   직접 더한 줄은 맡은 것만 내려놓는 주소가 따로다
function release(item) {
  api('DELETE', item.id ? itemUrl(item) + '/claim' : itemUrl(item)).done(function (res) {
    smoothly(function () { applyBoard(res); });
  });
}

// POST: /api/trips/1/shopping/extras  { "label": "마시멜로", "quantity": "2봉", "bring": false }
function addExtra(e) {
  e.preventDefault();
  var label = $('#extra-label').val().trim();
  if (!label) {
    $('#extra-label').focus();
    return;
  }
  var bring = $('#extra-kind [aria-pressed="true"]').data('bring') === true;
  var button = $(this).find('button[type="submit"]').prop('disabled', true);
  var body = { label: label, quantity: $('#extra-qty').val().trim() || null, bring: bring };
  api('POST', '/api/trips/' + tripId + '/shopping/extras', body).done(function (res) {
    applyBoard(res);
    $('#extra-label, #extra-qty').val('');
    showToast('"' + label + '" 목록에 더했어요.');
  }).fail(function (xhr) {
    if (xhr.status !== 409) return;
    showToast(board.extras.length >= MAX_EXTRAS ? '직접 더하는 건 ' + MAX_EXTRAS + '개까지예요.'
      : '"' + label + '" 이미 목록에 있어요.');
    loadBoard();
  }).always(function () { button.prop('disabled', false); });
}

// DELETE: /api/trips/1/shopping/extras/3   직접 더한 줄은 지운다. 누가 맡은 줄이면 409
// PUT: /api/trips/1/shopping/removed/SOJU   기본 줄은 "뺀 것"으로 옮긴다
function removeLine(item) {
  var removing = item.id ? api('DELETE', itemUrl(item)) : api('PUT', removedUrl(item));
  removing.done(function (res) {
    smoothly(function () { applyBoard(res); });
    showToast('"' + item.label + '" 뺐어요.', function () { putBack(item); });
  }).fail(function (xhr) {
    if (xhr.status === 409) {
      showToast('이미 맡은 사람이 있어요. 그 사람이 취소해야 지울 수 있어요.');
      loadBoard();
    }
  });
}

// 되돌리기. 직접 더한 줄은 지워졌으니 같은 이름으로 새로 더한다
function putBack(item) {
  if (!item.id) return restoreItem(item);
  var body = { label: item.label, quantity: item.quantity, bring: item.bring };
  api('POST', '/api/trips/' + tripId + '/shopping/extras', body).done(applyBoard);
}

// DELETE: /api/trips/1/shopping/removed/SOJU   뺀 기본 줄 다시 넣기
function restoreItem(item) {
  api('DELETE', removedUrl(item)).done(function (res) {
    smoothly(function () { applyBoard(res); });
    showToast('"' + item.label + '" 다시 넣었어요.');
  });
}

function removedUrl(item) {
  return '/api/trips/' + tripId + '/shopping/removed/' + item.key;
}

// 카톡 글: 줄마다 양과 맡은 사람. 안 맡은 줄은 "누가?"로 남겨 단톡방에서 손 들게
function shareList() {
  var lines = ['[' + trip.title + '] 장보기 (' + basisText() + ')'];
  allLines().forEach(function (i) {
    lines.push('· ' + i.label + (i.quantity ? ' ' + i.quantity : '') + ' · ' + (i.buyerName || '누가?'));
  });
  lines.push('맡을 사람은 여기서 "내가 살게"·"내가 챙길게" ' + location.origin + '/join/' + trip.inviteCode);
  tellFriends(trip, 'SHOPPING_SET', lines.join('\n'), '장보기 목록을 복사했어요. 단톡방에 붙여 넣어 주세요.');
}

// GET: /api/trips/1/shopping
// -> { "people", "nights", "drinkers", "meatGrams", "spent", "perPerson",
//      "items": [{ "key", "label", "group", "quantity", "bring", "buyerId", "buyerName", "amount" }],
//      "extras": [{ "id", "label", "group", "quantity", "bring", "buyerId", "buyerName", "amount", "addedById" }],
//      "removed": [{ "key": "SOJU", "label": "소주" }] }
function loadBoard() {
  return api('GET', '/api/trips/' + tripId + '/shopping').done(applyBoard);
}

$(function () {
  $('#extra-form').on('submit', addExtra);
  $('#btn-extra').click(function () {
    unfold($('#extra-form'), $(this));
    $('#extra-label').trigger('focus');
  });
  $('#btn-extra-close').click(function () {
    fold($('#extra-form'), $('#btn-extra'));
  });
  $('#extra-kind button').click(function () {
    $('#extra-kind button').attr('aria-pressed', false);
    $(this).attr('aria-pressed', true);
  });
  $('#btn-receipt-total').attr('href', '/trips/' + tripId + '/receipt?kind=FOOD#settle-form');
  $('#btn-each-amount').click(function () {
    eachAmount = !eachAmount;
    render();
    if (eachAmount) $('#shop-title')[0].scrollIntoView({ behavior: SCROLL_BEHAVIOR, block: 'start' });
  });
  $('#btn-shop-share').text(tellLabel('카톡으로 장보기 목록 보내기', '장보기 목록 복사하기')).click(shareList);
  loadTrip(tripId).done(function (res) {
    trip = res;
    loadBoard();
    whenSeen($('#btn-extra')[0], function () { loadMarts(trip); }); // 바로 아래가 지도 자리
    listen(tripId, function (changed) {
      if (changed === 'members' || changed === 'all' || changed === 'trip') {
        loadTrip(tripId).done(function (t) { trip = t; loadBoard(); });
      } else if (changed === 'shopping') {
        loadBoard();
      } else if (changed === 'cars') {
        refreshMarts(trip);
      }
    });
  });
});
