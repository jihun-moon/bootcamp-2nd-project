// 우리 여행 영수증. 방·역할·숙소·교통비·쓴 돈을 한 번에 읽어 영수증 한 장으로 그리고, 같은 내용을 그림(PNG)으로 만들어 보낸다
var tripId = $('body').data('trip-id');
var receiptLines = null; // 화면과 그림이 같이 쓰는 줄: { kind: 'title'|'meta'|'cut'|'row'|'total'|'note', left, right }

var WON_UNIT = 100; // 1인 몫은 100원 단위로 올려 보인다(서버 정산과 같다)

function nightsOf(trip) {
  if (!trip.startDate || !trip.endDate) return null;
  return Math.max(0, nightsBetween(trip.startDate, trip.endDate));
}

// 정한 숙소. 아직 안 정했으면 표를 가장 많이 받은 곳(같으면 먼저 올린 곳)
function pickStay(stays) {
  var chosen = stays.find(function (stay) { return stay.chosen; });
  if (chosen) return chosen;
  var ranked = stays.slice().sort(function (a, b) { return b.voterIds.length - a.voterIds.length || a.id - b.id; });
  return ranked[0] || null;
}

// parts: 역할 보드, 숙소 목록, 교통비(못 찾았으면 null), 정산. 영수증 화면이 한 번에 읽어 넘긴다
function buildLines(trip, parts) {
  var people = trip.members.length;
  var meta = [trip.destination || '지역 미정', formatPeriod(trip.startDate, trip.endDate), people + '명'].join(' · ');
  var out = [];
  out.push({ kind: 'title', left: 'TripMate 여행 영수증' });
  out.push({ kind: 'meta', left: trip.title });
  out.push({ kind: 'meta', left: meta });
  out.push({ kind: 'cut' });
  addRoleLines(out, trip, parts.roleBoard);
  out.push({ kind: 'cut' });

  // 다녀온 뒤에도 예상값을 찍으면 옆의 정산과 숫자가 달라 어느 쪽이 맞는지 모른다
  var over = trip.endDate && daysFromToday(trip.endDate) <= 0;
  if (over && parts.settlement.lines.length) addSpentLines(out, trip, parts.settlement);
  else addExpectedLines(out, trip, parts);

  var rules = rulesText(trip.rules);
  if (rules) {
    out.push({ kind: 'cut' });
    out.push({ kind: 'note', left: '규칙 · ' + rules });
  }
  out.push({ kind: 'cut' });
  out.push({ kind: 'note', left: '단톡방 싸움 0회 · TripMate로 같이 정했어요' });
  // 그림이 단톡방·스토리로 퍼질 때 이 줄이 광고가 된다(그림 바닥 주소)
  out.push({ kind: 'note', left: '발행 ' + new Date().toLocaleDateString('ko-KR') + ' · 우리 여행도 정하기 → ' + location.host });
  return out;
}

// 다녀온 뒤: 실제로 쓴 돈을 종류마다 적고, 정산이 센 내 몫을 찍는다
function addSpentLines(out, trip, settlement) {
  KIND_BAR_KINDS.forEach(function (kind) {
    var spent = sumWhere(settlement.lines, 'kind', kind[0]);
    if (spent) out.push({ kind: 'row', left: kind[1], right: won(spent) });
  });
  out.push({ kind: 'row', left: '모두 쓴 돈', right: won(settlement.total) });
  var mine = settlement.balances.find(function (balance) { return balance.memberId === trip.meId; });
  var received = sumWhere(settlement.payments, 'toId', trip.meId);
  out.push({ kind: 'total', left: memberName(trip, trip.meId) + ' 님 몫', right: won(mine.share - received) });
  out.push({ kind: 'note', left: '먼저 낸 돈과 회비를 뺀 금액은 정산에 있어요' });
}

