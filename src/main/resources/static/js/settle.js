// 다녀와서 "누가 누구에게 얼마". 먼저 낸 돈을 적으면 보낼 줄이 바로 나온다. 예전 방에서 장보기 줄마다 적은 돈도 같이 센다.
// 영수증 화면(receipt.js)이 방을 읽은 뒤 initSettle(trip) 을 부른다. tripId 는 receipt.js 가 정한 것을 같이 쓴다
var SETTLED_KEY_PREFIX = 'tripmate.settled.';  // "정산 끝" 도장을 이 휴대폰에서 봤는지(localStorage, 뒤에 방 번호)
var MAX_AMOUNT = 100000000;  // 한 번에 적는 금액. 서버(SettleDto.ExpenseRequest)와 같다
var settle = null;
var settleDay = null;   // 고른 쓴 날("2027-01-16"). 비면 날짜 모름이라 모두 나눈다
var settleTrip = null; // 지금 방. 술 표시·사람 들고 남으로 방이 바뀌면 새 방으로 바꾼다
var settleKind = 'STAY';
var photoDrink = 0;     // 영수증 사진에서 읽은 술값. 술값은 마신 사람끼리 나누는 방에서만 따로 적는다
// 띠에는 예전 방에서 장보기 줄마다 적은 돈도 보인다. 빠지면 띠의 합이 "모두 얼마"와 어긋난다
var KIND_BAR_KINDS = SETTLE_KINDS.concat([['SHOPPING', '장보기']]);
// 나눌 사람: null 이면 모두(규칙대로). 펼치면 모두 눌린 채로 시작하고, 뺄 사람만 누른다
var settleSharers = null;

// 낸 사람·나눌 사람으로 고를 수 있는 사람. 여행 중에 나간 사람도 같이 쓴 돈은 있어서 끝에 넣는다
// 예) [{ id: 1, name: '재현', … }, …, { id: 7, name: '예린(나감)' }]
function settlePeople() {
  return settleTrip.members.concat(settle ? settle.leftMembers : []);
}

// 고르지 않았거나 지금 방 사람만 모두 눌렀으면 "모두"다. 서버가 규칙대로 나눈다
function isEveryoneSharing() {
  return !settleSharers || settleSharers.size === settleTrip.members.length
    && settleTrip.members.every(function (member) { return settleSharers.has(member.id); });
}

// 끝의 주소는 정산 받는 링크(/s/코드). 처음 응답 전이면 null
var settleCode = null;

function renderSettle(board) {
  settle = board;
  var me = findMe(settleTrip);
  // 회비를 걷는 중(여행 전·중)이면 "총무가 돌려줄 줄"이 미리 뜨지 않게 안내만. 보낼 글도 숨긴다
  var duesPending = board.dues && board.dues.pending;
  // 혼자면 주고받을 사람이 없다. 쓴 돈만 적고 본다(내 몫·규칙·정산 끝은 style.css 가 숨긴다)
  $('.settle').toggleClass('solo', settleTrip.solo);
  $('#settle-title').text(settleTrip.solo ? '쓴 돈' : '누가 누구에게 얼마');
  rollText($('#settle-total'), board.total ? '모두 ' + won(board.total) : '');
  renderMySettle(board, duesPending);
  renderKindBar(board);
  renderTransfers(board, me, duesPending);
  renderPaid(board, me);
  renderShare(board, duesPending);
  foldSpent(board);
  renderLines(board);
  renderPayerPicker(board);
  updateSharersLabel();
  $('#settle-rule').text(settleRulesText(board));
  renderDrinkers(board);
}

// 다녀와서 다 주고받았다. 혼자면 주고받을 것이 없어 쓴 돈이 늘 볼 것이다
function isSettled(board) {
  return isTripOver(settleTrip) && !settleTrip.solo && board.lines.length > 0 && !board.transfers.length;
}

// 다 끝난 방에서 볼 것은 "정산 끝"과 영수증이다. 적는 칸과 쓴 돈은 접고, 빠뜨린 돈이 나오면 펴서 적는다
var spentOpen = false;
function foldSpent(board) {
  var folded = isSettled(board) && !spentOpen;
  $('.settle').toggleClass('done', folded);
  $('#btn-spent').prop('hidden', !folded).text('쓴 돈 ' + board.lines.length + '건 보기');
}

