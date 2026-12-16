// 다녀와서 "누가 누구에게 얼마". 먼저 낸 돈을 적으면 보낼 줄이 바로 나온다. 장보기 "내가 살게"에 적은 돈은 저절로 들어온다.
// 영수증 화면(receipt.js)이 방을 읽은 뒤 initSettle(trip) 을 부른다. tripId 는 receipt.js 가 정한 것을 같이 쓴다
var SETTLED_KEY_PREFIX = 'tripmate.settled.';  // "정산 끝" 도장을 이 휴대폰에서 봤는지(localStorage, 뒤에 방 번호)
var settle = null;
var settleDay = null;   // 고른 쓴 날("2027-01-16"). 비면 날짜 모름이라 모두 나눈다
var settleTrip = null; // 지금 방. 술 표시·사람 들고 남으로 방이 바뀌면 새 방으로 바꾼다
var settleKind = 'STAY';
var SETTLE_KINDS = [['STAY', '숙소'], ['FUEL', '주유·톨비'], ['FOOD', '식비'], ['DRINK', '술'], ['OTHER', '기타']];
// 여행 중에 자주 적는 것. 누르면 종류와 메모가 같이 채워져 금액만 치면 된다
var SETTLE_QUICK = [['FUEL', '주유'], ['FUEL', '톨비'], ['FOOD', '마트'], ['FOOD', '식당'], ['FOOD', '편의점'],
  ['OTHER', '카페']];
// 나눌 사람: null 이면 모두(규칙대로). 펼치면 모두 눌린 채로 시작하고, 뺄 사람만 누른다
var settleSharers = null;
// 끝의 주소는 정산 받는 링크(/s/코드). 처음 응답 전이면 null
var settleCode = null;

function renderSettle(board) {
  settle = board;
  var me = findMe(settleTrip);
  // 회비를 걷는 중(여행 전·중)이면 "총무가 돌려줄 줄"이 미리 뜨지 않게 안내만. 보낼 글도 숨긴다
  var duesPending = board.dues && board.dues.pending;
  $('#settle-total').text(board.total ? '모두 ' + won(board.total) : '');
  renderTransfers(board, me, duesPending);
  renderPaid(board, me);
  renderPayLinkForm(board);
  // 내가 토스로 보낼 줄이 있으면 그 단추가 내 할 일이라 정산 글 복사는 테두리 단추로
  var iPay = board.transfers.some(function (t) { return t.fromId === settleTrip.meId && t.toPayLink; });
  $('#btn-settle-share').prop('hidden', duesPending || !board.transfers.length).toggleClass('primary', !iPay);
  renderLines(board, me);
  renderPayerPicker(board);
  $('#settle-rule').text(settleRulesText(board));
  renderDrinkers(board);
}

function settleRulesText(board) {
  var rules = [];
  if (board.driverPaysFuel === false) rules.push('기름값·톨비는 운전한 사람 빼고');
  if (board.drinksSeparate === true) rules.push('술은 마신 사람끼리');
  if (board.refundNoShow === false) rules.push('숙소값은 빠진 사람도 똑같이');
  return rules.length ? '우리 규칙: ' + rules.join(', ') + ' 나눠요.' : '';
}

// 아직 남은 보낼 줄
function renderTransfers(board, me, duesPending) {
  var list = $('#settle-transfers').empty();
  if (duesPending) {
    var collecting = '회비 ' + won(duesPot(board.dues)) + ' 모이는 중. '
      + '다녀오면 남은 회비를 돌려주거나 모자란 만큼 더 걷는 줄이 여기 나와요. '
      + '회비로 낸 돈은 총무 ' + board.dues.collectorName + ' 님이 아래 "먼저 낸 돈 적기"에 적어요.';
    list.append($('<li class="muted">').text(collecting));
  } else if (!board.lines.length) {
    list.append($('<li class="muted">').text('먼저 낸 돈을 적으면 누가 누구에게 얼마 보낼지 바로 나와요.'));
  } else if (!board.transfers.length) {
    list.append($('<li class="settled muted">').append($('<span>').text(board.payments.length
      ? '다 보냈어요. 이번 여행 정산 끝!' : '모두 딱 맞게 냈어요. 보낼 돈이 없어요.')));
  }
  settledStamp(board.lines.length > 0 && !board.transfers.length);
  if (duesPending) return;
  board.transfers.forEach(function (t) { list.append(transferRow(t, me)); });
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
      markPaid(transfer, $(this));
    }));
  }
  // 내가 보낼 줄이고 받는 사람이 송금 링크를 적어 뒀으면 바로 그 앱으로
  if (transfer.fromId === meId && transfer.toPayLink) right.prepend(payButton(transfer.toPayLink));
  var mine = transfer.fromId === meId || transfer.toId === meId;
  var arrow = $('<span class="arrow" aria-hidden="true">').text(' → ');
  var who = $('<span>').append($('<b>').text(transfer.fromName), arrow, $('<b>').text(transfer.toName));
  return $('<li class="settle-row">').toggleClass('mine', mine).append(who, right);
}