// 다녀오기 전: 숙소·교통·산 먹을거리로 미리 센 값. 차마다 값이 달라 합계도 사람마다 다르니 누구 금액인지 적는다
function addExpectedLines(out, trip, parts) {
  var stayPart = addStayLine(out, trip, parts.stays, sumWhere(parts.settlement.lines, 'kind', 'STAY'));
  var total = stayPart + addTravelLines(out, trip, parts.travel) + addSpentShares(out, trip, parts.settlement);
  if (!total) {
    var missing = isDayTrip(trip) ? '운전' : '숙소 가격과 운전';
    out.push({ kind: 'note', left: missing + '이 정해지면 1인 예상 금액이 찍혀요' });
    return;
  }
  out.push({ kind: 'total', left: memberName(trip, trip.meId) + ' 님 예상', right: won(total) });
  // 숙소값을 모른 채 9,300원만 찍으면 그 돈만 들고 온다
  if (!stayPart && !isDayTrip(trip)) out.push({ kind: 'note', left: '숙소값은 아직 안 더했어요' });
  out.push({ kind: 'note', left: '미리 보는 금액이에요. 실제로 보낼 돈은 다녀와서 정산에 나와요' });
}

// 역할: 칸마다 사람 이름과 첫 근거 하나
function addRoleLines(out, trip, roleBoard) {
  roleBoard.roles.forEach(function (role) {
    var picked = roleBoard.assignments.filter(function (a) { return a.roleId === role.id; });
    if (!picked.length) return;
    var names = picked.map(function (assignment) { return memberName(trip, assignment.memberId); }).join('·');
    var reason = (picked[0].reasons || [])[0];
    out.push({ kind: 'row', left: role.title + '  ' + names, right: reason || '' });
  });
  if (!roleBoard.assignments.length && isSurveyNeeded(trip)) out.push({ kind: 'note', left: '역할은 아직 안 정했어요' });
}

// 숙소 줄을 더하고 1인 숙소비를 돌려준다. 1박(추가 인원 요금까지) × 박 수와 정산에 적힌 숙소값(paid) 가운데 큰 쪽을 나눈다
// (예약금만 적었으면 1박 가격이, 다 냈으면 실제로 낸 돈이 맞다). 날짜도 낸 돈도 없으면 1박 가격만 적고 0
function addStayLine(out, trip, stays, paid) {
  var stay = pickStay(stays);
  if (!stay && !paid) return 0;
  var price = stay && stay.price ? stayNightPrice(stay, trip.members.length) : 0;
  var nights = nightsOf(trip);
  var booked = nights === null ? 0 : price * Math.max(1, nights);
  var part = Math.ceil(Math.max(booked, paid) / trip.members.length / WON_UNIT) * WON_UNIT;
  var right = price ? '1박 ' + won(price) : '가격 미정';
  out.push({ kind: 'row', left: '숙소  ' + (stay ? stay.title : '낸 돈'), right: part ? won(part) : right });
  return part;
}

// 교통 줄을 더하고 내 1인 교통비를 돌려준다. 차를 나눴으면 내가 탄 차 값, 따로 가면 0. 안 나눴으면 모두 나눈 값
function addTravelLines(out, trip, travel) {
  var exemptRule = trip.rules.driverPaysFuel === false;
  var carLegs = travel ? travel.legs.filter(function (l) { return l.perRider !== null; }) : [];
  if (carLegs.length) return addMyCarLine(out, trip, carLegs, exemptRule);
  if (!travel || travel.perPerson === null) return 0;
  var exempt = exemptRule && travel.perPassenger !== null;
  var move = exempt ? travel.perPassenger : travel.perPerson;
  out.push({ kind: 'row', left: '교통  기름값·통행료' + (exempt ? '(운전자 빼고)' : ''), right: won(move) });
  return move;
}