// 내 차례 한 줄과 까닭. 보낼 금액만 보이면 왜 그만큼인지 몰라 단톡에서 다시 묻는다
// 서버의 낸 돈·몫에는 회비와 보낸 송금도 들어 있어서, 그것을 떼어 따로 적는다
function renderMySettle(board, duesPending) {
  var mine = board.balances.find(function (balance) { return balance.memberId === settleTrip.meId; });
  var wasOpen = $('#settle-mine details').prop('open');   // 남이 돈을 적어 다시 그려도 펴 둔 표는 그대로
  var oldHeadline = $('#settle-mine > .strong').text();
  var box = $('#settle-mine').empty().prop('hidden', !mine || !board.lines.length);
  if (!mine || !board.lines.length) return;

  var meId = settleTrip.meId;
  var sent = sumWhere(board.payments, 'fromId', meId);
  var received = sumWhere(board.payments, 'toId', meId);
  var toSend = sumWhere(board.transfers, 'fromId', meId);
  var toReceive = sumWhere(board.transfers, 'toId', meId);

  var headline = '더 보내거나 받을 돈이 없어요';
  if (toSend) headline = won(toSend) + ' 보내면 돼요';
  if (toReceive) headline = won(toReceive) + ' 받아요';
  if (toSend && toReceive) headline = won(toSend) + ' 보내고 ' + won(toReceive) + ' 받아요';
  headline = '나는 ' + headline;
  // 회비를 쓰는 중에는 보낼 돈이 아직 없다. 지금까지 쓴 돈에서 내 몫만 알린다
  if (duesPending) headline = '지금까지 내 몫은 ' + won(mine.share - received);
  var headlineRow = $('<p class="strong">').text(oldHeadline).appendTo(box);
  rollText(headlineRow, headline);
  // 송금은 100원 단위로 맞춰서 위 숫자를 더한 값과 몇백 원 다를 때가 있다. 그 차이도 한 줄로 보인다
  var rounding = toSend - toReceive - (mine.share - mine.paid);
  var hasRounding = !duesPending && (toSend || toReceive);
  [['내 몫', '', duesPending ? 0 : mine.share - received], ['내가 먼저 낸 돈', '- ', mine.paid - sent],
    ['보낸 돈(회비 포함)', '- ', sent], ['받은 돈(회비 포함)', '+ ', received],
    ['100원 단위로 맞춘 돈', rounding < 0 ? '- ' : '+ ', hasRounding ? Math.abs(rounding) : 0]].forEach(function (row) {
    if (!row[2]) return;
    box.append($('<p class="between small">').append($('<span class="muted">').text(row[0]),
      $('<span>').text(row[1] + won(row[2]))));
  });
  var kinds = myShareByKind(board, mine.share - received);
  kinds.filter(function (kind) { return !kind.mine; }).forEach(function (kind) { box.append(zeroShareNote(kind)); });
  box.append(shareTable(kinds).prop('open', !!wasOpen));
}

// 종류마다 모두 쓴 돈과 내 몫. 줄마다 그 돈을 나눈 사람 수로 나눈다
function myShareByKind(board, share) {
  var kinds = KIND_BAR_KINDS.map(function (kind) {
    var mine = board.lines.filter(function (line) {
      return line.kind === kind[0] && line.sharerIds.indexOf(settleTrip.meId) >= 0;
    }).reduce(function (sum, line) { return sum + line.amount / line.sharerIds.length; }, 0);
    return { kind: kind[0], label: kind[1], all: sumWhere(board.lines, 'kind', kind[0]), mine: Math.round(mine) };
  }).filter(function (kind) { return kind.all > 0; });
  // 종류마다 반올림하면 합이 내 몫과 1원쯤 어긋날 수 있다. 가장 큰 줄에서 맞춘다
  var sum = kinds.reduce(function (total, kind) { return total + kind.mine; }, 0);
  var biggest = kinds.reduce(function (big, kind) { return kind.mine > big.mine ? kind : big; });
  if (biggest.mine) biggest.mine += share - sum;
  return kinds;
}

// 안 내는 종류는 펴 보지 않아도 까닭이 보이게
function zeroShareNote(kind) {
  var note = $('<div class="muted small">');
  if (kind.kind === 'FUEL') fillFuelNote(note);
  else if (kind.kind === 'RENT') note.text('렌트비는 0원이에요. 차를 안 탄 걸로 되어 있어요.');
  else if (kind.kind === 'DRINK') note.text('술값은 0원이에요. 안 마시는 걸로 되어 있어요.');
  else note.text(kind.label + ' 0원 · 나눌 사람에서 빠졌어요.');
  return note;
}

// GET: /api/trips/1/cars
// "따로 가요"를 잘못 눌러 둔 채 다녀오면 혼자 교통비가 빠진다. 까닭을 알리고 여기서 바로 고치게 한다
function fillFuelNote(note) {
  var meId = settleTrip.meId;
  note.text('교통비는 0원이에요.');
  api('GET', '/api/trips/' + tripId + '/cars').done(function (data) {
    // 차를 안 나눈 방은 기름값을 낸 사람을 운전자로 본다(서버 fuelSharers)
    var isDriver = data.cars.length ? data.cars.some(function (car) { return car.driverId === meId; })
      : settle.lines.some(function (line) { return line.kind === 'FUEL' && line.payerId === meId; });
    if (isDriver && settle.driverPaysFuel === false) {
      note.text('교통비는 0원이에요. 운전한 사람은 빼 주기로 했어요.');
      return;
    }
    if (data.separateIds.indexOf(meId) < 0) {
      note.text('교통비는 0원이에요. 내가 나눠 낼 기름값·톨비가 아직 없어요.');
      return;
    }
    note.text('교통비는 0원이에요. 따로 가는 걸로 되어 있어요. 차에 탔으면 눌러 주세요.');
    var cars = data.cars.map(function (car) {
      return $('<button type="button" class="btn small">').text(car.driverName + ' 차 탔어요')
        .click(function () { rideAfterAll(car.driverId); });
    });
    note.append($('<div class="row wrap">').append(cars));
  });
}

// PUT: /api/trips/1/cars/rides/3  { "driverId": 1 }
function rideAfterAll(driverId) {
  api('PUT', '/api/trips/' + tripId + '/cars/rides/' + settleTrip.meId, { driverId: driverId }).done(function () {
    showToast(settle.sharersKept ? '바꿨어요. ' + LEFT_KEEPS : '교통비를 같이 나눠요.');
    loadSettle();
  });
}

function shareTable(kinds) {
  var table = $('<table class="share-table">').append('<tr><th></th><th>모두</th><th>내 몫</th></tr>');
  kinds.forEach(function (kind) {
    $('<tr>').append($('<th scope="row">').text(kind.label), $('<td class="muted">').text(won(kind.all)),
      $('<td>').text(won(kind.mine))).appendTo(table);
  });
  return $('<details class="small">').append($('<summary>').text('내 몫 풀어 보기'), table);
}