// 링크는 서버가 토스(toss.me)·카카오페이 주소만 받아 둔 것이다(TripService.checkedPayLink)
function payButton(link) {
  var app = link.indexOf('https://toss.me/') === 0 ? '토스로' : '카카오페이로';
  return $('<a class="btn small primary" target="_blank" rel="noopener noreferrer">').attr('href', link)
    .text(app + ' 보내기');
}

// 받을 돈이 있는 사람에게만: 송금 링크를 적어 두면 보내는 사람 줄에 단추가 된다. "계좌 뭐야?"를 다시 묻지 않게
function renderPayLinkForm(board) {
  var meId = settleTrip.meId;
  var receiving = board.transfers.some(function (t) { return t.toId === meId; });
  var mine = findMe(settleTrip).payLink;
  var form = $('#paylink-form').prop('hidden', !receiving);
  if (!receiving) return;
  form.find('.strong').text(mine ? '내 송금 링크' : '받을 돈이 있어요. 토스아이디를 적어 두면 친구들이 바로 보내요');
  if (!$('#paylink').is(':focus')) $('#paylink').val(mine || '');
  // 적은 링크가 내 송금 화면이 맞는지 한 번 눌러 보게
  $('#paylink-open').prop('hidden', !mine).attr('href', mine || null);
}

// PUT: /api/trips/1/members/2/pay-link  { "payLink": "toss.me/minji" }   비우면 지운다
function savePayLink(e) {
  e.preventDefault();
  var button = $(this).find('button').prop('disabled', true);
  var url = '/api/trips/' + tripId + '/members/' + settleTrip.meId + '/pay-link';
  api('PUT', url, { payLink: $('#paylink').val().trim() || null })
    .done(function (trip) {
      $('#paylink').blur();
      settleTripChanged(trip);
      showToast(findMe(trip).payLink ? '송금 링크를 적었어요. 보내는 사람 화면에 "토스로 보내기"가 떠요.' : '송금 링크를 지웠어요.');
    })
    .fail(function (xhr) {
      if (xhr.status === 400) showNotice('토스아이디나 토스·카카오페이 송금 링크만 돼요. "어디서 찾아요?"를 눌러 보세요.');
    })
    .always(function () { button.prop('disabled', false); });
}

// POST: /api/trips/1/payments  { "fromId": 2, "toId": 1, "amount": 20000 }
function markPaid(transfer, button) {
  button.prop('disabled', true);
  var body = { fromId: transfer.fromId, toId: transfer.toId, amount: transfer.amount };
  api('POST', '/api/trips/' + tripId + '/payments', body)
    .done(function (board) {
      renderSettle(board);
      showToast(transfer.fromName + ' → ' + transfer.toName + ' 송금 끝! 목록에서 뺐어요.');
    })
    .fail(function () { button.prop('disabled', false); });
}

// 끝난 송금: 누가 눌렀는지와 되돌리기(누른 사람, 보낸·받은 사람, 방장)
function renderPaid(board, me) {
  var paid = $('#settle-paid').empty().prop('hidden', !board.payments.length);
  if (board.payments.length) paid.append($('<li class="muted">').text('끝난 송금'));
  board.payments.forEach(function (payment) {
    var text = '✓ ' + (payment.dues ? '회비 ' : '') + payment.fromName + ' → ' + payment.toName + ' '
      + won(payment.amount) + ' · ' + withSubject(payment.markedByName) + markedHow(payment);
    var row = $('<li class="between">').append($('<span>').text(text));
    var canUndo = [payment.fromId, payment.toId, payment.markedById].indexOf(settleTrip.meId) >= 0 || (me && me.host);
    if (canUndo) {
      row.append($('<button type="button" class="link small">').text('되돌리기')
        .click(function () { undoPayment(payment); }));
    }
    paid.append(row);
  });
}

function markedHow(payment) {
  if (payment.markedById === payment.toId) return ' 받았어요';
  if (payment.markedById === payment.fromId) return ' 보냈어요';
  return ' 표시했어요';
}