// 내가 타는 차 한 줄만 적는다. 다른 차 값까지 적으면 줄을 더한 값이 아래 "내 예상"과 달라 보인다
function addMyCarLine(out, trip, carLegs, exemptRule) {
  var myCar = carLegs.find(function (leg) {
    return leg.memberId === trip.meId || leg.riderIds.indexOf(trip.meId) >= 0;
  });
  if (!myCar) return 0;
  var exempt = exemptRule && myCar.perPassenger !== null;
  var share = exempt ? myCar.perPassenger : myCar.perRider;
  var rule = exempt ? ' · 운전자 빼고 나눔' : '';
  if (exempt && myCar.memberId === trip.meId) {
    share = 0;
    rule = ' · 운전자는 안 내요';
  }
  out.push({ kind: 'row', left: '교통  ' + myCar.name + ' 차 ' + (myCar.riderIds.length + 1) + '명' + rule,
    right: won(share) });
  return share;
}

// 이미 쓴 렌트비와 먹을거리(술 포함)에서 내 몫을 더한다. 술은 마신 사람, 렌트비는 탄 사람끼리 나누는 방이 있어
// 정산이 줄마다 정한 나눌 사람(sharerIds)으로 센다. line.shopping 은 예전에 장보기 줄마다 적은 돈이다
function addSpentShares(out, trip, settlement) {
  var rent = settlement.lines.filter(function (line) { return line.kind === 'RENT'; });
  var food = settlement.lines.filter(function (line) {
    return line.shopping || line.kind === 'FOOD' || line.kind === 'DRINK';
  });
  return addMyShare(out, trip, '렌트비', rent) + addMyShare(out, trip, '장보기·식비', food);
}

function addMyShare(out, trip, label, lines) {
  var mine = lines.filter(function (line) { return line.sharerIds.indexOf(trip.meId) >= 0; })
    .reduce(function (sum, line) { return sum + line.amount / line.sharerIds.length; }, 0);
  if (!mine) return 0;
  var part = Math.ceil(Math.round(mine) / WON_UNIT) * WON_UNIT;
  out.push({ kind: 'row', left: label, right: won(part) });
  return part;
}

function renderReceipt() {
  var box = $('#receipt').empty().removeClass('printing');
  receiptLines.forEach(function (line) {
    if (line.kind === 'cut') {
      box.append('<hr class="receipt-cut">');
      return;
    }
    var row = $('<p>').addClass('r-' + line.kind).append($('<span>').text(line.left));
    if (line.right) row.append($('<b>').text(line.right));
    box.append(row);
  });
  restartAnimation(box[0], 'printing'); // 다 그린 뒤 처음부터 뽑히게
}

// 그림(PNG) 크기와 줄 종류마다 높이·굵기·크기. 글꼴은 이미 받아 둔 Pretendard
var PNG_WIDTH = 720;
var PNG_PAD = 48;
var PNG_RIGHT_WIDTH = 220; // 오른쪽 칸(근거·금액) 폭
var LINE_HEIGHT = { title: 64, meta: 40, row: 52, total: 72, note: 40, cut: 36 };
var LINE_WEIGHT = { title: 800, meta: 400, row: 600, total: 800, note: 400 };
var LINE_SIZE = { title: 34, meta: 24, row: 26, total: 34, note: 22 };

function pngFont(weight, kind) {
  return weight + ' ' + LINE_SIZE[kind] + 'px ' + IMAGE_FONT;
}

// 그림(PNG): 화면의 영수증과 같은 줄을 canvas 에 그린다. 라이브러리 없이
function drawPng() {
  var ctx = document.createElement('canvas').getContext('2d');
  var drawn = wrapLines(ctx);
  // 아래 24px 는 톱니 자리
  var height = PNG_PAD * 2 + drawn.reduce(function (h, l) { return h + LINE_HEIGHT[l.kind]; }, 0) + 24;
  var canvas = ctx.canvas;
  canvas.width = PNG_WIDTH;
  canvas.height = height;
  ctx.fillStyle = '#ffffff';
  ctx.fillRect(0, 0, PNG_WIDTH, height);
  drawTeeth(ctx, height);
  var bottom = PNG_PAD;
  drawn.forEach(function (line) {
    bottom += LINE_HEIGHT[line.kind];
    drawLine(ctx, line, bottom - LINE_HEIGHT[line.kind] / 3);
  });
  return new Promise(function (resolve) { canvas.toBlob(resolve, 'image/png'); });
}