// 예) sumWhere(board.transfers, 'fromId', 2) -> 2번이 보낼 돈의 합. 영수증(receipt.js)도 쓴다
function sumWhere(rows, key, value) {
  return rows.filter(function (row) { return row[key] === value; })
    .reduce(function (sum, row) { return sum + row.amount; }, 0);
}

// 어디에 많이 썼는지 띠 하나로. 띠의 길이가 금액이고 아래에 이름과 금액을 적는다
function renderKindBar(board) {
  var sums = KIND_BAR_KINDS.map(function (kind) {
    return { kind: kind[0], label: kind[1], amount: sumWhere(board.lines, 'kind', kind[0]) };
  }).filter(function (each) { return each.amount > 0; });
  var box = $('#settle-kinds').empty().prop('hidden', !sums.length);
  var bar = $('<div class="kind-bar" aria-hidden="true">').appendTo(box);
  var names = $('<p class="kind-names muted small">').appendTo(box);
  sums.forEach(function (each) {
    $('<i>').addClass(each.kind).css('flex-grow', each.amount).appendTo(bar);
    $('<span>').addClass(each.kind).text(each.label + ' ' + won(each.amount)).appendTo(names);
  });
}

function settleRulesText(board) {
  var rules = [];
  if (board.driverPaysFuel === false) rules.push('기름값·톨비는 운전한 사람 빼고');
  if (board.drinksSeparate === true) rules.push('술은 마신 사람끼리');
  if (board.refundNoShow === false) rules.push('숙소값은 빠진 사람도 똑같이');
  var text = rules.length ? '우리 규칙: ' + rules.join(', ') + ' 나눠요. ' : '';
  if (board.sharersKept) {
    text += LEFT_KEEPS + ' 다시 나누려면 그 줄을 지우고'
      + (board.leftMembers.length ? ', 나눌 사람에 나간 사람까지 골라' : '') + ' 새로 적어요. ';
  }
  return text + '보낼 돈은 100원 단위로 맞춰요.';
}

// 아직 남은 보낼 줄
function renderTransfers(board, me, duesPending) {
  var list = $('#settle-transfers').empty();
  if (duesPending) {
    var more = moreDuesButton(settleTrip, board.dues, renderSettle);
    list.append($('<li class="strong">').text(duesLeftText(board.dues, settleTrip.members)),
      more && $('<li>').append(more),
      $('<li class="muted">').text('보낼 돈은 다녀오면 여기에 나와요. ' + (board.dues.collectorId === me.id
        ? '회비로 낸 돈은 아래에 적어 주세요.' : '회비로 낸 돈은 총무 ' + board.dues.collectorName + ' 님이 적어요.')));
  } else if (!board.lines.length) {
    var guide = '먼저 낸 돈을 적으면 누가 누구에게 얼마 보낼지 바로 나와요.';
    if (settleTrip.solo) guide = '쓴 돈을 적으면 모두 얼마인지 바로 나와요.';
    if (board.dues) guide = '총무 ' + board.dues.collectorName + ' 님이 회비로 낸 돈을 적으면 얼마씩 돌려받는지 바로 나와요.';
    list.append($('<li class="muted">').text(guide));
  } else if (!board.transfers.length && !settleTrip.solo) {
    list.append($('<li class="settled muted">').append($('<span>').text(board.payments.length
      ? '다 주고받았어요.' : '모두 딱 맞게 냈어요. 보낼 돈이 없어요.')));
  }
  settledStamp(board.lines.length > 0 && !board.transfers.length);
  renderOwedNudge(duesPending ? [] : board.transfers);
  if (duesPending) return;
  // 내가 보내거나 받을 돈이 맨 위
  var mine = myTransferRows(board, me, true).concat(myTransferRows(board, me, false));
  var others = board.transfers.filter(function (transfer) {
    return transfer.fromId !== me.id && transfer.toId !== me.id;
  });
  list.append(mine, others.map(function (transfer) { return transferRow(transfer, me); }));
  // 다녀온 뒤 이 화면에서 할 일은 내 송금이다. 초록 단추는 내 첫 것 하나만
  if (isTripOver(settleTrip)) list.find('.mine .settle-done').first().addClass('primary');
  // 남의 송금은 셋부터 접는다. 내 줄이 없으면 상자가 비어 보이지 않게 둘은 남긴다
  if (others.length >= OTHERS_FOLD) foldList(list, mine.length || 2, '다른 친구 송금', '건');
}
var OTHERS_FOLD = 3;

// 내가 보낼 줄(sending)이나 받을 줄. 총무는 사람 수만큼이라 줄마다 단추를 두면 화면이 단추로 덮인다.
// 끝낸 것까지 다섯이 넘으면 이름 한 판으로 모은다. 끝낸 것을 빼고 세면 몇 명 누르다가 판이 줄로 바뀐다
var MANY_TRANSFERS = 5;
function myTransferRows(board, me, sending) {
  var isMine = function (row) { return (sending ? row.fromId : row.toId) === me.id && !row.dues; };
  var left = board.transfers.filter(isMine);
  var done = board.payments.filter(isMine);
  if (left.length && left.length + done.length >= MANY_TRANSFERS) return [transferGrid(left, done, sending)];
  return left.map(function (transfer) { return transferRow(transfer, me); });
}

