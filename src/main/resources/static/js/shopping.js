// 장보기: 양은 서버가 센다(ShoppingItem). 화면은 "내가 살게"와 쓴 돈만 받는다. 누가 맡으면 SSE(shopping)로 모두의 화면이 바뀐다
var tripId = $('body').data('trip-id');
var trip = null;
var board = null;

// 1인 고기 범위는 서버 검사(ShoppingDto.PlanRequest @Min(100) @Max(600))와 같다
var MEAT_MIN = 100, MEAT_MAX = 600, MEAT_STEP = 50;

// 장보기 API 는 모두 바뀐 장보기 판을 돌려준다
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
  $('#shop-basis').text(basisText() + ' 기준');
  renderPlan();
  var list = $('#shop-list').empty();
  var lastGroup = null;
  allLines().forEach(function (item) {
    if (item.group !== lastGroup) {
      list.append(groupHeader(item.group));
      lastGroup = item.group;
    }
    var row = $('<li class="shop-row">').toggleClass('taken', !!item.buyerId)
      .toggleClass('mine', item.buyerId === trip.meId);
    var name = $('<span class="strong">').text(item.label);
    row.append($('<div>').append(name, $('<b class="shop-qty">').text(item.quantity)));
    row.append(claimPart(item));
    list.append(row);
  });
  var lines = allLines();
  var claimed = lines.filter(function (i) { return i.buyerId; }).length;
  $('#shop-spent').text(board.spent ? won(board.spent) + ' · 1인 ' + won(board.perPerson) : '아직 없음');
  $('#shop-who').text(claimed + '/' + lines.length + '줄 맡음'
    + (claimed < lines.length ? ' · 안 맡은 줄은 "내가 살게"를 눌러 주세요' : ' · 다 맡았어요'));
}

// 묶음 이름. 안 맡은 줄이 둘 이상이면 "다 내가 살게"로 한 번에 맡는다(장보기 담당이 열다섯 번 누르지 않게)
function groupHeader(group) {
  var header = $('<li class="shop-group between">').append($('<span>').text(group));
  var open = allLines().filter(function (line) { return line.group === group && !line.buyerId; });
  if (open.length >= 2) {
    // 직접 더한 것은 살 것과 챙길 것이 섞일 수 있다
    var bring = open.filter(function (line) { return line.bring; }).length;
    var label = '다 내가 살게';
    if (bring === open.length) label = '다 내가 챙길게';
    else if (bring) label = '다 내가 맡을게';
    $('<button type="button" class="link small">').text(label + '(' + open.length + ')')
      .click(function () { claimAll(open, $(this)); })
      .appendTo(header);
  }
  return header;
}