// 줄이 그림 폭을 넘으면 낱말 단위로 줄을 나눈다. 안 나누면 긴 줄이 옆으로 눌려 찍힌다.
// 오른쪽 칸(금액·이유)이 있는 줄은 왼쪽 글만 나누고 오른쪽 칸은 첫 줄에 둔다(긴 숙소 이름, 사람이 많은 역할)
function wrapLines(ctx) {
  var out = [];
  receiptLines.forEach(function (line) {
    if (line.kind === 'cut') {
      out.push(line);
      return;
    }
    var maxWidth = PNG_WIDTH - PNG_PAD * 2 - (line.right ? PNG_RIGHT_WIDTH : 0);
    ctx.font = pngFont(LINE_WEIGHT[line.kind], line.kind);
    if (ctx.measureText(line.left).width <= maxWidth) {
      out.push(line);
      return;
    }
    wrapWords(ctx, line.left, maxWidth).forEach(function (text, i) {
      out.push({ kind: line.kind, left: text, right: i === 0 ? line.right : undefined });
    });
  });
  return out;
}

// 영수증 아래 톱니(뜯은 자리)
function drawTeeth(ctx, height) {
  var size = 24;
  ctx.fillStyle = '#0f1214';
  for (var left = 0; left < PNG_WIDTH; left += size) {
    ctx.beginPath();
    ctx.moveTo(left, height);
    ctx.lineTo(left + size / 2, height - size / 2);
    ctx.lineTo(left + size, height);
    ctx.fill();
  }
}

// 제목·날짜·메모는 화면처럼 가운데, 줄(역할·금액)은 왼쪽. 오른쪽 칸이 있으면 오른쪽 끝에 맞춘다
function drawLine(ctx, line, base) {
  if (line.kind === 'cut') {
    ctx.strokeStyle = '#c4cad1';
    ctx.setLineDash([8, 8]);
    ctx.beginPath();
    ctx.moveTo(PNG_PAD, base);
    ctx.lineTo(PNG_WIDTH - PNG_PAD, base);
    ctx.stroke();
    ctx.setLineDash([]);
    return;
  }
  var center = line.kind === 'title' || line.kind === 'meta' || line.kind === 'note';
  var leftWidth = line.right ? PNG_WIDTH - PNG_PAD * 2 - PNG_RIGHT_WIDTH : PNG_WIDTH - PNG_PAD * 2;
  ctx.font = pngFont(LINE_WEIGHT[line.kind], line.kind);
  ctx.fillStyle = (line.kind === 'meta' || line.kind === 'note') ? IMAGE_COLORS.muted : IMAGE_COLORS.ink;
  ctx.textAlign = center ? 'center' : 'left';
  ctx.fillText(line.left, center ? PNG_WIDTH / 2 : PNG_PAD, base, leftWidth);
  if (!line.right) return;

  var total = line.kind === 'total';
  ctx.textAlign = 'right';
  ctx.fillStyle = total ? IMAGE_COLORS.accent : IMAGE_COLORS.ink;
  ctx.font = pngFont(total ? 800 : 500, line.kind);
  ctx.fillText(line.right, PNG_WIDTH - PNG_PAD, base, PNG_RIGHT_WIDTH);
}

// 휴대폰: 공유 창에 그림 파일째로(카톡 고르면 사진으로 간다). 그림 공유가 안 되는 곳(PC·카톡 안 브라우저)은 그림을 저장한다
function shareReceipt() {
  $('#btn-receipt-share').prop('disabled', true);
  if (!REDUCE_MOTION) {
    var receipt = document.getElementById('receipt');
    receipt.classList.remove('printing');
    restartAnimation(receipt, 'tear');
  }
  document.fonts.ready.then(drawPng).then(function (blob) {
    return shareImage(blob, 'tripmate-receipt.png', '우리 여행 영수증 나왔다 ㅋㅋ', '영수증 그림을 저장했어요. 단톡방에 올려 주세요.');
  }).catch(function () {
    showToast('영수증 그림을 못 만들었어요. 잠시 뒤 다시 눌러 주세요.');
  }).finally(function () { $('#btn-receipt-share').prop('disabled', false); });
}