// 누른 이름은 ✓ 로 제자리에 남아 은행 앱을 오가도 어디까지 보냈는지 보인다. 한 번 더 누르면 되돌린다
function transferGrid(left, done, sending) {
  var ids = settlePeople().map(function (person) { return person.id; });
  var place = function (row) { return ids.indexOf(sending ? row.toId : row.fromId); };
  var chips = left.concat(done).sort(function (a, b) { return place(a) - place(b); }).map(function (row) {
    var isDone = done.indexOf(row) >= 0;
    return $('<button type="button" class="toggle">').attr('aria-pressed', isDone)
      .append($('<b>').text(sending ? row.toName : row.fromName), $('<span>').text(won(row.amount)))
      .click(function () {
        if (isDone) undoPayment(row);
        else markPaid(row, $(this)).done(function (board) { if (left.length === 1) tellPaid(board, row); });
      });
  });
  var count = (done.length ? '남은 ' : '') + left.length + '명 모두 ';
  var all = $('<button type="button" class="btn settle-done">').text(count + (sending ? '보냈어요' : '받았어요'))
    .click(function () { markAllPaid(left, sending); });
  var total = left.reduce(function (sum, row) { return sum + row.amount; }, 0);
  return $('<li class="settle-many mine stack tight">').append(
    $('<p class="between">').append($('<b>').text((sending ? '보낼 돈 ' : '받을 돈 ') + left.length + '명'),
      $('<b class="settle-amount">').text(won(total))),
    $('<p class="muted small">').text((sending ? '보냈으면' : '돈이 들어오면') + ' 이름을 눌러 주세요.'),
    $('<div class="toggle-grid">').append(chips), all);
}

// 모두에게 알리는 일은 돈을 모으는 방장·총무가 한다. 내 송금이 남아 있으면 그것이 먼저라 테두리로 둔다.
// 둘이면 앱에 들어온 상대는 자기 화면에서 보니 알릴 것이 없다
function renderShare(board, duesPending) {
  var partnerInApp = settleTrip.duo && appMembersOf(settleTrip).length > 1;
  var needless = duesPending || !board.transfers.length || !isRecorder(board) || partnerInApp;
  var filled = isTripOver(settleTrip) && !$('#settle-transfers .mine').length;
  $('#btn-settle-share').prop('hidden', needless).toggleClass('primary', filled);
}

// 내가 받을 돈이 남았으면 아직 안 보낸 사람을 콕. 돈 얘기를 단톡에서 직접 꺼내지 않아도 된다
function renderOwedNudge(transfers) {
  var owing = appMembersOf(settleTrip).filter(function (m) {
    return transfers.some(function (t) { return t.toId === settleTrip.meId && t.fromId === m.id; });
  });
  renderNudge($('#owed-nudge'), settleTrip, owing,
    { kind: 'SETTLE', state: '돈을 안 보냈어요', ask: '정산 보내 줘요', path: '/receipt' });
}

// 한 번만 누르면 된다: 보내는 사람은 "보냈어요", 받는 사람은 "받았어요". 방장은 대신 눌러 줄 수 있다
function transferRow(transfer, me) {
  var meId = settleTrip.meId;
  var label = null;
  if (transfer.fromId === meId) label = '보냈어요';
  else if (transfer.toId === meId) label = '받았어요';
  else if (me && me.host) label = '받음 표시';
  var right = $('<span class="settle-right">').append($('<b class="settle-amount">').text(won(transfer.amount)));
  if (label) {
    right.append($('<button type="button" class="btn small settle-done">').text(label).click(function () {
      markPaid(transfer, $(this)).done(function (board) { tellPaid(board, transfer); });
    }));
  }
  var mine = transfer.fromId === meId || transfer.toId === meId;
  var arrow = $('<span class="arrow" aria-hidden="true">').text(' → ');
  var who = $('<span>').append($('<b>').text(transfer.fromName), arrow, $('<b>').text(transfer.toName));
  return $('<li class="settle-row">').toggleClass('mine', mine).append(who, right);
}

// POST: /api/trips/1/payments  { "fromId": 2, "toId": 1, "amount": 20000 }
function markPaid(transfer, button) {
  button.prop('disabled', true);
  // 내가 본 마지막 송금. 그 뒤에 상대가 같은 송금을 눌렀으면 409 가 온다
  var last = settle.payments[settle.payments.length - 1];
  var body = { fromId: transfer.fromId, toId: transfer.toId, amount: transfer.amount,
    lastPaymentId: last ? last.id : 0 };
  return api('POST', '/api/trips/' + tripId + '/payments', body).done(renderSettle).fail(paymentFailed)
    .fail(function () { button.prop('disabled', false); });
}

// 방금 적힌 송금은 같은 사람·같은 금액 가운데 맨 끝 줄이다
function tellPaid(board, transfer) {
  var payment = board.payments.filter(function (each) {
    return each.fromId === transfer.fromId && each.toId === transfer.toId && each.amount === transfer.amount;
  }).pop();
  showToast(transfer.fromName + ' → ' + transfer.toName + ' 송금 끝! 목록에서 뺐어요.',
    payment && function () { undoPayment(payment); });
}

// POST: /api/trips/1/payments/all  { "sending": true, "total": 1673500 }   한 번에 여럿이라 누구에게 얼마인지 묻는다
function markAllPaid(rows, sending) {
  var total = rows.reduce(function (sum, row) { return sum + row.amount; }, 0);
  var names = shortNames(rows.map(function (row) { return sending ? row.toName : row.fromName; }), 3);
  var ask = names + (sending ? '에게 모두 ' : '에게서 모두 ') + won(total) + '을 ' + (sending ? '보냈나요?' : '받았나요?');
  askConfirm(ask, sending ? '모두 보냈어요' : '모두 받았어요').done(function () {
    api('POST', '/api/trips/' + tripId + '/payments/all', { sending: sending, total: total }).done(function (board) {
      renderSettle(board);
      showToast(rows.length + '명 송금 끝! 잘못 눌렀으면 아래에서 되돌려요.');
    }).fail(paymentFailed);
  });
}