// 줄마다 PUT 을 차례로 보낸다. 그사이 남이 먼저 맡은 줄(409)은 건너뛴다
function claimAll(items, button) {
  button.prop('disabled', true);
  var skipped = 0;
  var chain = $.Deferred().resolve().promise();
  items.forEach(function (item) {
    chain = chain.then(function () {
      return api('PUT', itemUrl(item), { amount: null }).then(applyBoard, function () {
        skipped += 1;
        return $.Deferred().resolve().promise();
      });
    });
  });
  chain.then(function () {
    if (skipped) showToast(skipped + '줄은 방금 다른 사람이 맡았어요.');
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

// PUT: /api/trips/1/shopping/plan  { "drinkers": 6, "meatGrams": 300 }
function changePlan(key, value) {
  var body = { drinkers: board.drinkers, meatGrams: board.meatGrams };
  body[key] = value;
  api('PUT', '/api/trips/' + tripId + '/shopping/plan', body).done(applyBoard);
}

// 줄 오른쪽: 아무도 안 맡았으면 "내가 살게"(챙겨 갈 것은 "내가 챙길게"), 남이 맡았으면 이름, 내가 맡았으면 쓴 돈 칸과 내려놓기
function claimPart(item) {
  if (!item.buyerId) {
    var take = $('<button type="button" class="btn">').text(item.bring ? '내가 챙길게' : '내가 살게')
      .click(function () { claim(item); });
    // 직접 더한 줄은 더한 사람과 방장이 뺄 수 있다(아무도 안 맡았을 때만)
    var canRemove = item.id && (item.addedById === trip.meId || findMe(trip).host);
    if (!canRemove) return take;
    var remove = $('<button type="button" class="link small">').text('빼기').click(function () { removeExtra(item); });
    return $('<div class="row">').append(remove, take);
  }
  if (item.buyerId !== trip.meId) return othersPart(item);
  // 챙겨 갈 것은 돈이 안 드니 내려놓기만
  var left = item.bring ? $('<span class="muted small">').text('내가 챙겨요') : amountInput(item);
  return $('<div class="row">').append(left, releaseButton(item, '내려놓기'));
}

// 남이 맡은 줄은 누가 사는지만. 방장은 "풀기"로 내려놓게 할 수 있다
function othersPart(item) {
  var who = $('<span class="muted small">').text(withSubject(item.buyerName) + (item.bring ? ' 챙겨요' : ' 사요')
    + (item.amount ? ' · ' + won(item.amount) : ''));
  if (!findMe(trip).host) return who;
  return $('<div class="row">').append(who, releaseButton(item, '내려놓기'));
}

// 산 뒤 금액을 적으면 칸을 벗어날 때 저장(엔터도)
function amountInput(item) {
  var input = $('<input type="number" min="0" max="10000000" step="1" inputmode="numeric" class="shop-amount">')
    .attr('placeholder', '쓴 돈').attr('aria-label', item.label + ' 쓴 돈').val(item.amount || '');
  input.on('change', function () {
    var amount = input.val() === '' ? null : Number(input.val());
    if (amount !== item.amount) saveAmount(item, amount);
  }).on('keydown', function (e) { if (e.key === 'Enter') this.blur(); });
  return input;
}

function releaseButton(item, label) {
  return $('<button type="button" class="link small">').text(label).click(function () { release(item); });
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
  api('DELETE', item.id ? itemUrl(item) + '/claim' : itemUrl(item)).done(applyBoard);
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
    showToast('"' + label + '" 더했어요. 목록 "직접 더한 것"에 있어요.');
  }).fail(function (xhr) {
    if (xhr.status === 409) showToast('직접 더한 줄은 30줄까지예요.');
  }).always(function () { button.prop('disabled', false); });
}

// DELETE: /api/trips/1/shopping/extras/3   더한 사람·방장. 누가 맡은 줄이면 409
function removeExtra(item) {
  api('DELETE', itemUrl(item)).done(function (res) {
    applyBoard(res);
    showToast('"' + item.label + '" 뺐어요.');
  }).fail(function (xhr) {
    if (xhr.status === 409) {
      showToast('누가 맡은 줄이에요. 맡은 사람이 내려놓아야 지울 수 있어요.');
      loadBoard();
    }
  });
}

// 카톡 글: 줄마다 양과 맡은 사람. 안 맡은 줄은 "누가?"로 남겨 단톡방에서 손 들게
function shareList() {
  var lines = ['[' + trip.title + '] 장보기 (' + basisText() + ')'];
  allLines().forEach(function (i) {
    lines.push('· ' + i.label + (i.quantity ? ' ' + i.quantity : '') + ' · ' + (i.buyerName || '누가?'));
  });
  lines.push('맡을 사람은 여기서 "내가 살게"·"내가 챙길게" ' + location.origin + '/join/' + trip.inviteCode);
  shareText(lines.join('\n'), '장보기 목록을 복사했어요. 단톡방에 붙여 넣어 주세요.');
}

// GET: /api/trips/1/shopping
// -> { "people", "nights", "drinkers", "meatGrams", "spent", "perPerson",
//      "items": [{ "key", "label", "group", "quantity", "bring", "buyerId", "buyerName", "amount" }],
//      "extras": [{ "id", "label", "group", "quantity", "bring", "buyerId", "buyerName", "amount", "addedById" }] }
function loadBoard() {
  return api('GET', '/api/trips/' + tripId + '/shopping').done(applyBoard);
}

$(function () {
  $('#extra-form').on('submit', addExtra);
  $('#extra-kind button').click(function () {
    $('#extra-kind button').attr('aria-pressed', false);
    $(this).attr('aria-pressed', true);
  });
  $('#btn-shop-share').text(shareLabel('카톡으로 장보기 목록 보내기', '장보기 목록 복사하기')).click(shareList);
  loadTrip(tripId).done(function (res) {
    trip = res;
    loadBoard();
    listen(tripId, function (changed) {
      if (changed === 'members' || changed === 'all' || changed === 'trip') {
        loadTrip(tripId).done(function (t) { trip = t; loadBoard(); });
      } else if (changed === 'shopping') {
        loadBoard();
      }
    });
  });
});
