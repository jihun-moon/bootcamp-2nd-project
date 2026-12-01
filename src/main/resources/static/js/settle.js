// 다녀와서 "누가 누구에게 얼마". 먼저 낸 돈을 적으면 보낼 줄이 바로 나온다. 장보기 "내가 살게"에 적은 돈은 저절로 들어온다.
// 영수증 화면(receipt.js)이 방을 읽은 뒤 initSettle(trip) 을 부른다
var settle = null;
var settleTrip = null; // 술 표시·사람 들고 남으로 방이 바뀌면 새 방으로 바꾼다
var settleKind = 'STAY';
var SETTLE_KINDS = [['STAY', '숙소'], ['FUEL', '주유·톨비'], ['FOOD', '식비'], ['DRINK', '술'], ['OTHER', '기타']];
// 나눌 사람: null 이면 모두(규칙대로). 펼치면 모두 눌린 채로 시작하고, 뺄 사람만 누른다
var settleSharers = null;
// 끝의 주소는 정산 받는 링크(/s/코드). 처음 응답 전이면 null
var settleCode = null;

function renderSettle(board, trip) {
  settle = board;
  var me = trip.members.find(function (m) { return m.id === trip.meId; });
  // 회비를 걷는 중(여행 전·중)이면 "총무가 돌려줄 줄"이 미리 뜨지 않게 안내만. 보낼 글도 숨긴다
  var duesPending = board.dues && board.dues.pending;
  $('#settle-total').text(board.total ? '모두 ' + won(board.total) : '');
  renderTransfers(board, trip, me, duesPending);
  renderPaid(board, trip, me);
  $('#btn-settle-share').prop('hidden', duesPending || !board.transfers.length);
  renderLines(board, trip, me);
  $('#settle-rule').text(settleRulesText(board));
  renderDrinkers(board, trip);
}

function settleRulesText(board) {
  var rules = [];
  if (board.driverPaysFuel === false) rules.push('기름값·톨비는 운전한 사람 빼고');
  if (board.drinksSeparate === true) rules.push('술은 마신 사람끼리');
  if (board.refundNoShow === false) rules.push('숙소는 빠진 사람 몫까지');
  return rules.length ? '우리 규칙: ' + rules.join(', ') + ' 나눠요.' : '';
}

// 아직 남은 보낼 줄
function renderTransfers(board, trip, me, duesPending) {
  var list = $('#settle-transfers').empty();
  if (duesPending) {
    list.append($('<li class="muted">').text('회비 ' + won(board.dues.collected + board.dues.amount) + ' 모이는 중. 다녀오면 남은 회비를 돌려주거나 모자란 만큼 더 걷는 줄이 여기 나와요. 회비로 쓴 돈은 '
      + withSubject(board.dues.collectorName) + ' 아래에 적어요.'));
  } else if (!board.lines.length) {
    list.append($('<li class="muted">').text('먼저 낸 돈을 적으면 누가 누구에게 얼마 보낼지 바로 나와요.'));
  } else if (!board.transfers.length) {
    list.append($('<li class="settled muted">').append($('<span>').text(board.payments.length
      ? '다 보냈어요. 이번 여행 정산 끝!' : '모두 딱 맞게 냈어요. 보낼 돈이 없어요.')));
  }
  settledStamp(board.lines.length > 0 && !board.transfers.length);
  if (duesPending) return;
  board.transfers.forEach(function (t) { list.append(transferRow(t, trip, me)); });
}

// 한 번만 누르면 된다: 보내는 사람은 "보냈어요", 받는 사람은 "받았어요". 방장은 대신 눌러 줄 수 있다
function transferRow(t, trip, me) {
  var label = null;
  if (t.fromId === trip.meId) label = '보냈어요';
  else if (t.toId === trip.meId) label = '받았어요';
  else if (me && me.host) label = '받음 표시';
  var right = $('<span class="settle-right">').append($('<b class="settle-amount">').text(won(t.amount)));
  if (label) {
    right.append($('<button type="button" class="btn small settle-done">').text(label).click(function () {
      markPaid(t, trip, $(this));
    }));
  }
  var mine = t.fromId === trip.meId || t.toId === trip.meId;
  return $('<li class="settle-row">').toggleClass('mine', mine).append(
    $('<span>').append($('<b>').text(t.fromName), $('<span class="arrow" aria-hidden="true">').text(' → '), $('<b>').text(t.toName)),
    right);
}

// POST: /api/trips/1/payments  { "fromId": 2, "toId": 1, "amount": 20000 }
function markPaid(t, trip, button) {
  button.prop('disabled', true);
  api('POST', '/api/trips/' + tripId + '/payments', { fromId: t.fromId, toId: t.toId, amount: t.amount })
    .done(function (b) {
      renderSettle(b, trip);
      showToast(t.fromName + ' → ' + t.toName + ' 끝. 남은 줄에서 뺐어요.');
    })
    .fail(function () { button.prop('disabled', false); });
}