// 그사이 상대가 먼저 눌렀거나 돈이 더 적혔으면 새 금액을 보고 다시 누르게 한다
function paymentFailed(xhr) {
  if ([400, 403, 409].indexOf(xhr.status) < 0) return;
  showToast(xhr.status === 409 ? '그사이 끝났거나 금액이 바뀐 송금이에요. 새로 불러온 금액을 봐 주세요.'
    : '지금은 표시할 수 없는 송금이에요. 새로 불러온 목록을 봐 주세요.');
  loadSettle();
}

// 끝난 송금: 누가 눌렀는지와 되돌리기(누른 사람, 보낸·받은 사람, 방장). 다 끝난 방에서는 한 줄로 접는다
function renderPaid(board, me) {
  var settled = isSettled(board);
  var paid = $('#settle-paid').empty().prop('hidden', !board.payments.length);
  if (board.payments.length && !settled) paid.append($('<li class="muted">').text('끝난 송금'));
  board.payments.forEach(function (payment) {
    // 보낸 사람이 스스로 눌렀으면 누가 눌렀는지 또 적지 않는다
    var markedByOther = payment.markedById !== payment.fromId;
    var text = '✓ ' + (payment.dues ? '회비 ' : '') + payment.fromName + ' → ' + payment.toName + ' '
      + won(payment.amount) + (markedByOther ? ' · ' + withSubject(payment.markedByName) + markedHow(payment) : '');
    var row = $('<li class="between">').append($('<span>').text(text));
    var canUndo = [payment.fromId, payment.toId, payment.markedById].indexOf(settleTrip.meId) >= 0 || (me && me.host);
    if (canUndo) {
      row.append($('<button type="button" class="link small">').text('되돌리기')
        .click(function () { undoPayment(payment); }));
    }
    paid.append(row);
  });
  // 첫 줄은 "끝난 송금" 머리라 그 아래 두 줄까지. 끝난 일이 남은 일보다 길면 안 된다
  foldList(paid, settled ? 0 : PAID_SHOWN + 1, settled ? '끝난 송금' : '송금', '건');
}
var PAID_SHOWN = 2;

function markedHow(payment) {
  return payment.markedById === payment.toId ? ' 받았어요' : ' 표시했어요';
}

// DELETE: /api/trips/1/payments/4
function undoPayment(payment) {
  api('DELETE', '/api/trips/' + tripId + '/payments/' + payment.id).done(function (res) {
    hideToast();
    smoothly(function () { renderSettle(res); });
  });
}

// 먼저 낸 돈. 예전 방에서 장보기 줄마다 적은 돈은 메모 화면에서 고친다. 내가 적은 줄과 방장은 지울 수 있다
// 새로 적은 줄이 맨 위에 오게 뒤집고, 열 줄 넘으면 접는다(한 방에 300줄까지 쌓인다)
var LINES_SHOWN = 10;
function renderLines(board) {
  var list = $('#settle-lines').empty();
  board.lines.slice().reverse().forEach(function (line) {
    var sharedBy = line.sharedBy ? ' · ' + line.sharedBy + '명만' : '';
    var day = line.spentOn ? dayLabel(line.spentOn) + ' ' : '';
    var label = $('<span>').text(day + line.payerName + ' · ' + line.label + sharedBy);
    // 무엇을 샀는지는 접어 둔다. 총무가 "여기서 뭐 샀더라" 할 때 펴 본다
    if (line.detail) {
      label = $('<details class="line-detail">').append($('<summary>').text(label.text()),
        $('<p class="muted keep-lines">').text(line.detail));
    }
    var row = $('<li class="between">').append(label, $('<span>').text(won(line.amount))).appendTo(list);
    if (!line.shopping && (line.payerId === settleTrip.meId || isRecorder(board))) {
      $('<button type="button" class="icon-btn remove-btn" title="삭제">').attr('aria-label', line.label + ' 삭제')
        .click(function () { deleteExpense(line); }).appendTo(row);
    }
  });
  foldList(list, LINES_SHOWN, '쓴 돈', '건');
}

// 방장·총무는 남이 낸 돈도 대신 적는다. 나머지 사람에게는 칸 자체가 없다
function isRecorder(board) {
  return !!board && (board.recorderIds || []).indexOf(settleTrip.meId) >= 0;
}

function renderPayerPicker(board) {
  var box = $('#settle-payer-box').prop('hidden', !isRecorder(board));
  if (!isRecorder(board)) return;
  var select = $('#settle-payer');
  var picked = Number(select.val()) || settleTrip.meId;
  select.empty();
  settlePeople().forEach(function (member) {
    var name = member.id === settleTrip.meId ? member.name + ' (나)' : member.name;
    select.append($('<option>').val(member.id).text(name));
  });
  select.val(picked);
  box.closest('form').find('.strong').first().text('쓴 돈 적기');
}

// DELETE: /api/trips/1/expenses/3   지우면 모두의 보낼 돈이 바뀌고 되돌릴 수 없어 한 번 묻는다
function deleteExpense(line) {
  var ask = '"' + line.label + ' ' + won(line.amount) + '" 삭제할까요? 모두의 보낼 돈이 다시 계산돼요.';
  askConfirm(ask, '삭제', true).done(function () {
    api('DELETE', '/api/trips/' + tripId + '/expenses/' + line.id).done(function (res) {
      smoothly(function () { renderSettle(res); });
    });
  });
}