// DELETE: /api/trips/1/payments/4
function undoPayment(payment) {
  api('DELETE', '/api/trips/' + tripId + '/payments/' + payment.id).done(renderSettle);
}

// 먼저 낸 돈. 장보기 줄은 장보기 화면에서 고친다. 내가 적은 줄과 방장은 지울 수 있다
function renderLines(board, me) {
  var list = $('#settle-lines').empty();
  board.lines.forEach(function (line) {
    var sharedBy = line.sharedBy ? ' · ' + line.sharedBy + '명만' : '';
    var day = line.spentOn ? dayLabel(line.spentOn) + ' ' : '';
    var label = $('<span>').text(day + line.payerName + ' · ' + line.label + sharedBy);
    var row = $('<li class="between">').append(label, $('<span>').text(won(line.amount)));
    if (!line.shopping && (line.payerId === settleTrip.meId || isRecorder(board))) {
      row.append($('<button type="button" class="link small">').text('지우기').attr('aria-label', line.label + ' 지우기')
        .click(function () { deleteExpense(line); }));
    }
    list.append(row);
  });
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
  settleTrip.members.forEach(function (member) {
    var name = member.id === settleTrip.meId ? member.name + ' (나)' : member.name;
    select.append($('<option>').val(member.id).text(name));
  });
  select.val(picked);
  box.closest('form').find('.strong').first().text('먼저 낸 돈 적기');
}

// DELETE: /api/trips/1/expenses/3
function deleteExpense(line) {
  api('DELETE', '/api/trips/' + tripId + '/expenses/' + line.id).done(renderSettle);
}

// 규칙 "술값은 마신 사람만"일 때만 보인다. 누를 때마다 바로 저장하고 보낼 줄을 다시 센다.
// 내 것은 내가, 남의 것은 방장이(못 온 사람 대신) 바꾼다
function renderDrinkers(board) {
  var box = $('#settle-drinkers').prop('hidden', board.drinksSeparate !== true);
  if (board.drinksSeparate !== true) return;
  var me = findMe(settleTrip);
  var list = $('#settle-drinkers-list').empty();
  settleTrip.members.forEach(function (member) {
    var mine = member.id === settleTrip.meId;
    $('<button type="button" class="toggle">').text(member.name)
      .attr('aria-pressed', member.drinks).attr('aria-label', member.name + (member.drinks ? ' 마심' : ' 안 마심'))
      .prop('disabled', !mine && !me.host)
      .click(function () { toggleDrinks(member, $(this)); })
      .appendTo(list);
  });
  box.find('.muted').text(me.host ? '누르면 바뀌어요. 안 마신 사람을 꺼 주세요.' : '내 것만 바꿀 수 있어요.');
}