// 끝난 송금: 누가 눌렀는지와 되돌리기(누른 사람, 보낸·받은 사람, 방장)
function renderPaid(board, trip, me) {
  var paid = $('#settle-paid').empty().prop('hidden', !board.payments.length);
  if (board.payments.length) paid.append($('<li class="muted">').text('끝난 송금'));
  board.payments.forEach(function (p) {
    var row = $('<li class="between">').append($('<span>').text('✓ ' + (p.dues ? '회비 ' : '') + p.fromName + ' → ' + p.toName + ' '
      + won(p.amount) + ' · ' + withSubject(p.markedByName) + markedHow(p)));
    var canUndo = [p.fromId, p.toId, p.markedById].indexOf(trip.meId) >= 0 || (me && me.host);
    if (canUndo) {
      row.append($('<button type="button" class="link small">').text('되돌리기').click(function () { undoPayment(p, trip); }));
    }
    paid.append(row);
  });
}

function markedHow(p) {
  if (p.markedById === p.toId) return ' 받았어요';
  if (p.markedById === p.fromId) return ' 보냈어요';
  return ' 표시했어요';
}

// DELETE: /api/trips/1/payments/4
function undoPayment(p, trip) {
  api('DELETE', '/api/trips/' + tripId + '/payments/' + p.id).done(function (b) { renderSettle(b, trip); });
}

// 먼저 낸 돈. 장보기 줄은 장보기 화면에서 고친다. 내가 적은 줄과 방장은 지울 수 있다
function renderLines(board, trip, me) {
  var list = $('#settle-lines').empty();
  board.lines.forEach(function (l) {
    var row = $('<li class="between">').append($('<span>').text(l.payerName + ' · ' + l.label + (l.sharedBy ? ' · ' + l.sharedBy + '명만' : '')),
      $('<span>').text(won(l.amount)));
    if (!l.shopping && (l.payerId === trip.meId || (me && me.host))) {
      row.append($('<button type="button" class="link small">').text('지우기').attr('aria-label', l.label + ' 지우기').click(function () {
        deleteExpense(l, trip);
      }));
    }
    list.append(row);
  });
}

// DELETE: /api/trips/1/expenses/3
function deleteExpense(l, trip) {
  api('DELETE', '/api/trips/' + tripId + '/expenses/' + l.id).done(function (b) { renderSettle(b, trip); });
}

// 규칙 "술값은 마신 사람만"일 때만 보인다. 누를 때마다 바로 저장하고 보낼 줄을 다시 센다.
// 내 것은 내가, 남의 것은 방장이(못 온 사람 대신) 바꾼다
function renderDrinkers(board, trip) {
  var box = $('#settle-drinkers').prop('hidden', board.drinksSeparate !== true);
  if (board.drinksSeparate !== true) return;
  var me = trip.members.find(function (m) { return m.id === trip.meId; });
  var list = $('#settle-drinkers-list').empty();
  trip.members.forEach(function (m) {
    var mine = m.id === trip.meId;
    $('<button type="button" class="toggle">').text(m.name)
      .attr('aria-pressed', m.drinks).attr('aria-label', m.name + (m.drinks ? ' 마심' : ' 안 마심'))
      .prop('disabled', !mine && !me.host)
      .click(function () { toggleDrinks(m, $(this)); })
      .appendTo(list);
  });
  box.find('.muted').text(me.host ? '누르면 바뀌어요. 안 마신 사람을 꺼 주세요.' : '내 것만 바꿀 수 있어요.');
}

// PUT: /api/trips/1/members/2/drinks  { "drinks": false }  -> 바뀐 방(TripDto.Response)
function toggleDrinks(m, button) {
  button.prop('disabled', true);
  api('PUT', '/api/trips/' + tripId + '/members/' + m.id + '/drinks', { drinks: !m.drinks }).done(function (t) {
    delight(button[0]);
    settleTripChanged(t);
  }).always(function () { button.prop('disabled', false); });
}

// 보낼 줄이 다 빠지면 "정산 끝" 도장. 이 휴대폰에서 처음 볼 때만 쾅 찍고 그 뒤로는 조용히 붙어 있다
function settledStamp(on) {
  var box = $('#settle-transfers .settled');
  if (!on || !box.length) return;
  var key = 'tripmate.settled.' + tripId;
  var first = false;
  try {
    first = !localStorage.getItem(key);
    localStorage.setItem(key, '1');
  } catch (e) { /* 저장소가 막힌 창이면 도장을 조용히만 붙인다 */ }
  $('<div class="stamp keep" aria-hidden="true">').text('정산 끝').toggleClass('quiet', !first || REDUCE_MOTION).appendTo(box);
  if (first && navigator.vibrate && window.matchMedia('(pointer: coarse)').matches) navigator.vibrate([20, 40, 30]);
}

// 끝의 주소는 정산 받는 링크라 카톡 안 브라우저처럼 로그인이 안 이어진 곳에서도 금액이 바로 보인다.
// 코드를 아직 못 받았으면 이 영수증 화면 주소로
function settleText(trip) {
  var rows = settle.transfers.map(function (t) { return t.fromName + ' → ' + t.toName + ' ' + won(t.amount); });
  var link = settleCode ? location.origin + '/s/' + settleCode : location.origin + location.pathname;
  return '[' + trip.title + ' 정산] 모두 ' + won(settle.total) + '\n' + rows.join('\n')
    + '\n토스·카카오페이로 보내 주세요. 로그인 없이 보기 → ' + link;
}