// 규칙이 "술값은 마신 사람만"이고 술값을 적은 뒤에만 보인다. 누를 때마다 바로 저장하고 보낼 줄을 다시 센다.
// 내 것 하나만 보이고, 방장은 못 온 사람 대신 고칠 때만 모두의 이름을 편다
var drinkersOpen = false;
function renderDrinkers(board) {
  // 술값을 적기 전에는 고를 까닭이 없다
  var needed = board.drinksSeparate === true && board.lines.some(function (line) { return line.kind === 'DRINK'; });
  var box = $('#settle-drinkers').prop('hidden', !needed);
  if (!needed) return;
  var me = findMe(settleTrip);
  var list = $('#settle-drinkers-list').empty().attr('class', drinkersOpen ? 'toggle-grid names' : 'segmented');
  if (drinkersOpen) {
    settleTrip.members.forEach(function (member) {
      $('<button type="button" class="toggle">').text(member.name).attr('aria-pressed', member.drinks)
        .click(function () { saveDrinks(member, !member.drinks, $(this)); }).appendTo(list);
    });
  } else {
    [['마셨어요', true], ['안 마셨어요', false]].forEach(function (choice) {
      $('<button type="button">').text(choice[0]).attr('aria-pressed', me.drinks === choice[1])
        .click(function () { if (me.drinks !== choice[1]) saveDrinks(me, choice[1], $(this)); }).appendTo(list);
    });
  }
  var sober = settleTrip.members.filter(function (m) { return !m.drinks; }).map(function (m) { return m.name; });
  box.find('.muted').text(sober.length ? '안 마신 사람: ' + shortNames(sober) : '지금은 모두 마신 걸로 나눠요.');
  $('#btn-drinkers').prop('hidden', !me.host || drinkersOpen).off('click').click(function () {
    drinkersOpen = true;
    renderDrinkers(board);
  });
}

// PUT: /api/trips/1/members/2/drinks  { "drinks": false }  -> 바뀐 방(TripDto.Response)
function saveDrinks(member, drinks, button) {
  button.prop('disabled', true);
  var url = '/api/trips/' + tripId + '/members/' + member.id + '/drinks';
  api('PUT', url, { drinks: drinks }).done(function (trip) {
    delight(button[0]);
    if (settle.sharersKept) showToast('바꿨어요. ' + LEFT_KEEPS);
    settleTripChanged(trip);
  }).always(function () { button.prop('disabled', false); });
}

// 보낼 줄이 다 빠지면 "정산 끝" 도장. 이 휴대폰에서 처음 볼 때만 쾅 찍고 그 뒤로는 조용히 붙어 있다
function settledStamp(on) {
  var box = $('#settle-transfers .settled');
  if (!on || !box.length) return;
  var key = SETTLED_KEY_PREFIX + tripId;
  var first = false;
  try {
    first = !localStorage.getItem(key);
    localStorage.setItem(key, '1');
  } catch (e) { /* 저장소가 막힌 창이면 도장을 조용히만 붙인다 */ }
  $('<div class="stamp keep" aria-hidden="true">').text('정산 끝')
    .toggleClass('quiet', !first || REDUCE_MOTION).appendTo(box);
  if (first) buzz(STAMP_BUZZ);
}

// 끝의 주소는 정산 받는 링크라 카톡 안 브라우저처럼 로그인이 안 이어진 곳에서도 금액이 바로 보인다.
// 코드를 아직 못 받았으면 이 영수증 화면 주소로
function settleText() {
  var rows = settle.transfers.map(function (t) { return t.fromName + ' → ' + t.toName + ' ' + won(t.amount); });
  var link = settleCode ? location.origin + '/s/' + settleCode : location.origin + location.pathname;
  return '[' + settleTrip.title + ' 정산] 모두 ' + won(settle.total) + '\n' + rows.join('\n')
    + '\n토스·카카오페이로 보내 주세요.\n로그인 없이 보기 → ' + link;
}

// PUT: /api/trips/1/settlement/link -> { "code": "..." }   몇 번 불러도 같은 코드. 둘이 동시에 처음 만들면 409 라 한 번 더
function loadSettleCode(retry) {
  api('PUT', '/api/trips/' + tripId + '/settlement/link').done(function (r) { settleCode = r.code; })
    .fail(function (xhr) { if (xhr.status === 409 && !retry) loadSettleCode(true); });
}

// GET: /api/trips/1/settlement
function loadSettle() {
  return api('GET', '/api/trips/' + tripId + '/settlement').done(renderSettle);
}

// 술 표시처럼 방이 바뀌었을 때 바뀐 방으로 다시 센다(SSE 로도 오지만 내 화면은 바로)
function settleTripChanged(trip) {
  var idsOf = function (some) { return some.members.map(function (m) { return m.id; }).join(); };
  var peopleChanged = idsOf(trip) !== idsOf(settleTrip);
  settleTrip = trip;
  if (peopleChanged) resetSharers();   // 고른 사람이 옛 명단이라 다시 모두로
  drawSettleDays();
  loadSettle();
}

function drawSettleKinds() {
  var kinds = $('#settle-kind').empty();
  SETTLE_KINDS.forEach(function (kind) {
    $('<button type="button">').text(kind[1]).attr('aria-pressed', kind[0] === settleKind).click(function () {
      settleKind = kind[0];
      kinds.children().attr('aria-pressed', false);
      $(this).attr('aria-pressed', true);
    }).appendTo(kinds);
  });
}