// GET: /api/trips/1/roles, /api/trips/1/stays, /api/trips/1/roles/travel
// 교통비는 길찾기를 부르니 느리거나 안 될 수 있다. 실패해도 나머지로 영수증을 뽑는다
// settlement 는 정산 상자가 이미 읽는 중인 응답(settle.js initSettle)이라 한 번 더 부르지 않는다
function loadReceipt(trip, settlement) {
  var travel = $.Deferred();
  api('GET', '/api/trips/' + tripId + '/roles/travel')
    .done(function (data) { travel.resolve(data); })   // .done(travel.resolve) 는 (값, 상태, xhr) 셋을 넘겨 배열이 된다
    .fail(function () { travel.resolve(null); });
  // $.when 은 ajax 마다 [값, 상태, xhr] 를 넘겨서 [0] 으로 값을 꺼낸다
  $.when(api('GET', '/api/trips/' + tripId + '/roles'), api('GET', '/api/trips/' + tripId + '/stays'), travel,
    settlement)
    .done(function (roles, stays, travelData, settled) {
      // message 가 오면 길을 못 찾은 것이라 교통 줄을 뺀다
      var usableTravel = (travelData && travelData.message) ? null : travelData;
      var parts = { roleBoard: roles[0], stays: stays[0].stays, travel: usableTravel, settlement: settled[0] };
      receiptLines = buildLines(trip, parts);
      renderReceipt();
      // 역할도 숙소도 없으면 빈 종이라 보내라고 하지 않는다
      var blank = !parts.roleBoard.assignments.length && !parts.stays.length && !parts.settlement.lines.length;
      $('#btn-receipt-share').prop({ disabled: false, hidden: blank });
      // "영수증 뽑기"로 왔으면 정산 아래에 있는 영수증까지 내려 준다(휴대폰은 정산이 먼저다)
      if (location.hash === '#receipt') {
        $('.receipt-left')[0].scrollIntoView({ behavior: SCROLL_BEHAVIOR, block: 'start' });
      }
    })
    .fail(function () { $('#receipt .muted').text('영수증을 못 불러왔어요. 새로 고쳐 주세요.'); });
}

// 다음 방(2탄, 3탄)은 다녀온 뒤에 묻는다(떠나기 한 달 전에 "2탄 갈까요?"는 이르다). 다음 방이 이미 있으면 새로 열지 않고 그 방으로
function showNextTrip(trip) {
  var ended = trip.endDate && daysFromToday(trip.endDate) < 0;
  $('.again').prop('hidden', !ended && !trip.nextTripId);
  // 다녀온 뒤 이 화면의 할 일은 정산이라 맨 위 영수증 보내기는 테두리 단추로 낮춘다
  $('#btn-receipt-share').toggleClass('primary', !ended);
  var round = nextRound(trip.title);
  $('.again h2').text('이 멤버로 ' + round + ' 갈까요?');
  $('#btn-next-trip').text(round + ' 방 열기').off('click').click(function () { startNextTrip(trip, this); });
  if (!trip.nextTripId) return;
  $('.again h2').text(round + ' 방이 열려 있어요');
  $('#btn-next-trip').text(round + ' 방으로').off('click').click(function () {
    location.href = '/trips/' + trip.nextTripId;
  });
}

var PRINTING_LINES = ['영수증 종이 끼우는 중…', '총무가 계산기 두드리는 중…', '1원까지 맞춰 보는 중…', '잉크 채우는 중…'];

$(function () {
  $('#receipt .muted').text(PRINTING_LINES[Math.floor(Math.random() * PRINTING_LINES.length)]);
  $('#btn-receipt-share').text(shareLabel('영수증 공유하기', '영수증 그림 저장하기')).click(shareReceipt);
  loadTrip(tripId).done(function (trip) {
    var settlement = initSettle(trip);
    showNextTrip(trip);
    loadReceipt(trip, settlement);
  });
});