// PUT: /api/trips/1/settlement/link -> { "code": "..." }   몇 번 불러도 같은 코드. 둘이 동시에 처음 만들면 409 라 한 번 더
function loadSettleCode(retry) {
  api('PUT', '/api/trips/' + tripId + '/settlement/link').done(function (r) { settleCode = r.code; })
    .fail(function (xhr) { if (xhr.status === 409 && !retry) loadSettleCode(true); });
}

// GET: /api/trips/1/settlement
function loadSettle(trip) {
  return api('GET', '/api/trips/' + tripId + '/settlement').done(function (b) { renderSettle(b, trip); });
}

// 술 표시처럼 방이 바뀌었을 때 바뀐 방으로 다시 센다(SSE 로도 오지만 내 화면은 바로)
function settleTripChanged(t) {
  settleTrip = t;
  loadSettle(t);
}

function drawSettleKinds() {
  var kinds = $('#settle-kind').empty();
  SETTLE_KINDS.forEach(function (k) {
    $('<button type="button">').text(k[1]).attr('aria-pressed', k[0] === settleKind).click(function () {
      settleKind = k[0];
      kinds.children().attr('aria-pressed', false);
      $(this).attr('aria-pressed', true);
    }).appendTo(kinds);
  });
}

function sharersLabel() {
  var all = !settleSharers || settleSharers.size === settleTrip.members.length;
  $('#settle-who').text('나눌 사람: ' + (all ? '모두' : settleSharers.size + '명만'));
}

function drawSharers() {
  var box = $('#settle-sharers').empty();
  settleTrip.members.forEach(function (m) {
    $('<button type="button" class="toggle">').text(m.name).attr('aria-pressed', settleSharers.has(m.id)).click(function () {
      // 한 명은 남겨 둔다(나눌 사람이 0명이면 돈이 갈 곳이 없다)
      if (settleSharers.has(m.id) && settleSharers.size > 1) settleSharers.delete(m.id);
      else settleSharers.add(m.id);
      $(this).attr('aria-pressed', settleSharers.has(m.id));
      sharersLabel();
    }).appendTo(box);
  });
}

function toggleSharers() {
  var open = $('#settle-sharers').prop('hidden');
  if (open && !settleSharers) settleSharers = new Set(settleTrip.members.map(function (m) { return m.id; }));
  if (open) drawSharers();
  $('#settle-sharers').prop('hidden', !open);
  $('#settle-who').attr('aria-expanded', open);
}

// POST: /api/trips/1/expenses  { "kind": "STAY", "memo": "숙소 잔금", "amount": 476000, "sharerIds": null }
function addExpense(e) {
  e.preventDefault();
  var amount = Number($('#settle-amount').val());
  if (!amount || amount < 1) {
    $('#settle-amount').focus();
    return;
  }
  var button = $(this).find('button[type="submit"]').prop('disabled', true);
  var picked = settleSharers && settleSharers.size < settleTrip.members.length ? Array.from(settleSharers) : null;
  api('POST', '/api/trips/' + tripId + '/expenses', { kind: settleKind, memo: $('#settle-memo').val() || null, amount: amount, sharerIds: picked })
    .done(function (b) {
      renderSettle(b, settleTrip);
      $('#settle-amount, #settle-memo').val('');
      settleSharers = null;   // 다음 돈은 다시 모두로
      $('#settle-sharers').prop('hidden', true);
      $('#settle-who').attr('aria-expanded', false);
      sharersLabel();
      delight($('#settle-transfers')[0]);
      showToast('적었어요. 보낼 돈을 다시 셌어요.');
    })
    .always(function () { button.prop('disabled', false); });
}

function initSettle(trip) {
  settleTrip = trip;
  drawSettleKinds();
  $('#settle-who').click(toggleSharers);
  $('#settle-form').on('submit', addExpense);
  $('#btn-settle-share').text(shareLabel('카톡으로 정산 보내기', '정산 글 복사하기')).click(function () {
    shareText(settleText(settleTrip), '정산 글을 복사했어요. 단톡방에 붙여 넣어 주세요.');
  });
  loadSettle(trip);
  // 공유 단추를 누른 뒤 서버를 기다리면 휴대폰 공유 창이 "사용자가 누른 것"으로 안 쳐져 막힌다. 그래서 미리 받아 둔다
  loadSettleCode(false);
  // 누가 돈을 적거나 장보기 금액을 고치면 모두의 화면이 다시 센다. 사람·규칙이 바뀌면(술 표시, 나가기) 방부터 다시 읽는다
  listen(tripId, function (kind) {
    if (kind === 'members' || kind === 'trip' || kind === 'all') loadTrip(tripId).done(settleTripChanged);
    else if (kind !== 'roles' && kind !== 'stays') loadSettle(settleTrip);
  });
}