function updateSharersLabel() {
  // 나간 사람은 골라야 들어간다. "모두"라고 하면 같이 쓴 나간 사람도 나누는 줄 안다
  var everyone = settle && settle.leftMembers.length ? '지금 있는 ' + settleTrip.members.length + '명' : '모두';
  $('#settle-who').text('나눌 사람: ' + (isEveryoneSharing() ? everyone : settleSharers.size + '명만'));
}

function resetSharers() {
  settleSharers = null;
  $('#settle-sharers').prop('hidden', true);
  $('#settle-who').attr('aria-expanded', false);
  updateSharersLabel();
}

function drawSharers() {
  var box = $('#settle-sharers').empty();
  settlePeople().forEach(function (member) {
    var pressed = settleSharers.has(member.id);
    $('<button type="button" class="toggle">').text(member.name).attr('aria-pressed', pressed).click(function () {
      // 한 명은 남겨 둔다(나눌 사람이 0명이면 돈이 갈 곳이 없다)
      if (settleSharers.has(member.id) && settleSharers.size > 1) settleSharers.delete(member.id);
      else settleSharers.add(member.id);
      $(this).attr('aria-pressed', settleSharers.has(member.id));
      updateSharersLabel();
    }).appendTo(box);
  });
}

function toggleSharers() {
  var sharers = $('#settle-sharers');
  var opening = isFolded(sharers);
  if (opening && !settleSharers) settleSharers = new Set(settleTrip.members.map(function (m) { return m.id; }));
  if (opening) drawSharers();
  if (opening) unfold(sharers);
  else fold(sharers);
  $('#settle-who').attr('aria-expanded', opening);
}

function clearExpenseForm() {
  $('#settle-amount, #settle-memo, #settle-detail').val('');
  $('#settle-detail-box').prop('hidden', true);
  photoDrink = 0;
  $('#settle-drink').prop('hidden', true);
  resetSharers();   // 다음 돈은 다시 모두로
}

// POST: /api/trips/1/expenses  { "kind": "STAY", "memo": "숙소 잔금", "amount": 476000, "sharerIds": null }
function addExpense(e) {
  e.preventDefault();
  var amount = numberIn('#settle-amount');
  if (!amount || amount < 1) {
    $('#settle-amount').focus();
    return;
  }
  if (amount > MAX_AMOUNT) {
    showToast('한 번에 1억 원까지 적을 수 있어요. 금액을 다시 봐 주세요.');
    return;
  }
  var button = $(this).find('button[type="submit"]').prop('disabled', true);
  var picked = isEveryoneSharing() ? null : Array.from(settleSharers);
  var payerId = isRecorder(settle) ? Number($('#settle-payer').val()) : null;
  var spentOn = $('#settle-day-box').prop('hidden') ? null : settleDay;
  var body = { kind: settleKind, memo: $('#settle-memo').val() || null, amount: amount, sharerIds: picked,
    payerId: payerId, spentOn: spentOn, detail: $('#settle-detail').val().trim() || null };
  var drink = photoDrink < amount && $('#settle-drink [aria-pressed]').attr('aria-pressed') === 'true' ? photoDrink : 0;
  body.amount -= drink;
  // 끊긴 게 확실할 때만 여기 둔다. 신호가 약해 답만 못 받은 것까지 두면 같은 돈이 두 번 적힌다
  if (!navigator.onLine) {
    var waitingAt = waitingKey(tripId, settleTrip.meId);
    keepExpense(waitingAt, body);
    if (drink) keepExpense(waitingAt, $.extend({}, body, { kind: 'DRINK', amount: drink, detail: null }));
    button.prop('disabled', false);
    clearExpenseForm();
    showToast('인터넷이 끊겨서 이 휴대폰에 적어 뒀어요. 이어지면 저절로 올려요.');
    return;
  }
  // 술값을 떼면 두 줄이다. 앞줄이 적힌 뒤에 술 줄을 적어야 하나만 적히고 끝나는 일을 바로 안다
  saveExpense(tripId, body)
    .then(function (board) {
      if (!drink) return board;
      return saveExpense(tripId, $.extend({}, body, { kind: 'DRINK', amount: drink, detail: null }));
    })
    .done(function (board) {
      var kind = SETTLE_KINDS.find(function (each) { return each[0] === body.kind; });
      renderSettle(board);
      clearExpenseForm();
      delight($('#settle-transfers')[0]);
      showToast(kind[1] + ' ' + won(amount) + ' 저장했어요. 보낼 돈을 다시 계산했어요.');
    })
    // "그래도 저장"을 안 누르고 닫으면 xhr 없이 온다
    .fail(function (xhr) {
      if (xhr && xhr.status === 400) showToast(EXPENSES_FULL);
    })
    .always(function () { button.prop('disabled', false); });
}

// 영수증 사진: 줄여서 JPEG 로 보내고, 읽은 값으로 칸만 채운다.
// 적기는 사람이 누른다(AI 가 틀린 숫자가 바로 나뉘지 않게)
// POST: /api/trips/1/expenses/photo  { "image": "/9j/4AAQ..." }
//   -> { "amount": 92000, "kind": "FOOD", "memo": "OO마트", "detail": "삼겹살 x2 54,000원\n소주 x6 11,400원",
//        "drinkAmount": 11400 }
function readReceiptPhoto() {
  var file = this.files[0];
  this.value = '';   // 같은 사진을 다시 골라도 change 가 뜨게
  if (!file) return;
  var button = $('#settle-photo').prop('disabled', true).text('사진 읽는 중…');
  shrinkPhoto(file)
    .then(function (image) { return api('POST', '/api/trips/' + tripId + '/expenses/photo', { image: image }); })
    .then(fillFromPhoto, function (xhr) {
      if (xhr && xhr.status === 401) return;
      var tooMany = xhr && xhr.status === 429;
      openSettleFields(true);
      showToast(tooMany ? '지금은 사진을 더 못 읽어요. 나중에 다시 올리거나 금액을 직접 적어 주세요.'
        : '이 사진은 읽지 못했어요. 금액을 직접 적어 주세요.');
    })
    .always(function () { button.prop('disabled', false).text('영수증 사진'); });
}