// PUT: /api/trips/1/members/2/drinks  { "drinks": false }  -> 바뀐 방(TripDto.Response)
function toggleDrinks(member, button) {
  button.prop('disabled', true);
  var url = '/api/trips/' + tripId + '/members/' + member.id + '/drinks';
  api('PUT', url, { drinks: !member.drinks }).done(function (trip) {
    delight(button[0]);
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
    + '\n토스·카카오페이로 보내 주세요. 로그인 없이 보기 → ' + link;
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
  settleTrip = trip;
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

function drawSettleQuick() {
  var box = $('#settle-quick').empty();
  SETTLE_QUICK.forEach(function (quick) {
    $('<button type="button" class="toggle">').text(quick[1]).click(function () {
      settleKind = quick[0];
      drawSettleKinds();
      $('#settle-memo').val(quick[1]);
      $('#settle-amount').focus();
    }).appendTo(box);
  });
}

function updateSharersLabel() {
  var all = !settleSharers || settleSharers.size === settleTrip.members.length;
  $('#settle-who').text('나눌 사람: ' + (all ? '모두' : settleSharers.size + '명만'));
}

function drawSharers() {
  var box = $('#settle-sharers').empty();
  settleTrip.members.forEach(function (member) {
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
  var opening = $('#settle-sharers').prop('hidden');
  if (opening && !settleSharers) settleSharers = new Set(settleTrip.members.map(function (m) { return m.id; }));
  if (opening) drawSharers();
  $('#settle-sharers').prop('hidden', !opening);
  $('#settle-who').attr('aria-expanded', opening);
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
  var payerId = isRecorder(settle) ? Number($('#settle-payer').val()) : null;
  var spentOn = $('#settle-day-box').prop('hidden') ? null : settleDay;
  var body = { kind: settleKind, memo: $('#settle-memo').val() || null, amount: amount, sharerIds: picked,
    payerId: payerId, spentOn: spentOn };
  api('POST', '/api/trips/' + tripId + '/expenses', body)
    .done(function (board) {
      renderSettle(board);
      $('#settle-amount, #settle-memo').val('');
      settleSharers = null;   // 다음 돈은 다시 모두로
      $('#settle-sharers').prop('hidden', true);
      $('#settle-who').attr('aria-expanded', false);
      updateSharersLabel();
      delight($('#settle-transfers')[0]);
      showToast('적었어요. 보낼 돈을 다시 셌어요.');
    })
    .always(function () { button.prop('disabled', false); });
}

// 영수증 사진: 줄여서 JPEG 로 보내고, 읽은 값으로 칸만 채운다.
// 적기는 사람이 누른다(AI 가 틀린 숫자가 바로 나뉘지 않게)
// POST: /api/trips/1/expenses/photo  { "image": "/9j/4AAQ..." }
//   -> { "amount": 64000, "kind": "FUEL", "memo": "GS칼텍스" }
var PHOTO_MAX_SIDE = 1600;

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
      showNotice(tooMany ? '사진 읽기는 한 시간에 30번까지예요. 금액을 직접 적어 주세요.'
        : '이 사진은 읽지 못했어요. 금액을 직접 적어 주세요.');
    })
    .always(function () { button.prop('disabled', false).text('영수증 사진으로 채우기'); });
}

// 휴대폰 사진은 4000px 이 넘어 몇 MB 다. 긴 변 1600px 로 줄이면 글자는 읽히고 300KB 안팎이 된다
function shrinkPhoto(file) {
  return $.when(createImageBitmap(file)).then(function (bitmap) {
    var scale = Math.min(1, PHOTO_MAX_SIDE / Math.max(bitmap.width, bitmap.height));
    var canvas = document.createElement('canvas');
    canvas.width = Math.round(bitmap.width * scale);
    canvas.height = Math.round(bitmap.height * scale);
    canvas.getContext('2d').drawImage(bitmap, 0, 0, canvas.width, canvas.height);
    return canvas.toDataURL('image/jpeg', 0.85).split(',')[1];
  });
}

function fillFromPhoto(read) {
  if (!read.amount) {
    showToast('금액을 못 읽었어요. 직접 적어 주세요.');
    $('#settle-amount').focus();
    return;
  }
  settleKind = read.kind;
  drawSettleKinds();
  $('#settle-amount').val(read.amount);
  if (read.memo) $('#settle-memo').val(read.memo);
  $('#settle-amount').focus();
  showToast(won(read.amount) + ' 읽었어요. 맞으면 "적기"를 눌러 주세요.');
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
  drawSettleDays();
  drawSettleKinds();
  drawSettleQuick();
  $('#paylink-form').on('submit', savePayLink);
  $('#settle-who').click(toggleSharers);
  $('#settle-form').on('submit', addExpense);
  $('#settle-photo').click(function () { $('#settle-photo-file').click(); });
  $('#settle-photo-file').on('change', readReceiptPhoto);
  // 사진 읽기는 AI 키가 있을 때만. 없으면 단추를 아예 안 보여 준다(눌러 보고 "꺼져 있어요"를 보는 것보다 낫다)
  api('GET', '/api/trips/' + tripId + '/assistant').done(function (res) {
    $('#settle-photo').prop('hidden', !res.enabled);
  });
  $('#btn-settle-share').text(shareLabel('카톡으로 정산 보내기', '정산 글 복사하기')).click(function () {
    shareText(settleText(), '정산 글을 복사했어요. 단톡방에 붙여 넣어 주세요.');
  });
  loadSettle();
  // 공유 단추를 누른 뒤 서버를 기다리면 휴대폰 공유 창이 "사용자가 누른 것"으로 안 쳐져 막힌다. 그래서 미리 받아 둔다
  loadSettleCode(false);
  // 누가 돈을 적거나 장보기 금액을 고치면 모두의 화면이 다시 센다. 사람·규칙이 바뀌면(술 표시, 나가기) 방부터 다시 읽는다
  listen(tripId, function (changed) {
    if (changed === 'members' || changed === 'trip' || changed === 'all') loadTrip(tripId).done(settleTripChanged);
    else if (changed !== 'roles' && changed !== 'stays') loadSettle();
  });
}