// 적는 칸을 펴고 접는다. 처음에는 접혀 있다
function openSettleFields(open) {
  var fields = $('#settle-fields');
  if (open && isFolded(fields)) unfold(fields);
  if (!open && !isFolded(fields)) fold(fields);
  $('#settle-write').attr('aria-expanded', String(open));
}

function fillFromPhoto(read) {
  openSettleFields(true);
  if (!read.amount) {
    showToast('금액을 못 읽었어요. 직접 적어 주세요.');
    $('#settle-amount').focus();
    return;
  }
  settleKind = read.kind;
  drawSettleKinds();
  $('#settle-amount').val(commaNumber(read.amount));
  if (read.memo) $('#settle-memo').val(read.memo);
  $('#settle-detail').val(read.detail);
  $('#settle-detail-box').prop('hidden', !read.detail);
  photoDrink = settle.drinksSeparate && read.kind !== 'DRINK' ? read.drinkAmount : 0;
  $('#settle-drink').prop('hidden', !photoDrink).find('button').attr('aria-pressed', true)
    .text('술 ' + won(photoDrink) + '은 마신 사람끼리');
  $('#settle-amount').focus();
  showToast(won(read.amount) + ' 읽었어요. 맞으면 "저장"을 눌러 주세요.');
}

// 늦게 오거나 일찍 가는 사람이 있을 때만 "쓴 날"을 묻는다. 없으면 날짜가 상관없어 칸을 늘리지 않는다
// 여행 중이면 오늘이 눌린 채로 시작한다. 다녀와서 모아 적을 때는 비어 있고, 안 누르면 모두 나눈다
function drawSettleDays() {
  var days = tripDays(settleTrip);
  var someonePartial = settleTrip.members.some(function (m) { return m.arriveOn || m.leaveOn; });
  $('#settle-day-box').prop('hidden', !days.length || !someonePartial);
  if (days.indexOf(settleDay) < 0) settleDay = days.indexOf(isoDate(today())) >= 0 ? isoDate(today()) : null;
  var box = $('#settle-day').empty();
  days.forEach(function (day) {
    $('<button type="button" class="toggle">').text(dayLabel(day)).attr('aria-pressed', day === settleDay)
      .click(function () {
        settleDay = settleDay === day ? null : day;   // 한 번 더 누르면 풀린다
        drawSettleDays();
      }).appendTo(box);
  });
}

function initSettle(trip) {
  settleTrip = trip;
  // 떠난 뒤 급히 적는 돈은 거의 밥값·간식이다. 숙소로 두면 안 고르고 적은 돈이 숙소비로 섞인다
  if (trip.startDate && trip.startDate <= isoDate(today())) settleKind = 'FOOD';
  drawSettleDays();
  drawSettleKinds();
  $('#settle-who').click(toggleSharers);
  $('#settle-form').on('submit', addExpense);
  $('#settle-photo').click(function () { $('#settle-photo-file').click(); });
  $('#settle-photo-file').on('change', readReceiptPhoto);
  $('#settle-write').click(function () {
    var opening = isFolded($('#settle-fields'));
    openSettleFields(opening);
    if (opening) $('#settle-amount').focus();
  });
  $('#btn-spent').click(function () {
    spentOpen = true;
    $('#settle-lines').data('unfolded', true);
    renderSettle(settle);
  });
  // 메모의 "쓴 돈 적기"(FOOD), 개요의 "렌트비 적기"(RENT)에서 왔으면 무엇에 냈나까지 골라 둔다
  var asked = new URLSearchParams(location.search).get('kind');
  spentOpen = !!asked || location.hash === '#settle-form';   // "쓴 돈 적기"를 누르고 온 사람
  if (location.hash === '#settle-form') openSettleFields(true);
  if (SETTLE_KINDS.some(function (kind) { return kind[0] === asked; })) {
    settleKind = asked;
    drawSettleKinds();
    if (asked === 'FOOD') $('#settle-memo').val('장보기');
  }
  $('#settle-drink button').click(function () {
    $(this).attr('aria-pressed', $(this).attr('aria-pressed') !== 'true');
  });
  $('#btn-settle-share').click(function () {
    tellFriends(settleTrip, 'SETTLE_SET', settleText());
  });
  var settlement = loadSettle();
  // 공유 단추를 누른 뒤 서버를 기다리면 휴대폰 공유 창이 "사용자가 누른 것"으로 안 쳐져 막힌다. 그래서 미리 받아 둔다
  loadSettleCode(false);
  // 누가 돈을 적거나 장보기 금액을 고치면 모두의 화면이 다시 센다. 역할도 본다(운전은 기름값 몫, 총무는 남의 돈 적기).
  // 사람·규칙이 바뀌면(술 표시, 나가기) 방부터 다시 읽는다
  listen(tripId, function (changed) {
    if (changed === 'members' || changed === 'trip' || changed === 'all') loadTrip(tripId).done(settleTripChanged);
    else if (changed !== 'stays') loadSettle();
  });
  return settlement;
}
